package com.example.server

import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Locale

/**
 * Pure-JVM ISO-BMFF Fragmented MP4 (fMP4 / CMAF) muxer producing spec-compliant
 * initialization segments (`ftyp` + `moov` + `mvex`) and media segments (`styp` + `moof` + `mdat`)
 * consumable by both browser MSE (`MediaSource` / `SourceBuffer`) and native HLS (`#EXT-X-MAP`).
 */
object Fmp4Muxer {

    const val VIDEO_TIMESCALE = 90_000L

    data class VideoInitConfig(
        val mimeType: String,
        val width: Int,
        val height: Int,
        val codecPrivate: ByteArray,
        val bitDepth: Int = 8,
        val timescale: Long = VIDEO_TIMESCALE,
    )

    data class AudioInitConfig(
        val mimeType: String = "audio/mp4a-latm",
        val sampleRate: Int = 48_000,
        val channels: Int = 2,
        val audioSpecificConfig: ByteArray = buildAacAsc(sampleRate, channels),
        val language: String = "und",
    )

    data class RawVideoFrame(
        val ptsUs: Long,
        val isKeyFrame: Boolean,
        val data: ByteArray,
    )

    data class VideoSample(
        val dtsTicks: Long,
        val durationTicks: Long,
        val ctoTicks: Int,
        val isKeyFrame: Boolean,
        val data: ByteArray,
    )

    data class AudioSample(
        val durationTicks: Long,
        val data: ByteArray,
    )

    fun usToTicks(us: Long, timescale: Long): Long =
        ((us.toDouble() * timescale.toDouble()) / 1_000_000.0).toLong().coerceAtLeast(0L)

    fun ticksToUs(ticks: Long, timescale: Long): Long =
        if (timescale <= 0L) 0L else ((ticks.toDouble() * 1_000_000.0) / timescale.toDouble()).toLong()

    fun buildAacAsc(sampleRate: Int, channels: Int): ByteArray {
        val srRates = intArrayOf(96000, 88200, 64000, 48000, 44100, 32000, 24000, 22050, 16000, 12000, 11025, 8000, 7350)
        val srIdx = srRates.indexOfFirst { it == sampleRate }.takeIf { it >= 0 } ?: 3
        val chCfg = channels.coerceIn(1, 7)
        val b0 = ((2 shl 3) or (srIdx ushr 1)).toByte()
        val b1 = (((srIdx and 1) shl 7) or (chCfg shl 3)).toByte()
        return byteArrayOf(b0, b1)
    }

    /**
     * Converts AnnexB H.264 SPS/PPS `csd-0`/`csd-1` buffers into an AVCDecoderConfigurationRecord (`avcC`).
     */
    fun buildAvcCFromAnnexB(csd0: ByteArray, csd1: ByteArray? = null): ByteArray {
        val nalus = splitAnnexBNalus(csd0) + (csd1?.let { splitAnnexBNalus(it) } ?: emptyList())
        val spsList = nalus.filter { it.isNotEmpty() && (it[0].toInt() and 0x1F) == 7 }
        val ppsList = nalus.filter { it.isNotEmpty() && (it[0].toInt() and 0x1F) == 8 }
        val sps0 = spsList.firstOrNull()
        val profile = if (sps0 != null && sps0.size > 1) sps0[1].toInt() and 0xFF else 0x64
        val compat = if (sps0 != null && sps0.size > 2) sps0[2].toInt() and 0xFF else 0x00
        val level = if (sps0 != null && sps0.size > 3) sps0[3].toInt() and 0xFF else 0x28

        val out = ByteArrayOutputStream()
        out.write(1) // configurationVersion
        out.write(profile)
        out.write(compat)
        out.write(level)
        out.write(0xFF) // 4-byte NALU lengths (lengthSizeMinusOne = 3)
        out.write(0xE0 or (spsList.size and 0x1F))
        for (sps in spsList.take(31)) {
            out.write((sps.size ushr 8) and 0xFF)
            out.write(sps.size and 0xFF)
            out.write(sps)
        }
        out.write(ppsList.size and 0xFF)
        for (pps in ppsList.take(255)) {
            out.write((pps.size ushr 8) and 0xFF)
            out.write(pps.size and 0xFF)
            out.write(pps)
        }
        return out.toByteArray()
    }

