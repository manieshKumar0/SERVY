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
import java.io.IOException
import java.io.OutputStream
import java.lang.ref.WeakReference
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.channels.ClosedChannelException
import java.nio.channels.NonWritableChannelException
import java.nio.channels.SeekableByteChannel
import java.util.Locale
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit
import kotlin.math.min
import kotlin.math.roundToLong

/**
 * Media bridge for remote browser-hosted devices (`deviceId != "phone"`).
 * Uses a shared 256 KB LRU [RemoteFileBlockCache] over the active [RemoteHostSession]
 * WebSocket tunnel so MKV/MP4 inspection, fMP4 Remux/GPU Transcode, companion WAV audio,
 * WebM fallback, and subtitles work identically to the main phone hub with instant seeking.
 */
@OptIn(UnstableApi::class)
internal class RemoteMediaBridge {

    private val codecInfos by lazy {
        runCatching { MediaCodecList(MediaCodecList.ALL_CODECS).codecInfos }.getOrDefault(emptyArray())
    }

    @Volatile
    internal var extraMimeDecodable: ((String) -> Boolean)? = null

    private val cacheLock = Any()
    private val fileBlockCaches = object : LinkedHashMap<String, RemoteFileBlockCache>(8, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, RemoteFileBlockCache>): Boolean = size > 4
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

    internal class RemoteFileBlockCache(
        private val sessionRef: WeakReference<RemoteHostSession>,
        val filePath: String,
        val fileSize: Long,
    ) {
        private val blocksLock = Any()
        private val blocks = object : LinkedHashMap<Long, ByteArray>(32, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Long, ByteArray>): Boolean =
                size > MAX_BLOCKS_PER_FILE
        }
        private val inFlight = HashMap<Long, CompletableFuture<ByteArray?>>()
        private var lastRequestedBlock = -1L

        private fun getSessionOrThrow(): RemoteHostSession =
            sessionRef.get() ?: throw IOException("Remote device session closed")

