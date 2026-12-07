package com.example.server

import java.util.Locale

data class MediaSegmentEntry(
    val index: Int,
    val startUs: Long,
    val endUs: Long,
    val clusterOffsetInSegment: Long = -1L,
) {
    val startSec: Double get() = startUs / 1_000_000.0
    val endSec: Double get() = endUs / 1_000_000.0
    val durationSec: Double get() = ((endUs - startUs).coerceAtLeast(100_000L)) / 1_000_000.0
}

/**
 * Builds GOP-aligned ~4-second streaming segments from MKV Cues, MP4 stss keyframes,
 * or uniform duration windows, and renders HLS v7 fMP4 playlists for Safari/native HLS clients.
 */
object MediaSegmentIndex {

    const val TARGET_SEGMENT_US = 4_000_000L
    const val MIN_SEGMENT_US = 2_500_000L

    fun fromMkvCues(
        cues: List<MkvCuePoint>,
        durationMs: Long,
        videoTrackNumber: Long = 0L,
    ): List<MediaSegmentEntry> {
        val videoCues = if (videoTrackNumber > 0L) {
            val matched = cues.filter { it.trackNumber == videoTrackNumber }
            matched.ifEmpty { cues }
        } else {
            cues
        }.sortedBy { it.timeNs }

        val totalUs = (durationMs.coerceAtLeast(0L)) * 1_000L
        if (videoCues.isEmpty()) {
            return uniform(durationMs, TARGET_SEGMENT_US)
        }

        val chosenStarts = mutableListOf<Pair<Long, Long>>() // startUs, clusterOffset
        var lastStartUs = -1L
        for (cue in videoCues) {
            val tUs = (cue.timeNs / 1_000L).coerceAtLeast(0L)
            if (chosenStarts.isEmpty()) {
                chosenStarts.add(0L to cue.clusterOffsetInSegment)
                lastStartUs = 0L
            } else if (tUs - lastStartUs >= MIN_SEGMENT_US) {
                chosenStarts.add(tUs to cue.clusterOffsetInSegment)
                lastStartUs = tUs
            }
        }

        val effectiveEndUs = maxOf(
            totalUs,
            (chosenStarts.lastOrNull()?.first ?: 0L) + TARGET_SEGMENT_US,
        )
        return buildEntries(chosenStarts, effectiveEndUs)
    }

    fun fromKeyframeTimesUs(
        keyframeTimesUs: List<Long>,
        durationMs: Long,
    ): List<MediaSegmentEntry> {
        val sorted = keyframeTimesUs.filter { it >= 0L }.distinct().sorted()
        val totalUs = (durationMs.coerceAtLeast(0L)) * 1_000L
        if (sorted.isEmpty()) return uniform(durationMs, TARGET_SEGMENT_US)

        val chosen = mutableListOf<Pair<Long, Long>>()
        var lastStartUs = -1L
        for (kfUs in sorted) {
            if (chosen.isEmpty()) {
                chosen.add(0L to -1L)
                lastStartUs = 0L
            } else if (kfUs - lastStartUs >= MIN_SEGMENT_US) {
                chosen.add(kfUs to -1L)
                lastStartUs = kfUs
            }
        }

        val effectiveEndUs = maxOf(totalUs, (chosen.lastOrNull()?.first ?: 0L) + TARGET_SEGMENT_US)
        return buildEntries(chosen, effectiveEndUs)
    }

    fun uniform(durationMs: Long, segmentUs: Long = TARGET_SEGMENT_US): List<MediaSegmentEntry> {
        val totalUs = (durationMs.coerceAtLeast(1000L)) * 1_000L
        val step = segmentUs.coerceAtLeast(1_000_000L)
        val out = mutableListOf<MediaSegmentEntry>()
        var cursor = 0L
        var idx = 0
        while (cursor < totalUs) {
            val next = minOf(totalUs, cursor + step)
            // Merge tiny trailing tail (< 1s) into previous segment if non-first
            if (idx > 0 && totalUs - cursor < 1_000_000L) {
                val prev = out.removeAt(out.lastIndex)
                out.add(prev.copy(endUs = totalUs))
                break
            }
            out.add(MediaSegmentEntry(idx++, cursor, next, -1L))
            cursor = next
        }
        return out
    }

    private fun buildEntries(
        starts: List<Pair<Long, Long>>,
        totalEndUs: Long,
    ): List<MediaSegmentEntry> {
        if (starts.isEmpty()) return emptyList()
        val out = ArrayList<MediaSegmentEntry>(starts.size)
        for (i in starts.indices) {
            val (sUs, off) = starts[i]
            val eUs = if (i + 1 < starts.size) starts[i + 1].first else totalEndUs
            if (eUs > sUs) {
                out.add(
                    MediaSegmentEntry(
                        index = out.size,
                        startUs = sUs,
                        endUs = eUs,
                        clusterOffsetInSegment = off,
                    )
                )
            }
        }
        return out
    }

    fun buildHlsPlaylist(
        segments: List<MediaSegmentEntry>,
        initUrl: String,
        segUrlTemplate: (Int) -> String,
    ): String {
        val maxDur = segments.maxOfOrNull { kotlin.math.ceil(it.durationSec).toInt() }?.coerceAtLeast(4) ?: 4
        val sb = StringBuilder(256 + segments.size * 64)
        sb.append("#EXTM3U\n")
        sb.append("#EXT-X-VERSION:7\n")
        sb.append("#EXT-X-TARGETDURATION:").append(maxDur).append('\n')
        sb.append("#EXT-X-MEDIA-SEQUENCE:0\n")
        sb.append("#EXT-X-PLAYLIST-TYPE:VOD\n")
        sb.append("#EXT-X-MAP:URI=\"").append(initUrl).append("\"\n")
        for (seg in segments) {
            sb.append("#EXTINF:").append(String.format(Locale.US, "%.3f", seg.durationSec)).append(",\n")
            sb.append(segUrlTemplate(seg.index)).append('\n')
        }
        sb.append("#EXT-X-ENDLIST\n")
        return sb.toString()
    }
}