    /**
     * Converts AnnexB HEVC `csd-0` (VPS/SPS/PPS) into a minimal valid HEVCDecoderConfigurationRecord (`hvcC`).
     */
    fun buildHvcCFromAnnexB(csd0: ByteArray): ByteArray {
        val nalus = splitAnnexBNalus(csd0)
        val vpsList = nalus.filter { it.isNotEmpty() && ((it[0].toInt() ushr 1) and 0x3F) == 32 }
        val spsList = nalus.filter { it.isNotEmpty() && ((it[0].toInt() ushr 1) and 0x3F) == 33 }
        val ppsList = nalus.filter { it.isNotEmpty() && ((it[0].toInt() ushr 1) and 0x3F) == 34 }

        val out = ByteArrayOutputStream()
        out.write(1) // configurationVersion
        out.write(0x01) // general_profile_space=0, tier=0, profile_idc=1 (Main)
        out.write(byteArrayOf(0x60, 0x00, 0x00, 0x00)) // general_profile_compatibility_flags
        out.write(byteArrayOf(0x90.toByte(), 0x00, 0x00, 0x00, 0x00, 0x00)) // constraint_indicator_flags
        out.write(120) // general_level_idc (4.0)
        out.write(0xF0); out.write(0x00) // min_spatial_segmentation_idc
        out.write(0xFC) // parallelismType
        out.write(0xFD) // chromaFormat = 4:2:0
        out.write(0xF8) // bitDepthLumaMinus8 = 0
        out.write(0xF8) // bitDepthChromaMinus8 = 0
        out.write(0x00); out.write(0x00) // avgFrameRate
        out.write(0x0F) // constantFrameRate=0, numTemporalLayers=1, temporalIdNested=1, lengthSizeMinusOne=3 (4 bytes)

        val arrays = listOf(32 to vpsList, 33 to spsList, 34 to ppsList).filter { it.second.isNotEmpty() }
        out.write(arrays.size)
        for ((nalType, list) in arrays) {
            out.write(0x80 or (nalType and 0x3F))
            out.write((list.size ushr 8) and 0xFF)
            out.write(list.size and 0xFF)
            for (n in list) {
                out.write((n.size ushr 8) and 0xFF)
                out.write(n.size and 0xFF)
                out.write(n)
            }
        }
        return out.toByteArray()
    }

    /**
     * Converts an AnnexB video access unit (with `00 00 01` or `00 00 00 01` start codes)
     * into 4-byte length-prefixed AVCC/HVCC NALUs.
     */
    fun annexBToLengthPrefixed(src: ByteArray): ByteArray {
        val nalus = splitAnnexBNalus(src)
        if (nalus.isEmpty()) return src
        val out = ByteArrayOutputStream(src.size + nalus.size * 4)
        for (n in nalus) {
            if (n.isEmpty()) continue
            val len = n.size
            out.write((len ushr 24) and 0xFF)
            out.write((len ushr 16) and 0xFF)
            out.write((len ushr 8) and 0xFF)
            out.write(len and 0xFF)
            out.write(n)
        }
        return out.toByteArray()
    }

    fun isAnnexB(data: ByteArray): Boolean {
        if (data.size < 4) return false
        return (data[0] == 0.toByte() && data[1] == 0.toByte() && data[2] == 1.toByte()) ||
            (data[0] == 0.toByte() && data[1] == 0.toByte() && data[2] == 0.toByte() && data[3] == 1.toByte())
    }

