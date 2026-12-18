package com.example.server

import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaCodecList
import android.media.MediaExtractor
import android.media.MediaFormat
import android.os.ParcelFileDescriptor
import androidx.media3.common.util.UnstableApi
import androidx.media3.decoder.ffmpeg.FfmpegPcmBridge
import com.example.storage.VirtualStorage
import java.io.File
import java.io.FileInputStream
import java.io.OutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Locale

@androidx.annotation.OptIn(UnstableApi::class)
class AndroidMediaAudioBridge(
    private val storage: VirtualStorage,
    cacheDir: File? = null,
) : MediaAudioBridge {

    private val codecInfos by lazy {
        MediaCodecList(MediaCodecList.ALL_CODECS).codecInfos
    }

    private val probeCache = MediaProbeCache(cacheDir, scope = "local")

    private val cacheLock = Any()
    private val mkvMetaCache = object : LinkedHashMap<String, MkvContainerMeta>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, MkvContainerMeta>): Boolean = size > 16
    }
    private val mp4MetaCache = object : LinkedHashMap<String, Mp4ContainerMeta>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Mp4ContainerMeta>): Boolean = size > 16
    }
    private val inspectCache = object : LinkedHashMap<String, MediaInspectResult>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, MediaInspectResult>): Boolean = size > 16
    }

    private val jellyfinEngine by lazy {
        JellyfinMediaEngine(
            storage = storage,
            inspectProvider = ::inspect,
            mkvMetaProvider = ::loadOrGetMkvMeta,
            mp4MetaProvider = ::loadOrGetMp4Meta,
            probeCache = probeCache,
        )
    }

    private fun buildCacheKey(virtualPath: String): String {
        val stat = storage.stat(virtualPath)
        return "$virtualPath|${stat?.size ?: -1L}|${stat?.lastModified ?: -1L}"
    }

    private fun getCachedMkvMeta(key: String): MkvContainerMeta? = synchronized(cacheLock) { mkvMetaCache[key] }
    private fun putCachedMkvMeta(key: String, meta: MkvContainerMeta) {
        synchronized(cacheLock) { mkvMetaCache[key] = meta }
    }

    private fun getCachedMp4Meta(key: String): Mp4ContainerMeta? = synchronized(cacheLock) { mp4MetaCache[key] }
    private fun putCachedMp4Meta(key: String, meta: Mp4ContainerMeta) {
        synchronized(cacheLock) { mp4MetaCache[key] = meta }
    }

    private fun loadOrGetMkvMeta(virtualPath: String): MkvContainerMeta? {
        val key = buildCacheKey(virtualPath)
        getCachedMkvMeta(key)?.let { return it }
        val pfd = storage.openFileDescriptor(virtualPath) ?: return null
        return try {
            FileInputStream(pfd.fileDescriptor).use { fis ->
                ContainerInspector.parseMkvMeta(fis.channel)?.also { putCachedMkvMeta(key, it) }
            }
        } catch (_: Throwable) {
            null
        } finally {
            runCatching { pfd.close() }
        }
    }

    private fun loadOrGetMp4Meta(virtualPath: String): Mp4ContainerMeta? {
        val key = buildCacheKey(virtualPath)
        getCachedMp4Meta(key)?.let { return it }
        val pfd = storage.openFileDescriptor(virtualPath) ?: return null
        return try {
            FileInputStream(pfd.fileDescriptor).use { fis ->
                ContainerInspector.parseMp4Meta(fis.channel)?.also { putCachedMp4Meta(key, it) }
            }
        } catch (_: Throwable) {
            null
        } finally {
            runCatching { pfd.close() }
        }
    }

    override fun inspect(virtualPath: String): MediaInspectResult? {
        val stat = storage.stat(virtualPath)
        val fileSize = stat?.size ?: -1L
        val lastModified = stat?.lastModified ?: -1L
        val cacheKey = "$virtualPath|$fileSize|$lastModified"
        val ext = virtualPath.substringAfterLast('.', "").lowercase(Locale.US)
        val externalSubs = findExternalSubtitles(virtualPath)
        synchronized(cacheLock) {
            inspectCache[cacheKey]?.let { cached ->
                val embedded = cached.subtitles.filter { !it.isExternal }
                return cached.copy(subtitles = externalSubs + embedded)
            }
        }
        probeCache.getInspect(virtualPath, fileSize, lastModified)?.let { diskCached ->
            synchronized(cacheLock) { inspectCache[cacheKey] = diskCached }
            val embedded = diskCached.subtitles.filter { !it.isExternal }
            return diskCached.copy(subtitles = externalSubs + embedded)
        }

        var mkvMeta: MkvContainerMeta? = getCachedMkvMeta(cacheKey)
        var mp4Meta: Mp4ContainerMeta? = getCachedMp4Meta(cacheKey)

        if (mkvMeta == null && mp4Meta == null) {
            val pfd = storage.openFileDescriptor(virtualPath) ?: return null
            try {
                FileInputStream(pfd.fileDescriptor).use { fis ->
                    val ch = fis.channel
                    mkvMeta = runCatching { ContainerInspector.parseMkvMeta(ch) }.getOrNull()?.also {
                        putCachedMkvMeta(cacheKey, it)
                    }
                    if (mkvMeta == null) {
                        mp4Meta = runCatching { ContainerInspector.parseMp4Meta(ch) }.getOrNull()?.also {
                            putCachedMp4Meta(cacheKey, it)
                        }
                    }
                }
            } catch (_: Throwable) {
                // Fall through to MediaExtractor
            } finally {
                runCatching { pfd.close() }
            }
        }

        val m = mkvMeta
        if (m != null) {
            val mkvVid = m.tracks.firstOrNull { it.trackType == 1 }
            val mkvAud = m.tracks.mapIndexedNotNull { idx, tr -> if (tr.trackType == 2) idx to tr else null }
            val needExtractorFallback = mkvVid == null || mkvVid.width <= 0 || mkvVid.height <= 0 || m.durationMs <= 0L
            val extractorResult = if (needExtractorFallback) inspectWithExtractor(virtualPath) else null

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
            synchronized(cacheLock) { inspectCache[cacheKey] = result }
            probeCache.putInspect(virtualPath, fileSize, lastModified, result)
            return result
        }

        val mp4 = mp4Meta
        if (mp4 != null) {
            val needExtractorFallback = mp4.videoTrack == null || mp4.width <= 0 || mp4.height <= 0 || mp4.durationMs <= 0L
            val extractorResult = if (needExtractorFallback) inspectWithExtractor(virtualPath) else null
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
            synchronized(cacheLock) { inspectCache[cacheKey] = result }
            probeCache.putInspect(virtualPath, fileSize, lastModified, result)
            return result
        }

        val extractorResult = inspectWithExtractor(virtualPath)
        val finalRes = extractorResult?.copy(subtitles = externalSubs, containerExt = ext) ?: if (externalSubs.isNotEmpty()) {
            MediaInspectResult(durationMs = 0L, audioTracks = emptyList(), subtitles = externalSubs, containerExt = ext)
        } else {
            null
        }
        if (finalRes != null) {
            synchronized(cacheLock) { inspectCache[cacheKey] = finalRes }
            probeCache.putInspect(virtualPath, fileSize, lastModified, finalRes)
        }
        return finalRes
    }

    override fun prewarm(virtualPath: String) {
        val stat = storage.stat(virtualPath)
        if (stat != null && probeCache.hasComplete(virtualPath, stat.size, stat.lastModified)) {
            return
        }
        val info = inspect(virtualPath) ?: return
        if (info.videoTrack != null) {
            getSegments(virtualPath)
        }
    }

    override fun planPlayback(virtualPath: String, caps: ClientPlaybackCaps): Pair<MediaInspectResult, PlaybackPlan>? {
        val inspectRes = inspect(virtualPath) ?: return null
        val ext = inspectRes.containerExt.ifBlank { virtualPath.substringAfterLast('.', "") }
        val plan = PlaybackPlanner.decide(inspectRes, ext, caps)
        return inspectRes to plan
    }

    override fun getSegments(virtualPath: String): List<MediaSegmentEntry> =
        jellyfinEngine.getSegments(virtualPath)

    override fun buildFmp4Init(
        virtualPath: String,
        mode: PlaybackMode,
        audioOrdinal: Int,
        copyAudioDirectly: Boolean,
    ): ByteArray? = jellyfinEngine.buildInitSegment(virtualPath, mode, audioOrdinal, copyAudioDirectly)

    override fun buildFmp4Segment(
        virtualPath: String,
        seqIndex: Int,
        mode: PlaybackMode,
        audioOrdinal: Int,
        copyAudioDirectly: Boolean,
        audioDelayMs: Int,
    ): ByteArray? = jellyfinEngine.buildMediaSegment(
        virtualPath = virtualPath,
        seqIndex = seqIndex,
        mode = mode,
        audioOrdinal = audioOrdinal,
        copyAudioDirectly = copyAudioDirectly,
        audioDelayMs = audioDelayMs,
    )

    override fun streamAudioAsWav(
        virtualPath: String,
        trackIndex: Int?,
        startSeconds: Double,
        output: OutputStream,
        trackNumber: Long?,
        audioOrdinal: Int?,
    ): Boolean {
        // For Matroska/WebM when a specific trackNumber or ordinal is known, demux strictly by EBML trackNumber first
        if (trackNumber != null && trackNumber > 0L) {
            val mkvOk = tryStreamMkvDirect(
                virtualPath = virtualPath,
                trackIndex = trackIndex,
                trackNumber = trackNumber,
                audioOrdinal = audioOrdinal,
                startSeconds = startSeconds,
                output = output,
            )
            if (mkvOk) return true
        }

        val extractorOk = streamViaExtractor(
            virtualPath = virtualPath,
            trackIndex = trackIndex,
            audioOrdinal = audioOrdinal,
            startSeconds = startSeconds,
            output = output,
        )
        if (extractorOk) return true

        // Fallback to direct Matroska/WebM demuxing + FFmpeg / MediaCodec
        return tryStreamMkvDirect(
            virtualPath = virtualPath,
            trackIndex = trackIndex,
            trackNumber = trackNumber,
            audioOrdinal = audioOrdinal,
            startSeconds = startSeconds,
            output = output,
        )
    }

    private fun tryStreamMkvDirect(
        virtualPath: String,
        trackIndex: Int?,
        trackNumber: Long?,
        audioOrdinal: Int?,
        startSeconds: Double,
        output: OutputStream,
    ): Boolean {
        val cacheKey = buildCacheKey(virtualPath)
        val pfd = storage.openFileDescriptor(virtualPath) ?: return false
        return try {
            FileInputStream(pfd.fileDescriptor).use { fis ->
                val ch = fis.channel
                val meta = getCachedMkvMeta(cacheKey)
                    ?: ContainerInspector.parseMkvMeta(ch)?.also { putCachedMkvMeta(cacheKey, it) }
                    ?: return false
                MkvAudioDemuxer.streamAudioAsWav(
                    channel = ch,
                    meta = meta,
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
        } finally {
            runCatching { pfd.close() }
        }
    }

    override fun streamCompatVideoAsWebm(
        virtualPath: String,
        startSeconds: Double,
        output: OutputStream,
    ): Boolean {
        val pfd = storage.openFileDescriptor(virtualPath) ?: return false
        return pfd.use { descriptor ->
            VideoCompatTranscoder.streamWebm(descriptor, startSeconds, output)
        }
    }

    override fun extractSubtitlesAsVtt(
        virtualPath: String,
        trackNumber: Long?,
        externalSubPath: String?,
    ): String? {
        if (!externalSubPath.isNullOrBlank()) {
            val handle = storage.openStream(externalSubPath) ?: return null
            return handle.use { h ->
                val bytes = h.openInputStream(0L).use { input ->
                    val maxBytes = 4 * 1024 * 1024
                    val raw = input.readBytes()
                    if (raw.size > maxBytes) raw.copyOf(maxBytes) else raw
                }
                val ext = h.name.substringAfterLast('.', "srt")
                ContainerInspector.convertSrtOrAssToVtt(String(bytes, Charsets.UTF_8), ext)
            }
        }

        val targetTrack = trackNumber ?: return null
        val pfd = storage.openFileDescriptor(virtualPath) ?: return null
        return try {
            FileInputStream(pfd.fileDescriptor).use { fis ->
                val ch = fis.channel
                val meta = ContainerInspector.parseMkvMeta(ch) ?: return null
                ContainerInspector.extractMkvSubtitlesAsVtt(ch, meta, targetTrack)
            }
        } catch (_: Throwable) {
            null
        } finally {
            runCatching { pfd.close() }
        }
    }

    private fun inspectWithExtractor(virtualPath: String): MediaInspectResult? {
        val pfd = storage.openFileDescriptor(virtualPath) ?: return null
        val extractor = MediaExtractor()
        return try {
            setExtractorDataSource(extractor, pfd)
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
            runCatching { pfd.close() }
        }
    }

    private fun streamViaExtractor(
        virtualPath: String,
        trackIndex: Int?,
        audioOrdinal: Int?,
        startSeconds: Double,
        output: OutputStream,
    ): Boolean {
        val pfd = storage.openFileDescriptor(virtualPath) ?: return false
        val extractor = MediaExtractor()
        var codec: MediaCodec? = null
        var headerWritten = false
        return try {
            setExtractorDataSource(extractor, pfd)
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

            // Use FFmpeg software decoder directly for AC-3 / E-AC-3 / DTS / TrueHD / ALAC / Vorbis
            if (shouldPreferFfmpeg(mime) && FfmpegPcmBridge.supportsMime(mime)) {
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

            // Try platform MediaCodec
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
                                    c.queueInputBuffer(
                                        inIdx,
                                        0,
                                        0,
                                        0L,
                                        MediaCodec.BUFFER_FLAG_END_OF_STREAM,
                                    )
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

            // Fallback to FFmpeg software decoder on same track if MediaCodec failed before emitting audio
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
            headerWritten
        } finally {
            runCatching { codec?.stop() }
            runCatching { codec?.release() }
            runCatching { extractor.release() }
            runCatching { pfd.close() }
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
            writeStreamingWavHeader(output, sampleRate, 2)
        }
        writer.flush()
    }

    private fun setExtractorDataSource(extractor: MediaExtractor, pfd: ParcelFileDescriptor) {
        val len = pfd.statSize
        if (len > 0L) {
            extractor.setDataSource(pfd.fileDescriptor, 0L, len)
        } else {
            extractor.setDataSource(pfd.fileDescriptor)
        }
    }

    private fun isMimeDecodable(mime: String): Boolean {
        if (mime == MediaFormat.MIMETYPE_AUDIO_RAW) return true
        if (FfmpegPcmBridge.supportsMime(mime)) return true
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

    private fun findExternalSubtitles(virtualPath: String): List<MediaSubtitleTrackInfo> {
        val normalized = virtualPath.trimEnd('/')
        val parentDir = normalized.substringBeforeLast('/', "").ifEmpty { "/" }
        val videoName = normalized.substringAfterLast('/')
        val videoBase = videoName.substringBeforeLast('.').lowercase(Locale.US)
        val entries = storage.listDirectory(parentDir).getOrNull().orEmpty()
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

    companion object {
        fun shouldPreferFfmpeg(mime: String): Boolean {
            val m = mime.lowercase(Locale.US)
            return m in setOf(
                "audio/ac3",
                "audio/eac3",
                "audio/eac3-joc",
                "audio/vnd.dts",
                "audio/vnd.dts.hd",
                "audio/true-hd",
                "audio/alac",
                "audio/vorbis",
                "audio/mpeg-l1",
                "audio/mpeg-l2",
                "audio/3gpp",
                "audio/amr-wb",
                "audio/g711-mlaw",
                "audio/g711-alaw",
            )
        }

        fun convertToStereo16(src: ByteArray, length: Int, channels: Int, pcmEncoding: Int): ByteArray {
            if (pcmEncoding == AudioFormat.ENCODING_PCM_16BIT) {
                return downmixStereo16(src, length, channels)
            }
            val chCount = channels.coerceAtLeast(1)
            val bytesPerSample = when (pcmEncoding) {
                AudioFormat.ENCODING_PCM_FLOAT, AudioFormat.ENCODING_PCM_32BIT -> 4
                AudioFormat.ENCODING_PCM_24BIT_PACKED -> 3
                AudioFormat.ENCODING_PCM_8BIT -> 1
                else -> 2
            }
            val bytesPerFrame = chCount * bytesPerSample
            if (bytesPerFrame <= 0 || length < bytesPerFrame) return ByteArray(0)
            val frames = length / bytesPerFrame
            val normalized16 = ByteArray(frames * chCount * 2)
            val inBuf = ByteBuffer.wrap(src, 0, frames * bytesPerFrame).order(ByteOrder.LITTLE_ENDIAN)
            val out16 = ByteBuffer.wrap(normalized16).order(ByteOrder.LITTLE_ENDIAN)

            for (s in 0 until frames * chCount) {
                val sample16: Short = when (pcmEncoding) {
                    AudioFormat.ENCODING_PCM_FLOAT -> {
                        val f = inBuf.float.coerceIn(-1.0f, 1.0f)
                        (f * 32767.0f).toInt().toShort()
                    }
                    AudioFormat.ENCODING_PCM_32BIT -> (inBuf.int shr 16).toShort()
                    AudioFormat.ENCODING_PCM_24BIT_PACKED -> {
                        val b0 = inBuf.get().toInt() and 0xFF
                        val b1 = inBuf.get().toInt() and 0xFF
                        val b2 = inBuf.get().toInt()
                        val v24 = b0 or (b1 shl 8) or (b2 shl 16)
                        (v24 shr 8).toShort()
                    }
                    AudioFormat.ENCODING_PCM_8BIT -> (((inBuf.get().toInt() and 0xFF) - 128) shl 8).toShort()
                    else -> inBuf.short
                }
                out16.putShort(sample16)
            }
            return downmixStereo16(normalized16, normalized16.size, chCount)
        }

        private fun downmixStereo16(src: ByteArray, length: Int, channels: Int): ByteArray {
            if (channels == 2) {
                return if (length == src.size) src else src.copyOf(length)
            }
            val bytesPerFrame = channels * 2
            if (bytesPerFrame <= 0 || length < bytesPerFrame) return ByteArray(0)
            val frames = length / bytesPerFrame
            val out = ByteArray(frames * 4)
            val inBuf = ByteBuffer.wrap(src, 0, frames * bytesPerFrame).order(ByteOrder.LITTLE_ENDIAN)
            val outBuf = ByteBuffer.wrap(out).order(ByteOrder.LITTLE_ENDIAN)

            for (f in 0 until frames) {
                when (channels) {
                    1 -> {
                        val s = inBuf.short
                        outBuf.putShort(s)
                        outBuf.putShort(s)
                    }
                    6 -> {
                        val fl = inBuf.short.toInt()
                        val fr = inBuf.short.toInt()
                        val fc = inBuf.short.toInt()
                        inBuf.short // LFE
                        val bl = inBuf.short.toInt()
                        val br = inBuf.short.toInt()
                        val l = (fl + (fc * 0.707f) + (bl * 0.5f)).toInt().coerceIn(-32768, 32767)
                        val r = (fr + (fc * 0.707f) + (br * 0.5f)).toInt().coerceIn(-32768, 32767)
                        outBuf.putShort(l.toShort())
                        outBuf.putShort(r.toShort())
                    }
                    else -> {
                        var leftAcc = 0f
                        var rightAcc = 0f
                        for (c in 0 until channels) {
                            val s = inBuf.short.toInt()
                            when {
                                c == 0 -> leftAcc += s
                                c == 1 -> rightAcc += s
                                c == 2 && channels >= 5 -> {
                                    leftAcc += s * 0.707f
                                    rightAcc += s * 0.707f
                                }
                                c % 2 == 0 -> leftAcc += s * 0.5f
                                else -> rightAcc += s * 0.5f
                            }
                        }
                        outBuf.putShort(leftAcc.toInt().coerceIn(-32768, 32767).toShort())
                        outBuf.putShort(rightAcc.toInt().coerceIn(-32768, 32767).toShort())
                    }
                }
            }
            return out
        }

        fun writeStreamingWavHeader(output: OutputStream, sampleRate: Int, channels: Int) {
            val bitsPerSample = 16
            val byteRate = sampleRate * channels * bitsPerSample / 8
            val blockAlign = channels * bitsPerSample / 8
            val dataSize = 0x7FFF0000
            val riffSize = dataSize + 36

            val hdr = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN)
            hdr.put("RIFF".toByteArray(Charsets.US_ASCII))
            hdr.putInt(riffSize)
            hdr.put("WAVE".toByteArray(Charsets.US_ASCII))
            hdr.put("fmt ".toByteArray(Charsets.US_ASCII))
            hdr.putInt(16)
            hdr.putShort(1)
            hdr.putShort(channels.toShort())
            hdr.putInt(sampleRate)
            hdr.putInt(byteRate)
            hdr.putShort(blockAlign.toShort())
            hdr.putShort(bitsPerSample.toShort())
            hdr.put("data".toByteArray(Charsets.US_ASCII))
            hdr.putInt(dataSize)
            output.write(hdr.array())
            output.flush()
        }
    }
}
