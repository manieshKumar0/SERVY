package com.example.server

import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaCodecList
import android.media.MediaDataSource
import android.media.MediaExtractor
import android.media.MediaFormat
import androidx.media3.common.util.UnstableApi
import androidx.media3.decoder.ffmpeg.FfmpegPcmBridge
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.OutputStream
import java.lang.ref.WeakReference
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.channels.ClosedChannelException
import java.nio.channels.NonWritableChannelException
import java.nio.channels.SeekableByteChannel
import java.util.Locale
import java.util.TreeMap
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.math.min
import kotlin.math.roundToLong

/**
 * Media bridge for remote browser-hosted devices (`deviceId != "phone"`).
 * Uses a shared 512 KB LRU [RemoteFileBlockCache] with 3-block sequential pipelining over the
 * active [RemoteHostSession] WebSocket tunnel, single-pass MKV video+audio extraction, O(1) cluster
 * offset memoization, and background segment prefetch so remote playback matches local hub responsiveness.
 */
@androidx.annotation.OptIn(UnstableApi::class)
internal class RemoteMediaBridge(
    cacheDir: File? = null,
) {

    private val probeCache = MediaProbeCache(cacheDir, scope = "remote")

    private val codecInfos by lazy {
        runCatching { MediaCodecList(MediaCodecList.ALL_CODECS).codecInfos }.getOrDefault(emptyArray())
    }

    @Volatile
    internal var extraMimeDecodable: ((String) -> Boolean)? = null

    private val cacheLock = Any()
    private val fileBlockCaches = object : LinkedHashMap<String, RemoteFileBlockCache>(4, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, RemoteFileBlockCache>): Boolean = size > 2
    }
    private val mkvMetaCache = object : LinkedHashMap<String, MkvContainerMeta>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, MkvContainerMeta>): Boolean = size > 16
    }
    private val mp4MetaCache = object : LinkedHashMap<String, Mp4ContainerMeta>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Mp4ContainerMeta>): Boolean = size > 16
    }
    private val inspectCache = object : LinkedHashMap<String, MediaInspectResult>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, MediaInspectResult>): Boolean = size > 16
    }
    private val segmentCache = object : LinkedHashMap<String, List<MediaSegmentEntry>>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, List<MediaSegmentEntry>>): Boolean = size > 16
    }
    private val avcConfigCache = object : LinkedHashMap<String, ByteArray>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, ByteArray>): Boolean = size > 16
    }
    private val segmentByteCache = object : LinkedHashMap<String, ByteArray>(20, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, ByteArray>): Boolean = size > 16
    }
    private val inFlightSegments = ConcurrentHashMap<String, CompletableFuture<ByteArray?>>()
    private val lastRequestedSeqByStream = ConcurrentHashMap<String, Int>()
    private val streamEpochByStream = ConcurrentHashMap<String, java.util.concurrent.atomic.AtomicLong>()
    private val prefetchExecutor = Executors.newFixedThreadPool(4) { runnable ->
        Thread(runnable, "servy-remote-seg-prefetch").apply { isDaemon = true }
    }

    internal class RemoteFileBlockCache(
        private val sessionRef: WeakReference<RemoteHostSession>,
        val filePath: String,
        val fileSize: Long,
    ) {
        private data class InFlightBlock(
            val reqId: Int,
            val epoch: Long,
            val future: CompletableFuture<ByteArray?>,
            val isPrefetch: Boolean,
        )

        private val blocksLock = Any()
        private val blocks = object : LinkedHashMap<Long, ByteArray>(192, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Long, ByteArray>): Boolean =
                size > MAX_BLOCKS_PER_FILE
        }
        // Keep file header (ftyp/EBML/Tracks) and tail (MP4 moov / MKV Cues) pinned so playback never evicts them
        private val pinnedBlocks = object : LinkedHashMap<Long, ByteArray>(40, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Long, ByteArray>): Boolean =
                size > MAX_PINNED_BLOCKS
        }
        private val inFlight = HashMap<Long, InFlightBlock>()
        private var lastRequestedBlock = -1L
        private var seekEpoch = 0L
        private var seqStreak = 0
        private val warmupStarted = java.util.concurrent.atomic.AtomicBoolean(false)

        private val indexLock = Any()
        private val discoveredClusters = TreeMap<Long, Long>() // timeUs -> fileOffset
        private val discoveredSegOffsets = HashMap<Int, Long>() // segIndex -> cluster fileOffset

        private fun getSessionOrThrow(): RemoteHostSession =
            sessionRef.get() ?: throw IOException("Remote device session closed")

        private fun isPinnedBlock(blockIndex: Long): Boolean {
            if (fileSize <= 0L) return blockIndex == 0L
            val totalBlocks = (fileSize + BLOCK_SIZE - 1L) / BLOCK_SIZE
            return blockIndex < 4L || blockIndex >= (totalBlocks - 24L).coerceAtLeast(0L)
        }

        private fun getCachedBlockLocked(blockIndex: Long): ByteArray? =
            pinnedBlocks[blockIndex] ?: blocks[blockIndex]

        private fun putCachedBlockLocked(blockIndex: Long, data: ByteArray) {
            if (isPinnedBlock(blockIndex)) {
                pinnedBlocks[blockIndex] = data
            } else {
                blocks[blockIndex] = data
            }
        }

        fun hasCachedRange(start: Long, len: Int): Boolean {
            if (len <= 0 || start < 0L || start >= fileSize) return true
            val firstBlock = start / BLOCK_SIZE
            val lastBlock = minOf(fileSize - 1L, start + len - 1L) / BLOCK_SIZE
            synchronized(blocksLock) {
                for (b in firstBlock..lastBlock) {
                    if (getCachedBlockLocked(b) == null) return false
                }
            }
            return true
        }

        fun markWarmupStarted(): Boolean = warmupStarted.compareAndSet(false, true)

        fun currentSeekEpoch(): Long = synchronized(blocksLock) { seekEpoch }

        fun recordCluster(timeUs: Long, offset: Long) {
            if (timeUs < 0L || offset <= 0L) return
            synchronized(indexLock) {
                discoveredClusters[timeUs] = offset
            }
        }

        fun lookupDiscoveredCluster(targetUs: Long): Pair<Long, Long>? {
            synchronized(indexLock) {
                val e = discoveredClusters.floorEntry(targetUs) ?: return null
                return e.key to e.value
            }
        }

        /**
         * Returns (loOffset, loTsNs, hiOffset, hiTsNs) bounded by discovered clusters around [targetUs].
         */
        fun lookupClusterBoundEntries(
            targetUs: Long,
            defaultLo: Long,
            defaultHi: Long,
            totalDurationNs: Long,
        ): LongArray {
            synchronized(indexLock) {
                val floor = discoveredClusters.floorEntry(targetUs)
                val ceil = discoveredClusters.ceilingEntry(targetUs)
                val loOff = if (floor != null) maxOf(defaultLo, floor.value) else defaultLo
                val loNs = if (floor != null && floor.value >= defaultLo) floor.key * 1_000L else 0L
                val hiOff = if (ceil != null) minOf(defaultHi, ceil.value + 16L) else defaultHi
                val hiNs = if (ceil != null && ceil.value <= defaultHi) ceil.key * 1_000L else totalDurationNs
                return if (loOff < hiOff) {
                    longArrayOf(loOff, loNs, hiOff, hiNs)
                } else {
                    longArrayOf(defaultLo, 0L, defaultHi, totalDurationNs)
                }
            }
        }

        fun recordSegOffset(segIndex: Int, offset: Long) {
            if (segIndex < 0 || offset <= 0L) return
            synchronized(indexLock) {
                discoveredSegOffsets[segIndex] = offset
            }
        }

        fun getSegOffset(segIndex: Int): Long? = synchronized(indexLock) { discoveredSegOffsets[segIndex] }

        fun cancelStalePrefetches(keepAroundBlock: Long = -1L) {
            val session = sessionRef.get()
            val cancelIds = ArrayList<Int>()
            synchronized(blocksLock) {
                seekEpoch++
                seqStreak = 0
                val it = inFlight.entries.iterator()
                while (it.hasNext()) {
                    val entry = it.next()
                    val blk = entry.key
                    val info = entry.value
                    val far = keepAroundBlock < 0L || kotlin.math.abs(blk - keepAroundBlock) > 3L
                    if (info.isPrefetch && far) {
                        if (info.reqId > 0) cancelIds.add(info.reqId)
                        info.future.cancel(false)
                        it.remove()
                    }
                }
            }
            if (session != null && cancelIds.isNotEmpty()) {
                session.cancelReadRequests(cancelIds)
            }
        }

        fun probeCompactWindow(start: Long, len: Int): ByteArray {
            if (len <= 0 || start < 0L || start >= fileSize) return ByteArray(0)
            val clampedLen = minOf(len.toLong(), fileSize - start).toInt()
            if (hasCachedRange(start, clampedLen)) {
                val out = ByteArray(clampedLen)
                var copied = 0
                while (copied < clampedLen) {
                    val n = readAt(start + copied, out, copied, clampedLen - copied)
                    if (n <= 0) break
                    copied += n
                }
                return if (copied == clampedLen) out else out.copyOf(copied)
            }
            val session = getSessionOrThrow()
            val endInclusive = start + clampedLen - 1L
            val fut = session.readRangeAsync(filePath, start, endInclusive, urgent = true)
            val result = try {
                fut.get(BLOCK_TIMEOUT_MS, TimeUnit.MILLISECONDS)
            } catch (t: Throwable) {
                throw IOException("Remote probe failed: ${t.message}", t)
            } ?: throw IOException("Remote device went offline during probe read")
            return result
        }

        fun readBlock(blockIndex: Long): ByteArray {
            if (blockIndex < 0L) throw IOException("Invalid block index")
            val blockStart = blockIndex * BLOCK_SIZE
            if (blockStart >= fileSize) return ByteArray(0)
            val blockEnd = minOf(fileSize - 1L, blockStart + BLOCK_SIZE - 1L)
            val session = getSessionOrThrow()

            var entry: InFlightBlock? = null
            val cancelIds = ArrayList<Int>()
            synchronized(blocksLock) {
                val prev = lastRequestedBlock
                val isMetadataProbe = isPinnedBlock(blockIndex) && seqStreak > 0 && prev >= 4L && !isPinnedBlock(prev)
                val isStartupFromTail = blockIndex == 0L && (prev == -1L || (isPinnedBlock(prev) && seqStreak == 0))
                val isSequential = blockIndex in (prev + 1L)..(prev + 2L) || isStartupFromTail
                val isJump = !isMetadataProbe && prev != -1L && !isSequential && kotlin.math.abs(blockIndex - prev) > 3L
                if (!isMetadataProbe) {
                    lastRequestedBlock = blockIndex
                }

                if (isJump) {
                    seekEpoch++
                    seqStreak = 0
                    val it = inFlight.entries.iterator()
                    while (it.hasNext()) {
                        val e = it.next()
                        if (e.value.isPrefetch && kotlin.math.abs(e.key - blockIndex) > 3L) {
                            if (e.value.reqId > 0) cancelIds.add(e.value.reqId)
                            e.value.future.cancel(false)
                            it.remove()
                        }
                    }
                } else if (isSequential) {
                    seqStreak = (seqStreak + 1).coerceAtMost(8)
                }

                if (isSequential) {
                    val depth = minOf(MAX_PREFETCH_DEPTH, 2L + seqStreak.toLong())
                    val epochNow = seekEpoch
                    for (ahead in 1L..depth) {
                        val nextIdx = blockIndex + ahead
                        val nextStart = nextIdx * BLOCK_SIZE
                        if (nextStart >= fileSize) break
                        if (getCachedBlockLocked(nextIdx) == null && !inFlight.containsKey(nextIdx)) {
                            val nextEnd = minOf(fileSize - 1L, nextStart + BLOCK_SIZE - 1L)
                            val (rid, fut) = session.readRangeAsyncWithId(filePath, nextStart, nextEnd, urgent = false)
                            inFlight[nextIdx] = InFlightBlock(rid, epochNow, fut, isPrefetch = true)
                        }
                    }
                }

                getCachedBlockLocked(blockIndex)?.let { cached ->
                    if (cancelIds.isNotEmpty()) {
                        session.cancelReadRequests(cancelIds)
                    }
                    return cached
                }
                entry = inFlight[blockIndex]
                if (entry == null) {
                    val (rid, fut) = session.readRangeAsyncWithId(filePath, blockStart, blockEnd, urgent = true)
                    val created = InFlightBlock(rid, seekEpoch, fut, isPrefetch = false)
                    inFlight[blockIndex] = created
                    entry = created
                }
            }

            if (cancelIds.isNotEmpty()) {
                session.cancelReadRequests(cancelIds)
            }

            val expectedFuture = entry!!.future
            val result = try {
                expectedFuture.get(BLOCK_TIMEOUT_MS, TimeUnit.MILLISECONDS)
            } catch (t: Throwable) {
                synchronized(blocksLock) {
                    if (inFlight[blockIndex]?.future === expectedFuture) inFlight.remove(blockIndex)
                }
                throw IOException("Remote read failed: ${t.message}", t)
            }

            if (result == null) {
                synchronized(blocksLock) {
                    if (inFlight[blockIndex]?.future === expectedFuture) inFlight.remove(blockIndex)
                }
                throw IOException("Remote device went offline during media read")
            }

            synchronized(blocksLock) {
                if (inFlight[blockIndex]?.future === expectedFuture) inFlight.remove(blockIndex)
                putCachedBlockLocked(blockIndex, result)
            }
            return result
        }

        fun matchesSession(session: RemoteHostSession): Boolean = sessionRef.get() === session

        fun readAt(position: Long, dst: ByteArray, dstOff: Int, len: Int): Int {
            if (len <= 0) return 0
            if (position < 0L || position >= fileSize) return -1
            val maxAvail = minOf(len.toLong(), fileSize - position).toInt()
            var copied = 0
            while (copied < maxAvail) {
                val curPos = position + copied
                val blockIdx = curPos / BLOCK_SIZE
                val inBlockOff = (curPos % BLOCK_SIZE).toInt()
                val blockData = readBlock(blockIdx)
                if (blockData.isEmpty() || inBlockOff >= blockData.size) {
                    break
                }
                val chunk = minOf(maxAvail - copied, blockData.size - inBlockOff)
                System.arraycopy(blockData, inBlockOff, dst, dstOff + copied, chunk)
                copied += chunk
            }
            return if (copied == 0) -1 else copied
        }

        fun warmBlocksAsync(fromBlock: Long, count: Int) {
            val session = sessionRef.get() ?: return
            val clampedCount = count.coerceIn(1, 6)
            synchronized(blocksLock) {
                val epochNow = seekEpoch
                for (i in 0 until clampedCount) {
                    val idx = fromBlock + i
                    val s = idx * BLOCK_SIZE
                    if (s >= fileSize) break
                    if (getCachedBlockLocked(idx) == null && !inFlight.containsKey(idx)) {
                        val e = minOf(fileSize - 1L, s + BLOCK_SIZE - 1L)
                        val (rid, fut) = session.readRangeAsyncWithId(filePath, s, e, urgent = false)
                        inFlight[idx] = InFlightBlock(rid, epochNow, fut, isPrefetch = true)
                    }
                }
            }
        }

        fun readExact(position: Long, dst: ByteArray, dstOff: Int, len: Int): Int {
            var total = 0
            while (total < len) {
                val n = readAt(position + total, dst, dstOff + total, len - total)
                if (n <= 0) break
                total += n
            }
            return total
        }

        companion object {
            const val BLOCK_SIZE = 512L * 1024L
            private const val MAX_BLOCKS_PER_FILE = 96
            private const val MAX_PINNED_BLOCKS = 24
            private const val MAX_PREFETCH_DEPTH = 6L
            private const val BLOCK_TIMEOUT_MS = 25_000L
        }
    }

    private class RemoteCachedChannel(
        private val cache: RemoteFileBlockCache,
    ) : SeekableByteChannel {
        @Volatile
        private var pos = 0L

        @Volatile
        private var open = true

        @Synchronized
        override fun read(dst: ByteBuffer): Int {
            if (!open) throw ClosedChannelException()
            val rem = dst.remaining()
            if (rem <= 0) return 0
            if (pos >= cache.fileSize) return -1
            val n = if (dst.hasArray()) {
                val arrOff = dst.arrayOffset() + dst.position()
                val read = cache.readAt(pos, dst.array(), arrOff, rem)
                if (read > 0) dst.position(dst.position() + read)
                read
            } else {
                val tmp = ByteArray(min(rem, RemoteFileBlockCache.BLOCK_SIZE.toInt()))
                val read = cache.readAt(pos, tmp, 0, tmp.size)
                if (read > 0) dst.put(tmp, 0, read)
                read
            }
            if (n <= 0) return -1
            pos += n
            return n
        }

        @Synchronized
        override fun position(): Long {
            if (!open) throw ClosedChannelException()
            return pos
        }

        @Synchronized
        override fun position(newPosition: Long): SeekableByteChannel {
            if (!open) throw ClosedChannelException()
            require(newPosition >= 0L) { "Negative position" }
            pos = newPosition
            return this
        }

        override fun size(): Long {
            if (!open) throw ClosedChannelException()
            return cache.fileSize
        }

        override fun write(src: ByteBuffer): Int = throw NonWritableChannelException()
        override fun truncate(size: Long): SeekableByteChannel = throw NonWritableChannelException()
        override fun isOpen(): Boolean = open
        override fun close() {
            open = false
        }
    }

    private class RemoteMediaDataSource(
        private val cache: RemoteFileBlockCache,
    ) : MediaDataSource() {
        override fun getSize(): Long = cache.fileSize

        override fun readAt(position: Long, buffer: ByteArray, offset: Int, size: Int): Int {
            if (size == 0) return 0
            if (position < 0L || position >= cache.fileSize) return -1
            return try {
                cache.readAt(position, buffer, offset, size)
            } catch (_: Throwable) {
                -1
            }
        }

        override fun close() {
            // Shared block cache lives across segment requests via LRU eviction
        }
    }

    private fun getOrCreateBlockCache(
        deviceId: String,
        session: RemoteHostSession,
        filePath: String,
        meta: RemoteFileMeta,
    ): RemoteFileBlockCache {
        val cacheKey = "$deviceId|$filePath|${meta.size}|${meta.lastModified}|${System.identityHashCode(session)}"
        synchronized(cacheLock) {
            val existing = fileBlockCaches[cacheKey]
            if (existing != null && existing.matchesSession(session)) {
                return existing
            }
            val created = RemoteFileBlockCache(WeakReference(session), filePath, meta.size)
            fileBlockCaches[cacheKey] = created
            return created
        }
    }

    private fun metaCacheKey(deviceId: String, filePath: String, meta: RemoteFileMeta): String =
        "$deviceId|$filePath|${meta.size}|${meta.lastModified}"

    private fun getCachedMkvMeta(key: String): MkvContainerMeta? = synchronized(cacheLock) { mkvMetaCache[key] }
    private fun putCachedMkvMeta(key: String, meta: MkvContainerMeta) {
        synchronized(cacheLock) { mkvMetaCache[key] = meta }
    }

    private fun getCachedMp4Meta(key: String): Mp4ContainerMeta? = synchronized(cacheLock) { mp4MetaCache[key] }
    private fun putCachedMp4Meta(key: String, meta: Mp4ContainerMeta) {
        synchronized(cacheLock) { mp4MetaCache[key] = meta }
    }

    private fun loadOrGetMkvMeta(
        deviceId: String,
        session: RemoteHostSession,
        filePath: String,
        meta: RemoteFileMeta,
    ): MkvContainerMeta? {
        val key = metaCacheKey(deviceId, filePath, meta)
        getCachedMkvMeta(key)?.let { return it }
        val blockCache = getOrCreateBlockCache(deviceId, session, filePath, meta)
        return try {
            RemoteCachedChannel(blockCache).use { ch ->
                ContainerInspector.parseMkvMeta(ch)?.also { putCachedMkvMeta(key, it) }
            }
        } catch (_: Throwable) {
            null
        }
    }

    private fun loadOrGetMp4Meta(
        deviceId: String,
        session: RemoteHostSession,
        filePath: String,
        meta: RemoteFileMeta,
    ): Mp4ContainerMeta? {
        val key = metaCacheKey(deviceId, filePath, meta)
        getCachedMp4Meta(key)?.let { return it }
        val blockCache = getOrCreateBlockCache(deviceId, session, filePath, meta)
        return try {
            RemoteCachedChannel(blockCache).use { ch ->
                ContainerInspector.parseMp4Meta(ch)?.also { putCachedMp4Meta(key, it) }
            }
        } catch (_: Throwable) {
            null
        }
    }

    fun inspect(deviceId: String, session: RemoteHostSession, filePath: String): MediaInspectResult? {
        val meta = session.stat(filePath) ?: return null
        if (meta.isDirectory) return null
        val key = metaCacheKey(deviceId, filePath, meta)
        val probePath = "$deviceId|$filePath"
        val ext = filePath.substringAfterLast('.', "").lowercase(Locale.US)
        val externalSubs = findExternalSubtitles(session, filePath)
        synchronized(cacheLock) {
            inspectCache[key]?.let { cached ->
                val embedded = cached.subtitles.filter { !it.isExternal }
                return cached.copy(subtitles = externalSubs + embedded)
            }
        }
        probeCache.getInspect(probePath, meta.size, meta.lastModified)?.let { diskCached ->
            synchronized(cacheLock) { inspectCache[key] = diskCached }
            val embedded = diskCached.subtitles.filter { !it.isExternal }
            return diskCached.copy(subtitles = externalSubs + embedded)
        }

        val blockCache = getOrCreateBlockCache(deviceId, session, filePath, meta)
        var mkvMeta: MkvContainerMeta? = getCachedMkvMeta(key)
        var mp4Meta: Mp4ContainerMeta? = getCachedMp4Meta(key)

        if (mkvMeta == null && mp4Meta == null) {
            try {
                RemoteCachedChannel(blockCache).use { ch ->
                    mkvMeta = runCatching { ContainerInspector.parseMkvMeta(ch) }.getOrNull()?.also {
                        putCachedMkvMeta(key, it)
                    }
                    if (mkvMeta == null) {
                        mp4Meta = runCatching { ContainerInspector.parseMp4Meta(ch) }.getOrNull()?.also {
                            putCachedMp4Meta(key, it)
                        }
                    }
                }
            } catch (_: Throwable) {
                // Fall through to MediaExtractor
            }
        }

        val m = mkvMeta
        if (m != null) {
            val mkvVid = m.tracks.firstOrNull { it.trackType == 1 }
            val mkvAud = m.tracks.mapIndexedNotNull { idx, tr -> if (tr.trackType == 2) idx to tr else null }
            val needExtractorFallback = mkvVid == null || mkvVid.width <= 0 || mkvVid.height <= 0 || m.durationMs <= 0L
            val extractorResult = if (needExtractorFallback) inspectWithExtractor(blockCache) else null

            val width = (mkvVid?.width?.takeIf { it > 0 } ?: extractorResult?.width ?: 0)
            val height = (mkvVid?.height?.takeIf { it > 0 } ?: extractorResult?.height ?: 0)
            val durationMs = if (m.durationMs > 0L) m.durationMs else (extractorResult?.durationMs ?: 0L)

            val extAudioTracks = extractorResult?.audioTracks.orEmpty()
            val audioTracks = mkvAud.mapIndexed { ordinal, (containerIdx, tr) ->
                val matchedExt = extAudioTracks.getOrNull(ordinal)
                val mime = ContainerInspector.mkvCodecToMime(tr.codecId)
                val decodable = isMimeDecodable(mime) || (matchedExt?.serverDecodable == true)
                val finalIndex = if (extAudioTracks.size == mkvAud.size && matchedExt != null) {
                    matchedExt.index
                } else {
                    containerIdx
                }
                MediaAudioTrackInfo(
                    index = finalIndex,
                    trackNumber = tr.trackNumber,
                    mimeType = mime,
                    codecLabel = ContainerInspector.codecLabelForMime(mime, tr.codecId),
                    codecId = tr.codecId,
                    channels = tr.channels,
                    sampleRate = tr.sampleRate,
                    language = tr.language,
                    name = tr.name,
                    browserNative = ContainerInspector.isBrowserNativeMime(mime, tr.channels),
                    serverDecodable = decodable,
                    codecPrivate = tr.codecPrivate,
                )
            }

            val videoTrack = if (mkvVid != null) {
                val vMime = ContainerInspector.mkvVideoCodecToMime(mkvVid.codecId, mkvVid.codecPrivate)
                val vBitDepth = ContainerInspector.detectVideoBitDepth(vMime, mkvVid.codecPrivate, mkvVid.bitDepth)
                val vFps = mkvVid.defaultDurationNs.takeIf { it > 0L }
                    ?.let { (1_000_000_000.0 / it.toDouble()).coerceIn(10.0, 120.0) }
                    ?: (extractorResult?.videoTrack?.fps ?: 24.0)
                MediaVideoTrackInfo(
                    trackNumber = mkvVid.trackNumber,
                    extractorIndex = 0,
                    codecId = mkvVid.codecId,
                    mimeType = vMime,
                    codecLabel = ContainerInspector.videoCodecLabelForMime(vMime, mkvVid.codecId),
                    rfcCodec = ContainerInspector.buildRfcCodecString(vMime, mkvVid.codecPrivate, vBitDepth),
                    width = width,
                    height = height,
                    fps = vFps,
                    bitDepth = vBitDepth,
                    codecPrivate = mkvVid.codecPrivate,
                    headerStripBytes = mkvVid.headerStripBytes,
                )
            } else {
                extractorResult?.videoTrack
            }

            val embeddedSubs = m.tracks
                .filter { it.trackType == 17 && isTextSubtitleCodec(it.codecId) }
                .mapIndexed { idx, sub ->
                    val fmt = subtitleFormatLabel(sub.codecId)
                    val titleParts = listOfNotNull(
                        sub.name.takeIf { it.isNotBlank() },
                        sub.language.uppercase(Locale.US).takeIf { it.isNotBlank() },
                        fmt,
                    )
                    MediaSubtitleTrackInfo(
                        id = "mkv:${sub.trackNumber}",
                        label = if (titleParts.isEmpty()) "Subtitle ${idx + 1}" else titleParts.joinToString(" · "),
                        language = sub.language,
                        format = fmt,
                        isExternal = false,
                        trackNumber = sub.trackNumber,
                    )
                }

            val result = MediaInspectResult(
                durationMs = durationMs,
                width = width,
                height = height,
                audioTracks = audioTracks,
                subtitles = externalSubs + embeddedSubs,
                chapters = m.chapters,
                videoTrack = videoTrack,
                containerExt = ext,
            )
            synchronized(cacheLock) { inspectCache[key] = result }
            probeCache.putInspect(probePath, meta.size, meta.lastModified, result)
            return result
        }

        val mp4 = mp4Meta
        if (mp4 != null) {
            val needExtractorFallback = mp4.videoTrack == null || mp4.width <= 0 || mp4.height <= 0 || mp4.durationMs <= 0L
            val extractorResult = if (needExtractorFallback) inspectWithExtractor(blockCache) else null
            val extAudio = extractorResult?.audioTracks.orEmpty()
            val mergedAudio = if (mp4.tracks.isNotEmpty()) {
                mp4.tracks.mapIndexed { ordinal, tr ->
                    val matched = extAudio.getOrNull(ordinal)
                    val decodable = isMimeDecodable(tr.mimeType) || (matched?.serverDecodable == true)
                    tr.copy(
                        index = matched?.index ?: tr.index,
                        serverDecodable = decodable,
                    )
                }
            } else {
                extAudio
            }
            val result = MediaInspectResult(
                durationMs = if (mp4.durationMs > 0L) mp4.durationMs else (extractorResult?.durationMs ?: 0L),
                width = if (mp4.width > 0) mp4.width else (extractorResult?.width ?: 0),
                height = if (mp4.height > 0) mp4.height else (extractorResult?.height ?: 0),
                audioTracks = mergedAudio,
                subtitles = externalSubs,
                chapters = emptyList(),
                videoTrack = mp4.videoTrack ?: extractorResult?.videoTrack,
                containerExt = ext,
            )
            synchronized(cacheLock) { inspectCache[key] = result }
            probeCache.putInspect(probePath, meta.size, meta.lastModified, result)
            return result
        }

        val extractorResult = inspectWithExtractor(blockCache)
        val finalRes = extractorResult?.copy(subtitles = externalSubs, containerExt = ext) ?: if (externalSubs.isNotEmpty()) {
            MediaInspectResult(durationMs = 0L, audioTracks = emptyList(), subtitles = externalSubs, containerExt = ext)
        } else {
            null
        }
        if (finalRes != null) {
            synchronized(cacheLock) { inspectCache[key] = finalRes }
            probeCache.putInspect(probePath, meta.size, meta.lastModified, finalRes)
        }
        return finalRes
    }

    fun planPlayback(
        deviceId: String,
        session: RemoteHostSession,
        filePath: String,
        caps: ClientPlaybackCaps,
    ): Pair<MediaInspectResult, PlaybackPlan>? {
        val inspectRes = inspect(deviceId, session, filePath) ?: return null
        val ext = inspectRes.containerExt.ifBlank { filePath.substringAfterLast('.', "") }
        val plan = PlaybackPlanner.decide(inspectRes, ext, caps)
        return inspectRes to plan
    }

    fun getSegments(
        deviceId: String,
        session: RemoteHostSession,
        filePath: String,
    ): List<MediaSegmentEntry> {
        val meta = session.stat(filePath) ?: return emptyList()
        if (meta.isDirectory) return emptyList()
        val key = metaCacheKey(deviceId, filePath, meta)
        val probePath = "$deviceId|$filePath"
        synchronized(cacheLock) {
            segmentCache[key]?.let { return it }
        }
        probeCache.getSegments(probePath, meta.size, meta.lastModified)?.let { diskSegs ->
            synchronized(cacheLock) { segmentCache[key] = diskSegs }
            return diskSegs
        }
        val inspectRes = inspect(deviceId, session, filePath) ?: return emptyList()
        val mkv = loadOrGetMkvMeta(deviceId, session, filePath, meta)
        val built: List<MediaSegmentEntry> = when {
            mkv != null -> {
                if (mkv.cues.isNotEmpty()) {
                    val vTrackNum = mkv.tracks.firstOrNull { it.trackType == 1 }?.trackNumber ?: 0L
                    MediaSegmentIndex.fromMkvCues(mkv.cues, inspectRes.durationMs, vTrackNum)
                } else {
                    // Never scan or burst-probe at startup over WS; uniform segments + staggered post-start anchor warmup.
                    MediaSegmentIndex.uniform(inspectRes.durationMs)
                }
            }
            else -> {
                val mp4 = loadOrGetMp4Meta(deviceId, session, filePath, meta)
                if (mp4 != null && mp4.keyframeTimesUs.isNotEmpty()) {
                    MediaSegmentIndex.fromKeyframeTimesUs(mp4.keyframeTimesUs, inspectRes.durationMs)
                } else {
                    MediaSegmentIndex.uniform(inspectRes.durationMs)
                }
            }
        }
        val nonEmpty = built.ifEmpty { MediaSegmentIndex.uniform(inspectRes.durationMs.coerceAtLeast(4000L)) }
        synchronized(cacheLock) { segmentCache[key] = nonEmpty }
        probeCache.putSegments(probePath, meta.size, meta.lastModified, nonEmpty)
        return nonEmpty
    }

    fun warmDirectPlayHead(deviceId: String, session: RemoteHostSession, filePath: String) {
        val meta = session.stat(filePath) ?: return
        if (meta.isDirectory || meta.size <= 0L) return
        val cache = getOrCreateBlockCache(deviceId, session, filePath, meta)
        cache.warmBlocksAsync(fromBlock = 0L, count = 3)
    }

    fun prewarmRemuxStartup(
        deviceId: String,
        session: RemoteHostSession,
        filePath: String,
        startSec: Double,
        audioOrdinal: Int,
        copyAudioDirectly: Boolean,
        segments: List<MediaSegmentEntry>,
    ) {
        if (segments.isEmpty()) return
        val meta = session.stat(filePath) ?: return
        val targetUs = (startSec.coerceAtLeast(0.0) * 1_000_000.0).toLong()
        val seqIdx = if (targetUs <= 50_000L) {
            0
        } else {
            val found = segments.indexOfFirst { targetUs < it.endUs }
            (if (found >= 0) found else segments.lastIndex).coerceIn(0, segments.lastIndex)
        }
        scheduleNextSegmentPrefetch(
            deviceId = deviceId,
            session = session,
            filePath = filePath,
            meta = meta,
            segments = segments,
            nextSeqIndex = seqIdx,
            mode = PlaybackMode.REMUX,
            audioOrdinal = audioOrdinal,
            copyAudioDirectly = copyAudioDirectly,
            audioDelayMs = 0,
        )
    }

    private fun streamKeyFor(deviceId: String, session: RemoteHostSession, filePath: String): String =
        "$deviceId|$filePath|${System.identityHashCode(session)}"

    private fun currentStreamEpoch(streamKey: String): Long =
        streamEpochByStream.getOrPut(streamKey) { java.util.concurrent.atomic.AtomicLong(0L) }.get()

    fun noteRequestedSegment(
        deviceId: String,
        session: RemoteHostSession,
        filePath: String,
        seqIndex: Int,
    ) {
        val streamKey = streamKeyFor(deviceId, session, filePath)
        val prev = lastRequestedSeqByStream.put(streamKey, seqIndex)
        if (prev != null && (seqIndex < prev || seqIndex - prev > 3)) {
            streamEpochByStream.getOrPut(streamKey) { java.util.concurrent.atomic.AtomicLong(0L) }.incrementAndGet()
            val meta = session.stat(filePath) ?: return
            getOrCreateBlockCache(deviceId, session, filePath, meta).cancelStalePrefetches()
        }
        // Trigger background MKV cluster anchor discovery only after initial playback is underway
        if (seqIndex >= 1) {
            val meta = session.stat(filePath) ?: return
            val mkv = loadOrGetMkvMeta(deviceId, session, filePath, meta)
            if (mkv != null && mkv.cues.isEmpty() && meta.size > 32L * 1024L * 1024L) {
                val blockCache = getOrCreateBlockCache(deviceId, session, filePath, meta)
                warmUpClusterAnchorsAsync(session, blockCache, mkv, meta.size)
            }
        }
    }

    private fun warmUpClusterAnchorsAsync(
        session: RemoteHostSession,
        blockCache: RemoteFileBlockCache,
        mkv: MkvContainerMeta,
        fileSize: Long,
    ) {
        if (!blockCache.markWarmupStarted()) return
        val span = fileSize - mkv.segmentDataOffset
        if (span <= 8L * 1024L * 1024L) return
        val initialEpoch = blockCache.currentSeekEpoch()
        val probeLen = 96L * 1024L
        val fractions = intArrayOf(20, 40, 60, 80, 10, 30, 50, 70, 90)
        runCatching {
            prefetchExecutor.execute {
                var idx = 0
                while (idx < fractions.size) {
                    if (!blockCache.matchesSession(session) || blockCache.currentSeekEpoch() != initialEpoch) break
                    val futures = ArrayList<CompletableFuture<Void>>(2)
                    for (slot in 0 until 2) {
                        if (idx >= fractions.size) break
                        val pct = fractions[idx++]
                        val probeStart = (mkv.segmentDataOffset + (span * pct) / 100L)
                            .coerceIn(mkv.segmentDataOffset, (fileSize - probeLen).coerceAtLeast(mkv.segmentDataOffset))
                        val probeEnd = minOf(fileSize - 1L, probeStart + probeLen - 1L)
                        val f = runCatching {
                            session.readRangeAsync(blockCache.filePath, probeStart, probeEnd, urgent = false)
                                .thenAccept { bytes ->
                                    if (bytes != null && bytes.size >= 16) {
                                        val found = findValidClusterInBuffer(bytes, probeStart, mkv.timecodeScaleNs, fileSize)
                                        if (found != null) {
                                            blockCache.recordCluster(found.second / 1_000L, found.first)
                                        }
                                    }
                                }
                        }.getOrNull()
                        if (f != null) futures.add(f)
                    }
                    for (f in futures) {
                        runCatching { f.get(4_000L, TimeUnit.MILLISECONDS) }
                    }
                }
            }
        }
    }

    fun buildFmp4Init(
        deviceId: String,
        session: RemoteHostSession,
        filePath: String,
        mode: PlaybackMode,
        audioOrdinal: Int,
        copyAudioDirectly: Boolean,
        startSeq: Int = 0,
    ): ByteArray? {
        val meta = session.stat(filePath) ?: return null
        val inspectRes = inspect(deviceId, session, filePath) ?: return null
        val audioTrack = if (audioOrdinal >= 0) inspectRes.audioTracks.getOrNull(audioOrdinal) else null

        val audioCfg = if (audioTrack != null) {
            if (copyAudioDirectly) {
                val sr = audioTrack.sampleRate.coerceAtLeast(8000)
                val ch = audioTrack.channels.coerceIn(1, 2)
                val asc = audioTrack.codecPrivate?.takeIf { it.isNotEmpty() }
                    ?: Fmp4Muxer.buildAacAsc(sr, ch)
                Fmp4Muxer.AudioInitConfig(
                    mimeType = "audio/mp4a-latm",
                    sampleRate = sr,
                    channels = ch,
                    audioSpecificConfig = asc,
                    language = audioTrack.language.ifBlank { "und" },
                )
            } else {
                Fmp4Muxer.AudioInitConfig(
                    mimeType = "audio/mp4a-latm",
                    sampleRate = JellyfinMediaEngine.AAC_SAMPLE_RATE,
                    channels = JellyfinMediaEngine.AAC_CHANNELS,
                    audioSpecificConfig = Fmp4Muxer.buildAacAsc(
                        JellyfinMediaEngine.AAC_SAMPLE_RATE,
                        JellyfinMediaEngine.AAC_CHANNELS,
                    ),
                    language = audioTrack.language.ifBlank { "und" },
                )
            }
        } else {
            null
        }

        val videoCfg = if (mode == PlaybackMode.TRANSCODE) {
            val srcW = (inspectRes.videoTrack?.width ?: inspectRes.width).takeIf { it > 0 } ?: 1280
            val srcH = (inspectRes.videoTrack?.height ?: inspectRes.height).takeIf { it > 0 } ?: 720
            val (outW, outH) = computeTranscodeSize(srcW, srcH)
            val avcC = getOrProbeH264AvcC(outW, outH) ?: return null
            Fmp4Muxer.VideoInitConfig(
                mimeType = MediaFormat.MIMETYPE_VIDEO_AVC,
                width = outW,
                height = outH,
                codecPrivate = avcC,
                bitDepth = 8,
            )
        } else {
            val vt = inspectRes.videoTrack ?: return null
            val blockCache = getOrCreateBlockCache(deviceId, session, filePath, meta)
            val priv = vt.codecPrivate ?: probeExtractorVideoCsd(blockCache)
            if (priv == null || priv.isEmpty()) return null
            Fmp4Muxer.VideoInitConfig(
                mimeType = vt.mimeType,
                width = vt.width.coerceAtLeast(16),
                height = vt.height.coerceAtLeast(16),
                codecPrivate = priv,
                bitDepth = vt.bitDepth,
            )
        }

        val initBytes = Fmp4Muxer.buildInitSegment(
            video = videoCfg,
            audio = audioCfg,
            durationMs = inspectRes.durationMs,
        )
        // Pre-warm target start segment (and next) on REMUX while browser appends init.mp4 into SourceBuffer
        if (mode == PlaybackMode.REMUX) {
            val segments = getSegments(deviceId, session, filePath)
            if (segments.isNotEmpty()) {
                val safeSeq = startSeq.coerceIn(0, segments.lastIndex)
                scheduleNextSegmentPrefetch(
                    deviceId = deviceId,
                    session = session,
                    filePath = filePath,
                    meta = meta,
                    segments = segments,
                    nextSeqIndex = safeSeq,
                    mode = mode,
                    audioOrdinal = audioOrdinal,
                    copyAudioDirectly = copyAudioDirectly,
                    audioDelayMs = 0,
                )
                if (safeSeq + 1 < segments.size) {
                    scheduleNextSegmentPrefetch(
                        deviceId = deviceId,
                        session = session,
                        filePath = filePath,
                        meta = meta,
                        segments = segments,
                        nextSeqIndex = safeSeq + 1,
                        mode = mode,
                        audioOrdinal = audioOrdinal,
                        copyAudioDirectly = copyAudioDirectly,
                        audioDelayMs = 0,
                    )
                }
            }
        }
        return initBytes
    }

    fun readCachedRange(
        deviceId: String,
        session: RemoteHostSession,
        filePath: String,
        meta: RemoteFileMeta,
        offset: Long,
        length: Int,
    ): ByteArray? {
        if (length <= 0 || offset < 0L || offset >= meta.size) return ByteArray(0)
        val cache = getOrCreateBlockCache(deviceId, session, filePath, meta)
        val clampedLen = minOf(length.toLong(), meta.size - offset).toInt()
        val buf = ByteArray(clampedLen)
        var total = 0
        return try {
            while (total < clampedLen) {
                val n = cache.readAt(offset + total, buf, total, clampedLen - total)
                if (n <= 0) break
                total += n
            }
            if (total == clampedLen) buf else buf.copyOf(total)
        } catch (_: Throwable) {
            null
        }
    }

    private fun segmentCacheKey(
        deviceId: String,
        session: RemoteHostSession,
        filePath: String,
        meta: RemoteFileMeta,
        seqIndex: Int,
        mode: PlaybackMode,
        audioOrdinal: Int,
        copyAudioDirectly: Boolean,
        audioDelayMs: Int,
    ): String = "$deviceId|$filePath|${meta.size}|${meta.lastModified}|${System.identityHashCode(session)}|$seqIndex|${mode.name}|$audioOrdinal|$copyAudioDirectly|$audioDelayMs"

    fun buildFmp4Segment(
        deviceId: String,
        session: RemoteHostSession,
        filePath: String,
        seqIndex: Int,
        mode: PlaybackMode,
        audioOrdinal: Int,
        copyAudioDirectly: Boolean,
        audioDelayMs: Int = 0,
    ): ByteArray? {
        val meta = session.stat(filePath) ?: return null
        val segments = getSegments(deviceId, session, filePath)
        val seg = segments.getOrNull(seqIndex) ?: return null
        val segKey = segmentCacheKey(deviceId, session, filePath, meta, seqIndex, mode, audioOrdinal, copyAudioDirectly, audioDelayMs)

        synchronized(cacheLock) {
            segmentByteCache[segKey]?.let { cached ->
                if (mode == PlaybackMode.REMUX && seqIndex + 1 < segments.size) {
                    scheduleNextSegmentPrefetch(deviceId, session, filePath, meta, segments, seqIndex + 1, mode, audioOrdinal, copyAudioDirectly, audioDelayMs)
                }
                return cached
            }
        }

        val inspectRes = inspect(deviceId, session, filePath) ?: return null
        val audioTrack = if (audioOrdinal >= 0) inspectRes.audioTracks.getOrNull(audioOrdinal) else null
        val isLast = seqIndex >= segments.lastIndex
        val blockCache = getOrCreateBlockCache(deviceId, session, filePath, meta)
        val mkv = loadOrGetMkvMeta(deviceId, session, filePath, meta)

        val built = buildOrJoinSegment(
            segKey = segKey,
            blockCache = blockCache,
            mkv = mkv,
            inspectRes = inspectRes,
            seg = seg,
            isLast = isLast,
            mode = mode,
            audioTrack = audioTrack,
            copyAudioDirectly = copyAudioDirectly,
            audioDelayMs = audioDelayMs,
        )

        if (built != null && mode == PlaybackMode.REMUX) {
            if (seqIndex + 1 < segments.size) {
                scheduleNextSegmentPrefetch(deviceId, session, filePath, meta, segments, seqIndex + 1, mode, audioOrdinal, copyAudioDirectly, audioDelayMs)
            }
            if (seqIndex + 2 < segments.size) {
                scheduleNextSegmentPrefetch(deviceId, session, filePath, meta, segments, seqIndex + 2, mode, audioOrdinal, copyAudioDirectly, audioDelayMs)
            }
        }
        return built
    }

    private fun buildOrJoinSegment(
        segKey: String,
        blockCache: RemoteFileBlockCache,
        mkv: MkvContainerMeta?,
        inspectRes: MediaInspectResult,
        seg: MediaSegmentEntry,
        isLast: Boolean,
        mode: PlaybackMode,
        audioTrack: MediaAudioTrackInfo?,
        copyAudioDirectly: Boolean,
        audioDelayMs: Int,
    ): ByteArray? {
        synchronized(cacheLock) {
            segmentByteCache[segKey]?.let { return it }
        }
        val created = CompletableFuture<ByteArray?>()
        val existing = inFlightSegments.putIfAbsent(segKey, created)
        if (existing != null) {
            return runCatching { existing.get(25_000L, TimeUnit.MILLISECONDS) }.getOrNull()
        }
        return try {
            val result = if (mode == PlaybackMode.TRANSCODE) {
                buildTranscodeSegment(blockCache, mkv, inspectRes, seg, isLast, audioTrack, copyAudioDirectly, audioDelayMs)
            } else {
                buildRemuxSegment(blockCache, mkv, inspectRes, seg, isLast, audioTrack, copyAudioDirectly, audioDelayMs)
            }
            if (result != null && result.isNotEmpty() && result.size <= 24 * 1024 * 1024) {
                synchronized(cacheLock) { segmentByteCache[segKey] = result }
            }
            created.complete(result)
            result
        } catch (t: Throwable) {
            created.complete(null)
            null
        } finally {
            inFlightSegments.remove(segKey, created)
        }
    }

    private fun scheduleNextSegmentPrefetch(
        deviceId: String,
        session: RemoteHostSession,
        filePath: String,
        meta: RemoteFileMeta,
        segments: List<MediaSegmentEntry>,
        nextSeqIndex: Int,
        mode: PlaybackMode,
        audioOrdinal: Int,
        copyAudioDirectly: Boolean,
        audioDelayMs: Int,
    ) {
        if (nextSeqIndex !in segments.indices) return
        val nextKey = segmentCacheKey(deviceId, session, filePath, meta, nextSeqIndex, mode, audioOrdinal, copyAudioDirectly, audioDelayMs)
        synchronized(cacheLock) {
            if (segmentByteCache.containsKey(nextKey)) return
        }
        if (inFlightSegments.containsKey(nextKey)) return
        val inspectRes = inspect(deviceId, session, filePath) ?: return
        val audioTrack = if (audioOrdinal >= 0) inspectRes.audioTracks.getOrNull(audioOrdinal) else null
        val nextSeg = segments[nextSeqIndex]
        val isLast = nextSeqIndex >= segments.lastIndex
        val blockCache = getOrCreateBlockCache(deviceId, session, filePath, meta)
        val mkv = loadOrGetMkvMeta(deviceId, session, filePath, meta)
        val streamKey = streamKeyFor(deviceId, session, filePath)
        val capturedEpoch = currentStreamEpoch(streamKey)

        runCatching {
            prefetchExecutor.execute {
                if (!blockCache.matchesSession(session)) return@execute
                if (currentStreamEpoch(streamKey) != capturedEpoch) return@execute
                buildOrJoinSegment(
                    segKey = nextKey,
                    blockCache = blockCache,
                    mkv = mkv,
                    inspectRes = inspectRes,
                    seg = nextSeg,
                    isLast = isLast,
                    mode = mode,
                    audioTrack = audioTrack,
                    copyAudioDirectly = copyAudioDirectly,
                    audioDelayMs = audioDelayMs,
                )
            }
        }
    }

    fun streamAudioAsWav(
        deviceId: String,
        session: RemoteHostSession,
        filePath: String,
        trackIndex: Int?,
        startSeconds: Double,
        output: OutputStream,
        trackNumber: Long?,
        audioOrdinal: Int?,
    ): Boolean {
        val meta = session.stat(filePath) ?: return false
        if (meta.isDirectory) return false
        val blockCache = getOrCreateBlockCache(deviceId, session, filePath, meta)

        if (trackNumber != null && trackNumber > 0L) {
            val mkvOk = tryStreamMkvDirect(
                deviceId = deviceId,
                session = session,
                filePath = filePath,
                fileMeta = meta,
                blockCache = blockCache,
                trackIndex = trackIndex,
                trackNumber = trackNumber,
                audioOrdinal = audioOrdinal,
                startSeconds = startSeconds,
                output = output,
            )
            if (mkvOk) return true
        }

        val extractorOk = streamViaExtractor(
            blockCache = blockCache,
            trackIndex = trackIndex,
            audioOrdinal = audioOrdinal,
            startSeconds = startSeconds,
            output = output,
        )
        if (extractorOk) return true

        return tryStreamMkvDirect(
            deviceId = deviceId,
            session = session,
            filePath = filePath,
            fileMeta = meta,
            blockCache = blockCache,
            trackIndex = trackIndex,
            trackNumber = trackNumber,
            audioOrdinal = audioOrdinal,
            startSeconds = startSeconds,
            output = output,
        )
    }

    fun streamCompatVideoAsWebm(
        deviceId: String,
        session: RemoteHostSession,
        filePath: String,
        startSeconds: Double,
        output: OutputStream,
    ): Boolean {
        val meta = session.stat(filePath) ?: return false
        if (meta.isDirectory) return false
        val blockCache = getOrCreateBlockCache(deviceId, session, filePath, meta)
        val dataSource = RemoteMediaDataSource(blockCache)
        return VideoCompatTranscoder.streamWebmFromDataSource(dataSource, startSeconds, output)
    }

    fun extractSubtitlesAsVtt(
        deviceId: String,
        session: RemoteHostSession,
        filePath: String,
        trackNumber: Long?,
        externalSubPath: String?,
    ): String? {
        if (!externalSubPath.isNullOrBlank()) {
            val subMeta = session.stat(externalSubPath) ?: return null
            if (subMeta.isDirectory || subMeta.size <= 0L) return null
            val subCache = getOrCreateBlockCache(deviceId, session, externalSubPath, subMeta)
            val maxBytes = minOf(subMeta.size, 4L * 1024L * 1024L).toInt()
            val buf = ByteArray(maxBytes)
            var totalRead = 0
            while (totalRead < maxBytes) {
                val n = runCatching {
                    subCache.readAt(totalRead.toLong(), buf, totalRead, maxBytes - totalRead)
                }.getOrDefault(-1)
                if (n <= 0) break
                totalRead += n
            }
            if (totalRead <= 0) return null
            val ext = subMeta.name.substringAfterLast('.', "srt")
            return ContainerInspector.convertSrtOrAssToVtt(String(buf, 0, totalRead, Charsets.UTF_8), ext)
        }

        val targetTrack = trackNumber ?: return null
        val fileMeta = session.stat(filePath) ?: return null
        if (fileMeta.isDirectory) return null
        val mkv = loadOrGetMkvMeta(deviceId, session, filePath, fileMeta) ?: return null
        val blockCache = getOrCreateBlockCache(deviceId, session, filePath, fileMeta)
        return try {
            RemoteCachedChannel(blockCache).use { ch ->
                ContainerInspector.extractMkvSubtitlesAsVtt(ch, mkv, targetTrack)
            }
        } catch (_: Throwable) {
            null
        }
    }

    private fun tryStreamMkvDirect(
        deviceId: String,
        session: RemoteHostSession,
        filePath: String,
        fileMeta: RemoteFileMeta,
        blockCache: RemoteFileBlockCache,
        trackIndex: Int?,
        trackNumber: Long?,
        audioOrdinal: Int?,
        startSeconds: Double,
        output: OutputStream,
    ): Boolean {
        val key = metaCacheKey(deviceId, filePath, fileMeta)
        return try {
            RemoteCachedChannel(blockCache).use { ch ->
                val baseMeta = getCachedMkvMeta(key)
                    ?: ContainerInspector.parseMkvMeta(ch)?.also { putCachedMkvMeta(key, it) }
                    ?: return false
                // If Cues are absent and seeking past t=0, perform O(log N) binary search Cluster lookup
                // and pass a synthetic single cue point so MkvAudioDemuxer doesn't linearly walk the file.
                val effectiveMeta = if (baseMeta.cues.isEmpty() && startSeconds > 0.05) {
                    val targetUs = (startSeconds * 1_000_000.0).toLong()
                    val (offset, tsNs) = findMkvSeekOffsetBinary(ch, baseMeta, targetUs, ch.size(), blockCache)
                    baseMeta.copy(
                        cues = listOf(
                            MkvCuePoint(
                                timeNs = tsNs,
                                clusterOffsetInSegment = (offset - baseMeta.segmentDataOffset).coerceAtLeast(0L),
                            )
                        )
                    )
                } else {
                    baseMeta
                }
                MkvAudioDemuxer.streamAudioAsWav(
                    channel = ch,
                    meta = effectiveMeta,
                    trackIndex = trackIndex,
                    startSeconds = startSeconds,
                    output = output,
                    isMimeDecodable = ::isMimeDecodable,
                    trackNumber = trackNumber,
                    audioOrdinal = audioOrdinal,
                )
            }
        } catch (_: Throwable) {
            false
        }
    }

    private fun buildRemuxSegment(
        blockCache: RemoteFileBlockCache,
        mkv: MkvContainerMeta?,
        inspectRes: MediaInspectResult,
        seg: MediaSegmentEntry,
        isLast: Boolean,
        audioTrack: MediaAudioTrackInfo?,
        copyAudioDirectly: Boolean,
        audioDelayMs: Int,
    ): ByteArray? {
        val vt = inspectRes.videoTrack ?: return null
        val singlePass = if (mkv != null) {
            RemoteCachedChannel(blockCache).use { ch ->
                readMkvSegmentVideoAndAudio(
                    channel = ch,
                    blockCache = blockCache,
                    meta = mkv,
                    vt = vt,
                    seg = seg,
                    isLast = isLast,
                    audioTrack = audioTrack,
                    copyAudioDirectly = copyAudioDirectly,
                    audioDelayMs = audioDelayMs,
                )
            }
        } else {
            MkvSinglePassResult(
                videoFrames = readExtractorVideoSegment(blockCache, vt, seg, isLast),
                audioPackets = emptyList(),
                audioComplete = false,
            )
        }

        val rawVideoFrames = singlePass.videoFrames
        if (rawVideoFrames.isEmpty()) return null

        val fps = vt.fps.coerceIn(10.0, 120.0)
        val fallbackFrameDurUs = (1_000_000.0 / fps).toLong().coerceAtLeast(8_000L)
        val minVideoPtsUs = rawVideoFrames.minOf { it.ptsUs }
        val maxVideoEndUs = maxOf(
            seg.endUs,
            singlePass.actualVideoEndUs.takeIf { it > seg.endUs } ?: (rawVideoFrames.maxOf { it.ptsUs } + fallbackFrameDurUs),
        )
        val effVideoSegEndUs = if (!isLast) maxVideoEndUs else null
        val (videoBaseTicks, videoSamples) = Fmp4Muxer.computeVideoSamples(
            rawFrames = rawVideoFrames,
            fallbackFrameDurationUs = fallbackFrameDurUs,
            segmentEndUs = effVideoSegEndUs,
        )

        val effAudioStartUs = if (seg.index > 0 && minVideoPtsUs > seg.startUs + 250_000L) {
            minVideoPtsUs
        } else {
            seg.startUs
        }
        val effAudioEndUs = if (!isLast) {
            maxOf(effAudioStartUs + 100_000L, maxVideoEndUs)
        } else {
            maxOf(effAudioStartUs + 100_000L, rawVideoFrames.maxOf { it.ptsUs } + fallbackFrameDurUs)
        }

        val (audioBaseTicks, audioSamples) = if (audioTrack != null) {
            buildSegmentAudio(
                blockCache = blockCache,
                mkv = mkv,
                audioTrack = audioTrack,
                segStartUs = effAudioStartUs,
                segEndUs = effAudioEndUs,
                copyDirectly = copyAudioDirectly,
                audioDelayMs = audioDelayMs,
                preExtractedPkts = if (singlePass.audioComplete && effAudioStartUs == seg.startUs) singlePass.audioPackets else null,
            )
        } else {
            0L to emptyList()
        }

        return Fmp4Muxer.buildMediaSegment(
            sequenceNumber = seg.index + 1,
            videoBaseDecodeTimeTicks = videoBaseTicks,
            videoSamples = videoSamples,
            audioBaseDecodeTimeTicks = audioBaseTicks,
            audioSamples = audioSamples,
        )
    }

    private fun buildTranscodeSegment(
        blockCache: RemoteFileBlockCache,
        mkv: MkvContainerMeta?,
        inspectRes: MediaInspectResult,
        seg: MediaSegmentEntry,
        isLast: Boolean,
        audioTrack: MediaAudioTrackInfo?,
        copyAudioDirectly: Boolean,
        audioDelayMs: Int,
    ): ByteArray? {
        val rawFrames = transcodeVideoSegmentWithGpu(blockCache, inspectRes, seg, isLast)
        if (rawFrames.isEmpty()) return null

        val fps = (inspectRes.videoTrack?.fps ?: 24.0).coerceIn(12.0, 60.0)
        val fallbackFrameDurUs = (1_000_000.0 / fps).toLong().coerceAtLeast(10_000L)
        val (videoBaseTicks, videoSamples) = Fmp4Muxer.computeVideoSamples(
            rawFrames = rawFrames,
            fallbackFrameDurationUs = fallbackFrameDurUs,
            segmentEndUs = if (!isLast) seg.endUs else null,
        )

        val (audioBaseTicks, audioSamples) = if (audioTrack != null) {
            buildSegmentAudio(
                blockCache = blockCache,
                mkv = mkv,
                audioTrack = audioTrack,
                segStartUs = seg.startUs,
                segEndUs = seg.endUs,
                copyDirectly = copyAudioDirectly,
                audioDelayMs = audioDelayMs,
            )
        } else {
            0L to emptyList()
        }

        return Fmp4Muxer.buildMediaSegment(
            sequenceNumber = seg.index + 1,
            videoBaseDecodeTimeTicks = videoBaseTicks,
            videoSamples = videoSamples,
            audioBaseDecodeTimeTicks = audioBaseTicks,
            audioSamples = audioSamples,
        )
    }

    private data class MkvSinglePassResult(
        val videoFrames: List<Fmp4Muxer.RawVideoFrame>,
        val audioPackets: List<EncodedAudioPkt>,
        val audioComplete: Boolean,
        val actualVideoEndUs: Long = 0L,
    )

    private fun readMkvSegmentVideoAndAudio(
        channel: SeekableByteChannel,
        blockCache: RemoteFileBlockCache,
        meta: MkvContainerMeta,
        vt: MediaVideoTrackInfo,
        seg: MediaSegmentEntry,
        isLast: Boolean,
        audioTrack: MediaAudioTrackInfo?,
        copyAudioDirectly: Boolean,
        audioDelayMs: Int,
    ): MkvSinglePassResult {
        val fileSize = channel.size()
        val mkvAudioTrack = if (audioTrack != null && audioDelayMs == 0) {
            meta.tracks.firstOrNull {
                it.trackType == 2 && (audioTrack.trackNumber > 0L && it.trackNumber == audioTrack.trackNumber)
            } ?: meta.tracks.filter { it.trackType == 2 }.getOrNull(audioTrack.index)
        } else null

        val memoOffset = blockCache.getSegOffset(seg.index)
        val cueOffset = when {
            seg.clusterOffsetInSegment >= 0L ->
                (meta.segmentDataOffset + seg.clusterOffsetInSegment).coerceIn(meta.segmentDataOffset, fileSize)
            memoOffset != null ->
                memoOffset.coerceIn(meta.segmentDataOffset, fileSize)
            else -> -1L
        }

        val startOffset = when {
            cueOffset >= 0L && (copyAudioDirectly || seg.index == 0 || mkvAudioTrack == null) ->
                cueOffset
            cueOffset >= 0L -> {
                // Keep non-copy audio warmup bounded to <= 1.5 MB before cueOffset instead of jumping 15-30 MB back to cue[k-1]
                val discovered = blockCache.lookupDiscoveredCluster((seg.startUs - 340_000L).coerceAtLeast(0L))
                    ?.takeIf { (tsUs, off) ->
                        seg.startUs - tsUs <= 2_500_000L && off < cueOffset && (cueOffset - off) <= 1_536L * 1024L
                    }?.second
                if (discovered != null) {
                    discovered.coerceIn(meta.segmentDataOffset, fileSize)
                } else {
                    val prevCueOff = if (meta.cues.isNotEmpty() && seg.startUs > 50_000L) {
                        MkvAudioDemuxer.findSeekOffsetPublic(channel, meta, (seg.startUs - 400_000L).coerceAtLeast(0L), fileSize)
                    } else {
                        -1L
                    }
                    if (prevCueOff in meta.segmentDataOffset until cueOffset && (cueOffset - prevCueOff) <= 1_536L * 1024L) {
                        prevCueOff
                    } else {
                        cueOffset
                    }
                }
            }
            seg.startUs > 50_000L && meta.cues.isNotEmpty() -> {
                val lookbackUs = if (!copyAudioDirectly && mkvAudioTrack != null && seg.index > 0) 400_000L else 100_000L
                MkvAudioDemuxer.findSeekOffsetPublic(channel, meta, (seg.startUs - lookbackUs).coerceAtLeast(0L), fileSize)
            }
            seg.startUs > 50_000L ->
                findMkvSeekOffsetBinary(channel, meta, seg.startUs, fileSize, blockCache).first
            else -> meta.segmentDataOffset
        }

        val videoTrackNum = vt.trackNumber
        val videoStrip = vt.headerStripBytes
        val outVideo = ArrayList<Fmp4Muxer.RawVideoFrame>(160)
        val outAudio = if (mkvAudioTrack != null) ArrayList<EncodedAudioPkt>(240) else null
        val audioTrackNum = mkvAudioTrack?.trackNumber ?: -1L
        val audioStrip = mkvAudioTrack?.headerStripBytes
        val audioFrameDurUs = if (mkvAudioTrack != null) MkvAudioDemuxer.audioFrameDurationUsPublic(mkvAudioTrack) else 0L
        val audioFromUs = if (copyAudioDirectly) (seg.startUs - 20_000L).coerceAtLeast(0L) else (seg.startUs - 340_000L).coerceAtLeast(0L)
        var audioStopUs = if (copyAudioDirectly) seg.endUs + 30_000L else seg.endUs + 125_000L
        var actualVideoEndUs = 0L

        var videoStarted = seg.index == 0
        var videoStopped = false
        var audioStopped = mkvAudioTrack == null
        var scanPos = startOffset

        fun handleAudioBlock(dataOffset: Long, size: Long, clusterTs: Long) {
            val dest = outAudio ?: return
            if (audioStopped) return
            val frames = MkvAudioDemuxer.extractLacedFramesPublic(channel, dataOffset, size, audioTrackNum, audioStrip) ?: return
            val basePtsUs = ((clusterTs + frames.first) * meta.timecodeScaleNs) / 1_000L
            // Keep collecting audio past seg.endUs until videoStopped determines the true GOP boundary
            if (videoStopped && basePtsUs > audioStopUs) {
                audioStopped = true
                return
            }
            frames.second.forEachIndexed { idx, bytes ->
                val pts = (basePtsUs + idx * audioFrameDurUs).coerceAtLeast(0L)
                if (pts >= audioFromUs && (!videoStopped || pts <= audioStopUs)) {
                    dest.add(EncodedAudioPkt(pts, bytes))
                }
            }
        }

        val blockScratch = ByteArray(16)

        fun processBlock(dataOffset: Long, size: Long, clusterTs: Long, forceKeyFrame: Boolean) {
            if (size < 4L || size > 16L * 1024L * 1024L) return
            val headLen = blockCache.readExact(dataOffset, blockScratch, 0, min(16L, size).toInt())
            if (headLen < 4) return
            val vint = parseVintFast(blockScratch, headLen) ?: return
            val headTrack = vint.first
            val beforeCueTarget = !videoStarted && cueOffset >= 0L && scanPos + 4096L < cueOffset

            if (headTrack == videoTrackNum && !videoStopped && !beforeCueTarget) {
                val hdrLen = vint.second + 3
                if (size <= hdrLen || vint.second + 2 >= headLen) return
                val relTs = ((blockScratch[vint.second].toInt() shl 8) or (blockScratch[vint.second + 1].toInt() and 0xFF)).toShort().toLong()
                val flags = blockScratch[vint.second + 2].toInt() and 0xFF
                val isKey = forceKeyFrame || ((flags and 0x80) != 0)
                val ptsUs = (((clusterTs + relTs) * meta.timecodeScaleNs) / 1_000L).coerceAtLeast(0L)
                if (!videoStarted && (!isKey || ptsUs < seg.startUs - 45_000L)) {
                    return
                }
                if (videoStarted && !isLast && isKey && ptsUs >= seg.endUs - 45_000L) {
                    videoStopped = true
                    actualVideoEndUs = ptsUs
                    audioStopUs = maxOf(
                        audioStopUs,
                        if (copyAudioDirectly) ptsUs + 30_000L else ptsUs + 140_000L,
                    )
                    blockCache.recordSegOffset(seg.index + 1, scanPos)
                    return
                }
                val payloadLen = (size - hdrLen).toInt()
                val strip = videoStrip
                val stripLen = strip?.size ?: 0
                val finalBytes = ByteArray(stripLen + payloadLen)
                if (strip != null && stripLen > 0) {
                    System.arraycopy(strip, 0, finalBytes, 0, stripLen)
                }
                val got = blockCache.readExact(dataOffset + hdrLen, finalBytes, stripLen, payloadLen)
                if (got < payloadLen) return
                videoStarted = true
                outVideo.add(normalizeVideoSampleBytes(Fmp4Muxer.RawVideoFrame(ptsUs = ptsUs, isKeyFrame = isKey, data = finalBytes), vt.mimeType))
            } else if (headTrack == audioTrackNum && mkvAudioTrack != null && !audioStopped) {
                handleAudioBlock(dataOffset, size, clusterTs)
            }
        }

        while (scanPos < fileSize && (!videoStopped || !audioStopped)) {
            val elem = ContainerInspector.readElementHeader(channel, scanPos) ?: break
            val elemEnd = if (elem.unknownSize) fileSize else min(fileSize, elem.dataOffset + elem.size)
            if (elem.id == 0x1F43B675L) { // Cluster
                var clusterTs = 0L
                var clusterRecorded = false
                var cPos = elem.dataOffset
                while (cPos < elemEnd && (!videoStopped || !audioStopped)) {
                    val child = ContainerInspector.readElementHeader(channel, cPos) ?: break
                    val childEnd = if (child.unknownSize) elemEnd else min(elemEnd, child.dataOffset + child.size)
                    when (child.id) {
                        0xE7L -> {
                            clusterTs = ContainerInspector.readUintPublic(channel, child.dataOffset, child.size.toInt())
                            if (!clusterRecorded) {
                                clusterRecorded = true
                                val clusterTsUs = (clusterTs * meta.timecodeScaleNs) / 1_000L
                                blockCache.recordCluster(clusterTsUs, scanPos)
                            }
                        }
                        0xA3L -> processBlock(child.dataOffset, child.size, clusterTs, forceKeyFrame = false)
                        0xA0L -> { // BlockGroup
                            var bPos = child.dataOffset
                            var blockDataOff = -1L
                            var blockSize = 0L
                            var hasRef = false
                            while (bPos < childEnd) {
                                val bc = ContainerInspector.readElementHeader(channel, bPos) ?: break
                                val bcEnd = if (bc.unknownSize) childEnd else min(childEnd, bc.dataOffset + bc.size)
                                when (bc.id) {
                                    0xA1L -> {
                                        blockDataOff = bc.dataOffset
                                        blockSize = bc.size
                                    }
                                    0xFBL -> hasRef = true
                                }
                                if (bc.unknownSize) break
                                bPos = bcEnd
                            }
                            if (blockDataOff >= 0L && blockSize > 0L) {
                                processBlock(blockDataOff, blockSize, clusterTs, forceKeyFrame = !hasRef)
                            }
                        }
                    }
                    if (child.unknownSize) break
                    cPos = childEnd
                }
            }
            if (elem.unknownSize) break
            scanPos = elemEnd
        }

        val collectedAudio = outAudio ?: emptyList()
        val audioComplete = if (mkvAudioTrack == null || audioDelayMs != 0 || collectedAudio.isEmpty()) {
            false
        } else if (copyAudioDirectly) {
            seg.index == 0 || startOffset == meta.segmentDataOffset || collectedAudio.first().ptsUs <= seg.startUs + 30_000L
        } else {
            seg.index == 0 ||
                startOffset == meta.segmentDataOffset ||
                collectedAudio.first().ptsUs <= seg.startUs - 280_000L ||
                (cueOffset >= 0L && startOffset >= cueOffset && collectedAudio.first().ptsUs <= seg.startUs + 40_000L)
        }
        return MkvSinglePassResult(outVideo, collectedAudio, audioComplete, actualVideoEndUs)
    }

    private fun parseVintFast(buf: ByteArray, len: Int): Pair<Long, Int>? {
        if (len <= 0) return null
        val first = buf[0].toInt() and 0xFF
        if (first == 0) return null
        var mask = 0x80
        var count = 1
        while (count <= 8 && (first and mask) == 0) {
            mask = mask ushr 1
            count++
        }
        if (count > 8 || count > len) return null
        var v = (first and (mask.inv() and 0xFF)).toLong()
        for (i in 1 until count) {
            v = (v shl 8) or (buf[i].toInt() and 0xFF).toLong()
        }
        return v to count
    }

    /**
     * Rate-proportional interpolation + binary-search Cluster locator for MKVs lacking a Cues index,
     * keeping remote seeks fast (2-4 compact probes) across 4-10 GB files over WebSocket.
     */
    private fun findMkvSeekOffsetBinary(
        channel: SeekableByteChannel,
        meta: MkvContainerMeta,
        targetUs: Long,
        fileSize: Long,
        blockCache: RemoteFileBlockCache? = null,
    ): Pair<Long, Long> {
        if (targetUs <= 50_000L || fileSize <= meta.segmentDataOffset + 256_000L) {
            return meta.segmentDataOffset to 0L
        }
        if (meta.cues.isNotEmpty()) {
            val offset = MkvAudioDemuxer.findSeekOffsetPublic(channel, meta, targetUs, fileSize)
            return offset to (targetUs * 1_000L)
        }

        val floorKnown = blockCache?.lookupDiscoveredCluster(targetUs)
        if (floorKnown != null && floorKnown.first >= targetUs - 2_000_000L && floorKnown.second >= meta.segmentDataOffset) {
            return floorKnown.second to (floorKnown.first * 1_000L)
        }

        val targetNs = targetUs * 1_000L
        val totalDurationNs = (meta.durationMs.coerceAtLeast(1L)) * 1_000_000L
        val bounds = blockCache?.lookupClusterBoundEntries(targetUs, meta.segmentDataOffset, fileSize, totalDurationNs)
            ?: longArrayOf(meta.segmentDataOffset, 0L, fileSize, totalDurationNs)
        var lo = bounds[0]
        var loTsNs = bounds[1]
        var hi = bounds[2]
        var hiTsNs = bounds[3]
        var bestOffset = floorKnown?.second?.takeIf { it in lo..hi } ?: lo
        var bestTsNs = if (floorKnown != null && bestOffset == floorKnown.second) floorKnown.first * 1_000L else loTsNs

        for (step in 0 until 18) {
            if (hi - lo <= RemoteFileBlockCache.BLOCK_SIZE) break
            val rawFrac = if (hiTsNs > loTsNs && targetNs in loTsNs..hiTsNs) {
                (targetNs - loTsNs).toDouble() / (hiTsNs - loTsNs).toDouble()
            } else {
                0.5
            }
            val useInterpolation = hiTsNs > loTsNs &&
                targetNs in loTsNs..hiTsNs &&
                (step == 0 || (step % 2 == 0 && rawFrac in 0.08..0.92))
            val probe = if (useInterpolation) {
                lo + ((hi - lo).toDouble() * rawFrac.coerceIn(0.05, 0.95)).toLong()
            } else {
                lo + (hi - lo) / 2L
            }

            var firstScanStart = -1L
            var lastScanEnd = -1L
            var found = if (blockCache != null && (hi - lo) > 2L * RemoteFileBlockCache.BLOCK_SIZE) {
                // Compact 384 KB urgent probe with bounded forward scan on initial interpolation step
                var res: Pair<Long, Long>? = null
                var scanStart = maxOf(lo, probe - 64L * 1024L)
                firstScanStart = scanStart
                val maxHops = if (step == 0) 3 else 1
                var hop = 0
                while (scanStart < hi && hop < maxHops) {
                    val scanLen = minOf(384L * 1024L, hi - scanStart).toInt()
                    if (scanLen < 12) break
                    lastScanEnd = scanStart + scanLen
                    val buf = runCatching { blockCache.probeCompactWindow(scanStart, scanLen) }.getOrNull()
                    if (buf != null && buf.size >= 12) {
                        res = findValidClusterInBuffer(buf, scanStart, meta.timecodeScaleNs, fileSize)
                        if (res != null) break
                    }
                    scanStart += (scanLen - 16).coerceAtLeast(1)
                    hop++
                }
                res
            } else {
                val blockBase = (probe / RemoteFileBlockCache.BLOCK_SIZE) * RemoteFileBlockCache.BLOCK_SIZE
                val windowStart = maxOf(lo, blockBase)
                val windowEnd = minOf(hi, blockBase + RemoteFileBlockCache.BLOCK_SIZE)
                lastScanEnd = windowEnd
                scanWindowForValidCluster(channel, meta, windowStart, windowEnd, fileSize)
            }

            if (found == null || found.first >= hi) {
                if (found == null && rawFrac > 0.65 && lastScanEnd in (lo + 1L) until hi) {
                    lo = lastScanEnd
                } else {
                    hi = if (firstScanStart in (lo + 1L) until probe) firstScanStart else probe
                }
                continue
            }
            val (cPos, cNs) = found
            blockCache?.recordCluster(cNs / 1_000L, cPos)
            if (cNs <= targetNs) {
                bestOffset = cPos
                bestTsNs = cNs
                lo = (cPos + 16L).coerceAtMost(hi)
                loTsNs = cNs
                if (targetNs - cNs <= 2_500_000_000L) break
            } else {
                hi = if (cPos >= hi - 64L && firstScanStart in (lo + 1L) until cPos) firstScanStart else cPos
                hiTsNs = cNs
            }
        }
        return bestOffset to bestTsNs
    }

    private fun findValidClusterInBuffer(
        buf: ByteArray,
        baseOffset: Long,
        timecodeScaleNs: Long,
        fileSize: Long,
    ): Pair<Long, Long>? {
        if (buf.size < 12) return null
        for (i in 0..(buf.size - 12)) {
            if (buf[i] == 0x1F.toByte() &&
                buf[i + 1] == 0x43.toByte() &&
                buf[i + 2] == 0xB6.toByte() &&
                buf[i + 3] == 0x75.toByte()
            ) {
                val header = parseEbmlHeaderFromBytes(buf, i) ?: continue
                val absPos = baseOffset + i.toLong()
                val elemSize = header.first
                val headerLen = header.second
                val unknownSize = elemSize < 0L
                if (!unknownSize && (elemSize < 8L || absPos + headerLen + elemSize > fileSize + 64L)) continue
                val bodyStart = i + headerLen
                val bodyEnd = if (unknownSize) buf.size else minOf(buf.size, bodyStart + elemSize.toInt())
                val ts = peekMkvClusterTimecodeInBuffer(buf, bodyStart, minOf(bodyEnd, bodyStart + 256)) ?: continue
                return absPos to (ts * timecodeScaleNs)
            }
        }
        return null
    }

    private fun parseEbmlHeaderFromBytes(buf: ByteArray, off: Int): Pair<Long, Int>? {
        if (off + 5 >= buf.size) return null
        // 4-byte ID already verified at off..off+3
        var pos = off + 4
        val first = buf[pos].toInt() and 0xFF
        if (first == 0) return null
        var mask = 0x80
        var numBytes = 1
        while (numBytes <= 8 && (first and mask) == 0) {
            mask = mask ushr 1
            numBytes++
        }
        if (numBytes > 8 || pos + numBytes > buf.size) return null
        var value = (first and (mask.inv() and 0xFF)).toLong()
        for (j in 1 until numBytes) {
            value = (value shl 8) or (buf[pos + j].toInt() and 0xFF).toLong()
        }
        val allOnes = (1L shl (7 * numBytes)) - 1L
        val size = if (value == allOnes) -1L else value
        return size to (4 + numBytes)
    }

    private fun peekMkvClusterTimecodeInBuffer(buf: ByteArray, start: Int, end: Int): Long? {
        var pos = start
        var limit = 0
        while (pos + 2 < end && limit++ < 8) {
            val idFirst = buf[pos].toInt() and 0xFF
            if (idFirst == 0) break
            var idMask = 0x80
            var idBytes = 1
            while (idBytes <= 4 && (idFirst and idMask) == 0) {
                idMask = idMask ushr 1
                idBytes++
            }
            if (idBytes > 4 || pos + idBytes >= end) break
            var id = 0L
            for (j in 0 until idBytes) {
                id = (id shl 8) or (buf[pos + j].toInt() and 0xFF).toLong()
            }
            pos += idBytes
            val szFirst = buf[pos].toInt() and 0xFF
            if (szFirst == 0) break
            var szMask = 0x80
            var szBytes = 1
            while (szBytes <= 8 && (szFirst and szMask) == 0) {
                szMask = szMask ushr 1
                szBytes++
            }
            if (szBytes > 8 || pos + szBytes > end) break
            var size = (szFirst and (szMask.inv() and 0xFF)).toLong()
            for (j in 1 until szBytes) {
                size = (size shl 8) or (buf[pos + j].toInt() and 0xFF).toLong()
            }
            pos += szBytes
            if (id == 0xE7L && size in 1..8 && pos + size.toInt() <= end) {
                var uint = 0L
                for (j in 0 until size.toInt()) {
                    uint = (uint shl 8) or (buf[pos + j].toInt() and 0xFF).toLong()
                }
                return uint
            }
            if (id == 0xA3L || id == 0xA0L) break
            pos += size.toInt().coerceAtLeast(0)
        }
        return null
    }

    private fun scanWindowForValidCluster(
        channel: SeekableByteChannel,
        meta: MkvContainerMeta,
        start: Long,
        end: Long,
        fileSize: Long,
    ): Pair<Long, Long>? {
        val windowLen = (end - start).coerceIn(0L, 600L * 1024L).toInt()
        if (windowLen < 12) return null
        val buf = ContainerInspector.readBytesPublic(channel, start, windowLen)
        return findValidClusterInBuffer(buf, start, meta.timecodeScaleNs, fileSize)
    }

    private fun peekMkvClusterTimecode(channel: SeekableByteChannel, start: Long, end: Long): Long? {
        var pos = start
        var limit = 0
        while (pos < end && limit++ < 8) {
            val child = ContainerInspector.readElementHeader(channel, pos) ?: break
            val childEnd = if (child.unknownSize) end else min(end, child.dataOffset + child.size)
            if (child.id == 0xE7L && child.size in 1..8) {
                return ContainerInspector.readUintPublic(channel, child.dataOffset, child.size.toInt())
            }
            if (child.id == 0xA3L || child.id == 0xA0L) break
            if (child.unknownSize) break
            pos = childEnd
        }
        return null
    }

    private fun normalizeVideoSampleBytes(frame: Fmp4Muxer.RawVideoFrame, mimeType: String): Fmp4Muxer.RawVideoFrame {
        val m = mimeType.lowercase(Locale.US)
        if ((m == "video/avc" || m == "video/hevc") && Fmp4Muxer.isAnnexB(frame.data)) {
            return frame.copy(data = Fmp4Muxer.annexBToLengthPrefixed(frame.data))
        }
        return frame
    }

    private fun readExtractorVideoSegment(
        blockCache: RemoteFileBlockCache,
        vt: MediaVideoTrackInfo,
        seg: MediaSegmentEntry,
        isLast: Boolean,
    ): List<Fmp4Muxer.RawVideoFrame> {
        val extractor = MediaExtractor()
        val ds = RemoteMediaDataSource(blockCache)
        val out = ArrayList<Fmp4Muxer.RawVideoFrame>(160)
        return try {
            extractor.setDataSource(ds)
            val vIdx = findVideoExtractorIndex(extractor, vt.extractorIndex) ?: return emptyList()
            extractor.selectTrack(vIdx)
            if (seg.startUs > 45_000L) {
                extractor.seekTo(seg.startUs + 5_000L, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
            }
            val buf = ByteBuffer.allocate(4 * 1024 * 1024)
            var started = seg.index == 0
            while (true) {
                buf.clear()
                val sz = extractor.readSampleData(buf, 0)
                if (sz < 0) break
                val ptsUs = extractor.sampleTime.coerceAtLeast(0L)
                val isKey = (extractor.sampleFlags and MediaExtractor.SAMPLE_FLAG_SYNC) != 0
                val bytes = ByteArray(sz)
                buf.position(0)
                buf.limit(sz)
                buf.get(bytes)

                if (!started) {
                    if (isKey && ptsUs >= seg.startUs - 45_000L) {
                        started = true
                        out.add(normalizeVideoSampleBytes(Fmp4Muxer.RawVideoFrame(ptsUs, true, bytes), vt.mimeType))
                    }
                } else {
                    if (!isLast && isKey && ptsUs >= seg.endUs - 45_000L) {
                        break
                    }
                    out.add(normalizeVideoSampleBytes(Fmp4Muxer.RawVideoFrame(ptsUs, isKey, bytes), vt.mimeType))
                }
                extractor.advance()
            }
            out
        } catch (_: Throwable) {
            emptyList()
        } finally {
            runCatching { extractor.release() }
        }
    }

    private fun transcodeVideoSegmentWithGpu(
        blockCache: RemoteFileBlockCache,
        inspectRes: MediaInspectResult,
        seg: MediaSegmentEntry,
        isLast: Boolean,
    ): List<Fmp4Muxer.RawVideoFrame> {
        val extractor = MediaExtractor()
        val ds = RemoteMediaDataSource(blockCache)
        var decoder: MediaCodec? = null
        var encoder: MediaCodec? = null
        var eglSurface: EglTranscodeSurface? = null

        return try {
            extractor.setDataSource(ds)
            val vIdx = findVideoExtractorIndex(extractor, inspectRes.videoTrack?.extractorIndex ?: -1) ?: return emptyList()
            val inFmt = extractor.getTrackFormat(vIdx)
            val inMime = inFmt.getString(MediaFormat.KEY_MIME)?.lowercase(Locale.US) ?: return emptyList()
            val srcW = (inspectRes.videoTrack?.width ?: inFmt.getIntegerOr(MediaFormat.KEY_WIDTH, 1280)).coerceAtLeast(16)
            val srcH = (inspectRes.videoTrack?.height ?: inFmt.getIntegerOr(MediaFormat.KEY_HEIGHT, 720)).coerceAtLeast(16)
            val fps = inFmt.getIntegerOr(MediaFormat.KEY_FRAME_RATE, 24).coerceIn(12, 60)
            val (outW, outH) = computeTranscodeSize(srcW, srcH)

            val bitrate = if (outW >= 1600) 5_500_000 else 3_200_000
            val encFmt = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, outW, outH).apply {
                setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
                setInteger(MediaFormat.KEY_BIT_RATE, bitrate)
                setInteger(MediaFormat.KEY_FRAME_RATE, fps)
                setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 6)
            }

            val enc = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC).apply {
                configure(encFmt, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            }
            encoder = enc
            val encInputSurface = enc.createInputSurface()
            eglSurface = EglTranscodeSurface(encInputSurface)
            enc.start()

            decoder = MediaCodec.createDecoderByType(inMime).apply {
                configure(inFmt, eglSurface.decoderOutputSurface, null, 0)
                start()
            }

            extractor.selectTrack(vIdx)
            if (seg.startUs > 45_000L) {
                extractor.seekTo(seg.startUs, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
            }

            val decInfo = MediaCodec.BufferInfo()
            val encInfo = MediaCodec.BufferInfo()
            val outFrames = ArrayList<Fmp4Muxer.RawVideoFrame>(160)
            var decInDone = false
            var decOutDone = false
            var encOutDone = false
            var signaledEos = false

            fun drainEncoder() {
                while (true) {
                    val idx = enc.dequeueOutputBuffer(encInfo, 0L)
                    if (idx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                        cacheAvcConfigFromFormat(outW, outH, enc.outputFormat)
                        continue
                    }
                    if (idx < 0) break
                    val buf = enc.getOutputBuffer(idx)
                    val isCfg = (encInfo.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) != 0
                    if (isCfg && buf != null && encInfo.size > 0) {
                        val cfgBytes = ByteArray(encInfo.size)
                        buf.position(encInfo.offset)
                        buf.limit(encInfo.offset + encInfo.size)
                        buf.get(cfgBytes)
                        synchronized(cacheLock) {
                            avcConfigCache["${outW}x${outH}"] = Fmp4Muxer.buildAvcCFromAnnexB(cfgBytes)
                        }
                    } else if (buf != null && encInfo.size > 0) {
                        val raw = ByteArray(encInfo.size)
                        buf.position(encInfo.offset)
                        buf.limit(encInfo.offset + encInfo.size)
                        buf.get(raw)
                        val avcc = if (Fmp4Muxer.isAnnexB(raw)) Fmp4Muxer.annexBToLengthPrefixed(raw) else raw
                        val isKey = (encInfo.flags and MediaCodec.BUFFER_FLAG_KEY_FRAME) != 0
                        outFrames.add(Fmp4Muxer.RawVideoFrame(encInfo.presentationTimeUs.coerceAtLeast(0L), isKey, avcc))
                    }
                    enc.releaseOutputBuffer(idx, false)
                    if ((encInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                        encOutDone = true
                        break
                    }
                }
            }

            while (!encOutDone) {
                if (!decInDone) {
                    val inIdx = decoder.dequeueInputBuffer(5_000L)
                    if (inIdx >= 0) {
                        val inBuf = decoder.getInputBuffer(inIdx)
                        if (inBuf != null) {
                            val sz = extractor.readSampleData(inBuf, 0)
                            val ptsUs = extractor.sampleTime
                            if (sz < 0 || (!isLast && ptsUs > seg.endUs + 600_000L)) {
                                decoder.queueInputBuffer(inIdx, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                                decInDone = true
                            } else {
                                decoder.queueInputBuffer(inIdx, 0, sz, ptsUs, 0)
                                extractor.advance()
                            }
                        }
                    }
                }

                if (!decOutDone) {
                    val decIdx = decoder.dequeueOutputBuffer(decInfo, 5_000L)
                    if (decIdx >= 0) {
                        val ptsUs = decInfo.presentationTimeUs
                        val inWindow = decInfo.size > 0 &&
                            ptsUs >= seg.startUs - 15_000L &&
                            (isLast || ptsUs < seg.endUs - 5_000L)
                        decoder.releaseOutputBuffer(decIdx, inWindow)
                        if (inWindow && eglSurface.awaitNewImage(1000L)) {
                            eglSurface.drawAndSwap(ptsUs.coerceAtLeast(0L) * 1_000L)
                        }
                        val hitEnd = (decInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0 ||
                            (!isLast && ptsUs >= seg.endUs - 5_000L)
                        if (hitEnd) {
                            decOutDone = true
                            if (!signaledEos) {
                                encoder.signalEndOfInputStream()
                                signaledEos = true
                            }
                        }
                    }
                }
                drainEncoder()
            }
            outFrames
        } catch (_: Throwable) {
            emptyList()
        } finally {
            runCatching { decoder?.stop() }
            runCatching { decoder?.release() }
            runCatching { eglSurface?.release() }
            runCatching { encoder?.stop() }
            runCatching { encoder?.release() }
            runCatching { extractor.release() }
        }
    }

    private fun buildSegmentAudio(
        blockCache: RemoteFileBlockCache,
        mkv: MkvContainerMeta?,
        audioTrack: MediaAudioTrackInfo,
        segStartUs: Long,
        segEndUs: Long,
        copyDirectly: Boolean,
        audioDelayMs: Int,
        preExtractedPkts: List<EncodedAudioPkt>? = null,
    ): Pair<Long, List<Fmp4Muxer.AudioSample>> {
        val delayUs = audioDelayMs.toLong() * 1_000L
        val srcStartUs = (segStartUs - delayUs).coerceAtLeast(0L)
        val srcEndUs = (segEndUs - delayUs).coerceAtLeast(srcStartUs + 20_000L)

        if (copyDirectly) {
            val sr = audioTrack.sampleRate.coerceAtLeast(8000)
            val packets = (preExtractedPkts ?: readRawAudioPackets(blockCache, mkv, audioTrack, srcStartUs, srcEndUs + 25_000L))
                .filter { it.ptsUs >= srcStartUs - 15_000L && it.ptsUs < srcEndUs - 5_000L }
            if (packets.isEmpty()) return 0L to emptyList()
            val basePtsUs = (packets.first().ptsUs + delayUs).coerceAtLeast(0L)
            val baseTicks = ((basePtsUs.toDouble() * sr) / 1_000_000.0).roundToLong()
            val samples = packets.map { pkt ->
                val clean = stripAdtsIfPresent(pkt.data)
                Fmp4Muxer.AudioSample(durationTicks = 1024L, data = clean)
            }
            return baseTicks to samples
        }

        val srTarget = JellyfinMediaEngine.AAC_SAMPLE_RATE
        val startAacFrame = ((segStartUs.toDouble() * srTarget) / 1_000_000.0 / 1024.0).roundToLong()
        val endAacFrame = ((segEndUs.toDouble() * srTarget) / 1_000_000.0 / 1024.0).roundToLong()
        val targetFrameCount = (endAacFrame - startAacFrame).coerceAtLeast(1L).toInt()
        val gridStartUs = ((startAacFrame * 1024.0 * 1_000_000.0) / srTarget).toLong()
        val alignedSrcStartUs = (gridStartUs - delayUs).coerceAtLeast(0L)
        val warmupSrcStartUs = (alignedSrcStartUs - 320_000L).coerceAtLeast(0L)
        val alignedSrcEndUs = (((endAacFrame * 1024.0 * 1_000_000.0) / srTarget).toLong() - delayUs + 120_000L)

        val pcm48Stereo = decodeAudioToStereo48kPcm(
            blockCache = blockCache,
            mkv = mkv,
            audioTrack = audioTrack,
            decodeFromUs = warmupSrcStartUs,
            targetStartUs = alignedSrcStartUs,
            targetSamplesCount = (targetFrameCount + 3) * 1024,
            includeOneWarmupFrame = startAacFrame > 0L,
            maxSourceEndUs = alignedSrcEndUs,
            preExtractedPkts = preExtractedPkts,
        )
        if (pcm48Stereo.isEmpty()) return 0L to emptyList()

        val encodedFrames = encodePcmToAacFrames(
            stereo48kPcm = pcm48Stereo,
            skipLeadingWarmupFrame = startAacFrame > 0L,
            targetFrameCount = targetFrameCount,
        )
        if (encodedFrames.isEmpty()) return 0L to emptyList()

        val baseTicks = startAacFrame * 1024L
        val samples = encodedFrames.map { Fmp4Muxer.AudioSample(durationTicks = 1024L, data = it) }
        return baseTicks to samples
    }

    private data class EncodedAudioPkt(val ptsUs: Long, val data: ByteArray)

    private fun readRawAudioPackets(
        blockCache: RemoteFileBlockCache,
        mkv: MkvContainerMeta?,
        audioTrack: MediaAudioTrackInfo,
        fromUs: Long,
        untilUs: Long,
    ): List<EncodedAudioPkt> {
        val out = mutableListOf<EncodedAudioPkt>()
        if (mkv != null) {
            val mkvTrack = mkv.tracks.firstOrNull {
                it.trackType == 2 && (audioTrack.trackNumber > 0L && it.trackNumber == audioTrack.trackNumber)
            } ?: mkv.tracks.filter { it.trackType == 2 }.getOrNull(audioTrack.index)
            if (mkvTrack != null) {
                RemoteCachedChannel(blockCache).use { ch ->
                    val fileSize = ch.size()
                    val startOffset = findMkvSeekOffsetBinary(ch, mkv, fromUs, fileSize, blockCache).first
                    val iter = MkvAudioDemuxer.iteratePacketsPublic(ch, mkv, mkvTrack, startOffset, fileSize)
                    while (iter.hasNext()) {
                        val pkt = iter.next()
                        if (pkt.first > untilUs) break
                        out.add(EncodedAudioPkt(pkt.first, pkt.second))
                    }
                }
                return out
            }
        }

        val extractor = MediaExtractor()
        val ds = RemoteMediaDataSource(blockCache)
        return try {
            extractor.setDataSource(ds)
            val aIdx = findAudioExtractorIndex(extractor, audioTrack.index) ?: return emptyList()
            extractor.selectTrack(aIdx)
            if (fromUs > 40_000L) extractor.seekTo(fromUs, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
            val buf = ByteBuffer.allocate(512 * 1024)
            while (true) {
                buf.clear()
                val sz = extractor.readSampleData(buf, 0)
                if (sz < 0) break
                val pts = extractor.sampleTime.coerceAtLeast(0L)
                if (pts > untilUs) break
                val bytes = ByteArray(sz)
                buf.position(0)
                buf.limit(sz)
                buf.get(bytes)
                out.add(EncodedAudioPkt(pts, bytes))
                extractor.advance()
            }
            out
        } catch (_: Throwable) {
            emptyList()
        } finally {
            runCatching { extractor.release() }
        }
    }

    private fun decodeAudioToStereo48kPcm(
        blockCache: RemoteFileBlockCache,
        mkv: MkvContainerMeta?,
        audioTrack: MediaAudioTrackInfo,
        decodeFromUs: Long,
        targetStartUs: Long,
        targetSamplesCount: Int,
        includeOneWarmupFrame: Boolean,
        maxSourceEndUs: Long,
        preExtractedPkts: List<EncodedAudioPkt>? = null,
    ): ByteArray {
        val srTarget = JellyfinMediaEngine.AAC_SAMPLE_RATE
        val effectiveStartUs = if (includeOneWarmupFrame) {
            (targetStartUs - 21_333L).coerceAtLeast(0L)
        } else {
            targetStartUs
        }
        val neededBytes = targetSamplesCount * 4
        val pcmOut = ByteArrayOutputStream(neededBytes + 32_768)

        fun collectResampledFrame(ptsUs: Long, sr: Int, ch: Int, enc: Int, src: ByteArray, len: Int) {
            if (pcmOut.size() >= neededBytes) return
            val stereo16 = AndroidMediaAudioBridge.convertToStereo16(src, len, ch, enc)
            if (stereo16.isEmpty()) return
            val pcm48 = if (sr == srTarget) stereo16 else resampleStereo16(stereo16, sr, srTarget)
            val totalFrames = pcm48.size / 4
            if (totalFrames <= 0) return
            val durUs = (totalFrames.toLong() * 1_000_000L) / srTarget
            val endUs = ptsUs + durUs
            if (endUs <= effectiveStartUs) return

            var skipBytes = 0
            if (ptsUs < effectiveStartUs) {
                val skipFrames = (((effectiveStartUs - ptsUs) * srTarget) / 1_000_000L).toInt().coerceIn(0, totalFrames)
                if (skipFrames >= totalFrames) return
                skipBytes = skipFrames * 4
            }
            val availBytes = (totalFrames * 4) - skipBytes
            val take = minOf(availBytes, neededBytes - pcmOut.size())
            if (take > 0) pcmOut.write(pcm48, skipBytes, take)
        }

        val mime = audioTrack.mimeType.lowercase(Locale.US)
        val mkvTrack = if (mkv != null) {
            mkv.tracks.firstOrNull { it.trackType == 2 && audioTrack.trackNumber > 0L && it.trackNumber == audioTrack.trackNumber }
                ?: mkv.tracks.filter { it.trackType == 2 }.getOrNull(audioTrack.index)
        } else null

        var cachedPkts = preExtractedPkts
        fun obtainPkts(): List<EncodedAudioPkt> =
            cachedPkts ?: readRawAudioPackets(blockCache, mkv, audioTrack, decodeFromUs, maxSourceEndUs).also { cachedPkts = it }

        if (mime == MediaFormat.MIMETYPE_AUDIO_RAW) {
            val pkts = obtainPkts()
            for (p in pkts) {
                if (pcmOut.size() >= neededBytes) break
                collectResampledFrame(p.ptsUs, audioTrack.sampleRate, audioTrack.channels, AudioFormat.ENCODING_PCM_16BIT, p.data, p.data.size)
            }
            return padPcmToSize(pcmOut.toByteArray(), neededBytes)
        }

        val useFfmpeg = AndroidMediaAudioBridge.shouldPreferFfmpeg(mime) && FfmpegPcmBridge.supportsMime(mime)
        var decoded = false

        if (useFfmpeg) {
            val pkts = obtainPkts()
            if (pkts.isNotEmpty()) {
                val initData = if (mkvTrack != null) {
                    MkvAudioDemuxer.buildFfmpegInitDataPublic(mkvTrack, mime)
                } else {
                    audioTrack.codecPrivate?.let { listOf(it) } ?: emptyList()
                }
                var idx = 0
                FfmpegPcmBridge.decodeStream(
                    mime = mime,
                    sampleRate = audioTrack.sampleRate.coerceAtLeast(8000),
                    channels = audioTrack.channels.coerceAtLeast(1),
                    initializationData = initData,
                    nextPacket = {
                        if (pcmOut.size() >= neededBytes || idx >= pkts.size) null
                        else pkts[idx++].let { FfmpegPcmBridge.EncodedPacket(it.ptsUs, it.data, it.data.size) }
                    },
                    onPcmFrame = { ptsUs, outSr, outCh, enc, pcmData, validBytes ->
                        collectResampledFrame(ptsUs, outSr, outCh, enc, pcmData, validBytes)
                    },
                )
                decoded = pcmOut.size() > 0
            }
        }

        if (!decoded) {
            val pkts = obtainPkts()
            if (pkts.isNotEmpty()) {
                val fmt = if (mkvTrack != null) {
                    MkvAudioDemuxer.buildMediaFormatPublic(mkvTrack, mime)
                } else {
                    MediaFormat.createAudioFormat(mime, audioTrack.sampleRate.coerceAtLeast(8000), audioTrack.channels.coerceAtLeast(1)).apply {
                        audioTrack.codecPrivate?.let { setByteBuffer("csd-0", ByteBuffer.wrap(it)) }
                    }
                }
                var codec: MediaCodec? = null
                try {
                    codec = MediaCodec.createDecoderByType(mime)
                    codec.configure(fmt, null, null, 0)
                    codec.start()
                    var outSr = audioTrack.sampleRate.coerceAtLeast(8000)
                    var outCh = audioTrack.channels.coerceAtLeast(1)
                    var outEnc = AudioFormat.ENCODING_PCM_16BIT
                    var pktIdx = 0
                    var inDone = false
                    var outDone = false
                    val info = MediaCodec.BufferInfo()
                    var scratch = ByteArray(32 * 1024)

                    while (!outDone && pcmOut.size() < neededBytes) {
                        if (!inDone) {
                            val inIdx = codec.dequeueInputBuffer(5_000L)
                            if (inIdx >= 0) {
                                val inBuf = codec.getInputBuffer(inIdx)
                                if (inBuf != null) {
                                    if (pktIdx < pkts.size) {
                                        val p = pkts[pktIdx++]
                                        inBuf.clear()
                                        val n = min(inBuf.remaining(), p.data.size)
                                        inBuf.put(p.data, 0, n)
                                        codec.queueInputBuffer(inIdx, 0, n, p.ptsUs, 0)
                                    } else {
                                        codec.queueInputBuffer(inIdx, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                                        inDone = true
                                    }
                                }
                            }
                        }
                        val outIdx = codec.dequeueOutputBuffer(info, 5_000L)
                        when {
                            outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                                val of = codec.outputFormat
                                if (of.containsKey(MediaFormat.KEY_SAMPLE_RATE)) outSr = of.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                                if (of.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) outCh = of.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                                if (of.containsKey(MediaFormat.KEY_PCM_ENCODING)) outEnc = of.getInteger(MediaFormat.KEY_PCM_ENCODING)
                            }
                            outIdx >= 0 -> {
                                val ob = codec.getOutputBuffer(outIdx)
                                if (ob != null && info.size > 0) {
                                    ob.position(info.offset)
                                    ob.limit(info.offset + info.size)
                                    if (scratch.size < info.size) scratch = ByteArray(info.size)
                                    ob.get(scratch, 0, info.size)
                                    collectResampledFrame(info.presentationTimeUs, outSr, outCh, outEnc, scratch, info.size)
                                }
                                codec.releaseOutputBuffer(outIdx, false)
                                if ((info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) outDone = true
                            }
                        }
                    }
                    decoded = pcmOut.size() > 0
                } catch (_: Throwable) {
                } finally {
                    runCatching { codec?.stop() }
                    runCatching { codec?.release() }
                }
            }
        }

        if (!decoded && FfmpegPcmBridge.supportsMime(mime)) {
            val pkts = obtainPkts()
            val initData = if (mkvTrack != null) MkvAudioDemuxer.buildFfmpegInitDataPublic(mkvTrack, mime) else emptyList()
            var idx = 0
            FfmpegPcmBridge.decodeStream(
                mime = mime,
                sampleRate = audioTrack.sampleRate.coerceAtLeast(8000),
                channels = audioTrack.channels.coerceAtLeast(1),
                initializationData = initData,
                nextPacket = {
                    if (pcmOut.size() >= neededBytes || idx >= pkts.size) null
                    else pkts[idx++].let { FfmpegPcmBridge.EncodedPacket(it.ptsUs, it.data, it.data.size) }
                },
                onPcmFrame = { ptsUs, outSr, outCh, enc, pcmData, validBytes ->
                    collectResampledFrame(ptsUs, outSr, outCh, enc, pcmData, validBytes)
                },
            )
        }

        return padPcmToSize(pcmOut.toByteArray(), neededBytes)
    }

    private fun padPcmToSize(raw: ByteArray, targetBytes: Int): ByteArray = raw.copyOf(targetBytes)

    private fun encodePcmToAacFrames(
        stereo48kPcm: ByteArray,
        skipLeadingWarmupFrame: Boolean,
        targetFrameCount: Int,
    ): List<ByteArray> {
        var codec: MediaCodec? = null
        val encoded = mutableListOf<ByteArray>()
        return try {
            val sr = JellyfinMediaEngine.AAC_SAMPLE_RATE
            val ch = JellyfinMediaEngine.AAC_CHANNELS
            val fmt = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, sr, ch).apply {
                setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
                setInteger(MediaFormat.KEY_BIT_RATE, 192_000)
                setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 16_384)
            }
            codec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC)
            codec.configure(fmt, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            codec.start()

            val frameBytes = 1024 * 4
            var offset = 0
            var inputDone = false
            var outputDone = false
            val info = MediaCodec.BufferInfo()

            while (!outputDone) {
                if (!inputDone) {
                    val inIdx = codec.dequeueInputBuffer(5_000L)
                    if (inIdx >= 0) {
                        val inBuf = codec.getInputBuffer(inIdx)
                        if (inBuf != null) {
                            if (offset < stereo48kPcm.size) {
                                val chunk = min(frameBytes, stereo48kPcm.size - offset)
                                inBuf.clear()
                                inBuf.put(stereo48kPcm, offset, chunk)
                                val ptsUs = ((offset.toLong() / 4L) * 1_000_000L) / sr
                                codec.queueInputBuffer(inIdx, 0, chunk, ptsUs, 0)
                                offset += chunk
                            } else {
                                codec.queueInputBuffer(inIdx, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                                inputDone = true
                            }
                        }
                    }
                }
                val outIdx = codec.dequeueOutputBuffer(info, 5_000L)
                if (outIdx >= 0) {
                    val ob = codec.getOutputBuffer(outIdx)
                    val isCfg = (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) != 0
                    if (ob != null && info.size > 0 && !isCfg) {
                        val raw = ByteArray(info.size)
                        ob.position(info.offset)
                        ob.limit(info.offset + info.size)
                        ob.get(raw)
                        encoded.add(stripAdtsIfPresent(raw))
                    }
                    codec.releaseOutputBuffer(outIdx, false)
                    if ((info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) outputDone = true
                }
            }

            val dropHead = if (skipLeadingWarmupFrame && encoded.size > targetFrameCount) 1 else 0
            val sliced = encoded.drop(dropHead).take(targetFrameCount).toMutableList()
            while (sliced.size < targetFrameCount && sliced.isNotEmpty()) {
                sliced.add(SILENT_AAC_STEREO_FRAME)
            }
            sliced
        } catch (_: Throwable) {
            emptyList()
        } finally {
            runCatching { codec?.stop() }
            runCatching { codec?.release() }
        }
    }

    private fun inspectWithExtractor(blockCache: RemoteFileBlockCache): MediaInspectResult? {
        val extractor = MediaExtractor()
        val ds = RemoteMediaDataSource(blockCache)
        return try {
            extractor.setDataSource(ds)
            var durationMs = 0L
            var width = 0
            var height = 0
            var videoTrack: MediaVideoTrackInfo? = null
            val audioTracks = mutableListOf<MediaAudioTrackInfo>()

            for (i in 0 until extractor.trackCount) {
                val format = extractor.getTrackFormat(i)
                val mime = format.getString(MediaFormat.KEY_MIME)?.lowercase(Locale.US) ?: continue
                if (format.containsKey(MediaFormat.KEY_DURATION)) {
                    val ms = format.getLong(MediaFormat.KEY_DURATION) / 1_000L
                    if (ms > durationMs) durationMs = ms
                }
                if (mime.startsWith("video/") && videoTrack == null) {
                    if (format.containsKey(MediaFormat.KEY_WIDTH)) width = format.getInteger(MediaFormat.KEY_WIDTH)
                    if (format.containsKey(MediaFormat.KEY_HEIGHT)) height = format.getInteger(MediaFormat.KEY_HEIGHT)
                    val fps = if (format.containsKey(MediaFormat.KEY_FRAME_RATE)) {
                        runCatching { format.getInteger(MediaFormat.KEY_FRAME_RATE).toDouble() }
                            .getOrElse { runCatching { format.getFloat(MediaFormat.KEY_FRAME_RATE).toDouble() }.getOrDefault(24.0) }
                            .coerceIn(10.0, 120.0)
                    } else 24.0
                    val csd0 = format.getByteBuffer("csd-0")?.let { bb ->
                        bb.duplicate().let { d -> ByteArray(d.remaining()).also { d.get(it) } }
                    }
                    val csd1 = format.getByteBuffer("csd-1")?.let { bb ->
                        bb.duplicate().let { d -> ByteArray(d.remaining()).also { d.get(it) } }
                    }
                    val normalizedCsd = when {
                        csd0 == null -> null
                        mime == "video/avc" && Fmp4Muxer.isAnnexB(csd0) -> Fmp4Muxer.buildAvcCFromAnnexB(csd0, csd1)
                        mime == "video/hevc" && Fmp4Muxer.isAnnexB(csd0) -> Fmp4Muxer.buildHvcCFromAnnexB(csd0)
                        else -> csd0
                    }
                    val bitDepth = ContainerInspector.detectVideoBitDepth(mime, normalizedCsd, 8)
                    videoTrack = MediaVideoTrackInfo(
                        trackNumber = (i + 1).toLong(),
                        extractorIndex = i,
                        codecId = mime,
                        mimeType = mime,
                        codecLabel = ContainerInspector.videoCodecLabelForMime(mime),
                        rfcCodec = ContainerInspector.buildRfcCodecString(mime, normalizedCsd, bitDepth),
                        width = width,
                        height = height,
                        fps = fps,
                        bitDepth = bitDepth,
                        codecPrivate = normalizedCsd,
                    )
                    continue
                }
                if (!mime.startsWith("audio/")) continue

                val channels = if (format.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
                    format.getInteger(MediaFormat.KEY_CHANNEL_COUNT).coerceAtLeast(1)
                } else {
                    2
                }
                val sampleRate = if (format.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
                    format.getInteger(MediaFormat.KEY_SAMPLE_RATE).coerceAtLeast(8000)
                } else {
                    48000
                }
                val language = if (format.containsKey(MediaFormat.KEY_LANGUAGE)) {
                    format.getString(MediaFormat.KEY_LANGUAGE).orEmpty()
                } else {
                    ""
                }
                val csd0 = format.getByteBuffer("csd-0")?.let { bb ->
                    bb.duplicate().let { d -> ByteArray(d.remaining()).also { d.get(it) } }
                }

                audioTracks.add(
                    MediaAudioTrackInfo(
                        index = i,
                        mimeType = mime,
                        codecLabel = ContainerInspector.codecLabelForMime(mime),
                        channels = channels,
                        sampleRate = sampleRate,
                        language = language,
                        browserNative = ContainerInspector.isBrowserNativeMime(mime, channels),
                        serverDecodable = isMimeDecodable(mime),
                        codecPrivate = csd0,
                    )
                )
            }
            MediaInspectResult(
                durationMs = durationMs,
                width = width,
                height = height,
                audioTracks = audioTracks,
                videoTrack = videoTrack,
            )
        } catch (_: Throwable) {
            null
        } finally {
            runCatching { extractor.release() }
        }
    }

    private fun streamViaExtractor(
        blockCache: RemoteFileBlockCache,
        trackIndex: Int?,
        audioOrdinal: Int?,
        startSeconds: Double,
        output: OutputStream,
    ): Boolean {
        val extractor = MediaExtractor()
        val ds = RemoteMediaDataSource(blockCache)
        var codec: MediaCodec? = null
        return try {
            extractor.setDataSource(ds)
            val chosenTrack = selectAudioTrack(extractor, trackIndex, audioOrdinal) ?: return false
            val inputFormat = extractor.getTrackFormat(chosenTrack)
            val mime = inputFormat.getString(MediaFormat.KEY_MIME)?.lowercase(Locale.US) ?: return false

            var currentChannels = if (inputFormat.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
                inputFormat.getInteger(MediaFormat.KEY_CHANNEL_COUNT).coerceAtLeast(1)
            } else {
                2
            }
            var currentSampleRate = if (inputFormat.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
                inputFormat.getInteger(MediaFormat.KEY_SAMPLE_RATE).coerceAtLeast(8000)
            } else {
                48000
            }
            var currentPcmEncoding = if (inputFormat.containsKey(MediaFormat.KEY_PCM_ENCODING)) {
                inputFormat.getInteger(MediaFormat.KEY_PCM_ENCODING)
            } else {
                AudioFormat.ENCODING_PCM_16BIT
            }

            extractor.selectTrack(chosenTrack)
            val targetUs = (startSeconds.coerceAtLeast(0.0) * 1_000_000.0).toLong()
            if (targetUs > 50_000L) {
                extractor.seekTo(targetUs, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
            }

            if (mime == MediaFormat.MIMETYPE_AUDIO_RAW) {
                streamRawExtractorAsWav(
                    extractor = extractor,
                    sampleRate = currentSampleRate,
                    channels = currentChannels,
                    pcmEncoding = currentPcmEncoding,
                    targetUs = targetUs,
                    output = output,
                )
                return true
            }

            if (AndroidMediaAudioBridge.shouldPreferFfmpeg(mime) && FfmpegPcmBridge.supportsMime(mime)) {
                val ok = streamExtractorWithFfmpeg(
                    extractor = extractor,
                    inputFormat = inputFormat,
                    mime = mime,
                    sampleRate = currentSampleRate,
                    channels = currentChannels,
                    targetUs = targetUs,
                    output = output,
                )
                if (ok) return true
            }

            val writer = SampleExactAudioWriter(targetUs = targetUs, output = output)
            val codecOk = runCatching {
                val c = MediaCodec.createDecoderByType(mime)
                codec = c
                c.configure(inputFormat, null, null, 0)
                c.start()

                val bufferInfo = MediaCodec.BufferInfo()
                var inputDone = false
                var outputDone = false
                var scratchBytes = ByteArray(32 * 1024)

                while (!outputDone) {
                    if (!inputDone) {
                        val inIdx = c.dequeueInputBuffer(10_000L)
                        if (inIdx >= 0) {
                            val inBuf = c.getInputBuffer(inIdx)
                            if (inBuf != null) {
                                val sampleSize = extractor.readSampleData(inBuf, 0)
                                if (sampleSize < 0) {
                                    c.queueInputBuffer(inIdx, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                                    inputDone = true
                                } else {
                                    val ptsUs = extractor.sampleTime
                                    c.queueInputBuffer(inIdx, 0, sampleSize, ptsUs, 0)
                                    extractor.advance()
                                }
                            }
                        }
                    }

                    val outIdx = c.dequeueOutputBuffer(bufferInfo, 10_000L)
                    when {
                        outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                            val outFmt = c.outputFormat
                            if (outFmt.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
                                currentSampleRate = outFmt.getInteger(MediaFormat.KEY_SAMPLE_RATE).coerceAtLeast(8000)
                            }
                            if (outFmt.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
                                currentChannels = outFmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT).coerceAtLeast(1)
                            }
                            if (outFmt.containsKey(MediaFormat.KEY_PCM_ENCODING)) {
                                currentPcmEncoding = outFmt.getInteger(MediaFormat.KEY_PCM_ENCODING)
                            }
                        }

                        outIdx >= 0 -> {
                            val outBuf = c.getOutputBuffer(outIdx)
                            val validBytes = bufferInfo.size
                            if (outBuf != null && validBytes > 0) {
                                outBuf.position(bufferInfo.offset)
                                outBuf.limit(bufferInfo.offset + validBytes)
                                if (scratchBytes.size < validBytes) {
                                    scratchBytes = ByteArray(validBytes)
                                }
                                outBuf.get(scratchBytes, 0, validBytes)
                                writer.writeFrame(
                                    ptsUs = bufferInfo.presentationTimeUs,
                                    outSampleRate = currentSampleRate,
                                    outChannels = currentChannels,
                                    pcmEncoding = currentPcmEncoding,
                                    src = scratchBytes,
                                    validBytes = validBytes,
                                )
                            }
                            c.releaseOutputBuffer(outIdx, false)
                            if ((bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                                outputDone = true
                            }
                        }
                    }
                }
                writer.flush()
                writer.hasWrittenHeader
            }.getOrDefault(false)

            if (codecOk) return true

            if (!writer.hasWrittenHeader && FfmpegPcmBridge.supportsMime(mime)) {
                if (targetUs > 50_000L) {
                    extractor.seekTo(targetUs, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
                } else {
                    extractor.seekTo(0L, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
                }
                return streamExtractorWithFfmpeg(
                    extractor = extractor,
                    inputFormat = inputFormat,
                    mime = mime,
                    sampleRate = currentSampleRate,
                    channels = currentChannels,
                    targetUs = targetUs,
                    output = output,
                )
            }
            writer.hasWrittenHeader
        } catch (_: Throwable) {
            false
        } finally {
            runCatching { codec?.stop() }
            runCatching { codec?.release() }
            runCatching { extractor.release() }
        }
    }

    private fun streamExtractorWithFfmpeg(
        extractor: MediaExtractor,
        inputFormat: MediaFormat,
        mime: String,
        sampleRate: Int,
        channels: Int,
        targetUs: Long,
        output: OutputStream,
    ): Boolean {
        val initData = extractInitData(inputFormat, mime)
        val sampleBuf = ByteBuffer.allocate(512 * 1024)
        var pktBytes = ByteArray(128 * 1024)
        val writer = SampleExactAudioWriter(targetUs = targetUs, output = output)

        val ok = FfmpegPcmBridge.decodeStream(
            mime = mime,
            sampleRate = sampleRate,
            channels = channels,
            initializationData = initData,
            nextPacket = {
                sampleBuf.clear()
                val size = extractor.readSampleData(sampleBuf, 0)
                if (size < 0) {
                    null
                } else {
                    val ptsUs = extractor.sampleTime
                    extractor.advance()
                    if (pktBytes.size < size) pktBytes = ByteArray(size)
                    sampleBuf.position(0)
                    sampleBuf.limit(size)
                    sampleBuf.get(pktBytes, 0, size)
                    FfmpegPcmBridge.EncodedPacket(ptsUs, pktBytes.copyOf(size), size)
                }
            },
            onPcmFrame = { ptsUs, outSr, outCh, pcmEncoding, pcmData, validBytes ->
                writer.writeFrame(
                    ptsUs = ptsUs,
                    outSampleRate = outSr,
                    outChannels = outCh,
                    pcmEncoding = pcmEncoding,
                    src = pcmData,
                    validBytes = validBytes,
                )
            },
        )
        writer.flush()
        return writer.hasWrittenHeader || ok
    }

    private fun extractInitData(fmt: MediaFormat, mime: String): List<ByteArray> {
        val norm = FfmpegPcmBridge.normalizeMime(mime)
        if (norm !in setOf("audio/mp4a-latm", "audio/opus", "audio/vorbis", "audio/alac")) {
            return emptyList()
        }
        val list = mutableListOf<ByteArray>()
        for (k in listOf("csd-0", "csd-1", "csd-2")) {
            if (fmt.containsKey(k)) {
                val bb = fmt.getByteBuffer(k)?.duplicate() ?: continue
                val arr = ByteArray(bb.remaining())
                bb.get(arr)
                if (arr.isNotEmpty()) list.add(arr)
            }
        }
        return list
    }

    private fun streamRawExtractorAsWav(
        extractor: MediaExtractor,
        sampleRate: Int,
        channels: Int,
        pcmEncoding: Int,
        targetUs: Long,
        output: OutputStream,
    ) {
        val writer = SampleExactAudioWriter(targetUs = targetUs, output = output)
        val buf = ByteBuffer.allocate(64 * 1024)
        val bytes = ByteArray(64 * 1024)
        while (true) {
            buf.clear()
            val sampleSize = extractor.readSampleData(buf, 0)
            if (sampleSize < 0) break
            val pts = extractor.sampleTime
            buf.position(0)
            buf.limit(sampleSize)
            val target = if (sampleSize <= bytes.size) bytes else ByteArray(sampleSize)
            buf.get(target, 0, sampleSize)
            writer.writeFrame(
                ptsUs = pts,
                outSampleRate = sampleRate,
                outChannels = channels,
                pcmEncoding = pcmEncoding,
                src = target,
                validBytes = sampleSize,
            )
            extractor.advance()
        }
        if (!writer.hasWrittenHeader) {
            AndroidMediaAudioBridge.writeStreamingWavHeader(output, sampleRate, 2)
        }
        writer.flush()
    }

    private fun getOrProbeH264AvcC(width: Int, height: Int): ByteArray? {
        val key = "${width}x${height}"
        synchronized(cacheLock) {
            avcConfigCache[key]?.let { return it }
        }
        var codec: MediaCodec? = null
        return try {
            val fmt = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, width, height).apply {
                setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible)
                setInteger(MediaFormat.KEY_BIT_RATE, if (width >= 1600) 5_500_000 else 3_200_000)
                setInteger(MediaFormat.KEY_FRAME_RATE, 24)
                setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 4)
            }
            codec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
            codec.configure(fmt, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            codec.start()

            val inIdx = codec.dequeueInputBuffer(30_000L)
            if (inIdx >= 0) {
                val buf = codec.getInputBuffer(inIdx)
                val sz = minOf(buf?.capacity() ?: 0, (width * height * 3) / 2)
                if (buf != null) {
                    buf.clear()
                    val zeros = ByteArray(sz)
                    buf.put(zeros)
                }
                codec.queueInputBuffer(inIdx, 0, sz, 0L, 0)
            }
            val eosIdx = codec.dequeueInputBuffer(30_000L)
            if (eosIdx >= 0) {
                codec.queueInputBuffer(eosIdx, 0, 0, 33_333L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
            }

            val info = MediaCodec.BufferInfo()
            var csd: ByteArray? = null
            val deadline = System.currentTimeMillis() + 800L
            while (System.currentTimeMillis() < deadline && csd == null) {
                val idx = codec.dequeueOutputBuffer(info, 20_000L)
                if (idx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    csd = extractAvcCFromFormat(codec.outputFormat)
                    break
                }
                if (idx >= 0) {
                    if ((info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) != 0 && info.size > 0) {
                        val ob = codec.getOutputBuffer(idx)
                        if (ob != null) {
                            val raw = ByteArray(info.size)
                            ob.position(info.offset); ob.limit(info.offset + info.size); ob.get(raw)
                            csd = Fmp4Muxer.buildAvcCFromAnnexB(raw)
                        }
                    }
                    codec.releaseOutputBuffer(idx, false)
                    if ((info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) break
                }
            }
            if (csd != null && csd.isNotEmpty()) {
                synchronized(cacheLock) { avcConfigCache[key] = csd }
            }
            csd
        } catch (_: Throwable) {
            null
        } finally {
            runCatching { codec?.stop() }
            runCatching { codec?.release() }
        }
    }

    private fun cacheAvcConfigFromFormat(w: Int, h: Int, fmt: MediaFormat) {
        val avcC = extractAvcCFromFormat(fmt) ?: return
        if (avcC.isNotEmpty()) {
            synchronized(cacheLock) { avcConfigCache["${w}x${h}"] = avcC }
        }
    }

    private fun extractAvcCFromFormat(fmt: MediaFormat): ByteArray? {
        val csd0 = fmt.getByteBuffer("csd-0")?.let { bb ->
            bb.duplicate().let { d -> ByteArray(d.remaining()).also { d.get(it) } }
        } ?: return null
        val csd1 = fmt.getByteBuffer("csd-1")?.let { bb ->
            bb.duplicate().let { d -> ByteArray(d.remaining()).also { d.get(it) } }
        }
        return if (Fmp4Muxer.isAnnexB(csd0)) Fmp4Muxer.buildAvcCFromAnnexB(csd0, csd1) else csd0
    }

    private fun probeExtractorVideoCsd(blockCache: RemoteFileBlockCache): ByteArray? {
        val extractor = MediaExtractor()
        val ds = RemoteMediaDataSource(blockCache)
        return try {
            extractor.setDataSource(ds)
            val vIdx = findVideoExtractorIndex(extractor, -1) ?: return null
            val fmt = extractor.getTrackFormat(vIdx)
            val mime = fmt.getString(MediaFormat.KEY_MIME)?.lowercase(Locale.US).orEmpty()
            val csd0 = fmt.getByteBuffer("csd-0")?.let { bb ->
                bb.duplicate().let { dup -> ByteArray(dup.remaining()).also { dup.get(it) } }
            } ?: return null
            val csd1 = fmt.getByteBuffer("csd-1")?.let { bb ->
                bb.duplicate().let { dup -> ByteArray(dup.remaining()).also { dup.get(it) } }
            }
            when {
                mime == "video/avc" && Fmp4Muxer.isAnnexB(csd0) -> Fmp4Muxer.buildAvcCFromAnnexB(csd0, csd1)
                mime == "video/hevc" && Fmp4Muxer.isAnnexB(csd0) -> Fmp4Muxer.buildHvcCFromAnnexB(csd0)
                else -> csd0
            }
        } catch (_: Throwable) {
            null
        } finally {
            runCatching { extractor.release() }
        }
    }

    private fun findExternalSubtitles(session: RemoteHostSession, virtualPath: String): List<MediaSubtitleTrackInfo> {
        val normalized = virtualPath.trimEnd('/')
        val parentDir = normalized.substringBeforeLast('/', "").ifEmpty { "/" }
        val videoName = normalized.substringAfterLast('/')
        val videoBase = videoName.substringBeforeLast('.').lowercase(Locale.US)
        val entries = session.listDirectory(parentDir).getOrNull()?.entries.orEmpty()
        val subExts = setOf("srt", "vtt", "ass", "ssa")

        return entries
            .filter { !it.isDirectory }
            .mapNotNull { entry ->
                val ext = entry.name.substringAfterLast('.', "").lowercase(Locale.US)
                if (ext !in subExts) return@mapNotNull null
                val matchesMovie = entry.name.lowercase(Locale.US).startsWith(videoBase)
                matchesMovie to MediaSubtitleTrackInfo(
                    id = "ext:${entry.path}",
                    label = entry.name,
                    language = extractLangHint(entry.name, videoBase),
                    format = ext.uppercase(Locale.US),
                    isExternal = true,
                    path = entry.path,
                )
            }
            .sortedByDescending { it.first }
            .map { it.second }
    }

    private fun extractLangHint(fileName: String, videoBase: String): String {
        val stem = fileName.substringBeforeLast('.')
        val lowerStem = stem.lowercase(Locale.US)
        if (lowerStem.startsWith(videoBase) && lowerStem.length > videoBase.length + 1) {
            val suffix = stem.substring(videoBase.length).trim('.', '-', '_', ' ')
            if (suffix.length in 2..12) return suffix
        }
        return ""
    }

    private fun isTextSubtitleCodec(codecId: String): Boolean =
        codecId.startsWith("S_TEXT/", ignoreCase = true)

    private fun subtitleFormatLabel(codecId: String): String = when {
        codecId.contains("ASS", ignoreCase = true) -> "ASS"
        codecId.contains("SSA", ignoreCase = true) -> "SSA"
        codecId.contains("WEBVTT", ignoreCase = true) -> "VTT"
        else -> "SRT"
    }

    private fun isMimeDecodable(mime: String): Boolean {
        if (mime == MediaFormat.MIMETYPE_AUDIO_RAW) return true
        if (FfmpegPcmBridge.supportsMime(mime)) return true
        if (extraMimeDecodable?.invoke(mime) == true) return true
        return codecInfos.any { info ->
            !info.isEncoder && info.supportedTypes.any { it.equals(mime, ignoreCase = true) }
        }
    }

    private fun selectAudioTrack(
        extractor: MediaExtractor,
        requestedIndex: Int?,
        requestedOrdinal: Int?,
    ): Int? {
        val audioTrackIndices = (0 until extractor.trackCount).filter { idx ->
            val m = extractor.getTrackFormat(idx).getString(MediaFormat.KEY_MIME).orEmpty().lowercase(Locale.US)
            m.startsWith("audio/")
        }
        if (requestedOrdinal != null && requestedOrdinal >= 0) {
            return audioTrackIndices.getOrNull(requestedOrdinal)
        }
        if (requestedIndex != null) {
            return if (requestedIndex in audioTrackIndices) requestedIndex else null
        }
        var fallbackIdx: Int? = null
        for (i in audioTrackIndices) {
            val fmt = extractor.getTrackFormat(i)
            val mime = fmt.getString(MediaFormat.KEY_MIME)?.lowercase(Locale.US) ?: continue
            if (isMimeDecodable(mime)) {
                val ch = if (fmt.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) fmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT) else 2
                if (ch <= 2) return i
                if (fallbackIdx == null) fallbackIdx = i
            }
        }
        return fallbackIdx
    }

    private fun resampleStereo16(src: ByteArray, srcSr: Int, dstSr: Int): ByteArray {
        val srcFrames = src.size / 4
        if (srcFrames <= 1 || srcSr <= 0) return src
        val dstFrames = ((srcFrames.toLong() * dstSr) / srcSr).toInt().coerceAtLeast(1)
        val inBuf = ByteBuffer.wrap(src).order(ByteOrder.LITTLE_ENDIAN)
        val out = ByteArray(dstFrames * 4)
        val outBuf = ByteBuffer.wrap(out).order(ByteOrder.LITTLE_ENDIAN)
        val ratio = (srcFrames - 1).toDouble() / (dstFrames - 1).coerceAtLeast(1).toDouble()

        for (i in 0 until dstFrames) {
            val pos = i * ratio
            val i0 = pos.toInt().coerceIn(0, srcFrames - 1)
            val i1 = (i0 + 1).coerceAtMost(srcFrames - 1)
            val frac = (pos - i0).toFloat()
            val l0 = inBuf.getShort(i0 * 4).toInt()
            val r0 = inBuf.getShort(i0 * 4 + 2).toInt()
            val l1 = inBuf.getShort(i1 * 4).toInt()
            val r1 = inBuf.getShort(i1 * 4 + 2).toInt()
            outBuf.putShort((l0 + (l1 - l0) * frac).toInt().coerceIn(-32768, 32767).toShort())
            outBuf.putShort((r0 + (r1 - r0) * frac).toInt().coerceIn(-32768, 32767).toShort())
        }
        return out
    }

    private fun stripAdtsIfPresent(pkt: ByteArray): ByteArray {
        if (pkt.size > 7 && (pkt[0].toInt() and 0xFF) == 0xFF && (pkt[1].toInt() and 0xF0) == 0xF0) {
            val noCrc = (pkt[1].toInt() and 0x01) != 0
            val hdrLen = if (noCrc) 7 else 9
            if (pkt.size > hdrLen) return pkt.copyOfRange(hdrLen, pkt.size)
        }
        return pkt
    }

    private fun computeTranscodeSize(srcW: Int, srcH: Int): Pair<Int, Int> {
        val capW = if (srcW > 1920 || srcH > 1080) 1280.0 else 1920.0
        val capH = if (srcW > 1920 || srcH > 1080) 720.0 else 1080.0
        val scale = minOf(capW / srcW, capH / srcH, 1.0)
        val w = (((srcW * scale).toInt() / 16).coerceAtLeast(2)) * 16
        val h = (((srcH * scale).toInt() / 16).coerceAtLeast(2)) * 16
        return w to h
    }

    private fun findVideoExtractorIndex(extractor: MediaExtractor, hint: Int): Int? {
        if (hint in 0 until extractor.trackCount) {
            val m = extractor.getTrackFormat(hint).getString(MediaFormat.KEY_MIME).orEmpty().lowercase(Locale.US)
            if (m.startsWith("video/")) return hint
        }
        return (0 until extractor.trackCount).firstOrNull { i ->
            extractor.getTrackFormat(i).getString(MediaFormat.KEY_MIME)?.lowercase(Locale.US)?.startsWith("video/") == true
        }
    }

    private fun findAudioExtractorIndex(extractor: MediaExtractor, hint: Int): Int? {
        if (hint in 0 until extractor.trackCount) {
            val m = extractor.getTrackFormat(hint).getString(MediaFormat.KEY_MIME).orEmpty().lowercase(Locale.US)
            if (m.startsWith("audio/")) return hint
        }
        return (0 until extractor.trackCount).firstOrNull { i ->
            extractor.getTrackFormat(i).getString(MediaFormat.KEY_MIME)?.lowercase(Locale.US)?.startsWith("audio/") == true
        }
    }

    private fun MediaFormat.getIntegerOr(key: String, fallback: Int): Int =
        if (containsKey(key)) runCatching { getInteger(key) }.getOrDefault(fallback) else fallback

    companion object {
        private val SILENT_AAC_STEREO_FRAME = byteArrayOf(0x21, 0x10, 0x04, 0x60, 0x8C.toByte(), 0x1C)
    }
}