    private fun splitAnnexBNalus(data: ByteArray): List<ByteArray> {
        val starts = mutableListOf<Int>()
        var i = 0
        while (i + 3 <= data.size) {
            if (data[i] == 0.toByte() && data[i + 1] == 0.toByte()) {
                if (i + 3 < data.size && data[i + 2] == 0.toByte() && data[i + 3] == 1.toByte()) {
                    starts.add(i + 4)
                    i += 4
                    continue
                } else if (data[i + 2] == 1.toByte()) {
                    starts.add(i + 3)
                    i += 3
                    continue
                }
            }
            i++
        }
        if (starts.isEmpty()) return emptyList()
        val nalus = ArrayList<ByteArray>(starts.size)
        for (idx in starts.indices) {
            val s = starts[idx]
            var e = if (idx + 1 < starts.size) {
                val next = starts[idx + 1]
                // Walk back past the 3- or 4-byte start code preceding starts[idx+1]
                if (next >= 4 && data[next - 4] == 0.toByte() && data[next - 3] == 0.toByte() && data[next - 2] == 0.toByte() && data[next - 1] == 1.toByte()) {
                    next - 4
                } else {
                    next - 3
                }
            } else {
                data.size
            }
            if (e > s) nalus.add(data.copyOfRange(s, e))
        }
        return nalus
    }

    /**
     * Converts raw decode-order video frames into fMP4 [VideoSample] entries with strictly
     * non-decreasing DTS and exact signed `ctoTicks` (`pts - dts`) for B-frame pyramids.
     */
    fun computeVideoSamples(
        rawFrames: List<RawVideoFrame>,
        timescale: Long = VIDEO_TIMESCALE,
        fallbackFrameDurationUs: Long = 41_667L,
        segmentEndUs: Long? = null,
    ): Pair<Long, List<VideoSample>> {
        if (rawFrames.isEmpty()) return 0L to emptyList()
        val ptsTicksList = rawFrames.map { usToTicks(it.ptsUs, timescale) }
        val sortedPts = ptsTicksList.sorted()
        val baseDts = sortedPts.first()
        val fallbackTicks = usToTicks(fallbackFrameDurationUs, timescale).coerceAtLeast(1L)

        val dtsList = LongArray(rawFrames.size) { idx -> sortedPts[idx] }
        // Guarantee strictly positive durations for duplicate-PTS edge cases
        for (i in 1 until dtsList.size) {
            if (dtsList[i] <= dtsList[i - 1]) {
                dtsList[i] = dtsList[i - 1] + fallbackTicks.coerceAtLeast(1L)
            }
        }

        val endTicks = if (segmentEndUs != null && segmentEndUs > 0L) {
            maxOf(dtsList.last() + 1L, usToTicks(segmentEndUs, timescale))
        } else {
            dtsList.last() + fallbackTicks
        }

        val samples = ArrayList<VideoSample>(rawFrames.size)
        for (i in rawFrames.indices) {
            val dts = dtsList[i]
            val nextDts = if (i + 1 < dtsList.size) dtsList[i + 1] else endTicks
            val dur = (nextDts - dts).coerceAtLeast(1L)
            val cto = (ptsTicksList[i] - dts).coerceIn(Int.MIN_VALUE.toLong(), Int.MAX_VALUE.toLong()).toInt()
            samples.add(
                VideoSample(
                    dtsTicks = dts,
                    durationTicks = dur,
                    ctoTicks = cto,
                    isKeyFrame = rawFrames[i].isKeyFrame,
                    data = rawFrames[i].data,
                )
            )
        }
        return baseDts to samples
    }

    fun buildInitSegment(
        video: VideoInitConfig?,
        audio: AudioInitConfig?,
        durationMs: Long,
    ): ByteArray {
        val ftyp = box("ftyp") { w ->
            w.writeAscii("isom")
            w.writeInt(0x00000200)
            w.writeAscii("isom")
            w.writeAscii("iso5")
            w.writeAscii("iso6")
            w.writeAscii("mp41")
        }

        val nextTrackId = when {
            video != null && audio != null -> 3
            else -> 2
        }

        val moov = box("moov") { w ->
            w.write(buildMvhd(timescale = 1000L, duration = 0L, nextTrackId = nextTrackId))
            if (video != null) {
                w.write(buildVideoTrak(trackId = 1, cfg = video))
            }
            if (audio != null) {
                val audioTrackId = if (video != null) 2 else 1
                w.write(buildAudioTrak(trackId = audioTrackId, cfg = audio))
            }
            w.write(buildMvex(hasVideo = video != null, hasAudio = audio != null, durationMs = durationMs))
        }

        return concat(ftyp, moov)
    }

