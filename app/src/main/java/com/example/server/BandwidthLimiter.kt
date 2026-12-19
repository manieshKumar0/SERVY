package com.example.server

import java.io.FilterInputStream
import java.io.FilterOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.util.concurrent.atomic.AtomicInteger

/**
 * Thread-safe shared token-bucket bandwidth limiter for bulk file transfers.
 *
 * A limit of `0` MB/s disables throttling (Unlimited). Changes via [setLimitMbps]
 * take effect immediately across all active bulk transfer threads with zero restart.
 *
 * By design, this limiter is applied only to bulk downloads, ZIP archives, and uploads.
 * Live media streaming endpoints (`/api/stream`, `/api/audio-stream`, `/api/hls/`,
 * `/api/video-compat`) never acquire tokens from this limiter so playback stays smooth.
 */
class BandwidthLimiter(initialLimitMbps: Int = 0) {

    private val limitMbps = AtomicInteger(initialLimitMbps.coerceIn(0, MAX_LIMIT_MBPS))

    private val lock = Any()
    private var availableTokens: Double = 0.0
    private var lastRefillNanos: Long = System.nanoTime()

    fun getLimitMbps(): Int = limitMbps.get()

    fun getLimitBytesPerSec(): Long {
        val mbps = limitMbps.get()
        return if (mbps <= 0) 0L else mbps.toLong() * BYTES_PER_MB
    }

    fun isLimited(): Boolean = limitMbps.get() > 0

    fun setLimitMbps(mbps: Int) {
        val clamped = mbps.coerceIn(0, MAX_LIMIT_MBPS)
        val prev = limitMbps.getAndSet(clamped)
        if (prev != clamped) {
            synchronized(lock) {
                val now = System.nanoTime()
                lastRefillNanos = now
                if (clamped > 0) {
                    // Start with a modest burst window so changes feel responsive without big spikes.
                    val cap = maxBurstBytes(clamped.toLong() * BYTES_PER_MB)
                    availableTokens = minOf(availableTokens, cap).coerceAtLeast(cap * 0.25)
                } else {
                    availableTokens = 0.0
                }
            }
        }
    }

    /**
     * Bounds a transfer read/write slab size when throttling is active so pacing stays smooth
     * across concurrent transfers and live rate adjustments respond within milliseconds.
     */
    fun sliceSize(remaining: Long, defaultMax: Int): Int {
        val rate = getLimitBytesPerSec()
        if (rate <= 0L) return minOf(remaining, defaultMax.toLong()).toInt()
        // Target ~40ms slices, clamped between 64 KB and 512 KB.
        val target = (rate / 25L).coerceIn(MIN_SLICE_BYTES, MAX_THROTTLED_SLICE_BYTES)
        return minOf(remaining, minOf(defaultMax.toLong(), target)).toInt().coerceAtLeast(1)
    }

    /**
     * Blocks the calling thread until [bytes] tokens are available at the configured rate.
     * Returns immediately when unlimited (`limitMbps == 0`) or `bytes <= 0`.
     */
    fun acquire(bytes: Long) {
        if (bytes <= 0L) return
        var remaining = bytes
        while (remaining > 0L) {
            val rate = getLimitBytesPerSec()
            if (rate <= 0L) return

            val chunkCap = maxBurstBytes(rate).toLong().coerceAtLeast(MIN_SLICE_BYTES)
            val take = minOf(remaining, chunkCap)
            var sleepNanos = 0L

            synchronized(lock) {
                val liveRate = getLimitBytesPerSec()
                if (liveRate <= 0L) return

                val now = System.nanoTime()
                val elapsedNanos = (now - lastRefillNanos).coerceAtLeast(0L)
                lastRefillNanos = now

                val maxBurst = maxBurstBytes(liveRate)
                availableTokens = minOf(
                    maxBurst,
                    availableTokens + (elapsedNanos.toDouble() / NANOS_PER_SECOND) * liveRate.toDouble()
                )

                val needed = take.toDouble()
                availableTokens -= needed
                remaining -= take
                if (availableTokens < 0.0) {
                    sleepNanos = ((-availableTokens / liveRate.toDouble()) * NANOS_PER_SECOND).toLong()
                        .coerceAtLeast(1_000_000L)
                        .coerceAtMost(MAX_SLEEP_NANOS)
                }
            }

            if (sleepNanos > 0L) {
                val millis = sleepNanos / 1_000_000L
                val nanos = (sleepNanos % 1_000_000L).toInt()
                try {
                    Thread.sleep(millis, nanos)
                } catch (_: InterruptedException) {
                    Thread.currentThread().interrupt()
                    return
                }
            }
        }
    }

    private fun maxBurstBytes(bytesPerSec: Long): Double {
        // Allow up to 200ms burst (at least 256 KB, at most 4 MB) for smooth socket draining.
        return (bytesPerSec * 0.2).coerceIn(256.0 * 1024.0, 4.0 * 1024.0 * 1024.0)
    }

    companion object {
        const val MAX_LIMIT_MBPS = 500
        const val BYTES_PER_MB = 1024L * 1024L
        private const val NANOS_PER_SECOND = 1_000_000_000.0
        private const val MIN_SLICE_BYTES = 64L * 1024L
        private const val MAX_THROTTLED_SLICE_BYTES = 512L * 1024L
        private const val MAX_SLEEP_NANOS = 250_000_000L
    }
}

/**
 * OutputStream wrapper that paces writes through a shared [BandwidthLimiter].
 */
class ThrottledOutputStream(
    out: OutputStream,
    private val limiter: BandwidthLimiter
) : FilterOutputStream(out) {

    override fun write(b: Int) {
        if (limiter.isLimited()) limiter.acquire(1L)
        out.write(b)
    }

    override fun write(b: ByteArray, off: Int, len: Int) {
        if (len <= 0) return
        if (!limiter.isLimited()) {
            out.write(b, off, len)
            return
        }
        var offset = off
        var remaining = len
        while (remaining > 0) {
            val chunk = limiter.sliceSize(remaining.toLong(), remaining)
            limiter.acquire(chunk.toLong())
            out.write(b, offset, chunk)
            offset += chunk
            remaining -= chunk
        }
    }
}

/**
 * InputStream wrapper that paces reads through a shared [BandwidthLimiter].
 */
class ThrottledInputStream(
    input: InputStream,
    private val limiter: BandwidthLimiter
) : FilterInputStream(input) {

    override fun read(): Int {
        val value = `in`.read()
        if (value >= 0 && limiter.isLimited()) limiter.acquire(1L)
        return value
    }

    override fun read(b: ByteArray, off: Int, len: Int): Int {
        if (len <= 0) return 0
        val maxRead = if (limiter.isLimited()) limiter.sliceSize(len.toLong(), len) else len
        val read = `in`.read(b, off, maxRead)
        if (read > 0 && limiter.isLimited()) {
            limiter.acquire(read.toLong())
        }
        return read
    }
}
