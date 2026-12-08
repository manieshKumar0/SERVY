package com.example.server

import android.media.Image
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaExtractor
import android.media.MediaFormat
import android.os.ParcelFileDescriptor
import java.io.ByteArrayOutputStream
import java.io.OutputStream
import java.nio.ByteBuffer
import java.util.Locale

/**
 * On-the-fly fallback video transcoder to live-streamable VP8/WebM when a browser
 * rejects exotic containers or legacy video codecs (e.g., MPEG-4 ASP, DivX, MPEG-2, WMV, FLV).
 * Direct `/api/stream` remains the primary zero-overhead path for browser-supported video.
 */
internal object VideoCompatTranscoder {

    private const val WEBM_VIDEO_MIME = MediaFormat.MIMETYPE_VIDEO_VP8

    fun streamWebmFromDataSource(
        dataSource: android.media.MediaDataSource,
        startSeconds: Double,
        output: OutputStream,
    ): Boolean {
        val extractor = MediaExtractor()
        return try {
            extractor.setDataSource(dataSource)
            streamWebmWithExtractor(extractor, startSeconds, output)
        } catch (_: Throwable) {
            false
        } finally {
            runCatching { extractor.release() }
        }
    }

    fun streamWebm(
        pfd: ParcelFileDescriptor,
        startSeconds: Double,
        output: OutputStream,
    ): Boolean {
        val extractor = MediaExtractor()
        return try {
            val statLen = pfd.statSize
            if (statLen > 0L) {
                extractor.setDataSource(pfd.fileDescriptor, 0L, statLen)
            } else {
                extractor.setDataSource(pfd.fileDescriptor)
            }
            streamWebmWithExtractor(extractor, startSeconds, output)
        } catch (_: Throwable) {
            false
        } finally {
            runCatching { extractor.release() }
        }
    }

