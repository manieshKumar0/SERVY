package com.example.network

import java.io.IOException
import java.io.InterruptedIOException
import java.net.ConnectException
import java.net.SocketException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import javax.net.ssl.SSLException

/**
 * Shared retry and resumability policy for bulk LAN transfers.
 * Handles brief Wi-Fi blips with exponential backoff while failing fast on auth/permission/missing-file errors.
 */
object TransferRetryPolicy {
    const val DEFAULT_MAX_ATTEMPTS = 6
    private val BACKOFF_MS = longArrayOf(500L, 1_000L, 2_000L, 4_000L, 6_000L, 10_000L)

    fun backoffDelayMs(attemptIndexZeroBased: Int): Long {
        if (attemptIndexZeroBased < 0) return BACKOFF_MS.first()
        return BACKOFF_MS[attemptIndexZeroBased.coerceAtMost(BACKOFF_MS.lastIndex)]
    }

    fun isRetryableHttpCode(code: Int): Boolean =
        code == 408 || code == 425 || code == 429 || code in 500..599

    fun isPermanentHttpCode(code: Int): Boolean =
        code == 400 || code == 401 || code == 403 || code == 404 || code == 405 || code == 416

    fun isRetryableException(error: Throwable?): Boolean {
        if (error == null) return false
        return when (error) {
            is SocketTimeoutException,
            is ConnectException,
            is SocketException,
            is UnknownHostException,
            is InterruptedIOException,
            is SSLException,
            -> true
            is IOException -> {
                val msg = error.message.orEmpty().lowercase()
                !msg.contains("space left") &&
                    !msg.contains("read-only") &&
                    !msg.contains("permission denied")
            }
            else -> {
                val cause = error.cause
                cause != null && cause !== error && isRetryableException(cause)
            }
        }
    }

    /**
     * Parses the starting byte offset from an HTTP `Content-Range: bytes <start>-<end>/<total>` header.
     * Returns `null` if the header is missing or malformed.
     */
    fun parseContentRangeStart(headerValue: String?): Long? {
        if (headerValue.isNullOrBlank()) return null
        val trimmed = headerValue.trim()
        if (!trimmed.startsWith("bytes ", ignoreCase = true)) return null
        val rangePart = trimmed.substring(6).substringBefore('/').trim()
        if (rangePart == "*") return null
        val startStr = rangePart.substringBefore('-').trim()
        return startStr.toLongOrNull()?.takeIf { it >= 0L }
    }
}
