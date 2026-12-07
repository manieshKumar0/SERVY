package com.example.server

import com.example.network.NetworkAddressInfo
import com.example.network.NetworkUtils
import com.example.security.TlsIdentity
import com.example.security.TlsStreamChannel
import com.example.storage.ImageThumbnailer
import com.example.storage.MediaKind
import com.example.storage.VirtualStorage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.Closeable
import java.io.EOFException
import java.io.InputStream
import java.io.OutputStream
import java.io.SequenceInputStream
import java.net.InetSocketAddress
import java.net.Socket
import java.net.StandardSocketOptions
import java.net.URLDecoder
import java.net.URLEncoder
import java.nio.channels.ServerSocketChannel
import java.nio.channels.SocketChannel
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Collections
import java.util.Locale
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

data class TransferActivity(
    val id: Long,
    val action: String,
    val fileName: String,
    val bytes: Long,
    val clientIp: String,
    val timestamp: Long = System.currentTimeMillis(),
)

data class ServerConfig(
    val port: Int,
    val encrypted: Boolean,
    val passcodeEnabled: Boolean,
    val passcode: String,
    val tlsIdentity: TlsIdentity? = null,
    val startupSessionToken: String? = null,
)

class LocalHttpServer(
    private val config: ServerConfig,
    private val storage: VirtualStorage,
    private val canWriteProvider: (String) -> Boolean,
    private val mediaAudioBridge: MediaAudioBridge? = null,
    private val defaultThemeProvider: () -> String = { "system" },
    private val onActiveConnectionsChanged: (Int) -> Unit = {},
    private val onActivity: (TransferActivity) -> Unit = {},
    private val onBytesTransferred: (Long) -> Unit = {},
    private val addressesProvider: () -> List<NetworkAddressInfo> = { NetworkUtils.getLocalAddresses() },
) : Closeable {

    private var serverChannel: ServerSocketChannel? = null
    private var scope: CoroutineScope? = null
    private var acceptJob: Job? = null
    private val activeConnections = AtomicInteger(0)
    private val openClientSockets = ConcurrentHashMap.newKeySet<Socket>()
    private val validSessionTokens: MutableSet<String> = Collections.synchronizedSet(LinkedHashSet())
    private val authFailures = ConcurrentHashMap<String, AuthAttemptState>()
    private val activitySeq = AtomicInteger(0)
    private val sessionRng = SecureRandom()
    private val readAheadExecutor = Executors.newCachedThreadPool { runnable ->
        Thread(runnable, "servy-readahead").apply { isDaemon = true }
    }
    private val thumbCache: MutableMap<String, ByteArray> = Collections.synchronizedMap(
        object : LinkedHashMap<String, ByteArray>(64, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, ByteArray>?): Boolean =
                size > 64
        }
    )

    private data class AuthAttemptState(
        val failures: Int,
        val lockedUntilMs: Long,
    )

    private class ReadAheadChunk(
        val data: ByteArray,
        val len: Int,
        val eof: Boolean = false,
        val err: Throwable? = null,
    )

    companion object {
        private const val MAX_ACTIVE_CONNECTIONS = 96
        private const val MAX_KEEP_ALIVE_REQUESTS = 10_000
        private const val MAX_SESSION_TOKENS = 64
        private const val MAX_AUTH_TRACKED_IPS = 512
        private const val MAX_AUTH_FAILURES = 5
        private const val AUTH_LOCKOUT_MS = 30_000L
        private const val BUFFER_2M_SIZE = 2 * 1024 * 1024
        private const val BUFFER_1M_SIZE = 1024 * 1024
        private val bufferPool2M = ArrayBlockingQueue<ByteArray>(24)
        private val bufferPool1M = ArrayBlockingQueue<ByteArray>(16)
        private const val DASHBOARD_CSP =
            "default-src 'self'; script-src 'self' 'unsafe-inline'; style-src 'self' 'unsafe-inline'; " +
                "img-src 'self' blob: data:; media-src 'self' blob:; frame-src 'self' blob:; " +
                "connect-src 'self'; object-src 'self'; base-uri 'none'; frame-ancestors 'none'"

        private fun borrowBuffer2M(): ByteArray = bufferPool2M.poll() ?: ByteArray(BUFFER_2M_SIZE)
        private fun returnBuffer2M(buf: ByteArray) {
            if (buf.size == BUFFER_2M_SIZE) bufferPool2M.offer(buf)
        }

        private fun borrowBuffer1M(): ByteArray = bufferPool1M.poll() ?: ByteArray(BUFFER_1M_SIZE)
        private fun returnBuffer1M(buf: ByteArray) {
            if (buf.size == BUFFER_1M_SIZE) bufferPool1M.offer(buf)
        }
    }

    val actualPort: Int
        get() = serverChannel?.socket()?.localPort ?: config.port

    fun start() {
        val ssc = ServerSocketChannel.open()
        ssc.configureBlocking(true)
        runCatching { ssc.setOption(StandardSocketOptions.SO_REUSEADDR, true) }
        runCatching { ssc.setOption(StandardSocketOptions.SO_RCVBUF, 2 * 1024 * 1024) }
        ssc.bind(InetSocketAddress("0.0.0.0", config.port), 128)
        serverChannel = ssc

        val srvScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        scope = srvScope

        acceptJob = srvScope.launch {
            while (isActive && ssc.isOpen) {
                val clientChannel = try {
                    ssc.accept()
                } catch (_: Exception) {
                    break
                }
                if (activeConnections.get() >= MAX_ACTIVE_CONNECTIONS) {
                    runCatching { clientChannel.close() }
                    continue
                }
                srvScope.launch {
                    handleClient(clientChannel)
                }
            }
        }
    }

    override fun close() {
        runCatching { acceptJob?.cancel() }
        runCatching { serverChannel?.close() }
        openClientSockets.forEach { runCatching { it.close() } }
        openClientSockets.clear()
        validSessionTokens.clear()
        authFailures.clear()
        runCatching { readAheadExecutor.shutdownNow() }
        runCatching { scope?.cancel() }
        serverChannel = null
        scope = null
    }

    private fun handleClient(clientChannel: SocketChannel) {
        val rawSocket = clientChannel.socket()
        openClientSockets.add(rawSocket)
        val count = activeConnections.incrementAndGet()
        onActiveConnectionsChanged(count)
        try {
            clientChannel.configureBlocking(true)
            rawSocket.soTimeout = 15_000
            rawSocket.tcpNoDelay = true
            runCatching {
                rawSocket.sendBufferSize = 4 * 1024 * 1024
                rawSocket.receiveBufferSize = 2 * 1024 * 1024
            }

            val rawIn = rawSocket.getInputStream()
            val rawOut = BufferedOutputStream(rawSocket.getOutputStream(), 512 * 1024)
            if (config.encrypted && config.tlsIdentity != null) {
                val firstByte = rawIn.read()
                if (firstByte == -1) return
                val peeked = byteArrayOf(firstByte.toByte())
                if (firstByte == 0x16) {
                    // TLS ClientHello detected -> run SSLEngine TLS handshake on the same socket
                    val channel = TlsStreamChannel(
                        sslContext = config.tlsIdentity.sslContext,
                        rawIn = rawIn,
                        rawOut = rawOut,
                        initialBytes = peeked,
                    )
                    rawSocket.soTimeout = 45_000
                    channel.handshake()
                    serveConnection(
                        BufferedInputStream(channel.inputStream, 64 * 1024),
                        channel.outputStream,
                        rawSocket.inetAddress?.hostAddress ?: "client",
                        isTls = true,
                        socketChannel = null,
                    )
                    channel.outputStream.close()
                } else {
                    // Plain HTTP sent to HTTPS port (e.g., user typed IP:PORT without https://)
                    val consumed = SequenceInputStream(ByteArrayInputStream(peeked), rawIn)
                    redirectHttpToHttps(
                        BufferedInputStream(consumed, 8192),
                        rawOut,
                        rawSocket.localAddress?.hostAddress ?: "127.0.0.1",
                    )
                }
            } else {
                rawSocket.soTimeout = 45_000
                serveConnection(
                    BufferedInputStream(rawIn, 64 * 1024),
                    rawOut,
                    rawSocket.inetAddress?.hostAddress ?: "client",
                    isTls = false,
                    socketChannel = clientChannel,
                )
            }
        } catch (_: Exception) {
            // Connection closed or timed out
        } finally {
            openClientSockets.remove(rawSocket)
            runCatching { clientChannel.close() }
            runCatching { rawSocket.close() }
            onActiveConnectionsChanged(activeConnections.decrementAndGet().coerceAtLeast(0))
        }
    }

    private fun redirectHttpToHttps(
        input: BufferedInputStream,
        output: OutputStream,
        fallbackIp: String,
    ) {
        val requestLine = readLineCrlf(input) ?: return
        val parts = requestLine.split(' ')
        val rawTarget = parts.getOrNull(1) ?: "/"
        val target = if (rawTarget.startsWith("/") && !rawTarget.startsWith("//")) {
            rawTarget.replace("\r", "").replace("\n", "")
        } else {
            "/"
        }
        val headers = readHeaders(input)
        val rawHost = headers["host"]?.replace("\r", "")?.replace("\n", "")
        val host = if (isValidLocalHostHeader(rawHost) && !rawHost.isNullOrBlank()) {
            rawHost
        } else {
            "$fallbackIp:$actualPort"
        }
        val location = "https://$host$target"
        val resp = "HTTP/1.1 307 Temporary Redirect\r\n" +
            "Location: $location\r\n" +
            "X-Content-Type-Options: nosniff\r\n" +
            "Referrer-Policy: no-referrer\r\n" +
            "Connection: close\r\n" +
            "Content-Length: 0\r\n\r\n"
        output.write(resp.toByteArray(Charsets.US_ASCII))
        output.flush()
    }

    private fun serveConnection(
        input: BufferedInputStream,
        output: OutputStream,
        clientIp: String,
        isTls: Boolean,
        socketChannel: SocketChannel?,
    ) {
        var requests = 0
        while (requests < MAX_KEEP_ALIVE_REQUESTS) {
            requests++
            val requestLine = readLineCrlf(input) ?: break
            if (requestLine.isBlank()) continue
            val parts = requestLine.split(' ')
            if (parts.size < 2) break

            val method = parts[0].uppercase(Locale.US)
            val rawTarget = parts[1]
            val headers = readHeaders(input)
            val connectionHeader = headers["connection"]?.lowercase(Locale.US) ?: ""
            val wantClose = connectionHeader.contains("close")

            val qIdx = rawTarget.indexOf('?')
            val rawPath = if (qIdx >= 0) rawTarget.substring(0, qIdx) else rawTarget
            val queryStr = if (qIdx >= 0) rawTarget.substring(qIdx + 1) else ""
            val query = parseQuery(queryStr)

            val keepAliveAllowed = dispatch(
                method = method,
                path = rawPath,
                queryStr = queryStr,
                query = query,
                headers = headers,
                input = input,
                output = output,
                clientIp = clientIp,
                isTls = isTls,
                socketChannel = socketChannel,
            )
            output.flush()
            if (wantClose || !keepAliveAllowed) break
        }
    }

    private fun dispatch(
        method: String,
        path: String,
        queryStr: String,
        query: Map<String, String>,
        headers: Map<String, String>,
        input: BufferedInputStream,
        output: OutputStream,
        clientIp: String,
        isTls: Boolean,
        socketChannel: SocketChannel?,
    ): Boolean {
        val contentLength = headers["content-length"]?.toLongOrNull() ?: 0L

        // Reject external Host headers (DNS-rebinding mitigation)
        if (!isValidLocalHostHeader(headers["host"])) {
            drainBody(input, contentLength)
            writeJson(output, 403, MiniJson.obj("error" to "Untrusted Host header"))
            return false
        }

        // Enforce same-origin checks on all state-changing POST routes
        if (method == "POST" && !isAllowedPostOrigin(headers, isTls)) {
            drainBody(input, contentLength)
            writeJson(output, 403, MiniJson.obj("error" to "Cross-origin request blocked"))
            return false
        }

        if (method == "GET" && path == "/") {
            val bytes = WebDashboardHtml.HTML.toByteArray(Charsets.UTF_8)
            writeBytesResponse(
                output = output,
                code = 200,
                reason = "OK",
                contentType = "text/html; charset=utf-8",
                body = bytes,
                extraHeaders = mapOf("Content-Security-Policy" to DASHBOARD_CSP),
            )
            return true
        }

        if (method == "GET" && path == "/api/info") {
            val authed = isAuthenticated(headers)
            val fields = mutableListOf<Pair<String, Any?>>(
                "app" to "Servy",
                "theme" to defaultThemeProvider(),
                "encrypted" to isTls,
                "authRequired" to config.passcodeEnabled,
                "authenticated" to authed,
            )
            if (authed) {
                val ifacesJson = MiniJson.arr(
                    addressesProvider().map { addr ->
                        MiniJson.obj(
                            "ip" to addr.ip,
                            "iface" to addr.interfaceName,
                            "kind" to addr.kind.name,
                            "label" to addr.kind.label,
                        )
                    }
                )
                fields += "clientIp" to clientIp
                fields += "interfaces" to MiniJson.RawJson(ifacesJson)
            }
            writeJson(output, 200, MiniJson.obj(*fields.toTypedArray()))
            return true
        }

        if (method == "POST" && path == "/api/auth") {
            val now = System.currentTimeMillis()
            val attemptState = authFailures[clientIp]
            if (attemptState != null && attemptState.lockedUntilMs > now) {
                drainBody(input, contentLength)
                val retrySec = (((attemptState.lockedUntilMs - now) + 999L) / 1000L).coerceAtLeast(1L)
                writeJson(
                    output = output,
                    code = 429,
                    json = MiniJson.obj("error" to "Too many incorrect PIN attempts. Try again in ${retrySec}s"),
                    extraHeaders = mapOf("Retry-After" to retrySec.toString()),
                )
                return false
            }

            val body = readFixedBody(input, contentLength.coerceAtMost(4096))
            val parsedBody = runCatching {
                MiniJson.parseObject(String(body, Charsets.UTF_8))
            }.getOrDefault(emptyMap())
            val pin = parsedBody["pin"] as? String ?: ""
            val qrToken = parsedBody["token"] as? String ?: ""

            val tokenValid = !config.startupSessionToken.isNullOrEmpty() &&
                qrToken.isNotEmpty() &&
                verifyPinConstantTime(qrToken, config.startupSessionToken)
            val pinValid = config.passcodeEnabled && verifyPinConstantTime(pin, config.passcode)
            val allowNoPasscode = !config.passcodeEnabled && qrToken.isEmpty()

            return if (tokenValid || pinValid || allowNoPasscode) {
                authFailures.remove(clientIp)
                val token = generateSessionToken()
                registerSessionToken(token)
                val cookie = "servy_auth=$token; Path=/; HttpOnly; SameSite=Strict" +
                    if (isTls) "; Secure" else ""
                writeJson(
                    output,
                    200,
                    MiniJson.obj("ok" to true, "via" to if (tokenValid) "qr_token" else "pin"),
                    extraHeaders = mapOf("Set-Cookie" to cookie),
                )
                true
            } else {
                val prevFails = if (attemptState != null && attemptState.lockedUntilMs <= now && attemptState.failures >= MAX_AUTH_FAILURES) {
                    0
                } else {
                    attemptState?.failures ?: 0
                }
                val nextFails = prevFails + 1
                val lockedUntil = if (nextFails >= MAX_AUTH_FAILURES) now + AUTH_LOCKOUT_MS else 0L
                if (authFailures.size >= MAX_AUTH_TRACKED_IPS) {
                    authFailures.clear()
                }
                authFailures[clientIp] = AuthAttemptState(failures = nextFails, lockedUntilMs = lockedUntil)
                if (lockedUntil > 0L) {
                    writeJson(
                        output = output,
                        code = 429,
                        json = MiniJson.obj("error" to "Too many incorrect PIN attempts. Locked for 30s"),
                        extraHeaders = mapOf("Retry-After" to (AUTH_LOCKOUT_MS / 1000L).toString()),
                    )
                } else {
                    writeJson(output, 401, MiniJson.obj("error" to "Invalid PIN"))
                }
                true
            }
        }

        // Enforce passcode on all remaining endpoints
        if (config.passcodeEnabled && !isAuthenticated(headers)) {
            drainBody(input, contentLength)
            writeJson(output, 401, MiniJson.obj("error" to "Authentication required"))
            return false
        }

        return when {
            (method == "GET" || method == "HEAD") && path == "/api/files" -> {
                val dirPath = query["path"] ?: "/"
                val result = storage.listDirectory(dirPath)
                if (result.isSuccess) {
                    val entries = result.getOrThrow()
                    val arrJson = MiniJson.arr(
                        entries.map { entry ->
                            MiniJson.obj(
                                "name" to entry.name,
                                "path" to entry.path,
                                "isDirectory" to entry.isDirectory,
                                "size" to entry.size,
                                "lastModified" to entry.lastModified,
                                "mimeType" to entry.mimeType,
                                "mediaKind" to entry.mediaKind.name,
                                "isMountRoot" to entry.isMountRoot,
                            )
                        }
                    )
                    val json = MiniJson.obj(
                        "path" to dirPath,
                        "canWrite" to canWriteProvider(dirPath),
                        "entries" to MiniJson.RawJson(arrJson),
                    )
                    writeJson(output, 200, json)
                } else {
                    writeJson(output, 404, MiniJson.obj("error" to (result.exceptionOrNull()?.message ?: "Not found")))
                }
                true
            }

            (method == "GET" || method == "HEAD") && path == "/api/stream" -> {
                val filePath = query["path"] ?: ""
                serveFile(
                    filePath = filePath,
                    rangeHeader = headers["range"],
                    headOnly = method == "HEAD",
                    asAttachment = false,
                    output = output,
                    clientIp = clientIp,
                    socketChannel = socketChannel,
                )
            }

            (method == "GET" || method == "HEAD") && path == "/api/download" -> {
                val filePath = query["path"] ?: ""
                serveFile(
                    filePath = filePath,
                    rangeHeader = headers["range"],
                    headOnly = method == "HEAD",
                    asAttachment = true,
                    output = output,
                    clientIp = clientIp,
                    socketChannel = socketChannel,
                )
            }

            method == "GET" && path == "/api/thumb" -> {
                val filePath = query["path"] ?: ""
                serveThumbnail(filePath, output)
            }

            method == "GET" && path == "/api/render-image" -> {
                val filePath = query["path"] ?: ""
                serveRenderedImage(filePath, output)
            }

            method == "GET" && path == "/api/preview" -> {
                val filePath = query["path"] ?: ""
                serveDocumentPreview(filePath, output)
            }

            method == "GET" && path == "/api/preview-asset" -> {
                val filePath = query["path"] ?: ""
                val entry = query["entry"] ?: ""
                servePreviewAsset(filePath, entry, output)
            }

            method == "GET" && path == "/api/media-info" -> {
                val filePath = query["path"] ?: ""
                serveMediaInfo(filePath, output)
            }

            method == "GET" && path == "/api/audio-stream" -> {
                val filePath = query["path"] ?: ""
                val trackIndex = query["track"]?.toIntOrNull()
                val trackNumber = query["trackNum"]?.toLongOrNull()
                val audioOrdinal = query["ordinal"]?.toIntOrNull()
                val startSec = query["t"]?.toDoubleOrNull()?.coerceAtLeast(0.0) ?: 0.0
                serveAudioStream(filePath, trackIndex, trackNumber, audioOrdinal, startSec, output)
            }

            method == "GET" && path == "/api/video-compat" -> {
                val filePath = query["path"] ?: ""
                val startSec = query["t"]?.toDoubleOrNull()?.coerceAtLeast(0.0) ?: 0.0
                serveVideoCompat(filePath, startSec, output)
            }

            method == "GET" && path == "/api/subtitles" -> {
                val filePath = query["path"] ?: ""
                val trackNum = query["track"]?.toLongOrNull()
                val subPath = query["subPath"]
                serveSubtitles(filePath, trackNum, subPath, output)
            }

            method == "GET" && path == "/api/playback-info" -> {
                val filePath = query["path"] ?: ""
                servePlaybackInfo(filePath, query, output)
            }

            method == "GET" && path == "/api/hls/playlist.m3u8" -> {
                serveHlsPlaylist(query, output)
            }

            method == "GET" && path == "/api/hls/init.mp4" -> {
                serveHlsInit(query, output)
            }

            method == "GET" && path == "/api/hls/seg.m4s" -> {
                serveHlsSegment(query, output)
            }

            method == "GET" && path == "/api/zip" -> {
                val rawPaths = query["paths"] ?: query["path"] ?: ""
                val paths = rawPaths.split('|').filter { it.isNotBlank() }
                serveZip(paths, output, clientIp)
            }

            method == "GET" && path == "/api/speedtest" -> {
                serveSpeedTest(query, output)
            }

            method == "POST" && path == "/api/upload" -> {
                val targetDir = query["path"] ?: "/"
                val contentType = headers["content-type"].orEmpty()
                val isChunked = headers["transfer-encoding"]?.contains("chunked", ignoreCase = true) == true
                if (contentType.startsWith("multipart/form-data", ignoreCase = true)) {
                    handleMultipartUpload(targetDir, contentType, contentLength, input, output, clientIp)
                } else {
                    val rawName = query["name"]
                        ?: headers["x-file-name"]?.let { decodeUrl(it) }
                        ?: "upload_${System.currentTimeMillis()}"
                    val uploadInput: InputStream = if (isChunked) ChunkedInputStream(input) else input
                    val expectedLen = if (isChunked) -1L else contentLength
                    val res = storage.saveUploadedFile(
                        parentVirtualPath = targetDir,
                        rawFileName = rawName,
                        input = uploadInput,
                        contentLength = expectedLen,
                    )
                    if (res.isSuccess) {
                        val entry = res.getOrThrow()
                        onBytesTransferred(entry.size)
                        recordActivity("Upload", entry.name, entry.size, clientIp)
                        writeJson(output, 200, MiniJson.obj("name" to entry.name, "size" to entry.size))
                    } else {
                        if (!isChunked) drainBody(input, contentLength)
                        writeJson(output, 400, MiniJson.obj("error" to (res.exceptionOrNull()?.message ?: "Upload failed")))
                    }
                    true
                }
            }

            method == "POST" && path == "/api/mkdir" -> {
                val body = MiniJson.parseObject(String(readFixedBody(input, contentLength.coerceAtMost(8192)), Charsets.UTF_8))
                val parent = body["parent"] as? String ?: "/"
                val name = body["name"] as? String ?: ""
                val res = storage.createDirectory(parent, name)
                if (res.isSuccess) {
                    recordActivity("New Folder", res.getOrThrow().name, 0L, clientIp)
                    writeJson(output, 200, MiniJson.obj("ok" to true))
                } else {
                    writeJson(output, 400, MiniJson.obj("error" to (res.exceptionOrNull()?.message ?: "Failed")))
                }
                true
            }

            method == "POST" && (path == "/api/rename" || path == "/api/delete") -> {
                drainBody(input, contentLength)
                writeJson(output, 403, MiniJson.obj("error" to "File edits and deletes are restricted to the sharing device"))
                true
            }

            else -> {
                drainBody(input, contentLength)
                writeJson(output, 404, MiniJson.obj("error" to "Not found"))
                true
            }
        }
    }

    private fun serveFile(
        filePath: String,
        rangeHeader: String?,
        headOnly: Boolean,
        asAttachment: Boolean,
        output: OutputStream,
        clientIp: String,
        socketChannel: SocketChannel? = null,
    ): Boolean {
        val handle = storage.openStream(filePath)
        if (handle == null) {
            writeJson(output, 404, MiniJson.obj("error" to "File not found"))
            return true
        }

        handle.use { h ->
            val total = h.length
            val mime = h.mimeType
            val cleanHeaderName = sanitizeHeaderFileName(h.name)
            val encodedName = URLEncoder.encode(h.name, "UTF-8").replace("+", "%20")
            val disposition = if (asAttachment) {
                "attachment; filename=\"$cleanHeaderName\"; filename*=UTF-8''$encodedName"
            } else {
                "inline; filename=\"$cleanHeaderName\""
            }

            val parsedRange = parseByteRange(rangeHeader, total)
            if (rangeHeader != null && parsedRange == null) {
                val err = "HTTP/1.1 416 Range Not Satisfiable\r\n" +
                    "Content-Range: bytes */$total\r\n" +
                    "X-Content-Type-Options: nosniff\r\n" +
                    "Content-Length: 0\r\n\r\n"
                output.write(err.toByteArray(Charsets.US_ASCII))
                return true
            }

            val start = parsedRange?.first ?: 0L
            val end = parsedRange?.second ?: (total - 1L).coerceAtLeast(0L)
            val contentLen = if (total == 0L) 0L else (end - start + 1L)
            val statusLine = if (parsedRange != null) "HTTP/1.1 206 Partial Content" else "HTTP/1.1 200 OK"

            val sb = StringBuilder()
            sb.append(statusLine).append("\r\n")
            sb.append("Content-Type: ").append(mime).append("\r\n")
            sb.append("Accept-Ranges: bytes\r\n")
            sb.append("Content-Length: ").append(contentLen).append("\r\n")
            sb.append("Content-Disposition: ").append(disposition).append("\r\n")
            if (parsedRange != null) {
                sb.append("Content-Range: bytes ").append(start).append('-').append(end).append('/').append(total).append("\r\n")
            }
            sb.append("Cache-Control: no-cache\r\n")
            appendSecurityHeaders(sb, frameOptions = if (asAttachment) "DENY" else "SAMEORIGIN")
            sb.append("\r\n")
            output.write(sb.toString().toByteArray(Charsets.US_ASCII))

            if (!headOnly && contentLen > 0L) {
                var pos = start
                var remaining = contentLen
                var batchedBytes = 0L
                try {
                    // Path 1: Kernel zero-copy FileChannel.transferTo (sendfile) on plain HTTP sockets
                    if (socketChannel != null) {
                        val fc = runCatching { h.openFileChannel(pos) }.getOrNull()
                        if (fc != null) {
                            output.flush()
                            var zeroStalls = 0
                            try {
                                while (remaining > 0L) {
                                    val slab = minOf(remaining, 8L * 1024L * 1024L)
                                    val sent = fc.transferTo(pos, slab, socketChannel)
                                    if (sent > 0L) {
                                        pos += sent
                                        remaining -= sent
                                        batchedBytes += sent
                                        zeroStalls = 0
                                        if (batchedBytes >= 4L * 1024L * 1024L) {
                                            onBytesTransferred(batchedBytes)
                                            batchedBytes = 0L
                                        }
                                    } else {
                                        zeroStalls++
                                        if (zeroStalls >= 4) break
                                    }
                                }
                            } catch (t: Throwable) {
                                if (t is java.nio.channels.ClosedChannelException ||
                                    (t is java.io.IOException && t.message?.contains("Broken pipe", ignoreCase = true) == true)
                                ) {
                                    throw t
                                }
                            }
                        }
                    }

                    // Path 2: Pipelined async 2 MB triple-buffered read-ahead for large chunks (HTTPS or SAF fallback)
                    if (remaining >= 2L * 1024L * 1024L) {
                        val freePool = ArrayBlockingQueue<ByteArray>(3).apply {
                            repeat(3) { offer(borrowBuffer2M()) }
                        }
                        val readyQueue = ArrayBlockingQueue<ReadAheadChunk>(3)
                        val canceled = AtomicBoolean(false)
                        val stream = h.openInputStream(pos)
                        val producer = readAheadExecutor.submit {
                            var sentEof = false
                            try {
                                var left = remaining
                                while (left > 0L && !canceled.get()) {
                                    val buf = freePool.poll(200, TimeUnit.MILLISECONDS) ?: continue
                                    val target = minOf(buf.size.toLong(), left).toInt()
                                    var filled = 0
                                    while (filled < target && !canceled.get()) {
                                        val n = stream.read(buf, filled, target - filled)
                                        if (n <= 0) break
                                        filled += n
                                    }
                                    if (filled <= 0) {
                                        sentEof = true
                                        readyQueue.offer(ReadAheadChunk(buf, 0, eof = true), 500, TimeUnit.MILLISECONDS)
                                        break
                                    }
                                    left -= filled
                                    val isLast = left <= 0L
                                    var enqueued = false
                                    while (!canceled.get()) {
                                        if (readyQueue.offer(ReadAheadChunk(buf, filled, eof = isLast), 200, TimeUnit.MILLISECONDS)) {
                                            enqueued = true
                                            break
                                        }
                                    }
                                    if (enqueued && isLast) sentEof = true
                                }
                                if (!sentEof && !canceled.get()) {
                                    readyQueue.offer(ReadAheadChunk(ByteArray(0), 0, eof = true), 500, TimeUnit.MILLISECONDS)
                                }
                            } catch (t: Throwable) {
                                if (!canceled.get()) {
                                    readyQueue.offer(ReadAheadChunk(ByteArray(0), 0, eof = true, err = t), 500, TimeUnit.MILLISECONDS)
                                }
                            }
                        }
                        try {
                            while (remaining > 0L) {
                                val chunk = readyQueue.take()
                                chunk.err?.let { throw it }
                                if (chunk.len > 0) {
                                    output.write(chunk.data, 0, chunk.len)
                                    remaining -= chunk.len
                                    batchedBytes += chunk.len
                                    if (batchedBytes >= 4L * 1024L * 1024L) {
                                        onBytesTransferred(batchedBytes)
                                        batchedBytes = 0L
                                    }
                                }
                                if (chunk.data.size == BUFFER_2M_SIZE) {
                                    freePool.offer(chunk.data)
                                }
                                if (chunk.eof) break
                            }
                        } finally {
                            canceled.set(true)
                            while (true) {
                                val orphan = readyQueue.poll() ?: break
                                returnBuffer2M(orphan.data)
                            }
                            producer.cancel(true)
                            runCatching { stream.close() }
                            while (true) {
                                val unused = freePool.poll() ?: break
                                returnBuffer2M(unused)
                            }
                        }
                    } else if (remaining > 0L) {
                        val buf = borrowBuffer1M()
                        try {
                            h.openInputStream(pos).use { stream ->
                                while (remaining > 0L) {
                                    val toRead = minOf(buf.size.toLong(), remaining).toInt()
                                    val read = stream.read(buf, 0, toRead)
                                    if (read <= 0) break
                                    output.write(buf, 0, read)
                                    remaining -= read
                                    batchedBytes += read
                                    if (batchedBytes >= 2L * 1024L * 1024L) {
                                        onBytesTransferred(batchedBytes)
                                        batchedBytes = 0L
                                    }
                                }
                            }
                        } finally {
                            returnBuffer1M(buf)
                        }
                    }
                } finally {
                    if (batchedBytes > 0L) {
                        onBytesTransferred(batchedBytes)
                    }
                }
                if (start == 0L) {
                    recordActivity(
                        if (asAttachment) "Download" else "Stream",
                        h.name,
                        contentLen,
                        clientIp,
                    )
                }
            }
            return true
        }
    }

    private fun serveSpeedTest(query: Map<String, String>, output: OutputStream): Boolean {
        val mb = (query["mb"]?.toIntOrNull() ?: 8).coerceIn(1, 64)
        val totalBytes = mb.toLong() * 1024L * 1024L
        val sb = StringBuilder()
        sb.append("HTTP/1.1 200 OK\r\n")
        sb.append("Content-Type: application/octet-stream\r\n")
        sb.append("Content-Length: ").append(totalBytes).append("\r\n")
        sb.append("Cache-Control: no-store\r\n")
        appendSecurityHeaders(sb)
        sb.append("\r\n")
        output.write(sb.toString().toByteArray(Charsets.US_ASCII))
        val chunk = ByteArray(1024 * 1024)
        var left = totalBytes
        while (left > 0L) {
            val n = minOf(chunk.size.toLong(), left).toInt()
            output.write(chunk, 0, n)
            left -= n
        }
        output.flush()
        return true
    }

    private fun serveZip(paths: List<String>, output: OutputStream, clientIp: String): Boolean {
        if (paths.isEmpty()) {
            writeJson(output, 400, MiniJson.obj("error" to "No paths specified"))
            return true
        }
        val firstStat = storage.stat(paths.first())
        val baseName = if (paths.size == 1 && firstStat != null) firstStat.name else "Servy_Files"
        val safeName = sanitizeHeaderFileName(baseName).ifBlank { "Servy_Files" }
        val sb = StringBuilder()
        sb.append("HTTP/1.1 200 OK\r\n")
        sb.append("Content-Type: application/zip\r\n")
        sb.append("Content-Disposition: attachment; filename=\"").append(safeName).append(".zip\"\r\n")
        sb.append("Cache-Control: no-store\r\n")
        appendSecurityHeaders(sb)
        sb.append("Connection: close\r\n\r\n")
        output.write(sb.toString().toByteArray(Charsets.US_ASCII))
        storage.writeZipStream(paths, output)
        output.flush()
        recordActivity("Download ZIP", "$safeName.zip", 0L, clientIp)
        return false
    }

    private fun serveThumbnail(filePath: String, output: OutputStream): Boolean {
        val stat = storage.stat(filePath)
        if (stat == null || stat.isDirectory) {
            writeJson(output, 404, MiniJson.obj("error" to "Not found"))
            return true
        }
        val cacheKey = "${stat.path}|${stat.lastModified}|${stat.size}"
        val cached = thumbCache.get(cacheKey)
        if (cached != null) {
            writeBytesResponse(output, 200, "OK", "image/jpeg", cached, mapOf("Cache-Control" to "private, max-age=300"))
            return true
        }

        val generated = runCatching {
            ImageThumbnailer.createJpegThumbnail(
                openStream = {
                    val h = storage.openStream(filePath) ?: return@createJpegThumbnail null
                    val raw = h.openInputStream(0L)
                    object : InputStream() {
                        override fun read(): Int = raw.read()
                        override fun read(b: ByteArray, off: Int, len: Int): Int = raw.read(b, off, len)
                        override fun close() {
                            runCatching { raw.close() }
                            runCatching { h.close() }
                        }
                    }
                },
            )
        }.getOrNull()

        if (generated != null && generated.isNotEmpty()) {
            thumbCache[cacheKey] = generated
            writeBytesResponse(output, 200, "OK", "image/jpeg", generated, mapOf("Cache-Control" to "private, max-age=300"))
            return true
        }

        // Fallback to raw image stream ONLY for image files (never stream a multi-GB video on /api/thumb)
        if (stat.mediaKind == MediaKind.IMAGE) {
            return serveFile(
                filePath = filePath,
                rangeHeader = null,
                headOnly = false,
                asAttachment = false,
                output = output,
                clientIp = "thumb",
            )
        }
        writeJson(output, 404, MiniJson.obj("error" to "Thumbnail unavailable"))
        return true
    }

    private fun serveMediaInfo(filePath: String, output: OutputStream): Boolean {
        val stat = storage.stat(filePath)
        if (stat == null || stat.isDirectory) {
            writeJson(output, 404, MiniJson.obj("error" to "Not found"))
            return true
        }
        val info = mediaAudioBridge?.inspect(filePath)
        if (info == null) {
            writeJson(
                output,
                200,
                MiniJson.obj(
                    "durationMs" to 0L,
                    "width" to 0,
                    "height" to 0,
                    "audioTracks" to MiniJson.RawJson("[]"),
                    "subtitles" to MiniJson.RawJson("[]"),
                    "chapters" to MiniJson.RawJson("[]"),
                ),
            )
            return true
        }
        val tracksJson = MiniJson.arr(
            info.audioTracks.map { t ->
                MiniJson.obj(
                    "index" to t.index,
                    "trackNumber" to t.trackNumber,
                    "mimeType" to t.mimeType,
                    "codecLabel" to t.codecLabel,
                    "channels" to t.channels,
                    "sampleRate" to t.sampleRate,
                    "language" to t.language,
                    "name" to t.name,
                    "browserNative" to t.browserNative,
                    "serverDecodable" to t.serverDecodable,
                )
            }
        )
        val subsJson = MiniJson.arr(
            info.subtitles.map { s ->
                MiniJson.obj(
                    "id" to s.id,
                    "label" to s.label,
                    "language" to s.language,
                    "format" to s.format,
                    "isExternal" to s.isExternal,
                    "path" to s.path,
                    "trackNumber" to s.trackNumber,
                )
            }
        )
        val chaptersJson = MiniJson.arr(
            info.chapters.map { c ->
                MiniJson.obj(
                    "title" to c.title,
                    "startSeconds" to c.startSeconds,
                )
            }
        )
        writeJson(
            output,
            200,
            MiniJson.obj(
                "durationMs" to info.durationMs,
                "width" to info.width,
                "height" to info.height,
                "videoCodec" to (info.videoTrack?.codecLabel ?: ""),
                "videoMime" to (info.videoTrack?.mimeType ?: ""),
                "videoBitDepth" to (info.videoTrack?.bitDepth ?: 8),
                "containerExt" to info.containerExt,
                "audioTracks" to MiniJson.RawJson(tracksJson),
                "subtitles" to MiniJson.RawJson(subsJson),
                "chapters" to MiniJson.RawJson(chaptersJson),
            ),
        )
        return true
    }

    private fun parseBoolParam(raw: String?, default: Boolean): Boolean = when (raw?.lowercase(Locale.US)) {
        "1", "true", "yes" -> true
        "0", "false", "no" -> false
        else -> default
    }

    private fun parsePlaybackModeParam(raw: String?): PlaybackMode = when (raw?.uppercase(Locale.US)) {
        "DIRECT_PLAY", "DIRECTPLAY" -> PlaybackMode.DIRECT_PLAY
        "TRANSCODE" -> PlaybackMode.TRANSCODE
        else -> PlaybackMode.REMUX
    }

    private fun servePlaybackInfo(
        filePath: String,
        query: Map<String, String>,
        output: OutputStream,
    ): Boolean {
        val stat = storage.stat(filePath)
        if (stat == null || stat.isDirectory) {
            writeJson(output, 404, MiniJson.obj("error" to "Not found"))
            return true
        }
        val encPath = URLEncoder.encode(filePath, "UTF-8")
        val caps = ClientPlaybackCaps(
            mseSupported = parseBoolParam(query["mse"], default = true),
            nativeHlsSupported = parseBoolParam(query["hls"], default = false),
            supportsAvc = parseBoolParam(query["avc"], default = true),
            supportsHevc = parseBoolParam(query["hevc"], default = false),
            supportsHevc10 = parseBoolParam(query["hevc10"], default = false),
            supportsVp9 = parseBoolParam(query["vp9"], default = false),
            supportsAv1 = parseBoolParam(query["av1"], default = false),
            requestedAudioOrdinal = query["audioTrack"]?.toIntOrNull(),
        )
        val bridge = mediaAudioBridge
        val planned = bridge?.planPlayback(filePath, caps)
        if (planned == null) {
            writeJson(
                output,
                200,
                MiniJson.obj(
                    "mode" to "DirectPlay",
                    "reason" to "Direct Play",
                    "mimeCodec" to "",
                    "videoCodec" to "",
                    "videoMime" to "",
                    "videoBitDepth" to 8,
                    "selectedAudioOrdinal" to -1,
                    "copyAudioDirectly" to false,
                    "durationMs" to 0L,
                    "width" to 0,
                    "height" to 0,
                    "streamUrl" to "/api/stream?path=$encPath",
                    "initUrl" to "",
                    "segBaseUrl" to "",
                    "hlsUrl" to "",
                    "segStartsSec" to MiniJson.RawJson("[]"),
                    "segEndsSec" to MiniJson.RawJson("[]"),
                    "audioTracks" to MiniJson.RawJson("[]"),
                    "subtitles" to MiniJson.RawJson("[]"),
                    "chapters" to MiniJson.RawJson("[]"),
                ),
            )
            return true
        }

        val (info, plan) = planned
        val segments = if (plan.mode != PlaybackMode.DIRECT_PLAY) {
            bridge.getSegments(filePath)
        } else {
            emptyList()
        }
        val modeLabel = when (plan.mode) {
            PlaybackMode.DIRECT_PLAY -> "DirectPlay"
            PlaybackMode.REMUX -> "Remux"
            PlaybackMode.TRANSCODE -> "Transcode"
        }
        val copyInt = if (plan.copyAudioDirectly) 1 else 0
        val audioOrd = plan.selectedAudioOrdinal
        val commonParams = "path=$encPath&mode=${plan.mode.name}&audioTrack=$audioOrd&copyAudio=$copyInt"

        val tracksJson = MiniJson.arr(
            info.audioTracks.map { t ->
                val canCopy = t.mimeType.equals("audio/mp4a-latm", ignoreCase = true) && t.channels <= 2
                MiniJson.obj(
                    "index" to t.index,
                    "trackNumber" to t.trackNumber,
                    "mimeType" to t.mimeType,
                    "codecLabel" to t.codecLabel,
                    "channels" to t.channels,
                    "sampleRate" to t.sampleRate,
                    "language" to t.language,
                    "name" to t.name,
                    "browserNative" to t.browserNative,
                    "serverDecodable" to t.serverDecodable,
                    "canCopyDirectly" to canCopy,
                )
            }
        )
        val subsJson = MiniJson.arr(
            info.subtitles.map { s ->
                MiniJson.obj(
                    "id" to s.id,
                    "label" to s.label,
                    "language" to s.language,
                    "format" to s.format,
                    "isExternal" to s.isExternal,
                    "path" to s.path,
                    "trackNumber" to s.trackNumber,
                )
            }
        )
        val chaptersJson = MiniJson.arr(
            info.chapters.map { c ->
                MiniJson.obj(
                    "title" to c.title,
                    "startSeconds" to c.startSeconds,
                )
            }
        )
        val segStartsJson = MiniJson.arr(segments.map { String.format(Locale.US, "%.3f", it.startSec) })
        val segEndsJson = MiniJson.arr(segments.map { String.format(Locale.US, "%.3f", it.endSec) })

        writeJson(
            output,
            200,
            MiniJson.obj(
                "mode" to modeLabel,
                "reason" to plan.reason,
                "mimeCodec" to plan.mimeCodec,
                "videoCodec" to (info.videoTrack?.codecLabel ?: ""),
                "videoMime" to (info.videoTrack?.mimeType ?: ""),
                "videoBitDepth" to (info.videoTrack?.bitDepth ?: 8),
                "selectedAudioOrdinal" to audioOrd,
                "copyAudioDirectly" to plan.copyAudioDirectly,
                "durationMs" to info.durationMs,
                "width" to info.width,
                "height" to info.height,
                "streamUrl" to "/api/stream?path=$encPath",
                "initUrl" to "/api/hls/init.mp4?$commonParams",
                "segBaseUrl" to "/api/hls/seg.m4s?$commonParams",
                "hlsUrl" to "/api/hls/playlist.m3u8?$commonParams",
                "segStartsSec" to MiniJson.RawJson(segStartsJson),
                "segEndsSec" to MiniJson.RawJson(segEndsJson),
                "audioTracks" to MiniJson.RawJson(tracksJson),
                "subtitles" to MiniJson.RawJson(subsJson),
                "chapters" to MiniJson.RawJson(chaptersJson),
            ),
        )
        return true
    }

    private fun serveHlsPlaylist(query: Map<String, String>, output: OutputStream): Boolean {
        val filePath = query["path"] ?: ""
        val stat = storage.stat(filePath)
        val bridge = mediaAudioBridge
        if (stat == null || stat.isDirectory || bridge == null) {
            writeJson(output, 404, MiniJson.obj("error" to "Media unavailable"))
            return true
        }
        val mode = parsePlaybackModeParam(query["mode"])
        val audioOrd = query["audioTrack"]?.toIntOrNull() ?: -1
        val copyInt = if (parseBoolParam(query["copyAudio"], default = false)) 1 else 0
        val delayMs = (query["delayMs"]?.toIntOrNull() ?: 0).coerceIn(-5000, 5000)
        val segments = bridge.getSegments(filePath)
        if (segments.isEmpty()) {
            writeJson(output, 404, MiniJson.obj("error" to "No segments available"))
            return true
        }
        val encPath = URLEncoder.encode(filePath, "UTF-8")
        val commonParams = "path=$encPath&mode=${mode.name}&audioTrack=$audioOrd&copyAudio=$copyInt"
        val initUrl = "/api/hls/init.mp4?$commonParams"
        val playlist = MediaSegmentIndex.buildHlsPlaylist(
            segments = segments,
            initUrl = initUrl,
            segUrlTemplate = { seq -> "/api/hls/seg.m4s?$commonParams&delayMs=$delayMs&seq=$seq" },
        )
        writeBytesResponse(
            output,
            200,
            "OK",
            "application/vnd.apple.mpegurl; charset=utf-8",
            playlist.toByteArray(Charsets.UTF_8),
        )
        return true
    }

    private fun serveHlsInit(query: Map<String, String>, output: OutputStream): Boolean {
        val filePath = query["path"] ?: ""
        val bridge = mediaAudioBridge
        if (filePath.isBlank() || bridge == null) {
            writeJson(output, 404, MiniJson.obj("error" to "Media unavailable"))
            return true
        }
        val mode = parsePlaybackModeParam(query["mode"])
        val audioOrd = query["audioTrack"]?.toIntOrNull() ?: -1
        val copyAudio = parseBoolParam(query["copyAudio"], default = false)
        val initBytes = bridge.buildFmp4Init(filePath, mode, audioOrd, copyAudio)
        if (initBytes == null || initBytes.isEmpty()) {
            writeJson(output, 415, MiniJson.obj("error" to "Could not build init segment"))
            return true
        }
        writeBytesResponse(output, 200, "OK", "video/mp4", initBytes)
        return true
    }

    private fun serveHlsSegment(query: Map<String, String>, output: OutputStream): Boolean {
        val filePath = query["path"] ?: ""
        val bridge = mediaAudioBridge
        if (filePath.isBlank() || bridge == null) {
            writeJson(output, 404, MiniJson.obj("error" to "Media unavailable"))
            return true
        }
        val seq = (query["seq"]?.toIntOrNull() ?: 0).coerceAtLeast(0)
        val mode = parsePlaybackModeParam(query["mode"])
        val audioOrd = query["audioTrack"]?.toIntOrNull() ?: -1
        val copyAudio = parseBoolParam(query["copyAudio"], default = false)
        val delayMs = (query["delayMs"]?.toIntOrNull() ?: 0).coerceIn(-5000, 5000)
        val segBytes = bridge.buildFmp4Segment(filePath, seq, mode, audioOrd, copyAudio, delayMs)
        if (segBytes == null || segBytes.isEmpty()) {
            writeJson(output, 404, MiniJson.obj("error" to "Segment unavailable"))
            return true
        }
        writeBytesResponse(
            output,
            200,
            "OK",
            "video/mp4",
            segBytes,
            mapOf("Cache-Control" to "private, max-age=60"),
        )
        return true
    }

    private fun serveSubtitles(
        filePath: String,
        trackNumber: Long?,
        externalSubPath: String?,
        output: OutputStream,
    ): Boolean {
        val bridge = mediaAudioBridge
        if (bridge == null) {
            writeJson(output, 404, MiniJson.obj("error" to "Subtitles bridge unavailable"))
            return true
        }
        val vtt = bridge.extractSubtitlesAsVtt(filePath, trackNumber, externalSubPath)
        if (vtt == null) {
            writeJson(output, 404, MiniJson.obj("error" to "Subtitle track not found"))
            return true
        }
        writeBytesResponse(
            output,
            200,
            "OK",
            "text/vtt; charset=utf-8",
            vtt.toByteArray(Charsets.UTF_8),
        )
        return true
    }

    private fun openReadableStream(filePath: String): InputStream? {
        val h = storage.openStream(filePath) ?: return null
        val raw = h.openInputStream(0L)
        return object : InputStream() {
            override fun read(): Int = raw.read()
            override fun read(b: ByteArray, off: Int, len: Int): Int = raw.read(b, off, len)
            override fun close() {
                runCatching { raw.close() }
                runCatching { h.close() }
            }
        }
    }

    private fun serveRenderedImage(filePath: String, output: OutputStream): Boolean {
        val stat = storage.stat(filePath)
        if (stat == null || stat.isDirectory) {
            writeJson(output, 404, MiniJson.obj("error" to "Not found"))
            return true
        }
        val jpeg = runCatching {
            ImageThumbnailer.renderFullJpeg(openStream = { openReadableStream(filePath) })
        }.getOrNull()
        if (jpeg != null && jpeg.isNotEmpty()) {
            writeBytesResponse(output, 200, "OK", "image/jpeg", jpeg, mapOf("Cache-Control" to "private, max-age=120"))
            return true
        }
        return serveFile(
            filePath = filePath,
            rangeHeader = null,
            headOnly = false,
            asAttachment = false,
            output = output,
            clientIp = "render-image",
        )
    }

    private fun serveDocumentPreview(filePath: String, output: OutputStream): Boolean {
        val stat = storage.stat(filePath)
        if (stat == null || stat.isDirectory) {
            writeJson(output, 404, MiniJson.obj("error" to "Not found"))
            return true
        }
        val html = runCatching {
            DocumentPreviewer.buildPreviewHtml(
                virtualPath = filePath,
                fileName = stat.name,
                openStream = { openReadableStream(filePath) },
            )
        }.getOrNull()
        if (html == null) {
            writeJson(output, 404, MiniJson.obj("error" to "Preview unavailable"))
            return true
        }
        writeBytesResponse(
            output,
            200,
            "OK",
            "text/html; charset=utf-8",
            html.toByteArray(Charsets.UTF_8),
            extraHeaders = mapOf(
                "X-Frame-Options" to "SAMEORIGIN",
                "Content-Security-Policy" to "default-src 'self'; style-src 'unsafe-inline'; img-src 'self' data: blob:; frame-ancestors 'self'",
            ),
        )
        return true
    }

    private fun servePreviewAsset(filePath: String, entryName: String, output: OutputStream): Boolean {
        val stat = storage.stat(filePath)
        if (stat == null || stat.isDirectory) {
            writeJson(output, 404, MiniJson.obj("error" to "Not found"))
            return true
        }
        val asset = runCatching {
            DocumentPreviewer.extractArchiveAsset(entryName) { openReadableStream(filePath) }
        }.getOrNull()
        if (asset == null) {
            writeJson(output, 404, MiniJson.obj("error" to "Asset not found"))
            return true
        }
        writeBytesResponse(
            output,
            200,
            "OK",
            asset.mimeType,
            asset.bytes,
            mapOf("Cache-Control" to "private, max-age=300"),
        )
        return true
    }

    private fun serveAudioStream(
        filePath: String,
        trackIndex: Int?,
        trackNumber: Long?,
        audioOrdinal: Int?,
        startSec: Double,
        output: OutputStream,
    ): Boolean {
        val bridge = mediaAudioBridge
        if (bridge == null) {
            writeJson(output, 404, MiniJson.obj("error" to "Audio bridge unavailable"))
            return true
        }
        var headerSent = false
        var bytesSinceFlush = 0
        var firstChunkFlushed = false
        val lazyHttpOut = object : OutputStream() {
            private fun ensureHeader() {
                if (!headerSent) {
                    headerSent = true
                    val sb = StringBuilder()
                    sb.append("HTTP/1.1 200 OK\r\n")
                    sb.append("Content-Type: audio/wav\r\n")
                    sb.append("Cache-Control: no-store\r\n")
                    appendSecurityHeaders(sb)
                    sb.append("Connection: close\r\n\r\n")
                    output.write(sb.toString().toByteArray(Charsets.US_ASCII))
                }
            }

            private fun maybeAutoFlush(written: Int) {
                bytesSinceFlush += written
                val threshold = if (!firstChunkFlushed) 1024 else 8192
                if (bytesSinceFlush >= threshold) {
                    output.flush()
                    bytesSinceFlush = 0
                    firstChunkFlushed = true
                }
            }

            override fun write(b: Int) {
                ensureHeader()
                output.write(b)
                maybeAutoFlush(1)
            }

            override fun write(b: ByteArray, off: Int, len: Int) {
                if (len <= 0) return
                ensureHeader()
                output.write(b, off, len)
                maybeAutoFlush(len)
            }

            override fun flush() {
                if (headerSent) {
                    output.flush()
                    bytesSinceFlush = 0
                }
            }
        }
        val ok = bridge.streamAudioAsWav(
            virtualPath = filePath,
            trackIndex = trackIndex,
            startSeconds = startSec,
            output = lazyHttpOut,
            trackNumber = trackNumber,
            audioOrdinal = audioOrdinal,
        )
        if (headerSent) {
            runCatching { output.flush() }
        }
        if (!headerSent && !ok) {
            writeJson(output, 415, MiniJson.obj("error" to "Unsupported audio track"))
            return true
        }
        return false
    }

    private fun serveVideoCompat(
        filePath: String,
        startSec: Double,
        output: OutputStream,
    ): Boolean {
        val bridge = mediaAudioBridge
        if (bridge == null) {
            writeJson(output, 404, MiniJson.obj("error" to "Video bridge unavailable"))
            return true
        }
        var headerSent = false
        var bytesSinceFlush = 0
        val lazyHttpOut = object : OutputStream() {
            private fun ensureHeader() {
                if (!headerSent) {
                    headerSent = true
                    val sb = StringBuilder()
                    sb.append("HTTP/1.1 200 OK\r\n")
                    sb.append("Content-Type: video/webm\r\n")
                    sb.append("Cache-Control: no-store\r\n")
                    appendSecurityHeaders(sb)
                    sb.append("Connection: close\r\n\r\n")
                    output.write(sb.toString().toByteArray(Charsets.US_ASCII))
                }
            }

            override fun write(b: Int) {
                ensureHeader()
                output.write(b)
                bytesSinceFlush++
                if (bytesSinceFlush >= 16384) {
                    output.flush()
                    bytesSinceFlush = 0
                }
            }

            override fun write(b: ByteArray, off: Int, len: Int) {
                if (len <= 0) return
                ensureHeader()
                output.write(b, off, len)
                bytesSinceFlush += len
                if (bytesSinceFlush >= 16384) {
                    output.flush()
                    bytesSinceFlush = 0
                }
            }

            override fun flush() {
                if (headerSent) {
                    output.flush()
                    bytesSinceFlush = 0
                }
            }
        }
        val ok = bridge.streamCompatVideoAsWebm(filePath, startSec, lazyHttpOut)
        if (headerSent) runCatching { output.flush() }
        if (!headerSent && !ok) {
            writeJson(output, 415, MiniJson.obj("error" to "Unsupported video format"))
            return true
        }
        return false
    }

    private fun evictThumbPrefix(path: String) {
        synchronized(thumbCache) {
            val iter = thumbCache.keys.iterator()
            while (iter.hasNext()) {
                if (iter.next().startsWith("$path|")) iter.remove()
            }
        }
    }

    private class ChunkedInputStream(private val source: InputStream) : InputStream() {
        private var currentChunkRemaining = 0
        private var finished = false
        private val single = ByteArray(1)

        override fun read(): Int {
            val n = read(single, 0, 1)
            return if (n == -1) -1 else single[0].toInt() and 0xFF
        }

        override fun read(b: ByteArray, off: Int, len: Int): Int {
            if (finished || len == 0) return if (finished) -1 else 0
            if (currentChunkRemaining == 0) {
                if (!readNextChunkSize()) return -1
            }
            val toRead = minOf(len, currentChunkRemaining)
            val n = source.read(b, off, toRead)
            if (n <= 0) {
                finished = true
                return -1
            }
            currentChunkRemaining -= n
            if (currentChunkRemaining == 0) {
                // Consume trailing CRLF after chunk data
                consumeCrlf()
            }
            return n
        }

        private fun readNextChunkSize(): Boolean {
            val line = buildString {
                while (true) {
                    val ch = source.read()
                    if (ch == -1) {
                        finished = true
                        return false
                    }
                    if (ch == '\n'.code) break
                    if (ch != '\r'.code) append(ch.toChar())
                }
            }.substringBefore(';').trim()
            val size = line.toIntOrNull(16) ?: 0
            if (size <= 0) {
                // Consume optional trailer CRLF
                consumeCrlf()
                finished = true
                return false
            }
            currentChunkRemaining = size
            return true
        }

        private fun consumeCrlf() {
            val b1 = source.read()
            if (b1 == '\r'.code) source.read()
        }
    }

    private fun handleMultipartUpload(
        targetDir: String,
        contentType: String,
        contentLength: Long,
        input: BufferedInputStream,
        output: OutputStream,
        clientIp: String,
    ): Boolean {
        val boundary = contentType.split(';')
            .map { it.trim() }
            .firstOrNull { it.startsWith("boundary=", ignoreCase = true) }
            ?.substringAfter('=')
            ?.trim('"')
        if (boundary.isNullOrBlank()) {
            drainBody(input, contentLength)
            writeJson(output, 400, MiniJson.obj("error" to "Missing multipart boundary"))
            return true
        }
        val bodyBytes = readFixedBody(input, contentLength.coerceAtMost(64L * 1024 * 1024))
        val bodyStr = String(bodyBytes, Charsets.ISO_8859_1)
        val delimiter = "--$boundary"
        val partStart = bodyStr.indexOf(delimiter)
        if (partStart < 0) {
            writeJson(output, 400, MiniJson.obj("error" to "Invalid multipart payload"))
            return true
        }
        val headerEnd = bodyStr.indexOf("\r\n\r\n", partStart)
        if (headerEnd < 0) {
            writeJson(output, 400, MiniJson.obj("error" to "Malformed multipart part"))
            return true
        }
        val partHeaders = bodyStr.substring(partStart + delimiter.length, headerEnd)
        val fileNameMatch = Regex("filename=\"([^\"]+)\"").find(partHeaders)
        val fileName = fileNameMatch?.groupValues?.getOrNull(1) ?: "upload_${System.currentTimeMillis()}"
        val dataStart = headerEnd + 4
        val nextDelimiter = bodyStr.indexOf("\r\n$delimiter", dataStart)
        val dataEnd = if (nextDelimiter > dataStart) nextDelimiter else bodyBytes.size
        val fileSlice = bodyBytes.copyOfRange(dataStart, dataEnd)

        val res = storage.saveUploadedFile(
            parentVirtualPath = targetDir,
            rawFileName = fileName,
            input = ByteArrayInputStream(fileSlice),
            contentLength = fileSlice.size.toLong(),
        )
        if (res.isSuccess) {
            val entry = res.getOrThrow()
            onBytesTransferred(entry.size)
            recordActivity("Upload", entry.name, entry.size, clientIp)
            writeJson(output, 200, MiniJson.obj("name" to entry.name, "size" to entry.size))
        } else {
            writeJson(output, 400, MiniJson.obj("error" to (res.exceptionOrNull()?.message ?: "Upload failed")))
        }
        return true
    }

    private fun parseByteRange(header: String?, totalLength: Long): Pair<Long, Long>? {
        if (header == null || totalLength <= 0L) return null
        val spec = header.trim()
        if (!spec.startsWith("bytes=", ignoreCase = true)) return null
        val range = spec.substring(6).substringBefore(',').trim()
        val dash = range.indexOf('-')
        if (dash < 0) return null
        val startStr = range.substring(0, dash).trim()
        val endStr = range.substring(dash + 1).trim()
        return if (startStr.isEmpty()) {
            val suffix = endStr.toLongOrNull() ?: return null
            if (suffix <= 0L) return null
            val start = (totalLength - suffix).coerceAtLeast(0L)
            start to (totalLength - 1L)
        } else {
            val start = startStr.toLongOrNull() ?: return null
            val end = if (endStr.isEmpty()) totalLength - 1L else (endStr.toLongOrNull() ?: return null)
            if (start < 0L || start >= totalLength || end < start) return null
            start to end.coerceAtMost(totalLength - 1L)
        }
    }

    private fun verifyPinConstantTime(candidate: String, expected: String): Boolean {
        if (candidate.isEmpty() || expected.isEmpty()) return false
        val digest = MessageDigest.getInstance("SHA-256")
        val a = digest.digest(candidate.toByteArray(Charsets.UTF_8))
        digest.reset()
        val b = digest.digest(expected.toByteArray(Charsets.UTF_8))
        return MessageDigest.isEqual(a, b)
    }

    private fun registerSessionToken(token: String) {
        synchronized(validSessionTokens) {
            while (validSessionTokens.size >= MAX_SESSION_TOKENS) {
                val oldest = validSessionTokens.firstOrNull() ?: break
                validSessionTokens.remove(oldest)
            }
            validSessionTokens.add(token)
        }
    }

    private fun isAuthenticated(headers: Map<String, String>): Boolean {
        if (!config.passcodeEnabled) return true
        val cookieHeader = headers["cookie"] ?: return false
        val tokens = cookieHeader.split(';').map { it.trim() }
        val authCookie = tokens.firstOrNull { it.startsWith("servy_auth=") }
            ?.substringAfter("servy_auth=")
            ?: tokens.firstOrNull { it.startsWith("steeldrop_auth=") }
                ?.substringAfter("steeldrop_auth=")
            ?: return false
        return synchronized(validSessionTokens) { authCookie in validSessionTokens }
    }

    private fun generateSessionToken(): String {
        val bytes = ByteArray(32)
        sessionRng.nextBytes(bytes)
        return bytes.joinToString("") { "%02x".format(it) }
    }

    private fun isValidLocalHostHeader(rawHost: String?): Boolean {
        if (rawHost.isNullOrBlank()) return true
        val clean = rawHost.trim().lowercase(Locale.US)
        if (clean.contains('\r') || clean.contains('\n') || clean.contains('/') || clean.contains('@')) return false
        val hostOnly = if (clean.startsWith("[")) {
            val endBracket = clean.indexOf(']')
            if (endBracket <= 1) return false
            clean.substring(0, endBracket + 1)
        } else {
            val colonCount = clean.count { it == ':' }
            if (colonCount > 1) return false
            clean.substringBefore(':')
        }
        if (hostOnly == "localhost" || hostOnly == "127.0.0.1" || hostOnly == "[::1]") return true
        if (hostOnly.startsWith("[") && hostOnly.endsWith("]") && hostOnly.drop(1).dropLast(1).all { it in '0'..'9' || it in 'a'..'f' || it == ':' }) {
            return true
        }
        if (hostOnly.endsWith(".local") && hostOnly.length > 6 && hostOnly.none { it == ' ' || it == '@' }) {
            return true
        }
        val ipv4Parts = hostOnly.split('.')
        if (ipv4Parts.size == 4 && ipv4Parts.all { part ->
                val num = part.toIntOrNull()
                num != null && num in 0..255 && part == num.toString()
            }
        ) {
            return true
        }
        return false
    }

    private fun isAllowedPostOrigin(headers: Map<String, String>, isTls: Boolean): Boolean {
        val secFetchSite = headers["sec-fetch-site"]?.trim()?.lowercase(Locale.US)
        if (secFetchSite == "cross-site") return false

        val hostHeader = headers["host"]?.trim()?.lowercase(Locale.US)
        val rawOrigin = headers["origin"]?.trim()
        if (rawOrigin != null) {
            if (rawOrigin.equals("null", ignoreCase = true)) return false
            val originUri = runCatching { java.net.URI(rawOrigin) }.getOrNull() ?: return false
            val scheme = originUri.scheme?.lowercase(Locale.US) ?: return false
            val expectedScheme = if (isTls) "https" else "http"
            if (scheme != expectedScheme) return false
            val originHost = originUri.host?.lowercase(Locale.US) ?: return false
            val originAuthority = if (originUri.port > 0) "$originHost:${originUri.port}" else originHost
            if (!hostHeader.isNullOrBlank()) {
                val hostNoPort = hostHeader.substringBefore(':')
                return originAuthority == hostHeader || originHost == hostNoPort
            }
            return isValidLocalHostHeader(originHost)
        }
        val rawReferer = headers["referer"]?.trim()
        if (rawReferer != null) {
            val refUri = runCatching { java.net.URI(rawReferer) }.getOrNull() ?: return false
            val refHost = refUri.host?.lowercase(Locale.US) ?: return false
            if (!hostHeader.isNullOrBlank()) {
                val hostNoPort = hostHeader.substringBefore(':')
                return refHost == hostNoPort
            }
            return isValidLocalHostHeader(refHost)
        }
        return true
    }

    private fun sanitizeHeaderFileName(raw: String): String =
        buildString(raw.length) {
            for (ch in raw) {
                if (ch.code >= 32 && ch != '"' && ch != '\\' && ch != '\r' && ch != '\n') {
                    append(ch)
                }
            }
        }.ifBlank { "file" }

    private fun appendSecurityHeaders(
        sb: StringBuilder,
        frameOptions: String = "DENY",
        includeCacheStore: Boolean = false,
    ) {
        sb.append("X-Content-Type-Options: nosniff\r\n")
        sb.append("Referrer-Policy: no-referrer\r\n")
        sb.append("Cross-Origin-Resource-Policy: same-origin\r\n")
        sb.append("X-Frame-Options: ").append(frameOptions).append("\r\n")
        if (includeCacheStore) {
            sb.append("Cache-Control: no-store\r\n")
        }
    }

    private fun recordActivity(action: String, fileName: String, bytes: Long, clientIp: String) {
        onActivity(
            TransferActivity(
                id = activitySeq.incrementAndGet().toLong(),
                action = action,
                fileName = fileName,
                bytes = bytes,
                clientIp = clientIp,
            )
        )
    }

    private fun writeJson(
        output: OutputStream,
        code: Int,
        json: String,
        extraHeaders: Map<String, String> = emptyMap(),
    ) {
        val reason = when (code) {
            200 -> "OK"
            401 -> "Unauthorized"
            403 -> "Forbidden"
            404 -> "Not Found"
            429 -> "Too Many Requests"
            else -> "Bad Request"
        }
        writeBytesResponse(output, code, reason, "application/json; charset=utf-8", json.toByteArray(Charsets.UTF_8), extraHeaders)
    }

    private fun writeBytesResponse(
        output: OutputStream,
        code: Int,
        reason: String,
        contentType: String,
        body: ByteArray,
        extraHeaders: Map<String, String> = emptyMap(),
    ) {
        val sb = StringBuilder()
        sb.append("HTTP/1.1 ").append(code).append(' ').append(reason).append("\r\n")
        sb.append("Content-Type: ").append(contentType).append("\r\n")
        sb.append("Content-Length: ").append(body.size).append("\r\n")
        if (!extraHeaders.containsKey("Cache-Control")) {
            sb.append("Cache-Control: no-store\r\n")
        }
        sb.append("X-Content-Type-Options: nosniff\r\n")
        sb.append("Referrer-Policy: no-referrer\r\n")
        sb.append("Cross-Origin-Resource-Policy: same-origin\r\n")
        if (!extraHeaders.containsKey("X-Frame-Options")) {
            sb.append("X-Frame-Options: DENY\r\n")
        }
        extraHeaders.forEach { (k, v) -> sb.append(k).append(": ").append(v).append("\r\n") }
        sb.append("\r\n")
        output.write(sb.toString().toByteArray(Charsets.US_ASCII))
        output.write(body)
    }

    private fun readLineCrlf(input: InputStream): String? {
        val out = ByteArrayOutputStream(128)
        while (true) {
            val b = input.read()
            if (b == -1) {
                return if (out.size() == 0) null else out.toString(Charsets.US_ASCII.name())
            }
            if (b == '\n'.code) {
                val bytes = out.toByteArray()
                val len = if (bytes.isNotEmpty() && bytes.last() == '\r'.code.toByte()) bytes.size - 1 else bytes.size
                return String(bytes, 0, len, Charsets.US_ASCII)
            }
            out.write(b)
            if (out.size() > 16 * 1024) throw IllegalArgumentException("Header line too long")
        }
    }

    private fun readHeaders(input: InputStream): Map<String, String> {
        val headers = LinkedHashMap<String, String>()
        while (true) {
            val line = readLineCrlf(input) ?: break
            if (line.isEmpty()) break
            val colon = line.indexOf(':')
            if (colon > 0) {
                val key = line.substring(0, colon).trim().lowercase(Locale.US)
                val value = line.substring(colon + 1).trim()
                headers[key] = value
            }
        }
        return headers
    }

    private fun readFixedBody(input: InputStream, length: Long): ByteArray {
        if (length <= 0L) return ByteArray(0)
        val target = length.toInt()
        val buf = ByteArray(target)
        var offset = 0
        while (offset < target) {
            val read = input.read(buf, offset, target - offset)
            if (read <= 0) throw EOFException("Unexpected end of stream")
            offset += read
        }
        return buf
    }

    private fun drainBody(input: InputStream, length: Long) {
        if (length <= 0L) return
        val buf = ByteArray(8192)
        var remaining = length
        while (remaining > 0L) {
            val read = input.read(buf, 0, minOf(buf.size.toLong(), remaining).toInt())
            if (read <= 0) break
            remaining -= read
        }
    }

    private fun parseQuery(query: String): Map<String, String> {
        if (query.isBlank()) return emptyMap()
        val map = LinkedHashMap<String, String>()
        query.split('&').forEach { pair ->
            if (pair.isNotBlank()) {
                val eq = pair.indexOf('=')
                val k = if (eq >= 0) decodeUrl(pair.substring(0, eq)) else decodeUrl(pair)
                val v = if (eq >= 0) decodeUrl(pair.substring(eq + 1)) else ""
                map[k] = v
            }
        }
        return map
    }

    private fun decodeUrl(raw: String): String =
        runCatching { URLDecoder.decode(raw, "UTF-8") }.getOrDefault(raw)
}
