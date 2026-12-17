package com.example.storage

import android.content.ContentResolver
import android.content.Context
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.DocumentsContract
import androidx.core.net.toUri
import com.example.data.AppSettings
import java.io.BufferedOutputStream
import java.io.Closeable
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.channels.FileChannel
import java.security.SecureRandom
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

data class EntryItem(
    val name: String,
    val path: String,
    val isDirectory: Boolean,
    val size: Long,
    val lastModified: Long,
    val mimeType: String,
    val mediaKind: MediaKind,
    val isMountRoot: Boolean = false,
)

data class StorageMount(
    val id: String,
    val name: String,
    val rootDir: File? = null,
    val treeUri: Uri? = null,
    val isQuickShare: Boolean = false,
    val parentPath: String = "/",
    val singleFileUri: Uri? = null,
    val singleFile: File? = null,
    val fileSize: Long = 0L,
    val mimeType: String = "",
) {
    val isSingleFile: Boolean get() = singleFileUri != null || singleFile != null
    val virtualPath: String
        get() {
            val cleanParent = parentPath.trim().trimEnd('/').let { if (it.isEmpty()) "/" else if (it.startsWith('/')) it else "/$it" }
            return if (cleanParent == "/") "/$name" else "$cleanParent/$name"
        }
}

interface StreamHandle : Closeable {
    val name: String
    val length: Long
    val mimeType: String
    fun openInputStream(offset: Long): InputStream
    fun openFileChannel(offset: Long): FileChannel? = null
}

data class ChunkedUploadInitResult(
    val uploadId: String,
    val chunkSize: Int,
    val totalChunks: Int,
    val uploadedChunks: List<Int>,
    val resumed: Boolean,
    val directDisk: Boolean,
)

data class ChunkedUploadWriteResult(
    val index: Int,
    val chunkBytes: Long,
    val totalReceivedChunks: Int,
)

