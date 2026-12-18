package com.example.server

import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaExtractor
import android.media.MediaFormat
import android.os.ParcelFileDescriptor
import androidx.media3.common.util.UnstableApi
import androidx.media3.decoder.ffmpeg.FfmpegPcmBridge
import com.example.storage.VirtualStorage
import java.io.ByteArrayOutputStream
import java.io.FileInputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.channels.FileChannel
import java.util.Locale
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.math.min
import kotlin.math.roundToLong

/**
 * Core Jellyfin-inspired on-demand fMP4 streaming engine for Servy.
 * Generates:
 *  - Fast GOP-aligned [MediaSegmentEntry] tables per media file (MKV Cues, MP4 stss, or Extractor).
 *  - Initialization segments (`init.mp4`) for Remux or Hardware GPU H.264 Transcode.
 *  - Media segments (`seg.m4s`) with exact DTS/PTS (`trun` v1 CTOs) and sample-grid-locked
 *    48 kHz AAC-LC audio (either direct-copied stereo AAC or FFmpeg/MediaCodec -> AAC encode).
 */
@androidx.annotation.OptIn(UnstableApi::class)
internal class JellyfinMediaEngine(
    private val storage: VirtualStorage,
    private val inspectProvider: (String) -> MediaInspectResult?,
    private val mkvMetaProvider: (String) -> MkvContainerMeta?,
    private val mp4MetaProvider: (String) -> Mp4ContainerMeta?,
    private val probeCache: MediaProbeCache? = null,
) {
    private val cacheLock = Any()
    private val segmentCache = object : LinkedHashMap<String, List<MediaSegmentEntry>>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, List<MediaSegmentEntry>>): Boolean = size > 16
    }
    private val avcConfigCache = object : LinkedHashMap<String, ByteArray>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, ByteArray>): Boolean = size > 16
    }
    private val segmentByteCache = object : LinkedHashMap<String, ByteArray>(12, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, ByteArray>): Boolean = size > 10
    }
    private val inFlightSegments = ConcurrentHashMap<String, CompletableFuture<ByteArray?>>()
    private val prefetchExecutor = Executors.newFixedThreadPool(2) { runnable ->
        Thread(runnable, "servy-local-seg-prefetch").apply { isDaemon = true }
    }

    private fun cacheKey(virtualPath: String): String {
        val stat = storage.stat(virtualPath)
        return "$virtualPath|${stat?.size ?: -1L}|${stat?.lastModified ?: -1L}"
    }

    fun getSegments(virtualPath: String): List<MediaSegmentEntry> {
        val stat = storage.stat(virtualPath)
        val fileSize = stat?.size ?: -1L
        val lastModified = stat?.lastModified ?: -1L
        val key = "$virtualPath|$fileSize|$lastModified"
        synchronized(cacheLock) {
            segmentCache[key]?.let { return it }
        }
        probeCache?.getSegments(virtualPath, fileSize, lastModified)?.let { diskSegs ->
            synchronized(cacheLock) { segmentCache[key] = diskSegs }
            return diskSegs
        }
        val inspect = inspectProvider(virtualPath) ?: return emptyList()
        val mkv = mkvMetaProvider(virtualPath)
        val built: List<MediaSegmentEntry> = when {
            mkv != null -> {
                var cues = mkv.cues
                if (cues.isEmpty()) {
                    val pfd = storage.openFileDescriptor(virtualPath)
                    if (pfd != null) {
                        cues = pfd.use { d ->
                            FileInputStream(d.fileDescriptor).use { fis ->
                                ContainerInspector.scanMkvClusterCues(fis.channel, mkv)
                            }
                        }
                    }
                }
                val vTrackNum = mkv.tracks.firstOrNull { it.trackType == 1 }?.trackNumber ?: 0L
                MediaSegmentIndex.fromMkvCues(cues, inspect.durationMs, vTrackNum)
            }
            else -> {
                val mp4 = mp4MetaProvider(virtualPath)
                if (mp4 != null && mp4.keyframeTimesUs.isNotEmpty()) {
                    MediaSegmentIndex.fromKeyframeTimesUs(mp4.keyframeTimesUs, inspect.durationMs)
                } else {
                    val extractorKeys = discoverExtractorKeyframes(virtualPath, inspect.durationMs)
                    if (extractorKeys.isNotEmpty()) {
                        MediaSegmentIndex.fromKeyframeTimesUs(extractorKeys, inspect.durationMs)
                    } else {
                        MediaSegmentIndex.uniform(inspect.durationMs)
                    }
                }
            }
        }
        val nonEmpty = built.ifEmpty { MediaSegmentIndex.uniform(inspect.durationMs.coerceAtLeast(4000L)) }
        synchronized(cacheLock) { segmentCache[key] = nonEmpty }
        probeCache?.putSegments(virtualPath, fileSize, lastModified, nonEmpty)
        return nonEmpty
    }

    fun buildInitSegment(
        virtualPath: String,
        mode: PlaybackMode,
        audioOrdinal: Int,
        copyAudioDirectly: Boolean,
    ): ByteArray? {
        val inspect = inspectProvider(virtualPath) ?: return null
        val audioTrack = if (audioOrdinal >= 0) inspect.audioTracks.getOrNull(audioOrdinal) else null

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
                    sampleRate = AAC_SAMPLE_RATE,
                    channels = AAC_CHANNELS,
                    audioSpecificConfig = Fmp4Muxer.buildAacAsc(AAC_SAMPLE_RATE, AAC_CHANNELS),
                    language = audioTrack.language.ifBlank { "und" },
                )
            }
        } else {
            null
        }

        val videoCfg = if (mode == PlaybackMode.TRANSCODE) {
            val srcW = (inspect.videoTrack?.width ?: inspect.width).takeIf { it > 0 } ?: 1280
            val srcH = (inspect.videoTrack?.height ?: inspect.height).takeIf { it > 0 } ?: 720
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
            val vt = inspect.videoTrack ?: return null
            val priv = vt.codecPrivate ?: probeExtractorVideoCsd(virtualPath)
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
            durationMs = inspect.durationMs,
        )
        if (mode == PlaybackMode.REMUX) {
            prewarmRemuxStartup(virtualPath, audioOrdinal, copyAudioDirectly)
        }
        return initBytes
    }

    fun prewarmRemuxStartup(
        virtualPath: String,
        audioOrdinal: Int,
        copyAudioDirectly: Boolean,
    ) {
        val segments = getSegments(virtualPath)
        if (segments.isEmpty()) return
        val fileKey = cacheKey(virtualPath)
        scheduleNextSegmentPrefetch(virtualPath, fileKey, segments, 0, PlaybackMode.REMUX, audioOrdinal, copyAudioDirectly, 0)
        if (segments.size > 1) {
            scheduleNextSegmentPrefetch(virtualPath, fileKey, segments, 1, PlaybackMode.REMUX, audioOrdinal, copyAudioDirectly, 0)
        }
    }

    private fun segmentByteKey(
        fileKey: String,
        seqIndex: Int,
        mode: PlaybackMode,
        audioOrdinal: Int,
        copyAudioDirectly: Boolean,
        audioDelayMs: Int,
    ): String = "$fileKey|$seqIndex|${mode.name}|$audioOrdinal|$copyAudioDirectly|$audioDelayMs"

    fun buildMediaSegment(
        virtualPath: String,
        seqIndex: Int,
        mode: PlaybackMode,
        audioOrdinal: Int,
        copyAudioDirectly: Boolean,
        audioDelayMs: Int = 0,
    ): ByteArray? {
        val segments = getSegments(virtualPath)
        val seg = segments.getOrNull(seqIndex) ?: return null
        val fileKey = cacheKey(virtualPath)
        val segKey = segmentByteKey(fileKey, seqIndex, mode, audioOrdinal, copyAudioDirectly, audioDelayMs)
        synchronized(cacheLock) {
            segmentByteCache[segKey]?.let { cached ->
                if (mode == PlaybackMode.REMUX && seqIndex + 1 < segments.size) {
                    scheduleNextSegmentPrefetch(virtualPath, fileKey, segments, seqIndex + 1, mode, audioOrdinal, copyAudioDirectly, audioDelayMs)
                }
                return cached
            }
        }

        val inspect = inspectProvider(virtualPath) ?: return null
        val audioTrack = if (audioOrdinal >= 0) inspect.audioTracks.getOrNull(audioOrdinal) else null
        val isLast = seqIndex >= segments.lastIndex

        val built = buildOrJoinSegment(segKey, virtualPath, inspect, seg, isLast, mode, audioTrack, copyAudioDirectly, audioDelayMs)
        if (built != null && mode == PlaybackMode.REMUX) {
            if (seqIndex + 1 < segments.size) {
                scheduleNextSegmentPrefetch(virtualPath, fileKey, segments, seqIndex + 1, mode, audioOrdinal, copyAudioDirectly, audioDelayMs)
            }
            if (seqIndex + 2 < segments.size) {
                scheduleNextSegmentPrefetch(virtualPath, fileKey, segments, seqIndex + 2, mode, audioOrdinal, copyAudioDirectly, audioDelayMs)
            }
        }
        return built
    }

    private fun buildOrJoinSegment(
        segKey: String,
        virtualPath: String,
        inspect: MediaInspectResult,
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
            return runCatching { existing.get(20_000L, TimeUnit.MILLISECONDS) }.getOrNull()
        }
        return try {
            val result = if (mode == PlaybackMode.TRANSCODE) {
                buildTranscodeSegment(virtualPath, inspect, seg, isLast, audioTrack, copyAudioDirectly, audioDelayMs)
            } else {
                buildRemuxSegment(virtualPath, inspect, seg, isLast, audioTrack, copyAudioDirectly, audioDelayMs)
            }
            if (result != null && result.isNotEmpty() && result.size <= 16 * 1024 * 1024) {
                synchronized(cacheLock) { segmentByteCache[segKey] = result }
            }
            created.complete(result)
            result
        } catch (_: Throwable) {
            created.complete(null)
            null
        } finally {
            inFlightSegments.remove(segKey, created)
        }
    }

    private fun scheduleNextSegmentPrefetch(
        virtualPath: String,
        fileKey: String,
        segments: List<MediaSegmentEntry>,
        nextSeqIndex: Int,
        mode: PlaybackMode,
        audioOrdinal: Int,
        copyAudioDirectly: Boolean,
        audioDelayMs: Int,
    ) {
        if (nextSeqIndex !in segments.indices) return
        val nextKey = segmentByteKey(fileKey, nextSeqIndex, mode, audioOrdinal, copyAudioDirectly, audioDelayMs)
        synchronized(cacheLock) {
            if (segmentByteCache.containsKey(nextKey)) return
        }
        if (inFlightSegments.containsKey(nextKey)) return
        val inspect = inspectProvider(virtualPath) ?: return
        val audioTrack = if (audioOrdinal >= 0) inspect.audioTracks.getOrNull(audioOrdinal) else null
        val nextSeg = segments[nextSeqIndex]
        val isLast = nextSeqIndex >= segments.lastIndex
        runCatching {
            prefetchExecutor.execute {
                buildOrJoinSegment(nextKey, virtualPath, inspect, nextSeg, isLast, mode, audioTrack, copyAudioDirectly, audioDelayMs)
            }
        }
    }

    private fun buildRemuxSegment(
        virtualPath: String,
        inspect: MediaInspectResult,
        seg: MediaSegmentEntry,
        isLast: Boolean,
        audioTrack: MediaAudioTrackInfo?,
        copyAudioDirectly: Boolean,
        audioDelayMs: Int,
    ): ByteArray? {
        val mkv = mkvMetaProvider(virtualPath)
        val vt = inspect.videoTrack ?: return null
        val rawVideoFrames: List<Fmp4Muxer.RawVideoFrame>

        if (mkv != null) {
            val pfd = storage.openFileDescriptor(virtualPath) ?: return null
            rawVideoFrames = pfd.use { d ->
                FileInputStream(d.fileDescriptor).use { fis ->
                    readMkvVideoSegment(fis.channel, mkv, vt, seg, isLast)
                }
            }
        } else {
            rawVideoFrames = readExtractorVideoSegment(virtualPath, vt, seg, isLast)
        }

        if (rawVideoFrames.isEmpty()) return null

        val fps = vt.fps.coerceIn(10.0, 120.0)
        val fallbackFrameDurUs = (1_000_000.0 / fps).toLong().coerceAtLeast(8_000L)
        val minVideoPtsUs = rawVideoFrames.minOf { it.ptsUs }
        val maxVideoEndUs = maxOf(
            seg.endUs,
            rawVideoFrames.maxOf { it.ptsUs } + fallbackFrameDurUs,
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
                virtualPath = virtualPath,
                mkv = mkv,
                audioTrack = audioTrack,
                segStartUs = effAudioStartUs,
                segEndUs = effAudioEndUs,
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
        virtualPath: String,
        inspect: MediaInspectResult,
        seg: MediaSegmentEntry,
        isLast: Boolean,
        audioTrack: MediaAudioTrackInfo?,
        copyAudioDirectly: Boolean,
        audioDelayMs: Int,
    ): ByteArray? {
        val rawFrames = transcodeVideoSegmentWithGpu(virtualPath, inspect, seg, isLast)
        if (rawFrames.isEmpty()) return null

        val fps = (inspect.videoTrack?.fps ?: 24.0).coerceIn(12.0, 60.0)
        val fallbackFrameDurUs = (1_000_000.0 / fps).toLong().coerceAtLeast(10_000L)
        val (videoBaseTicks, videoSamples) = Fmp4Muxer.computeVideoSamples(
            rawFrames = rawFrames,
            fallbackFrameDurationUs = fallbackFrameDurUs,
            segmentEndUs = if (!isLast) seg.endUs else null,
        )

        val mkv = mkvMetaProvider(virtualPath)
        val (audioBaseTicks, audioSamples) = if (audioTrack != null) {
            buildSegmentAudio(
                virtualPath = virtualPath,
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
        channel: FileChannel,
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
        channel: FileChannel,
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

    private fun normalizeVideoSampleBytes(frame: Fmp4Muxer.RawVideoFrame, mimeType: String): Fmp4Muxer.RawVideoFrame {
        val m = mimeType.lowercase(Locale.US)
        if ((m == "video/avc" || m == "video/hevc") && Fmp4Muxer.isAnnexB(frame.data)) {
            return frame.copy(data = Fmp4Muxer.annexBToLengthPrefixed(frame.data))
        }
        return frame
    }

    private fun readExtractorVideoSegment(
        virtualPath: String,
        vt: MediaVideoTrackInfo,
        seg: MediaSegmentEntry,
        isLast: Boolean,
    ): List<Fmp4Muxer.RawVideoFrame> {
        val pfd = storage.openFileDescriptor(virtualPath) ?: return emptyList()
        val extractor = MediaExtractor()
        val out = ArrayList<Fmp4Muxer.RawVideoFrame>(160)
        return pfd.use { d ->
            try {
                setExtractorDataSource(extractor, d)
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
    }

    private fun transcodeVideoSegmentWithGpu(
        virtualPath: String,
        inspect: MediaInspectResult,
        seg: MediaSegmentEntry,
        isLast: Boolean,
    ): List<Fmp4Muxer.RawVideoFrame> {
        val pfd = storage.openFileDescriptor(virtualPath) ?: return emptyList()
        val extractor = MediaExtractor()
        var decoder: MediaCodec? = null
        var encoder: MediaCodec? = null
        var eglSurface: EglTranscodeSurface? = null

        return pfd.use { d ->
            try {
                setExtractorDataSource(extractor, d)
                val vIdx = findVideoExtractorIndex(extractor, inspect.videoTrack?.extractorIndex ?: -1) ?: return emptyList()
                val inFmt = extractor.getTrackFormat(vIdx)
                val inMime = inFmt.getString(MediaFormat.KEY_MIME)?.lowercase(Locale.US) ?: return emptyList()
                val srcW = (inspect.videoTrack?.width ?: inFmt.getIntegerOr(MediaFormat.KEY_WIDTH, 1280)).coerceAtLeast(16)
                val srcH = (inspect.videoTrack?.height ?: inFmt.getIntegerOr(MediaFormat.KEY_HEIGHT, 720)).coerceAtLeast(16)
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
    }

    private fun buildSegmentAudio(
        virtualPath: String,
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
            val packets = readRawAudioPackets(virtualPath, mkv, audioTrack, srcStartUs, srcEndUs + 25_000L)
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

        // Exact sample-grid alignment at 48 kHz AAC-LC so segments stitch with ZERO gaps
        val startAacFrame = ((segStartUs.toDouble() * AAC_SAMPLE_RATE) / 1_000_000.0 / 1024.0).roundToLong()
        val endAacFrame = ((segEndUs.toDouble() * AAC_SAMPLE_RATE) / 1_000_000.0 / 1024.0).roundToLong()
        val targetFrameCount = (endAacFrame - startAacFrame).coerceAtLeast(1L).toInt()
        val gridStartUs = ((startAacFrame * 1024.0 * 1_000_000.0) / AAC_SAMPLE_RATE).toLong()
        val alignedSrcStartUs = (gridStartUs - delayUs).coerceAtLeast(0L)
        val warmupSrcStartUs = (alignedSrcStartUs - 320_000L).coerceAtLeast(0L)
        val alignedSrcEndUs = (((endAacFrame * 1024.0 * 1_000_000.0) / AAC_SAMPLE_RATE).toLong() - delayUs + 120_000L)

        val pcm48Stereo = decodeAudioToStereo48kPcm(
            virtualPath = virtualPath,
            mkv = mkv,
            audioTrack = audioTrack,
            decodeFromUs = warmupSrcStartUs,
            targetStartUs = alignedSrcStartUs,
            targetSamplesCount = (targetFrameCount + 3) * 1024, // +1 warmup + 2 flush tail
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
        virtualPath: String,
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
                val pfd = storage.openFileDescriptor(virtualPath) ?: return emptyList()
                pfd.use { d ->
                    FileInputStream(d.fileDescriptor).use { fis ->
                        val ch = fis.channel
                        val fileSize = ch.size()
                        val startOffset = MkvAudioDemuxer.findSeekOffsetPublic(ch, mkv, fromUs, fileSize)
                        val iter = MkvAudioDemuxer.iteratePacketsPublic(ch, mkv, mkvTrack, startOffset, fileSize)
                        while (iter.hasNext()) {
                            val pkt = iter.next()
                            if (pkt.first > untilUs) break
                            out.add(EncodedAudioPkt(pkt.first, pkt.second))
                        }
                    }
                }
                return out
            }
        }

        val pfd = storage.openFileDescriptor(virtualPath) ?: return emptyList()
        val extractor = MediaExtractor()
        return pfd.use { d ->
            try {
                setExtractorDataSource(extractor, d)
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
    }

    private fun decodeAudioToStereo48kPcm(
        virtualPath: String,
        mkv: MkvContainerMeta?,
        audioTrack: MediaAudioTrackInfo,
        decodeFromUs: Long,
        targetStartUs: Long,
        targetSamplesCount: Int,
        includeOneWarmupFrame: Boolean,
        maxSourceEndUs: Long,
    ): ByteArray {
        // Place output cursor 1024 samples (21.333ms) earlier if we want 1 warmup frame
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
            val pcm48 = if (sr == AAC_SAMPLE_RATE) stereo16 else resampleStereo16(stereo16, sr, AAC_SAMPLE_RATE)
            val totalFrames = pcm48.size / 4
            if (totalFrames <= 0) return
            val durUs = (totalFrames.toLong() * 1_000_000L) / AAC_SAMPLE_RATE
            val endUs = ptsUs + durUs
            if (endUs <= effectiveStartUs) return

            var skipBytes = 0
            if (ptsUs < effectiveStartUs) {
                val skipFrames = (((effectiveStartUs - ptsUs) * AAC_SAMPLE_RATE) / 1_000_000L).toInt().coerceIn(0, totalFrames)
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
            val pkts = readRawAudioPackets(virtualPath, mkv, audioTrack, decodeFromUs, maxSourceEndUs)
            for (p in pkts) {
                if (pcmOut.size() >= neededBytes) break
                collectResampledFrame(p.ptsUs, audioTrack.sampleRate, audioTrack.channels, AudioFormat.ENCODING_PCM_16BIT, p.data, p.data.size)
            }
            return padPcmToSize(pcmOut.toByteArray(), neededBytes)
        }

        val useFfmpeg = AndroidMediaAudioBridge.shouldPreferFfmpeg(mime) && FfmpegPcmBridge.supportsMime(mime)
        var decoded = false

        if (useFfmpeg) {
            val pkts = readRawAudioPackets(virtualPath, mkv, audioTrack, decodeFromUs, maxSourceEndUs)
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
            val pkts = readRawAudioPackets(virtualPath, mkv, audioTrack, decodeFromUs, maxSourceEndUs)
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
            val pkts = readRawAudioPackets(virtualPath, mkv, audioTrack, decodeFromUs, maxSourceEndUs)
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

    private fun padPcmToSize(raw: ByteArray, targetBytes: Int): ByteArray {
        if (raw.size >= targetBytes) return raw.copyOf(targetBytes)
        return raw.copyOf(targetBytes) // zero-padded silence tail if near EOF
    }

    private fun encodePcmToAacFrames(
        stereo48kPcm: ByteArray,
        skipLeadingWarmupFrame: Boolean,
        targetFrameCount: Int,
    ): List<ByteArray> {
        var codec: MediaCodec? = null
        val encoded = mutableListOf<ByteArray>()
        return try {
            val fmt = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, AAC_SAMPLE_RATE, AAC_CHANNELS).apply {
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
                                val ptsUs = ((offset.toLong() / 4L) * 1_000_000L) / AAC_SAMPLE_RATE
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
            // Pad missing tail frame with silent AAC frame if encoder emitted 1 fewer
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

    private fun probeExtractorVideoCsd(virtualPath: String): ByteArray? {
        val pfd = storage.openFileDescriptor(virtualPath) ?: return null
        val extractor = MediaExtractor()
        return pfd.use { d ->
            try {
                setExtractorDataSource(extractor, d)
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
    }

    private fun discoverExtractorKeyframes(virtualPath: String, durationMs: Long): List<Long> {
        if (durationMs <= 0L) return emptyList()
        val pfd = storage.openFileDescriptor(virtualPath) ?: return emptyList()
        val extractor = MediaExtractor()
        return pfd.use { d ->
            try {
                setExtractorDataSource(extractor, d)
                val vIdx = findVideoExtractorIndex(extractor, -1) ?: return emptyList()
                extractor.selectTrack(vIdx)
                val keys = mutableListOf<Long>()
                val totalUs = durationMs * 1_000L
                var probeUs = 0L
                var lastKeyUs = -1L
                while (probeUs < totalUs && keys.size < 4000) {
                    extractor.seekTo(probeUs, MediaExtractor.SEEK_TO_NEXT_SYNC)
                    val t = extractor.sampleTime
                    if (t < 0L) break
                    if (t > lastKeyUs) {
                        keys.add(t)
                        lastKeyUs = t
                        probeUs = maxOf(probeUs + MediaSegmentIndex.TARGET_SEGMENT_US, t + MediaSegmentIndex.MIN_SEGMENT_US)
                    } else {
                        probeUs += MediaSegmentIndex.TARGET_SEGMENT_US
                    }
                }
                keys
            } catch (_: Throwable) {
                emptyList()
            } finally {
                runCatching { extractor.release() }
            }
        }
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

    private fun setExtractorDataSource(extractor: MediaExtractor, pfd: ParcelFileDescriptor) {
        val len = pfd.statSize
        if (len > 0L) extractor.setDataSource(pfd.fileDescriptor, 0L, len)
        else extractor.setDataSource(pfd.fileDescriptor)
    }

    private fun MediaFormat.getIntegerOr(key: String, fallback: Int): Int =
        if (containsKey(key)) runCatching { getInteger(key) }.getOrDefault(fallback) else fallback

    companion object {
        const val AAC_SAMPLE_RATE = 48_000
        const val AAC_CHANNELS = 2
        // Minimal valid 48 kHz stereo AAC-LC silent raw block (fill element)
        private val SILENT_AAC_STEREO_FRAME = byteArrayOf(0x21, 0x10, 0x04, 0x60, 0x8C.toByte(), 0x1C)
    }
}