    fun buildMediaSegment(
        sequenceNumber: Int,
        videoBaseDecodeTimeTicks: Long = 0L,
        videoSamples: List<VideoSample> = emptyList(),
        audioBaseDecodeTimeTicks: Long = 0L,
        audioSamples: List<AudioSample> = emptyList(),
        videoTrackId: Int = 1,
        audioTrackId: Int = 2,
    ): ByteArray {
        val styp = box("styp") { w ->
            w.writeAscii("msdh")
            w.writeInt(0)
            w.writeAscii("msdh")
            w.writeAscii("msix")
        }

        var videoDataOffsetPos = -1
        var audioDataOffsetPos = -1

        val moofBuf = ByteArrayOutputStream(1024)
        moofBuf.write(ByteArray(8)) // size + 'moof' placeholder
        moofBuf.write(fullBox("mfhd", 0, 0) { w ->
            w.writeInt(sequenceNumber.coerceAtLeast(1))
        })

        if (videoSamples.isNotEmpty()) {
            val traf = buildVideoTraf(videoTrackId, videoBaseDecodeTimeTicks, videoSamples) { relOffset ->
                videoDataOffsetPos = moofBuf.size() + relOffset
            }
            moofBuf.write(traf)
        }

        if (audioSamples.isNotEmpty()) {
            val traf = buildAudioTraf(audioTrackId, audioBaseDecodeTimeTicks, audioSamples) { relOffset ->
                audioDataOffsetPos = moofBuf.size() + relOffset
            }
            moofBuf.write(traf)
        }

        val moofBytes = moofBuf.toByteArray()
        ByteBuffer.wrap(moofBytes, 0, 8).apply {
            putInt(moofBytes.size)
            put("moof".toByteArray(Charsets.US_ASCII))
        }

        val totalVideoPayload = videoSamples.sumOf { it.data.size }
        val totalAudioPayload = audioSamples.sumOf { it.data.size }
        val mdatOffsetFromMoof = moofBytes.size + 8

        if (videoDataOffsetPos >= 0) {
            ByteBuffer.wrap(moofBytes, videoDataOffsetPos, 4).putInt(mdatOffsetFromMoof)
        }
        if (audioDataOffsetPos >= 0) {
            ByteBuffer.wrap(moofBytes, audioDataOffsetPos, 4).putInt(mdatOffsetFromMoof + totalVideoPayload)
        }

        val mdatSize = 8 + totalVideoPayload + totalAudioPayload
        val mdatHeader = ByteBuffer.allocate(8).apply {
            putInt(mdatSize)
            put("mdat".toByteArray(Charsets.US_ASCII))
        }.array()

        val totalLen = styp.size + moofBytes.size + 8 + totalVideoPayload + totalAudioPayload
        val out = ByteArrayOutputStream(totalLen)
        out.write(styp)
        out.write(moofBytes)
        out.write(mdatHeader)
        for (s in videoSamples) out.write(s.data)
        for (s in audioSamples) out.write(s.data)
        return out.toByteArray()
    }

