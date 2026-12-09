package com.example.server

import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaFormat
import androidx.media3.common.util.UnstableApi
import androidx.media3.decoder.ffmpeg.FfmpegPcmBridge
import java.io.OutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.channels.SeekableByteChannel
import kotlin.math.min

/**
 * Direct Matroska/WebM audio demuxer + [FfmpegPcmBridge] / [MediaCodec] PCM/WAV streamer.
 */
@androidx.annotation.OptIn(UnstableApi::class)
internal object MkvAudioDemuxer {

    fun streamAudioAsWav(
        channel: SeekableByteChannel,
        meta: MkvContainerMeta,
        trackIndex: Int?,
        startSeconds: Double,
        output: OutputStream,
        isMimeDecodable: (String) -> Boolean,
        trackNumber: Long? = null,
        audioOrdinal: Int? = null,
    ): Boolean {
        val indexedTracks = meta.tracks.mapIndexed { idx, t -> idx to t }
            .filter { it.second.trackType == 2 }
        if (indexedTracks.isEmpty()) return false

        val chosen = selectTrack(indexedTracks, trackIndex, trackNumber, audioOrdinal, isMimeDecodable) ?: return false
        val mime = ContainerInspector.mkvCodecToMime(chosen.codecId)
        val decodable = mime == MediaFormat.MIMETYPE_AUDIO_RAW || isMimeDecodable(mime)
        if (!decodable) return false

        val targetUs = (startSeconds.coerceAtLeast(0.0) * 1_000_000.0).toLong()
        val fileSize = channel.size()
        val startOffset = findSeekOffset(channel, meta, targetUs, fileSize)

        if (mime == MediaFormat.MIMETYPE_AUDIO_RAW) {
            return streamRawMkvAudio(channel, meta, chosen, startOffset, fileSize, targetUs, output)
        }

        val preferFfmpeg = AndroidMediaAudioBridge.shouldPreferFfmpeg(mime)
        if (preferFfmpeg && FfmpegPcmBridge.supportsMime(mime)) {
            val packetIter = iterateMkvAudioPackets(channel, meta, chosen, startOffset, fileSize)
            if (streamWithFfmpeg(chosen, mime, packetIter, targetUs, output)) {
                return true
            }
        }

        // Try Android MediaCodec first for AAC/MP3/Opus/Vorbis/FLAC, with FFmpeg fallback
        val mediaCodecWritten = streamWithMediaCodec(channel, meta, chosen, mime, startOffset, fileSize, targetUs, output)
        if (mediaCodecWritten) return true

        if (FfmpegPcmBridge.supportsMime(mime)) {
            val freshOffset = findSeekOffset(channel, meta, targetUs, fileSize)
            val packetIter = iterateMkvAudioPackets(channel, meta, chosen, freshOffset, fileSize)
            return streamWithFfmpeg(chosen, mime, packetIter, targetUs, output)
        }
        return false
    }