    private fun streamWebmWithExtractor(
        extractor: MediaExtractor,
        startSeconds: Double,
        output: OutputStream,
    ): Boolean {
        var decoder: MediaCodec? = null
        var encoder: MediaCodec? = null
        var headerWritten = false

        return try {

            val videoTrackIdx = (0 until extractor.trackCount).firstOrNull { idx ->
                extractor.getTrackFormat(idx).getString(MediaFormat.KEY_MIME)
                    ?.lowercase(Locale.US)
                    ?.startsWith("video/") == true
            } ?: return false

            val inFmt = extractor.getTrackFormat(videoTrackIdx)
            val inMime = inFmt.getString(MediaFormat.KEY_MIME)?.lowercase(Locale.US) ?: return false
            val srcW = inFmt.getIntegerOr(MediaFormat.KEY_WIDTH, 1280).coerceAtLeast(16)
            val srcH = inFmt.getIntegerOr(MediaFormat.KEY_HEIGHT, 720).coerceAtLeast(16)
            val fps = inFmt.getIntegerOr(MediaFormat.KEY_FRAME_RATE, 24).coerceIn(12, 60)

            // Cap compat output at 1280x720 aligned to 16px so software/hardware VP8 keeps up in real time
            val scale = minOf(1280.0 / srcW, 720.0 / srcH, 1.0)
            val outW = (((srcW * scale).toInt() / 16).coerceAtLeast(2)) * 16
            val outH = (((srcH * scale).toInt() / 16).coerceAtLeast(2)) * 16

            extractor.selectTrack(videoTrackIdx)
            val targetUs = (startSeconds.coerceAtLeast(0.0) * 1_000_000.0).toLong()
            if (targetUs > 50_000L) {
                extractor.seekTo(targetUs, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
            }

            val encFmt = MediaFormat.createVideoFormat(WEBM_VIDEO_MIME, outW, outH).apply {
                setInteger(
                    MediaFormat.KEY_COLOR_FORMAT,
                    MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible,
                )
                setInteger(MediaFormat.KEY_BIT_RATE, 2_200_000)
                setInteger(MediaFormat.KEY_FRAME_RATE, fps)
                setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 2)
            }

            encoder = MediaCodec.createEncoderByType(WEBM_VIDEO_MIME).apply {
                configure(encFmt, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
                start()
            }

            decoder = MediaCodec.createDecoderByType(inMime).apply {
                // Force flexible YUV420 output for buffer reading
                inFmt.setInteger(
                    MediaFormat.KEY_COLOR_FORMAT,
                    MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible,
                )
                configure(inFmt, null, null, 0)
                start()
            }

            val decInfo = MediaCodec.BufferInfo()
            val encInfo = MediaCodec.BufferInfo()
            var decInDone = false
            var decOutDone = false
            var encOutDone = false
            var clusterOpen = false
            var clusterStartMs = 0L
            var basePtsUs = -1L

            fun ensureHeader() {
                if (!headerWritten) {
                    headerWritten = true
                    output.write(buildWebmHeader(outW, outH))
                    output.flush()
                }
            }

            fun emitEncodedPacket(data: ByteArray, ptsUs: Long, isKeyFrame: Boolean) {
                ensureHeader()
                val relMovieUs = if (basePtsUs >= 0L) (ptsUs - basePtsUs).coerceAtLeast(0L) else 0L
                val ptsMs = relMovieUs / 1000L
                if (!clusterOpen || ptsMs - clusterStartMs >= 1000L || (isKeyFrame && ptsMs - clusterStartMs >= 400L)) {
                    clusterStartMs = ptsMs
                    clusterOpen = true
                    output.write(buildWebmClusterHeader(clusterStartMs))
                }
                val relMs = (ptsMs - clusterStartMs).coerceIn(Short.MIN_VALUE.toLong(), Short.MAX_VALUE.toLong()).toInt()
                output.write(buildWebmSimpleBlock(trackNum = 1, relTimeMs = relMs, isKeyFrame = isKeyFrame, payload = data))
                output.flush()
            }

            fun drainEncoder() {
                val enc = encoder ?: return
                while (true) {
                    val outIdx = enc.dequeueOutputBuffer(encInfo, 0L)
                    if (outIdx < 0) break
                    val buf = enc.getOutputBuffer(outIdx)
                    val isConfig = (encInfo.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) != 0
                    if (buf != null && encInfo.size > 0 && !isConfig) {
                        buf.position(encInfo.offset)
                        buf.limit(encInfo.offset + encInfo.size)
                        val bytes = ByteArray(encInfo.size)
                        buf.get(bytes)
                        val isKey = (encInfo.flags and MediaCodec.BUFFER_FLAG_KEY_FRAME) != 0
                        emitEncodedPacket(bytes, encInfo.presentationTimeUs, isKey)
                    }
                    enc.releaseOutputBuffer(outIdx, false)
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
                            if (sz < 0) {
                                decoder.queueInputBuffer(inIdx, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                                decInDone = true
                            } else {
                                decoder.queueInputBuffer(inIdx, 0, sz, extractor.sampleTime, 0)
                                extractor.advance()
                            }
                        }
                    }
                }

                if (!decOutDone) {
                    val decIdx = decoder.dequeueOutputBuffer(decInfo, 5_000L)
                    if (decIdx >= 0) {
                        val afterSeek = targetUs <= 50_000L || decInfo.presentationTimeUs >= targetUs - 20_000L
                        val img = if (afterSeek && decInfo.size > 0) runCatching { decoder.getOutputImage(decIdx) }.getOrNull() else null
                        if (img != null) {
                            if (basePtsUs < 0L) basePtsUs = decInfo.presentationTimeUs
                            val encInIdx = encoder.dequeueInputBuffer(20_000L)
                            if (encInIdx >= 0) {
                                val encInBuf = encoder.getInputBuffer(encInIdx)
                                val encImg = runCatching { encoder.getInputImage(encInIdx) }.getOrNull()
                                val byteCount = if (encImg != null) {
                                    copyAndScaleYuvImageToImage(img, encImg, outW, outH)
                                } else if (encInBuf != null) {
                                    copyAndScaleYuvImageToBuffer(img, encInBuf, outW, outH)
                                } else {
                                    0
                                }
                                img.close()
                                if (byteCount > 0) {
                                    encoder.queueInputBuffer(encInIdx, 0, byteCount, decInfo.presentationTimeUs, 0)
                                } else {
                                    encoder.queueInputBuffer(encInIdx, 0, 0, decInfo.presentationTimeUs, 0)
                                }
                            } else {
                                img.close()
                            }
                        }
                        decoder.releaseOutputBuffer(decIdx, false)
                        if ((decInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                            decOutDone = true
                            val encInIdx = encoder.dequeueInputBuffer(20_000L)
                            if (encInIdx >= 0) {
                                encoder.queueInputBuffer(encInIdx, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            } else {
                                encOutDone = true
                            }
                        }
                    }
                }
                drainEncoder()
            }

            if (headerWritten) output.flush()
            headerWritten
        } catch (_: Throwable) {
            headerWritten
        } finally {
            runCatching { decoder?.stop() }
            runCatching { decoder?.release() }
            runCatching { encoder?.stop() }
            runCatching { encoder?.release() }
            runCatching { extractor.release() }
        }
    }

    private fun MediaFormat.getIntegerOr(key: String, fallback: Int): Int =
        if (containsKey(key)) runCatching { getInteger(key) }.getOrDefault(fallback) else fallback

    private fun copyAndScaleYuvImageToImage(src: Image, dst: Image, dstW: Int, dstH: Int): Int {
        val srcW = src.width
        val srcH = src.height
        val sp = src.planes
        val dp = dst.planes
        if (sp.size < 3 || dp.size < 3) return 0

        // Copy Y plane (nearest-neighbor scale)
        scalePlane(sp[0].buffer, sp[0].rowStride, sp[0].pixelStride, srcW, srcH, dp[0].buffer, dp[0].rowStride, dp[0].pixelStride, dstW, dstH)
        // Copy U and V planes
        scalePlane(sp[1].buffer, sp[1].rowStride, sp[1].pixelStride, srcW / 2, srcH / 2, dp[1].buffer, dp[1].rowStride, dp[1].pixelStride, dstW / 2, dstH / 2)
        scalePlane(sp[2].buffer, sp[2].rowStride, sp[2].pixelStride, srcW / 2, srcH / 2, dp[2].buffer, dp[2].rowStride, dp[2].pixelStride, dstW / 2, dstH / 2)
        return (dstW * dstH * 3) / 2
    }

    private fun copyAndScaleYuvImageToBuffer(src: Image, dstBuf: ByteBuffer, dstW: Int, dstH: Int): Int {
        val srcW = src.width
        val srcH = src.height
        val sp = src.planes
        if (sp.size < 3) return 0
        dstBuf.clear()
        val ySize = dstW * dstH
        val uvSize = (dstW / 2) * (dstH / 2)
        if (dstBuf.capacity() < ySize + uvSize * 2) return 0

        writeScaledPlaneTight(sp[0].buffer, sp[0].rowStride, sp[0].pixelStride, srcW, srcH, dstBuf, dstW, dstH)
        writeScaledPlaneTight(sp[1].buffer, sp[1].rowStride, sp[1].pixelStride, srcW / 2, srcH / 2, dstBuf, dstW / 2, dstH / 2)
        writeScaledPlaneTight(sp[2].buffer, sp[2].rowStride, sp[2].pixelStride, srcW / 2, srcH / 2, dstBuf, dstW / 2, dstH / 2)
        return ySize + uvSize * 2
    }

    private fun scalePlane(
        src: ByteBuffer,
        srcRowStride: Int,
        srcPixelStride: Int,
        srcW: Int,
        srcH: Int,
        dst: ByteBuffer,
        dstRowStride: Int,
        dstPixelStride: Int,
        dstW: Int,
        dstH: Int,
    ) {
        for (y in 0 until dstH) {
            val sy = (y * srcH) / dstH
            val sRowOff = sy * srcRowStride
            val dRowOff = y * dstRowStride
            for (x in 0 until dstW) {
                val sx = (x * srcW) / dstW
                val v = src.get(sRowOff + sx * srcPixelStride)
                dst.put(dRowOff + x * dstPixelStride, v)
            }
        }
    }

    private fun writeScaledPlaneTight(
        src: ByteBuffer,
        srcRowStride: Int,
        srcPixelStride: Int,
        srcW: Int,
        srcH: Int,
        dst: ByteBuffer,
        dstW: Int,
        dstH: Int,
    ) {
        for (y in 0 until dstH) {
            val sy = (y * srcH) / dstH
            val sRowOff = sy * srcRowStride
            for (x in 0 until dstW) {
                val sx = (x * srcW) / dstW
                dst.put(src.get(sRowOff + sx * srcPixelStride))
            }
        }
    }

    // Minimal WebM / EBML Writer helpers (unknown-size Segment & Cluster for live HTTP streaming)
    private fun ebmlEl(idBytes: ByteArray, body: ByteArray): ByteArray {
        val out = ByteArrayOutputStream(idBytes.size + 8 + body.size)
        out.write(idBytes)
        out.write(encodeVintSize(body.size.toLong()))
        out.write(body)
        return out.toByteArray()
    }

    private fun uintEl(idBytes: ByteArray, value: Long): ByteArray {
        val tmp = ByteArrayOutputStream(8)
        var started = false
        for (shift in 56 downTo 0 step 8) {
            val b = ((value ushr shift) and 0xFF).toInt()
            if (b != 0 || started || shift == 0) {
                tmp.write(b)
                started = true
            }
        }
        return ebmlEl(idBytes, tmp.toByteArray())
    }

    private fun encodeVintSize(size: Long): ByteArray {
        var len = 1
        while (len <= 8) {
            val max = (1L shl (7 * len)) - 2L
            if (size <= max) break
            len++
        }
        val out = ByteArray(len)
        var v = size
        for (i in len - 1 downTo 0) {
            out[i] = (v and 0xFF).toByte()
            v = v ushr 8
        }
        out[0] = (out[0].toInt() or (0x80 ushr (len - 1))).toByte()
        return out
    }

    private fun concat(vararg parts: ByteArray): ByteArray {
        val out = ByteArrayOutputStream()
        parts.forEach { out.write(it) }
        return out.toByteArray()
    }

    private fun buildWebmHeader(width: Int, height: Int): ByteArray {
        val ebml = ebmlEl(
            byteArrayOf(0x1A, 0x45, 0xDF.toByte(), 0xA3.toByte()),
            concat(
                uintEl(byteArrayOf(0x42, 0x86.toByte()), 1),
                uintEl(byteArrayOf(0x42, 0xF7.toByte()), 1),
                uintEl(byteArrayOf(0x42, 0xF2.toByte()), 4),
                uintEl(byteArrayOf(0x42, 0xF3.toByte()), 8),
                ebmlEl(byteArrayOf(0x42, 0x82.toByte()), "webm".toByteArray(Charsets.US_ASCII)),
                uintEl(byteArrayOf(0x42, 0x87.toByte()), 2),
                uintEl(byteArrayOf(0x42, 0x85.toByte()), 2),
            ),
        )
        val segmentHeader = byteArrayOf(
            0x18, 0x53, 0x80.toByte(), 0x67,
            0x01, 0xFF.toByte(), 0xFF.toByte(), 0xFF.toByte(), 0xFF.toByte(), 0xFF.toByte(), 0xFF.toByte(), 0xFF.toByte(),
        )
        val info = ebmlEl(
            byteArrayOf(0x15, 0x49, 0xA9.toByte(), 0x66),
            concat(
                uintEl(byteArrayOf(0x2A, 0xD7.toByte(), 0xB1.toByte()), 1_000_000L),
                ebmlEl(byteArrayOf(0x4D, 0x80.toByte()), "Servy".toByteArray(Charsets.US_ASCII)),
                ebmlEl(byteArrayOf(0x57, 0x41), "Servy".toByteArray(Charsets.US_ASCII)),
            ),
        )
        val trackEntry = ebmlEl(
            byteArrayOf(0xAE.toByte()),
            concat(
                uintEl(byteArrayOf(0xD7.toByte()), 1),
                uintEl(byteArrayOf(0x73, 0xC5.toByte()), 1),
                uintEl(byteArrayOf(0x83.toByte()), 1),
                ebmlEl(byteArrayOf(0x86.toByte()), "V_VP8".toByteArray(Charsets.US_ASCII)),
                ebmlEl(
                    byteArrayOf(0xE0.toByte()),
                    concat(
                        uintEl(byteArrayOf(0xB0.toByte()), width.toLong()),
                        uintEl(byteArrayOf(0xBA.toByte()), height.toLong()),
                    ),
                ),
            ),
        )
        val tracks = ebmlEl(byteArrayOf(0x16, 0x54, 0xAE.toByte(), 0x6B), trackEntry)
        return concat(ebml, segmentHeader, info, tracks)
    }

    private fun buildWebmClusterHeader(timeMs: Long): ByteArray {
        val clusterOpen = byteArrayOf(
            0x1F, 0x43, 0xB6.toByte(), 0x75,
            0x01, 0xFF.toByte(), 0xFF.toByte(), 0xFF.toByte(), 0xFF.toByte(), 0xFF.toByte(), 0xFF.toByte(), 0xFF.toByte(),
        )
        val ts = uintEl(byteArrayOf(0xE7.toByte()), timeMs)
        return concat(clusterOpen, ts)
    }

    private fun buildWebmSimpleBlock(trackNum: Int, relTimeMs: Int, isKeyFrame: Boolean, payload: ByteArray): ByteArray {
        val bodyLen = 4 + payload.size
        val sizeBytes = encodeVintSize(bodyLen.toLong())
        val out = ByteArray(1 + sizeBytes.size + bodyLen)
        out[0] = 0xA3.toByte()
        System.arraycopy(sizeBytes, 0, out, 1, sizeBytes.size)
        val h = 1 + sizeBytes.size
        out[h] = (0x80 or trackNum).toByte()
        out[h + 1] = ((relTimeMs ushr 8) and 0xFF).toByte()
        out[h + 2] = (relTimeMs and 0xFF).toByte()
        out[h + 3] = if (isKeyFrame) 0x80.toByte() else 0x00
        System.arraycopy(payload, 0, out, h + 4, payload.size)
        return out
    }
}