    private fun buildVideoTraf(
        trackId: Int,
        baseDecodeTimeTicks: Long,
        samples: List<VideoSample>,
        recordDataOffsetPos: (Int) -> Unit,
    ): ByteArray {
        val buf = ByteArrayOutputStream(128 + samples.size * 16)
        buf.write(ByteArray(8)) // 'traf' header
        // tfhd: flags = 0x020000 (default-base-is-moof)
        buf.write(fullBox("tfhd", 0, 0x020000) { w ->
            w.writeInt(trackId)
        })
        // tfdt: version 1, 64-bit baseMediaDecodeTime
        buf.write(fullBox("tfdt", 1, 0) { w ->
            w.writeLong(baseDecodeTimeTicks.coerceAtLeast(0L))
        })
        // trun: version 1 (signed CTO), flags = data-offset(0x1) | duration(0x100) | size(0x200) | flags(0x400) | cto(0x800)
        val trunStart = buf.size()
        val trunFlags = 0x000F01
        val trunBytes = fullBox("trun", 1, trunFlags) { w ->
            w.writeInt(samples.size)
            // data_offset sits right after fullBox(12) + sample_count(4) = 16 bytes into trun
            w.writeInt(0)
            for (s in samples) {
                w.writeInt(s.durationTicks.toInt().coerceAtLeast(1))
                w.writeInt(s.data.size)
                val sampleFlags = if (s.isKeyFrame) 0x02000000 else 0x01010000
                w.writeInt(sampleFlags)
                w.writeInt(s.ctoTicks)
            }
        }
        recordDataOffsetPos(trunStart + 16)
        buf.write(trunBytes)

        val out = buf.toByteArray()
        ByteBuffer.wrap(out, 0, 8).apply {
            putInt(out.size)
            put("traf".toByteArray(Charsets.US_ASCII))
        }
        return out
    }

    private fun buildAudioTraf(
        trackId: Int,
        baseDecodeTimeTicks: Long,
        samples: List<AudioSample>,
        recordDataOffsetPos: (Int) -> Unit,
    ): ByteArray {
        val buf = ByteArrayOutputStream(128 + samples.size * 8)
        buf.write(ByteArray(8)) // 'traf' header
        // tfhd: flags = 0x020020 (default-base-is-moof | default-sample-flags-present)
        buf.write(fullBox("tfhd", 0, 0x020020) { w ->
            w.writeInt(trackId)
            w.writeInt(0x02000000) // sync sample, depends_on = 2
        })
        // tfdt: version 1, 64-bit baseMediaDecodeTime
        buf.write(fullBox("tfdt", 1, 0) { w ->
            w.writeLong(baseDecodeTimeTicks.coerceAtLeast(0L))
        })
        // trun: version 0, flags = data-offset(0x1) | duration(0x100) | size(0x200)
        val trunStart = buf.size()
        val trunBytes = fullBox("trun", 0, 0x000301) { w ->
            w.writeInt(samples.size)
            w.writeInt(0)
            for (s in samples) {
                w.writeInt(s.durationTicks.toInt().coerceAtLeast(1))
                w.writeInt(s.data.size)
            }
        }
        recordDataOffsetPos(trunStart + 16)
        buf.write(trunBytes)

        val out = buf.toByteArray()
        ByteBuffer.wrap(out, 0, 8).apply {
            putInt(out.size)
            put("traf".toByteArray(Charsets.US_ASCII))
        }
        return out
    }

    private fun buildMvhd(timescale: Long, duration: Long, nextTrackId: Int): ByteArray =
        fullBox("mvhd", 0, 0) { w ->
            w.writeInt(0) // creation_time
            w.writeInt(0) // modification_time
            w.writeInt(timescale.toInt())
            w.writeInt(duration.toInt())
            w.writeInt(0x00010000) // rate 1.0
            w.writeShort(0x0100) // volume 1.0
            w.writeZeros(10)
            w.writeIdentityMatrix()
            w.writeZeros(24) // pre_defined
            w.writeInt(nextTrackId)
        }

    private fun buildMvex(hasVideo: Boolean, hasAudio: Boolean, durationMs: Long): ByteArray =
        box("mvex") { w ->
            if (durationMs > 0L) {
                w.write(fullBox("mehd", 1, 0) { mw ->
                    mw.writeLong(durationMs)
                })
            }
            var id = 1
            if (hasVideo) {
                w.write(buildTrex(id++))
            }
            if (hasAudio) {
                w.write(buildTrex(id))
            }
        }

