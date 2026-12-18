package com.example.server

import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest
import java.util.Locale
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

/**
 * Two-tier (RAM LRU + atomic persistent disk JSON) cache for parsed media probe metadata
 * ([MediaInspectResult]) and container seek/segment tables ([MediaSegmentEntry]).
 *
 * Keyed by `(scope, virtualPath, size, lastModified)` hashed via SHA-256 so re-opening
 * previously inspected movies or seeking right after server restarts opens with 0 ms probe delay,
 * while edits or overwrites (size or mtime change) automatically miss cleanly.
 */
internal class MediaProbeCache(
    cacheDir: File?,
    private val scope: String = "local",
) {
    internal data class CachedProbe(
        val inspect: MediaInspectResult? = null,
        val segments: List<MediaSegmentEntry>? = null,
    )

    private val diskDir: File? = cacheDir?.let { File(it, CACHE_DIR_NAME) }
    private val lock = Any()
    private val ramCache = object : LinkedHashMap<String, CachedProbe>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, CachedProbe>): Boolean =
            size > MAX_RAM_ENTRIES
    }
    private val writeSeq = AtomicInteger(0)
    private val pruneRunning = AtomicBoolean(false)

    private fun buildRawKey(virtualPath: String, size: Long, lastModified: Long): String =
        "$scope|$virtualPath|$size|$lastModified"

    fun hasComplete(virtualPath: String, size: Long, lastModified: Long): Boolean {
        if (virtualPath.isBlank() || size < 0L) return false
        val key = buildRawKey(virtualPath, size, lastModified)
        synchronized(lock) {
            val ram = ramCache[key]
            if (ram != null) {
                return ram.inspect != null && !ram.segments.isNullOrEmpty()
            }
        }
        val loaded = loadFromDisk(key) ?: return false
        synchronized(lock) {
            ramCache[key] = loaded
        }
        return loaded.inspect != null && !loaded.segments.isNullOrEmpty()
    }

    fun getInspect(virtualPath: String, size: Long, lastModified: Long): MediaInspectResult? {
        if (virtualPath.isBlank() || size < 0L) return null
        val key = buildRawKey(virtualPath, size, lastModified)
        synchronized(lock) {
            ramCache[key]?.inspect?.let { return it }
        }
        val loaded = loadFromDisk(key) ?: return null
        synchronized(lock) {
            val existing = ramCache[key]
            ramCache[key] = CachedProbe(
                inspect = existing?.inspect ?: loaded.inspect,
                segments = existing?.segments ?: loaded.segments,
            )
            return ramCache[key]?.inspect
        }
    }

    fun putInspect(
        virtualPath: String,
        size: Long,
        lastModified: Long,
        inspect: MediaInspectResult,
    ) {
        if (virtualPath.isBlank() || size < 0L) return
        val key = buildRawKey(virtualPath, size, lastModified)
        // Strip dynamic external subtitles so sibling .srt/.ass files are always discovered fresh
        val immutableInspect = inspect.copy(
            subtitles = inspect.subtitles.filter { !it.isExternal },
        )
        val snapshot = synchronized(lock) {
            val existing = ramCache[key] ?: loadFromDisk(key)
            val updated = CachedProbe(
                inspect = immutableInspect,
                segments = existing?.segments,
            )
            ramCache[key] = updated
            updated
        }
        writeToDisk(key, snapshot)
    }

    fun getSegments(virtualPath: String, size: Long, lastModified: Long): List<MediaSegmentEntry>? {
        if (virtualPath.isBlank() || size < 0L) return null
        val key = buildRawKey(virtualPath, size, lastModified)
        synchronized(lock) {
            ramCache[key]?.segments?.let { return it }
        }
        val loaded = loadFromDisk(key) ?: return null
        synchronized(lock) {
            val existing = ramCache[key]
            ramCache[key] = CachedProbe(
                inspect = existing?.inspect ?: loaded.inspect,
                segments = existing?.segments ?: loaded.segments,
            )
            return ramCache[key]?.segments
        }
    }

    fun putSegments(
        virtualPath: String,
        size: Long,
        lastModified: Long,
        segments: List<MediaSegmentEntry>,
    ) {
        if (virtualPath.isBlank() || size < 0L || segments.isEmpty()) return
        val key = buildRawKey(virtualPath, size, lastModified)
        val copySegs = segments.toList()
        val snapshot = synchronized(lock) {
            val existing = ramCache[key] ?: loadFromDisk(key)
            val updated = CachedProbe(
                inspect = existing?.inspect,
                segments = copySegs,
            )
            ramCache[key] = updated
            updated
        }
        writeToDisk(key, snapshot)
    }

    private fun loadFromDisk(rawKey: String): CachedProbe? {
        val dir = diskDir ?: return null
        val hex = digestHex(rawKey)
        val file = File(dir, "$hex.json")
        if (!file.isFile) return null
        val len = file.length()
        if (len !in 2L..MAX_SINGLE_ENTRY_BYTES) {
            runCatching { file.delete() }
            return null
        }
        val text = runCatching { file.readText(Charsets.UTF_8) }.getOrNull() ?: return null
        val parsed = deserialize(text, expectedKey = rawKey) ?: return null
        val now = System.currentTimeMillis()
        if (now - file.lastModified() > 60L * 60_000L) {
            runCatching { file.setLastModified(now) }
        }
        return parsed
    }

    private fun writeToDisk(rawKey: String, probe: CachedProbe) {
        val dir = diskDir ?: return
        val json = serialize(rawKey, probe)
        val bytes = json.toByteArray(Charsets.UTF_8)
        if (bytes.size.toLong() > MAX_SINGLE_ENTRY_BYTES) return
        val hex = digestHex(rawKey)
        runCatching {
            if (!dir.exists()) dir.mkdirs()
            val target = File(dir, "$hex.json")
            val tmp = File(dir, ".tmp_${Thread.currentThread().id}_$hex.json")
            FileOutputStream(tmp).use { it.write(bytes) }
            if (!tmp.renameTo(target)) {
                target.delete()
                if (!tmp.renameTo(target)) {
                    tmp.delete()
                }
            }
        }
        if ((writeSeq.incrementAndGet() and 31) == 0) {
            pruneDiskAsync()
        }
    }

    private fun pruneDiskAsync() {
        val dir = diskDir ?: return
        if (!pruneRunning.compareAndSet(false, true)) return
        runCatching {
            pruneExecutor.execute {
                try {
                    val files = dir.listFiles { f ->
                        f.isFile && f.name.endsWith(".json") && !f.name.startsWith(".tmp_")
                    } ?: return@execute
                    var totalBytes = 0L
                    for (f in files) totalBytes += f.length()
                    if (files.size <= MAX_DISK_FILES && totalBytes <= MAX_DISK_TOTAL_BYTES) {
                        return@execute
                    }
                    val targetFiles = (MAX_DISK_FILES * 3) / 4
                    val targetBytes = (MAX_DISK_TOTAL_BYTES * 3L) / 4L
                    files.sortBy { it.lastModified() }
                    var remaining = files.size
                    for (f in files) {
                        if (remaining <= targetFiles && totalBytes <= targetBytes) break
                        val sz = f.length()
                        if (f.delete()) {
                            remaining--
                            totalBytes -= sz
                        }
                    }
                } catch (_: Throwable) {
                } finally {
                    pruneRunning.set(false)
                }
            }
        }.onFailure { pruneRunning.set(false) }
    }

    private fun serialize(rawKey: String, probe: CachedProbe): String {
        val inspectJson = probe.inspect?.let { ins ->
            val videoJson = ins.videoTrack?.let { vt ->
                MiniJson.obj(
                    "trackNumber" to vt.trackNumber,
                    "extractorIndex" to vt.extractorIndex,
                    "codecId" to vt.codecId,
                    "mimeType" to vt.mimeType,
                    "codecLabel" to vt.codecLabel,
                    "rfcCodec" to vt.rfcCodec,
                    "width" to vt.width,
                    "height" to vt.height,
                    "fps" to vt.fps,
                    "bitDepth" to vt.bitDepth,
                    "codecPrivate" to vt.codecPrivate?.takeIf { it.isNotEmpty() }?.let(::b64Encode),
                    "headerStripBytes" to vt.headerStripBytes?.takeIf { it.isNotEmpty() }?.let(::b64Encode),
                )
            }
            val audioJson = MiniJson.arr(
                ins.audioTracks.map { at ->
                    MiniJson.obj(
                        "index" to at.index,
                        "trackNumber" to at.trackNumber,
                        "mimeType" to at.mimeType,
                        "codecLabel" to at.codecLabel,
                        "codecId" to at.codecId,
                        "channels" to at.channels,
                        "sampleRate" to at.sampleRate,
                        "language" to at.language,
                        "name" to at.name,
                        "browserNative" to at.browserNative,
                        "serverDecodable" to at.serverDecodable,
                        "codecPrivate" to at.codecPrivate?.takeIf { it.isNotEmpty() }?.let(::b64Encode),
                    )
                }
            )
            val subsJson = MiniJson.arr(
                ins.subtitles.filter { !it.isExternal }.map { sub ->
                    MiniJson.obj(
                        "id" to sub.id,
                        "label" to sub.label,
                        "language" to sub.language,
                        "format" to sub.format,
                        "isExternal" to false,
                        "path" to sub.path,
                        "trackNumber" to sub.trackNumber,
                    )
                }
            )
            val chaptersJson = MiniJson.arr(
                ins.chapters.map { ch ->
                    MiniJson.obj(
                        "title" to ch.title,
                        "startSeconds" to ch.startSeconds,
                    )
                }
            )
            MiniJson.obj(
                "durationMs" to ins.durationMs,
                "width" to ins.width,
                "height" to ins.height,
                "containerExt" to ins.containerExt,
                "videoTrack" to if (videoJson != null) MiniJson.RawJson(videoJson) else null,
                "audioTracks" to MiniJson.RawJson(audioJson),
                "subtitles" to MiniJson.RawJson(subsJson),
                "chapters" to MiniJson.RawJson(chaptersJson),
            )
        }
        val segsJson = probe.segments?.let { segs ->
            MiniJson.arr(
                segs.map { s -> "[${s.startUs},${s.endUs},${s.clusterOffsetInSegment}]" }
            )
        }
        return MiniJson.obj(
            "v" to SCHEMA_VERSION,
            "key" to rawKey,
            "inspect" to if (inspectJson != null) MiniJson.RawJson(inspectJson) else null,
            "segments" to if (segsJson != null) MiniJson.RawJson(segsJson) else null,
        )
    }

    @Suppress("UNCHECKED_CAST")
    private fun deserialize(json: String, expectedKey: String): CachedProbe? {
        val root = runCatching { MiniJson.parseObject(json) }.getOrNull() ?: return null
        if ((root["v"] as? Number)?.toInt() != SCHEMA_VERSION) return null
        if ((root["key"] as? String) != expectedKey) return null

        val inspect = (root["inspect"] as? Map<String, Any?>)?.let { m ->
            val vMap = m["videoTrack"] as? Map<String, Any?>
            val videoTrack = vMap?.let { vm ->
                MediaVideoTrackInfo(
                    trackNumber = (vm["trackNumber"] as? Number)?.toLong() ?: 0L,
                    extractorIndex = (vm["extractorIndex"] as? Number)?.toInt() ?: -1,
                    codecId = (vm["codecId"] as? String).orEmpty(),
                    mimeType = (vm["mimeType"] as? String).orEmpty(),
                    codecLabel = (vm["codecLabel"] as? String).orEmpty(),
                    rfcCodec = (vm["rfcCodec"] as? String).orEmpty(),
                    width = (vm["width"] as? Number)?.toInt() ?: 0,
                    height = (vm["height"] as? Number)?.toInt() ?: 0,
                    fps = (vm["fps"] as? Number)?.toDouble() ?: 24.0,
                    bitDepth = (vm["bitDepth"] as? Number)?.toInt() ?: 8,
                    codecPrivate = (vm["codecPrivate"] as? String)?.let(::b64Decode),
                    headerStripBytes = (vm["headerStripBytes"] as? String)?.let(::b64Decode),
                )
            }
            val audioList = (m["audioTracks"] as? List<*>)?.mapNotNull { item ->
                val am = item as? Map<String, Any?> ?: return@mapNotNull null
                MediaAudioTrackInfo(
                    index = (am["index"] as? Number)?.toInt() ?: 0,
                    trackNumber = (am["trackNumber"] as? Number)?.toLong() ?: 0L,
                    mimeType = (am["mimeType"] as? String).orEmpty(),
                    codecLabel = (am["codecLabel"] as? String).orEmpty(),
                    codecId = (am["codecId"] as? String).orEmpty(),
                    channels = (am["channels"] as? Number)?.toInt() ?: 2,
                    sampleRate = (am["sampleRate"] as? Number)?.toInt() ?: 48000,
                    language = (am["language"] as? String).orEmpty(),
                    name = (am["name"] as? String).orEmpty(),
                    browserNative = (am["browserNative"] as? Boolean) ?: false,
                    serverDecodable = (am["serverDecodable"] as? Boolean) ?: false,
                    codecPrivate = (am["codecPrivate"] as? String)?.let(::b64Decode),
                )
            }.orEmpty()
            val subList = (m["subtitles"] as? List<*>)?.mapNotNull { item ->
                val sm = item as? Map<String, Any?> ?: return@mapNotNull null
                MediaSubtitleTrackInfo(
                    id = (sm["id"] as? String).orEmpty(),
                    label = (sm["label"] as? String).orEmpty(),
                    language = (sm["language"] as? String).orEmpty(),
                    format = (sm["format"] as? String).orEmpty(),
                    isExternal = (sm["isExternal"] as? Boolean) ?: false,
                    path = (sm["path"] as? String).orEmpty(),
                    trackNumber = (sm["trackNumber"] as? Number)?.toLong() ?: 0L,
                )
            }.orEmpty()
            val chapList = (m["chapters"] as? List<*>)?.mapNotNull { item ->
                val cm = item as? Map<String, Any?> ?: return@mapNotNull null
                MediaChapterInfo(
                    title = (cm["title"] as? String).orEmpty(),
                    startSeconds = (cm["startSeconds"] as? Number)?.toDouble() ?: 0.0,
                )
            }.orEmpty()
            MediaInspectResult(
                durationMs = (m["durationMs"] as? Number)?.toLong() ?: 0L,
                width = (m["width"] as? Number)?.toInt() ?: 0,
                height = (m["height"] as? Number)?.toInt() ?: 0,
                audioTracks = audioList,
                subtitles = subList,
                chapters = chapList,
                videoTrack = videoTrack,
                containerExt = (m["containerExt"] as? String).orEmpty(),
            )
        }

        val segments = (root["segments"] as? List<*>)?.let { rawList ->
            val out = ArrayList<MediaSegmentEntry>(rawList.size)
            for ((idx, item) in rawList.withIndex()) {
                val triple = item as? List<*> ?: continue
                if (triple.size < 2) continue
                val startUs = (triple[0] as? Number)?.toLong() ?: continue
                val endUs = (triple[1] as? Number)?.toLong() ?: continue
                val clusterOffset = if (triple.size >= 3) {
                    (triple[2] as? Number)?.toLong() ?: -1L
                } else {
                    -1L
                }
                out.add(
                    MediaSegmentEntry(
                        index = idx,
                        startUs = startUs,
                        endUs = endUs,
                        clusterOffsetInSegment = clusterOffset,
                    )
                )
            }
            out.takeIf { it.isNotEmpty() }
        }

        if (inspect == null && segments == null) return null
        return CachedProbe(inspect = inspect, segments = segments)
    }

    companion object {
        private const val SCHEMA_VERSION = 1
        private const val CACHE_DIR_NAME = "servy_media_cache"
        private const val MAX_RAM_ENTRIES = 128
        private const val MAX_DISK_FILES = 512
        private const val MAX_DISK_TOTAL_BYTES = 24L * 1024L * 1024L
        private const val MAX_SINGLE_ENTRY_BYTES = 2L * 1024L * 1024L

        private val pruneExecutor = Executors.newSingleThreadExecutor { r ->
            Thread(r, "servy-media-cache-prune").apply {
                priority = Thread.MIN_PRIORITY
                isDaemon = true
            }
        }

        private const val B64_ALPHABET = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/"
        private val B64_DECODE = IntArray(256) { -1 }.apply {
            for (i in B64_ALPHABET.indices) {
                this[B64_ALPHABET[i].code] = i
            }
        }

        private fun digestHex(rawKey: String): String {
            val bytes = MessageDigest.getInstance("SHA-256").digest(rawKey.toByteArray(Charsets.UTF_8))
            val hex = CharArray(bytes.size * 2)
            val chars = "0123456789abcdef"
            for (i in bytes.indices) {
                val v = bytes[i].toInt() and 0xFF
                hex[i * 2] = chars[v ushr 4]
                hex[i * 2 + 1] = chars[v and 0x0F]
            }
            return String(hex)
        }

        internal fun b64Encode(data: ByteArray): String {
            if (data.isEmpty()) return ""
            val sb = StringBuilder(((data.size + 2) / 3) * 4)
            var i = 0
            while (i < data.size) {
                val b0 = data[i++].toInt() and 0xFF
                val hasB1 = i < data.size
                val b1 = if (hasB1) data[i++].toInt() and 0xFF else 0
                val hasB2 = i < data.size
                val b2 = if (hasB2) data[i++].toInt() and 0xFF else 0
                val n = (b0 shl 16) or (b1 shl 8) or b2
                sb.append(B64_ALPHABET[(n ushr 18) and 0x3F])
                sb.append(B64_ALPHABET[(n ushr 12) and 0x3F])
                sb.append(if (hasB1) B64_ALPHABET[(n ushr 6) and 0x3F] else '=')
                sb.append(if (hasB2) B64_ALPHABET[n and 0x3F] else '=')
            }
            return sb.toString()
        }

        internal fun b64Decode(raw: String): ByteArray? {
            if (raw.isEmpty()) return ByteArray(0)
            val clean = raw.trim()
            if (clean.isEmpty()) return ByteArray(0)
            val out = ByteArray((clean.length * 3) / 4 + 3)
            var outLen = 0
            var buf = 0
            var bits = 0
            for (ch in clean) {
                if (ch == '=') break
                val c = ch.code
                if (c >= 256) return null
                val v = B64_DECODE[c]
                if (v < 0) continue
                buf = (buf shl 6) or v
                bits += 6
                if (bits >= 8) {
                    bits -= 8
                    out[outLen++] = ((buf ushr bits) and 0xFF).toByte()
                }
            }
            return out.copyOf(outLen)
        }
    }
}