    private fun streamWithFfmpeg(
        track: MkvTrackDetails,
        mime: String,
        packetIter: Iterator<AudioFramePacket>,
        targetUs: Long,
        output: OutputStream,
    ): Boolean {
        val initData = buildFfmpegInitData(track, mime)
        val writer = SampleExactAudioWriter(targetUs = targetUs, output = output)
        val ok = FfmpegPcmBridge.decodeStream(
            mime = mime,
            sampleRate = track.sampleRate.coerceAtLeast(8000),
            channels = track.channels.coerceAtLeast(1),
            initializationData = initData,
            nextPacket = {
                if (packetIter.hasNext()) {
                    val p = packetIter.next()
                    FfmpegPcmBridge.EncodedPacket(p.ptsUs, p.data, p.data.size)
                } else {
                    null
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

    private fun streamWithMediaCodec(
        channel: SeekableByteChannel,
        meta: MkvContainerMeta,
        chosen: MkvTrackDetails,
        mime: String,
        startOffset: Long,
        fileSize: Long,
        targetUs: Long,
        output: OutputStream,
    ): Boolean {
        val format = buildMediaFormat(chosen, mime)
        var codec: MediaCodec? = null
        val writer = SampleExactAudioWriter(targetUs = targetUs, output = output)
        return try {
            codec = MediaCodec.createDecoderByType(mime)
            codec.configure(format, null, null, 0)
            codec.start()

            var currentSampleRate = chosen.sampleRate.coerceAtLeast(8000)
            var currentChannels = chosen.channels.coerceAtLeast(1)
            var currentPcmEncoding = AudioFormat.ENCODING_PCM_16BIT
            val bufferInfo = MediaCodec.BufferInfo()
            var scratchBytes = ByteArray(32 * 1024)

            val packetIter = iterateMkvAudioPackets(channel, meta, chosen, startOffset, fileSize)
            var inputDone = false
            var outputDone = false

            while (!outputDone) {
                if (!inputDone) {
                    val inIdx = codec.dequeueInputBuffer(10_000L)
                    if (inIdx >= 0) {
                        val inBuf = codec.getInputBuffer(inIdx)
                        if (inBuf != null) {
                            if (packetIter.hasNext()) {
                                val pkt = packetIter.next()
                                inBuf.clear()
                                val toCopy = min(inBuf.remaining(), pkt.data.size)
                                inBuf.put(pkt.data, 0, toCopy)
                                codec.queueInputBuffer(inIdx, 0, toCopy, pkt.ptsUs, 0)
                            } else {
                                codec.queueInputBuffer(
                                    inIdx,
                                    0,
                                    0,
                                    0L,
                                    MediaCodec.BUFFER_FLAG_END_OF_STREAM,
                                )
                                inputDone = true
                            }
                        }
                    }
                }

                val outIdx = codec.dequeueOutputBuffer(bufferInfo, 10_000L)
                when {
                    outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        val outFmt = codec.outputFormat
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
                        val outBuf = codec.getOutputBuffer(outIdx)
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
                        codec.releaseOutputBuffer(outIdx, false)
                        if ((bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                            outputDone = true
                        }
                    }
                }
            }

            writer.flush()
            writer.hasWrittenHeader
        } catch (_: Throwable) {
            writer.hasWrittenHeader
        } finally {
            runCatching { codec?.stop() }
            runCatching { codec?.release() }
        }
    }

    private fun streamRawMkvAudio(
        channel: SeekableByteChannel,
        meta: MkvContainerMeta,
        track: MkvTrackDetails,
        startOffset: Long,
        fileSize: Long,
        targetUs: Long,
        output: OutputStream,
    ): Boolean {
        val sr = track.sampleRate.coerceAtLeast(8000)
        val isFloat = track.codecId.contains("FLOAT", ignoreCase = true)
        val encoding = if (isFloat) AudioFormat.ENCODING_PCM_FLOAT else AudioFormat.ENCODING_PCM_16BIT
        val writer = SampleExactAudioWriter(targetUs = targetUs, output = output)
        val iter = iterateMkvAudioPackets(channel, meta, track, startOffset, fileSize)
        while (iter.hasNext()) {
            val pkt = iter.next()
            writer.writeFrame(
                ptsUs = pkt.ptsUs,
                outSampleRate = sr,
                outChannels = track.channels,
                pcmEncoding = encoding,
                src = pkt.data,
                validBytes = pkt.data.size,
            )
        }
        if (!writer.hasWrittenHeader) {
            AndroidMediaAudioBridge.writeStreamingWavHeader(output, sr, 2)
        }
        writer.flush()
        return true
    }

    private fun selectTrack(
        indexedTracks: List<Pair<Int, MkvTrackDetails>>,
        requestedIndex: Int?,
        requestedTrackNumber: Long?,
        requestedOrdinal: Int?,
        isMimeDecodable: (String) -> Boolean,
    ): MkvTrackDetails? {
        if (requestedTrackNumber != null && requestedTrackNumber > 0L) {
            return indexedTracks.firstOrNull { it.second.trackNumber == requestedTrackNumber }?.second
        }
        if (requestedOrdinal != null && requestedOrdinal in indexedTracks.indices) {
            return indexedTracks[requestedOrdinal].second
        }
        if (requestedIndex != null) {
            return indexedTracks.firstOrNull { it.first == requestedIndex }?.second
                ?: indexedTracks.firstOrNull { it.second.trackNumber.toInt() == requestedIndex }?.second
        }
        val decodable = indexedTracks.map { it.second }.filter { t ->
            val m = ContainerInspector.mkvCodecToMime(t.codecId)
            m == MediaFormat.MIMETYPE_AUDIO_RAW || isMimeDecodable(m)
        }
        return decodable.firstOrNull { it.channels <= 2 } ?: decodable.firstOrNull()
    }

    internal fun buildFfmpegInitDataPublic(track: MkvTrackDetails, mime: String): List<ByteArray> =
        buildFfmpegInitData(track, mime)

    internal fun buildMediaFormatPublic(track: MkvTrackDetails, mime: String): MediaFormat =
        buildMediaFormat(track, mime)

    private fun buildFfmpegInitData(track: MkvTrackDetails, mime: String): List<ByteArray> {
        val csd = track.codecPrivate
        return when (mime) {
            "audio/mp4a-latm" -> listOf(if (csd != null && csd.isNotEmpty()) csd else buildAacAsc(track.sampleRate, track.channels))
            "audio/opus", "audio/alac" -> if (csd != null && csd.isNotEmpty()) listOf(csd) else emptyList()
            "audio/vorbis" -> {
                val split = if (csd != null && csd.size > 3) splitVorbisCodecPrivate(csd) else null
                if (split != null) listOf(split.first, split.second) else emptyList()
            }
            else -> emptyList()
        }
    }

    private fun buildMediaFormat(track: MkvTrackDetails, mime: String): MediaFormat {
        val fmt = MediaFormat.createAudioFormat(
            mime,
            track.sampleRate.coerceAtLeast(8000),
            track.channels.coerceAtLeast(1),
        )
        fmt.setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 256 * 1024)
        val csd = track.codecPrivate
        when (mime) {
            "audio/mp4a-latm" -> {
                fmt.setInteger(MediaFormat.KEY_IS_ADTS, 0)
                val asc = if (csd != null && csd.isNotEmpty()) csd else buildAacAsc(track.sampleRate, track.channels)
                fmt.setByteBuffer("csd-0", ByteBuffer.wrap(asc))
            }
            "audio/opus" -> {
                if (csd != null && csd.isNotEmpty()) {
                    fmt.setByteBuffer("csd-0", ByteBuffer.wrap(csd))
                    val preSkipNs = if (csd.size >= 12) {
                        val samples = (csd[10].toInt() and 0xFF) or ((csd[11].toInt() and 0xFF) shl 8)
                        (samples.toLong() * 1_000_000_000L) / 48_000L
                    } else 0L
                    fmt.setByteBuffer("csd-1", longLeBuffer(preSkipNs))
                    fmt.setByteBuffer("csd-2", longLeBuffer(80_000_000L))
                }
            }
            "audio/vorbis" -> {
                if (csd != null && csd.size > 3) {
                    val split = splitVorbisCodecPrivate(csd)
                    if (split != null) {
                        fmt.setByteBuffer("csd-0", ByteBuffer.wrap(split.first))
                        fmt.setByteBuffer("csd-1", ByteBuffer.wrap(split.second))
                    } else {
                        fmt.setByteBuffer("csd-0", ByteBuffer.wrap(csd))
                    }
                }
            }
            else -> {
                if (csd != null && csd.isNotEmpty()) {
                    fmt.setByteBuffer("csd-0", ByteBuffer.wrap(csd))
                }
            }
        }
        return fmt
    }

    private fun longLeBuffer(value: Long): ByteBuffer =
        ByteBuffer.allocate(8).order(ByteOrder.LITTLE_ENDIAN).putLong(value).apply { flip() }

    private fun buildAacAsc(sampleRate: Int, channels: Int): ByteArray {
        val srRates = intArrayOf(96000, 88200, 64000, 48000, 44100, 32000, 24000, 22050, 16000, 12000, 11025, 8000, 7350)
        val srIdx = srRates.indexOfFirst { it == sampleRate }.takeIf { it >= 0 } ?: 3
        val chCfg = channels.coerceIn(1, 7)
        val b0 = ((2 shl 3) or (srIdx ushr 1)).toByte()
        val b1 = (((srIdx and 1) shl 7) or (chCfg shl 3)).toByte()
        return byteArrayOf(b0, b1)
    }

    private fun splitVorbisCodecPrivate(csd: ByteArray): Pair<ByteArray, ByteArray>? {
        val count = (csd[0].toInt() and 0xFF) + 1
        if (count < 3) return null
        var off = 1
        val sizes = IntArray(count - 1)
        for (i in 0 until count - 1) {
            var s = 0
            while (off < csd.size) {
                val b = csd[off++].toInt() and 0xFF
                s += b
                if (b < 255) break
            }
            sizes[i] = s
        }
        val hdr1End = off + sizes[0]
        val hdr2End = hdr1End + sizes[1]
        if (hdr2End > csd.size) return null
        val ident = csd.copyOfRange(off, hdr1End)
        val setup = csd.copyOfRange(hdr2End, csd.size)
        return ident to setup
    }

    internal fun findSeekOffsetPublic(
        channel: SeekableByteChannel,
        meta: MkvContainerMeta,
        targetUs: Long,
        fileSize: Long,
    ): Long = findSeekOffset(channel, meta, targetUs, fileSize)

    private fun findSeekOffset(
        channel: SeekableByteChannel,
        meta: MkvContainerMeta,
        targetUs: Long,
        fileSize: Long,
    ): Long {
        if (targetUs <= 50_000L) return meta.segmentDataOffset
        val targetNs = targetUs * 1000L
        if (meta.cues.isNotEmpty()) {
            val cue = meta.cues.lastOrNull { it.timeNs <= targetNs } ?: meta.cues.first()
            val candidate = meta.segmentDataOffset + cue.clusterOffsetInSegment
            if (candidate in meta.segmentDataOffset until fileSize) return candidate
        }
        var scanPos = meta.segmentDataOffset
        var lastGoodCluster = meta.segmentDataOffset
        while (scanPos < fileSize) {
            val elem = ContainerInspector.readElementHeader(channel, scanPos) ?: break
            val elemEnd = if (elem.unknownSize) fileSize else min(fileSize, elem.dataOffset + elem.size)
            if (elem.id == 0x1F43B675L) {
                val ts = peekClusterTimecode(channel, elem.dataOffset, elemEnd)
                if (ts != null) {
                    val clusterNs = ts * meta.timecodeScaleNs
                    if (clusterNs > targetNs) break
                    lastGoodCluster = scanPos
                }
            }
            if (elem.unknownSize) break
            scanPos = elemEnd
        }
        return lastGoodCluster
    }

    private fun peekClusterTimecode(channel: SeekableByteChannel, start: Long, end: Long): Long? {
        var pos = start
        var limit = 0
        while (pos < end && limit++ < 8) {
            val child = ContainerInspector.readElementHeader(channel, pos) ?: break
            val childEnd = if (child.unknownSize) end else min(end, child.dataOffset + child.size)
            if (child.id == 0xE7L) {
                return ContainerInspector.readUintPublic(channel, child.dataOffset, child.size.toInt())
            }
            if (child.id == 0xA3L || child.id == 0xA0L) break
            if (child.unknownSize) break
            pos = childEnd
        }
        return null
    }

    private data class AudioFramePacket(val ptsUs: Long, val data: ByteArray)

    private fun defaultSamplesPerFrame(codecId: String): Long = when {
        codecId.startsWith("A_EAC3", ignoreCase = true) ||
            codecId.startsWith("A_AC3", ignoreCase = true) -> 1536L
        codecId.startsWith("A_MPEG/L3", ignoreCase = true) ||
            codecId.startsWith("A_MPEG/L2", ignoreCase = true) -> 1152L
        codecId.startsWith("A_MPEG/L1", ignoreCase = true) -> 384L
        codecId.startsWith("A_OPUS", ignoreCase = true) -> 960L
        codecId.startsWith("A_DTS", ignoreCase = true) -> 512L
        codecId.startsWith("A_FLAC", ignoreCase = true) -> 4096L
        else -> 1024L
    }

    internal fun audioFrameDurationUsPublic(track: MkvTrackDetails): Long {
        val clockSr = if (track.codecId.startsWith("A_OPUS", ignoreCase = true)) {
            48000
        } else {
            track.sampleRate.coerceAtLeast(8000)
        }
        return ((defaultSamplesPerFrame(track.codecId).toDouble() * 1_000_000.0) / clockSr)
            .toLong()
            .coerceAtLeast(5_000L)
    }

    internal fun extractLacedFramesPublic(
        channel: SeekableByteChannel,
        dataOffset: Long,
        size: Long,
        targetTrack: Long,
        strip: ByteArray?,
    ): Pair<Long, List<ByteArray>>? = extractLacedFramesIfTrack(channel, dataOffset, size, targetTrack, strip)

    internal fun iteratePacketsPublic(
        channel: SeekableByteChannel,
        meta: MkvContainerMeta,
        track: MkvTrackDetails,
        startOffset: Long,
        fileSize: Long,
    ): Iterator<Pair<Long, ByteArray>> {
        val inner = iterateMkvAudioPackets(channel, meta, track, startOffset, fileSize)
        return object : Iterator<Pair<Long, ByteArray>> {
            override fun hasNext(): Boolean = inner.hasNext()
            override fun next(): Pair<Long, ByteArray> {
                val p = inner.next()
                return p.ptsUs to p.data
            }
        }
    }

    private fun iterateMkvAudioPackets(
        channel: SeekableByteChannel,
        meta: MkvContainerMeta,
        track: MkvTrackDetails,
        startOffset: Long,
        fileSize: Long,
    ): Iterator<AudioFramePacket> = iterator {
        var scanPos = startOffset
        val targetTrack = track.trackNumber
        val strip = track.headerStripBytes
        val clockSr = if (track.codecId.startsWith("A_OPUS", ignoreCase = true)) {
            48000
        } else {
            track.sampleRate.coerceAtLeast(8000)
        }
        val frameDurUs = ((defaultSamplesPerFrame(track.codecId).toDouble() * 1_000_000.0) / clockSr)
            .toLong()
            .coerceAtLeast(5_000L)

        while (scanPos < fileSize) {
            val elem = ContainerInspector.readElementHeader(channel, scanPos) ?: break
            val elemEnd = if (elem.unknownSize) fileSize else min(fileSize, elem.dataOffset + elem.size)
            if (elem.id == 0x1F43B675L) { // Cluster
                var clusterTs = 0L
                var cPos = elem.dataOffset
                while (cPos < elemEnd) {
                    val child = ContainerInspector.readElementHeader(channel, cPos) ?: break
                    val childEnd = if (child.unknownSize) elemEnd else min(elemEnd, child.dataOffset + child.size)
                    when (child.id) {
                        0xE7L -> clusterTs = ContainerInspector.readUintPublic(channel, child.dataOffset, child.size.toInt())
                        0xA3L -> { // SimpleBlock
                            val frames = extractLacedFramesIfTrack(channel, child.dataOffset, child.size, targetTrack, strip)
                            if (frames != null) {
                                val basePtsUs = ((clusterTs + frames.first) * meta.timecodeScaleNs) / 1_000L
                                frames.second.forEachIndexed { fIdx, fData ->
                                    yield(AudioFramePacket(basePtsUs + fIdx * frameDurUs, fData))
                                }
                            }
                        }
                        0xA0L -> { // BlockGroup
                            var bPos = child.dataOffset
                            while (bPos < childEnd) {
                                val bChild = ContainerInspector.readElementHeader(channel, bPos) ?: break
                                val bChildEnd = if (bChild.unknownSize) childEnd else min(childEnd, bChild.dataOffset + bChild.size)
                                if (bChild.id == 0xA1L) {
                                    val frames = extractLacedFramesIfTrack(channel, bChild.dataOffset, bChild.size, targetTrack, strip)
                                    if (frames != null) {
                                        val basePtsUs = ((clusterTs + frames.first) * meta.timecodeScaleNs) / 1_000L
                                        frames.second.forEachIndexed { fIdx, fData ->
                                            yield(AudioFramePacket(basePtsUs + fIdx * frameDurUs, fData))
                                        }
                                    }
                                }
                                if (bChild.unknownSize) break
                                bPos = bChildEnd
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
    }

    private fun extractLacedFramesIfTrack(
        channel: SeekableByteChannel,
        dataOffset: Long,
        size: Long,
        targetTrack: Long,
        strip: ByteArray?,
    ): Pair<Long, List<ByteArray>>? {
        if (size < 4L || size > 4L * 1024L * 1024L) return null
        val head = ContainerInspector.readBytesPublic(channel, dataOffset, min(16L, size).toInt())
        if (head.isEmpty()) return null
        val vint = ContainerInspector.parseVintFromArray(head, 0, maskLeadingBit = true) ?: return null
        if (vint.first != targetTrack) return null
        val hdrLen = vint.second + 3
        if (size <= hdrLen || vint.second + 2 >= head.size) return null

        val relTs = ((head[vint.second].toInt() shl 8) or (head[vint.second + 1].toInt() and 0xFF)).toShort().toLong()
        val flags = head[vint.second + 2].toInt() and 0xFF
        val lacing = (flags ushr 1) and 0x03
        val raw = ContainerInspector.readBytesPublic(channel, dataOffset + hdrLen, (size - hdrLen).toInt())

        val frames = decodeLacedFrames(raw, lacing, strip)
        return if (frames.isEmpty()) null else (relTs to frames)
    }

    private fun decodeLacedFrames(raw: ByteArray, lacing: Int, strip: ByteArray?): List<ByteArray> {
        if (raw.isEmpty()) return emptyList()
        if (lacing == 0) {
            return listOf(prependStrip(raw, 0, raw.size, strip))
        }
        val frameCount = (raw[0].toInt() and 0xFF) + 1
        var pos = 1
        if (pos > raw.size) return emptyList()
        val out = ArrayList<ByteArray>(frameCount)

        when (lacing) {
            1 -> { // Xiph lacing
                val sizes = IntArray(frameCount)
                var sum = 0
                for (i in 0 until frameCount - 1) {
                    var s = 0
                    while (pos < raw.size) {
                        val b = raw[pos++].toInt() and 0xFF
                        s += b
                        if (b < 255) break
                    }
                    sizes[i] = s
                    sum += s
                }
                sizes[frameCount - 1] = (raw.size - pos - sum).coerceAtLeast(0)
                var dataOff = pos
                for (sz in sizes) {
                    if (dataOff + sz <= raw.size && sz > 0) {
                        out.add(prependStrip(raw, dataOff, sz, strip))
                    }
                    dataOff += sz
                }
            }
            2 -> { // Fixed-size lacing
                val payloadLen = raw.size - pos
                val frameLen = payloadLen / frameCount
                if (frameLen > 0) {
                    for (i in 0 until frameCount) {
                        out.add(prependStrip(raw, pos + i * frameLen, frameLen, strip))
                    }
                }
            }
            3 -> { // EBML lacing
                val firstVint = ContainerInspector.parseVintFromArray(raw, pos, maskLeadingBit = true) ?: return emptyList()
                val sizes = IntArray(frameCount)
                sizes[0] = firstVint.first.toInt()
                pos += firstVint.second
                var prevSize = firstVint.first
                var sum = sizes[0]
                for (i in 1 until frameCount - 1) {
                    val deltaVint = ContainerInspector.parseVintFromArray(raw, pos, maskLeadingBit = true) ?: return emptyList()
                    val bias = (1L shl (7 * deltaVint.second - 1)) - 1L
                    val cur = (prevSize + (deltaVint.first - bias)).coerceAtLeast(0L)
                    sizes[i] = cur.toInt()
                    prevSize = cur
                    sum += sizes[i]
                    pos += deltaVint.second
                }
                sizes[frameCount - 1] = (raw.size - pos - sum).coerceAtLeast(0)
                var dataOff = pos
                for (sz in sizes) {
                    if (dataOff + sz <= raw.size && sz > 0) {
                        out.add(prependStrip(raw, dataOff, sz, strip))
                    }
                    dataOff += sz
                }
            }
        }
        return out
    }

    private fun prependStrip(src: ByteArray, offset: Int, len: Int, strip: ByteArray?): ByteArray {
        if (strip == null || strip.isEmpty()) {
            return src.copyOfRange(offset, offset + len)
        }
        val out = ByteArray(strip.size + len)
        System.arraycopy(strip, 0, out, 0, strip.size)
        System.arraycopy(src, offset, out, strip.size, len)
        return out
    }
}