    private fun buildTrex(trackId: Int): ByteArray =
        fullBox("trex", 0, 0) { w ->
            w.writeInt(trackId)
            w.writeInt(1) // default_sample_description_index
            w.writeInt(0) // default_sample_duration
            w.writeInt(0) // default_sample_size
            w.writeInt(0) // default_sample_flags
        }

    private fun buildVideoTrak(trackId: Int, cfg: VideoInitConfig): ByteArray =
        box("trak") { w ->
            w.write(fullBox("tkhd", 0, 0x000003) { tw ->
                tw.writeInt(0) // creation
                tw.writeInt(0) // mod
                tw.writeInt(trackId)
                tw.writeInt(0) // reserved
                tw.writeInt(0) // duration
                tw.writeZeros(8)
                tw.writeShort(0) // layer
                tw.writeShort(0) // alternate_group
                tw.writeShort(0) // volume
                tw.writeShort(0) // reserved
                tw.writeIdentityMatrix()
                tw.writeInt(cfg.width shl 16)
                tw.writeInt(cfg.height shl 16)
            })
            w.write(box("mdia") { mw ->
                mw.write(fullBox("mdhd", 0, 0) { md ->
                    md.writeInt(0)
                    md.writeInt(0)
                    md.writeInt(cfg.timescale.toInt())
                    md.writeInt(0)
                    md.writeShort(0x55C4) // 'und'
                    md.writeShort(0)
                })
                mw.write(fullBox("hdlr", 0, 0) { hd ->
                    hd.writeInt(0)
                    hd.writeAscii("vide")
                    hd.writeZeros(12)
                    hd.writeAscii("VideoHandler")
                    hd.writeByte(0)
                })
                mw.write(box("minf") { mi ->
                    mi.write(fullBox("vmhd", 0, 1) { vm ->
                        vm.writeShort(0)
                        vm.writeZeros(6)
                    })
                    mi.write(buildDinf())
                    mi.write(box("stbl") { sb ->
                        sb.write(buildVideoStsd(cfg))
                        sb.write(emptyFullBox("stts"))
                        sb.write(emptyFullBox("stsc"))
                        sb.write(fullBox("stsz", 0, 0) { sz -> sz.writeInt(0); sz.writeInt(0) })
                        sb.write(emptyFullBox("stco"))
                    })
                })
            })
        }

    private fun buildVideoStsd(cfg: VideoInitConfig): ByteArray =
        fullBox("stsd", 0, 0) { w ->
            w.writeInt(1) // entry_count
            val mime = cfg.mimeType.lowercase(Locale.US)
            val entryType = when (mime) {
                "video/hevc" -> "hvc1"
                "video/x-vnd.on2.vp9" -> "vp09"
                "video/av01" -> "av01"
                else -> "avc1"
            }
            w.write(box(entryType) { ew ->
                ew.writeZeros(6)
                ew.writeShort(1) // data_reference_index
                ew.writeZeros(16)
                ew.writeShort(cfg.width)
                ew.writeShort(cfg.height)
                ew.writeInt(0x00480000) // horizresolution 72 dpi
                ew.writeInt(0x00480000) // vertresolution 72 dpi
                ew.writeInt(0)
                ew.writeShort(1) // frame_count
                ew.writeZeros(32) // compressorname
                ew.writeShort(0x0018) // depth
                ew.writeShort(0xFFFF) // pre_defined = -1
                when (entryType) {
                    "avc1" -> {
                        val avcC = if (cfg.codecPrivate.isNotEmpty() && !isAnnexB(cfg.codecPrivate)) {
                            cfg.codecPrivate
                        } else {
                            buildAvcCFromAnnexB(cfg.codecPrivate)
                        }
                        ew.write(box("avcC") { cw -> cw.write(avcC) })
                    }
                    "hvc1" -> {
                        val hvcC = if (cfg.codecPrivate.isNotEmpty() && !isAnnexB(cfg.codecPrivate)) {
                            cfg.codecPrivate
                        } else {
                            buildHvcCFromAnnexB(cfg.codecPrivate)
                        }
                        ew.write(box("hvcC") { cw -> cw.write(hvcC) })
                    }
                    "vp09" -> {
                        ew.write(fullBox("vpcC", 1, 0) { cw ->
                            val prof = if (cfg.bitDepth >= 10) 2 else 0
                            cw.writeByte(prof)
                            cw.writeByte(41) // level 4.1
                            cw.writeByte((cfg.bitDepth shl 4) or (1 shl 1)) // bitDepth + 4:2:0
                            cw.writeByte(1) // bt709 primaries
                            cw.writeByte(1) // bt709 transfer
                            cw.writeByte(1) // bt709 matrix
                            cw.writeShort(0) // codecInitializationDataSize
                        })
                    }
                    "av01" -> {
                        val av1C = if (cfg.codecPrivate.isNotEmpty()) cfg.codecPrivate else byteArrayOf(0x81.toByte(), 0x08, 0x0C, 0x00)
                        ew.write(box("av1C") { cw -> cw.write(av1C) })
                    }
                }
            })
        }

