package androidx.media3.decoder.ffmpeg

import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.util.UnstableApi
import androidx.media3.decoder.SimpleDecoderOutputBuffer
import java.nio.ByteBuffer
import kotlin.math.max

/**
 * Direct package-local bridge to Media3's Jellyfin FFmpeg software audio decoder
 * ([FfmpegAudioDecoder]), enabling decoding of E-AC-3 (DDP 2.0/5.1), AC-3, DTS,
 * TrueHD, ALAC, Opus, Vorbis, FLAC, MP3, and AAC even when the device lacks hardware decoders.
 */
@UnstableApi
object FfmpegPcmBridge {

    data class EncodedPacket(
        val ptsUs: Long,
        val data: ByteArray,
        val size: Int = data.size,
    )

    fun isAvailable(): Boolean = runCatching { FfmpegLibrary.isAvailable() }.getOrDefault(false)

    fun normalizeMime(mime: String): String = when (val low = mime.lowercase()) {
        "audio/aac", "audio/mp4", "audio/x-aac" -> "audio/mp4a-latm"
        "audio/mp3", "audio/x-mpeg" -> "audio/mpeg"
        "audio/mpeg-l2", "audio/mp2" -> "audio/mpeg-L2"
        "audio/mpeg-l1", "audio/mp1" -> "audio/mpeg-L1"
        "audio/x-eac3" -> "audio/eac3"
        "audio/x-ac3" -> "audio/ac3"
        "audio/dts", "audio/x-dts" -> "audio/vnd.dts"
        "audio/x-flac" -> "audio/flac"
        "audio/amr" -> "audio/3gpp"
        "audio/x-opus" -> "audio/opus"
        else -> low
    }

    fun supportsMime(mime: String): Boolean {
        val norm = normalizeMime(mime)
        return runCatching {
            FfmpegLibrary.isAvailable() && FfmpegLibrary.supportsFormat(norm)
        }.getOrDefault(false)
    }

    fun decodeStream(
        mime: String,
        sampleRate: Int,
        channels: Int,
        initializationData: List<ByteArray>,
        nextPacket: () -> EncodedPacket?,
        onPcmFrame: (ptsUs: Long, outSampleRate: Int, outChannels: Int, encoding: Int, pcmData: ByteArray, length: Int) -> Unit,
    ): Boolean {
        val normMime = normalizeMime(mime)
        if (!supportsMime(normMime)) return false

        val format = Format.Builder()
            .setSampleMimeType(normMime)
            .setSampleRate(sampleRate.coerceAtLeast(8000))
            .setChannelCount(channels.coerceAtLeast(1))
            .setInitializationData(initializationData)
            .build()

        val decoder = try {
            FfmpegAudioDecoder(format, 8, 8, 64 * 1024, false)
        } catch (_: Throwable) {
            return false
        }

        val inputPad = runCatching { FfmpegLibrary.getInputBufferPaddingSize() }.getOrDefault(64).coerceAtLeast(64)
        var scratch = ByteArray(32 * 1024)
        var eosQueued = false
        var eosReceived = false
        var producedAny = false

        fun drainOutputs(): Boolean {
            var drained = false
            while (true) {
                val outBuf: SimpleDecoderOutputBuffer = decoder.dequeueOutputBuffer() ?: break
                drained = true
                try {
                    if (outBuf.isEndOfStream) {
                        eosReceived = true
                        return drained
                    }
                    val data: ByteBuffer? = outBuf.data
                    val valid = data?.remaining() ?: 0
                    if (data != null && valid > 0) {
                        if (scratch.size < valid) scratch = ByteArray(valid)
                        data.get(scratch, 0, valid)
                        val sr = decoder.sampleRate.takeIf { it > 0 } ?: sampleRate
                        val ch = decoder.channelCount.takeIf { it > 0 } ?: channels
                        val enc = decoder.encoding.takeIf { it != 0 } ?: C.ENCODING_PCM_16BIT
                        onPcmFrame(outBuf.timeUs, sr, ch, enc, scratch, valid)
                        producedAny = true
                    }
                } finally {
                    outBuf.release()
                }
            }
            return drained
        }

        return try {
            while (!eosReceived) {
                var didWork = false
                if (!eosQueued) {
                    val inBuf = decoder.dequeueInputBuffer()
                    if (inBuf != null) {
                        didWork = true
                        var pkt = nextPacket()
                        while (pkt != null && pkt.size <= 0) {
                            pkt = nextPacket()
                        }
                        if (pkt == null) {
                            inBuf.addFlag(C.BUFFER_FLAG_END_OF_STREAM)
                            inBuf.timeUs = 0L
                            eosQueued = true
                        } else {
                            inBuf.ensureSpaceForWrite(pkt.size + inputPad)
                            val buf = inBuf.data!!
                            buf.clear()
                            buf.put(pkt.data, 0, pkt.size)
                            val padZero = max(0, minOf(inputPad, buf.capacity() - pkt.size))
                            for (i in 0 until padZero) buf.put(0)
                            buf.position(0)
                            buf.limit(pkt.size)
                            inBuf.timeUs = pkt.ptsUs
                        }
                        decoder.queueInputBuffer(inBuf)
                    }
                }
                if (drainOutputs()) didWork = true
                if (!eosReceived && !didWork) {
                    Thread.sleep(1)
                }
            }
            producedAny
        } catch (_: Throwable) {
            producedAny
        } finally {
            runCatching { decoder.release() }
        }
    }
}
