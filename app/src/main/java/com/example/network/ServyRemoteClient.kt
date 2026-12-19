package com.example.network

import com.example.server.DeviceHubRegistry
import com.example.server.MiniJson
import java.io.Closeable
import java.io.InputStream
import java.io.OutputStream
import java.net.URLEncoder
import java.util.Locale
import kotlinx.coroutines.CancellationException
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

data class RemoteServerInfo(
    val app: String,
    val encrypted: Boolean,
    val authRequired: Boolean,
    val authenticated: Boolean,
    val readOnly: Boolean,
)

data class RemoteDeviceTab(
    val id: String,
    val name: String,
    val kind: String,
    val online: Boolean,
    val readOnly: Boolean,
    val roots: List<String>,
    val writableRoots: List<String>,
)

data class RemoteFileEntry(
    val name: String,
    val path: String,
    val isDirectory: Boolean,
    val size: Long,
    val lastModified: Long,
    val mimeType: String,
    val mediaKind: String,
    val isMountRoot: Boolean = false,
)

data class RemoteFileListing(
    val path: String,
    val canWrite: Boolean,
    val totalCount: Int,
    val hasMore: Boolean,
    val entries: List<RemoteFileEntry>,
)

data class RemotePlaybackProgress(
    val deviceId: String,
    val path: String,
    val size: Long,
    val fileName: String,
    val positionSec: Double,
    val durationSec: Double,
    val updatedAtMs: Long,
) {
    val progressFraction: Float
        get() = if (durationSec > 1.0) (positionSec / durationSec).toFloat().coerceIn(0f, 1f) else 0f
}

/**
 * Stateful authenticated HTTP/HTTPS client targeting a single remote Servy peer.
 * Holds the `servy_auth` session token exclusively in volatile memory and exposes the shared
 * [okHttpClient] so Media3 ExoPlayer inherits identical TLS pinning and session cookies.
 */