    private fun buildAudioTrak(trackId: Int, cfg: AudioInitConfig): ByteArray =
        box("trak") { w ->
            w.write(fullBox("tkhd", 0, 0x000003) { tw ->
                tw.writeInt(0)
                tw.writeInt(0)
                tw.writeInt(trackId)
                tw.writeInt(0)
                tw.writeInt(0)
                tw.writeZeros(8)
                tw.writeShort(0)
                tw.writeShort(0)
                tw.writeShort(0x0100) // volume 1.0
                tw.writeShort(0)
                tw.writeIdentityMatrix()
                tw.writeInt(0)
                tw.writeInt(0)
            })
            w.write(box("mdia") { mw ->
                mw.write(fullBox("mdhd", 0, 0) { md ->
                    md.writeInt(0)
                    md.writeInt(0)
                    md.writeInt(cfg.sampleRate.coerceAtLeast(8000))
                    md.writeInt(0)
                    md.writeShort(packIso639(cfg.language))
                    md.writeShort(0)
                })
                mw.write(fullBox("hdlr", 0, 0) { hd ->
                    hd.writeInt(0)
                    hd.writeAscii("soun")
                    hd.writeZeros(12)
                    hd.writeAscii("SoundHandler")
                    hd.writeByte(0)
                })
                mw.write(box("minf") { mi ->
                    mi.write(fullBox("smhd", 0, 0) { sm ->
                        sm.writeShort(0)
                        sm.writeShort(0)
                    })
                    mi.write(buildDinf())
                    mi.write(box("stbl") { sb ->
                        sb.write(buildAudioStsd(cfg))
                        sb.write(emptyFullBox("stts"))
                        sb.write(emptyFullBox("stsc"))
                        sb.write(fullBox("stsz", 0, 0) { sz -> sz.writeInt(0); sz.writeInt(0) })
                        sb.write(emptyFullBox("stco"))
                    })
                })
            })
        }

    private fun buildAudioStsd(cfg: AudioInitConfig): ByteArray =
        fullBox("stsd", 0, 0) { w ->
            w.writeInt(1)
            w.write(box("mp4a") { ew ->
                ew.writeZeros(6)
                ew.writeShort(1) // data_reference_index
                ew.writeZeros(8)
                ew.writeShort(cfg.channels.coerceIn(1, 8))
                ew.writeShort(16) // samplesize
                ew.writeShort(0)
                ew.writeShort(0)
                ew.writeInt(cfg.sampleRate shl 16)
                ew.write(buildEsdsBox(trackId = 2, asc = cfg.audioSpecificConfig))
            })
        }

