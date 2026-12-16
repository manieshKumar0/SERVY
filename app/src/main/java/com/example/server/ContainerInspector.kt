package com.example.server

import java.nio.ByteBuffer
import java.nio.channels.SeekableByteChannel
import java.util.Locale
import kotlin.math.min

data class MkvTrackDetails(
    val trackNumber: Long,
    val trackType: Int, // 1=video, 2=audio, 17=subtitle
    val codecId: String,
    val codecPrivate: ByteArray?,
    val headerStripBytes: ByteArray?,
    val language: String,
    val name: String,
    val channels: Int,
    val sampleRate: Int,
    val width: Int,
    val height: Int,
    val defaultDurationNs: Long = 0L,
    val bitDepth: Int = 8,
)

data class MkvCuePoint(
    val timeNs: Long,
    val clusterOffsetInSegment: Long,
    val trackNumber: Long = 0L,
)

data class MkvContainerMeta(
    val segmentDataOffset: Long,
    val timecodeScaleNs: Long,
    val durationMs: Long,
    val tracks: List<MkvTrackDetails>,
    val chapters: List<MediaChapterInfo>,
    val cues: List<MkvCuePoint>,
)

data class Mp4ContainerMeta(
    val durationMs: Long,
    val width: Int,
    val height: Int,
    val tracks: List<MediaAudioTrackInfo>,
    val videoTrack: MediaVideoTrackInfo? = null,
    val keyframeTimesUs: List<Long> = emptyList(),
)

object ContainerInspector {

    fun isMatroska(channel: SeekableByteChannel): Boolean {
        val buf = ByteBuffer.allocate(4)
        channel.position(0L)
        if (readFully(channel, buf) < 4) return false
        buf.flip()
        return buf.get(0) == 0x1A.toByte() &&
            buf.get(1) == 0x45.toByte() &&
            buf.get(2) == 0xDF.toByte() &&
            buf.get(3) == 0xA3.toByte()
    }

    fun isMp4(channel: SeekableByteChannel): Boolean {
        val buf = ByteBuffer.allocate(12)
        channel.position(0L)
        if (readFully(channel, buf) < 12) return false
        val tag = String(buf.array(), 4, 4, Charsets.US_ASCII)
        return tag == "ftyp" || tag == "moov" || tag == "mdat" || tag == "free"
    }

    fun parseMkvMeta(channel: SeekableByteChannel): MkvContainerMeta? {
        if (!isMatroska(channel)) return null
        val fileSize = channel.size()
        var pos = 0L

        // Find Segment (0x18538067)
        var segmentDataOffset = -1L
        var segmentEnd = fileSize
        while (pos < fileSize && pos < 16L * 1024L * 1024L) {
            val elem = readEbmlElementHeader(channel, pos) ?: break
            if (elem.id == 0x18538067L) {
                segmentDataOffset = elem.dataOffset
                segmentEnd = if (elem.unknownSize) fileSize else min(fileSize, elem.dataOffset + elem.size)
                break
            }
            pos = if (elem.unknownSize) break else elem.dataOffset + elem.size
        }
        if (segmentDataOffset < 0L) return null

        var timecodeScaleNs = 1_000_000L
        var rawDuration = 0.0
        val tracks = mutableListOf<MkvTrackDetails>()
        val chapters = mutableListOf<MediaChapterInfo>()
        val cues = mutableListOf<MkvCuePoint>()
        val seekTargets = mutableMapOf<Long, Long>()

        var scanPos = segmentDataOffset
        while (scanPos < segmentEnd) {
            val elem = readEbmlElementHeader(channel, scanPos) ?: break
            val elemEnd = if (elem.unknownSize) segmentEnd else min(segmentEnd, elem.dataOffset + elem.size)
            when (elem.id) {
                0x1F43B675L -> {
                    // Hit first Cluster — stop linear header scan; check SeekHead if tracks/chapters missing
                    break
                }
                0x114D9B74L -> parseSeekHead(channel, elem.dataOffset, elemEnd, seekTargets)
                0x1549A966L -> {
                    val info = parseSegmentInfo(channel, elem.dataOffset, elemEnd)
                    timecodeScaleNs = info.first
                    rawDuration = info.second
                }
                0x1654AE6BL -> parseTracks(channel, elem.dataOffset, elemEnd, tracks)
                0x1043A770L -> parseChapters(channel, elem.dataOffset, elemEnd, chapters)
                0x1C53BB6BL -> parseCues(channel, elem.dataOffset, elemEnd, timecodeScaleNs, cues)
            }
            if (elem.unknownSize) break
            scanPos = elemEnd
        }

        // Jump via SeekHead for any metadata placed at the end of the file
        if (tracks.isEmpty()) {
            seekTargets[0x1654AE6BL]?.let { relOff ->
                val abs = segmentDataOffset + relOff
                readEbmlElementHeader(channel, abs)?.takeIf { it.id == 0x1654AE6BL }?.let { el ->
                    parseTracks(channel, el.dataOffset, min(segmentEnd, el.dataOffset + el.size), tracks)
                }
            }
        }
        if (rawDuration <= 0.0) {
            seekTargets[0x1549A966L]?.let { relOff ->
                val abs = segmentDataOffset + relOff
                readEbmlElementHeader(channel, abs)?.takeIf { it.id == 0x1549A966L }?.let { el ->
                    val info = parseSegmentInfo(channel, el.dataOffset, min(segmentEnd, el.dataOffset + el.size))
                    timecodeScaleNs = info.first
                    rawDuration = info.second
                }
            }
        }
        if (chapters.isEmpty()) {
            seekTargets[0x1043A770L]?.let { relOff ->
                val abs = segmentDataOffset + relOff
                readEbmlElementHeader(channel, abs)?.takeIf { it.id == 0x1043A770L }?.let { el ->
                    parseChapters(channel, el.dataOffset, min(segmentEnd, el.dataOffset + el.size), chapters)
                }
            }
        }
        if (cues.isEmpty()) {
            seekTargets[0x1C53BB6BL]?.let { relOff ->
                val abs = segmentDataOffset + relOff
                readEbmlElementHeader(channel, abs)?.takeIf { it.id == 0x1C53BB6BL }?.let { el ->
                    parseCues(channel, el.dataOffset, min(segmentEnd, el.dataOffset + el.size), timecodeScaleNs, cues)
                }
            }
        }

        val durationMs = ((rawDuration * timecodeScaleNs) / 1_000_000.0).toLong().coerceAtLeast(0L)
        return MkvContainerMeta(
            segmentDataOffset = segmentDataOffset,
            timecodeScaleNs = timecodeScaleNs,
            durationMs = durationMs,
            tracks = tracks,
            chapters = chapters.sortedBy { it.startSeconds },
            cues = cues.sortedBy { it.timeNs },
        )
    }