class ServyRemoteClient(
    val host: String,
    val port: Int,
    val encrypted: Boolean,
    val pinnedFingerprintHex: String?,
) : Closeable {

    val scheme: String = if (encrypted) "https" else "http"
    val baseUrl: String = run {
        val h = if (host.contains(':') && !host.startsWith("[")) "[$host]" else host
        "$scheme://$h:$port"
    }

    @Volatile
    private var authCookie: String? = null

    val okHttpClient: OkHttpClient = PeerTlsVerifier.buildPeerHttpClient(
        expectedHost = host,
        expectedPort = port,
        encrypted = encrypted,
        expectedFingerprintHex = pinnedFingerprintHex,
        cookieProvider = { authCookie },
    )

    fun hasSessionCookie(): Boolean = !authCookie.isNullOrBlank()

    fun fetchInfo(): Result<RemoteServerInfo> = runCatching {
        val req = Request.Builder().url("$baseUrl/api/info").get().build()
        okHttpClient.newCall(req).execute().use { resp ->
            val body = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) {
                error(extractErrorMessage(body, "Server returned HTTP ${resp.code}"))
            }
            val obj = MiniJson.parseObject(body)
            val app = (obj["app"] as? String).orEmpty()
            if (!app.equals("Servy", ignoreCase = true)) {
                error("Target is not a Servy server")
            }
            RemoteServerInfo(
                app = app,
                encrypted = obj["encrypted"] as? Boolean ?: encrypted,
                authRequired = obj["authRequired"] as? Boolean ?: true,
                authenticated = obj["authenticated"] as? Boolean ?: false,
                readOnly = obj["readOnly"] as? Boolean ?: true,
            )
        }
    }

    fun authenticate(pin: String? = null, qrToken: String? = null): Result<Boolean> = runCatching {
        val payload = when {
            !qrToken.isNullOrBlank() -> MiniJson.obj("token" to qrToken.trim())
            !pin.isNullOrBlank() -> MiniJson.obj("pin" to pin.trim())
            else -> MiniJson.obj()
        }
        val req = Request.Builder()
            .url("$baseUrl/api/auth")
            .post(payload.toRequestBody(JSON_MEDIA_TYPE))
            .build()

        okHttpClient.newCall(req).execute().use { resp ->
            val body = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) {
                error(extractErrorMessage(body, "Authentication failed (HTTP ${resp.code})"))
            }
            val setCookies = resp.headers("Set-Cookie")
            val token = extractServyAuthToken(setCookies)
            if (!token.isNullOrBlank()) {
                authCookie = token
            }
            val obj = MiniJson.parseObject(body)
            obj["ok"] as? Boolean ?: true
        }
    }

    fun logout() {
        runCatching {
            val req = Request.Builder()
                .url("$baseUrl/api/logout")
                .post(ByteArray(0).toRequestBody(null))
                .build()
            okHttpClient.newCall(req).execute().close()
        }
        authCookie = null
    }

    fun fetchDevices(): Result<List<RemoteDeviceTab>> = runCatching {
        val req = Request.Builder().url("$baseUrl/api/devices").get().build()
        okHttpClient.newCall(req).execute().use { resp ->
            val body = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) {
                error(extractErrorMessage(body, "Failed to load devices (HTTP ${resp.code})"))
            }
            val obj = MiniJson.parseObject(body)
            val rawDevices = obj["devices"] as? List<*> ?: emptyList<Any?>()
            rawDevices.mapNotNull { item ->
                val map = item as? Map<*, *> ?: return@mapNotNull null
                val id = map["id"] as? String ?: return@mapNotNull null
                RemoteDeviceTab(
                    id = id,
                    name = (map["name"] as? String)?.ifBlank { "Device" } ?: "Device",
                    kind = (map["kind"] as? String).orEmpty(),
                    online = map["online"] as? Boolean ?: false,
                    readOnly = map["readOnly"] as? Boolean ?: true,
                    roots = (map["roots"] as? List<*>)?.mapNotNull { it as? String } ?: emptyList(),
                    writableRoots = (map["writableRoots"] as? List<*>)?.mapNotNull { it as? String } ?: emptyList(),
                )
            }
        }
    }

    fun listFiles(
        deviceId: String = DeviceHubRegistry.PHONE_DEVICE_ID,
        path: String = "/",
        kind: String = "ALL",
        query: String = "",
        offset: Int = 0,
        limit: Int = 500,
        refresh: Boolean = false,
    ): Result<RemoteFileListing> = runCatching {
        val prefix = routePrefix(deviceId)
        val url = buildString {
            append("$baseUrl$prefix/files?path=").append(urlEncode(path))
            if (kind.isNotBlank() && !kind.equals("ALL", ignoreCase = true)) {
                append("&kind=").append(urlEncode(kind))
            }
            if (query.isNotBlank()) {
                append("&q=").append(urlEncode(query.trim()))
            }
            append("&offset=").append(offset.coerceAtLeast(0))
            append("&limit=").append(limit.coerceIn(1, 2_000))
            if (refresh) append("&refresh=1")
        }
        val req = Request.Builder().url(url).get().build()
        okHttpClient.newCall(req).execute().use { resp ->
            val body = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) {
                error(extractErrorMessage(body, "Unable to open folder (HTTP ${resp.code})"))
            }
            val obj = MiniJson.parseObject(body)
            val rawEntries = obj["entries"] as? List<*> ?: emptyList<Any?>()
            val parsedEntries = rawEntries.mapNotNull { item ->
                val map = item as? Map<*, *> ?: return@mapNotNull null
                val entryName = map["name"] as? String ?: return@mapNotNull null
                val entryPath = map["path"] as? String ?: return@mapNotNull null
                RemoteFileEntry(
                    name = entryName,
                    path = entryPath,
                    isDirectory = map["isDirectory"] as? Boolean ?: false,
                    size = (map["size"] as? Number)?.toLong() ?: 0L,
                    lastModified = (map["lastModified"] as? Number)?.toLong() ?: 0L,
                    mimeType = (map["mimeType"] as? String) ?: "application/octet-stream",
                    mediaKind = (map["mediaKind"] as? String) ?: "OTHER",
                    isMountRoot = map["isMountRoot"] as? Boolean ?: false,
                )
            }
            RemoteFileListing(
                path = (obj["path"] as? String) ?: path,
                canWrite = obj["canWrite"] as? Boolean ?: false,
                totalCount = (obj["totalCount"] as? Number)?.toInt() ?: parsedEntries.size,
                hasMore = obj["hasMore"] as? Boolean ?: false,
                entries = parsedEntries,
            )
        }
    }

    fun streamUrlFor(deviceId: String, remotePath: String): String {
        val prefix = routePrefix(deviceId)
        return "$baseUrl$prefix/stream?path=${urlEncode(remotePath)}"
    }

    fun downloadFile(
        deviceId: String,
        remotePath: String,
        output: OutputStream,
        isCancelled: () -> Boolean = { false },
        isPaused: () -> Boolean = { false },
        onStatusChanged: (String?) -> Unit = {},
        onProgress: (downloadedBytes: Long, totalBytes: Long) -> Unit = { _, _ -> },
    ): Result<Long> = runCatching {
        val prefix = routePrefix(deviceId)
        val url = "$baseUrl$prefix/download?path=${urlEncode(remotePath)}"
        var downloaded = 0L
        var totalBytes = 0L
        var attempt = 0
        val buf = ByteArray(256 * 1024)
        var statusCleared = true

        fun awaitResumeOrCancel() {
            var notifiedPause = false
            while (isPaused()) {
                if (isCancelled()) throw CancellationException("Download cancelled")
                if (!notifiedPause) {
                    notifiedPause = true
                    onStatusChanged("Paused")
                    statusCleared = false
                }
                try {
                    Thread.sleep(150L)
                } catch (_: InterruptedException) {
                    if (isCancelled()) throw CancellationException("Download cancelled")
                }
            }
            if (notifiedPause) {
                onStatusChanged(null)
                statusCleared = true
            }
        }

        while (true) {
            if (isCancelled()) throw CancellationException("Download cancelled")
            awaitResumeOrCancel()

            val reqBuilder = Request.Builder().url(url).get()
            val resuming = downloaded > 0L
            if (resuming) {
                reqBuilder.header("Range", "bytes=$downloaded-")
            }

            var retryNeeded = false
            var retryError: Throwable? = null
            try {
                okHttpClient.newCall(reqBuilder.build()).execute().use { resp ->
                    if (!resp.isSuccessful) {
                        val errBody = resp.body?.string().orEmpty()
                        val msg = extractErrorMessage(errBody, "Download failed (HTTP ${resp.code})")
                        if (!TransferRetryPolicy.isRetryableHttpCode(resp.code) ||
                            attempt + 1 >= TransferRetryPolicy.DEFAULT_MAX_ATTEMPTS
                        ) {
                            throw IllegalStateException(msg)
                        }
                        retryError = IllegalStateException(msg)
                        retryNeeded = true
                    } else {
                        if (resuming) {
                            val startOffset = TransferRetryPolicy.parseContentRangeStart(resp.header("Content-Range"))
                            if (resp.code != 206 || startOffset != downloaded) {
                                error("Server ignored byte-range resume (HTTP ${resp.code}); restart download")
                            }
                        }
                        val body = resp.body ?: error("Empty download response")
                        val contentLen = body.contentLength().coerceAtLeast(0L)
                        if (totalBytes <= 0L && contentLen > 0L) {
                            totalBytes = if (resuming) downloaded + contentLen else contentLen
                        }
                        if (!statusCleared) {
                            onStatusChanged(null)
                            statusCleared = true
                        }
                        body.byteStream().use { input ->
                            while (true) {
                                if (isCancelled()) throw CancellationException("Download cancelled")
                                awaitResumeOrCancel()
                                val n = input.read(buf)
                                if (n <= 0) break
                                output.write(buf, 0, n)
                                downloaded += n
                                attempt = 0
                                onProgress(downloaded, totalBytes)
                            }
                        }
                    }
                }
                if (!retryNeeded) {
                    if (totalBytes > 0L && downloaded < totalBytes) {
                        throw java.io.EOFException("Connection dropped at $downloaded of $totalBytes bytes")
                    }
                    break
                }
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (err: Throwable) {
                if (isCancelled()) throw CancellationException("Download cancelled")
                val canRetry = (retryNeeded || TransferRetryPolicy.isRetryableException(err)) &&
                    attempt + 1 < TransferRetryPolicy.DEFAULT_MAX_ATTEMPTS
                if (!canRetry) throw err
                retryError = err
                retryNeeded = true
            }

            if (retryNeeded) {
                val delayMs = TransferRetryPolicy.backoffDelayMs(attempt)
                attempt++
                onStatusChanged("Retrying ($attempt/${TransferRetryPolicy.DEFAULT_MAX_ATTEMPTS - 1}) · Wi-Fi blip…")
                statusCleared = false
                sleepInterruptibly(delayMs, isCancelled, isPaused)
            } else if (retryError != null) {
                throw retryError
            }
        }
        output.flush()
        downloaded
    }

    fun createFolder(deviceId: String, parentPath: String, folderName: String): Result<Unit> = runCatching {
        val cleanName = folderName.trim()
        require(cleanName.isNotEmpty() && !cleanName.contains('/') && !cleanName.contains('\\')) {
            "Enter a valid folder name"
        }
        val prefix = routePrefix(deviceId)
        val payload = MiniJson.obj("parent" to parentPath, "name" to cleanName)
        val req = Request.Builder()
            .url("$baseUrl$prefix/mkdir")
            .post(payload.toRequestBody(JSON_MEDIA_TYPE))
            .build()
        okHttpClient.newCall(req).execute().use { resp ->
            val body = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) {
                error(extractErrorMessage(body, "Unable to create folder (HTTP ${resp.code})"))
            }
        }
    }

    fun uploadFile(
        deviceId: String,
        targetDirPath: String,
        fileName: String,
        totalSize: Long,
        inputStream: InputStream,
        isCancelled: () -> Boolean = { false },
        isPaused: () -> Boolean = { false },
        onStatusChanged: (String?) -> Unit = {},
        onProgress: (uploadedBytes: Long, totalBytes: Long) -> Unit = { _, _ -> },
    ): Result<String> = runCatching {
        require(totalSize >= 0L) { "Unknown upload file size" }
        val prefix = routePrefix(deviceId)
        val initPayload = MiniJson.obj(
            "path" to targetDirPath,
            "name" to fileName,
            "size" to totalSize,
            "lastModified" to System.currentTimeMillis(),
            "chunkSize" to (4 * 1024 * 1024),
        )
        val initReq = Request.Builder()
            .url("$baseUrl$prefix/upload/init")
            .post(initPayload.toRequestBody(JSON_MEDIA_TYPE))
            .build()

        var uploadId = ""
        var chunkSize = 4 * 1024 * 1024
        okHttpClient.newCall(initReq).execute().use { resp ->
            val body = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) {
                error(extractErrorMessage(body, "Upload init failed (HTTP ${resp.code})"))
            }
            val obj = MiniJson.parseObject(body)
            uploadId = (obj["uploadId"] as? String).orEmpty()
            chunkSize = ((obj["chunkSize"] as? Number)?.toInt() ?: (4 * 1024 * 1024))
                .coerceIn(64 * 1024, 8 * 1024 * 1024)
        }
        require(uploadId.isNotEmpty()) { "Missing uploadId from server" }

        fun awaitResumeOrCancel() {
            var notifiedPause = false
            while (isPaused()) {
                if (isCancelled()) throw CancellationException("Upload cancelled")
                if (!notifiedPause) {
                    notifiedPause = true
                    onStatusChanged("Paused")
                }
                try {
                    Thread.sleep(150L)
                } catch (_: InterruptedException) {
                    if (isCancelled()) throw CancellationException("Upload cancelled")
                }
            }
            if (notifiedPause) onStatusChanged(null)
        }

        try {
            val buf = ByteArray(chunkSize)
            var offset = 0L
            var chunkIndex = 0
            while (true) {
                if (isCancelled()) throw CancellationException("Upload cancelled")
                awaitResumeOrCancel()
                var filled = 0
                while (filled < buf.size) {
                    val n = inputStream.read(buf, filled, buf.size - filled)
                    if (n <= 0) break
                    filled += n
                }
                if (filled == 0 && offset > 0L) break
                val chunkBytes = if (filled == buf.size) buf else buf.copyOf(filled)
                val chunkUrl = "$baseUrl$prefix/upload/chunk?uploadId=${urlEncode(uploadId)}&index=$chunkIndex&offset=$offset"

                var attempt = 0
                while (true) {
                    if (isCancelled()) throw CancellationException("Upload cancelled")
                    awaitResumeOrCancel()
                    var retryNeeded = false
                    try {
                        val chunkReq = Request.Builder()
                            .url(chunkUrl)
                            .post(chunkBytes.toRequestBody(OCTET_MEDIA_TYPE))
                            .build()
                        okHttpClient.newCall(chunkReq).execute().use { resp ->
                            val body = resp.body?.string().orEmpty()
                            if (!resp.isSuccessful) {
                                val msg = extractErrorMessage(body, "Chunk $chunkIndex failed (HTTP ${resp.code})")
                                if (!TransferRetryPolicy.isRetryableHttpCode(resp.code) ||
                                    attempt + 1 >= TransferRetryPolicy.DEFAULT_MAX_ATTEMPTS
                                ) {
                                    throw IllegalStateException(msg)
                                }
                                retryNeeded = true
                            }
                        }
                        if (!retryNeeded) {
                            if (attempt > 0) onStatusChanged(null)
                            break
                        }
                    } catch (cancel: CancellationException) {
                        throw cancel
                    } catch (err: Throwable) {
                        if (isCancelled()) throw CancellationException("Upload cancelled")
                        val canRetry = (retryNeeded || TransferRetryPolicy.isRetryableException(err)) &&
                            attempt + 1 < TransferRetryPolicy.DEFAULT_MAX_ATTEMPTS
                        if (!canRetry) throw err
                        retryNeeded = true
                    }
                    if (retryNeeded) {
                        val delayMs = TransferRetryPolicy.backoffDelayMs(attempt)
                        attempt++
                        onStatusChanged("Retrying ($attempt/${TransferRetryPolicy.DEFAULT_MAX_ATTEMPTS - 1}) · Wi-Fi blip…")
                        sleepInterruptibly(delayMs, isCancelled, isPaused)
                    }
                }

                offset += filled
                chunkIndex++
                onProgress(offset, totalSize)
                if (filled == 0 || (totalSize > 0L && offset >= totalSize)) break
            }

            val finishPayload = MiniJson.obj("uploadId" to uploadId)
            val finishReq = Request.Builder()
                .url("$baseUrl$prefix/upload/finish")
                .post(finishPayload.toRequestBody(JSON_MEDIA_TYPE))
                .build()
            var finishAttempt = 0
            while (true) {
                if (isCancelled()) throw CancellationException("Upload cancelled")
                var retryFinish = false
                try {
                    return@runCatching okHttpClient.newCall(finishReq).execute().use { resp ->
                        val body = resp.body?.string().orEmpty()
                        if (!resp.isSuccessful) {
                            val msg = extractErrorMessage(body, "Upload finish failed (HTTP ${resp.code})")
                            if (!TransferRetryPolicy.isRetryableHttpCode(resp.code) ||
                                finishAttempt + 1 >= TransferRetryPolicy.DEFAULT_MAX_ATTEMPTS
                            ) {
                                throw IllegalStateException(msg)
                            }
                            retryFinish = true
                            ""
                        } else {
                            val obj = MiniJson.parseObject(body)
                            (obj["name"] as? String)?.ifBlank { fileName } ?: fileName
                        }
                    }
                } catch (cancel: CancellationException) {
                    throw cancel
                } catch (err: Throwable) {
                    if (isCancelled()) throw CancellationException("Upload cancelled")
                    if (!TransferRetryPolicy.isRetryableException(err) ||
                        finishAttempt + 1 >= TransferRetryPolicy.DEFAULT_MAX_ATTEMPTS
                    ) {
                        throw err
                    }
                    retryFinish = true
                }
                if (retryFinish) {
                    val delayMs = TransferRetryPolicy.backoffDelayMs(finishAttempt)
                    finishAttempt++
                    onStatusChanged("Finishing ($finishAttempt/${TransferRetryPolicy.DEFAULT_MAX_ATTEMPTS - 1})…")
                    sleepInterruptibly(delayMs, isCancelled, isPaused)
                }
            }
            @Suppress("UNREACHABLE_CODE")
            fileName
        } catch (cancel: CancellationException) {
            runCatching {
                val abortPayload = MiniJson.obj("uploadId" to uploadId)
                val abortReq = Request.Builder()
                    .url("$baseUrl$prefix/upload/abort")
                    .post(abortPayload.toRequestBody(JSON_MEDIA_TYPE))
                    .build()
                okHttpClient.newCall(abortReq).execute().close()
            }
            throw cancel
        }
    }

    private fun sleepInterruptibly(
        delayMs: Long,
        isCancelled: () -> Boolean,
        isPaused: () -> Boolean,
    ) {
        var remaining = delayMs.coerceAtLeast(50L)
        while (remaining > 0L) {
            if (isCancelled()) throw CancellationException("Transfer cancelled")
            if (!isPaused()) {
                val step = remaining.coerceAtMost(100L)
                try {
                    Thread.sleep(step)
                } catch (_: InterruptedException) {
                    if (isCancelled()) throw CancellationException("Transfer cancelled")
                }
                remaining -= step
            } else {
                try {
                    Thread.sleep(150L)
                } catch (_: InterruptedException) {
                    if (isCancelled()) throw CancellationException("Transfer cancelled")
                }
            }
        }
    }

    fun fetchPlaybackProgressList(deviceId: String? = null): Result<List<RemotePlaybackProgress>> = runCatching {
        val url = buildString {
            append("$baseUrl/api/playback-progress?limit=24")
            if (!deviceId.isNullOrBlank()) {
                append("&deviceId=").append(urlEncode(deviceId))
            }
        }
        val req = Request.Builder().url(url).get().build()
        okHttpClient.newCall(req).execute().use { resp ->
            val body = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) {
                error(extractErrorMessage(body, "Unable to load playback progress"))
            }
            val obj = MiniJson.parseObject(body)
            val rawItems = obj["items"] as? List<*> ?: emptyList<Any?>()
            rawItems.mapNotNull { parseProgressItem(it) }
        }
    }

    fun fetchPlaybackProgressForFile(
        deviceId: String,
        path: String,
        size: Long,
    ): Result<RemotePlaybackProgress?> = runCatching {
        val url = "$baseUrl/api/playback-progress?deviceId=${urlEncode(deviceId)}&path=${urlEncode(path)}&size=$size"
        val req = Request.Builder().url(url).get().build()
        okHttpClient.newCall(req).execute().use { resp ->
            val body = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) return@use null
            val obj = MiniJson.parseObject(body)
            parseProgressItem(obj["item"])
        }
    }

    fun savePlaybackProgress(
        deviceId: String,
        path: String,
        size: Long,
        fileName: String,
        positionSec: Double,
        durationSec: Double,
        explicitClear: Boolean = false,
    ): Result<Unit> = runCatching {
        val payload = MiniJson.obj(
            "deviceId" to deviceId,
            "path" to path,
            "size" to size,
            "fileName" to fileName,
            "positionSec" to positionSec,
            "durationSec" to durationSec,
            "action" to if (explicitClear) "clear" else "save",
        )
        val req = Request.Builder()
            .url("$baseUrl/api/playback-progress")
            .post(payload.toRequestBody(JSON_MEDIA_TYPE))
            .build()
        okHttpClient.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) {
                val body = resp.body?.string().orEmpty()
                error(extractErrorMessage(body, "Unable to save progress"))
            }
        }
    }

    override fun close() {
        authCookie = null
        runCatching { okHttpClient.dispatcher.executorService.shutdown() }
        runCatching { okHttpClient.connectionPool.evictAll() }
    }

    private fun routePrefix(deviceId: String): String =
        if (deviceId == DeviceHubRegistry.PHONE_DEVICE_ID || deviceId.isBlank()) {
            "/api"
        } else {
            "/api/d/${urlEncode(deviceId)}"
        }

    private fun parseProgressItem(raw: Any?): RemotePlaybackProgress? {
        val map = raw as? Map<*, *> ?: return null
        val dev = (map["deviceId"] as? String).orEmpty().ifBlank { DeviceHubRegistry.PHONE_DEVICE_ID }
        val p = map["path"] as? String ?: return null
        return RemotePlaybackProgress(
            deviceId = dev,
            path = p,
            size = (map["size"] as? Number)?.toLong() ?: 0L,
            fileName = (map["fileName"] as? String).orEmpty(),
            positionSec = (map["positionSec"] as? Number)?.toDouble() ?: 0.0,
            durationSec = (map["durationSec"] as? Number)?.toDouble() ?: 0.0,
            updatedAtMs = (map["updatedAtMs"] as? Number)?.toLong() ?: 0L,
        )
    }

    private fun extractServyAuthToken(setCookieHeaders: List<String>): String? {
        for (header in setCookieHeaders) {
            val firstSeg = header.substringBefore(';').trim()
            if (firstSeg.startsWith("servy_auth=")) {
                return firstSeg.removePrefix("servy_auth=").trim().takeIf { it.isNotEmpty() }
            }
        }
        return null
    }

    private fun extractErrorMessage(body: String, fallback: String): String {
        val msg = runCatching { MiniJson.parseObject(body)["error"] as? String }.getOrNull()
        return msg?.takeIf { it.isNotBlank() } ?: fallback
    }

    private fun urlEncode(value: String): String =
        URLEncoder.encode(value, "UTF-8").replace("+", "%20")

    companion object {
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
        private val OCTET_MEDIA_TYPE = "application/octet-stream".toMediaType()
    }
}