    private fun buildEsdsBox(trackId: Int, asc: ByteArray): ByteArray =
        fullBox("esds", 0, 0) { w ->
            val dsiSize = 2 + asc.size
            val dcdSize = 15 + dsiSize
            val slSize = 3
            val esPayloadSize = 3 + dcdSize + slSize

            // ES_Descriptor (tag 0x03)
            w.writeByte(0x03)
            w.writeByte(esPayloadSize)
            w.writeShort(trackId)
            w.writeByte(0x00)

            // DecoderConfigDescriptor (tag 0x04)
            w.writeByte(0x04)
            w.writeByte(13 + dsiSize)
            w.writeByte(0x40) // MPEG-4 Audio
            w.writeByte(0x15) // AudioStream (0x05 << 2) | 1
            w.writeZeros(3) // bufferSizeDB
            w.writeInt(256_000) // maxBitrate
            w.writeInt(192_000) // avgBitrate

            // DecoderSpecificInfo (tag 0x05)
            w.writeByte(0x05)
            w.writeByte(asc.size)
            w.write(asc)

            // SLConfigDescriptor (tag 0x06)
            w.writeByte(0x06)
            w.writeByte(0x01)
            w.writeByte(0x02)
        }

    private fun buildDinf(): ByteArray =
        box("dinf") { dw ->
            dw.write(fullBox("dref", 0, 0) { rw ->
                rw.writeInt(1)
                rw.write(fullBox("url ", 0, 1) {})
            })
        }

    private fun emptyFullBox(type: String): ByteArray =
        fullBox(type, 0, 0) { it.writeInt(0) }

    private fun packIso639(lang: String): Int {
        val clean = lang.trim().lowercase(Locale.US)
        if (clean.length != 3 || !clean.all { it in 'a'..'z' }) return 0x55C4 // 'und'
        val c1 = (clean[0] - 'a') + 1
        val c2 = (clean[1] - 'a') + 1
        val c3 = (clean[2] - 'a') + 1
        return ((c1 and 0x1F) shl 10) or ((c2 and 0x1F) shl 5) or (c3 and 0x1F)
    }

    private fun concat(vararg parts: ByteArray): ByteArray {
        val out = ByteArrayOutputStream(parts.sumOf { it.size })
        for (p in parts) out.write(p)
        return out.toByteArray()
    }

    private class BoxWriter {
        private val out = ByteArrayOutputStream(128)
        private val scratch = ByteBuffer.allocate(8).order(ByteOrder.BIG_ENDIAN)

        fun write(bytes: ByteArray) = out.write(bytes)
        fun writeByte(v: Int) = out.write(v and 0xFF)
        fun writeZeros(count: Int) = repeat(count) { out.write(0) }
        fun writeAscii(s: String) = out.write(s.toByteArray(Charsets.US_ASCII))
        fun writeShort(v: Int) {
            scratch.clear()
            scratch.putShort(v.toShort())
            out.write(scratch.array(), 0, 2)
        }
        fun writeInt(v: Int) {
            scratch.clear()
            scratch.putInt(v)
            out.write(scratch.array(), 0, 4)
        }
        fun writeLong(v: Long) {
            scratch.clear()
            scratch.putLong(v)
            out.write(scratch.array(), 0, 8)
        }
        fun writeIdentityMatrix() {
            writeInt(0x00010000); writeInt(0); writeInt(0)
            writeInt(0); writeInt(0x00010000); writeInt(0)
            writeInt(0); writeInt(0); writeInt(0x40000000)
        }
        fun toByteArray(): ByteArray = out.toByteArray()
    }

    private fun box(type: String, block: (BoxWriter) -> Unit): ByteArray {
        val w = BoxWriter()
        block(w)
        val payload = w.toByteArray()
        val hdr = ByteBuffer.allocate(8 + payload.size).order(ByteOrder.BIG_ENDIAN)
        hdr.putInt(8 + payload.size)
        hdr.put(type.toByteArray(Charsets.US_ASCII), 0, 4)
        hdr.put(payload)
        return hdr.array()
    }

    private fun fullBox(type: String, version: Int, flags: Int, block: (BoxWriter) -> Unit): ByteArray =
        box(type) { w ->
            w.writeInt(((version and 0xFF) shl 24) or (flags and 0xFFFFFF))
            block(w)
        }
}
