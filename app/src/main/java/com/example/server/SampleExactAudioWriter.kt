package com.example.server

import java.io.OutputStream

/**
 * Sample-exact PCM writer that eliminates seek audio drift by:
 * 1. Tracking continuous monotonic timestamps across frames (including frames without PTS),
 * 2. Dropping full pre-seek frames instead of admitting a loose negative window, and
 * 3. Trimming exact leading stereo samples on frames straddling [targetUs].
 */
internal class SampleExactAudioWriter(
    private val targetUs: Long,
    private val output: OutputStream,
    private val initialFlushBytes: Int = 1024,
    private val steadyFlushBytes: Int = 4096,
) {
    var hasWrittenHeader: Boolean = false
        private set

    private var cursorPtsUs: Long = -1L
    private var pendingBytes: Int = 0
    private var flushedFirst: Boolean = false

    fun writeFrame(
        ptsUs: Long,
        outSampleRate: Int,
        outChannels: Int,
        pcmEncoding: Int,
        src: ByteArray,
        validBytes: Int,
    ) {
        if (validBytes <= 0) return
        val stereo = AndroidMediaAudioBridge.convertToStereo16(
            src = src,
            length = validBytes,
            channels = outChannels,
            pcmEncoding = pcmEncoding,
        )
        if (stereo.isEmpty()) return
        writeStereo16Frame(ptsUs, outSampleRate, stereo)
    }

    fun writeStereo16Frame(
        ptsUs: Long,
        outSampleRate: Int,
        stereo16: ByteArray,
    ) {
        val sr = outSampleRate.coerceAtLeast(8000)
        val totalFrames = stereo16.size / 4
        if (totalFrames <= 0) return

        val frameDurUs = (totalFrames.toLong() * 1_000_000L) / sr
        val effectivePtsUs = when {
            ptsUs >= 0L -> ptsUs
            cursorPtsUs >= 0L -> cursorPtsUs
            else -> 0L
        }
        val frameEndUs = effectivePtsUs + frameDurUs
        cursorPtsUs = frameEndUs

        var startByteOffset = 0
        if (targetUs > 0L) {
            if (frameEndUs <= targetUs) {
                return
            }
            if (effectivePtsUs < targetUs) {
                val skipUs = targetUs - effectivePtsUs
                val skipFrames = ((skipUs * sr) / 1_000_000L).toInt().coerceIn(0, totalFrames)
                if (skipFrames >= totalFrames) {
                    return
                }
                startByteOffset = skipFrames * 4
            }
        }

        if (!hasWrittenHeader) {
            AndroidMediaAudioBridge.writeStreamingWavHeader(output, sr, 2)
            hasWrittenHeader = true
        }

        val writeLen = (totalFrames * 4) - startByteOffset
        if (writeLen <= 0) return

        output.write(stereo16, startByteOffset, writeLen)
        pendingBytes += writeLen
        val threshold = if (!flushedFirst) initialFlushBytes else steadyFlushBytes
        if (pendingBytes >= threshold) {
            output.flush()
            pendingBytes = 0
            flushedFirst = true
        }
    }

    fun flush() {
        if (hasWrittenHeader) {
            output.flush()
            pendingBytes = 0
        }
    }
}