        fun readBlock(blockIndex: Long): ByteArray {
            if (blockIndex < 0L) throw IOException("Invalid block index")
            val blockStart = blockIndex * BLOCK_SIZE
            if (blockStart >= fileSize) return ByteArray(0)
            val blockEnd = minOf(fileSize - 1L, blockStart + BLOCK_SIZE - 1L)
            val session = getSessionOrThrow()

            var future: CompletableFuture<ByteArray?>? = null
            var isSequential = false
            synchronized(blocksLock) {
                blocks[blockIndex]?.let { cached ->
                    lastRequestedBlock = blockIndex
                    return cached
                }
                isSequential = blockIndex == lastRequestedBlock + 1L
                lastRequestedBlock = blockIndex
                future = inFlight[blockIndex]
                if (future == null) {
                    future = session.readRangeAsync(filePath, blockStart, blockEnd)
                    inFlight[blockIndex] = future!!
                }
                if (isSequential) {
                    val nextStart = (blockIndex + 1L) * BLOCK_SIZE
                    if (nextStart < fileSize &&
                        !blocks.containsKey(blockIndex + 1L) &&
                        !inFlight.containsKey(blockIndex + 1L)
                    ) {
                        val nextEnd = minOf(fileSize - 1L, nextStart + BLOCK_SIZE - 1L)
                        inFlight[blockIndex + 1L] = session.readRangeAsync(filePath, nextStart, nextEnd)
                    }
                }
            }

            val result = try {
                future!!.get(BLOCK_TIMEOUT_MS, TimeUnit.MILLISECONDS)
            } catch (t: Throwable) {
                synchronized(blocksLock) {
                    if (inFlight[blockIndex] === future) inFlight.remove(blockIndex)
                }
                throw IOException("Remote read failed: ${t.message}", t)
            }

            if (result == null) {
                synchronized(blocksLock) {
                    if (inFlight[blockIndex] === future) inFlight.remove(blockIndex)
                }
                throw IOException("Remote device went offline during media read")
            }

            synchronized(blocksLock) {
                if (inFlight[blockIndex] === future) inFlight.remove(blockIndex)
                blocks[blockIndex] = result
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

        companion object {
            const val BLOCK_SIZE = 256L * 1024L
            private const val MAX_BLOCKS_PER_FILE = 48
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
            val tmp = ByteArray(min(rem, RemoteFileBlockCache.BLOCK_SIZE.toInt()))
            val n = cache.readAt(pos, tmp, 0, tmp.size)
            if (n <= 0) return -1
            dst.put(tmp, 0, n)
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
        val ext = filePath.substringAfterLast('.', "").lowercase(Locale.US)
        val externalSubs = findExternalSubtitles(session, filePath)
        synchronized(cacheLock) {
            inspectCache[key]?.let { cached ->
                val embedded = cached.subtitles.filter { !it.isExternal }
                return cached.copy(subtitles = externalSubs + embedded)
            }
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
        synchronized(cacheLock) {
            segmentCache[key]?.let { return it }
        }
        val inspectRes = inspect(deviceId, session, filePath) ?: return emptyList()
        val mkv = loadOrGetMkvMeta(deviceId, session, filePath, meta)
        val built: List<MediaSegmentEntry> = when {
            mkv != null -> {
                if (mkv.cues.isNotEmpty()) {
                    val vTrackNum = mkv.tracks.firstOrNull { it.trackType == 1 }?.trackNumber ?: 0L
                    MediaSegmentIndex.fromMkvCues(mkv.cues, inspectRes.durationMs, vTrackNum)
                } else {
                    // Never scan the entire remote file linearly over WS for missing Cues;
                    // uniform segments combined with binary-search Cluster seeking start & seek instantaneously.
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
        return nonEmpty
    }

    fun buildFmp4Init(
        deviceId: String,
        session: RemoteHostSession,
        filePath: String,
        mode: PlaybackMode,
        audioOrdinal: Int,
        copyAudioDirectly: Boolean,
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

        return Fmp4Muxer.buildInitSegment(
            video = videoCfg,
            audio = audioCfg,
            durationMs = inspectRes.durationMs,
        )
    }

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
        val inspectRes = inspect(deviceId, session, filePath) ?: return null
        val audioTrack = if (audioOrdinal >= 0) inspectRes.audioTracks.getOrNull(audioOrdinal) else null
        val isLast = seqIndex >= segments.lastIndex
        val blockCache = getOrCreateBlockCache(deviceId, session, filePath, meta)
        val mkv = loadOrGetMkvMeta(deviceId, session, filePath, meta)

        return if (mode == PlaybackMode.TRANSCODE) {
            buildTranscodeSegment(blockCache, mkv, inspectRes, seg, isLast, audioTrack, copyAudioDirectly, audioDelayMs)
        } else {
            buildRemuxSegment(blockCache, mkv, inspectRes, seg, isLast, audioTrack, copyAudioDirectly, audioDelayMs)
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
                    val (offset, tsNs) = findMkvSeekOffsetBinary(ch, baseMeta, targetUs, ch.size())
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
        val rawVideoFrames = if (mkv != null) {
            RemoteCachedChannel(blockCache).use { ch ->
                readMkvVideoSegment(ch, mkv, vt, seg, isLast)
            }
        } else {
            readExtractorVideoSegment(blockCache, vt, seg, isLast)
        }

        if (rawVideoFrames.isEmpty()) return null

        val fps = vt.fps.coerceIn(10.0, 120.0)
        val fallbackFrameDurUs = (1_000_000.0 / fps).toLong().coerceAtLeast(8_000L)
        val (videoBaseTicks, videoSamples) = Fmp4Muxer.computeVideoSamples(
            rawFrames = rawVideoFrames,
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

    private fun readMkvVideoSegment(
        channel: SeekableByteChannel,
        meta: MkvContainerMeta,
        vt: MediaVideoTrackInfo,
        seg: MediaSegmentEntry,
        isLast: Boolean,
    ): List<Fmp4Muxer.RawVideoFrame> {
        val fileSize = channel.size()
        val startOffset = when {
            seg.clusterOffsetInSegment >= 0L ->
                (meta.segmentDataOffset + seg.clusterOffsetInSegment).coerceIn(meta.segmentDataOffset, fileSize)
            seg.startUs > 50_000L && meta.cues.isNotEmpty() ->
                MkvAudioDemuxer.findSeekOffsetPublic(channel, meta, (seg.startUs - 100_000L).coerceAtLeast(0L), fileSize)
            seg.startUs > 50_000L ->
                findMkvSeekOffsetBinary(channel, meta, (seg.startUs - 1_500_000L).coerceAtLeast(0L), fileSize).first
            else -> meta.segmentDataOffset
        }

        val trackNum = vt.trackNumber
        val strip = vt.headerStripBytes
        val out = ArrayList<Fmp4Muxer.RawVideoFrame>(160)
        var started = seg.index == 0
        var stopScan = false
        var scanPos = startOffset

        while (scanPos < fileSize && !stopScan) {
            val elem = ContainerInspector.readElementHeader(channel, scanPos) ?: break
            val elemEnd = if (elem.unknownSize) fileSize else min(fileSize, elem.dataOffset + elem.size)
            if (elem.id == 0x1F43B675L) { // Cluster
                var clusterTs = 0L
                var cPos = elem.dataOffset
                while (cPos < elemEnd && !stopScan) {
                    val child = ContainerInspector.readElementHeader(channel, cPos) ?: break
                    val childEnd = if (child.unknownSize) elemEnd else min(elemEnd, child.dataOffset + child.size)
                    when (child.id) {
                        0xE7L -> clusterTs = ContainerInspector.readUintPublic(channel, child.dataOffset, child.size.toInt())
                        0xA3L -> { // SimpleBlock
                            val pkt = readMkvVideoBlock(channel, child.dataOffset, child.size, trackNum, clusterTs, meta.timecodeScaleNs, strip)
                            if (pkt != null) {
                                if (!started) {
                                    if (pkt.isKeyFrame && pkt.ptsUs >= seg.startUs - 45_000L) {
                                        started = true
                                        out.add(normalizeVideoSampleBytes(pkt, vt.mimeType))
                                    }
                                } else {
                                    if (!isLast && pkt.isKeyFrame && pkt.ptsUs >= seg.endUs - 45_000L) {
                                        stopScan = true
                                    } else {
                                        out.add(normalizeVideoSampleBytes(pkt, vt.mimeType))
                                    }
                                }
                            }
                        }
                        0xA0L -> { // BlockGroup
                            var bPos = child.dataOffset
                            var pkt: Fmp4Muxer.RawVideoFrame? = null
                            var hasRef = false
                            while (bPos < childEnd) {
                                val bc = ContainerInspector.readElementHeader(channel, bPos) ?: break
                                val bcEnd = if (bc.unknownSize) childEnd else min(childEnd, bc.dataOffset + bc.size)
                                when (bc.id) {
                                    0xA1L -> pkt = readMkvVideoBlock(channel, bc.dataOffset, bc.size, trackNum, clusterTs, meta.timecodeScaleNs, strip)
                                    0xFBL -> hasRef = true
                                }
                                if (bc.unknownSize) break
                                bPos = bcEnd
                            }
                            if (pkt != null) {
                                val resolved = if (!hasRef) pkt.copy(isKeyFrame = true) else pkt
                                if (!started) {
                                    if (resolved.isKeyFrame && resolved.ptsUs >= seg.startUs - 45_000L) {
                                        started = true
                                        out.add(normalizeVideoSampleBytes(resolved, vt.mimeType))
                                    }
                                } else {
                                    if (!isLast && resolved.isKeyFrame && resolved.ptsUs >= seg.endUs - 45_000L) {
                                        stopScan = true
                                    } else {
                                        out.add(normalizeVideoSampleBytes(resolved, vt.mimeType))
                                    }
                                }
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
        return out
    }

    private fun readMkvVideoBlock(
        channel: SeekableByteChannel,
        dataOffset: Long,
        size: Long,
        targetTrack: Long,
        clusterTs: Long,
        timecodeScaleNs: Long,
        strip: ByteArray?,
    ): Fmp4Muxer.RawVideoFrame? {
        if (size < 4L || size > 16L * 1024L * 1024L) return null
        val head = ContainerInspector.readBytesPublic(channel, dataOffset, min(16L, size).toInt())
        if (head.isEmpty()) return null
        val vint = ContainerInspector.parseVintFromArray(head, 0, maskLeadingBit = true) ?: return null
        if (vint.first != targetTrack) return null
        val hdrLen = vint.second + 3
        if (size <= hdrLen || vint.second + 2 >= head.size) return null

        val relTs = ((head[vint.second].toInt() shl 8) or (head[vint.second + 1].toInt() and 0xFF)).toShort().toLong()
        val flags = head[vint.second + 2].toInt() and 0xFF
        val isKey = (flags and 0x80) != 0
        val ptsUs = (((clusterTs + relTs) * timecodeScaleNs) / 1_000L).coerceAtLeast(0L)
        val raw = ContainerInspector.readBytesPublic(channel, dataOffset + hdrLen, (size - hdrLen).toInt())
        val finalBytes = if (strip != null && strip.isNotEmpty()) {
            ByteArray(strip.size + raw.size).also {
                System.arraycopy(strip, 0, it, 0, strip.size)
                System.arraycopy(raw, 0, it, strip.size, raw.size)
            }
        } else {
            raw
        }
        return Fmp4Muxer.RawVideoFrame(ptsUs = ptsUs, isKeyFrame = isKey, data = finalBytes)
    }

    /**
     * O(log N) binary-search Cluster locator for MKVs lacking a Cues index,
     * keeping remote seeks fast across 4-10 GB files over WebSocket.
     */
    private fun findMkvSeekOffsetBinary(
        channel: SeekableByteChannel,
        meta: MkvContainerMeta,
        targetUs: Long,
        fileSize: Long,
    ): Pair<Long, Long> {
        if (targetUs <= 50_000L || fileSize <= meta.segmentDataOffset + 256_000L) {
            return meta.segmentDataOffset to 0L
        }
        if (meta.cues.isNotEmpty()) {
            val offset = MkvAudioDemuxer.findSeekOffsetPublic(channel, meta, targetUs, fileSize)
            return offset to (targetUs * 1_000L)
        }

        val targetNs = targetUs * 1_000L
        var lo = meta.segmentDataOffset
        var hi = fileSize
        var bestOffset = meta.segmentDataOffset
        var bestTsNs = 0L

        for (step in 0 until 18) {
            if (hi - lo <= 512L * 1024L) break
            val mid = lo + (hi - lo) / 2L
            val windowStart = maxOf(lo, mid - 64L * 1024L)
            val windowEnd = minOf(hi, mid + 512L * 1024L)
            val found = scanWindowForValidCluster(channel, meta, windowStart, windowEnd, fileSize)
            if (found == null || found.first >= hi) {
                hi = mid
                continue
            }
            val (cPos, cNs) = found
            if (cNs <= targetNs) {
                bestOffset = cPos
                bestTsNs = cNs
                lo = (cPos + 16L).coerceAtMost(hi)
            } else {
                hi = cPos
            }
        }
        return bestOffset to bestTsNs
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
        if (buf.size < 12) return null
        for (i in 0..(buf.size - 12)) {
            if (buf[i] == 0x1F.toByte() &&
                buf[i + 1] == 0x43.toByte() &&
                buf[i + 2] == 0xB6.toByte() &&
                buf[i + 3] == 0x75.toByte()
            ) {
                val absPos = start + i.toLong()
                val elem = ContainerInspector.readElementHeader(channel, absPos) ?: continue
                if (elem.id != 0x1F43B675L) continue
                if (!elem.unknownSize && (elem.size < 8L || elem.dataOffset + elem.size > fileSize + 64L)) continue
                val elemEnd = if (elem.unknownSize) fileSize else min(fileSize, elem.dataOffset + elem.size)
                val ts = peekMkvClusterTimecode(channel, elem.dataOffset, min(elemEnd, elem.dataOffset + 256L)) ?: continue
                return absPos to (ts * meta.timecodeScaleNs)
            }
        }
        return null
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

            encoder = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC).apply {
                configure(encFmt, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            }
            val encInputSurface = encoder.createInputSurface()
            eglSurface = EglTranscodeSurface(encInputSurface)
            encoder.start()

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
                val enc = encoder ?: return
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
    ): Pair<Long, List<Fmp4Muxer.AudioSample>> {
        val delayUs = audioDelayMs.toLong() * 1_000L
        val srcStartUs = (segStartUs - delayUs).coerceAtLeast(0L)
        val srcEndUs = (segEndUs - delayUs).coerceAtLeast(srcStartUs + 20_000L)

        if (copyDirectly) {
            val sr = audioTrack.sampleRate.coerceAtLeast(8000)
            val packets = readRawAudioPackets(blockCache, mkv, audioTrack, srcStartUs, srcEndUs + 25_000L)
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
                    val startOffset = findMkvSeekOffsetBinary(ch, mkv, fromUs, fileSize).first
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

        if (mime == MediaFormat.MIMETYPE_AUDIO_RAW) {
            val pkts = readRawAudioPackets(blockCache, mkv, audioTrack, decodeFromUs, maxSourceEndUs)
            for (p in pkts) {
                if (pcmOut.size() >= neededBytes) break
                collectResampledFrame(p.ptsUs, audioTrack.sampleRate, audioTrack.channels, AudioFormat.ENCODING_PCM_16BIT, p.data, p.data.size)
            }
            return padPcmToSize(pcmOut.toByteArray(), neededBytes)
        }

        val useFfmpeg = AndroidMediaAudioBridge.shouldPreferFfmpeg(mime) && FfmpegPcmBridge.supportsMime(mime)
        var decoded = false

        if (useFfmpeg) {
            val pkts = readRawAudioPackets(blockCache, mkv, audioTrack, decodeFromUs, maxSourceEndUs)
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
            val pkts = readRawAudioPackets(blockCache, mkv, audioTrack, decodeFromUs, maxSourceEndUs)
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
            val pkts = readRawAudioPackets(blockCache, mkv, audioTrack, decodeFromUs, maxSourceEndUs)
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
        val scale = minOf(1920.0 / srcW, 1080.0 / srcH, 1.0)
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