    fun extractMkvSubtitlesAsVtt(channel: SeekableByteChannel, meta: MkvContainerMeta, trackNumber: Long): String {
        val sb = StringBuilder("WEBVTT\n\n")
        val fileSize = channel.size()
        var scanPos = meta.segmentDataOffset
        val isAss = meta.tracks.firstOrNull { it.trackNumber == trackNumber }
            ?.codecId?.contains("ASS", ignoreCase = true) == true ||
            meta.tracks.firstOrNull { it.trackNumber == trackNumber }
                ?.codecId?.contains("SSA", ignoreCase = true) == true

        var cueIdx = 1
        while (scanPos < fileSize) {
            val elem = readEbmlElementHeader(channel, scanPos) ?: break
            val elemEnd = if (elem.unknownSize) fileSize else min(fileSize, elem.dataOffset + elem.size)
            if (elem.id == 0x1F43B675L) { // Cluster
                var clusterTs = 0L
                var cPos = elem.dataOffset
                while (cPos < elemEnd) {
                    val child = readEbmlElementHeader(channel, cPos) ?: break
                    val childEnd = if (child.unknownSize) elemEnd else min(elemEnd, child.dataOffset + child.size)
                    when (child.id) {
                        0xE7L -> clusterTs = readUint(channel, child.dataOffset, child.size.toInt())
                        0xA3L -> { // SimpleBlock
                            val block = readBlockPayloadIfTrack(channel, child.dataOffset, child.size, trackNumber)
                            if (block != null && block.payload.isNotEmpty()) {
                                val startMs = ((clusterTs + block.relTs) * meta.timecodeScaleNs) / 1_000_000L
                                val endMs = startMs + 3000L
                                val text = decodeSubtitleText(block.payload, isAss)
                                if (text.isNotBlank()) {
                                    sb.append(cueIdx++).append('\n')
                                    sb.append(formatVttTime(startMs)).append(" --> ").append(formatVttTime(endMs)).append('\n')
                                    sb.append(text).append("\n\n")
                                }
                            }
                        }
                        0xA0L -> { // BlockGroup
                            var bPos = child.dataOffset
                            var blockData: MkvBlockPacket? = null
                            var durationTicks = -1L
                            while (bPos < childEnd) {
                                val bChild = readEbmlElementHeader(channel, bPos) ?: break
                                val bChildEnd = if (bChild.unknownSize) childEnd else min(childEnd, bChild.dataOffset + bChild.size)
                                when (bChild.id) {
                                    0xA1L -> blockData = readBlockPayloadIfTrack(channel, bChild.dataOffset, bChild.size, trackNumber)
                                    0x9BL -> durationTicks = readUint(channel, bChild.dataOffset, bChild.size.toInt())
                                }
                                if (bChild.unknownSize) break
                                bPos = bChildEnd
                            }
                            if (blockData != null && blockData.payload.isNotEmpty()) {
                                val startMs = ((clusterTs + blockData.relTs) * meta.timecodeScaleNs) / 1_000_000L
                                val durMs = if (durationTicks > 0L) (durationTicks * meta.timecodeScaleNs) / 1_000_000L else 3000L
                                val text = decodeSubtitleText(blockData.payload, isAss)
                                if (text.isNotBlank()) {
                                    sb.append(cueIdx++).append('\n')
                                    sb.append(formatVttTime(startMs)).append(" --> ").append(formatVttTime(startMs + durMs)).append('\n')
                                    sb.append(text).append("\n\n")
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
        return sb.toString()
    }

    fun convertSrtOrAssToVtt(rawText: String, extension: String): String {
        val ext = extension.lowercase(Locale.US)
        if (ext == "vtt") return rawText
        if (ext == "ass" || ext == "ssa") {
            val sb = StringBuilder("WEBVTT\n\n")
            var formatFields: List<String> = emptyList()
            var idx = 1
            rawText.lineSequence().forEach { rawLine ->
                val line = rawLine.trim()
                if (line.startsWith("Format:", ignoreCase = true) && formatFields.isEmpty()) {
                    formatFields = line.substringAfter(':').split(',').map { it.trim().lowercase(Locale.US) }
                } else if (line.startsWith("Dialogue:", ignoreCase = true)) {
                    val body = line.substringAfter(':').trimStart()
                    val fieldCount = if (formatFields.isNotEmpty()) formatFields.size else 10
                    val parts = body.split(',', limit = fieldCount)
                    val startIdx = formatFields.indexOf("start").takeIf { it >= 0 } ?: 1
                    val endIdx = formatFields.indexOf("end").takeIf { it >= 0 } ?: 2
                    val textIdx = formatFields.indexOf("text").takeIf { it >= 0 } ?: (parts.size - 1)
                    if (parts.size > textIdx && parts.size > endIdx) {
                        val s = normalizeAssTimestamp(parts[startIdx].trim())
                        val e = normalizeAssTimestamp(parts[endIdx].trim())
                        val txt = cleanAssDialogue(parts[textIdx])
                        if (s != null && e != null && txt.isNotBlank()) {
                            sb.append(idx++).append('\n')
                            sb.append(s).append(" --> ").append(e).append('\n')
                            sb.append(txt).append("\n\n")
                        }
                    }
                }
            }
            return sb.toString()
        }

        // Standard SRT -> WEBVTT
        val cleaned = rawText.removePrefix("\uFEFF").replace("\r\n", "\n").replace('\r', '\n')
        val out = StringBuilder("WEBVTT\n\n")
        val timeRegex = Regex("""(\d{1,2}:\d{2}:\d{2})[,.](\d{3})\s*-->\s*(\d{1,2}:\d{2}:\d{2})[,.](\d{3})""")
        cleaned.lineSequence().forEach { line ->
            val m = timeRegex.find(line)
            if (m != null) {
                val start = "${padTime(m.groupValues[1])}.${m.groupValues[2]}"
                val end = "${padTime(m.groupValues[3])}.${m.groupValues[4]}"
                val rest = line.substring(m.range.last + 1)
                out.append(start).append(" --> ").append(end).append(rest).append('\n')
            } else {
                out.append(line).append('\n')
            }
        }
        return out.toString()
    }

    fun parseMp4Meta(channel: SeekableByteChannel): Mp4ContainerMeta? {
        if (!isMp4(channel)) return null
        val fileSize = channel.size()
        var pos = 0L
        while (pos + 8 <= fileSize) {
            val box = readMp4BoxHeader(channel, pos, fileSize) ?: break
            if (box.type == "moov") {
                return parseMoov(channel, box.dataOffset, box.endOffset)
            }
            if (box.endOffset <= pos) break
            pos = box.endOffset
        }
        return null
    }

    private fun parseMoov(channel: SeekableByteChannel, start: Long, end: Long): Mp4ContainerMeta {
        var pos = start
        var durationMs = 0L
        var width = 0
        var height = 0
        val tracks = mutableListOf<MediaAudioTrackInfo>()
        var videoTrack: MediaVideoTrackInfo? = null
        var keyframeTimesUs: List<Long> = emptyList()
        var trackSeq = 0

        while (pos + 8 <= end) {
            val box = readMp4BoxHeader(channel, pos, end) ?: break
            when (box.type) {
                "mvhd" -> {
                    val buf = readBytes(channel, box.dataOffset, min(32L, box.endOffset - box.dataOffset).toInt())
                    if (buf.size >= 20) {
                        val version = buf[0].toInt() and 0xFF
                        if (version == 1 && buf.size >= 32) {
                            val ts = ByteBuffer.wrap(buf, 20, 4).int.toLong() and 0xFFFFFFFFL
                            val dur = ByteBuffer.wrap(buf, 24, 8).long
                            if (ts > 0) durationMs = (dur * 1000L) / ts
                        } else if (buf.size >= 20) {
                            val ts = ByteBuffer.wrap(buf, 12, 4).int.toLong() and 0xFFFFFFFFL
                            val dur = ByteBuffer.wrap(buf, 16, 4).int.toLong() and 0xFFFFFFFFL
                            if (ts > 0) durationMs = (dur * 1000L) / ts
                        }
                    }
                }
                "trak" -> {
                    val parsed = parseMp4Trak(channel, box.dataOffset, box.endOffset, trackSeq)
                    if (parsed != null) {
                        if (parsed.width > width) width = parsed.width
                        if (parsed.height > height) height = parsed.height
                        parsed.audio?.let { tracks.add(it) }
                        if (videoTrack == null && parsed.video != null) {
                            videoTrack = parsed.video
                            keyframeTimesUs = parsed.keyframeTimesUs
                        }
                    }
                    trackSeq++
                }
            }
            if (box.endOffset <= pos) break
            pos = box.endOffset
        }
        return Mp4ContainerMeta(
            durationMs = durationMs,
            width = width,
            height = height,
            tracks = tracks,
            videoTrack = videoTrack,
            keyframeTimesUs = keyframeTimesUs,
        )
    }

    private data class Mp4TrakResult(
        val width: Int = 0,
        val height: Int = 0,
        val audio: MediaAudioTrackInfo? = null,
        val video: MediaVideoTrackInfo? = null,
        val keyframeTimesUs: List<Long> = emptyList(),
    )

    private fun parseMp4Trak(channel: SeekableByteChannel, start: Long, end: Long, trackIdx: Int): Mp4TrakResult? {
        var pos = start
        var trakWidth = 0
        var trakHeight = 0
        var handlerType = ""
        var lang = ""
        var timescale = 90_000L
        var audioInfo: MediaAudioTrackInfo? = null
        var videoInfo: MediaVideoTrackInfo? = null
        var keyframeTimesUs: List<Long> = emptyList()

        while (pos + 8 <= end) {
            val box = readMp4BoxHeader(channel, pos, end) ?: break
            if (box.type == "tkhd") {
                val buf = readBytes(channel, box.dataOffset, min(96L, box.endOffset - box.dataOffset).toInt())
                val version = buf.firstOrNull()?.toInt()?.and(0xFF) ?: 0
                val wOff = if (version == 1) 88 else 76
                if (buf.size >= wOff + 8) {
                    trakWidth = (ByteBuffer.wrap(buf, wOff, 4).int ushr 16) and 0xFFFF
                    trakHeight = (ByteBuffer.wrap(buf, wOff + 4, 4).int ushr 16) and 0xFFFF
                }
            } else if (box.type == "mdia") {
                var mPos = box.dataOffset
                while (mPos + 8 <= box.endOffset) {
                    val mBox = readMp4BoxHeader(channel, mPos, box.endOffset) ?: break
                    when (mBox.type) {
                        "mdhd" -> {
                            val buf = readBytes(channel, mBox.dataOffset, min(36L, mBox.endOffset - mBox.dataOffset).toInt())
                            val version = buf.firstOrNull()?.toInt()?.and(0xFF) ?: 0
                            val tsOff = if (version == 1) 20 else 12
                            if (buf.size >= tsOff + 4) {
                                timescale = (ByteBuffer.wrap(buf, tsOff, 4).int.toLong() and 0xFFFFFFFFL).coerceAtLeast(1L)
                            }
                            val lOff = if (version == 1) 28 else 20
                            if (buf.size >= lOff + 2) {
                                val packed = ((buf[lOff].toInt() and 0xFF) shl 8) or (buf[lOff + 1].toInt() and 0xFF)
                                val c1 = (((packed ushr 10) and 0x1F) + 0x60).toChar()
                                val c2 = (((packed ushr 5) and 0x1F) + 0x60).toChar()
                                val c3 = ((packed and 0x1F) + 0x60).toChar()
                                val candidate = "$c1$c2$c3"
                                if (candidate.all { it in 'a'..'z' } && candidate != "und") lang = candidate
                            }
                        }
                        "hdlr" -> {
                            val buf = readBytes(channel, mBox.dataOffset, min(16L, mBox.endOffset - mBox.dataOffset).toInt())
                            if (buf.size >= 12) {
                                handlerType = String(buf, 8, 4, Charsets.US_ASCII)
                            }
                        }
                        "minf" -> {
                            if (handlerType == "soun") {
                                audioInfo = findMp4AudioInMinf(channel, mBox.dataOffset, mBox.endOffset, trackIdx, lang)
                            } else if (handlerType == "vide") {
                                val parsedVid = findMp4VideoInMinf(channel, mBox.dataOffset, mBox.endOffset, trackIdx, trakWidth, trakHeight, timescale)
                                videoInfo = parsedVid.first
                                keyframeTimesUs = parsedVid.second
                            }
                        }
                    }
                    if (mBox.endOffset <= mPos) break
                    mPos = mBox.endOffset
                }
            }
            if (box.endOffset <= pos) break
            pos = box.endOffset
        }

        return Mp4TrakResult(
            width = if (handlerType == "vide") trakWidth else 0,
            height = if (handlerType == "vide") trakHeight else 0,
            audio = audioInfo,
            video = videoInfo,
            keyframeTimesUs = keyframeTimesUs,
        )
    }

    private fun findMp4VideoInMinf(
        channel: SeekableByteChannel,
        start: Long,
        end: Long,
        trackIdx: Int,
        trakW: Int,
        trakH: Int,
        timescale: Long,
    ): Pair<MediaVideoTrackInfo?, List<Long>> {
        var pos = start
        var videoInfo: MediaVideoTrackInfo? = null
        val sttsEntries = mutableListOf<Pair<Long, Long>>() // count, delta
        val stssSamples = mutableListOf<Long>() // 1-based sync sample numbers

        while (pos + 8 <= end) {
            val box = readMp4BoxHeader(channel, pos, end) ?: break
            if (box.type == "stbl") {
                var sPos = box.dataOffset
                while (sPos + 8 <= box.endOffset) {
                    val sBox = readMp4BoxHeader(channel, sPos, box.endOffset) ?: break
                    when (sBox.type) {
                        "stsd" -> {
                            val entryStart = sBox.dataOffset + 8
                            if (entryStart + 8 <= sBox.endOffset) {
                                val entryBox = readMp4BoxHeader(channel, entryStart, sBox.endOffset)
                                if (entryBox != null) {
                                    // VisualSampleEntry header is 78 bytes after 8-byte box header
                                    val visData = readBytes(channel, entryBox.dataOffset, min(78L, entryBox.endOffset - entryBox.dataOffset).toInt())
                                    val w = if (visData.size >= 28) (ByteBuffer.wrap(visData, 24, 2).short.toInt() and 0xFFFF) else trakW
                                    val h = if (visData.size >= 30) (ByteBuffer.wrap(visData, 26, 2).short.toInt() and 0xFFFF) else trakH
                                    val codecPrivate = findMp4VideoConfigBox(channel, entryBox.dataOffset + 78L, entryBox.endOffset)
                                    val mime = mp4VideoCodecToMime(entryBox.type)
                                    val bitDepth = detectVideoBitDepth(mime, codecPrivate, 8)
                                    val rfc = buildRfcCodecString(mime, codecPrivate, bitDepth)
                                    videoInfo = MediaVideoTrackInfo(
                                        trackNumber = (trackIdx + 1).toLong(),
                                        extractorIndex = trackIdx,
                                        codecId = entryBox.type,
                                        mimeType = mime,
                                        codecLabel = videoCodecLabelForMime(mime, entryBox.type),
                                        rfcCodec = rfc,
                                        width = if (w > 0) w else trakW,
                                        height = if (h > 0) h else trakH,
                                        bitDepth = bitDepth,
                                        codecPrivate = codecPrivate,
                                    )
                                }
                            }
                        }
                        "stts" -> {
                            val bodyLen = (sBox.endOffset - sBox.dataOffset).toInt().coerceAtMost(256 * 1024)
                            if (bodyLen >= 8) {
                                val buf = ByteBuffer.wrap(readBytes(channel, sBox.dataOffset, bodyLen))
                                buf.int // version + flags
                                val count = buf.int.coerceIn(0, (bodyLen - 8) / 8)
                                for (i in 0 until count) {
                                    val sc = buf.int.toLong() and 0xFFFFFFFFL
                                    val sd = buf.int.toLong() and 0xFFFFFFFFL
                                    sttsEntries.add(sc to sd)
                                }
                            }
                        }
                        "stss" -> {
                            val bodyLen = (sBox.endOffset - sBox.dataOffset).toInt().coerceAtMost(512 * 1024)
                            if (bodyLen >= 8) {
                                val buf = ByteBuffer.wrap(readBytes(channel, sBox.dataOffset, bodyLen))
                                buf.int // version + flags
                                val count = buf.int.coerceIn(0, (bodyLen - 8) / 4)
                                for (i in 0 until count) {
                                    stssSamples.add(buf.int.toLong() and 0xFFFFFFFFL)
                                }
                            }
                        }
                    }
                    if (sBox.endOffset <= sPos) break
                    sPos = sBox.endOffset
                }
            }
            if (box.endOffset <= pos) break
            pos = box.endOffset
        }

        val keyTimesUs = computeMp4KeyframeTimesUs(sttsEntries, stssSamples, timescale)
        val totalSamples = sttsEntries.sumOf { it.first }
        val totalTicks = sttsEntries.sumOf { it.first * it.second }
        if (videoInfo != null && totalSamples > 0 && totalTicks > 0) {
            val fps = ((totalSamples.toDouble() * timescale) / totalTicks.toDouble()).coerceIn(1.0, 120.0)
            videoInfo = videoInfo.copy(fps = fps)
        }
        return videoInfo to keyTimesUs
    }

    private fun computeMp4KeyframeTimesUs(
        stts: List<Pair<Long, Long>>,
        stss: List<Long>,
        timescale: Long,
    ): List<Long> {
        if (stts.isEmpty() || stss.isEmpty() || timescale <= 0L) return emptyList()
        val out = ArrayList<Long>(stss.size)
        var sttsIdx = 0
        var runStartSample = 1L
        var runStartTicks = 0L
        for (targetSample in stss) {
            while (sttsIdx < stts.size) {
                val (cnt, delta) = stts[sttsIdx]
                val runEndSample = runStartSample + cnt
                if (targetSample < runEndSample) {
                    val t = runStartTicks + (targetSample - runStartSample).coerceAtLeast(0L) * delta
                    out.add((t * 1_000_000L) / timescale)
                    break
                }
                runStartTicks += cnt * delta
                runStartSample = runEndSample
                sttsIdx++
            }
        }
        return out
    }

    private fun findMp4VideoConfigBox(channel: SeekableByteChannel, start: Long, end: Long): ByteArray? {
        var pos = start
        while (pos + 8 <= end) {
            val box = readMp4BoxHeader(channel, pos, end) ?: break
            if (box.type in setOf("avcC", "hvcC", "vpcC", "av1C")) {
                val len = (box.endOffset - box.dataOffset).toInt().coerceIn(0, 65536)
                if (len > 0) return readBytes(channel, box.dataOffset, len)
            }
            if (box.endOffset <= pos) break
            pos = box.endOffset
        }
        return null
    }

    private fun findMp4AudioInMinf(
        channel: SeekableByteChannel,
        start: Long,
        end: Long,
        trackIdx: Int,
        lang: String,
    ): MediaAudioTrackInfo? {
        var pos = start
        while (pos + 8 <= end) {
            val box = readMp4BoxHeader(channel, pos, end) ?: break
            if (box.type == "stbl") {
                var sPos = box.dataOffset
                while (sPos + 8 <= box.endOffset) {
                    val sBox = readMp4BoxHeader(channel, sPos, box.endOffset) ?: break
                    if (sBox.type == "stsd") {
                        // stsd: 4 bytes version/flags, 4 bytes entry count, then sample entry box
                        val entryStart = sBox.dataOffset + 8
                        if (entryStart + 8 <= sBox.endOffset) {
                            val entryBox = readMp4BoxHeader(channel, entryStart, sBox.endOffset) ?: break
                            val entryBytes = readBytes(channel, entryBox.dataOffset, min(32L, entryBox.endOffset - entryBox.dataOffset).toInt())
                            val ch = if (entryBytes.size >= 18) ByteBuffer.wrap(entryBytes, 16, 2).short.toInt() and 0xFFFF else 2
                            val sr = if (entryBytes.size >= 28) (ByteBuffer.wrap(entryBytes, 24, 4).int ushr 16) and 0xFFFF else 48000
                            val mime = mp4AudioMime(entryBox.type)
                            val asc = if (entryBox.type == "mp4a") {
                                findMp4AudioAsc(channel, entryBox.dataOffset + 28L, entryBox.endOffset)
                            } else null
                            return MediaAudioTrackInfo(
                                index = trackIdx,
                                trackNumber = (trackIdx + 1).toLong(),
                                mimeType = mime,
                                codecLabel = codecLabelForMime(mime, entryBox.type),
                                codecId = entryBox.type,
                                channels = ch.coerceAtLeast(1),
                                sampleRate = sr.coerceAtLeast(8000),
                                language = lang,
                                browserNative = isBrowserNativeMime(mime, ch),
                                serverDecodable = false,
                                codecPrivate = asc,
                            )
                        }
                    }
                    if (sBox.endOffset <= sPos) break
                    sPos = sBox.endOffset
                }
            }
            if (box.endOffset <= pos) break
            pos = box.endOffset
        }
        return null
    }

    private fun findMp4AudioAsc(channel: SeekableByteChannel, start: Long, end: Long): ByteArray? {
        var pos = start
        while (pos + 8 <= end) {
            val box = readMp4BoxHeader(channel, pos, end) ?: break
            if (box.type == "esds") {
                val len = (box.endOffset - box.dataOffset).toInt().coerceIn(0, 4096)
                val data = readBytes(channel, box.dataOffset, len)
                return parseAscFromEsds(data)
            } else if (box.type == "wave") {
                findMp4AudioAsc(channel, box.dataOffset, box.endOffset)?.let { return it }
            }
            if (box.endOffset <= pos) break
            pos = box.endOffset
        }
        return null
    }

    private fun parseAscFromEsds(esdsBody: ByteArray): ByteArray? {
        // Skip 4-byte FullBox version/flags
        var i = 4
        while (i + 2 < esdsBody.size) {
            val tag = esdsBody[i].toInt() and 0xFF
            i++
            var size = 0
            var count = 0
            while (i < esdsBody.size && count < 4) {
                val b = esdsBody[i].toInt() and 0xFF
                i++
                count++
                size = (size shl 7) or (b and 0x7F)
                if ((b and 0x80) == 0) break
            }
            when (tag) {
                0x03 -> i += 3 // ES_ID(2) + flags(1)
                0x04 -> i += 13 // objectType(1) + streamType(1) + bufferSize(3) + maxBr(4) + avgBr(4)
                0x05 -> {
                    if (size > 0 && i + size <= esdsBody.size) {
                        return esdsBody.copyOfRange(i, i + size)
                    }
                    return null
                }
                else -> i += size
            }
        }
        return null
    }

    internal data class EbmlElement(val id: Long, val size: Long, val dataOffset: Long, val unknownSize: Boolean)
    private data class Mp4Box(val type: String, val dataOffset: Long, val endOffset: Long)
    private data class MkvBlockPacket(val relTs: Long, val payload: ByteArray)

    private fun readMp4BoxHeader(channel: SeekableByteChannel, pos: Long, limit: Long): Mp4Box? {
        if (pos + 8 > limit) return null
        val buf = readBytes(channel, pos, 8)
        if (buf.size < 8) return null
        val size32 = ByteBuffer.wrap(buf, 0, 4).int.toLong() and 0xFFFFFFFFL
        val type = String(buf, 4, 4, Charsets.US_ASCII)
        return when (size32) {
            1L -> {
                val ext = readBytes(channel, pos + 8, 8)
                if (ext.size < 8) return null
                val size64 = ByteBuffer.wrap(ext).long
                Mp4Box(type, pos + 16, min(limit, pos + size64))
            }
            0L -> Mp4Box(type, pos + 8, limit)
            else -> Mp4Box(type, pos + 8, min(limit, pos + size32))
        }
    }

    private fun parseSeekHead(channel: SeekableByteChannel, start: Long, end: Long, out: MutableMap<Long, Long>) {
        var pos = start
        while (pos < end) {
            val el = readEbmlElementHeader(channel, pos) ?: break
            val elEnd = if (el.unknownSize) end else min(end, el.dataOffset + el.size)
            if (el.id == 0x4DBBL) { // Seek
                var sPos = el.dataOffset
                var seekId = 0L
                var seekPos = -1L
                while (sPos < elEnd) {
                    val c = readEbmlElementHeader(channel, sPos) ?: break
                    val cEnd = if (c.unknownSize) elEnd else min(elEnd, c.dataOffset + c.size)
                    when (c.id) {
                        0x53ABL -> seekId = readUint(channel, c.dataOffset, c.size.toInt())
                        0x53ACL -> seekPos = readUint(channel, c.dataOffset, c.size.toInt())
                    }
                    if (c.unknownSize) break
                    sPos = cEnd
                }
                if (seekId != 0L && seekPos >= 0L && seekId !in out) {
                    out[seekId] = seekPos
                }
            }
            if (el.unknownSize) break
            pos = elEnd
        }
    }

    private fun parseSegmentInfo(channel: SeekableByteChannel, start: Long, end: Long): Pair<Long, Double> {
        var pos = start
        var scale = 1_000_000L
        var duration = 0.0
        while (pos < end) {
            val el = readEbmlElementHeader(channel, pos) ?: break
            val elEnd = if (el.unknownSize) end else min(end, el.dataOffset + el.size)
            when (el.id) {
                0x2AD7B1L -> scale = readUint(channel, el.dataOffset, el.size.toInt()).coerceAtLeast(1L)
                0x4489L -> duration = readFloat(channel, el.dataOffset, el.size.toInt())
            }
            if (el.unknownSize) break
            pos = elEnd
        }
        return scale to duration
    }

    private fun parseTracks(channel: SeekableByteChannel, start: Long, end: Long, out: MutableList<MkvTrackDetails>) {
        var pos = start
        while (pos < end) {
            val el = readEbmlElementHeader(channel, pos) ?: break
            val elEnd = if (el.unknownSize) end else min(end, el.dataOffset + el.size)
            if (el.id == 0xAEL) { // TrackEntry
                parseTrackEntry(channel, el.dataOffset, elEnd)?.let { out.add(it) }
            }
            if (el.unknownSize) break
            pos = elEnd
        }
    }

    private fun parseTrackEntry(channel: SeekableByteChannel, start: Long, end: Long): MkvTrackDetails? {
        var trackNumber = 0L
        var trackType = 0
        var codecId = ""
        var codecPrivate: ByteArray? = null
        var headerStrip: ByteArray? = null
        var language = ""
        var name = ""
        var channels = 2
        var sampleRate = 48000
        var width = 0
        var height = 0
        var defaultDurationNs = 0L
        var bitDepth = 8

        var pos = start
        while (pos < end) {
            val el = readEbmlElementHeader(channel, pos) ?: break
            val elEnd = if (el.unknownSize) end else min(end, el.dataOffset + el.size)
            when (el.id) {
                0xD7L -> trackNumber = readUint(channel, el.dataOffset, el.size.toInt())
                0x83L -> trackType = readUint(channel, el.dataOffset, el.size.toInt()).toInt()
                0x86L -> codecId = readString(channel, el.dataOffset, el.size.toInt())
                0x23E383L -> defaultDurationNs = readUint(channel, el.dataOffset, el.size.toInt())
                0x63A2L -> if (el.size in 1..65536) codecPrivate = readBytes(channel, el.dataOffset, el.size.toInt())
                0x22B59CL -> {
                    val l = readString(channel, el.dataOffset, el.size.toInt())
                    if (l != "und") language = l
                }
                0x22B59DL -> if (language.isEmpty()) language = readString(channel, el.dataOffset, el.size.toInt())
                0x536EL -> name = readString(channel, el.dataOffset, el.size.toInt())
                0xE0L -> {
                    var vPos = el.dataOffset
                    while (vPos < elEnd) {
                        val v = readEbmlElementHeader(channel, vPos) ?: break
                        val vEnd = if (v.unknownSize) elEnd else min(elEnd, v.dataOffset + v.size)
                        when (v.id) {
                            0xB0L -> width = readUint(channel, v.dataOffset, v.size.toInt()).toInt()
                            0xBAL -> height = readUint(channel, v.dataOffset, v.size.toInt()).toInt()
                            0x55B0L -> { // Colour
                                var colPos = v.dataOffset
                                while (colPos < vEnd) {
                                    val c = readEbmlElementHeader(channel, colPos) ?: break
                                    val cEnd = if (c.unknownSize) vEnd else min(vEnd, c.dataOffset + c.size)
                                    if (c.id == 0x55B2L) {
                                        bitDepth = readUint(channel, c.dataOffset, c.size.toInt()).toInt().coerceIn(8, 16)
                                    }
                                    if (c.unknownSize) break
                                    colPos = cEnd
                                }
                            }
                        }
                        if (v.unknownSize) break
                        vPos = vEnd
                    }
                }
                0xE1L -> {
                    var aPos = el.dataOffset
                    while (aPos < elEnd) {
                        val a = readEbmlElementHeader(channel, aPos) ?: break
                        val aEnd = if (a.unknownSize) elEnd else min(elEnd, a.dataOffset + a.size)
                        if (a.id == 0xB5L) sampleRate = readFloat(channel, a.dataOffset, a.size.toInt()).toInt().coerceAtLeast(8000)
                        if (a.id == 0x9FL) channels = readUint(channel, a.dataOffset, a.size.toInt()).toInt().coerceAtLeast(1)
                        if (a.unknownSize) break
                        aPos = aEnd
                    }
                }
                0x6D80L -> headerStrip = parseContentEncodingsHeaderStrip(channel, el.dataOffset, elEnd)
            }
            if (el.unknownSize) break
            pos = elEnd
        }

        if (trackNumber <= 0L || codecId.isEmpty()) return null
        val finalBitDepth = if (trackType == 1) {
            detectVideoBitDepth(mkvVideoCodecToMime(codecId, codecPrivate), codecPrivate, bitDepth)
        } else bitDepth
        return MkvTrackDetails(
            trackNumber = trackNumber,
            trackType = trackType,
            codecId = codecId,
            codecPrivate = codecPrivate,
            headerStripBytes = headerStrip,
            language = language,
            name = name,
            channels = channels,
            sampleRate = sampleRate,
            width = width,
            height = height,
            defaultDurationNs = defaultDurationNs,
            bitDepth = finalBitDepth,
        )
    }

    private fun parseContentEncodingsHeaderStrip(channel: SeekableByteChannel, start: Long, end: Long): ByteArray? {
        var pos = start
        while (pos < end) {
            val el = readEbmlElementHeader(channel, pos) ?: break
            val elEnd = if (el.unknownSize) end else min(end, el.dataOffset + el.size)
            if (el.id == 0x6240L) {
                var ePos = el.dataOffset
                while (ePos < elEnd) {
                    val sub = readEbmlElementHeader(channel, ePos) ?: break
                    val subEnd = if (sub.unknownSize) elEnd else min(elEnd, sub.dataOffset + sub.size)
                    if (sub.id == 0x5034L) {
                        var cPos = sub.dataOffset
                        var algo = -1L
                        var settings: ByteArray? = null
                        while (cPos < subEnd) {
                            val c = readEbmlElementHeader(channel, cPos) ?: break
                            val cEnd = if (c.unknownSize) subEnd else min(subEnd, c.dataOffset + c.size)
                            if (c.id == 0x4254L) algo = readUint(channel, c.dataOffset, c.size.toInt())
                            if (c.id == 0x4255L && c.size in 1..256) settings = readBytes(channel, c.dataOffset, c.size.toInt())
                            if (c.unknownSize) break
                            cPos = cEnd
                        }
                        if (algo == 3L && settings != null) return settings
                    }
                    if (sub.unknownSize) break
                    ePos = subEnd
                }
            }
            if (el.unknownSize) break
            pos = elEnd
        }
        return null
    }

    private fun parseChapters(channel: SeekableByteChannel, start: Long, end: Long, out: MutableList<MediaChapterInfo>) {
        var pos = start
        while (pos < end) {
            val el = readEbmlElementHeader(channel, pos) ?: break
            val elEnd = if (el.unknownSize) end else min(end, el.dataOffset + el.size)
            if (el.id == 0x45B9L) { // EditionEntry
                var ePos = el.dataOffset
                while (ePos < elEnd) {
                    val sub = readEbmlElementHeader(channel, ePos) ?: break
                    val subEnd = if (sub.unknownSize) elEnd else min(elEnd, sub.dataOffset + sub.size)
                    if (sub.id == 0xB6L) { // ChapterAtom
                        var cPos = sub.dataOffset
                        var startNs = -1L
                        var title = ""
                        while (cPos < subEnd) {
                            val c = readEbmlElementHeader(channel, cPos) ?: break
                            val cEnd = if (c.unknownSize) subEnd else min(subEnd, c.dataOffset + c.size)
                            when (c.id) {
                                0x91L -> startNs = readUint(channel, c.dataOffset, c.size.toInt())
                                0x80L -> {
                                    var dPos = c.dataOffset
                                    while (dPos < cEnd) {
                                        val d = readEbmlElementHeader(channel, dPos) ?: break
                                        val dEnd = if (d.unknownSize) cEnd else min(cEnd, d.dataOffset + d.size)
                                        if (d.id == 0x85L && title.isEmpty()) {
                                            title = readString(channel, d.dataOffset, d.size.toInt())
                                        }
                                        if (d.unknownSize) break
                                        dPos = dEnd
                                    }
                                }
                            }
                            if (c.unknownSize) break
                            cPos = cEnd
                        }
                        if (startNs >= 0L) {
                            out.add(
                                MediaChapterInfo(
                                    title = title.ifBlank { "Chapter ${out.size + 1}" },
                                    startSeconds = startNs / 1_000_000_000.0,
                                )
                            )
                        }
                    }
                    if (sub.unknownSize) break
                    ePos = subEnd
                }
            }
            if (el.unknownSize) break
            pos = elEnd
        }
    }

    private fun parseCues(
        channel: SeekableByteChannel,
        start: Long,
        end: Long,
        timecodeScaleNs: Long,
        out: MutableList<MkvCuePoint>,
    ) {
        var pos = start
        while (pos < end) {
            val el = readEbmlElementHeader(channel, pos) ?: break
            val elEnd = if (el.unknownSize) end else min(end, el.dataOffset + el.size)
            if (el.id == 0xBBL) { // CuePoint
                var cPos = el.dataOffset
                var cueTicks = -1L
                var clusterPos = -1L
                var cueTrack = 0L
                while (cPos < elEnd) {
                    val sub = readEbmlElementHeader(channel, cPos) ?: break
                    val subEnd = if (sub.unknownSize) elEnd else min(elEnd, sub.dataOffset + sub.size)
                    when (sub.id) {
                        0xB3L -> cueTicks = readUint(channel, sub.dataOffset, sub.size.toInt())
                        0xB7L -> {
                            var pPos = sub.dataOffset
                            while (pPos < subEnd) {
                                val p = readEbmlElementHeader(channel, pPos) ?: break
                                val pEnd = if (p.unknownSize) subEnd else min(subEnd, p.dataOffset + p.size)
                                when (p.id) {
                                    0xF7L -> if (cueTrack == 0L) cueTrack = readUint(channel, p.dataOffset, p.size.toInt())
                                    0xF1L -> if (clusterPos < 0L) clusterPos = readUint(channel, p.dataOffset, p.size.toInt())
                                }
                                if (p.unknownSize) break
                                pPos = pEnd
                            }
                        }
                    }
                    if (sub.unknownSize) break
                    cPos = subEnd
                }
                if (cueTicks >= 0L && clusterPos >= 0L) {
                    out.add(MkvCuePoint(cueTicks * timecodeScaleNs, clusterPos, cueTrack))
                }
            }
            if (el.unknownSize) break
            pos = elEnd
        }
    }

    /**
     * Fast header-only scan of MKV Clusters when an MKV file has no Cues box.
     */
    fun scanMkvClusterCues(
        channel: SeekableByteChannel,
        meta: MkvContainerMeta,
        maxClusters: Int = 5000,
    ): List<MkvCuePoint> {
        val fileSize = channel.size()
        val out = mutableListOf<MkvCuePoint>()
        var scanPos = meta.segmentDataOffset
        while (scanPos < fileSize && out.size < maxClusters) {
            val elem = readEbmlElementHeader(channel, scanPos) ?: break
            val elemEnd = if (elem.unknownSize) fileSize else min(fileSize, elem.dataOffset + elem.size)
            if (elem.id == 0x1F43B675L) { // Cluster
                var cPos = elem.dataOffset
                var limit = 0
                while (cPos < elemEnd && limit++ < 6) {
                    val child = readEbmlElementHeader(channel, cPos) ?: break
                    val childEnd = if (child.unknownSize) elemEnd else min(elemEnd, child.dataOffset + child.size)
                    if (child.id == 0xE7L) {
                        val ts = readUint(channel, child.dataOffset, child.size.toInt())
                        out.add(
                            MkvCuePoint(
                                timeNs = ts * meta.timecodeScaleNs,
                                clusterOffsetInSegment = scanPos - meta.segmentDataOffset,
                            )
                        )
                        break
                    }
                    if (child.id == 0xA3L || child.id == 0xA0L) break
                    if (child.unknownSize) break
                    cPos = childEnd
                }
            }
            if (elem.unknownSize) break
            scanPos = elemEnd
        }
        return out
    }

    private fun readBlockPayloadIfTrack(
        channel: SeekableByteChannel,
        dataOffset: Long,
        size: Long,
        targetTrack: Long,
    ): MkvBlockPacket? {
        if (size < 4L || size > 1_048_576L) return null
        val head = readBytes(channel, dataOffset, min(16L, size).toInt())
        if (head.isEmpty()) return null
        val vint = parseVintFromArray(head, 0, maskLeadingBit = true) ?: return null
        if (vint.first != targetTrack) return null
        val hdrLen = vint.second + 3
        if (size <= hdrLen) return null
        val relTs = ((head[vint.second].toInt() shl 8) or (head[vint.second + 1].toInt() and 0xFF)).toShort().toLong()
        val payload = readBytes(channel, dataOffset + hdrLen, (size - hdrLen).toInt())
        return MkvBlockPacket(relTs, payload)
    }

    internal fun readElementHeader(channel: SeekableByteChannel, pos: Long): EbmlElement? =
        readEbmlElementHeader(channel, pos)

    private fun readEbmlElementHeader(channel: SeekableByteChannel, pos: Long): EbmlElement? {
        val buf = readBytes(channel, pos, 16)
        if (buf.isEmpty()) return null
        val idRes = parseVintFromArray(buf, 0, maskLeadingBit = false) ?: return null
        val sizeRes = parseVintFromArray(buf, idRes.second, maskLeadingBit = true) ?: return null
        val sizeLen = sizeRes.second
        val allOnes = (1L shl (sizeLen * 7)) - 1L
        val unknown = sizeRes.first == allOnes
        return EbmlElement(
            id = idRes.first,
            size = sizeRes.first,
            dataOffset = pos + idRes.second + sizeLen,
            unknownSize = unknown,
        )
    }

    fun parseVintFromArray(buf: ByteArray, offset: Int, maskLeadingBit: Boolean): Pair<Long, Int>? {
        if (offset >= buf.size) return null
        val first = buf[offset].toInt() and 0xFF
        if (first == 0) return null
        var mask = 0x80
        var len = 1
        while (len <= 8 && (first and mask) == 0) {
            mask = mask ushr 1
            len++
        }
        if (len > 8 || offset + len > buf.size) return null
        var value = if (maskLeadingBit) (first and (mask - 1)).toLong() else first.toLong()
        for (i in 1 until len) {
            value = (value shl 8) or (buf[offset + i].toInt() and 0xFF).toLong()
        }
        return value to len
    }

    internal fun readBytesPublic(channel: SeekableByteChannel, pos: Long, count: Int): ByteArray =
        readBytes(channel, pos, count)

    private fun readBytes(channel: SeekableByteChannel, pos: Long, count: Int): ByteArray {
        if (count <= 0) return ByteArray(0)
        channel.position(pos)
        val buf = ByteBuffer.allocate(count)
        val n = readFully(channel, buf)
        return if (n == count) buf.array() else buf.array().copyOf(n)
    }

    private fun readFully(channel: SeekableByteChannel, buf: ByteBuffer): Int {
        var total = 0
        while (buf.hasRemaining()) {
            val r = channel.read(buf)
            if (r <= 0) break
            total += r
        }
        return total
    }

    internal fun readUintPublic(channel: SeekableByteChannel, pos: Long, size: Int): Long =
        readUint(channel, pos, size)

    private fun readUint(channel: SeekableByteChannel, pos: Long, size: Int): Long {
        val bytes = readBytes(channel, pos, size.coerceIn(0, 8))
        var v = 0L
        for (b in bytes) v = (v shl 8) or (b.toInt() and 0xFF).toLong()
        return v
    }

    private fun readFloat(channel: SeekableByteChannel, pos: Long, size: Int): Double {
        val bytes = readBytes(channel, pos, size)
        return when (bytes.size) {
            4 -> ByteBuffer.wrap(bytes).float.toDouble()
            8 -> ByteBuffer.wrap(bytes).double
            else -> 0.0
        }
    }

    private fun readString(channel: SeekableByteChannel, pos: Long, size: Int): String {
        val bytes = readBytes(channel, pos, size.coerceIn(0, 4096))
        return String(bytes, Charsets.UTF_8).trimEnd('\u0000').trim()
    }

    private fun decodeSubtitleText(payload: ByteArray, isAss: Boolean): String {
        val raw = String(payload, Charsets.UTF_8).trim()
        return if (isAss) {
            // MKV ASS SimpleBlock format: ReadOrder,Layer,Style,Name,MarginL,MarginR,MarginV,Effect,Text
            val parts = raw.split(',', limit = 9)
            val txt = if (parts.size >= 9) parts[8] else raw
            cleanAssDialogue(txt)
        } else {
            raw
        }
    }

    private fun cleanAssDialogue(text: String): String =
        text.replace(Regex("""\{[^}]*\}"""), "")
            .replace("\\N", "\n")
            .replace("\\n", "\n")
            .replace("\\h", " ")
            .trim()

    private fun normalizeAssTimestamp(raw: String): String? {
        val m = Regex("""(\d+):(\d{2}):(\d{2})\.(\d{1,3})""").find(raw) ?: return null
        val h = m.groupValues[1].padStart(2, '0')
        val min = m.groupValues[2]
        val sec = m.groupValues[3]
        val frac = m.groupValues[4].padEnd(3, '0').take(3)
        return "$h:$min:$sec.$frac"
    }

    private fun padTime(hms: String): String {
        val parts = hms.split(':')
        return if (parts.size == 3) "${parts[0].padStart(2, '0')}:${parts[1]}:${parts[2]}" else hms
    }

    private fun formatVttTime(ms: Long): String {
        val safe = ms.coerceAtLeast(0L)
        val hours = safe / 3_600_000L
        val mins = (safe % 3_600_000L) / 60_000L
        val secs = (safe % 60_000L) / 1_000L
        val millis = safe % 1_000L
        return String.format(Locale.US, "%02d:%02d:%02d.%03d", hours, mins, secs, millis)
    }

    fun mkvCodecToMime(codecId: String): String = when {
        codecId.startsWith("A_AAC") -> "audio/mp4a-latm"
        codecId == "A_AC3" -> "audio/ac3"
        codecId == "A_EAC3" -> "audio/eac3"
        codecId == "A_DTS/LOSSLESS" -> "audio/vnd.dts.hd"
        codecId.startsWith("A_DTS") -> "audio/vnd.dts"
        codecId == "A_TRUEHD" || codecId == "A_MLP" -> "audio/true-hd"
        codecId == "A_ALAC" -> "audio/alac"
        codecId == "A_OPUS" -> "audio/opus"
        codecId == "A_VORBIS" -> "audio/vorbis"
        codecId == "A_MPEG/L3" -> "audio/mpeg"
        codecId == "A_MPEG/L2" -> "audio/mpeg-L2"
        codecId == "A_MPEG/L1" -> "audio/mpeg-L1"
        codecId == "A_FLAC" -> "audio/flac"
        codecId.startsWith("A_PCM/") -> "audio/raw"
        else -> "audio/${codecId.removePrefix("A_").lowercase(Locale.US)}"
    }

    private fun mp4AudioMime(boxType: String): String = when (boxType) {
        "mp4a" -> "audio/mp4a-latm"
        "ac-3" -> "audio/ac3"
        "ec-3" -> "audio/eac3"
        "dtsc", "dts+" -> "audio/vnd.dts"
        "dtsh", "dtsl", "dtse" -> "audio/vnd.dts.hd"
        "mlpa" -> "audio/true-hd"
        "alac" -> "audio/alac"
        "Opus" -> "audio/opus"
        "fLaC" -> "audio/flac"
        "lpcm", "sowt", "twos", "ipcm", "fpcm" -> "audio/raw"
        "ulaw" -> "audio/g711-mlaw"
        "alaw" -> "audio/g711-alaw"
        ".mp3" -> "audio/mpeg"
        else -> "audio/$boxType"
    }

    fun codecLabelForMime(mime: String, rawId: String = ""): String = when {
        mime.contains("mp4a") || mime.contains("aac") -> "AAC"
        mime.contains("eac3") || rawId == "ec-3" -> "E-AC-3"
        mime.contains("ac3") || rawId == "ac-3" -> "AC-3"
        mime.contains("dts.hd") -> "DTS-HD"
        mime.contains("dts") -> "DTS"
        mime.contains("true-hd") -> "TrueHD"
        mime.contains("alac") -> "ALAC"
        mime.contains("opus") -> "Opus"
        mime.contains("vorbis") -> "Vorbis"
        mime.contains("mpeg-l2") -> "MP2"
        mime.contains("mpeg-l1") -> "MP1"
        mime.contains("mpeg") -> "MP3"
        mime.contains("flac") -> "FLAC"
        mime.contains("amr-wb") -> "AMR-WB"
        mime.contains("3gpp") -> "AMR"
        mime.contains("raw") -> "PCM"
        else -> mime.substringAfter('/').uppercase(Locale.US)
    }

    fun isBrowserNativeMime(mime: String, channels: Int): Boolean {
        if (channels > 2) return false
        return mime in setOf(
            "audio/mp4a-latm",
            "audio/mpeg",
            "audio/opus",
            "audio/vorbis",
            "audio/flac",
            "audio/aac",
        )
    }

    fun mkvVideoCodecToMime(codecId: String, codecPrivate: ByteArray? = null): String = when {
        codecId == "V_MPEG4/ISO/AVC" -> "video/avc"
        codecId == "V_MPEGH/ISO/HEVC" -> "video/hevc"
        codecId == "V_VP8" -> "video/x-vnd.on2.vp8"
        codecId == "V_VP9" -> "video/x-vnd.on2.vp9"
        codecId == "V_AV1" -> "video/av01"
        codecId.startsWith("V_MPEG4/ISO/") -> "video/mp4v-es"
        codecId == "V_MPEG2" || codecId == "V_MPEG1" -> "video/mpeg2"
        codecId == "V_MS/VFW/FOURCC" && codecPrivate != null && codecPrivate.size >= 20 -> {
            val fourcc = String(codecPrivate, 16, 4, Charsets.US_ASCII).uppercase(Locale.US)
            when (fourcc) {
                "H264", "AVC1", "X264" -> "video/avc"
                "HEVC", "HVC1", "HEV1", "H265" -> "video/hevc"
                "VP90" -> "video/x-vnd.on2.vp9"
                "VP80" -> "video/x-vnd.on2.vp8"
                "AV01" -> "video/av01"
                "MPG2", "MPEG" -> "video/mpeg2"
                else -> "video/mp4v-es"
            }
        }
        else -> "video/${codecId.removePrefix("V_").lowercase(Locale.US)}"
    }

    fun mp4VideoCodecToMime(boxType: String): String = when (boxType) {
        "avc1", "avc3" -> "video/avc"
        "hvc1", "hev1" -> "video/hevc"
        "vp09" -> "video/x-vnd.on2.vp9"
        "vp08" -> "video/x-vnd.on2.vp8"
        "av01" -> "video/av01"
        "mp4v" -> "video/mp4v-es"
        else -> "video/$boxType"
    }

    fun videoCodecLabelForMime(mime: String, rawId: String = ""): String = when (mime.lowercase(Locale.US)) {
        "video/avc" -> "H.264"
        "video/hevc" -> "HEVC"
        "video/x-vnd.on2.vp9" -> "VP9"
        "video/x-vnd.on2.vp8" -> "VP8"
        "video/av01" -> "AV1"
        "video/mp4v-es" -> "MPEG-4"
        "video/mpeg2" -> "MPEG-2"
        "video/x-ms-wmv" -> "VC-1"
        else -> rawId.ifBlank { mime.substringAfter('/').uppercase(Locale.US) }
    }

    fun detectVideoBitDepth(mime: String, codecPrivate: ByteArray?, hintBitDepth: Int = 8): Int {
        if (hintBitDepth > 8) return hintBitDepth
        if (codecPrivate == null) return hintBitDepth
        return when (mime.lowercase(Locale.US)) {
            "video/avc" -> {
                val profile = if (codecPrivate.size >= 4) (codecPrivate[1].toInt() and 0xFF) else 0
                if (profile == 110 || profile == 122 || profile == 244) 10 else hintBitDepth
            }
            "video/hevc" -> {
                if (codecPrivate.size >= 18) {
                    val profileIdc = codecPrivate[1].toInt() and 0x1F
                    val lumaMinus8 = codecPrivate[16].toInt() and 0x03
                    if (profileIdc == 2 || lumaMinus8 >= 2) 10 else hintBitDepth
                } else hintBitDepth
            }
            "video/av01" -> {
                if (codecPrivate.size >= 2) {
                    val highBitdepth = (codecPrivate[1].toInt() and 0x40) != 0
                    if (highBitdepth) 10 else hintBitDepth
                } else hintBitDepth
            }
            else -> hintBitDepth
        }
    }

    fun buildRfcCodecString(mime: String, codecPrivate: ByteArray?, bitDepth: Int = 8): String =
        when (mime.lowercase(Locale.US)) {
            "video/avc" -> {
                if (codecPrivate != null && codecPrivate.size >= 4 && codecPrivate[0].toInt() == 1) {
                    val p = codecPrivate[1].toInt() and 0xFF
                    val c = codecPrivate[2].toInt() and 0xFF
                    val l = codecPrivate[3].toInt() and 0xFF
                    String.format(Locale.US, "avc1.%02x%02x%02x", p, c, l)
                } else {
                    "avc1.640028"
                }
            }
            "video/hevc" -> {
                if (codecPrivate != null && codecPrivate.size >= 13) {
                    val b1 = codecPrivate[1].toInt() and 0xFF
                    val profileIdc = b1 and 0x1F
                    val tierFlag = if ((b1 and 0x20) != 0) 'H' else 'L'
                    val compat = ((codecPrivate[2].toInt() and 0xFF) shl 24) or
                        ((codecPrivate[3].toInt() and 0xFF) shl 16) or
                        ((codecPrivate[4].toInt() and 0xFF) shl 8) or
                        (codecPrivate[5].toInt() and 0xFF)
                    val reversedCompat = Integer.reverse(compat)
                    val levelIdc = codecPrivate[12].toInt() and 0xFF
                    val constraintBytes = buildList {
                        val limit = min(12, codecPrivate.size)
                        for (i in 6 until limit) {
                            add(codecPrivate[i].toInt() and 0xFF)
                        }
                    }
                    val trimmedConstraint = constraintBytes.dropLastWhile { it == 0 }
                    val constraintStr = if (trimmedConstraint.isEmpty() || trimmedConstraint.all { it == 0 }) {
                        if (bitDepth >= 10 || profileIdc == 2) "B0" else "90"
                    } else {
                        trimmedConstraint.joinToString(".") { String.format(Locale.US, "%X", it) }
                    }
                    String.format(Locale.US, "hvc1.%d.%X.%c%d.%s", profileIdc, reversedCompat, tierFlag, levelIdc, constraintStr)
                } else if (bitDepth >= 10) {
                    "hvc1.2.4.L120.B0"
                } else {
                    "hvc1.1.6.L120.90"
                }
            }
            "video/x-vnd.on2.vp9" -> if (bitDepth >= 10) "vp09.02.41.10" else "vp09.00.41.08"
            "video/av01" -> if (bitDepth >= 10) "av01.0.08M.10" else "av01.0.08M.08"
            else -> ""
        }
}