class VirtualStorage(
    private val contentResolver: ContentResolver?,
    private val excludedPathsProvider: () -> Set<String> = { emptySet() },
    private val stagingDir: File? = null,
    mountsProvider: () -> List<StorageMount>,
) {
    private val getMounts = mountsProvider
    private val getExcludedPaths = excludedPathsProvider
    private val writeLock = Any()
    private val uploadRng = SecureRandom()
    private val uploadSessions = ConcurrentHashMap<String, ChunkedUploadSession>()
    private val safCacheLock = Any()
    private val safQueryLocks = ConcurrentHashMap<String, Any>()

    private class ChunkedUploadSession(
        val uploadId: String,
        val resumeKey: String,
        val parentVirtualPath: String,
        val segments: List<String>,
        val cleanName: String,
        val totalSize: Long,
        val lastModified: Long,
        val chunkSize: Int,
        val totalChunks: Int,
        val isLocalDirect: Boolean,
        val localDir: File?,
        val tempFile: File,
        val safTreeUri: Uri?,
        val safDocId: String?,
        val safDocUri: Uri?,
    ) {
        val stateLock = Any()
        val completedChunks = ConcurrentHashMap.newKeySet<Int>()
        val activeWriters = AtomicInteger(0)
        @Volatile var lastActiveAtMs: Long = System.currentTimeMillis()
        @Volatile var closed: Boolean = false
        @Volatile var finishing: Boolean = false
    }
    private data class SafDirCacheEntry(val timestampMs: Long, val children: List<SafChild>)
    private data class SafTargetCacheEntry(val timestampMs: Long, val node: ResolvedTarget.SafNode)
    private val safDirCache = object : LinkedHashMap<String, SafDirCacheEntry>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, SafDirCacheEntry>): Boolean = size > 64
    }
    private val safTargetCache = object : LinkedHashMap<String, SafTargetCacheEntry>(128, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, SafTargetCacheEntry>): Boolean = size > 128
    }

    private fun invalidateSafCache() {
        synchronized(safCacheLock) {
            safDirCache.clear()
            safTargetCache.clear()
        }
    }

    companion object {
        fun defaultQuickShareDir(context: Context): File {
            val base = context.getExternalFilesDir(null) ?: context.filesDir
            return File(base, "QuickShare").apply {
                if (!exists()) mkdirs()
            }
        }

        fun normalizeVirtualPath(raw: String): String {
            val segs = runCatching { parseSegments(raw) }.getOrDefault(emptyList())
            return if (segs.isEmpty()) "/" else "/" + segs.joinToString("/")
        }

        fun isPathExcluded(virtualPath: String, excluded: Set<String>): Boolean {
            if (excluded.isEmpty()) return false
            val norm = normalizeVirtualPath(virtualPath)
            if (norm == "/") return false
            return excluded.any { rawEx ->
                val ex = normalizeVirtualPath(rawEx)
                ex != "/" && (norm == ex || norm.startsWith("$ex/"))
            }
        }

        fun buildMounts(context: Context, settings: AppSettings): List<StorageMount> {
            val list = mutableListOf<StorageMount>()
            if (settings.includeQuickShare) {
                list.add(
                    StorageMount(
                        id = "quick_share",
                        name = "Quick Share",
                        rootDir = defaultQuickShareDir(context),
                        isQuickShare = true,
                        parentPath = "/",
                    )
                )
            }
            val persistedUris = context.contentResolver.persistedUriPermissions
                .filter { it.isReadPermission }
                .map { it.uri }
                .toSet()

            settings.safFolders.forEach { ref ->
                val uri = ref.uriString.toUri()
                if (uri in persistedUris) {
                    list.add(
                        StorageMount(
                            id = ref.id,
                            name = ref.name,
                            treeUri = uri,
                            isQuickShare = false,
                            parentPath = "/",
                        )
                    )
                }
            }

            settings.sharedEntries.forEach { ref ->
                val uri = ref.uriString.toUri()
                if (uri in persistedUris) {
                    val parent = normalizeVirtualPath(ref.parentPath)
                    if (ref.isDirectory) {
                        list.add(
                            StorageMount(
                                id = ref.id,
                                name = ref.name,
                                treeUri = uri,
                                isQuickShare = false,
                                parentPath = parent,
                            )
                        )
                    } else {
                        list.add(
                            StorageMount(
                                id = ref.id,
                                name = ref.name,
                                isQuickShare = false,
                                parentPath = parent,
                                singleFileUri = uri,
                                fileSize = ref.size,
                                mimeType = ref.mimeType,
                            )
                        )
                    }
                }
            }
            return list
        }

        fun sanitizeName(raw: String): String {
            val cleaned = raw
                .replace('\\', '_')
                .replace('/', '_')
                .replace("\u0000", "")
                .trim()
            if (cleaned.isEmpty() || cleaned == "." || cleaned == "..") {
                throw IllegalArgumentException("Invalid file or folder name")
            }
            return cleaned
        }

        fun parseSegments(virtualPath: String): List<String> {
            val parts = virtualPath
                .replace('\\', '/')
                .split('/')
                .filter { it.isNotEmpty() && it != "." }
            if (parts.any { it == ".." }) {
                throw SecurityException("Path traversal denied")
            }
            return parts
        }

        const val MAX_UPLOAD_BYTES = 16L * 1024L * 1024L * 1024L
        const val MIN_UPLOAD_CHUNK_BYTES = 1024 * 1024
        const val MAX_UPLOAD_CHUNK_BYTES = 32 * 1024 * 1024
        private const val MIN_FREE_DISK_BYTES = 128L * 1024L * 1024L
        private const val UPLOAD_SESSION_TTL_MS = 2L * 60L * 60_000L
        private const val STALE_UPLOAD_FILE_MAX_AGE_MS = 6L * 60L * 60_000L
        private const val MAX_ZIP_DEPTH = 24
        private const val MAX_ZIP_ENTRIES = 10_000

        private fun isLocalSymlink(file: File): Boolean = runCatching {
            val parentCanon = file.parentFile?.canonicalFile ?: return@runCatching false
            val selfCanon = file.canonicalFile
            selfCanon.parentFile != parentCanon
        }.getOrDefault(false)
    }

    private sealed class ResolvedTarget {
        data class VirtualRoot(val mounts: List<StorageMount>) : ResolvedTarget()
        data class LocalNode(val mount: StorageMount, val file: File, val relativePath: String) : ResolvedTarget()
        data class SingleFileNode(
            val mount: StorageMount,
            val name: String,
            val file: File?,
            val docUri: Uri?,
            val size: Long,
            val lastModified: Long,
            val mimeType: String,
        ) : ResolvedTarget()

        data class SafNode(
            val mount: StorageMount,
            val treeUri: Uri,
            val docId: String,
            val docUri: Uri,
            val name: String,
            val isDirectory: Boolean,
            val size: Long,
            val lastModified: Long,
            val mimeType: String,
        ) : ResolvedTarget()
    }

    fun listDirectory(virtualPath: String): Result<List<EntryItem>> = runCatching {
        val segments = parseSegments(virtualPath)
        val mounts = getMounts()
        if (mounts.isEmpty()) return@runCatching emptyList()
        val excluded = getExcludedPaths()
        val dirPath = normalizedPrefix(segments).ifEmpty { "/" }

        when (val resolved = resolve(segments, mounts, excluded)) {
            is ResolvedTarget.VirtualRoot -> {
                attachedMountItems("/", mounts, excluded)
                    .sortedWith(compareByDescending<EntryItem> { it.isDirectory }.thenBy { it.name.lowercase() })
            }

            is ResolvedTarget.SingleFileNode -> {
                throw IllegalArgumentException("Not a directory")
            }

            is ResolvedTarget.LocalNode -> {
                if (!resolved.file.exists() || !resolved.file.isDirectory) {
                    throw NoSuchElementException("Directory not found")
                }
                val prefix = normalizedPrefix(segments)
                val attached = attachedMountItems(dirPath, mounts, excluded, resolved.mount.id)
                val attachedNames = attached.map { it.name }.toSet()
                val children = resolved.file.listFiles()?.toList().orEmpty()
                val fsItems = children
                    .filter { !it.name.startsWith(".upload_") && it.name !in attachedNames && !isLocalSymlink(it) }
                    .map { child ->
                        val isDir = child.isDirectory
                        val mime = if (isDir) "inode/directory" else MimeTypes.fromFileName(child.name)
                        EntryItem(
                            name = child.name,
                            path = "$prefix/${child.name}",
                            isDirectory = isDir,
                            size = if (isDir) 0L else child.length(),
                            lastModified = child.lastModified(),
                            mimeType = mime,
                            mediaKind = MimeTypes.classify(child.name, isDir, mime),
                        )
                    }
                    .filter { !isPathExcluded(it.path, excluded) }
                (fsItems + attached)
                    .sortedWith(compareByDescending<EntryItem> { it.isDirectory }.thenBy { it.name.lowercase() })
            }

            is ResolvedTarget.SafNode -> {
                if (!resolved.isDirectory) throw IllegalArgumentException("Not a directory")
                val prefix = normalizedPrefix(segments)
                val attached = attachedMountItems(dirPath, mounts, excluded, resolved.mount.id)
                val attachedNames = attached.map { it.name }.toSet()
                val safItems = querySafChildren(resolved.treeUri, resolved.docId)
                    .filter { it.name !in attachedNames }
                    .map { child ->
                        EntryItem(
                            name = child.name,
                            path = "$prefix/${child.name}",
                            isDirectory = child.isDirectory,
                            size = if (child.isDirectory) 0L else child.size,
                            lastModified = child.lastModified,
                            mimeType = child.mimeType,
                            mediaKind = MimeTypes.classify(child.name, child.isDirectory, child.mimeType),
                        )
                    }
                    .filter { !isPathExcluded(it.path, excluded) }
                (safItems + attached)
                    .sortedWith(compareByDescending<EntryItem> { it.isDirectory }.thenBy { it.name.lowercase() })
            }
        }
    }

    fun stat(virtualPath: String): EntryItem? {
        val segments = runCatching { parseSegments(virtualPath) }.getOrNull() ?: return null
        val mounts = getMounts()
        if (mounts.isEmpty()) return null
        val excluded = getExcludedPaths()
        val resolved = runCatching { resolve(segments, mounts, excluded) }.getOrNull() ?: return null
        val path = if (segments.isEmpty()) "/" else "/" + segments.joinToString("/")
        return when (resolved) {
            is ResolvedTarget.VirtualRoot -> EntryItem(
                name = "Home",
                path = "/",
                isDirectory = true,
                size = 0L,
                lastModified = System.currentTimeMillis(),
                mimeType = "inode/directory",
                mediaKind = MediaKind.FOLDER,
                isMountRoot = true,
            )

            is ResolvedTarget.SingleFileNode -> EntryItem(
                name = resolved.name,
                path = path,
                isDirectory = false,
                size = resolved.size,
                lastModified = resolved.lastModified,
                mimeType = resolved.mimeType,
                mediaKind = MimeTypes.classify(resolved.name, false, resolved.mimeType),
            )

            is ResolvedTarget.LocalNode -> {
                if (!resolved.file.exists()) return null
                val isDir = resolved.file.isDirectory
                val mime = if (isDir) "inode/directory" else MimeTypes.fromFileName(resolved.file.name)
                EntryItem(
                    name = resolved.file.name,
                    path = path,
                    isDirectory = isDir,
                    size = if (isDir) 0L else resolved.file.length(),
                    lastModified = resolved.file.lastModified(),
                    mimeType = mime,
                    mediaKind = MimeTypes.classify(resolved.file.name, isDir, mime),
                )
            }

            is ResolvedTarget.SafNode -> EntryItem(
                name = resolved.name,
                path = path,
                isDirectory = resolved.isDirectory,
                size = if (resolved.isDirectory) 0L else resolved.size,
                lastModified = resolved.lastModified,
                mimeType = resolved.mimeType,
                mediaKind = MimeTypes.classify(resolved.name, resolved.isDirectory, resolved.mimeType),
            )
        }
    }

    fun openStream(virtualPath: String): StreamHandle? {
        val segments = runCatching { parseSegments(virtualPath) }.getOrNull() ?: return null
        val mounts = getMounts()
        val excluded = getExcludedPaths()
        val resolved = runCatching { resolve(segments, mounts, excluded) }.getOrNull() ?: return null
        return when (resolved) {
            is ResolvedTarget.VirtualRoot -> null
            is ResolvedTarget.SingleFileNode -> {
                val local = resolved.file
                if (local != null) {
                    if (!local.exists() || local.isDirectory) return null
                    val mime = resolved.mimeType.ifBlank { MimeTypes.fromFileName(local.name) }
                    return object : StreamHandle {
                        override val name: String = resolved.name
                        override val length: Long = local.length()
                        override val mimeType: String = mime
                        private var currentStream: FileInputStream? = null

                        override fun openInputStream(offset: Long): InputStream {
                            val fis = FileInputStream(local)
                            if (offset > 0) fis.channel.position(offset)
                            currentStream = fis
                            return fis
                        }

                        override fun openFileChannel(offset: Long): FileChannel {
                            val fis = FileInputStream(local)
                            val ch = fis.channel
                            if (offset > 0) ch.position(offset)
                            currentStream = fis
                            return ch
                        }

                        override fun close() {
                            runCatching { currentStream?.close() }
                        }
                    }
                }
                val docUri = resolved.docUri ?: return null
                val cr = contentResolver ?: return null
                openUriStreamHandle(cr, docUri, resolved.name, resolved.size, resolved.mimeType)
            }

            is ResolvedTarget.LocalNode -> {
                if (!resolved.file.exists() || resolved.file.isDirectory) return null
                val file = resolved.file
                val mime = MimeTypes.fromFileName(file.name)
                object : StreamHandle {
                    override val name: String = file.name
                    override val length: Long = file.length()
                    override val mimeType: String = mime
                    private var currentStream: FileInputStream? = null

                    override fun openInputStream(offset: Long): InputStream {
                        val fis = FileInputStream(file)
                        if (offset > 0) {
                            fis.channel.position(offset)
                        }
                        currentStream = fis
                        return fis
                    }

                    override fun openFileChannel(offset: Long): FileChannel {
                        val fis = FileInputStream(file)
                        val ch = fis.channel
                        if (offset > 0) ch.position(offset)
                        currentStream = fis
                        return ch
                    }

                    override fun close() {
                        runCatching { currentStream?.close() }
                    }
                }
            }

            is ResolvedTarget.SafNode -> {
                if (resolved.isDirectory) return null
                val cr = contentResolver ?: return null
                openUriStreamHandle(cr, resolved.docUri, resolved.name, resolved.size, resolved.mimeType)
            }
        }
    }

    private fun openUriStreamHandle(
        cr: ContentResolver,
        uri: Uri,
        name: String,
        knownSize: Long,
        mimeType: String,
    ): StreamHandle {
        val resolvedLen = if (knownSize > 0L) {
            knownSize
        } else {
            runCatching {
                cr.openFileDescriptor(uri, "r")?.use { it.statSize }
            }.getOrNull()?.takeIf { it > 0L } ?: 0L
        }
        return object : StreamHandle {
            override val name: String = name
            override val length: Long = resolvedLen
            override val mimeType: String = mimeType.ifBlank { MimeTypes.fromFileName(name) }
            private var pfd: ParcelFileDescriptor? = null
            private var stream: InputStream? = null

            private fun closeActive() {
                runCatching { stream?.close() }
                runCatching { pfd?.close() }
                stream = null
                pfd = null
            }

            override fun openFileChannel(offset: Long): FileChannel? {
                closeActive()
                val descriptor = cr.openFileDescriptor(uri, "r") ?: return null
                val fis = FileInputStream(descriptor.fileDescriptor)
                val ch = fis.channel
                val seekable = runCatching {
                    val sz = ch.size()
                    if (sz > 0L) {
                        if (offset > 0L) ch.position(offset)
                        true
                    } else {
                        false
                    }
                }.getOrDefault(false)
                if (!seekable) {
                    runCatching { fis.close() }
                    runCatching { descriptor.close() }
                    return null
                }
                pfd = descriptor
                stream = fis
                return ch
            }

            override fun openInputStream(offset: Long): InputStream {
                closeActive()
                val descriptor = cr.openFileDescriptor(uri, "r")
                if (descriptor != null) {
                    pfd = descriptor
                    val fis = FileInputStream(descriptor.fileDescriptor)
                    if (offset > 0) {
                        runCatching { fis.channel.position(offset) }
                            .onFailure {
                                var remaining = offset
                                while (remaining > 0) {
                                    val skipped = fis.skip(remaining)
                                    if (skipped <= 0) break
                                    remaining -= skipped
                                }
                            }
                    }
                    stream = fis
                    return fis
                }
                val fallback = cr.openInputStream(uri)
                    ?: throw IOException("Unable to open SAF document")
                if (offset > 0) {
                    var remaining = offset
                    while (remaining > 0) {
                        val skipped = fallback.skip(remaining)
                        if (skipped <= 0) break
                        remaining -= skipped
                    }
                }
                stream = fallback
                return fallback
            }

            override fun close() {
                closeActive()
            }
        }
    }

    fun openFileDescriptor(virtualPath: String): ParcelFileDescriptor? {
        val segments = runCatching { parseSegments(virtualPath) }.getOrNull() ?: return null
        val mounts = getMounts()
        val excluded = getExcludedPaths()
        val resolved = runCatching { resolve(segments, mounts, excluded) }.getOrNull() ?: return null
        return when (resolved) {
            is ResolvedTarget.VirtualRoot -> null
            is ResolvedTarget.SingleFileNode -> {
                resolved.file?.let { f ->
                    if (!f.exists() || f.isDirectory) null
                    else runCatching { ParcelFileDescriptor.open(f, ParcelFileDescriptor.MODE_READ_ONLY) }.getOrNull()
                } ?: resolved.docUri?.let { uri ->
                    runCatching { contentResolver?.openFileDescriptor(uri, "r") }.getOrNull()
                }
            }

            is ResolvedTarget.LocalNode -> {
                if (!resolved.file.exists() || resolved.file.isDirectory) null
                else runCatching {
                    ParcelFileDescriptor.open(resolved.file, ParcelFileDescriptor.MODE_READ_ONLY)
                }.getOrNull()
            }

            is ResolvedTarget.SafNode -> {
                if (resolved.isDirectory) null
                else runCatching {
                    contentResolver?.openFileDescriptor(resolved.docUri, "r")
                }.getOrNull()
            }
        }
    }

    fun createDirectory(parentVirtualPath: String, rawName: String): Result<EntryItem> = runCatching {
        val name = sanitizeName(rawName)
        val segments = parseSegments(parentVirtualPath)
        val mounts = getMounts()
        when (val resolved = resolve(segments, mounts)) {
            is ResolvedTarget.VirtualRoot, is ResolvedTarget.SingleFileNode ->
                throw IllegalStateException("Select a shared folder first")
            is ResolvedTarget.LocalNode -> {
                if (!resolved.file.exists() || !resolved.file.isDirectory) {
                    throw NoSuchElementException("Parent directory not found")
                }
                val target = File(resolved.file, name)
                if (target.exists()) throw IllegalStateException("Folder already exists")
                if (!target.mkdir()) throw IOException("Failed to create folder")
                val prefix = normalizedPrefix(segments)
                EntryItem(
                    name = target.name,
                    path = "$prefix/${target.name}",
                    isDirectory = true,
                    size = 0L,
                    lastModified = target.lastModified(),
                    mimeType = "inode/directory",
                    mediaKind = MediaKind.FOLDER,
                )
            }

            is ResolvedTarget.SafNode -> {
                if (!resolved.isDirectory) throw IllegalArgumentException("Parent is not a directory")
                val cr = contentResolver ?: throw IllegalStateException("No ContentResolver")
                val existing = querySafChildren(resolved.treeUri, resolved.docId).any {
                    it.name.equals(name, ignoreCase = true)
                }
                if (existing) throw IllegalStateException("Folder already exists")
                val createdUri = DocumentsContract.createDocument(
                    cr,
                    resolved.docUri,
                    DocumentsContract.Document.MIME_TYPE_DIR,
                    name,
                ) ?: throw IOException("Failed to create SAF folder")
                invalidateSafCache()
                val prefix = normalizedPrefix(segments)
                EntryItem(
                    name = name,
                    path = "$prefix/$name",
                    isDirectory = true,
                    size = 0L,
                    lastModified = System.currentTimeMillis(),
                    mimeType = "inode/directory",
                    mediaKind = MediaKind.FOLDER,
                    isMountRoot = false,
                ).also {
                    // Touch createdUri reference
                    createdUri.toString()
                }
            }
        }
    }

    fun saveUploadedFile(
        parentVirtualPath: String,
        rawFileName: String,
        input: InputStream,
        contentLength: Long = -1L,
        onProgress: (Long) -> Unit = {},
    ): Result<EntryItem> = runCatching {
        val cleanName = sanitizeName(rawFileName)
        if (contentLength > MAX_UPLOAD_BYTES) {
            throw IllegalArgumentException("Upload exceeds maximum allowed file size")
        }
        val segments = parseSegments(parentVirtualPath)
        val mounts = getMounts()

        when (val resolved = resolve(segments, mounts)) {
            is ResolvedTarget.VirtualRoot, is ResolvedTarget.SingleFileNode ->
                throw IllegalStateException("Open a folder before uploading")
            is ResolvedTarget.LocalNode -> {
                if (!resolved.file.exists() || !resolved.file.isDirectory) {
                    throw NoSuchElementException("Target directory not found")
                }
                val usable = resolved.file.usableSpace
                if (usable in 1L until MIN_FREE_DISK_BYTES ||
                    (contentLength > 0L && usable > 0L && usable - contentLength < MIN_FREE_DISK_BYTES)
                ) {
                    throw IOException("Insufficient free storage space on device")
                }
                val temp = File(resolved.file, ".upload_${System.nanoTime()}_$cleanName")
                val target: File
                try {
                    FileOutputStream(temp).use { rawOut ->
                        BufferedOutputStream(rawOut, 2 * 1024 * 1024).use { out ->
                            copyBounded(input, out, contentLength, onProgress, spaceCheckDir = resolved.file)
                        }
                    }
                    synchronized(writeLock) {
                        target = uniqueLocalFile(resolved.file, cleanName)
                        if (!temp.renameTo(target)) {
                            temp.copyTo(target, overwrite = false)
                            temp.delete()
                        }
                    }
                } catch (t: Throwable) {
                    temp.delete()
                    throw t
                }
                val prefix = normalizedPrefix(segments)
                val mime = MimeTypes.fromFileName(target.name)
                EntryItem(
                    name = target.name,
                    path = "$prefix/${target.name}",
                    isDirectory = false,
                    size = target.length(),
                    lastModified = target.lastModified(),
                    mimeType = mime,
                    mediaKind = MimeTypes.classify(target.name, false, mime),
                )
            }

            is ResolvedTarget.SafNode -> {
                if (!resolved.isDirectory) throw IllegalArgumentException("Target is not a directory")
                val cr = contentResolver ?: throw IllegalStateException("No ContentResolver")
                var finalName: String
                var mime: String
                val createdUri: Uri
                synchronized(writeLock) {
                    val existingNames = querySafChildren(resolved.treeUri, resolved.docId).map { it.name }.toSet()
                    finalName = uniqueNameFromSet(cleanName, existingNames)
                    mime = MimeTypes.fromFileName(finalName).substringBefore(';').trim()
                    createdUri = DocumentsContract.createDocument(cr, resolved.docUri, mime, finalName)
                        ?: throw IOException("Could not create document in SAF folder")
                }
                var totalWritten = 0L
                try {
                    cr.openOutputStream(createdUri, "w")?.use { rawOut ->
                        BufferedOutputStream(rawOut, 2 * 1024 * 1024).use { out ->
                            totalWritten = copyBounded(input, out, contentLength, onProgress)
                        }
                    } ?: throw IOException("Could not open SAF output stream")
                } catch (t: Throwable) {
                    runCatching { DocumentsContract.deleteDocument(cr, createdUri) }
                    throw t
                }
                invalidateSafCache()
                val prefix = normalizedPrefix(segments)
                EntryItem(
                    name = finalName,
                    path = "$prefix/$finalName",
                    isDirectory = false,
                    size = totalWritten,
                    lastModified = System.currentTimeMillis(),
                    mimeType = mime,
                    mediaKind = MimeTypes.classify(finalName, false, mime),
                )
            }
        }
    }

    fun initChunkedUpload(
        parentVirtualPath: String,
        rawFileName: String,
        totalSize: Long,
        lastModified: Long,
        requestedChunkSize: Int,
    ): Result<ChunkedUploadInitResult> = runCatching {
        if (totalSize < 0L || totalSize > MAX_UPLOAD_BYTES) {
            throw IllegalArgumentException("Upload exceeds maximum allowed file size")
        }
        val cleanName = sanitizeName(rawFileName)
        val segments = parseSegments(parentVirtualPath)
        val normParent = normalizedPrefix(segments).ifEmpty { "/" }
        val mounts = getMounts()
        val excluded = getExcludedPaths()
        val resolved = resolve(segments, mounts, excluded)

        val isLocalDirect: Boolean
        val localDir: File?
        val safTreeUri: Uri?
        val safDocUri: Uri?
        val stagingRoot: File
        when (resolved) {
            is ResolvedTarget.VirtualRoot, is ResolvedTarget.SingleFileNode ->
                throw IllegalStateException("Open a folder before uploading")
            is ResolvedTarget.LocalNode -> {
                if (!resolved.file.exists() || !resolved.file.isDirectory) {
                    throw NoSuchElementException("Target directory not found")
                }
                val usable = resolved.file.usableSpace
                if (usable in 1L until MIN_FREE_DISK_BYTES ||
                    (totalSize > 0L && usable > 0L && usable - totalSize < MIN_FREE_DISK_BYTES)
                ) {
                    throw IOException("Insufficient free storage space on device")
                }
                isLocalDirect = true
                localDir = resolved.file
                safTreeUri = null
                safDocUri = null
                stagingRoot = resolved.file
                pruneStaleUploadTemps(resolved.file)
            }
            is ResolvedTarget.SafNode -> {
                if (!resolved.isDirectory) throw IllegalArgumentException("Target is not a directory")
                val safRoot = (stagingDir ?: File(System.getProperty("java.io.tmpdir") ?: ".")).apply { mkdirs() }
                val usable = safRoot.usableSpace
                if (usable in 1L until MIN_FREE_DISK_BYTES ||
                    (totalSize > 0L && usable > 0L && usable - totalSize < MIN_FREE_DISK_BYTES)
                ) {
                    throw IOException("Insufficient staging space on device")
                }
                isLocalDirect = false
                localDir = null
                safTreeUri = resolved.treeUri
                safDocUri = resolved.docUri
                stagingRoot = safRoot
                pruneStaleUploadTemps(safRoot)
            }
        }

        val now = System.currentTimeMillis()
        uploadSessions.entries.removeIf { (_, s) ->
            val expired = !s.closed && !s.finishing && s.activeWriters.get() == 0 &&
                (now - s.lastActiveAtMs) > UPLOAD_SESSION_TTL_MS
            if (expired) {
                s.closed = true
                runCatching { s.tempFile.delete() }
            }
            s.closed && s.activeWriters.get() == 0
        }

        val resumeKey = "$normParent|$cleanName|$totalSize|$lastModified"
        val existing = uploadSessions.values.firstOrNull { s ->
            !s.closed && !s.finishing && s.resumeKey == resumeKey && s.tempFile.exists() &&
                ((s.isLocalDirect && isLocalDirect && s.localDir == localDir) ||
                    (!s.isLocalDirect && !isLocalDirect && s.safDocUri == safDocUri))
        }
        if (existing != null) {
            existing.lastActiveAtMs = now
            return@runCatching ChunkedUploadInitResult(
                uploadId = existing.uploadId,
                chunkSize = existing.chunkSize,
                totalChunks = existing.totalChunks,
                uploadedChunks = existing.completedChunks.sorted(),
                resumed = true,
                directDisk = existing.isLocalDirect,
            )
        }

        val resolvedChunkSize = requestedChunkSize.coerceIn(MIN_UPLOAD_CHUNK_BYTES, MAX_UPLOAD_CHUNK_BYTES)
        val totalChunks = if (totalSize == 0L) 0 else ((totalSize + resolvedChunkSize.toLong() - 1L) / resolvedChunkSize.toLong()).toInt()
        val idBytes = ByteArray(12)
        uploadRng.nextBytes(idBytes)
        val uploadId = idBytes.joinToString("") { "%02x".format(it) }
        val tempFile = if (isLocalDirect) {
            File(stagingRoot, ".upload_${uploadId}_$cleanName")
        } else {
            File(stagingRoot, ".upload_saf_${uploadId}.part")
        }
        runCatching {
            if (!tempFile.exists()) tempFile.createNewFile()
        }.getOrElse { throw IOException("Could not create upload staging file", it) }

        val session = ChunkedUploadSession(
            uploadId = uploadId,
            resumeKey = resumeKey,
            parentVirtualPath = normParent,
            segments = segments,
            cleanName = cleanName,
            totalSize = totalSize,
            lastModified = lastModified,
            chunkSize = resolvedChunkSize,
            totalChunks = totalChunks,
            isLocalDirect = isLocalDirect,
            localDir = localDir,
            tempFile = tempFile,
            safTreeUri = safTreeUri,
            safDocId = if (resolved is ResolvedTarget.SafNode) resolved.docId else null,
            safDocUri = safDocUri,
        )
        uploadSessions[uploadId] = session
        ChunkedUploadInitResult(
            uploadId = uploadId,
            chunkSize = resolvedChunkSize,
            totalChunks = totalChunks,
            uploadedChunks = emptyList(),
            resumed = false,
            directDisk = isLocalDirect,
        )
    }

    fun writeUploadChunk(
        uploadId: String,
        chunkIndex: Int,
        expectedOffset: Long,
        input: InputStream,
        contentLength: Long,
        onDeltaBytes: (Long) -> Unit = {},
    ): Result<ChunkedUploadWriteResult> = runCatching {
        val session = uploadSessions[uploadId]
            ?: throw NoSuchElementException("Upload session not found or expired")
        synchronized(session.stateLock) {
            if (session.closed || session.finishing) {
                throw IllegalStateException("Upload session is no longer accepting chunks")
            }
            if (chunkIndex < 0 || chunkIndex >= session.totalChunks) {
                throw IllegalArgumentException("Chunk index out of range: $chunkIndex")
            }
            val offset = chunkIndex.toLong() * session.chunkSize.toLong()
            val expectedLen = minOf(session.chunkSize.toLong(), session.totalSize - offset)
            if (expectedOffset != offset || contentLength != expectedLen) {
                throw IllegalArgumentException("Chunk offset/length mismatch")
            }
            session.activeWriters.incrementAndGet()
        }
        try {
            val offset = chunkIndex.toLong() * session.chunkSize.toLong()
            val expectedLen = minOf(session.chunkSize.toLong(), session.totalSize - offset)
            val buf = ByteArray(512 * 1024)
            var written = 0L
            var sinceSpaceCheck = 0L
            val spaceDir = session.tempFile.parentFile
            RandomAccessFile(session.tempFile, "rw").use { raf ->
                val fc = raf.channel
                var pos = offset
                while (written < expectedLen) {
                    if (session.closed) throw IOException("Upload canceled")
                    val maxRead = minOf(buf.size.toLong(), expectedLen - written).toInt()
                    val n = input.read(buf, 0, maxRead)
                    if (n <= 0) break
                    val bb = ByteBuffer.wrap(buf, 0, n)
                    while (bb.hasRemaining()) {
                        val w = fc.write(bb, pos)
                        if (w <= 0) throw IOException("Zero-byte file write")
                        pos += w
                    }
                    written += n
                    sinceSpaceCheck += n
                    session.lastActiveAtMs = System.currentTimeMillis()
                    if (n > 0) onDeltaBytes(n.toLong())
                    if (spaceDir != null && sinceSpaceCheck >= 16L * 1024L * 1024L) {
                        sinceSpaceCheck = 0L
                        val usable = spaceDir.usableSpace
                        if (usable in 1L until MIN_FREE_DISK_BYTES) {
                            throw IOException("Insufficient free storage space on device")
                        }
                    }
                }
            }
            if (written != expectedLen) {
                throw java.io.EOFException("Incomplete chunk upload ($written/$expectedLen bytes)")
            }
            session.completedChunks.add(chunkIndex)
            session.lastActiveAtMs = System.currentTimeMillis()
            ChunkedUploadWriteResult(
                index = chunkIndex,
                chunkBytes = expectedLen,
                totalReceivedChunks = session.completedChunks.size,
            )
        } finally {
            val remaining = session.activeWriters.decrementAndGet()
            if (session.closed && remaining == 0) {
                runCatching { session.tempFile.delete() }
            }
        }
    }

    fun finishChunkedUpload(uploadId: String): Result<EntryItem> = runCatching {
        val session = uploadSessions[uploadId]
            ?: throw NoSuchElementException("Upload session not found or expired")
        synchronized(session.stateLock) {
            if (session.closed) throw NoSuchElementException("Upload session was canceled")
            if (session.finishing) throw IllegalStateException("Upload is already completing")
            if (session.activeWriters.get() > 0) {
                throw IllegalStateException("Chunks still in progress")
            }
            if (session.completedChunks.size != session.totalChunks) {
                throw IllegalStateException("Missing chunks (${session.completedChunks.size}/${session.totalChunks})")
            }
            val actualLen = session.tempFile.length()
            if (actualLen != session.totalSize) {
                throw IOException("File size mismatch ($actualLen != ${session.totalSize})")
            }
            session.finishing = true
        }

        try {
            val prefix = normalizedPrefix(session.segments)
            if (session.isLocalDirect) {
                val dir = session.localDir ?: throw IOException("Local directory unavailable")
                val target: File
                synchronized(writeLock) {
                    target = uniqueLocalFile(dir, session.cleanName)
                    if (!session.tempFile.renameTo(target)) {
                        session.tempFile.copyTo(target, overwrite = false)
                        session.tempFile.delete()
                    }
                }
                session.closed = true
                uploadSessions.remove(uploadId)
                val mime = MimeTypes.fromFileName(target.name)
                EntryItem(
                    name = target.name,
                    path = "$prefix/${target.name}",
                    isDirectory = false,
                    size = target.length(),
                    lastModified = target.lastModified(),
                    mimeType = mime,
                    mediaKind = MimeTypes.classify(target.name, false, mime),
                )
            } else {
                val cr = contentResolver ?: throw IllegalStateException("No ContentResolver")
                val treeUri = session.safTreeUri ?: throw IllegalStateException("Missing SAF tree URI")
                val parentDocId = session.safDocId ?: throw IllegalStateException("Missing SAF parent docId")
                val parentDocUri = session.safDocUri ?: throw IllegalStateException("Missing SAF parent docUri")
                var finalName: String
                var mime: String
                val createdUri: Uri
                synchronized(writeLock) {
                    val existingNames = querySafChildren(treeUri, parentDocId).map { it.name }.toSet()
                    finalName = uniqueNameFromSet(session.cleanName, existingNames)
                    mime = MimeTypes.fromFileName(finalName).substringBefore(';').trim()
                    createdUri = DocumentsContract.createDocument(cr, parentDocUri, mime, finalName)
                        ?: throw IOException("Could not create document in SAF folder")
                }
                try {
                    FileInputStream(session.tempFile).use { fin ->
                        cr.openOutputStream(createdUri, "w")?.use { rawOut ->
                            BufferedOutputStream(rawOut, 2 * 1024 * 1024).use { out ->
                                copyBounded(fin, out, session.totalSize, onProgress = {})
                            }
                        } ?: throw IOException("Could not open SAF output stream")
                    }
                } catch (t: Throwable) {
                    runCatching { DocumentsContract.deleteDocument(cr, createdUri) }
                    throw t
                }
                runCatching { session.tempFile.delete() }
                session.closed = true
                uploadSessions.remove(uploadId)
                invalidateSafCache()
                EntryItem(
                    name = finalName,
                    path = "$prefix/$finalName",
                    isDirectory = false,
                    size = session.totalSize,
                    lastModified = System.currentTimeMillis(),
                    mimeType = mime,
                    mediaKind = MimeTypes.classify(finalName, false, mime),
                )
            }
        } catch (t: Throwable) {
            synchronized(session.stateLock) {
                if (!session.closed) session.finishing = false
            }
            throw t
        }
    }

    fun abortChunkedUpload(uploadId: String): Boolean {
        val session = uploadSessions.remove(uploadId) ?: return false
        synchronized(session.stateLock) {
            session.closed = true
        }
        if (session.activeWriters.get() == 0) {
            runCatching { session.tempFile.delete() }
        }
        return true
    }

    fun clearAllUploadSessions() {
        val ids = uploadSessions.keys().toList()
        ids.forEach { abortChunkedUpload(it) }
    }

    private fun pruneStaleUploadTemps(dir: File) {
        val cutoff = System.currentTimeMillis() - STALE_UPLOAD_FILE_MAX_AGE_MS
        val activeFiles = uploadSessions.values.mapTo(HashSet()) { it.tempFile.absolutePath }
        runCatching {
            dir.listFiles()?.forEach { f ->
                if (f.isFile &&
                    (f.name.startsWith(".upload_") || f.name.startsWith(".upload_saf_")) &&
                    f.absolutePath !in activeFiles &&
                    f.lastModified() in 1L until cutoff
                ) {
                    f.delete()
                }
            }
        }
    }

    fun renameEntry(virtualPath: String, rawNewName: String): Result<EntryItem> = runCatching {
        val newName = sanitizeName(rawNewName)
        val segments = parseSegments(virtualPath)
        if (segments.isEmpty()) throw IllegalArgumentException("Cannot rename root")
        val mounts = getMounts()
        if (mounts.size > 1 && segments.size == 1) {
            throw IllegalArgumentException("Cannot rename a mounted root folder")
        }

        when (val resolved = resolve(segments, mounts)) {
            is ResolvedTarget.VirtualRoot, is ResolvedTarget.SingleFileNode ->
                throw IllegalArgumentException("Cannot rename this item")
            is ResolvedTarget.LocalNode -> {
                val file = resolved.file
                if (!file.exists()) throw NoSuchElementException("Item not found")
                val dest = File(file.parentFile ?: throw IOException("No parent"), newName)
                if (dest.exists()) throw IllegalStateException("An item with that name already exists")
                if (!file.renameTo(dest)) throw IOException("Rename failed")
                val parentPrefix = normalizedPrefix(segments.dropLast(1))
                val isDir = dest.isDirectory
                val mime = if (isDir) "inode/directory" else MimeTypes.fromFileName(dest.name)
                EntryItem(
                    name = dest.name,
                    path = "$parentPrefix/${dest.name}",
                    isDirectory = isDir,
                    size = if (isDir) 0L else dest.length(),
                    lastModified = dest.lastModified(),
                    mimeType = mime,
                    mediaKind = MimeTypes.classify(dest.name, isDir, mime),
                )
            }

            is ResolvedTarget.SafNode -> {
                val cr = contentResolver ?: throw IllegalStateException("No ContentResolver")
                val renamedUri = DocumentsContract.renameDocument(cr, resolved.docUri, newName)
                    ?: throw IOException("SAF rename failed")
                invalidateSafCache()
                val parentPrefix = normalizedPrefix(segments.dropLast(1))
                EntryItem(
                    name = newName,
                    path = "$parentPrefix/$newName",
                    isDirectory = resolved.isDirectory,
                    size = resolved.size,
                    lastModified = System.currentTimeMillis(),
                    mimeType = resolved.mimeType,
                    mediaKind = MimeTypes.classify(newName, resolved.isDirectory, resolved.mimeType),
                ).also {
                    renamedUri.toString()
                }
            }
        }
    }

    fun deleteEntry(virtualPath: String): Result<Unit> = runCatching {
        val segments = parseSegments(virtualPath)
        if (segments.isEmpty()) throw IllegalArgumentException("Cannot delete root")
        val mounts = getMounts()
        if (mounts.size > 1 && segments.size == 1) {
            throw IllegalArgumentException("Cannot delete a mounted root folder from browser")
        }

        when (val resolved = resolve(segments, mounts)) {
            is ResolvedTarget.VirtualRoot, is ResolvedTarget.SingleFileNode ->
                throw IllegalArgumentException("Cannot delete this item")
            is ResolvedTarget.LocalNode -> {
                if (!resolved.file.exists()) throw NoSuchElementException("Item not found")
                if (!resolved.file.deleteRecursively()) throw IOException("Delete failed")
            }

            is ResolvedTarget.SafNode -> {
                val cr = contentResolver ?: throw IllegalStateException("No ContentResolver")
                if (!DocumentsContract.deleteDocument(cr, resolved.docUri)) {
                    throw IOException("SAF delete failed")
                }
                invalidateSafCache()
            }
        }
    }

    fun writeZipStream(virtualPaths: List<String>, output: OutputStream) {
        val zipOut = ZipOutputStream(output)
        zipOut.setLevel(java.util.zip.Deflater.NO_COMPRESSION)
        val buffer = ByteArray(2 * 1024 * 1024)
        val visited = HashSet<String>()
        val entryCount = intArrayOf(0)
        for (rawPath in virtualPaths) {
            val item = stat(rawPath) ?: continue
            addEntryToZip(item, item.name, zipOut, buffer, depth = 0, visited = visited, entryCount = entryCount)
        }
        zipOut.finish()
        zipOut.flush()
    }

    private fun addEntryToZip(
        item: EntryItem,
        zipEntryPath: String,
        zipOut: ZipOutputStream,
        buffer: ByteArray,
        depth: Int,
        visited: MutableSet<String>,
        entryCount: IntArray,
    ) {
        if (depth > MAX_ZIP_DEPTH || entryCount[0] >= MAX_ZIP_ENTRIES) return
        if (!visited.add(item.path)) return
        entryCount[0]++
        if (item.isDirectory) {
            val children = listDirectory(item.path).getOrDefault(emptyList())
            if (children.isEmpty()) {
                zipOut.putNextEntry(ZipEntry("$zipEntryPath/"))
                zipOut.closeEntry()
            } else {
                for (child in children) {
                    if (entryCount[0] >= MAX_ZIP_ENTRIES) break
                    addEntryToZip(child, "$zipEntryPath/${child.name}", zipOut, buffer, depth + 1, visited, entryCount)
                }
            }
        } else {
            val handle = openStream(item.path) ?: return
            handle.use { h ->
                zipOut.putNextEntry(ZipEntry(zipEntryPath))
                h.openInputStream(0L).use { input ->
                    while (true) {
                        val read = input.read(buffer)
                        if (read <= 0) break
                        zipOut.write(buffer, 0, read)
                    }
                }
                zipOut.closeEntry()
            }
        }
    }

    private fun attachedMountItems(
        dirPath: String,
        mounts: List<StorageMount>,
        excluded: Set<String>,
        excludeMountId: String? = null,
    ): List<EntryItem> {
        val normDir = normalizeVirtualPath(dirPath)
        return mounts
            .filter { it.id != excludeMountId && normalizeVirtualPath(it.parentPath) == normDir }
            .filter { !isPathExcluded(it.virtualPath, excluded) }
            .map { mount ->
                if (mount.isSingleFile) {
                    resolveSingleFileNode(mount).let { node ->
                        EntryItem(
                            name = node.name,
                            path = mount.virtualPath,
                            isDirectory = false,
                            size = node.size,
                            lastModified = node.lastModified,
                            mimeType = node.mimeType,
                            mediaKind = MimeTypes.classify(node.name, false, node.mimeType),
                            isMountRoot = false,
                        )
                    }
                } else {
                    EntryItem(
                        name = mount.name,
                        path = mount.virtualPath,
                        isDirectory = true,
                        size = 0L,
                        lastModified = mount.rootDir?.lastModified() ?: System.currentTimeMillis(),
                        mimeType = "inode/directory",
                        mediaKind = MediaKind.FOLDER,
                        isMountRoot = normDir == "/",
                    )
                }
            }
    }

    private fun resolveSingleFileNode(mount: StorageMount): ResolvedTarget.SingleFileNode {
        val local = mount.singleFile
        if (local != null) {
            val mime = mount.mimeType.ifBlank { MimeTypes.fromFileName(mount.name) }
            return ResolvedTarget.SingleFileNode(
                mount = mount,
                name = mount.name,
                file = local,
                docUri = null,
                size = if (local.exists()) local.length() else mount.fileSize,
                lastModified = if (local.exists()) local.lastModified() else System.currentTimeMillis(),
                mimeType = mime,
            )
        }
        val uri = mount.singleFileUri ?: throw IllegalStateException("Missing file URI")
        var size = mount.fileSize
        var mime = mount.mimeType
        if (size <= 0L && contentResolver != null) {
            runCatching {
                contentResolver?.openFileDescriptor(uri, "r")?.use { pfd ->
                    if (pfd.statSize > 0L) size = pfd.statSize
                }
            }
        }
        if (mime.isBlank() || mime == "application/octet-stream") {
            mime = MimeTypes.fromFileName(mount.name)
        }
        return ResolvedTarget.SingleFileNode(
            mount = mount,
            name = mount.name,
            file = null,
            docUri = uri,
            size = size,
            lastModified = System.currentTimeMillis(),
            mimeType = mime,
        )
    }

    private fun resolve(
        segments: List<String>,
        mounts: List<StorageMount>,
        excluded: Set<String> = getExcludedPaths(),
    ): ResolvedTarget {
        if (mounts.isEmpty()) throw NoSuchElementException("No shared folders configured")

        val requestedPath = if (segments.isEmpty()) "/" else "/" + segments.joinToString("/")
        if (requestedPath != "/" && isPathExcluded(requestedPath, excluded)) {
            throw NoSuchElementException("Item removed from sharing: $requestedPath")
        }

        // Preserve transparent single-folder mode when only 1 folder mount sits at "/"
        val transparentSingle = mounts.singleOrNull()?.takeIf {
            !it.isSingleFile && normalizeVirtualPath(it.parentPath) == "/"
        }
        if (transparentSingle != null) {
            return resolveInsideMount(transparentSingle, segments)
        }

        if (segments.isEmpty()) {
            val rootMounts = mounts.filter {
                normalizeVirtualPath(it.parentPath) == "/" && !isPathExcluded(it.virtualPath, excluded)
            }
            return ResolvedTarget.VirtualRoot(rootMounts)
        }

        val matchingMounts = mounts.filter { mount ->
            if (isPathExcluded(mount.virtualPath, excluded)) return@filter false
            val mPath = mount.virtualPath
            requestedPath == mPath || (!mount.isSingleFile && requestedPath.startsWith("$mPath/"))
        }
        val bestMount = matchingMounts.maxByOrNull { it.virtualPath.length }
            ?: throw NoSuchElementException("Not found: $requestedPath")

        if (bestMount.isSingleFile) {
            if (requestedPath != bestMount.virtualPath) {
                throw NoSuchElementException("Not a directory: ${bestMount.virtualPath}")
            }
            return resolveSingleFileNode(bestMount)
        }

        val mountSegCount = parseSegments(bestMount.virtualPath).size
        return resolveInsideMount(bestMount, segments.drop(mountSegCount))
    }

    private fun resolveInsideMount(mount: StorageMount, subSegments: List<String>): ResolvedTarget {
        mount.rootDir?.let { root ->
            var current = root
            for (seg in subSegments) {
                current = File(current, seg)
            }
            val canonicalRoot = root.canonicalPath
            val canonicalTarget = current.canonicalPath
            if (canonicalTarget != canonicalRoot && !canonicalTarget.startsWith(canonicalRoot + File.separator)) {
                throw SecurityException("Path escapes root")
            }
            return ResolvedTarget.LocalNode(mount, current, subSegments.joinToString("/"))
        }

        val treeUri = mount.treeUri ?: throw IllegalStateException("Invalid mount")
        val targetCacheKey = "${mount.id}|$treeUri|${subSegments.joinToString("/")}"
        val nowMs = System.currentTimeMillis()
        synchronized(safCacheLock) {
            val cachedNode = safTargetCache[targetCacheKey]
            if (cachedNode != null && (nowMs - cachedNode.timestampMs) <= 60_000L) {
                return cachedNode.node
            }
        }
        var currentDocId = DocumentsContract.getTreeDocumentId(treeUri)
        var currentDocUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, currentDocId)
        var currentName = mount.name
        var currentIsDir = true
        var currentSize = 0L
        var currentMod = System.currentTimeMillis()
        var currentMime = "inode/directory"

        for (seg in subSegments) {
            if (!currentIsDir) throw NoSuchElementException("Not a directory")
            val match = querySafChildren(treeUri, currentDocId).firstOrNull { it.name == seg }
                ?: throw NoSuchElementException("Not found: $seg")
            currentDocId = match.docId
            currentDocUri = match.docUri
            currentName = match.name
            currentIsDir = match.isDirectory
            currentSize = match.size
            currentMod = match.lastModified
            currentMime = match.mimeType
        }

        val resolvedNode = ResolvedTarget.SafNode(
            mount = mount,
            treeUri = treeUri,
            docId = currentDocId,
            docUri = currentDocUri,
            name = currentName,
            isDirectory = currentIsDir,
            size = currentSize,
            lastModified = currentMod,
            mimeType = currentMime,
        )
        synchronized(safCacheLock) {
            safTargetCache[targetCacheKey] = SafTargetCacheEntry(System.currentTimeMillis(), resolvedNode)
        }
        return resolvedNode
    }

    private data class SafChild(
        val docId: String,
        val docUri: Uri,
        val name: String,
        val isDirectory: Boolean,
        val size: Long,
        val lastModified: Long,
        val mimeType: String,
    )

    private fun querySafChildren(treeUri: Uri, parentDocId: String): List<SafChild> {
        val cr = contentResolver ?: return emptyList()
        val cacheKey = "${treeUri}|$parentDocId"
        val now = System.currentTimeMillis()
        synchronized(safCacheLock) {
            val cached = safDirCache[cacheKey]
            if (cached != null && (now - cached.timestampMs) <= 60_000L) {
                return cached.children
            }
        }
        val keyLock = safQueryLocks.getOrPut(cacheKey) { Any() }
        synchronized(keyLock) {
            val nowLocked = System.currentTimeMillis()
            synchronized(safCacheLock) {
                val cached = safDirCache[cacheKey]
                if (cached != null && (nowLocked - cached.timestampMs) <= 60_000L) {
                    return cached.children
                }
            }
            val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, parentDocId)
            val projection = arrayOf(
                DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                DocumentsContract.Document.COLUMN_MIME_TYPE,
                DocumentsContract.Document.COLUMN_SIZE,
                DocumentsContract.Document.COLUMN_LAST_MODIFIED,
            )
            val result = mutableListOf<SafChild>()
            cr.query(childrenUri, projection, null, null, null)?.use { cursor ->
                val idIdx = cursor.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
                val nameIdx = cursor.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
                val mimeIdx = cursor.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_MIME_TYPE)
                val sizeIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_SIZE)
                val modIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_LAST_MODIFIED)

                while (cursor.moveToNext()) {
                    val docId = cursor.getString(idIdx) ?: continue
                    val name = cursor.getString(nameIdx) ?: continue
                    if (name.startsWith(".")) continue
                    val rawMime = cursor.getString(mimeIdx) ?: "application/octet-stream"
                    val isDir = rawMime == DocumentsContract.Document.MIME_TYPE_DIR
                    val size = if (sizeIdx >= 0 && !cursor.isNull(sizeIdx)) cursor.getLong(sizeIdx) else 0L
                    val mod = if (modIdx >= 0 && !cursor.isNull(modIdx)) cursor.getLong(modIdx) else 0L
                    val resolvedMime = if (isDir) "inode/directory" else {
                        if (rawMime == "application/octet-stream") MimeTypes.fromFileName(name) else rawMime
                    }
                    result.add(
                        SafChild(
                            docId = docId,
                            docUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, docId),
                            name = name,
                            isDirectory = isDir,
                            size = size,
                            lastModified = mod,
                            mimeType = resolvedMime,
                        )
                    )
                }
            }
            synchronized(safCacheLock) {
                safDirCache[cacheKey] = SafDirCacheEntry(System.currentTimeMillis(), result)
            }
            return result
        }
    }

    private fun normalizedPrefix(segments: List<String>): String =
        if (segments.isEmpty()) "" else "/" + segments.joinToString("/")

    private fun uniqueLocalFile(dir: File, name: String): File {
        var candidate = File(dir, name)
        if (!candidate.exists()) return candidate
        val dotIdx = name.lastIndexOf('.')
        val base = if (dotIdx > 0) name.substring(0, dotIdx) else name
        val ext = if (dotIdx > 0) name.substring(dotIdx) else ""
        var counter = 1
        while (candidate.exists()) {
            candidate = File(dir, "$base ($counter)$ext")
            counter++
        }
        return candidate
    }

    private fun uniqueNameFromSet(name: String, existing: Set<String>): String {
        if (name !in existing) return name
        val dotIdx = name.lastIndexOf('.')
        val base = if (dotIdx > 0) name.substring(0, dotIdx) else name
        val ext = if (dotIdx > 0) name.substring(dotIdx) else ""
        var counter = 1
        var candidate = "$base ($counter)$ext"
        while (candidate in existing) {
            counter++
            candidate = "$base ($counter)$ext"
        }
        return candidate
    }

    private fun copyBounded(
        input: InputStream,
        output: OutputStream,
        contentLength: Long,
        onProgress: (Long) -> Unit,
        spaceCheckDir: File? = null,
    ): Long {
        val buf = ByteArray(2 * 1024 * 1024)
        var total = 0L
        var bytesSinceSpaceCheck = 0L
        while (contentLength < 0 || total < contentLength) {
            val remainingToCap = MAX_UPLOAD_BYTES - total
            if (remainingToCap <= 0L) {
                throw IllegalArgumentException("Upload exceeds maximum allowed size")
            }
            val desired = if (contentLength < 0) buf.size.toLong() else minOf(buf.size.toLong(), contentLength - total)
            val maxRead = minOf(desired, remainingToCap).toInt()
            if (maxRead <= 0) break
            val read = input.read(buf, 0, maxRead)
            if (read <= 0) break
            output.write(buf, 0, read)
            total += read
            bytesSinceSpaceCheck += read
            if (spaceCheckDir != null && bytesSinceSpaceCheck >= 16L * 1024L * 1024L) {
                bytesSinceSpaceCheck = 0L
                val usable = spaceCheckDir.usableSpace
                if (usable in 1L until MIN_FREE_DISK_BYTES) {
                    throw IOException("Insufficient free storage space on device")
                }
            }
            onProgress(total)
        }
        output.flush()
        return total
    }
}
