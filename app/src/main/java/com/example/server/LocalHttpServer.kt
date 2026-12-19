package com.example.server

import com.example.network.InterfaceKind
import com.example.network.NetworkAddressInfo
import com.example.network.NetworkUtils
import com.example.security.PasscodeSecurity
import com.example.security.TlsIdentity
import com.example.security.TlsStreamChannel
import com.example.storage.EntryItem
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
import java.io.BufferedOutputStream
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.Closeable
import java.io.EOFException
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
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
import java.util.concurrent.Semaphore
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
    val sourceDeviceId: String = DeviceHubRegistry.PHONE_DEVICE_ID,
    val sourceDeviceName: String = "Phone",
    val clientLabel: String = "",
)

data class ServerConfig(
    val port: Int,
    val encrypted: Boolean,
    val passcodeEnabled: Boolean,
    val passcode: String = "",
    val passcodeHash: String = "",
    val passcodeSalt: String = "",
    val allowRemoteWrites: Boolean = true,
    val tlsIdentity: TlsIdentity? = null,
    val startupSessionToken: String? = null,
    val qrTokenTtlMs: Long = 5L * 60_000L,
    val singleUseQrToken: Boolean = true,
    val bandwidthCapMbps: Int = 0,
)

class LocalHttpServer(
    private val config: ServerConfig,
    private val storage: VirtualStorage,
    private val canWriteProvider: (String) -> Boolean,
    private val mediaAudioBridge: MediaAudioBridge? = null,
    private val defaultThemeProvider: () -> String = { "system" },
    private val onActiveConnectionsChanged: (Int) -> Unit = {},
    private val onActiveSessionsChanged: (Int) -> Unit = {},
    private val onQrTokenChanged: (String?) -> Unit = {},
    private val onActivity: (TransferActivity) -> Unit = {},
    private val onBytesTransferred: (Long) -> Unit = {},
    private val addressesProvider: () -> List<NetworkAddressInfo> = { NetworkUtils.getLocalAddresses() },
    private val deviceRegistry: DeviceHubRegistry = DeviceHubRegistry(),
    private val phoneStartedAtMs: Long = System.currentTimeMillis(),
    private val cacheDir: File? = null,
    private val progressPersistFile: File? = null,
    private val onBandwidthCapChanged: (Int) -> Unit = {},
    private val bandwidthLimiter: BandwidthLimiter = BandwidthLimiter(config.bandwidthCapMbps),
    private val pwaIconPngProvider: (Int) -> ByteArray? = { null },
    private val posterDir: File? = null,
    private val posterFetcher: MoviePosterFetcher = MoviePosterFetcher(posterDir),
) : Closeable {

    fun setBandwidthCapMbps(mbps: Int) {
        bandwidthLimiter.setLimitMbps(mbps)
    }

    fun getBandwidthCapMbps(): Int = bandwidthLimiter.getLimitMbps()

    private var serverChannel: ServerSocketChannel? = null
    private var scope: CoroutineScope? = null
    private var acceptJob: Job? = null
    private val activeConnections = AtomicInteger(0)
    private val connectionsPerIp = ConcurrentHashMap<String, AtomicInteger>()
    private val openClientSockets = ConcurrentHashMap.newKeySet<Socket>()
    private val validSessionTokens = LinkedHashMap<String, SessionRecord>()
    private val authFailures = ConcurrentHashMap<String, AuthAttemptState>()
    private val globalAuthLock = Any()
    private var globalAuthFailureWindowStartMs = 0L
    private var globalAuthFailures = 0
    private var globalLockedUntilMs = 0L
    private val qrTokenLock = Any()
    @Volatile
    private var currentQrToken: String? = config.startupSessionToken?.takeIf { it.isNotBlank() }
    @Volatile
    private var qrTokenCreatedAtMs: Long = if (config.startupSessionToken.isNullOrBlank()) 0L else System.currentTimeMillis()
    private val activitySeq = AtomicInteger(0)
    private val sessionRng = SecureRandom()
    private val transcodeVideoSemaphore = Semaphore(2, true)
    private val audioHlsSemaphore = Semaphore(12, true)
    private val zipSemaphore = Semaphore(3, true)
    private val previewSemaphore = Semaphore(6, true)
    private val speedTestSemaphore = Semaphore(8, true)
    internal val remoteMediaBridge by lazy { RemoteMediaBridge(cacheDir) }
    private val localMediaProbeCache = MediaProbeCache(cacheDir, scope = "local")
    private val playbackProgressStore by lazy {
        PlaybackProgressStore(progressPersistFile ?: cacheDir?.let { File(it, "servy_playback_progress.json") })
    }
    private val mediaPrewarmExecutor = Executors.newFixedThreadPool(2) { runnable ->
        Thread(runnable, "servy-media-prewarm").apply {
            priority = (Thread.MIN_PRIORITY + 1).coerceAtMost(Thread.NORM_PRIORITY)
            isDaemon = true
        }
    }
    private val prewarmedMediaKeys = ConcurrentHashMap.newKeySet<String>()
    private val readAheadExecutor = Executors.newCachedThreadPool { runnable ->
        Thread(runnable, "servy-readahead").apply { isDaemon = true }
    }
    private val diskThumbDir: File? = cacheDir?.let { File(it, "servy_thumbs") }
    private val diskThumbWriteSeq = AtomicInteger(0)
    private val diskThumbPruneRunning = AtomicBoolean(false)
    internal var thumbGenerator: (() -> InputStream?) -> ByteArray? = { open ->
        ImageThumbnailer.createJpegThumbnail(openStream = open)
    }
    private val thumbCache: MutableMap<String, ByteArray> = Collections.synchronizedMap(
        object : LinkedHashMap<String, ByteArray>(256, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, ByteArray>?): Boolean =
                size > 256
        }
    )

    private data class CachedDirListing(val entries: List<EntryItem>, val cachedAtMs: Long)

    private val dirMetaCache: MutableMap<String, CachedDirListing> = Collections.synchronizedMap(
        object : LinkedHashMap<String, CachedDirListing>(32, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, CachedDirListing>?): Boolean =
                size > 32
        }
    )

    private data class AuthAttemptState(
        val failures: Int,
        val lockedUntilMs: Long,
        val lastAttemptMs: Long,
    )

    private data class SessionRecord(
        val createdAtMs: Long,
        var lastSeenMs: Long,
        val clientIp: String,
    )

    private class ReadAheadChunk(
        val data: ByteArray,
        val len: Int,
        val eof: Boolean = false,
        val err: Throwable? = null,
    )

    companion object {
        private const val MAX_ACTIVE_CONNECTIONS = 128
        private const val MAX_CONNECTIONS_PER_IP = 40
        private const val MAX_KEEP_ALIVE_REQUESTS = 10_000
        private const val MAX_HEADERS_COUNT = 64
        private const val MAX_SESSION_TOKENS = 64
        private const val SESSION_IDLE_TIMEOUT_MS = 30L * 60_000L
        private const val SESSION_MAX_LIFETIME_MS = 4L * 60L * 60_000L
        private const val MAX_AUTH_TRACKED_IPS = 512
        private const val MAX_AUTH_FAILURES = 5
        private const val AUTH_LOCKOUT_BASE_MS = 30_000L
        private const val AUTH_GLOBAL_WINDOW_MS = 120_000L
        private const val AUTH_GLOBAL_MAX_FAILURES = 20
        private const val AUTH_GLOBAL_LOCKOUT_MS = 60_000L
        private const val BUFFER_2M_SIZE = 2 * 1024 * 1024
        private const val BUFFER_1M_SIZE = 1024 * 1024
        private const val BUFFER_512K_SIZE = 512 * 1024
        private const val BUFFER_256K_SIZE = 256 * 1024
        private const val DIR_CACHE_TTL_MS = 5_000L
        private const val MAX_DISK_THUMB_FILES = 3_500
        private const val MAX_DISK_THUMB_TOTAL_BYTES = 48L * 1024L * 1024L
        private const val MAX_SINGLE_THUMB_BYTES = 512L * 1024L
        private const val MAX_DIR_PREWARM_VIDEOS = 6
        private const val MAX_PREWARMED_KEYS = 2_048
        private val bufferPool2M = ArrayBlockingQueue<ByteArray>(32)
        private val bufferPool1M = ArrayBlockingQueue<ByteArray>(16)
        private val bufferPool512K = ArrayBlockingQueue<ByteArray>(32)
        private val bufferPool256K = ArrayBlockingQueue<ByteArray>(32)
        private const val DASHBOARD_CSP =
            "default-src 'self'; script-src 'self' 'unsafe-inline'; style-src 'self' 'unsafe-inline'; " +
                "img-src 'self' blob: data:; media-src 'self' blob:; frame-src 'self' blob:; " +
                "connect-src 'self' ws: wss:; manifest-src 'self'; worker-src 'self'; " +
                "object-src 'self'; base-uri 'none'; frame-ancestors 'none'"

        private val ACTIVE_WEB_EXTS = setOf(
            "html", "htm", "xhtml", "svg", "svgz", "xml", "xsl", "xslt", "mhtml", "mht", "js", "mjs", "swf",
        )

        private fun isActiveWebContent(fileName: String, mimeType: String): Boolean {
            val ext = fileName.substringAfterLast('.', "").lowercase(Locale.US)
            if (ext in ACTIVE_WEB_EXTS) return true
            val m = mimeType.lowercase(Locale.US)
            return m.contains("html") || m.contains("svg") || m.contains("xml") || m.contains("javascript")
        }

        private fun borrowBuffer2M(): ByteArray = bufferPool2M.poll() ?: ByteArray(BUFFER_2M_SIZE)
        private fun returnBuffer2M(buf: ByteArray) {
            if (buf.size == BUFFER_2M_SIZE) bufferPool2M.offer(buf)
        }

        private fun borrowBuffer1M(): ByteArray = bufferPool1M.poll() ?: ByteArray(BUFFER_1M_SIZE)
        private fun returnBuffer1M(buf: ByteArray) {
            if (buf.size == BUFFER_1M_SIZE) bufferPool1M.offer(buf)
        }

        internal fun pooledSocketBufferCounts(): Triple<Int, Int, Int> =
            Triple(bufferPool1M.size, bufferPool512K.size, bufferPool256K.size)

        internal class PooledBufferedInputStream(
            private val rawIn: InputStream,
            private val pool: ArrayBlockingQueue<ByteArray>,
            private val bufSize: Int,
        ) : InputStream() {
            private var buf: ByteArray? = pool.poll() ?: ByteArray(bufSize)
            private var pos = 0
            private var count = 0
            private val released = AtomicBoolean(false)

            private fun fill(): Int {
                val active = buf ?: throw IOException("Stream closed")
                pos = 0
                count = 0
                val n = rawIn.read(active, 0, active.size)
                if (n > 0) count = n
                return n
            }

            override fun read(): Int {
                if (pos >= count && fill() <= 0) return -1
                val active = buf ?: return -1
                return active[pos++].toInt() and 0xFF
            }

            override fun read(b: ByteArray, off: Int, len: Int): Int {
                if (len <= 0) return 0
                val active = buf ?: throw IOException("Stream closed")
                var avail = count - pos
                if (avail <= 0) {
                    if (len >= active.size) {
                        return rawIn.read(b, off, len)
                    }
                    if (fill() <= 0) return -1
                    avail = count - pos
                }
                val toCopy = minOf(avail, len)
                System.arraycopy(active, pos, b, off, toCopy)
                pos += toCopy
                return toCopy
            }

            override fun available(): Int = (count - pos).coerceAtLeast(0) + rawIn.available()

            fun releaseBuffer() {
                if (released.compareAndSet(false, true)) {
                    val b = buf
                    buf = null
                    pos = 0
                    count = 0
                    if (b != null && b.size == bufSize) {
                        pool.offer(b)
                    }
                }
            }

            override fun close() {
                try {
                    rawIn.close()
                } finally {
                    releaseBuffer()
                }
            }
        }

        internal class PooledBufferedOutputStream(
            private val rawOut: OutputStream,
            private val pool: ArrayBlockingQueue<ByteArray>,
            private val bufSize: Int,
        ) : OutputStream() {
            private var buf: ByteArray? = pool.poll() ?: ByteArray(bufSize)
            private var count = 0
            private val released = AtomicBoolean(false)

            private fun flushBuffer() {
                val active = buf ?: throw IOException("Stream closed")
                if (count > 0) {
                    rawOut.write(active, 0, count)
                    count = 0
                }
            }

            @Synchronized
            override fun write(b: Int) {
                val active = buf ?: throw IOException("Stream closed")
                if (count >= active.size) {
                    flushBuffer()
                }
                active[count++] = b.toByte()
            }

            @Synchronized
            override fun write(b: ByteArray, off: Int, len: Int) {
                if (len <= 0) return
                val active = buf ?: throw IOException("Stream closed")
                if (len >= active.size) {
                    flushBuffer()
                    rawOut.write(b, off, len)
                    return
                }
                if (len > active.size - count) {
                    flushBuffer()
                }
                System.arraycopy(b, off, active, count, len)
                count += len
            }

            @Synchronized
            override fun flush() {
                if (buf != null) {
                    flushBuffer()
                }
                rawOut.flush()
            }

            @Synchronized
            fun releaseBuffer() {
                if (released.compareAndSet(false, true)) {
                    val b = buf
                    buf = null
                    count = 0
                    if (b != null && b.size == bufSize) {
                        pool.offer(b)
                    }
                }
            }

            override fun close() {
                try {
                    synchronized(this) {
                        if (buf != null) {
                            runCatching { flushBuffer() }
                        }
                    }
                    runCatching { rawOut.close() }
                } finally {
                    releaseBuffer()
                }
            }
        }

        internal fun parseClientLabel(userAgent: String?): String {
            val ua = userAgent?.trim().orEmpty()
            if (ua.isEmpty()) return ""
            val os = when {
                ua.contains("Android", ignoreCase = true) -> "Android"
                ua.contains("iPhone", ignoreCase = true) -> "iPhone"
                ua.contains("iPad", ignoreCase = true) -> "iPad"
                ua.contains("Windows", ignoreCase = true) -> "Windows"
                ua.contains("CrOS", ignoreCase = true) -> "ChromeOS"
                ua.contains("Mac OS X", ignoreCase = true) || ua.contains("Macintosh", ignoreCase = true) -> "macOS"
                ua.contains("Linux", ignoreCase = true) -> "Linux"
                else -> ""
            }
            val browser = when {
                ua.contains("Edg/", ignoreCase = true) || ua.contains("EdgA/", ignoreCase = true) -> "Edge"
                ua.contains("OPR/", ignoreCase = true) || ua.contains("Opera", ignoreCase = true) -> "Opera"
                ua.contains("Firefox/", ignoreCase = true) -> "Firefox"
                ua.contains("Chrome/", ignoreCase = true) || ua.contains("CriOS/", ignoreCase = true) -> "Chrome"
                ua.contains("Safari/", ignoreCase = true) -> "Safari"
                ua.contains("curl/", ignoreCase = true) -> "curl"
                else -> ""
            }
            return when {
                os.isNotEmpty() && browser.isNotEmpty() -> "$os · $browser"
                os.isNotEmpty() -> os
                browser.isNotEmpty() -> browser
                else -> ""
            }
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

    fun rotateQrToken(): String {
        val next = com.example.security.QrCodeGenerator.generateSessionToken()
        synchronized(qrTokenLock) {
            currentQrToken = next
            qrTokenCreatedAtMs = System.currentTimeMillis()
        }
        onQrTokenChanged(next)
        return next
    }

    fun revokeAllSessions() {
        synchronized(validSessionTokens) {
            validSessionTokens.clear()
            onActiveSessionsChanged(0)
        }
        deviceRegistry.clearAuthenticatedClients()
    }

    override fun close() {
        runCatching { acceptJob?.cancel() }
        runCatching { serverChannel?.close() }
        runCatching { deviceRegistry.closeAllSessions() }
        openClientSockets.forEach { runCatching { it.close() } }
        openClientSockets.clear()
        connectionsPerIp.clear()
        synchronized(validSessionTokens) {
            validSessionTokens.clear()
        }
        onActiveSessionsChanged(0)
        synchronized(qrTokenLock) {
            currentQrToken = null
        }
        authFailures.clear()
        thumbCache.clear()
        dirMetaCache.clear()
        prewarmedMediaKeys.clear()
        runCatching { storage.clearAllUploadSessions() }
        runCatching { mediaPrewarmExecutor.shutdownNow() }
        runCatching { readAheadExecutor.shutdownNow() }
        runCatching { scope?.cancel() }
        serverChannel = null
        scope = null
    }

    private fun handleClient(clientChannel: SocketChannel) {
        val rawSocket = clientChannel.socket()
        val clientIp = rawSocket.inetAddress?.hostAddress ?: "client"
        val ipCounter = connectionsPerIp.getOrPut(clientIp) { AtomicInteger(0) }
        if (ipCounter.incrementAndGet() > MAX_CONNECTIONS_PER_IP) {
            if (ipCounter.decrementAndGet() <= 0) connectionsPerIp.remove(clientIp, ipCounter)
            runCatching { clientChannel.close() }
            runCatching { rawSocket.close() }
            return
        }
        openClientSockets.add(rawSocket)
        val count = activeConnections.incrementAndGet()
        onActiveConnectionsChanged(count)
        deviceRegistry.onClientSocketChanged(clientIp, +1)
        try {
            clientChannel.configureBlocking(true)
            rawSocket.soTimeout = 10_000
            rawSocket.tcpNoDelay = true
            runCatching {
                rawSocket.sendBufferSize = 4 * 1024 * 1024
                rawSocket.receiveBufferSize = 4 * 1024 * 1024
            }

            val rawIn = rawSocket.getInputStream()
            if (config.encrypted && config.tlsIdentity != null) {
                val firstByte = rawIn.read()
                if (firstByte == -1) return
                val peeked = byteArrayOf(firstByte.toByte())
                if (firstByte == 0x16) {
                    // TLS ClientHello detected: prefer native SSLSocket (Conscrypt/BoringSSL on Android),
                    // falling back to pooled-buffer TlsStreamChannel on older devices.
                    val nativeSsl = TlsStreamChannel.tryCreateNativeServerSocket(
                        sslContext = config.tlsIdentity.sslContext,
                        rawSocket = rawSocket,
                        peeked = peeked,
                    )
                    if (nativeSsl != null) {
                        rawSocket.soTimeout = 35_000
                        nativeSsl.startHandshake()
                        val sslOut = PooledBufferedOutputStream(nativeSsl.outputStream, bufferPool512K, BUFFER_512K_SIZE)
                        val sslIn = PooledBufferedInputStream(nativeSsl.inputStream, bufferPool512K, BUFFER_512K_SIZE)
                        val timeoutUpdater: (Int) -> Unit = { ms ->
                            runCatching { rawSocket.soTimeout = ms }
                            runCatching { nativeSsl.soTimeout = ms }
                        }
                        try {
                            serveConnection(
                                sslIn,
                                sslOut,
                                clientIp,
                                isTls = true,
                                socketChannel = null,
                                setSocketTimeoutMs = timeoutUpdater,
                            )
                        } finally {
                            runCatching { sslOut.flush() }
                            runCatching { nativeSsl.close() }
                            sslIn.releaseBuffer()
                            sslOut.releaseBuffer()
                        }
                    } else {
                        val rawOut = PooledBufferedOutputStream(rawSocket.getOutputStream(), bufferPool512K, BUFFER_512K_SIZE)
                        val channel = TlsStreamChannel(
                            sslContext = config.tlsIdentity.sslContext,
                            rawIn = rawIn,
                            rawOut = rawOut,
                            initialBytes = peeked,
                        )
                        val tlsIn = PooledBufferedInputStream(channel.inputStream, bufferPool256K, BUFFER_256K_SIZE)
                        val timeoutUpdater: (Int) -> Unit = { ms -> runCatching { rawSocket.soTimeout = ms } }
                        try {
                            rawSocket.soTimeout = 35_000
                            channel.handshake()
                            serveConnection(
                                tlsIn,
                                channel.outputStream,
                                clientIp,
                                isTls = true,
                                socketChannel = null,
                                setSocketTimeoutMs = timeoutUpdater,
                            )
                        } finally {
                            runCatching { channel.close() }
                            tlsIn.releaseBuffer()
                            rawOut.releaseBuffer()
                        }
                    }
                } else {
                    // Plain HTTP sent to HTTPS port (e.g., user typed IP:PORT without https://)
                    val rawOut = BufferedOutputStream(rawSocket.getOutputStream(), 8192)
                    val consumed = SequenceInputStream(ByteArrayInputStream(peeked), rawIn)
                    redirectHttpToHttps(
                        consumed,
                        rawOut,
                        rawSocket.localAddress?.hostAddress ?: "127.0.0.1",
                    )
                }
            } else {
                val rawOut = PooledBufferedOutputStream(rawSocket.getOutputStream(), bufferPool1M, BUFFER_1M_SIZE)
                val plainIn = PooledBufferedInputStream(rawIn, bufferPool512K, BUFFER_512K_SIZE)
                rawSocket.soTimeout = 35_000
                val timeoutUpdater: (Int) -> Unit = { ms -> runCatching { rawSocket.soTimeout = ms } }
                try {
                    serveConnection(
                        plainIn,
                        rawOut,
                        clientIp,
                        isTls = false,
                        socketChannel = clientChannel,
                        setSocketTimeoutMs = timeoutUpdater,
                    )
                } finally {
                    runCatching { rawOut.flush() }
                    plainIn.releaseBuffer()
                    rawOut.releaseBuffer()
                }
            }
        } catch (_: Exception) {
            // Connection closed or timed out
        } finally {
            openClientSockets.remove(rawSocket)
            if (ipCounter.decrementAndGet() <= 0) {
                connectionsPerIp.remove(clientIp, ipCounter)
            }
            runCatching { clientChannel.close() }
            runCatching { rawSocket.close() }
            deviceRegistry.onClientSocketChanged(clientIp, -1)
            onActiveConnectionsChanged(activeConnections.decrementAndGet().coerceAtLeast(0))
        }
    }

    private fun redirectHttpToHttps(
        input: InputStream,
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
        val host = if (isValidLocalHostHeader(rawHost)) {
            rawHost!!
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
        input: InputStream,
        output: OutputStream,
        clientIp: String,
        isTls: Boolean,
        socketChannel: SocketChannel?,
        setSocketTimeoutMs: (Int) -> Unit,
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
            val clientLabel = parseClientLabel(headers["user-agent"])
            if (clientLabel.isNotEmpty()) {
                deviceRegistry.touchClientMeta(clientIp, clientLabel)
            }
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
                clientLabel = clientLabel,
                isTls = isTls,
                socketChannel = socketChannel,
                setSocketTimeoutMs = setSocketTimeoutMs,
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
        input: InputStream,
        output: OutputStream,
        clientIp: String,
        clientLabel: String = parseClientLabel(headers["user-agent"]),
        isTls: Boolean,
        socketChannel: SocketChannel?,
        setSocketTimeoutMs: (Int) -> Unit,
    ): Boolean {
        val rawContentLength = headers["content-length"]?.trim()
        val contentLength = if (rawContentLength != null) {
            val parsed = rawContentLength.toLongOrNull()
            if (parsed == null || parsed < 0L) {
                writeJson(output, 400, MiniJson.obj("error" to "Invalid Content-Length"))
                return false
            }
            parsed
        } else {
            0L
        }

        // Reject external or mismatched Host headers (DNS-rebinding mitigation)
        if (!isValidLocalHostHeader(headers["host"])) {
            drainBody(input, contentLength)
            writeJson(output, 403, MiniJson.obj("error" to "Untrusted Host header"))
            return false
        }

        // Enforce same-origin checks on all state-changing POST and DELETE routes
        if ((method == "POST" || method == "DELETE") && !isAllowedPostOrigin(headers, isTls)) {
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

        if (method == "GET" && path == PwaAssets.MANIFEST_PATH) {
            writeBytesResponse(
                output = output,
                code = 200,
                reason = "OK",
                contentType = "application/manifest+json; charset=utf-8",
                body = PwaAssets.MANIFEST_JSON.toByteArray(Charsets.UTF_8),
                extraHeaders = mapOf("Cache-Control" to "public, max-age=3600"),
            )
            return true
        }

        if (method == "GET" && path == PwaAssets.SERVICE_WORKER_PATH) {
            writeBytesResponse(
                output = output,
                code = 200,
                reason = "OK",
                contentType = "application/javascript; charset=utf-8",
                body = PwaAssets.SERVICE_WORKER_JS.toByteArray(Charsets.UTF_8),
                extraHeaders = mapOf(
                    "Service-Worker-Allowed" to "/",
                    "Cache-Control" to "no-cache, must-revalidate",
                ),
            )
            return true
        }

        if (method == "GET" && (path == PwaAssets.ICON_SVG_PATH || path == "/favicon.ico")) {
            writeBytesResponse(
                output = output,
                code = 200,
                reason = "OK",
                contentType = "image/svg+xml",
                body = PwaAssets.ICON_SVG.toByteArray(Charsets.UTF_8),
                extraHeaders = mapOf("Cache-Control" to "public, max-age=86400"),
            )
            return true
        }

        if (method == "GET" && (path == PwaAssets.ICON_192_PATH || path == PwaAssets.ICON_512_PATH)) {
            val size = if (path == PwaAssets.ICON_512_PATH) 512 else 192
            val png = runCatching { pwaIconPngProvider(size) }.getOrNull()
            if (png != null && png.isNotEmpty()) {
                writeBytesResponse(
                    output = output,
                    code = 200,
                    reason = "OK",
                    contentType = "image/png",
                    body = png,
                    extraHeaders = mapOf("Cache-Control" to "public, max-age=86400"),
                )
            } else {
                writeBytesResponse(
                    output = output,
                    code = 200,
                    reason = "OK",
                    contentType = "image/svg+xml",
                    body = PwaAssets.ICON_SVG.toByteArray(Charsets.UTF_8),
                    extraHeaders = mapOf("Cache-Control" to "public, max-age=86400"),
                )
            }
            return true
        }

        if (method == "GET" && path == "/api/info") {
            val authed = isAuthenticated(headers, clientIp)
            val fields = mutableListOf<Pair<String, Any?>>(
                "app" to "Servy",
                "theme" to defaultThemeProvider(),
                "encrypted" to isTls,
                "authRequired" to config.passcodeEnabled,
                "authenticated" to authed,
                "readOnly" to !config.allowRemoteWrites,
            )
            if (authed) {
                val ifaces = addressesProvider()
                val ifacesJson = MiniJson.arr(
                    ifaces.map { addr ->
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
                fields += "hotspotMode" to ifaces.any { it.kind == InterfaceKind.HOTSPOT }
                fields += "zeroCopyActive" to !isTls
                fields += "bandwidthCapMbps" to bandwidthLimiter.getLimitMbps()
            }
            writeJson(output, 200, MiniJson.obj(*fields.toTypedArray()))
            return true
        }

        if (method == "POST" && path == "/api/auth") {
            val now = System.currentTimeMillis()
            val globalLockedUntil = synchronized(globalAuthLock) { globalLockedUntilMs }
            val attemptState = authFailures[clientIp]
            val effectiveLockUntil = maxOf(attemptState?.lockedUntilMs ?: 0L, globalLockedUntil)
            if (effectiveLockUntil > now) {
                drainBody(input, contentLength)
                val retrySec = (((effectiveLockUntil - now) + 999L) / 1000L).coerceAtLeast(1L)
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

            val tokenValid = if (qrToken.isNotEmpty()) {
                synchronized(qrTokenLock) {
                    val expected = currentQrToken
                    val valid = expected != null &&
                        (now - qrTokenCreatedAtMs) <= config.qrTokenTtlMs &&
                        verifyPinConstantTime(qrToken, expected)
                    if (valid && config.singleUseQrToken) {
                        currentQrToken = null
                        onQrTokenChanged(null)
                    }
                    valid
                }
            } else {
                false
            }
            val pinValid = config.passcodeEnabled && verifyConfiguredPasscode(pin)
            val allowNoPasscode = !config.passcodeEnabled && qrToken.isEmpty()

            return if (tokenValid || pinValid || allowNoPasscode) {
                authFailures.remove(clientIp)
                val token = generateSessionToken()
                registerSessionToken(token, clientIp)
                val via = if (tokenValid) "qr_token" else "pin"
                deviceRegistry.recordClientAuthenticated(clientIp, via, clientLabel)
                val cookie = "servy_auth=$token; Path=/; HttpOnly; SameSite=Strict" +
                    if (isTls) "; Secure" else ""
                writeJson(
                    output,
                    200,
                    MiniJson.obj("ok" to true, "via" to via),
                    extraHeaders = mapOf("Set-Cookie" to cookie),
                )
                true
            } else {
                val prevFails = if (attemptState != null && attemptState.lockedUntilMs <= now && attemptState.failures >= MAX_AUTH_FAILURES) {
                    attemptState.failures
                } else {
                    attemptState?.failures ?: 0
                }
                val nextFails = prevFails + 1
                val backoffMs = when {
                    nextFails >= 10 -> 5L * 60_000L
                    nextFails >= 8 -> 2L * 60_000L
                    nextFails >= MAX_AUTH_FAILURES -> AUTH_LOCKOUT_BASE_MS
                    else -> 0L
                }
                val lockedUntil = if (backoffMs > 0L) now + backoffMs else 0L
                if (authFailures.size >= MAX_AUTH_TRACKED_IPS) {
                    evictOldestAuthFailure(now)
                }
                authFailures[clientIp] = AuthAttemptState(
                    failures = nextFails,
                    lockedUntilMs = lockedUntil,
                    lastAttemptMs = now,
                )
                synchronized(globalAuthLock) {
                    if (now - globalAuthFailureWindowStartMs > AUTH_GLOBAL_WINDOW_MS) {
                        globalAuthFailureWindowStartMs = now
                        globalAuthFailures = 0
                    }
                    globalAuthFailures++
                    if (globalAuthFailures >= AUTH_GLOBAL_MAX_FAILURES) {
                        globalLockedUntilMs = now + AUTH_GLOBAL_LOCKOUT_MS
                        globalAuthFailures = 0
                    }
                }
                if (lockedUntil > 0L) {
                    val lockSec = (backoffMs / 1000L).coerceAtLeast(1L)
                    writeJson(
                        output = output,
                        code = 429,
                        json = MiniJson.obj("error" to "Too many incorrect PIN attempts. Locked for ${lockSec}s"),
                        extraHeaders = mapOf("Retry-After" to lockSec.toString()),
                    )
                } else {
                    writeJson(output, 401, MiniJson.obj("error" to "Invalid PIN or expired QR token"))
                }
                true
            }
        }

        if (method == "POST" && path == "/api/logout") {
            drainBody(input, contentLength)
            revokeCookieFromHeaders(headers)
            val expiredCookie = "servy_auth=; Path=/; Max-Age=0; HttpOnly; SameSite=Strict" +
                if (isTls) "; Secure" else ""
            writeJson(
                output,
                200,
                MiniJson.obj("ok" to true),
                extraHeaders = mapOf("Set-Cookie" to expiredCookie),
            )
            return true
        }

        // Enforce authentication on all remaining endpoints
        if (config.passcodeEnabled && !isAuthenticated(headers, clientIp)) {
            drainBody(input, contentLength)
            writeJson(output, 401, MiniJson.obj("error" to "Authentication required"))
            return false
        }

        return when {
            method == "POST" && path == "/api/transfer-settings" -> {
                if (contentLength < 0L || contentLength > 4096L) {
                    drainBody(input, contentLength.coerceAtMost(65536L))
                    writeJson(output, 400, MiniJson.obj("error" to "Invalid request body size"))
                    return contentLength in 0L..65536L
                }
                val bodyBytes = readFixedBody(input, contentLength)
                val parsed = runCatching {
                    MiniJson.parseObject(String(bodyBytes, Charsets.UTF_8))
                }.getOrNull()
                if (parsed == null) {
                    writeJson(output, 400, MiniJson.obj("error" to "Invalid JSON body"))
                    return true
                }
                val rawCap = parsed["bandwidthCapMbps"]
                val capMbps = when (rawCap) {
                    is Int -> rawCap
                    is Long -> if (rawCap in 0L..BandwidthLimiter.MAX_LIMIT_MBPS.toLong()) rawCap.toInt() else null
                    is Double -> {
                        if (rawCap.isFinite() && rawCap % 1.0 == 0.0 &&
                            rawCap >= 0.0 && rawCap <= BandwidthLimiter.MAX_LIMIT_MBPS.toDouble()
                        ) {
                            rawCap.toInt()
                        } else {
                            null
                        }
                    }
                    else -> null
                }
                if (capMbps == null || capMbps !in 0..BandwidthLimiter.MAX_LIMIT_MBPS) {
                    writeJson(
                        output,
                        400,
                        MiniJson.obj("error" to "bandwidthCapMbps must be an integer between 0 and ${BandwidthLimiter.MAX_LIMIT_MBPS}"),
                    )
                    return true
                }
                bandwidthLimiter.setLimitMbps(capMbps)
                onBandwidthCapChanged(capMbps)
                writeJson(
                    output,
                    200,
                    MiniJson.obj(
                        "ok" to true,
                        "bandwidthCapMbps" to capMbps,
                        "zeroCopyActive" to !isTls,
                    ),
                )
                true
            }

            (method == "GET" || method == "HEAD") && path == "/api/files" -> {
                val dirPath = query["path"] ?: "/"
                val forceRefresh = query["refresh"] == "1"
                val kindFilter = query["kind"]?.trim().orEmpty()
                val searchQ = query["q"]?.trim().orEmpty()
                val offset = (query["offset"]?.toIntOrNull() ?: 0).coerceAtLeast(0)
                val limit = query["limit"]?.toIntOrNull()?.coerceIn(1, 2_000)

                val cached = if (!forceRefresh) getCachedLocalDir(dirPath) else null
                val entries: List<EntryItem>? = if (cached != null) {
                    cached
                } else {
                    val res = storage.listDirectory(dirPath)
                    if (res.isSuccess) {
                        res.getOrThrow().also { list -> putCachedLocalDir(dirPath, list) }
                    } else {
                        writeJson(output, 404, MiniJson.obj("error" to (res.exceptionOrNull()?.message ?: "Not found")))
                        null
                    }
                }
                if (entries != null) {
                    val filtered = entries.filter { entry ->
                        val kindOk = kindFilter.isEmpty() ||
                            kindFilter.equals("ALL", ignoreCase = true) ||
                            entry.isDirectory ||
                            entry.mediaKind.name.equals(kindFilter, ignoreCase = true)
                        val qOk = searchQ.isEmpty() || entry.name.contains(searchQ, ignoreCase = true)
                        kindOk && qOk
                    }
                    val totalCount = filtered.size
                    val safeOffset = if (limit != null) offset.coerceAtMost(totalCount) else 0
                    val endIdx = if (limit != null) minOf(totalCount, safeOffset + limit) else totalCount
                    val page = if (safeOffset == 0 && endIdx == totalCount) filtered else filtered.subList(safeOffset, endIdx)
                    val arrJson = MiniJson.arr(
                        page.map { entry ->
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
                        "canWrite" to (config.allowRemoteWrites && canWriteProvider(dirPath)),
                        "totalCount" to totalCount,
                        "offset" to safeOffset,
                        "limit" to (limit ?: totalCount),
                        "hasMore" to (endIdx < totalCount),
                        "entries" to MiniJson.RawJson(arrJson),
                    )
                    writeJson(output, 200, json)
                    scheduleVideoPrewarm(page)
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
                    clientLabel = clientLabel,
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
                    clientLabel = clientLabel,
                    socketChannel = socketChannel,
                    overrideFileName = query["name"],
                )
            }

            method == "GET" && path == "/api/thumb" -> {
                val filePath = query["path"] ?: ""
                withPermit(previewSemaphore, 1_500L, output) {
                    serveThumbnail(filePath, output, headers["if-none-match"])
                }
            }

            method == "GET" && path == "/api/poster" -> {
                val filePath = query["path"] ?: ""
                val nameHint = query["name"] ?: ""
                val forceRefresh = query["force"] == "1"
                servePoster(filePath, nameHint, forceRefresh, output, headers["if-none-match"])
            }

            method == "GET" && path == "/api/render-image" -> {
                val filePath = query["path"] ?: ""
                withPermit(previewSemaphore, 3_000L, output) {
                    serveRenderedImage(filePath, output)
                }
            }

            method == "GET" && path == "/api/preview" -> {
                val filePath = query["path"] ?: ""
                withPermit(previewSemaphore, 3_000L, output) {
                    serveDocumentPreview(filePath, output)
                }
            }

            method == "GET" && path == "/api/preview-asset" -> {
                val filePath = query["path"] ?: ""
                val entry = query["entry"] ?: ""
                withPermit(previewSemaphore, 3_000L, output) {
                    servePreviewAsset(filePath, entry, output)
                }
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
                withPermit(audioHlsSemaphore, 3_000L, output) {
                    serveAudioStream(filePath, trackIndex, trackNumber, audioOrdinal, startSec, output, clientIp, clientLabel)
                }
            }

            method == "GET" && path == "/api/video-compat" -> {
                val filePath = query["path"] ?: ""
                val startSec = query["t"]?.toDoubleOrNull()?.coerceAtLeast(0.0) ?: 0.0
                withPermit(transcodeVideoSemaphore, 3_000L, output) {
                    serveVideoCompat(filePath, startSec, output, clientIp, clientLabel)
                }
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
                withPermit(audioHlsSemaphore, 3_000L, output) {
                    serveHlsInit(query, output)
                }
            }

            method == "GET" && path == "/api/hls/seg.m4s" -> {
                withPermit(audioHlsSemaphore, 4_000L, output) {
                    serveHlsSegment(query, output, clientIp, clientLabel)
                }
            }

            method == "GET" && path == "/api/zip" -> {
                val rawPaths = query["paths"] ?: query["path"] ?: ""
                val paths = rawPaths.split('|').filter { it.isNotBlank() }.take(500)
                withPermit(zipSemaphore, 3_000L, output) {
                    serveZip(paths, output, clientIp, clientLabel, overrideFileName = query["name"])
                }
            }

            method == "POST" && path == "/api/zip" -> {
                val (paths, overrideName) = readZipPostParams(
                    input = input,
                    contentLength = contentLength,
                    contentType = headers["content-type"],
                    fallbackName = query["name"],
                )
                withPermit(zipSemaphore, 3_000L, output) {
                    serveZip(paths, output, clientIp, clientLabel, overrideFileName = overrideName)
                }
            }

            method == "GET" && path == "/api/speedtest" -> {
                withPermit(speedTestSemaphore, 3_000L, output) {
                    serveSpeedTest(query, output)
                }
            }

            method == "POST" && path == "/api/upload/init" -> {
                val bodyBytes = readFixedBody(input, contentLength.coerceAtMost(8192))
                if (contentLength > 8192) drainBody(input, contentLength - 8192)
                val body = runCatching {
                    MiniJson.parseObject(String(bodyBytes, Charsets.UTF_8))
                }.getOrDefault(emptyMap())
                val targetDir = body["path"] as? String ?: query["path"] ?: "/"
                if (!config.allowRemoteWrites || !canWriteProvider(targetDir)) {
                    val msg = if (!config.allowRemoteWrites) {
                        "Uploads are disabled (Read-Only mode is active)"
                    } else {
                        "This location is read-only"
                    }
                    writeJson(output, 403, MiniJson.obj("error" to msg))
                    return true
                }
                val fileName = body["name"] as? String ?: "upload_${System.currentTimeMillis()}"
                val totalSize = (body["size"] as? Number)?.toLong() ?: -1L
                val lastModified = (body["lastModified"] as? Number)?.toLong() ?: 0L
                val reqChunkSize = (body["chunkSize"] as? Number)?.toInt() ?: (8 * 1024 * 1024)
                val res = storage.initChunkedUpload(
                    parentVirtualPath = targetDir,
                    rawFileName = fileName,
                    totalSize = totalSize,
                    lastModified = lastModified,
                    requestedChunkSize = reqChunkSize,
                )
                if (res.isSuccess) {
                    val info = res.getOrThrow()
                    val chunksJson = "[${info.uploadedChunks.joinToString(",")}]"
                    writeJson(
                        output,
                        200,
                        MiniJson.obj(
                            "uploadId" to info.uploadId,
                            "chunkSize" to info.chunkSize,
                            "totalChunks" to info.totalChunks,
                            "uploadedChunks" to MiniJson.RawJson(chunksJson),
                            "resumed" to info.resumed,
                            "directDisk" to info.directDisk,
                        ),
                    )
                } else {
                    writeJson(output, 400, MiniJson.obj("error" to (res.exceptionOrNull()?.message ?: "Upload init failed")))
                }
                true
            }

            method == "POST" && path == "/api/upload/chunk" -> {
                val isChunked = headers["transfer-encoding"]?.contains("chunked", ignoreCase = true) == true
                if (!config.allowRemoteWrites) {
                    if (!isChunked && contentLength <= 65536L) drainBody(input, contentLength)
                    writeJson(output, 403, MiniJson.obj("error" to "Uploads are disabled (Read-Only mode is active)"))
                    return !isChunked && contentLength <= 65536L
                }
                val uploadId = query["uploadId"]?.trim().orEmpty()
                val chunkIndex = query["index"]?.toIntOrNull() ?: -1
                val offset = query["offset"]?.toLongOrNull() ?: -1L
                if (uploadId.isEmpty() || chunkIndex < 0 || offset < 0L || isChunked) {
                    if (!isChunked && contentLength <= 65536L) drainBody(input, contentLength)
                    writeJson(output, 400, MiniJson.obj("error" to "Invalid chunk upload parameters"))
                    return !isChunked && contentLength <= 65536L
                }
                setSocketTimeoutMs(60_000)
                var unreportedBytes = 0L
                val throttledChunkInput = ThrottledInputStream(input, bandwidthLimiter)
                try {
                    val res = storage.writeUploadChunk(
                        uploadId = uploadId,
                        chunkIndex = chunkIndex,
                        expectedOffset = offset,
                        input = throttledChunkInput,
                        contentLength = contentLength,
                        onDeltaBytes = { delta ->
                            unreportedBytes += delta
                            if (unreportedBytes >= 4L * 1024L * 1024L) {
                                onBytesTransferred(unreportedBytes)
                                unreportedBytes = 0L
                            }
                        },
                    )
                    if (unreportedBytes > 0L) {
                        onBytesTransferred(unreportedBytes)
                    }
                    if (res.isSuccess) {
                        val wr = res.getOrThrow()
                        writeJson(
                            output,
                            200,
                            MiniJson.obj(
                                "ok" to true,
                                "index" to wr.index,
                                "receivedChunks" to wr.totalReceivedChunks,
                            ),
                        )
                        true
                    } else {
                        val err = res.exceptionOrNull()
                        val code = if (err is NoSuchElementException) 404 else 400
                        writeJson(output, code, MiniJson.obj("error" to (err?.message ?: "Chunk upload failed")))
                        false
                    }
                } finally {
                    setSocketTimeoutMs(35_000)
                }
            }

            method == "POST" && path == "/api/upload/finish" -> {
                val bodyBytes = readFixedBody(input, contentLength.coerceAtMost(8192))
                if (contentLength > 8192) drainBody(input, contentLength - 8192)
                val body = runCatching {
                    MiniJson.parseObject(String(bodyBytes, Charsets.UTF_8))
                }.getOrDefault(emptyMap())
                val uploadId = (body["uploadId"] as? String)?.trim().orEmpty()
                if (!config.allowRemoteWrites) {
                    writeJson(output, 403, MiniJson.obj("error" to "Uploads are disabled (Read-Only mode is active)"))
                    return true
                }
                setSocketTimeoutMs(60_000)
                try {
                    val res = storage.finishChunkedUpload(uploadId)
                    if (res.isSuccess) {
                        val entry = res.getOrThrow()
                        invalidateDirCache()
                        recordActivity("Upload", entry.name, entry.size, clientIp, DeviceHubRegistry.PHONE_DEVICE_ID, clientLabel)
                        writeJson(output, 200, MiniJson.obj("name" to entry.name, "size" to entry.size, "path" to entry.path))
                    } else {
                        val err = res.exceptionOrNull()
                        val code = when (err) {
                            is NoSuchElementException -> 404
                            is IllegalStateException -> 409
                            else -> 400
                        }
                        writeJson(output, code, MiniJson.obj("error" to (err?.message ?: "Upload finish failed")))
                    }
                } finally {
                    setSocketTimeoutMs(35_000)
                }
                true
            }

            method == "POST" && path == "/api/upload/abort" -> {
                val bodyBytes = readFixedBody(input, contentLength.coerceAtMost(8192))
                if (contentLength > 8192) drainBody(input, contentLength - 8192)
                val body = runCatching {
                    MiniJson.parseObject(String(bodyBytes, Charsets.UTF_8))
                }.getOrDefault(emptyMap())
                val uploadId = (body["uploadId"] as? String)?.trim().orEmpty()
                if (uploadId.isNotEmpty()) {
                    storage.abortChunkedUpload(uploadId)
                }
                writeJson(output, 200, MiniJson.obj("ok" to true))
                true
            }

            method == "POST" && path == "/api/upload" -> {
                val targetDir = query["path"] ?: "/"
                val isChunked = headers["transfer-encoding"]?.contains("chunked", ignoreCase = true) == true
                if (!config.allowRemoteWrites || !canWriteProvider(targetDir)) {
                    if (!isChunked) drainBody(input, contentLength)
                    val msg = if (!config.allowRemoteWrites) {
                        "Uploads are disabled (Read-Only mode is active)"
                    } else {
                        "This location is read-only"
                    }
                    writeJson(output, 403, MiniJson.obj("error" to msg))
                    return !isChunked
                }
                val contentType = headers["content-type"].orEmpty()
                setSocketTimeoutMs(60_000)
                try {
                    if (contentType.startsWith("multipart/form-data", ignoreCase = true)) {
                        handleMultipartUpload(targetDir, contentType, contentLength, isChunked, input, output, clientIp, clientLabel)
                    } else {
                        val rawName = query["name"]
                            ?: headers["x-file-name"]?.let { decodeUrl(it) }
                            ?: "upload_${System.currentTimeMillis()}"
                        val uploadInput: InputStream = ThrottledInputStream(
                            if (isChunked) ChunkedInputStream(input) else input,
                            bandwidthLimiter,
                        )
                        val expectedLen = if (isChunked) -1L else contentLength
                        val res = storage.saveUploadedFile(
                            parentVirtualPath = targetDir,
                            rawFileName = rawName,
                            input = uploadInput,
                            contentLength = expectedLen,
                        )
                        if (res.isSuccess) {
                            val entry = res.getOrThrow()
                            invalidateDirCache()
                            onBytesTransferred(entry.size)
                            recordActivity("Upload", entry.name, entry.size, clientIp, DeviceHubRegistry.PHONE_DEVICE_ID, clientLabel)
                            writeJson(output, 200, MiniJson.obj("name" to entry.name, "size" to entry.size))
                            true
                        } else {
                            if (!isChunked) drainBody(input, contentLength)
                            writeJson(output, 400, MiniJson.obj("error" to (res.exceptionOrNull()?.message ?: "Upload failed")))
                            !isChunked
                        }
                    }
                } finally {
                    setSocketTimeoutMs(35_000)
                }
            }

            method == "POST" && path == "/api/mkdir" -> {
                val bodyBytes = readFixedBody(input, contentLength.coerceAtMost(8192))
                if (contentLength > 8192) drainBody(input, contentLength - 8192)
                val body = runCatching {
                    MiniJson.parseObject(String(bodyBytes, Charsets.UTF_8))
                }.getOrDefault(emptyMap())
                val parent = body["parent"] as? String ?: "/"
                val name = body["name"] as? String ?: ""
                if (!config.allowRemoteWrites || !canWriteProvider(parent)) {
                    val msg = if (!config.allowRemoteWrites) {
                        "Folder creation is disabled (Read-Only mode is active)"
                    } else {
                        "This location is read-only"
                    }
                    writeJson(output, 403, MiniJson.obj("error" to msg))
                    return true
                }
                val res = storage.createDirectory(parent, name)
                if (res.isSuccess) {
                    invalidateDirCache()
                    recordActivity("New Folder", res.getOrThrow().name, 0L, clientIp, DeviceHubRegistry.PHONE_DEVICE_ID, clientLabel)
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

            (method == "GET" || method == "POST" || method == "DELETE") && path == "/api/playback-progress" -> {
                handlePlaybackProgress(
                    method = method,
                    fixedDeviceId = null,
                    query = query,
                    input = input,
                    contentLength = contentLength,
                    output = output,
                )
            }

            method == "GET" && path == "/api/devices" -> {
                handleGetDevices(query, output)
            }

            method == "POST" && path == "/api/devices" -> {
                handleRegisterDevice(input, contentLength, output)
            }

            method == "POST" && path == "/api/devices/check-ownership" -> {
                handleCheckDeviceOwnership(input, contentLength, output)
            }

            method == "POST" && path == "/api/devices/claim" -> {
                handleClaimDevice(input, contentLength, output)
            }

            method == "POST" && path == "/api/devices/rename" -> {
                handleRenameDevice(input, contentLength, output)
            }

            method == "POST" && path == "/api/devices/remove" -> {
                handleRemoveDevice(input, contentLength, output)
            }

            method == "POST" && path == "/api/devices/p2p-connect" -> {
                handleP2pConnect(input, contentLength, output)
            }

            method == "POST" && path == "/api/devices/p2p-report" -> {
                handleP2pReport(input, contentLength, output, clientIp, clientLabel)
            }

            method == "GET" && path == "/ws/host" -> {
                handleWebSocketHostUpgrade(query, headers, isTls, input, output, clientIp, clientLabel, setSocketTimeoutMs)
            }

            path.startsWith("/api/d/") -> {
                dispatchRemoteDevice(
                    method = method,
                    path = path,
                    query = query,
                    headers = headers,
                    input = input,
                    contentLength = contentLength,
                    output = output,
                    clientIp = clientIp,
                    clientLabel = clientLabel,
                    setSocketTimeoutMs = setSocketTimeoutMs,
                )
            }

            else -> {
                drainBody(input, contentLength)
                writeJson(output, 404, MiniJson.obj("error" to "Not found"))
                true
            }
        }
    }

    private inline fun withPermit(
        semaphore: Semaphore,
        timeoutMs: Long,
        output: OutputStream,
        block: () -> Boolean,
    ): Boolean {
        if (!semaphore.tryAcquire(timeoutMs, TimeUnit.MILLISECONDS)) {
            writeJson(
                output = output,
                code = 429,
                json = MiniJson.obj("error" to "Server busy, please retry shortly"),
                extraHeaders = mapOf("Retry-After" to "2"),
            )
            return true
        }
        return try {
            block()
        } finally {
            semaphore.release()
        }
    }

    private fun serveFile(
        filePath: String,
        rangeHeader: String?,
        headOnly: Boolean,
        asAttachment: Boolean,
        output: OutputStream,
        clientIp: String,
        clientLabel: String = "",
        socketChannel: SocketChannel? = null,
        overrideFileName: String? = null,
    ): Boolean {
        val handle = storage.openStream(filePath)
        if (handle == null) {
            writeJson(output, 404, MiniJson.obj("error" to "File not found"))
            return true
        }

        val actionLabel = if (asAttachment) "Download" else "Stream"
        handle.use { h ->
            val total = h.length
            val mime = h.mimeType
            val resolvedName = if (asAttachment && !overrideFileName.isNullOrBlank()) {
                overrideFileName.trim()
            } else {
                h.name
            }
            val cleanHeaderName = sanitizeHeaderFileName(resolvedName).ifBlank { sanitizeHeaderFileName(h.name) }
            val encodedName = URLEncoder.encode(resolvedName, "UTF-8").replace("+", "%20")
            val activeWeb = !asAttachment && isActiveWebContent(h.name, mime)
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
            if (activeWeb) {
                sb.append("Content-Security-Policy: sandbox; default-src 'none'\r\n")
            }
            sb.append("Cache-Control: no-cache\r\n")
            appendSecurityHeaders(sb, frameOptions = if (asAttachment || activeWeb) "DENY" else "SAMEORIGIN")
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
                                    val slab = if (asAttachment && bandwidthLimiter.isLimited()) {
                                        bandwidthLimiter.sliceSize(remaining, 8 * 1024 * 1024).toLong()
                                    } else {
                                        minOf(remaining, 8L * 1024L * 1024L)
                                    }
                                    val sent = fc.transferTo(pos, slab, socketChannel)
                                    if (sent > 0L) {
                                        if (asAttachment && bandwidthLimiter.isLimited()) {
                                            bandwidthLimiter.acquire(sent)
                                        }
                                        pos += sent
                                        remaining -= sent
                                        batchedBytes += sent
                                        zeroStalls = 0
                                        if (batchedBytes >= 4L * 1024L * 1024L) {
                                            recordServedBytes(DeviceHubRegistry.PHONE_DEVICE_ID, batchedBytes, clientIp, clientLabel, actionLabel, h.name)
                                            batchedBytes = 0L
                                        }
                                    } else {
                                        zeroStalls++
                                        if (zeroStalls >= 4) break
                                    }
                                }
                            } catch (t: Throwable) {
                                if (t is java.nio.channels.ClosedChannelException ||
                                    t is java.net.SocketException ||
                                    (t is java.io.IOException && (
                                        t.message?.contains("Broken pipe", ignoreCase = true) == true ||
                                            t.message?.contains("Connection reset", ignoreCase = true) == true
                                        ))
                                ) {
                                    throw t
                                }
                            }
                        }
                    }

                    // Path 2: Pipelined async 2 MB read-ahead with 512 KB fast-start first chunk (HTTPS or SAF fallback)
                    if (remaining >= 2L * 1024L * 1024L) {
                        val queueDepth = if (remaining >= 8L * 1024L * 1024L) 4 else 3
                        val freePool = ArrayBlockingQueue<ByteArray>(queueDepth).apply {
                            repeat(queueDepth) { offer(borrowBuffer2M()) }
                        }
                        val readyQueue = ArrayBlockingQueue<ReadAheadChunk>(queueDepth)
                        val canceled = AtomicBoolean(false)
                        val stream = h.openInputStream(pos)
                        val producer = readAheadExecutor.submit {
                            var sentEof = false
                            var isFirstChunk = true
                            try {
                                var left = remaining
                                while (left > 0L && !canceled.get()) {
                                    val buf = freePool.poll(200, TimeUnit.MILLISECONDS) ?: continue
                                    val maxTake = if (isFirstChunk) minOf(buf.size.toLong(), 512L * 1024L) else buf.size.toLong()
                                    val target = minOf(maxTake, left).toInt()
                                    isFirstChunk = false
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
                        var completedCleanly = false
                        try {
                            while (remaining > 0L) {
                                val chunk = readyQueue.take()
                                chunk.err?.let { throw it }
                                if (chunk.len > 0) {
                                    if (asAttachment && bandwidthLimiter.isLimited()) {
                                        var off = 0
                                        var left = chunk.len
                                        while (left > 0) {
                                            val part = bandwidthLimiter.sliceSize(left.toLong(), left)
                                            bandwidthLimiter.acquire(part.toLong())
                                            output.write(chunk.data, off, part)
                                            off += part
                                            left -= part
                                        }
                                    } else {
                                        output.write(chunk.data, 0, chunk.len)
                                    }
                                    remaining -= chunk.len
                                    batchedBytes += chunk.len
                                    if (batchedBytes >= 4L * 1024L * 1024L) {
                                        recordServedBytes(DeviceHubRegistry.PHONE_DEVICE_ID, batchedBytes, clientIp, clientLabel, actionLabel, h.name)
                                        batchedBytes = 0L
                                    }
                                }
                                if (chunk.data.size == BUFFER_2M_SIZE) {
                                    freePool.offer(chunk.data)
                                }
                                if (chunk.eof) {
                                    completedCleanly = true
                                    break
                                }
                            }
                            if (remaining <= 0L) completedCleanly = true
                        } finally {
                            canceled.set(true)
                            while (true) {
                                val orphan = readyQueue.poll() ?: break
                                returnBuffer2M(orphan.data)
                            }
                            if (!completedCleanly) {
                                producer.cancel(true)
                            }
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
                                    val toRead = if (asAttachment && bandwidthLimiter.isLimited()) {
                                        bandwidthLimiter.sliceSize(remaining, buf.size)
                                    } else {
                                        minOf(buf.size.toLong(), remaining).toInt()
                                    }
                                    val read = stream.read(buf, 0, toRead)
                                    if (read <= 0) break
                                    if (asAttachment && bandwidthLimiter.isLimited()) {
                                        bandwidthLimiter.acquire(read.toLong())
                                    }
                                    output.write(buf, 0, read)
                                    remaining -= read
                                    batchedBytes += read
                                    if (batchedBytes >= 2L * 1024L * 1024L) {
                                        recordServedBytes(DeviceHubRegistry.PHONE_DEVICE_ID, batchedBytes, clientIp, clientLabel, actionLabel, h.name)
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
                        recordServedBytes(DeviceHubRegistry.PHONE_DEVICE_ID, batchedBytes, clientIp, clientLabel, actionLabel, h.name)
                    }
                }
                if (start == 0L) {
                    recordActivity(
                        actionLabel,
                        h.name,
                        contentLen,
                        clientIp,
                        DeviceHubRegistry.PHONE_DEVICE_ID,
                        clientLabel,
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

    private fun serveZip(
        paths: List<String>,
        output: OutputStream,
        clientIp: String,
        clientLabel: String = "",
        overrideFileName: String? = null,
    ): Boolean {
        if (paths.isEmpty()) {
            writeJson(output, 400, MiniJson.obj("error" to "No paths specified"))
            return true
        }
        val cleanPaths = paths.mapNotNull { normalizeAndValidateRemotePath(it)?.takeIf { p -> p != "/" } }
        if (cleanPaths.size != paths.size || cleanPaths.size > 500) {
            writeJson(output, 400, MiniJson.obj("error" to "Invalid ZIP paths"))
            return true
        }
        val firstStat = storage.stat(cleanPaths.first())
        val rawDefault = if (paths.size == 1 && firstStat != null) firstStat.name else "Servy_Files"
        val customBase = overrideFileName?.trim()?.removeSuffix(".zip")?.removeSuffix(".ZIP")?.takeIf { it.isNotBlank() }
        val baseName = customBase ?: rawDefault
        val safeName = sanitizeHeaderFileName(baseName).ifBlank { "Servy_Files" }
        val encodedZipName = URLEncoder.encode("$baseName.zip", "UTF-8").replace("+", "%20")
        val sb = StringBuilder()
        sb.append("HTTP/1.1 200 OK\r\n")
        sb.append("Content-Type: application/zip\r\n")
        sb.append("Content-Disposition: attachment; filename=\"").append(safeName).append(".zip\"; filename*=UTF-8''").append(encodedZipName).append("\r\n")
        sb.append("Cache-Control: no-store\r\n")
        appendSecurityHeaders(sb)
        sb.append("Connection: close\r\n\r\n")
        output.write(sb.toString().toByteArray(Charsets.US_ASCII))
        val countingOut = CountingOutputStream(output)
        val throttledOut = ThrottledOutputStream(countingOut, bandwidthLimiter)
        storage.writeZipStream(cleanPaths, throttledOut)
        throttledOut.flush()
        val zipBytes = countingOut.bytesWritten
        if (zipBytes > 0L) {
            recordServedBytes(DeviceHubRegistry.PHONE_DEVICE_ID, zipBytes, clientIp, clientLabel, "Download ZIP", "$safeName.zip")
        }
        recordActivity("Download ZIP", "$safeName.zip", zipBytes, clientIp, DeviceHubRegistry.PHONE_DEVICE_ID, clientLabel)
        return false
    }

    private fun serveThumbnail(filePath: String, output: OutputStream, ifNoneMatch: String? = null): Boolean {
        val stat = storage.stat(filePath)
        if (stat == null || stat.isDirectory) {
            writeJson(output, 404, MiniJson.obj("error" to "Not found"))
            return true
        }
        val cacheKey = "local|${stat.path}|${stat.lastModified}|${stat.size}"
        val digest = thumbDigestHex(cacheKey)
        val etag = "\"${digest.take(24)}\""
        if (etagMatches(ifNoneMatch, etag) && hasCachedThumbnail(cacheKey, digest)) {
            writeNotModified(output, etag)
            return true
        }
        val cached = readCachedThumbnail(cacheKey, digest)
        if (cached != null) {
            writeBytesResponse(
                output,
                200,
                "OK",
                "image/jpeg",
                cached,
                mapOf("Cache-Control" to "private, max-age=86400", "ETag" to etag),
            )
            return true
        }

        val generated = runCatching {
            thumbGenerator {
                val h = storage.openStream(filePath) ?: return@thumbGenerator null
                val raw = h.openInputStream(0L)
                object : InputStream() {
                    override fun read(): Int = raw.read()
                    override fun read(b: ByteArray, off: Int, len: Int): Int = raw.read(b, off, len)
                    override fun close() {
                        runCatching { raw.close() }
                        runCatching { h.close() }
                    }
                }
            }
        }.getOrNull()

        if (generated != null && generated.isNotEmpty()) {
            writeCachedThumbnail(cacheKey, digest, generated)
            writeBytesResponse(
                output,
                200,
                "OK",
                "image/jpeg",
                generated,
                mapOf("Cache-Control" to "private, max-age=86400", "ETag" to etag),
            )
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

    private fun servePoster(
        filePath: String,
        nameHint: String,
        forceRefresh: Boolean,
        output: OutputStream,
        ifNoneMatch: String? = null,
    ): Boolean {
        val resolvedName = nameHint.trim().ifBlank { filePath.substringAfterLast('/') }
        if (resolvedName.isBlank()) {
            writeJson(output, 404, MiniJson.obj("error" to "Poster unavailable"))
            return true
        }
        if (!forceRefresh) {
            val cachedEtag = posterFetcher.lookupEtagIfCached(resolvedName, filePath)
            if (cachedEtag != null && etagMatches(ifNoneMatch, cachedEtag)) {
                writeNotModified(output, cachedEtag)
                return true
            }
        }
        return when (val res = posterFetcher.getOrFetchPoster(resolvedName, filePath, forceRefresh)) {
            is MoviePosterFetcher.PosterResult.Found -> {
                writeBytesResponse(
                    output,
                    200,
                    "OK",
                    res.contentType,
                    res.bytes,
                    mapOf(
                        "Cache-Control" to "private, max-age=31536000, immutable",
                        "ETag" to res.etag,
                        "X-Servy-Poster-Source" to res.source,
                    ),
                )
                true
            }
            MoviePosterFetcher.PosterResult.NotFound,
            MoviePosterFetcher.PosterResult.Unavailable,
            -> {
                writeJson(output, 404, MiniJson.obj("error" to "Poster unavailable"))
                true
            }
        }
    }

    private fun inspectLocalMediaCached(stat: EntryItem): MediaInspectResult? {
        val bridge = mediaAudioBridge ?: return null
        if (bridge is AndroidMediaAudioBridge) {
            return bridge.inspect(stat.path)
        }
        localMediaProbeCache.getInspect(stat.path, stat.size, stat.lastModified)?.let { return it }
        return bridge.inspect(stat.path)?.also { res ->
            localMediaProbeCache.putInspect(stat.path, stat.size, stat.lastModified, res)
        }
    }

    private fun getLocalSegmentsCached(stat: EntryItem): List<MediaSegmentEntry> {
        val bridge = mediaAudioBridge ?: return emptyList()
        if (bridge is AndroidMediaAudioBridge) {
            return bridge.getSegments(stat.path)
        }
        localMediaProbeCache.getSegments(stat.path, stat.size, stat.lastModified)?.let { return it }
        return bridge.getSegments(stat.path).also { segs ->
            if (segs.isNotEmpty()) {
                localMediaProbeCache.putSegments(stat.path, stat.size, stat.lastModified, segs)
            }
        }
    }

    private fun scheduleVideoPrewarm(entries: List<EntryItem>, maxCount: Int = MAX_DIR_PREWARM_VIDEOS) {
        val bridge = mediaAudioBridge ?: return
        if (entries.isEmpty()) return
        var queued = 0
        for (entry in entries) {
            if (queued >= maxCount) break
            if (entry.isDirectory || entry.mediaKind != MediaKind.VIDEO || entry.size <= 0L) continue
            val key = "${entry.path}|${entry.size}|${entry.lastModified}"
            if (localMediaProbeCache.hasComplete(entry.path, entry.size, entry.lastModified)) {
                prewarmedMediaKeys.add(key)
                continue
            }
            if (!prewarmedMediaKeys.add(key)) continue
            if (prewarmedMediaKeys.size > MAX_PREWARMED_KEYS) {
                prewarmedMediaKeys.clear()
                prewarmedMediaKeys.add(key)
            }
            queued++
            runCatching {
                mediaPrewarmExecutor.execute {
                    runCatching {
                        if (bridge is AndroidMediaAudioBridge) {
                            bridge.prewarm(entry.path)
                        } else {
                            val ins = localMediaProbeCache.getInspect(entry.path, entry.size, entry.lastModified)
                                ?: bridge.inspect(entry.path)?.also {
                                    localMediaProbeCache.putInspect(entry.path, entry.size, entry.lastModified, it)
                                }
                            if (ins != null && ins.videoTrack != null) {
                                val hasSegs = localMediaProbeCache.getSegments(entry.path, entry.size, entry.lastModified) != null
                                if (!hasSegs) {
                                    bridge.prewarm(entry.path)
                                    val segs = bridge.getSegments(entry.path)
                                    if (segs.isNotEmpty()) {
                                        localMediaProbeCache.putSegments(entry.path, entry.size, entry.lastModified, segs)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    private fun serveMediaInfo(filePath: String, output: OutputStream): Boolean {
        val stat = storage.stat(filePath)
        if (stat == null || stat.isDirectory) {
            writeJson(output, 404, MiniJson.obj("error" to "Not found"))
            return true
        }
        val info = inspectLocalMediaCached(stat)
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
        if (stat.mediaKind == MediaKind.VIDEO) {
            scheduleVideoPrewarm(listOf(stat), maxCount = 1)
        }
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
        val planned: Pair<MediaInspectResult, PlaybackPlan>? = when {
            bridge == null -> null
            bridge is AndroidMediaAudioBridge -> bridge.planPlayback(filePath, caps)
            else -> {
                val cachedInspect = localMediaProbeCache.getInspect(stat.path, stat.size, stat.lastModified)
                if (cachedInspect != null) {
                    val ext = cachedInspect.containerExt.ifBlank { filePath.substringAfterLast('.', "") }
                    cachedInspect to PlaybackPlanner.decide(cachedInspect, ext, caps)
                } else {
                    bridge.planPlayback(filePath, caps)?.also { (ins, _) ->
                        localMediaProbeCache.putInspect(stat.path, stat.size, stat.lastModified, ins)
                    }
                }
            }
        }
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
            getLocalSegmentsCached(stat)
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
        if (plan.mode == PlaybackMode.DIRECT_PLAY && stat.mediaKind == MediaKind.VIDEO) {
            scheduleVideoPrewarm(listOf(stat), maxCount = 1)
        }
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
        val segments = getLocalSegmentsCached(stat)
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

    private fun serveHlsSegment(
        query: Map<String, String>,
        output: OutputStream,
        clientIp: String = "",
        clientLabel: String = "",
    ): Boolean {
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
        val name = filePath.substringAfterLast('/').ifBlank { "media" }
        recordServedBytes(DeviceHubRegistry.PHONE_DEVICE_ID, segBytes.size.toLong(), clientIp, clientLabel, "Stream", name)
        if (seq == 0 && clientIp.isNotBlank()) {
            recordActivity("Stream", name, segBytes.size.toLong(), clientIp, DeviceHubRegistry.PHONE_DEVICE_ID, clientLabel)
        }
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
                "Content-Security-Policy" to "default-src 'none'; script-src ${DocumentPreviewer.SCRIPT_CSP_SOURCE}; style-src 'unsafe-inline'; img-src 'self' data: blob:; frame-ancestors 'self'",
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
            mapOf(
                "Cache-Control" to "private, max-age=300",
                "Content-Security-Policy" to "sandbox; default-src 'none'",
            ),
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
        clientIp: String = "",
        clientLabel: String = "",
    ): Boolean {
        val bridge = mediaAudioBridge
        if (bridge == null) {
            writeJson(output, 404, MiniJson.obj("error" to "Audio bridge unavailable"))
            return true
        }
        val mediaName = filePath.substringAfterLast('/').ifBlank { "audio" }
        var headerSent = false
        var bytesSinceFlush = 0
        var batchedBytes = 0L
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
                batchedBytes += written
                if (batchedBytes >= 1024L * 1024L) {
                    recordServedBytes(DeviceHubRegistry.PHONE_DEVICE_ID, batchedBytes, clientIp, clientLabel, "Stream", mediaName)
                    batchedBytes = 0L
                }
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
        if (batchedBytes > 0L) {
            recordServedBytes(DeviceHubRegistry.PHONE_DEVICE_ID, batchedBytes, clientIp, clientLabel, "Stream", mediaName)
            batchedBytes = 0L
        }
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
        clientIp: String = "",
        clientLabel: String = "",
    ): Boolean {
        val bridge = mediaAudioBridge
        if (bridge == null) {
            writeJson(output, 404, MiniJson.obj("error" to "Video bridge unavailable"))
            return true
        }
        val mediaName = filePath.substringAfterLast('/').ifBlank { "video" }
        var headerSent = false
        var bytesSinceFlush = 0
        var batchedBytes = 0L
        var recordedStart = false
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
                    if (startSec <= 0.0 && !recordedStart && clientIp.isNotBlank()) {
                        recordedStart = true
                        recordActivity("Stream", mediaName, 0L, clientIp, DeviceHubRegistry.PHONE_DEVICE_ID, clientLabel)
                    }
                }
            }

            override fun write(b: Int) {
                ensureHeader()
                output.write(b)
                bytesSinceFlush++
                batchedBytes++
                if (batchedBytes >= 1024L * 1024L) {
                    recordServedBytes(DeviceHubRegistry.PHONE_DEVICE_ID, batchedBytes, clientIp, clientLabel, "Stream", mediaName)
                    batchedBytes = 0L
                }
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
                batchedBytes += len
                if (batchedBytes >= 1024L * 1024L) {
                    recordServedBytes(DeviceHubRegistry.PHONE_DEVICE_ID, batchedBytes, clientIp, clientLabel, "Stream", mediaName)
                    batchedBytes = 0L
                }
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
        if (batchedBytes > 0L) {
            recordServedBytes(DeviceHubRegistry.PHONE_DEVICE_ID, batchedBytes, clientIp, clientLabel, "Stream", mediaName)
            batchedBytes = 0L
        }
        if (headerSent) runCatching { output.flush() }
        if (!headerSent && !ok) {
            writeJson(output, 415, MiniJson.obj("error" to "Unsupported video format"))
            return true
        }
        return false
    }

    private fun getCachedLocalDir(dirPath: String): List<EntryItem>? {
        val hit = dirMetaCache[dirPath] ?: return null
        return if (System.currentTimeMillis() - hit.cachedAtMs <= DIR_CACHE_TTL_MS) {
            hit.entries
        } else {
            dirMetaCache.remove(dirPath)
            null
        }
    }

    private fun putCachedLocalDir(dirPath: String, entries: List<EntryItem>) {
        dirMetaCache[dirPath] = CachedDirListing(entries, System.currentTimeMillis())
    }

    private fun invalidateDirCache() {
        dirMetaCache.clear()
    }

    private fun thumbDigestHex(cacheKey: String): String {
        val bytes = MessageDigest.getInstance("SHA-256").digest(cacheKey.toByteArray(Charsets.UTF_8))
        val hex = CharArray(bytes.size * 2)
        val chars = "0123456789abcdef"
        for (i in bytes.indices) {
            val v = bytes[i].toInt() and 0xFF
            hex[i * 2] = chars[v ushr 4]
            hex[i * 2 + 1] = chars[v and 0x0F]
        }
        return String(hex)
    }

    private fun etagMatches(ifNoneMatch: String?, expectedEtag: String): Boolean {
        if (ifNoneMatch.isNullOrBlank()) return false
        return ifNoneMatch.split(',').any { it.trim() == expectedEtag }
    }

    private fun hasCachedThumbnail(cacheKey: String, digestHex: String): Boolean {
        if (thumbCache.containsKey(cacheKey)) return true
        val dir = diskThumbDir ?: return false
        val f = File(dir, "$digestHex.jpg")
        return f.isFile && f.length() in 1L..MAX_SINGLE_THUMB_BYTES
    }

    private fun readCachedThumbnail(cacheKey: String, digestHex: String): ByteArray? {
        thumbCache[cacheKey]?.let { return it }
        val dir = diskThumbDir ?: return null
        val file = File(dir, "$digestHex.jpg")
        if (!file.isFile) return null
        val len = file.length()
        if (len !in 1L..MAX_SINGLE_THUMB_BYTES) {
            runCatching { file.delete() }
            return null
        }
        val bytes = runCatching { file.readBytes() }.getOrNull() ?: return null
        if (bytes.isEmpty()) return null
        thumbCache[cacheKey] = bytes
        val now = System.currentTimeMillis()
        if (now - file.lastModified() > 60L * 60_000L) {
            runCatching { file.setLastModified(now) }
        }
        return bytes
    }

    private fun writeCachedThumbnail(cacheKey: String, digestHex: String, jpeg: ByteArray) {
        thumbCache[cacheKey] = jpeg
        if (jpeg.size.toLong() > MAX_SINGLE_THUMB_BYTES) return
        val dir = diskThumbDir ?: return
        runCatching {
            if (!dir.exists()) dir.mkdirs()
            val target = File(dir, "$digestHex.jpg")
            val tmp = File(dir, ".tmp_${Thread.currentThread().id}_$digestHex.jpg")
            FileOutputStream(tmp).use { it.write(jpeg) }
            if (!tmp.renameTo(target)) {
                target.delete()
                if (!tmp.renameTo(target)) {
                    tmp.delete()
                }
            }
        }
        if ((diskThumbWriteSeq.incrementAndGet() and 63) == 0) {
            pruneDiskThumbCacheAsync()
        }
    }

    private fun pruneDiskThumbCacheAsync() {
        val dir = diskThumbDir ?: return
        if (!diskThumbPruneRunning.compareAndSet(false, true)) return
        runCatching {
            readAheadExecutor.execute {
                try {
                    val files = dir.listFiles { f -> f.isFile && f.name.endsWith(".jpg") && !f.name.startsWith(".tmp_") }
                        ?: return@execute
                    var totalBytes = 0L
                    for (f in files) totalBytes += f.length()
                    if (files.size <= MAX_DISK_THUMB_FILES && totalBytes <= MAX_DISK_THUMB_TOTAL_BYTES) {
                        return@execute
                    }
                    val targetFiles = (MAX_DISK_THUMB_FILES * 3) / 4
                    val targetBytes = (MAX_DISK_THUMB_TOTAL_BYTES * 3) / 4
                    files.sortBy { it.lastModified() }
                    var remainingFiles = files.size
                    for (f in files) {
                        if (remainingFiles <= targetFiles && totalBytes <= targetBytes) break
                        val sz = f.length()
                        if (f.delete()) {
                            remainingFiles--
                            totalBytes -= sz
                        }
                    }
                } catch (_: Throwable) {
                } finally {
                    diskThumbPruneRunning.set(false)
                }
            }
        }.onFailure { diskThumbPruneRunning.set(false) }
    }

    private fun evictThumbPrefix(path: String) {
        synchronized(thumbCache) {
            val iter = thumbCache.keys.iterator()
            while (iter.hasNext()) {
                val key = iter.next()
                if (key.startsWith("local|$path|") || key.startsWith("$path|")) iter.remove()
            }
        }
    }

    private fun readJsonObjectBody(input: InputStream, contentLength: Long, maxBytes: Long = 4096L): Map<String, Any?> {
        val toRead = contentLength.coerceAtMost(maxBytes)
        val bodyBytes = readFixedBody(input, toRead)
        if (contentLength > toRead) {
            drainBody(input, contentLength - toRead)
        }
        return runCatching {
            MiniJson.parseObject(String(bodyBytes, Charsets.UTF_8))
        }.getOrDefault(emptyMap())
    }

    private fun deviceSnapshotJson(d: DeviceTabSnapshot): String = MiniJson.obj(
        "id" to d.id,
        "name" to d.name,
        "kind" to d.kind,
        "online" to d.online,
        "roots" to MiniJson.RawJson(MiniJson.arr(d.roots.map { "\"${MiniJson.escape(it)}\"" })),
        "writableRoots" to MiniJson.RawJson(MiniJson.arr(d.writableRoots.map { "\"${MiniJson.escape(it)}\"" })),
        "createdAtMs" to d.createdAtMs,
        "lastSeenAtMs" to d.lastSeenAtMs,
    )

    private fun handleGetDevices(query: Map<String, String>, output: OutputStream): Boolean {
        val waitRev = query["waitRev"]?.toLongOrNull()
        if (waitRev != null && waitRev > 0L) {
            val timeoutMs = (query["timeoutMs"]?.toLongOrNull() ?: 12_000L).coerceIn(0L, 15_000L)
            deviceRegistry.waitForRevisionChange(waitRev, timeoutMs)
        }
        val phoneRoots = storage.listDirectory("/").getOrNull()?.map { it.name } ?: emptyList()
        val rev = deviceRegistry.revision
        val tabs = deviceRegistry.listSnapshots(phoneRoots, phoneStartedAtMs)
        val devicesJson = MiniJson.arr(tabs.map { deviceSnapshotJson(it) })
        writeJson(
            output,
            200,
            MiniJson.obj(
                "revision" to rev,
                "devices" to MiniJson.RawJson(devicesJson),
            ),
        )
        return true
    }

    private fun handleRegisterDevice(
        input: InputStream,
        contentLength: Long,
        output: OutputStream,
    ): Boolean {
        val body = readJsonObjectBody(input, contentLength)
        val name = body["name"] as? String ?: ""
        val kind = body["kind"] as? String ?: "browser"
        when (val res = deviceRegistry.registerDevice(name, kind)) {
            is DeviceHubRegistry.RegisterResult.Ok -> {
                writeJson(
                    output,
                    200,
                    MiniJson.obj(
                        "device" to MiniJson.RawJson(deviceSnapshotJson(res.snapshot)),
                        "hostSecret" to res.hostSecret,
                    ),
                )
            }
            is DeviceHubRegistry.RegisterResult.Err -> {
                writeJson(output, res.code, MiniJson.obj("error" to res.message))
            }
        }
        return true
    }

    private fun handleCheckDeviceOwnership(
        input: InputStream,
        contentLength: Long,
        output: OutputStream,
    ): Boolean {
        val body = readJsonObjectBody(input, contentLength, maxBytes = 16_384)
        val rawMap = body["secrets"] as? Map<*, *> ?: emptyMap<Any?, Any?>()
        val secrets = LinkedHashMap<String, String>()
        var count = 0
        for ((k, v) in rawMap) {
            if (count >= 24) break
            val devId = k as? String ?: continue
            val sec = v as? String ?: continue
            secrets[devId] = sec
            count++
        }
        val ownedIds = deviceRegistry.filterOwnedDeviceIds(secrets)
        val ownedJson = MiniJson.arr(ownedIds.map { "\"${MiniJson.escape(it)}\"" })
        writeJson(output, 200, MiniJson.obj("ownedIds" to MiniJson.RawJson(ownedJson)))
        return true
    }

    private fun handleClaimDevice(
        input: InputStream,
        contentLength: Long,
        output: OutputStream,
    ): Boolean {
        val body = readJsonObjectBody(input, contentLength)
        val deviceId = body["deviceId"] as? String ?: ""
        val hostSecret = body["hostSecret"] as? String ?: ""
        when (val res = deviceRegistry.claimOfflineDevice(deviceId, hostSecret)) {
            is DeviceHubRegistry.ClaimResult.Ok -> {
                writeJson(
                    output,
                    200,
                    MiniJson.obj(
                        "device" to MiniJson.RawJson(deviceSnapshotJson(res.snapshot)),
                        "hostSecret" to res.hostSecret,
                    ),
                )
            }
            is DeviceHubRegistry.ClaimResult.Err -> {
                writeJson(output, res.code, MiniJson.obj("error" to res.message))
            }
        }
        return true
    }

    private fun handleRenameDevice(
        input: InputStream,
        contentLength: Long,
        output: OutputStream,
    ): Boolean {
        val body = readJsonObjectBody(input, contentLength)
        val deviceId = body["deviceId"] as? String ?: ""
        val name = body["name"] as? String ?: ""
        val hostSecret = body["hostSecret"] as? String ?: ""
        when (val res = deviceRegistry.renameDevice(deviceId, name, hostSecret)) {
            is DeviceHubRegistry.RegisterResult.Ok -> {
                writeJson(output, 200, MiniJson.obj("ok" to true, "device" to MiniJson.RawJson(deviceSnapshotJson(res.snapshot))))
            }
            is DeviceHubRegistry.RegisterResult.Err -> {
                writeJson(output, res.code, MiniJson.obj("error" to res.message))
            }
        }
        return true
    }

    private fun handleRemoveDevice(
        input: InputStream,
        contentLength: Long,
        output: OutputStream,
    ): Boolean {
        val body = readJsonObjectBody(input, contentLength)
        val deviceId = body["deviceId"] as? String ?: ""
        val hostSecret = body["hostSecret"] as? String ?: ""
        when (val res = deviceRegistry.removeDevice(deviceId, hostSecret)) {
            is DeviceHubRegistry.RegisterResult.Ok -> {
                playbackProgressStore.clearDevice(deviceId)
                writeJson(output, 200, MiniJson.obj("ok" to true))
            }
            is DeviceHubRegistry.RegisterResult.Err -> {
                writeJson(output, res.code, MiniJson.obj("error" to res.message))
            }
        }
        return true
    }

    private fun handlePlaybackProgress(
        method: String,
        fixedDeviceId: String?,
        query: Map<String, String>,
        input: InputStream,
        contentLength: Long,
        output: OutputStream,
    ): Boolean {
        fun isValidTargetDeviceId(id: String): Boolean =
            id == DeviceHubRegistry.PHONE_DEVICE_ID || DeviceHubRegistry.isValidDeviceId(id)

        when (method) {
            "GET" -> {
                if (contentLength > 0L) {
                    if (!drainIfBounded(input, contentLength)) return false
                }
                val requestedDeviceId = fixedDeviceId ?: query["deviceId"]?.trim()?.takeIf { it.isNotEmpty() }
                if (requestedDeviceId != null && !isValidTargetDeviceId(requestedDeviceId)) {
                    writeJson(output, 400, MiniJson.obj("error" to "Invalid deviceId"))
                    return true
                }
                val rawPath = query["path"]?.trim().orEmpty()
                if (rawPath.isNotEmpty()) {
                    val normPath = normalizeAndValidateRemotePath(rawPath)?.takeIf { it != "/" }
                    if (normPath == null) {
                        writeJson(output, 400, MiniJson.obj("error" to "Invalid file path"))
                        return true
                    }
                    val targetDevice = requestedDeviceId ?: DeviceHubRegistry.PHONE_DEVICE_ID
                    val reqSize = query["size"]?.toLongOrNull()
                    if (reqSize != null && reqSize < 0L) {
                        writeJson(output, 400, MiniJson.obj("error" to "Invalid file size"))
                        return true
                    }
                    val exact = playbackProgressStore.getExact(targetDevice, normPath, reqSize)
                    val listJson = MiniJson.arr(playbackProgressStore.list(requestedDeviceId).map { it.toJsonObj() })
                    writeJson(
                        output,
                        200,
                        MiniJson.obj(
                            "item" to exact?.let { MiniJson.RawJson(it.toJsonObj()) },
                            "items" to MiniJson.RawJson(listJson),
                        ),
                    )
                    return true
                }
                val limit = (query["limit"]?.toIntOrNull() ?: PlaybackProgressStore.DEFAULT_LIST_LIMIT)
                    .coerceIn(1, PlaybackProgressStore.MAX_ENTRIES)
                val listJson = MiniJson.arr(playbackProgressStore.list(requestedDeviceId, limit).map { it.toJsonObj() })
                writeJson(output, 200, MiniJson.obj("items" to MiniJson.RawJson(listJson)))
                return true
            }

            "POST" -> {
                if (contentLength > 16_384L) {
                    val keep = drainIfBounded(input, contentLength)
                    writeJson(output, 400, MiniJson.obj("error" to "Request body too large"))
                    return keep
                }
                val body = readJsonObjectBody(input, contentLength, maxBytes = 16_384L)
                val targetDevice = fixedDeviceId
                    ?: (body["deviceId"] as? String)?.trim()?.takeIf { it.isNotEmpty() }
                    ?: DeviceHubRegistry.PHONE_DEVICE_ID
                if (!isValidTargetDeviceId(targetDevice)) {
                    writeJson(output, 400, MiniJson.obj("error" to "Invalid deviceId"))
                    return true
                }
                val rawPath = body["path"] as? String ?: ""
                val normPath = normalizeAndValidateRemotePath(rawPath)?.takeIf { it != "/" }
                if (normPath == null) {
                    writeJson(output, 400, MiniJson.obj("error" to "Invalid file path"))
                    return true
                }
                val size = (body["size"] as? Number)?.toLong() ?: 0L
                if (size < 0L) {
                    writeJson(output, 400, MiniJson.obj("error" to "Invalid file size"))
                    return true
                }
                val action = (body["action"] as? String)?.trim()?.lowercase(Locale.US).orEmpty()
                val explicitClear = action == "clear" || action == "delete"
                val posSec = (body["positionSec"] as? Number)?.toDouble() ?: if (explicitClear) 0.0 else -1.0
                val durSec = (body["durationSec"] as? Number)?.toDouble() ?: 0.0
                if (!explicitClear && (!posSec.isFinite() || posSec < 0.0 || !durSec.isFinite() || durSec < 0.0)) {
                    writeJson(output, 400, MiniJson.obj("error" to "Invalid playback timestamps"))
                    return true
                }
                val fileName = (body["fileName"] as? String).orEmpty()
                val res = playbackProgressStore.upsert(
                    deviceId = targetDevice,
                    normalizedPath = normPath,
                    size = size,
                    fileName = fileName,
                    positionSec = posSec,
                    durationSec = durSec,
                    explicitClear = explicitClear,
                )
                writeJson(
                    output,
                    200,
                    MiniJson.obj(
                        "ok" to true,
                        "saved" to res.saved,
                        "cleared" to res.cleared,
                        "item" to res.item?.let { MiniJson.RawJson(it.toJsonObj()) },
                    ),
                )
                return true
            }

            "DELETE" -> {
                if (contentLength > 16_384L) {
                    val keep = drainIfBounded(input, contentLength)
                    writeJson(output, 400, MiniJson.obj("error" to "Request body too large"))
                    return keep
                }
                val body = if (contentLength > 0L) {
                    readJsonObjectBody(input, contentLength, maxBytes = 16_384L)
                } else {
                    emptyMap()
                }
                val targetDevice = fixedDeviceId
                    ?: query["deviceId"]?.trim()?.takeIf { it.isNotEmpty() }
                    ?: (body["deviceId"] as? String)?.trim()?.takeIf { it.isNotEmpty() }
                    ?: DeviceHubRegistry.PHONE_DEVICE_ID
                if (!isValidTargetDeviceId(targetDevice)) {
                    writeJson(output, 400, MiniJson.obj("error" to "Invalid deviceId"))
                    return true
                }
                val rawPath = query["path"] ?: (body["path"] as? String) ?: ""
                val normPath = normalizeAndValidateRemotePath(rawPath)?.takeIf { it != "/" }
                if (normPath == null) {
                    writeJson(output, 400, MiniJson.obj("error" to "Invalid file path"))
                    return true
                }
                val size = query["size"]?.toLongOrNull() ?: (body["size"] as? Number)?.toLong()
                if (size != null && size < 0L) {
                    writeJson(output, 400, MiniJson.obj("error" to "Invalid file size"))
                    return true
                }
                val removed = playbackProgressStore.delete(targetDevice, normPath, size)
                writeJson(output, 200, MiniJson.obj("ok" to true, "removed" to removed))
                return true
            }

            else -> {
                val keep = drainIfBounded(input, contentLength)
                writeJson(output, 405, MiniJson.obj("error" to "Method not allowed"))
                return keep
            }
        }
    }

    private fun handleWebSocketHostUpgrade(
        query: Map<String, String>,
        headers: Map<String, String>,
        isTls: Boolean,
        input: InputStream,
        output: OutputStream,
        clientIp: String,
        clientLabel: String,
        setSocketTimeoutMs: (Int) -> Unit,
    ): Boolean {
        if (!isAllowedPostOrigin(headers, isTls)) {
            writeJson(output, 403, MiniJson.obj("error" to "Cross-origin WebSocket upgrade blocked"))
            return false
        }
        val upgradeHdr = headers["upgrade"]?.trim()
        val wsKey = headers["sec-websocket-key"]?.trim()
        if (!"websocket".equals(upgradeHdr, ignoreCase = true) || wsKey.isNullOrBlank()) {
            writeJson(output, 400, MiniJson.obj("error" to "Invalid WebSocket upgrade headers"))
            return false
        }
        val deviceId = query["deviceId"] ?: ""
        if (!DeviceHubRegistry.isValidDeviceId(deviceId) ||
            deviceId == DeviceHubRegistry.PHONE_DEVICE_ID ||
            deviceRegistry.getSnapshot(deviceId) == null
        ) {
            writeJson(output, 404, MiniJson.obj("error" to "Device tab not found"))
            return false
        }

        val role = query["role"]?.trim() ?: ""
        val laneIdx = query["lane"]?.toIntOrNull() ?: 1

        val acceptKey = WebSocketCodec.computeAcceptKey(wsKey)
        val resp = "HTTP/1.1 101 Switching Protocols\r\n" +
            "Upgrade: websocket\r\n" +
            "Connection: Upgrade\r\n" +
            "Sec-WebSocket-Accept: $acceptKey\r\n" +
            "Cache-Control: no-store\r\n\r\n"
        output.write(resp.toByteArray(Charsets.US_ASCII))
        output.flush()

        if (role == "data") {
            runCatching { setSocketTimeoutMs(6_000) }
            val helloRaw = runCatching { WebSocketHostSession.readSingleTextMessage(input) }.getOrNull()
            val helloObj = helloRaw?.let { runCatching { MiniJson.parseObject(it) }.getOrNull() }
            if (helloObj == null || helloObj["type"] != "hello-lane") {
                WebSocketHostSession.sendCloseFrame(output, 4001, "Expected hello-lane frame")
                return false
            }
            val secret = helloObj["hostSecret"] as? String ?: ""
            val nonce = helloObj["sessionNonce"] as? String ?: ""
            val activeSession = deviceRegistry.getActiveSession(deviceId) as? WebSocketHostSession
            if (activeSession == null) {
                WebSocketHostSession.sendCloseFrame(output, 4004, "Primary device session offline")
                return false
            }
            val lane = activeSession.attachDataLane(
                laneIndex = (helloObj["lane"] as? Number)?.toInt() ?: laneIdx,
                hostSecret = secret,
                candidateNonce = nonce,
                laneInput = input,
                laneOutput = output,
                laneSetSocketTimeoutMs = setSocketTimeoutMs,
            )
            if (lane == null) {
                WebSocketHostSession.sendCloseFrame(output, 4003, "Invalid or rejected data lane")
                return false
            }
            lane.runLoop()
            return false
        }

        val wsSession = WebSocketHostSession(
            deviceId = deviceId,
            input = input,
            output = output,
            registry = deviceRegistry,
            hostIp = clientIp,
            userAgentHint = clientLabel,
            setSocketTimeoutMs = setSocketTimeoutMs,
        )
        wsSession.runLoop()
        return false
    }

    private fun handleP2pConnect(
        input: InputStream,
        contentLength: Long,
        output: OutputStream,
    ): Boolean {
        if (contentLength <= 0L || contentLength > 65_536L) {
            drainBody(input, contentLength)
            writeJson(output, 400, MiniJson.obj("error" to "Invalid P2P signaling payload size"))
            return true
        }
        val body = readJsonObjectBody(input, contentLength, maxBytes = 65_536)
        val deviceId = (body["deviceId"] as? String)?.trim() ?: ""
        val offerSdp = body["sdp"] as? String ?: ""
        if (!DeviceHubRegistry.isValidDeviceId(deviceId) ||
            deviceId == DeviceHubRegistry.PHONE_DEVICE_ID ||
            offerSdp.isBlank() ||
            offerSdp.length > 60_000
        ) {
            writeJson(output, 400, MiniJson.obj("error" to "Invalid P2P signaling request"))
            return true
        }
        val session = deviceRegistry.getActiveSession(deviceId)
        if (session == null) {
            writeJson(output, 404, MiniJson.obj("error" to "Device is offline"))
            return true
        }
        val answerSdp = session.sendP2pOffer(offerSdp)
        if (answerSdp.isNullOrBlank()) {
            writeJson(output, 503, MiniJson.obj("error" to "Direct peer handoff unavailable"))
            return true
        }
        writeJson(output, 200, MiniJson.obj("ok" to true, "sdp" to answerSdp))
        return true
    }

    private fun handleP2pReport(
        input: InputStream,
        contentLength: Long,
        output: OutputStream,
        clientIp: String,
        clientLabel: String,
    ): Boolean {
        val body = readJsonObjectBody(input, contentLength, maxBytes = 4096)
        val deviceId = (body["deviceId"] as? String)?.trim() ?: ""
        val fileName = (body["fileName"] as? String)?.trim()?.take(180) ?: ""
        val bytes = (body["bytes"] as? Number)?.toLong()?.coerceAtLeast(0L) ?: 0L
        if (!DeviceHubRegistry.isValidDeviceId(deviceId) ||
            deviceId == DeviceHubRegistry.PHONE_DEVICE_ID ||
            fileName.isBlank()
        ) {
            writeJson(output, 400, MiniJson.obj("error" to "Invalid P2P telemetry report"))
            return true
        }
        if (bytes > 0L) {
            deviceRegistry.recordBytesServed(
                deviceId = deviceId,
                bytes = bytes,
                clientIp = clientIp,
                clientLabel = clientLabel,
                countAsTransfer = false,
                action = "Download (P2P)",
                fileName = fileName,
            )
        }
        recordActivity("Download (P2P)", fileName, bytes, clientIp, deviceId, clientLabel)
        writeJson(output, 200, MiniJson.obj("ok" to true))
        return true
    }

    private fun normalizeAndValidateRemotePath(raw: String): String? {
        if (raw.contains('\u0000') || raw.contains('\\')) return null
        val segments = raw.split('/').filter { it.isNotEmpty() }
        for (seg in segments) {
            if (seg == "." || seg == "..") return null
        }
        return if (segments.isEmpty()) "/" else "/" + segments.joinToString("/")
    }

    private fun drainIfBounded(input: InputStream, contentLength: Long, maxDrain: Long = 65_536L): Boolean {
        if (contentLength <= 0L) return true
        if (contentLength > maxDrain) return false
        drainBody(input, contentLength)
        return true
    }

    private fun readZipPostParams(
        input: InputStream,
        contentLength: Long,
        contentType: String?,
        fallbackName: String?,
    ): Pair<List<String>, String?> {
        val maxBody = 512L * 1024L
        if (contentLength <= 0L) return emptyList<String>() to fallbackName
        val toRead = contentLength.coerceAtMost(maxBody)
        val rawBytes = readFixedBody(input, toRead)
        if (contentLength > toRead) {
            drainBody(input, contentLength - toRead)
            return emptyList<String>() to fallbackName
        }
        val rawText = String(rawBytes, Charsets.UTF_8)
        val ct = contentType?.lowercase(Locale.US).orEmpty()
        var parsedObj: Map<String, Any?>? = null
        var overrideName: String? = fallbackName
        val paths = ArrayList<String>()
        if (ct.contains("application/x-www-form-urlencoded")) {
            val form = parseQuery(rawText)
            overrideName = form["name"]?.takeIf { it.isNotBlank() } ?: overrideName
            val payloadJson = form["payload"]
            if (!payloadJson.isNullOrBlank()) {
                parsedObj = runCatching { MiniJson.parseObject(payloadJson) }.getOrNull()
            } else {
                val rawJoined = form["paths"] ?: form["path"] ?: ""
                rawJoined.split('|').map { it.trim() }.filterTo(paths) { it.isNotEmpty() }
            }
        } else {
            parsedObj = runCatching { MiniJson.parseObject(rawText) }.getOrNull()
        }
        if (parsedObj != null) {
            val nameVal = parsedObj["name"] as? String
            if (!nameVal.isNullOrBlank()) overrideName = nameVal
            val rawList = parsedObj["paths"] as? List<*>
            rawList?.forEach { item ->
                val p = (item as? String)?.trim()
                if (!p.isNullOrEmpty() && paths.size < 500) {
                    paths.add(p)
                }
            }
        }
        return paths.take(500) to overrideName
    }

    private fun dispatchRemoteDevice(
        method: String,
        path: String,
        query: Map<String, String>,
        headers: Map<String, String>,
        input: InputStream,
        contentLength: Long,
        output: OutputStream,
        clientIp: String,
        clientLabel: String = "",
        setSocketTimeoutMs: (Int) -> Unit = {},
    ): Boolean {
        val rest = path.removePrefix("/api/d/")
        val slashIdx = rest.indexOf('/')
        if (slashIdx <= 0) {
            val keep = drainIfBounded(input, contentLength)
            writeJson(output, 404, MiniJson.obj("error" to "Not found"))
            return keep
        }
        val deviceId = rest.substring(0, slashIdx)
        val subRoute = rest.substring(slashIdx)
        if (!DeviceHubRegistry.isValidDeviceId(deviceId) || deviceId == DeviceHubRegistry.PHONE_DEVICE_ID) {
            val keep = drainIfBounded(input, contentLength)
            writeJson(output, 404, MiniJson.obj("error" to "Unknown device"))
            return keep
        }
        if (method != "GET" && method != "HEAD" && method != "POST" && method != "DELETE") {
            val keep = drainIfBounded(input, contentLength)
            writeJson(output, 400, MiniJson.obj("error" to "Unsupported method"))
            return keep
        }
        if (subRoute == "/playback-progress") {
            return handlePlaybackProgress(
                method = method,
                fixedDeviceId = deviceId,
                query = query,
                input = input,
                contentLength = contentLength,
                output = output,
            )
        }
        val session = deviceRegistry.getActiveSession(deviceId)
        if (session == null) {
            val isChunked = headers["transfer-encoding"]?.contains("chunked", ignoreCase = true) == true
            val keep = !isChunked && drainIfBounded(input, contentLength)
            writeJson(output, 503, MiniJson.obj("error" to "Device is offline", "offline" to true))
            return keep
        }

        if (method != "POST" && contentLength > 0L) {
            drainBody(input, contentLength)
        }

        return when {
            (method == "GET" || method == "HEAD") && subRoute == "/files" -> {
                val dirPath = normalizeAndValidateRemotePath(query["path"] ?: "/")
                if (dirPath == null) {
                    writeJson(output, 400, MiniJson.obj("error" to "Invalid path"))
                    return true
                }
                val kindFilter = query["kind"]?.trim().orEmpty()
                val searchQ = query["q"]?.trim().orEmpty()
                val offset = (query["offset"]?.toIntOrNull() ?: 0).coerceAtLeast(0)
                val limit = query["limit"]?.toIntOrNull()?.coerceIn(1, 2_000)
                val result = session.listDirectory(dirPath)
                if (result.isSuccess) {
                    val listRes = result.getOrThrow()
                    val canWrite = session.canWritePath(dirPath)
                    val filtered = listRes.entries.filter { entry ->
                        val kindOk = kindFilter.isEmpty() ||
                            kindFilter.equals("ALL", ignoreCase = true) ||
                            entry.isDirectory ||
                            entry.mediaKind.equals(kindFilter, ignoreCase = true)
                        val qOk = searchQ.isEmpty() || entry.name.contains(searchQ, ignoreCase = true)
                        kindOk && qOk
                    }
                    val totalCount = filtered.size
                    val safeOffset = if (limit != null) offset.coerceAtMost(totalCount) else 0
                    val endIdx = if (limit != null) minOf(totalCount, safeOffset + limit) else totalCount
                    val page = if (safeOffset == 0 && endIdx == totalCount) filtered else filtered.subList(safeOffset, endIdx)
                    val arrJson = MiniJson.arr(
                        page.map { entry ->
                            MiniJson.obj(
                                "name" to entry.name,
                                "path" to entry.path,
                                "isDirectory" to entry.isDirectory,
                                "size" to entry.size,
                                "lastModified" to entry.lastModified,
                                "mimeType" to entry.mimeType,
                                "mediaKind" to entry.mediaKind,
                                "isMountRoot" to entry.isMountRoot,
                            )
                        }
                    )
                    writeJson(
                        output,
                        200,
                        MiniJson.obj(
                            "path" to listRes.path,
                            "canWrite" to canWrite,
                            "readOnly" to !canWrite,
                            "totalCount" to totalCount,
                            "offset" to safeOffset,
                            "limit" to (limit ?: totalCount),
                            "hasMore" to (endIdx < totalCount),
                            "entries" to MiniJson.RawJson(arrJson),
                        ),
                    )
                } else if (deviceRegistry.getActiveSession(deviceId) == null) {
                    writeJson(output, 503, MiniJson.obj("error" to "Device went offline", "offline" to true))
                } else {
                    writeJson(output, 404, MiniJson.obj("error" to (result.exceptionOrNull()?.message ?: "Not found")))
                }
                true
            }

            method == "POST" && subRoute == "/mkdir" -> {
                val body = readJsonObjectBody(input, contentLength, maxBytes = 8192L)
                val parentRaw = body["parent"] as? String ?: "/"
                val rawName = body["name"] as? String ?: ""
                val parentDir = normalizeAndValidateRemotePath(parentRaw)
                if (parentDir == null) {
                    writeJson(output, 400, MiniJson.obj("error" to "Invalid parent path"))
                    return true
                }
                if (!session.canWritePath(parentDir)) {
                    writeJson(output, 403, MiniJson.obj("error" to "This remote location is read-only"))
                    return true
                }
                val cleanName = runCatching { VirtualStorage.sanitizeName(rawName) }.getOrNull()
                if (cleanName == null) {
                    writeJson(output, 400, MiniJson.obj("error" to "Invalid folder name"))
                    return true
                }
                val res = session.createDirectory(parentDir, cleanName)
                if (res.isSuccess) {
                    val entry = res.getOrThrow()
                    recordActivity("New Folder", entry.name, 0L, clientIp, deviceId, clientLabel)
                    writeJson(
                        output,
                        200,
                        MiniJson.obj(
                            "ok" to true,
                            "entry" to MiniJson.RawJson(
                                MiniJson.obj(
                                    "name" to entry.name,
                                    "path" to entry.path,
                                    "isDirectory" to true,
                                    "size" to 0L,
                                    "lastModified" to entry.lastModified,
                                )
                            ),
                        ),
                    )
                } else if (deviceRegistry.getActiveSession(deviceId) == null) {
                    writeJson(output, 503, MiniJson.obj("error" to "Device went offline", "offline" to true))
                } else {
                    val msg = res.exceptionOrNull()?.message ?: "Failed to create folder"
                    val code = if (msg.contains("read-only", ignoreCase = true)) 403 else 400
                    writeJson(output, code, MiniJson.obj("error" to msg))
                }
                true
            }

            method == "POST" && subRoute == "/upload/init" -> {
                val body = readJsonObjectBody(input, contentLength, maxBytes = 8192L)
                val targetRaw = body["path"] as? String ?: query["path"] ?: "/"
                val parentDir = normalizeAndValidateRemotePath(targetRaw)
                if (parentDir == null) {
                    writeJson(output, 400, MiniJson.obj("error" to "Invalid target path"))
                    return true
                }
                if (!session.canWritePath(parentDir)) {
                    writeJson(output, 403, MiniJson.obj("error" to "This remote location is read-only"))
                    return true
                }
                val rawFileName = body["name"] as? String ?: "upload_${System.currentTimeMillis()}"
                val cleanName = runCatching { VirtualStorage.sanitizeName(rawFileName) }.getOrNull()
                if (cleanName == null) {
                    writeJson(output, 400, MiniJson.obj("error" to "Invalid file name"))
                    return true
                }
                val totalSize = (body["size"] as? Number)?.toLong() ?: -1L
                val lastModified = (body["lastModified"] as? Number)?.toLong() ?: 0L
                if (totalSize < 0L || totalSize > VirtualStorage.MAX_UPLOAD_BYTES) {
                    writeJson(output, 400, MiniJson.obj("error" to "Invalid upload file size"))
                    return true
                }
                val res = session.initWrite(parentDir, cleanName, totalSize, lastModified)
                if (res.isSuccess) {
                    val info = res.getOrThrow()
                    val chunkSize = info.chunkSize.coerceAtLeast(1)
                    val totalChunks = if (totalSize == 0L) 1 else ((totalSize + chunkSize - 1L) / chunkSize).toInt()
                    writeJson(
                        output,
                        200,
                        MiniJson.obj(
                            "uploadId" to info.writeId,
                            "chunkSize" to chunkSize,
                            "totalChunks" to totalChunks,
                            "uploadedChunks" to MiniJson.RawJson("[]"),
                            "resumed" to false,
                            "directDisk" to true,
                        ),
                    )
                } else if (deviceRegistry.getActiveSession(deviceId) == null) {
                    writeJson(output, 503, MiniJson.obj("error" to "Device went offline", "offline" to true))
                } else {
                    val msg = res.exceptionOrNull()?.message ?: "Upload init failed"
                    val code = if (msg.contains("read-only", ignoreCase = true)) 403 else 400
                    writeJson(output, code, MiniJson.obj("error" to msg))
                }
                true
            }

            method == "POST" && subRoute == "/upload/chunk" -> {
                val isChunked = headers["transfer-encoding"]?.contains("chunked", ignoreCase = true) == true
                val uploadId = query["uploadId"]?.trim().orEmpty()
                val chunkIndex = query["index"]?.toIntOrNull() ?: -1
                val offset = query["offset"]?.toLongOrNull() ?: -1L
                val maxChunkBytes = 8L * 1024L * 1024L
                if (uploadId.isEmpty() || chunkIndex < 0 || offset < 0L || isChunked || contentLength < 0L || contentLength > maxChunkBytes) {
                    val keep = !isChunked && drainIfBounded(input, contentLength)
                    writeJson(output, 400, MiniJson.obj("error" to "Invalid chunk upload parameters"))
                    return keep
                }
                setSocketTimeoutMs(60_000)
                try {
                    val bytes = readFixedBody(input, contentLength)
                    val res = session.writeChunk(uploadId, offset, bytes)
                    if (res.isSuccess) {
                        onBytesTransferred(bytes.size.toLong())
                        writeJson(
                            output,
                            200,
                            MiniJson.obj(
                                "ok" to true,
                                "index" to chunkIndex,
                                "receivedChunks" to (chunkIndex + 1),
                            ),
                        )
                        true
                    } else if (deviceRegistry.getActiveSession(deviceId) == null) {
                        writeJson(output, 503, MiniJson.obj("error" to "Device went offline", "offline" to true))
                        true
                    } else {
                        val err = res.exceptionOrNull()
                        val code = if (err is NoSuchElementException) 404 else 400
                        writeJson(output, code, MiniJson.obj("error" to (err?.message ?: "Chunk upload failed")))
                        true
                    }
                } finally {
                    setSocketTimeoutMs(35_000)
                }
            }

            method == "POST" && subRoute == "/upload/finish" -> {
                val body = readJsonObjectBody(input, contentLength, maxBytes = 8192L)
                val uploadId = (body["uploadId"] as? String)?.trim().orEmpty()
                if (uploadId.isEmpty()) {
                    writeJson(output, 400, MiniJson.obj("error" to "Missing uploadId"))
                    return true
                }
                setSocketTimeoutMs(60_000)
                try {
                    val res = session.finishWrite(uploadId)
                    if (res.isSuccess) {
                        val entry = res.getOrThrow()
                        recordActivity("Upload", entry.name, entry.size, clientIp, deviceId, clientLabel)
                        writeJson(
                            output,
                            200,
                            MiniJson.obj(
                                "name" to entry.name,
                                "size" to entry.size,
                                "path" to entry.path,
                            ),
                        )
                    } else if (deviceRegistry.getActiveSession(deviceId) == null) {
                        writeJson(output, 503, MiniJson.obj("error" to "Device went offline", "offline" to true))
                    } else {
                        val err = res.exceptionOrNull()
                        val code = if (err is NoSuchElementException) 404 else 400
                        writeJson(output, code, MiniJson.obj("error" to (err?.message ?: "Upload finish failed")))
                    }
                } finally {
                    setSocketTimeoutMs(35_000)
                }
                true
            }

            method == "POST" && subRoute == "/upload/abort" -> {
                val body = readJsonObjectBody(input, contentLength, maxBytes = 8192L)
                val uploadId = (body["uploadId"] as? String)?.trim().orEmpty()
                if (uploadId.isNotEmpty()) {
                    session.abortWrite(uploadId)
                }
                writeJson(output, 200, MiniJson.obj("ok" to true))
                true
            }

            method == "POST" && subRoute == "/upload" -> {
                val targetRaw = query["path"] ?: "/"
                val isChunked = headers["transfer-encoding"]?.contains("chunked", ignoreCase = true) == true
                val parentDir = normalizeAndValidateRemotePath(targetRaw)
                if (parentDir == null) {
                    val keep = !isChunked && drainIfBounded(input, contentLength)
                    writeJson(output, 400, MiniJson.obj("error" to "Invalid target path"))
                    return keep
                }
                if (!session.canWritePath(parentDir)) {
                    val keep = !isChunked && drainIfBounded(input, contentLength)
                    writeJson(output, 403, MiniJson.obj("error" to "This remote location is read-only"))
                    return keep
                }
                val contentType = headers["content-type"].orEmpty()
                setSocketTimeoutMs(60_000)
                try {
                    if (contentType.startsWith("multipart/form-data", ignoreCase = true)) {
                        handleRemoteMultipartUpload(
                            deviceId = deviceId,
                            session = session,
                            targetDir = parentDir,
                            contentType = contentType,
                            contentLength = contentLength,
                            isChunked = isChunked,
                            input = input,
                            output = output,
                            clientIp = clientIp,
                            clientLabel = clientLabel,
                        )
                    } else {
                        val rawName = query["name"]
                            ?: headers["x-file-name"]?.let { decodeUrl(it) }
                            ?: "upload_${System.currentTimeMillis()}"
                        val cleanName = runCatching { VirtualStorage.sanitizeName(rawName) }.getOrNull()
                        if (cleanName == null) {
                            val keep = !isChunked && drainIfBounded(input, contentLength)
                            writeJson(output, 400, MiniJson.obj("error" to "Invalid file name"))
                            return keep
                        }
                        if (!isChunked && (contentLength < 0L || contentLength > VirtualStorage.MAX_UPLOAD_BYTES)) {
                            writeJson(output, 400, MiniJson.obj("error" to "Invalid upload size"))
                            return false
                        }
                        val uploadInput: InputStream = if (isChunked) ChunkedInputStream(input) else BoundedInputStream(input, contentLength)
                        val expectedLen = if (isChunked) -1L else contentLength
                        streamUploadToRemoteHost(
                            deviceId = deviceId,
                            session = session,
                            targetDir = parentDir,
                            cleanFileName = cleanName,
                            uploadInput = uploadInput,
                            expectedSize = expectedLen,
                            clientIp = clientIp,
                            clientLabel = clientLabel,
                            output = output,
                        )
                        true
                    }
                } finally {
                    setSocketTimeoutMs(35_000)
                }
            }

            (method == "GET" || method == "HEAD") && (subRoute == "/stream" || subRoute == "/download") -> {
                val filePath = normalizeAndValidateRemotePath(query["path"] ?: "")
                if (filePath == null || filePath == "/") {
                    writeJson(output, 400, MiniJson.obj("error" to "Invalid file path"))
                    return true
                }
                serveRemoteFile(
                    deviceId = deviceId,
                    session = session,
                    filePath = filePath,
                    rangeHeader = headers["range"],
                    headOnly = method == "HEAD",
                    asAttachment = subRoute == "/download",
                    output = output,
                    clientIp = clientIp,
                    clientLabel = clientLabel,
                    overrideFileName = query["name"],
                )
            }

            method == "GET" && subRoute == "/thumb" -> {
                val filePath = normalizeAndValidateRemotePath(query["path"] ?: "")
                if (filePath == null || filePath == "/") {
                    writeJson(output, 400, MiniJson.obj("error" to "Invalid file path"))
                    return true
                }
                withPermit(previewSemaphore, 1_500L, output) {
                    serveRemoteThumbnail(deviceId, session, filePath, output, headers["if-none-match"])
                }
            }

            method == "GET" && subRoute == "/poster" -> {
                val filePath = query["path"] ?: ""
                val nameHint = query["name"] ?: ""
                val forceRefresh = query["force"] == "1"
                servePoster(filePath, nameHint, forceRefresh, output, headers["if-none-match"])
            }

            method == "GET" && subRoute == "/render-image" -> {
                val filePath = normalizeAndValidateRemotePath(query["path"] ?: "")
                if (filePath == null || filePath == "/") {
                    writeJson(output, 400, MiniJson.obj("error" to "Invalid file path"))
                    return true
                }
                withPermit(previewSemaphore, 3_000L, output) {
                    serveRemoteRenderedImage(deviceId, session, filePath, output)
                }
            }

            method == "GET" && subRoute == "/preview" -> {
                val filePath = normalizeAndValidateRemotePath(query["path"] ?: "")
                if (filePath == null || filePath == "/") {
                    writeJson(output, 400, MiniJson.obj("error" to "Invalid file path"))
                    return true
                }
                withPermit(previewSemaphore, 3_000L, output) {
                    serveRemoteDocumentPreview(deviceId, session, filePath, output)
                }
            }

            method == "GET" && subRoute == "/preview-asset" -> {
                val filePath = normalizeAndValidateRemotePath(query["path"] ?: "")
                val entry = query["entry"] ?: ""
                if (filePath == null || filePath == "/" || entry.isBlank()) {
                    writeJson(output, 400, MiniJson.obj("error" to "Invalid parameters"))
                    return true
                }
                withPermit(previewSemaphore, 3_000L, output) {
                    serveRemotePreviewAsset(deviceId, session, filePath, entry, output)
                }
            }

            method == "GET" && subRoute == "/media-info" -> {
                val filePath = normalizeAndValidateRemotePath(query["path"] ?: "")
                if (filePath == null || filePath == "/") {
                    writeJson(output, 400, MiniJson.obj("error" to "Invalid file path"))
                    return true
                }
                serveRemoteMediaInfo(deviceId, session, filePath, output)
            }

            method == "GET" && subRoute == "/audio-stream" -> {
                val filePath = normalizeAndValidateRemotePath(query["path"] ?: "")
                if (filePath == null || filePath == "/") {
                    writeJson(output, 400, MiniJson.obj("error" to "Invalid file path"))
                    return true
                }
                val trackIndex = query["track"]?.toIntOrNull()
                val trackNumber = query["trackNum"]?.toLongOrNull()
                val audioOrdinal = query["ordinal"]?.toIntOrNull()
                val startSec = query["t"]?.toDoubleOrNull()?.coerceAtLeast(0.0) ?: 0.0
                withPermit(audioHlsSemaphore, 3_000L, output) {
                    serveRemoteAudioStream(deviceId, session, filePath, trackIndex, trackNumber, audioOrdinal, startSec, output, clientIp, clientLabel)
                }
            }

            method == "GET" && subRoute == "/video-compat" -> {
                val filePath = normalizeAndValidateRemotePath(query["path"] ?: "")
                if (filePath == null || filePath == "/") {
                    writeJson(output, 400, MiniJson.obj("error" to "Invalid file path"))
                    return true
                }
                val startSec = query["t"]?.toDoubleOrNull()?.coerceAtLeast(0.0) ?: 0.0
                withPermit(transcodeVideoSemaphore, 3_000L, output) {
                    serveRemoteVideoCompat(deviceId, session, filePath, startSec, output, clientIp, clientLabel)
                }
            }

            method == "GET" && subRoute == "/subtitles" -> {
                val filePath = normalizeAndValidateRemotePath(query["path"] ?: "")
                if (filePath == null || filePath == "/") {
                    writeJson(output, 400, MiniJson.obj("error" to "Invalid file path"))
                    return true
                }
                val rawSubPath = query["subPath"]
                val cleanSubPath = if (!rawSubPath.isNullOrBlank()) {
                    normalizeAndValidateRemotePath(rawSubPath)?.takeIf { it != "/" } ?: run {
                        writeJson(output, 400, MiniJson.obj("error" to "Invalid subtitle path"))
                        return true
                    }
                } else {
                    null
                }
                val trackNum = query["track"]?.toLongOrNull()
                serveRemoteSubtitles(deviceId, session, filePath, trackNum, cleanSubPath, output)
            }

            method == "GET" && subRoute == "/playback-info" -> {
                val filePath = normalizeAndValidateRemotePath(query["path"] ?: "")
                if (filePath == null || filePath == "/") {
                    writeJson(output, 400, MiniJson.obj("error" to "Invalid file path"))
                    return true
                }
                serveRemotePlaybackInfo(deviceId, session, filePath, query, output)
            }

            method == "GET" && subRoute == "/hls/playlist.m3u8" -> {
                val filePath = normalizeAndValidateRemotePath(query["path"] ?: "")
                if (filePath == null || filePath == "/") {
                    writeJson(output, 400, MiniJson.obj("error" to "Invalid file path"))
                    return true
                }
                serveRemoteHlsPlaylist(deviceId, session, filePath, query, output)
            }

            method == "GET" && subRoute == "/hls/init.mp4" -> {
                val filePath = normalizeAndValidateRemotePath(query["path"] ?: "")
                if (filePath == null || filePath == "/") {
                    writeJson(output, 400, MiniJson.obj("error" to "Invalid file path"))
                    return true
                }
                withPermit(audioHlsSemaphore, 6_000L, output) {
                    serveRemoteHlsInit(deviceId, session, filePath, query, output)
                }
            }

            method == "GET" && subRoute == "/hls/seg.m4s" -> {
                val filePath = normalizeAndValidateRemotePath(query["path"] ?: "")
                if (filePath == null || filePath == "/") {
                    writeJson(output, 400, MiniJson.obj("error" to "Invalid file path"))
                    return true
                }
                withPermit(audioHlsSemaphore, 8_000L, output) {
                    serveRemoteHlsSegment(deviceId, session, filePath, query, output, clientIp, clientLabel)
                }
            }

            (method == "GET" || method == "HEAD" || method == "POST") && subRoute == "/zip" -> {
                val (split, overrideName) = if (method == "POST") {
                    readZipPostParams(input, contentLength, headers["content-type"], query["name"])
                } else {
                    val rawPaths = query["paths"] ?: query["path"] ?: ""
                    rawPaths.split('|').filter { it.isNotBlank() }.take(500) to query["name"]
                }
                val validPaths = split.mapNotNull { p ->
                    normalizeAndValidateRemotePath(p)?.takeIf { it != "/" }
                }
                if (split.isEmpty() || validPaths.size != split.size || validPaths.size > 500) {
                    writeJson(output, 400, MiniJson.obj("error" to "Invalid ZIP paths"))
                    return true
                }
                withPermit(zipSemaphore, 3_000L, output) {
                    serveRemoteZip(deviceId, session, validPaths, output, clientIp, clientLabel, overrideFileName = overrideName)
                }
            }

            else -> {
                val keep = method != "POST" || drainIfBounded(input, contentLength)
                writeJson(output, 404, MiniJson.obj("error" to "Not found"))
                keep
            }
        }
    }

    private fun handleRemoteMultipartUpload(
        deviceId: String,
        session: RemoteHostSession,
        targetDir: String,
        contentType: String,
        contentLength: Long,
        isChunked: Boolean,
        input: InputStream,
        output: OutputStream,
        clientIp: String,
        clientLabel: String,
    ): Boolean {
        val boundary = contentType.split(';')
            .map { it.trim() }
            .firstOrNull { it.startsWith("boundary=", ignoreCase = true) }
            ?.substringAfter('=')
            ?.trim('"')
        if (boundary.isNullOrBlank() || (!isChunked && contentLength <= 0L)) {
            if (!isChunked) drainBody(input, contentLength)
            writeJson(output, 400, MiniJson.obj("error" to "Missing multipart boundary"))
            return !isChunked
        }
        if (!isChunked && contentLength > VirtualStorage.MAX_UPLOAD_BYTES) {
            drainBody(input, contentLength)
            writeJson(output, 400, MiniJson.obj("error" to "Upload exceeds maximum size limit"))
            return true
        }
        val bounded = if (isChunked) null else BoundedInputStream(input, contentLength)
        val bodyStream: InputStream = if (isChunked) ChunkedInputStream(input) else bounded!!

        val headerBuf = ByteArray(64 * 1024)
        var readTotal = 0
        var headerEnd = -1
        val separator = "\r\n\r\n".toByteArray(Charsets.ISO_8859_1)
        while (readTotal < headerBuf.size) {
            val n = bodyStream.read(headerBuf, readTotal, headerBuf.size - readTotal)
            if (n <= 0) break
            readTotal += n
            val scanFrom = (readTotal - n - 3).coerceAtLeast(0)
            for (idx in scanFrom..(readTotal - separator.size)) {
                if (headerBuf[idx] == separator[0] &&
                    headerBuf[idx + 1] == separator[1] &&
                    headerBuf[idx + 2] == separator[2] &&
                    headerBuf[idx + 3] == separator[3]
                ) {
                    headerEnd = idx
                    break
                }
            }
            if (headerEnd >= 0) break
        }
        if (headerEnd < 0) {
            bounded?.drainRemaining()
            writeJson(output, 400, MiniJson.obj("error" to "Malformed multipart part"))
            return !isChunked
        }
        val preambleAndHeaders = String(headerBuf, 0, headerEnd, Charsets.ISO_8859_1)
        val delimiter = "--$boundary"
        val partStart = preambleAndHeaders.indexOf(delimiter)
        if (partStart < 0) {
            bounded?.drainRemaining()
            writeJson(output, 400, MiniJson.obj("error" to "Invalid multipart payload"))
            return !isChunked
        }
        val partHeaders = preambleAndHeaders.substring(partStart + delimiter.length)
        val fileNameMatch = Regex("filename=\"([^\"]+)\"").find(partHeaders)
        val rawFileName = fileNameMatch?.groupValues?.getOrNull(1) ?: "upload_${System.currentTimeMillis()}"
        val cleanName = runCatching { VirtualStorage.sanitizeName(rawFileName) }.getOrNull()
        if (cleanName == null) {
            bounded?.drainRemaining()
            writeJson(output, 400, MiniJson.obj("error" to "Invalid file name"))
            return !isChunked
        }

        val dataStart = headerEnd + separator.size
        val initialPrefix = if (readTotal > dataStart) {
            headerBuf.copyOfRange(dataStart, readTotal)
        } else {
            ByteArray(0)
        }
        val partInput = MultipartPartInputStream(
            source = bodyStream,
            initialPrefix = initialPrefix,
            boundary = boundary,
        )
        streamUploadToRemoteHost(
            deviceId = deviceId,
            session = session,
            targetDir = targetDir,
            cleanFileName = cleanName,
            uploadInput = partInput,
            expectedSize = -1L,
            clientIp = clientIp,
            clientLabel = clientLabel,
            output = output,
        )
        bounded?.drainRemaining() ?: run {
            val trash = ByteArray(4096)
            while (bodyStream.read(trash) > 0) { /* drain chunked epilogue */ }
        }
        return true
    }

    private fun streamUploadToRemoteHost(
        deviceId: String,
        session: RemoteHostSession,
        targetDir: String,
        cleanFileName: String,
        uploadInput: InputStream,
        expectedSize: Long,
        clientIp: String,
        clientLabel: String,
        output: OutputStream,
    ) {
        val initRes = session.initWrite(targetDir, cleanFileName, expectedSize.coerceAtLeast(0L), System.currentTimeMillis())
        if (initRes.isFailure) {
            val err = initRes.exceptionOrNull()
            if (deviceRegistry.getActiveSession(deviceId) == null) {
                writeJson(output, 503, MiniJson.obj("error" to "Device went offline", "offline" to true))
            } else {
                val msg = err?.message ?: "Upload init failed"
                val code = if (msg.contains("read-only", ignoreCase = true)) 403 else 400
                writeJson(output, code, MiniJson.obj("error" to msg))
            }
            return
        }
        val info = initRes.getOrThrow()
        val sliceCap = info.chunkSize.coerceIn(256 * 1024, 4 * 1024 * 1024)
        val buf = ByteArray(sliceCap)
        var offset = 0L
        var aborted = false
        try {
            while (true) {
                var filled = 0
                while (filled < buf.size) {
                    val n = uploadInput.read(buf, filled, buf.size - filled)
                    if (n <= 0) break
                    filled += n
                }
                if (filled == 0) break
                val slice = if (filled == buf.size) buf else buf.copyOf(filled)
                val wr = session.writeChunk(info.writeId, offset, slice)
                if (wr.isFailure) {
                    aborted = true
                    session.abortWrite(info.writeId)
                    val msg = wr.exceptionOrNull()?.message ?: "Chunk write failed"
                    val code = if (deviceRegistry.getActiveSession(deviceId) == null) 503 else 400
                    writeJson(output, code, MiniJson.obj("error" to msg))
                    return
                }
                offset += filled
                onBytesTransferred(filled.toLong())
            }
            val fin = session.finishWrite(info.writeId)
            if (fin.isSuccess) {
                val entry = fin.getOrThrow()
                recordActivity("Upload", entry.name, entry.size, clientIp, deviceId, clientLabel)
                writeJson(output, 200, MiniJson.obj("name" to entry.name, "size" to entry.size, "path" to entry.path))
            } else {
                val msg = fin.exceptionOrNull()?.message ?: "Upload finish failed"
                val code = if (deviceRegistry.getActiveSession(deviceId) == null) 503 else 400
                writeJson(output, code, MiniJson.obj("error" to msg))
            }
        } catch (t: Throwable) {
            if (!aborted) runCatching { session.abortWrite(info.writeId) }
            val code = if (deviceRegistry.getActiveSession(deviceId) == null) 503 else 400
            writeJson(output, code, MiniJson.obj("error" to (t.message ?: "Upload interrupted")))
        }
    }

    private fun respondRemoteNotFoundOrOffline(deviceId: String, output: OutputStream, msg: String = "File not found"): Boolean {
        if (deviceRegistry.getActiveSession(deviceId) == null) {
            writeJson(output, 503, MiniJson.obj("error" to "Device is offline", "offline" to true))
        } else {
            writeJson(output, 404, MiniJson.obj("error" to msg))
        }
        return true
    }

    private class RemoteRangeInputStream(
        private val session: RemoteHostSession,
        private val filePath: String,
        private val totalLength: Long,
        startOffset: Long = 0L,
    ) : InputStream() {
        private var pos = startOffset.coerceAtLeast(0L)
        private var buf: ByteArray? = null
        private var bufOffset = 0
        private var firstSlab = true
        private val single = ByteArray(1)

        override fun read(): Int {
            val n = read(single, 0, 1)
            return if (n == -1) -1 else single[0].toInt() and 0xFF
        }

        override fun read(b: ByteArray, off: Int, len: Int): Int {
            if (len == 0) return 0
            if (pos >= totalLength) return -1
            var active = buf
            if (active == null || bufOffset >= active.size) {
                val remaining = totalLength - pos
                val slabCap = if (firstSlab) 256L * 1024L else 1024L * 1024L
                firstSlab = false
                val toFetch = minOf(remaining, slabCap)
                val fetched = session.readRange(filePath, pos, pos + toFetch - 1L)
                    ?: throw IOException("Remote device went offline")
                if (fetched.isEmpty()) return -1
                active = fetched
                buf = fetched
                bufOffset = 0
            }
            val avail = active.size - bufOffset
            val toCopy = minOf(len, avail)
            System.arraycopy(active, bufOffset, b, off, toCopy)
            bufOffset += toCopy
            pos += toCopy
            return toCopy
        }

        override fun skip(n: Long): Long {
            if (n <= 0L || pos >= totalLength) return 0L
            val actual = minOf(n, totalLength - pos)
            val active = buf
            if (active != null) {
                val availInBuf = (active.size - bufOffset).toLong()
                if (actual < availInBuf) {
                    bufOffset += actual.toInt()
                } else {
                    buf = null
                    bufOffset = 0
                }
            }
            pos += actual
            return actual
        }
    }

    private fun serveRemoteFile(
        deviceId: String,
        session: RemoteHostSession,
        filePath: String,
        rangeHeader: String?,
        headOnly: Boolean,
        asAttachment: Boolean,
        output: OutputStream,
        clientIp: String,
        clientLabel: String = "",
        overrideFileName: String? = null,
    ): Boolean {
        val meta = session.stat(filePath)
        if (meta == null || meta.isDirectory) {
            return respondRemoteNotFoundOrOffline(deviceId, output)
        }
        val actionLabel = if (asAttachment) "Download" else "Stream"
        val total = meta.size
        val mime = meta.mimeType.ifBlank { "application/octet-stream" }
        val resolvedName = if (asAttachment && !overrideFileName.isNullOrBlank()) {
            overrideFileName.trim()
        } else {
            meta.name
        }
        val cleanHeaderName = sanitizeHeaderFileName(resolvedName).ifBlank { sanitizeHeaderFileName(meta.name) }
        val encodedName = URLEncoder.encode(resolvedName, "UTF-8").replace("+", "%20")
        val activeWeb = !asAttachment && isActiveWebContent(meta.name, mime)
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
        if (activeWeb) {
            sb.append("Content-Security-Policy: sandbox; default-src 'none'\r\n")
        }
        sb.append("Cache-Control: no-cache\r\n")
        appendSecurityHeaders(sb, frameOptions = if (asAttachment || activeWeb) "DENY" else "SAMEORIGIN")
        sb.append("\r\n")
        output.write(sb.toString().toByteArray(Charsets.US_ASCII))
        output.flush()

        if (!headOnly && contentLen > 0L) {
            var pos = start
            var remaining = contentLen
            var batchedBytes = 0L
            data class QueuedSlab(
                val reqId: Int,
                val fut: java.util.concurrent.CompletableFuture<WebSocketHostSession.PooledSlab?>,
            )
            val slabQueue = java.util.ArrayDeque<QueuedSlab>(16)
            try {
                if (!asAttachment && parsedRange != null && contentLen <= 2L * 1024L * 1024L) {
                    // Route exact media probe/seek range through RemoteFileBlockCache so repeated
                    // browser probes and adjacent reads reuse cached blocks + sequential lookahead.
                    val bytes = remoteMediaBridge.readCachedRange(deviceId, session, filePath, meta, pos, contentLen.toInt())
                        ?: throw IOException("Remote device stream interrupted")
                    val toWrite = minOf(bytes.size.toLong(), remaining).toInt()
                    if (toWrite > 0) {
                        output.write(bytes, 0, toWrite)
                        output.flush()
                        batchedBytes += toWrite
                    }
                } else if (!asAttachment) {
                    // Open-ended / large media range stream (DirectPlay seek & playback):
                    // align every write to a single 512 KB cache block boundary and flush the first chunk immediately
                    // so <video> begins decoding after 1 RTT while sequential lookahead pipelines in background.
                    val blockSz = RemoteMediaBridge.RemoteFileBlockCache.BLOCK_SIZE
                    var firstChunkFlushed = false
                    while (remaining > 0L) {
                        val toBoundary = blockSz - (pos % blockSz)
                        val maxFirst = if (!firstChunkFlushed) minOf(toBoundary, 256L * 1024L) else toBoundary
                        val curSlab = minOf(remaining, maxFirst).toInt()
                        val bytes = remoteMediaBridge.readCachedRange(deviceId, session, filePath, meta, pos, curSlab)
                            ?: throw IOException("Remote device stream interrupted")
                        if (bytes.isEmpty()) break
                        val toWrite = minOf(bytes.size.toLong(), remaining).toInt()
                        output.write(bytes, 0, toWrite)
                        output.flush()
                        firstChunkFlushed = true
                        pos += toWrite
                        remaining -= toWrite
                        batchedBytes += toWrite
                        if (batchedBytes >= 1024L * 1024L) {
                            recordServedBytes(deviceId, batchedBytes, clientIp, clientLabel, actionLabel, meta.name)
                            batchedBytes = 0L
                        }
                    }
                } else {
                    // Explicit attachment download: sliding 1 MB urgent pipelining across WS data lanes
                    // (up to 16 MB in flight) for 4x faster TTFT, minimal head-of-line blocking, and zero GC churn.
                    val wsSession = session as? WebSocketHostSession
                    val slabSize = WebSocketHostSession.POOL_SLAB_SIZE.toLong()
                    val prefetchDepth = when {
                        contentLen >= 32L * 1024L * 1024L -> 16
                        contentLen >= 8L * 1024L * 1024L -> 12
                        else -> 8
                    }
                    val targetEnd = start + contentLen
                    var prefetchPos = pos
                    fun enqueuePrefetch() {
                        while (slabQueue.size < prefetchDepth && prefetchPos < targetEnd) {
                            val curSlab = minOf(targetEnd - prefetchPos, slabSize)
                            val (reqId, fut) = if (wsSession != null) {
                                wsSession.readRangePooledAsyncWithId(
                                    filePath,
                                    prefetchPos,
                                    prefetchPos + curSlab - 1L,
                                    urgent = true,
                                )
                            } else {
                                val (id, byteFut) = session.readRangeAsyncWithId(
                                    filePath,
                                    prefetchPos,
                                    prefetchPos + curSlab - 1L,
                                    urgent = true,
                                )
                                id to byteFut.thenApply { arr ->
                                    arr?.let { WebSocketHostSession.PooledSlab(it, it.size, pooled = false) }
                                }
                            }
                            slabQueue.addLast(QueuedSlab(reqId, fut))
                            prefetchPos += curSlab
                        }
                    }
                    enqueuePrefetch()
                    val limitEnabled = bandwidthLimiter.isLimited()
                    while (remaining > 0L && slabQueue.isNotEmpty()) {
                        val head = slabQueue.removeFirst()
                        enqueuePrefetch()
                        val slab = runCatching {
                            head.fut.get(25_000L, TimeUnit.MILLISECONDS)
                        }.getOrNull() ?: run {
                            head.fut.cancel(false)
                            head.fut.thenAccept { it?.release() }
                            throw IOException("Remote device stream interrupted")
                        }
                        try {
                            if (slab.length <= 0) break
                            val toWrite = minOf(slab.length.toLong(), remaining).toInt()
                            if (limitEnabled || bandwidthLimiter.isLimited()) {
                                var off = 0
                                var left = toWrite
                                while (left > 0) {
                                    val part = bandwidthLimiter.sliceSize(left.toLong(), left)
                                    bandwidthLimiter.acquire(part.toLong())
                                    output.write(slab.bytes, off, part)
                                    off += part
                                    left -= part
                                }
                            } else {
                                output.write(slab.bytes, 0, toWrite)
                            }
                            pos += toWrite
                            remaining -= toWrite
                            batchedBytes += toWrite
                            if (batchedBytes >= 4L * 1024L * 1024L) {
                                recordServedBytes(deviceId, batchedBytes, clientIp, clientLabel, actionLabel, meta.name)
                                batchedBytes = 0L
                            }
                        } finally {
                            slab.release()
                        }
                    }
                }
            } finally {
                if (slabQueue.isNotEmpty()) {
                    val cancelIds = ArrayList<Int>(slabQueue.size)
                    while (slabQueue.isNotEmpty()) {
                        val q = slabQueue.removeFirst()
                        q.fut.cancel(false)
                        q.fut.thenAccept { it?.release() }
                        if (q.reqId > 0) cancelIds.add(q.reqId)
                    }
                    if (cancelIds.isNotEmpty()) {
                        runCatching { session.cancelReadRequests(cancelIds) }
                    }
                }
                if (batchedBytes > 0L) {
                    recordServedBytes(deviceId, batchedBytes, clientIp, clientLabel, actionLabel, meta.name)
                }
            }
            if (start == 0L) {
                recordActivity(
                    actionLabel,
                    meta.name,
                    contentLen,
                    clientIp,
                    deviceId,
                    clientLabel,
                )
            }
        }
        return true
    }

    private fun serveRemoteThumbnail(
        deviceId: String,
        session: RemoteHostSession,
        filePath: String,
        output: OutputStream,
        ifNoneMatch: String? = null,
    ): Boolean {
        val meta = session.stat(filePath)
        if (meta == null || meta.isDirectory) {
            return respondRemoteNotFoundOrOffline(deviceId, output, "Not found")
        }
        val cacheKey = "r|$deviceId|${meta.path}|${meta.lastModified}|${meta.size}"
        val digest = thumbDigestHex(cacheKey)
        val etag = "\"${digest.take(24)}\""
        if (etagMatches(ifNoneMatch, etag) && hasCachedThumbnail(cacheKey, digest)) {
            writeNotModified(output, etag)
            return true
        }
        val cached = readCachedThumbnail(cacheKey, digest)
        if (cached != null) {
            writeBytesResponse(
                output,
                200,
                "OK",
                "image/jpeg",
                cached,
                mapOf("Cache-Control" to "private, max-age=86400", "ETag" to etag),
            )
            return true
        }
        val generated = runCatching {
            thumbGenerator { RemoteRangeInputStream(session, filePath, meta.size) }
        }.getOrNull()
        if (generated != null && generated.isNotEmpty()) {
            writeCachedThumbnail(cacheKey, digest, generated)
            writeBytesResponse(
                output,
                200,
                "OK",
                "image/jpeg",
                generated,
                mapOf("Cache-Control" to "private, max-age=86400", "ETag" to etag),
            )
            return true
        }
        if (meta.mediaKind.equals(MediaKind.IMAGE.name, ignoreCase = true)) {
            return serveRemoteFile(
                deviceId = deviceId,
                session = session,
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

    private fun serveRemoteRenderedImage(
        deviceId: String,
        session: RemoteHostSession,
        filePath: String,
        output: OutputStream,
    ): Boolean {
        val meta = session.stat(filePath)
        if (meta == null || meta.isDirectory) {
            return respondRemoteNotFoundOrOffline(deviceId, output, "Not found")
        }
        val jpeg = runCatching {
            ImageThumbnailer.renderFullJpeg(openStream = { RemoteRangeInputStream(session, filePath, meta.size) })
        }.getOrNull()
        if (jpeg != null && jpeg.isNotEmpty()) {
            writeBytesResponse(output, 200, "OK", "image/jpeg", jpeg, mapOf("Cache-Control" to "private, max-age=120"))
            return true
        }
        return serveRemoteFile(
            deviceId = deviceId,
            session = session,
            filePath = filePath,
            rangeHeader = null,
            headOnly = false,
            asAttachment = false,
            output = output,
            clientIp = "render-image",
        )
    }

    private fun serveRemoteDocumentPreview(
        deviceId: String,
        session: RemoteHostSession,
        filePath: String,
        output: OutputStream,
    ): Boolean {
        val meta = session.stat(filePath)
        if (meta == null || meta.isDirectory) {
            return respondRemoteNotFoundOrOffline(deviceId, output, "Not found")
        }
        val html = runCatching {
            DocumentPreviewer.buildPreviewHtml(
                virtualPath = filePath,
                fileName = meta.name,
                openStream = { RemoteRangeInputStream(session, filePath, meta.size) },
                assetBaseUrl = "/api/d/$deviceId/preview-asset",
            )
        }.getOrNull()
        if (html == null) {
            return respondRemoteNotFoundOrOffline(deviceId, output, "Preview unavailable")
        }
        writeBytesResponse(
            output,
            200,
            "OK",
            "text/html; charset=utf-8",
            html.toByteArray(Charsets.UTF_8),
            extraHeaders = mapOf(
                "X-Frame-Options" to "SAMEORIGIN",
                "Content-Security-Policy" to "default-src 'none'; script-src ${DocumentPreviewer.SCRIPT_CSP_SOURCE}; style-src 'unsafe-inline'; img-src 'self' data: blob:; frame-ancestors 'self'",
            ),
        )
        return true
    }

    private fun serveRemotePreviewAsset(
        deviceId: String,
        session: RemoteHostSession,
        filePath: String,
        entryName: String,
        output: OutputStream,
    ): Boolean {
        val meta = session.stat(filePath)
        if (meta == null || meta.isDirectory) {
            return respondRemoteNotFoundOrOffline(deviceId, output, "Not found")
        }
        val asset = runCatching {
            DocumentPreviewer.extractArchiveAsset(entryName) { RemoteRangeInputStream(session, filePath, meta.size) }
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
            mapOf(
                "Cache-Control" to "private, max-age=300",
                "Content-Security-Policy" to "sandbox; default-src 'none'",
            ),
        )
        return true
    }

    private fun serveRemoteMediaInfo(
        deviceId: String,
        session: RemoteHostSession,
        filePath: String,
        output: OutputStream,
    ): Boolean {
        val meta = session.stat(filePath)
        if (meta == null || meta.isDirectory) {
            return respondRemoteNotFoundOrOffline(deviceId, output, "Not found")
        }
        val info = remoteMediaBridge.inspect(deviceId, session, filePath)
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

    private fun serveRemotePlaybackInfo(
        deviceId: String,
        session: RemoteHostSession,
        filePath: String,
        query: Map<String, String>,
        output: OutputStream,
    ): Boolean {
        val meta = session.stat(filePath)
        if (meta == null || meta.isDirectory) {
            return respondRemoteNotFoundOrOffline(deviceId, output, "Not found")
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
        val planned = remoteMediaBridge.planPlayback(deviceId, session, filePath, caps)
        if (planned == null) {
            if (deviceRegistry.getActiveSession(deviceId) == null) {
                writeJson(output, 503, MiniJson.obj("error" to "Device went offline", "offline" to true))
                return true
            }
            writeJson(
                output,
                200,
                MiniJson.obj(
                    "mode" to "DirectPlay",
                    "reason" to "Direct Play",
                    "mimeCodec" to "",
                    "videoCodec" to "",
                    "videoMime" to meta.mimeType,
                    "videoBitDepth" to 8,
                    "selectedAudioOrdinal" to -1,
                    "copyAudioDirectly" to false,
                    "durationMs" to 0L,
                    "width" to 0,
                    "height" to 0,
                    "streamUrl" to "/api/d/$deviceId/stream?path=$encPath",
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
        val startSec = (query["t"]?.toDoubleOrNull() ?: 0.0).coerceAtLeast(0.0)
        val segments = if (plan.mode != PlaybackMode.DIRECT_PLAY) {
            remoteMediaBridge.getSegments(deviceId, session, filePath).also { segs ->
                if (plan.mode == PlaybackMode.REMUX && segs.isNotEmpty()) {
                    remoteMediaBridge.prewarmRemuxStartup(
                        deviceId = deviceId,
                        session = session,
                        filePath = filePath,
                        startSec = startSec,
                        audioOrdinal = plan.selectedAudioOrdinal,
                        copyAudioDirectly = plan.copyAudioDirectly,
                        segments = segs,
                    )
                }
            }
        } else {
            remoteMediaBridge.warmDirectPlayHead(deviceId, session, filePath)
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
                "streamUrl" to "/api/d/$deviceId/stream?path=$encPath",
                "initUrl" to "/api/d/$deviceId/hls/init.mp4?$commonParams",
                "segBaseUrl" to "/api/d/$deviceId/hls/seg.m4s?$commonParams",
                "hlsUrl" to "/api/d/$deviceId/hls/playlist.m3u8?$commonParams",
                "segStartsSec" to MiniJson.RawJson(segStartsJson),
                "segEndsSec" to MiniJson.RawJson(segEndsJson),
                "audioTracks" to MiniJson.RawJson(tracksJson),
                "subtitles" to MiniJson.RawJson(subsJson),
                "chapters" to MiniJson.RawJson(chaptersJson),
            ),
        )
        return true
    }

    private fun serveRemoteHlsPlaylist(
        deviceId: String,
        session: RemoteHostSession,
        filePath: String,
        query: Map<String, String>,
        output: OutputStream,
    ): Boolean {
        val meta = session.stat(filePath)
        if (meta == null || meta.isDirectory) {
            return respondRemoteNotFoundOrOffline(deviceId, output, "Media unavailable")
        }
        val mode = parsePlaybackModeParam(query["mode"])
        val audioOrd = query["audioTrack"]?.toIntOrNull() ?: -1
        val copyInt = if (parseBoolParam(query["copyAudio"], default = false)) 1 else 0
        val delayMs = (query["delayMs"]?.toIntOrNull() ?: 0).coerceIn(-5000, 5000)
        val segments = remoteMediaBridge.getSegments(deviceId, session, filePath)
        if (segments.isEmpty()) {
            return respondRemoteNotFoundOrOffline(deviceId, output, "No segments available")
        }
        val encPath = URLEncoder.encode(filePath, "UTF-8")
        val commonParams = "path=$encPath&mode=${mode.name}&audioTrack=$audioOrd&copyAudio=$copyInt"
        val initUrl = "/api/d/$deviceId/hls/init.mp4?$commonParams"
        val playlist = MediaSegmentIndex.buildHlsPlaylist(
            segments = segments,
            initUrl = initUrl,
            segUrlTemplate = { seq -> "/api/d/$deviceId/hls/seg.m4s?$commonParams&delayMs=$delayMs&seq=$seq" },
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

    private fun serveRemoteHlsInit(
        deviceId: String,
        session: RemoteHostSession,
        filePath: String,
        query: Map<String, String>,
        output: OutputStream,
    ): Boolean {
        val mode = parsePlaybackModeParam(query["mode"])
        val audioOrd = query["audioTrack"]?.toIntOrNull() ?: -1
        val copyAudio = parseBoolParam(query["copyAudio"], default = false)
        val startSeq = (query["startSeq"]?.toIntOrNull() ?: 0).coerceAtLeast(0)
        val initBytes = remoteMediaBridge.buildFmp4Init(deviceId, session, filePath, mode, audioOrd, copyAudio, startSeq = startSeq)
        if (initBytes == null || initBytes.isEmpty()) {
            if (deviceRegistry.getActiveSession(deviceId) == null) {
                writeJson(output, 503, MiniJson.obj("error" to "Device went offline", "offline" to true))
            } else {
                writeJson(output, 415, MiniJson.obj("error" to "Could not build init segment"))
            }
            return true
        }
        writeBytesResponse(output, 200, "OK", "video/mp4", initBytes)
        return true
    }

    private fun serveRemoteHlsSegment(
        deviceId: String,
        session: RemoteHostSession,
        filePath: String,
        query: Map<String, String>,
        output: OutputStream,
        clientIp: String = "",
        clientLabel: String = "",
    ): Boolean {
        val seq = (query["seq"]?.toIntOrNull() ?: 0).coerceAtLeast(0)
        val mode = parsePlaybackModeParam(query["mode"])
        val audioOrd = query["audioTrack"]?.toIntOrNull() ?: -1
        val copyAudio = parseBoolParam(query["copyAudio"], default = false)
        val delayMs = (query["delayMs"]?.toIntOrNull() ?: 0).coerceIn(-5000, 5000)
        remoteMediaBridge.noteRequestedSegment(deviceId, session, filePath, seq)
        val segBytes = remoteMediaBridge.buildFmp4Segment(deviceId, session, filePath, seq, mode, audioOrd, copyAudio, delayMs)
        if (segBytes == null || segBytes.isEmpty()) {
            if (deviceRegistry.getActiveSession(deviceId) == null) {
                writeJson(output, 503, MiniJson.obj("error" to "Device went offline", "offline" to true))
            } else {
                writeJson(output, 404, MiniJson.obj("error" to "Segment unavailable"))
            }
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
        val name = filePath.substringAfterLast('/').ifBlank { "media" }
        recordServedBytes(deviceId, segBytes.size.toLong(), clientIp, clientLabel, "Stream", name)
        if (seq == 0 && clientIp.isNotBlank()) {
            recordActivity("Stream", name, segBytes.size.toLong(), clientIp, deviceId, clientLabel)
        }
        return true
    }

    private fun serveRemoteSubtitles(
        deviceId: String,
        session: RemoteHostSession,
        filePath: String,
        trackNumber: Long?,
        externalSubPath: String?,
        output: OutputStream,
    ): Boolean {
        val vtt = remoteMediaBridge.extractSubtitlesAsVtt(deviceId, session, filePath, trackNumber, externalSubPath)
        if (vtt == null) {
            if (deviceRegistry.getActiveSession(deviceId) == null) {
                writeJson(output, 503, MiniJson.obj("error" to "Device went offline", "offline" to true))
            } else {
                writeJson(output, 404, MiniJson.obj("error" to "Subtitle track not found"))
            }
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

    private fun serveRemoteAudioStream(
        deviceId: String,
        session: RemoteHostSession,
        filePath: String,
        trackIndex: Int?,
        trackNumber: Long?,
        audioOrdinal: Int?,
        startSec: Double,
        output: OutputStream,
        clientIp: String = "",
        clientLabel: String = "",
    ): Boolean {
        val mediaName = filePath.substringAfterLast('/').ifBlank { "audio" }
        var headerSent = false
        var bytesSinceFlush = 0
        var batchedBytes = 0L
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
                batchedBytes += written
                if (batchedBytes >= 1024L * 1024L) {
                    recordServedBytes(deviceId, batchedBytes, clientIp, clientLabel, "Stream", mediaName)
                    batchedBytes = 0L
                }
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
        val ok = remoteMediaBridge.streamAudioAsWav(
            deviceId = deviceId,
            session = session,
            filePath = filePath,
            trackIndex = trackIndex,
            startSeconds = startSec,
            output = lazyHttpOut,
            trackNumber = trackNumber,
            audioOrdinal = audioOrdinal,
        )
        if (batchedBytes > 0L) {
            recordServedBytes(deviceId, batchedBytes, clientIp, clientLabel, "Stream", mediaName)
            batchedBytes = 0L
        }
        if (headerSent) {
            runCatching { output.flush() }
        }
        if (!headerSent && !ok) {
            if (deviceRegistry.getActiveSession(deviceId) == null) {
                writeJson(output, 503, MiniJson.obj("error" to "Device went offline", "offline" to true))
            } else {
                writeJson(output, 415, MiniJson.obj("error" to "Unsupported audio track"))
            }
            return true
        }
        return false
    }

    private fun serveRemoteVideoCompat(
        deviceId: String,
        session: RemoteHostSession,
        filePath: String,
        startSec: Double,
        output: OutputStream,
        clientIp: String = "",
        clientLabel: String = "",
    ): Boolean {
        val mediaName = filePath.substringAfterLast('/').ifBlank { "video" }
        var headerSent = false
        var bytesSinceFlush = 0
        var batchedBytes = 0L
        var recordedStart = false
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
                    if (startSec <= 0.0 && !recordedStart && clientIp.isNotBlank()) {
                        recordedStart = true
                        recordActivity("Stream", mediaName, 0L, clientIp, deviceId, clientLabel)
                    }
                }
            }

            override fun write(b: Int) {
                ensureHeader()
                output.write(b)
                bytesSinceFlush++
                batchedBytes++
                if (batchedBytes >= 1024L * 1024L) {
                    recordServedBytes(deviceId, batchedBytes, clientIp, clientLabel, "Stream", mediaName)
                    batchedBytes = 0L
                }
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
                batchedBytes += len
                if (batchedBytes >= 1024L * 1024L) {
                    recordServedBytes(deviceId, batchedBytes, clientIp, clientLabel, "Stream", mediaName)
                    batchedBytes = 0L
                }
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
        val ok = remoteMediaBridge.streamCompatVideoAsWebm(deviceId, session, filePath, startSec, lazyHttpOut)
        if (batchedBytes > 0L) {
            recordServedBytes(deviceId, batchedBytes, clientIp, clientLabel, "Stream", mediaName)
            batchedBytes = 0L
        }
        if (headerSent) runCatching { output.flush() }
        if (!headerSent && !ok) {
            if (deviceRegistry.getActiveSession(deviceId) == null) {
                writeJson(output, 503, MiniJson.obj("error" to "Device went offline", "offline" to true))
            } else {
                writeJson(output, 415, MiniJson.obj("error" to "Unsupported video format"))
            }
            return true
        }
        return false
    }

    private fun serveRemoteZip(
        deviceId: String,
        session: RemoteHostSession,
        paths: List<String>,
        output: OutputStream,
        clientIp: String,
        clientLabel: String = "",
        overrideFileName: String? = null,
    ): Boolean {
        val firstStat = session.stat(paths.first())
            ?: return respondRemoteNotFoundOrOffline(deviceId, output, "File not found")
        val rawDefault = if (paths.size == 1) firstStat.name else "Remote_Files"
        val customBase = overrideFileName?.trim()?.removeSuffix(".zip")?.removeSuffix(".ZIP")?.takeIf { it.isNotBlank() }
        val baseName = customBase ?: rawDefault
        val safeName = sanitizeHeaderFileName(baseName).ifBlank { "Remote_Files" }
        val encodedZipName = URLEncoder.encode("$baseName.zip", "UTF-8").replace("+", "%20")
        val sb = StringBuilder()
        sb.append("HTTP/1.1 200 OK\r\n")
        sb.append("Content-Type: application/zip\r\n")
        sb.append("Content-Disposition: attachment; filename=\"").append(safeName).append(".zip\"; filename*=UTF-8''").append(encodedZipName).append("\r\n")
        sb.append("Cache-Control: no-store\r\n")
        appendSecurityHeaders(sb)
        sb.append("Connection: close\r\n\r\n")
        output.write(sb.toString().toByteArray(Charsets.US_ASCII))

        val countingOut = CountingOutputStream(output)
        val throttledOut = ThrottledOutputStream(countingOut, bandwidthLimiter)
        val zos = java.util.zip.ZipOutputStream(BufferedOutputStream(throttledOut, 64 * 1024))
        val seenEntries = HashSet<String>()
        var count = 0
        val buf = ByteArray(256 * 1024)

        fun addRemoteEntry(meta: RemoteFileMeta, zipName: String, depth: Int) {
            if (depth > 24 || count >= 10_000) return
            if (meta.isDirectory) {
                val folderKey = zipName.trimEnd('/') + "/"
                if (seenEntries.add(folderKey)) {
                    zos.putNextEntry(java.util.zip.ZipEntry(folderKey))
                    zos.closeEntry()
                    count++
                }
                val children = session.listDirectory(meta.path).getOrNull()?.entries ?: return
                for (child in children) {
                    if (count >= 10_000) break
                    addRemoteEntry(child, folderKey + child.name, depth + 1)
                }
            } else {
                if (!seenEntries.add(zipName)) return
                count++
                val entry = java.util.zip.ZipEntry(zipName)
                if (meta.lastModified > 0L) entry.time = meta.lastModified
                zos.putNextEntry(entry)
                RemoteRangeInputStream(session, meta.path, meta.size).use { ins ->
                    while (true) {
                        val n = ins.read(buf)
                        if (n <= 0) break
                        zos.write(buf, 0, n)
                    }
                }
                zos.closeEntry()
            }
        }

        try {
            for (p in paths) {
                if (count >= 10_000) break
                val st = session.stat(p) ?: continue
                addRemoteEntry(st, st.name, 0)
            }
            zos.finish()
            zos.flush()
        } catch (_: Throwable) {
            // Stream closed or device went offline
        }
        countingOut.flush()
        val zipBytes = countingOut.bytesWritten
        if (zipBytes > 0L) {
            recordServedBytes(deviceId, zipBytes, clientIp, clientLabel, "Download ZIP", "$safeName.zip")
        }
        recordActivity("Download ZIP", "$safeName.zip", zipBytes, clientIp, deviceId, clientLabel)
        return false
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
            val sb = StringBuilder(32)
            while (true) {
                val ch = source.read()
                if (ch == -1) {
                    finished = true
                    return false
                }
                if (ch == '\n'.code) break
                if (ch != '\r'.code) {
                    if (sb.length >= 1024) throw IOException("Chunk header too long")
                    sb.append(ch.toChar())
                }
            }
            val hex = sb.toString().substringBefore(';').trim()
            if (hex.isEmpty()) throw IOException("Invalid empty chunk size")
            val sizeLong = hex.toLongOrNull(16) ?: throw IOException("Invalid chunk size")
            if (sizeLong < 0L || sizeLong > 64L * 1024L * 1024L) {
                throw IOException("Chunk size out of bounds")
            }
            val size = sizeLong.toInt()
            if (size == 0) {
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

    private class BoundedInputStream(
        private val source: InputStream,
        private var remaining: Long,
    ) : InputStream() {
        private val single = ByteArray(1)

        override fun read(): Int {
            val n = read(single, 0, 1)
            return if (n == -1) -1 else single[0].toInt() and 0xFF
        }

        override fun read(b: ByteArray, off: Int, len: Int): Int {
            if (remaining <= 0L) return -1
            if (len <= 0) return 0
            val toRead = minOf(len.toLong(), remaining).toInt()
            val n = source.read(b, off, toRead)
            if (n <= 0) {
                remaining = 0L
                return -1
            }
            remaining -= n
            return n
        }

        fun drainRemaining() {
            if (remaining <= 0L) return
            val buf = ByteArray(8192)
            while (remaining > 0L) {
                val n = read(buf, 0, minOf(buf.size.toLong(), remaining).toInt())
                if (n <= 0) break
            }
        }
    }

    private class MultipartPartInputStream(
        private val source: InputStream,
        initialPrefix: ByteArray,
        boundary: String,
    ) : InputStream() {
        private val marker = ("\r\n--$boundary").toByteArray(Charsets.ISO_8859_1)
        private val badChar = IntArray(256) { marker.size }.apply {
            for (i in 0 until marker.lastIndex) {
                this[marker[i].toInt() and 0xFF] = marker.lastIndex - i
            }
        }
        private val buf = ByteArray(maxOf(512 * 1024, initialPrefix.size + marker.size + 1024))
        private var head = 0
        private var tail = 0
        private var eof = false
        private var foundMarker = false
        private val single = ByteArray(1)

        init {
            if (initialPrefix.isNotEmpty()) {
                System.arraycopy(initialPrefix, 0, buf, 0, initialPrefix.size)
                tail = initialPrefix.size
                scanForMarker()
            }
        }

        override fun read(): Int {
            val n = read(single, 0, 1)
            return if (n == -1) -1 else single[0].toInt() and 0xFF
        }

        override fun read(b: ByteArray, off: Int, len: Int): Int {
            if (len <= 0) return 0
            while (true) {
                if (!foundMarker && !eof) {
                    fillBuffer()
                    scanForMarker()
                }
                val avail = tail - head
                val safeLimit = if (foundMarker || eof) {
                    avail
                } else {
                    (avail - (marker.size - 1)).coerceAtLeast(0)
                }
                if (safeLimit > 0) {
                    val toCopy = minOf(len, safeLimit)
                    System.arraycopy(buf, head, b, off, toCopy)
                    head += toCopy
                    if (head == tail) {
                        head = 0
                        tail = 0
                    }
                    return toCopy
                }
                if (foundMarker || eof) return -1
            }
        }

        private fun fillBuffer() {
            if (eof) return
            if (head > 0 && (buf.size - tail) < (buf.size / 2)) {
                val avail = tail - head
                if (avail > 0) {
                    System.arraycopy(buf, head, buf, 0, avail)
                }
                head = 0
                tail = avail
            }
            while (!eof && tail < buf.size) {
                val n = source.read(buf, tail, buf.size - tail)
                if (n <= 0) {
                    eof = true
                    break
                }
                tail += n
                if (tail - head >= marker.size) break
            }
        }

        private fun scanForMarker() {
            val idx = indexOfBytes(buf, head, tail, marker)
            if (idx >= 0) {
                foundMarker = true
                tail = idx
            }
        }

        private fun indexOfBytes(haystack: ByteArray, start: Int, limit: Int, needle: ByteArray): Int {
            val nLen = needle.size
            if (nLen == 0 || limit - start < nLen) return -1
            val lastIdx = nLen - 1
            val lastByte = needle[lastIdx]
            var i = start
            val maxStart = limit - nLen
            while (i <= maxStart) {
                val c = haystack[i + lastIdx]
                if (c == lastByte) {
                    var j = lastIdx - 1
                    while (j >= 0 && haystack[i + j] == needle[j]) j--
                    if (j < 0) return i
                }
                i += badChar[c.toInt() and 0xFF]
            }
            return -1
        }
    }

    private fun handleMultipartUpload(
        targetDir: String,
        contentType: String,
        contentLength: Long,
        isChunked: Boolean,
        input: InputStream,
        output: OutputStream,
        clientIp: String,
        clientLabel: String = "",
    ): Boolean {
        val boundary = contentType.split(';')
            .map { it.trim() }
            .firstOrNull { it.startsWith("boundary=", ignoreCase = true) }
            ?.substringAfter('=')
            ?.trim('"')
        if (boundary.isNullOrBlank() || (!isChunked && contentLength <= 0L)) {
            if (!isChunked) drainBody(input, contentLength)
            writeJson(output, 400, MiniJson.obj("error" to "Missing multipart boundary"))
            return !isChunked
        }
        if (!isChunked && contentLength > VirtualStorage.MAX_UPLOAD_BYTES) {
            drainBody(input, contentLength)
            writeJson(output, 400, MiniJson.obj("error" to "Upload exceeds maximum size limit"))
            return true
        }

        val bounded = if (isChunked) null else BoundedInputStream(input, contentLength)
        val bodyStream: InputStream = ThrottledInputStream(
            if (isChunked) ChunkedInputStream(input) else bounded!!,
            bandwidthLimiter,
        )

        val headerBuf = ByteArray(64 * 1024)
        var readTotal = 0
        var headerEnd = -1
        val separator = "\r\n\r\n".toByteArray(Charsets.ISO_8859_1)
        while (readTotal < headerBuf.size) {
            val n = bodyStream.read(headerBuf, readTotal, headerBuf.size - readTotal)
            if (n <= 0) break
            readTotal += n
            val scanFrom = (readTotal - n - 3).coerceAtLeast(0)
            for (idx in scanFrom..(readTotal - separator.size)) {
                if (headerBuf[idx] == separator[0] &&
                    headerBuf[idx + 1] == separator[1] &&
                    headerBuf[idx + 2] == separator[2] &&
                    headerBuf[idx + 3] == separator[3]
                ) {
                    headerEnd = idx
                    break
                }
            }
            if (headerEnd >= 0) break
        }

        if (headerEnd < 0) {
            bounded?.drainRemaining()
            writeJson(output, 400, MiniJson.obj("error" to "Malformed multipart part"))
            return !isChunked
        }

        val preambleAndHeaders = String(headerBuf, 0, headerEnd, Charsets.ISO_8859_1)
        val delimiter = "--$boundary"
        val partStart = preambleAndHeaders.indexOf(delimiter)
        if (partStart < 0) {
            bounded?.drainRemaining()
            writeJson(output, 400, MiniJson.obj("error" to "Invalid multipart payload"))
            return !isChunked
        }
        val partHeaders = preambleAndHeaders.substring(partStart + delimiter.length)
        val fileNameMatch = Regex("filename=\"([^\"]+)\"").find(partHeaders)
        val fileName = fileNameMatch?.groupValues?.getOrNull(1) ?: "upload_${System.currentTimeMillis()}"

        val dataStart = headerEnd + separator.size
        val initialPrefix = if (readTotal > dataStart) {
            headerBuf.copyOfRange(dataStart, readTotal)
        } else {
            ByteArray(0)
        }

        val partInput = MultipartPartInputStream(
            source = bodyStream,
            initialPrefix = initialPrefix,
            boundary = boundary,
        )

        val res = storage.saveUploadedFile(
            parentVirtualPath = targetDir,
            rawFileName = fileName,
            input = partInput,
            contentLength = -1L,
        )
        // Consume any trailing epilogue so HTTP/1.1 keep-alive remains framed
        bounded?.drainRemaining() ?: run {
            val trash = ByteArray(4096)
            while (bodyStream.read(trash) > 0) { /* drain chunked epilogue */ }
        }

        if (res.isSuccess) {
            val entry = res.getOrThrow()
            onBytesTransferred(entry.size)
            recordActivity("Upload", entry.name, entry.size, clientIp, DeviceHubRegistry.PHONE_DEVICE_ID, clientLabel)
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

    private fun verifyConfiguredPasscode(candidate: String): Boolean {
        if (candidate.isEmpty()) return false
        return if (config.passcodeHash.isNotEmpty() && config.passcodeSalt.isNotEmpty()) {
            PasscodeSecurity.verifyPasscode(candidate, config.passcodeHash, config.passcodeSalt)
        } else {
            verifyPinConstantTime(candidate, config.passcode)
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

    private fun evictOldestAuthFailure(now: Long) {
        val expiredKeys = authFailures.entries
            .filter { (_, st) -> st.lockedUntilMs <= now && (now - st.lastAttemptMs) > AUTH_GLOBAL_WINDOW_MS }
            .map { it.key }
        if (expiredKeys.isNotEmpty()) {
            expiredKeys.forEach { authFailures.remove(it) }
            return
        }
        val oldestKey = authFailures.entries.minByOrNull { it.value.lastAttemptMs }?.key
        if (oldestKey != null) {
            authFailures.remove(oldestKey)
        }
    }

    private fun pruneExpiredSessionsLocked(now: Long) {
        val iter = validSessionTokens.entries.iterator()
        while (iter.hasNext()) {
            val entry = iter.next().value
            if ((now - entry.lastSeenMs) > SESSION_IDLE_TIMEOUT_MS ||
                (now - entry.createdAtMs) > SESSION_MAX_LIFETIME_MS
            ) {
                iter.remove()
            }
        }
    }

    private fun registerSessionToken(token: String, clientIp: String) {
        val now = System.currentTimeMillis()
        val count = synchronized(validSessionTokens) {
            pruneExpiredSessionsLocked(now)
            while (validSessionTokens.size >= MAX_SESSION_TOKENS) {
                val oldest = validSessionTokens.keys.firstOrNull() ?: break
                validSessionTokens.remove(oldest)
            }
            validSessionTokens[token] = SessionRecord(createdAtMs = now, lastSeenMs = now, clientIp = clientIp)
            validSessionTokens.size
        }
        onActiveSessionsChanged(count)
    }

    private fun revokeCookieFromHeaders(headers: Map<String, String>) {
        val cookieHeader = headers["cookie"] ?: return
        val authCookie = cookieHeader.split(';')
            .map { it.trim() }
            .firstOrNull { it.startsWith("servy_auth=") }
            ?.substringAfter("servy_auth=")
            ?: return
        val count = synchronized(validSessionTokens) {
            validSessionTokens.remove(authCookie)
            validSessionTokens.size
        }
        onActiveSessionsChanged(count)
    }

    private fun isAuthenticated(headers: Map<String, String>, clientIp: String): Boolean {
        if (!config.passcodeEnabled) return true
        val cookieHeader = headers["cookie"] ?: return false
        val authCookie = cookieHeader.split(';')
            .map { it.trim() }
            .firstOrNull { it.startsWith("servy_auth=") }
            ?.substringAfter("servy_auth=")
            ?: return false
        val now = System.currentTimeMillis()
        var evictedCount = -1
        val valid = synchronized(validSessionTokens) {
            val prevSize = validSessionTokens.size
            pruneExpiredSessionsLocked(now)
            val rec = validSessionTokens[authCookie]
            val ok = rec != null
            if (rec != null) {
                rec.lastSeenMs = now
            }
            if (validSessionTokens.size != prevSize) {
                evictedCount = validSessionTokens.size
            }
            ok
        }
        if (evictedCount >= 0) {
            onActiveSessionsChanged(evictedCount)
        }
        return valid
    }

    private fun generateSessionToken(): String {
        val bytes = ByteArray(32)
        sessionRng.nextBytes(bytes)
        return bytes.joinToString("") { "%02x".format(it) }
    }

    private fun parseHostAndPort(rawAuthority: String): Pair<String, Int?>? {
        val clean = rawAuthority.trim().lowercase(Locale.US)
        if (clean.isEmpty() || clean.contains('\r') || clean.contains('\n') || clean.contains('/') || clean.contains('@')) {
            return null
        }
        return if (clean.startsWith("[")) {
            val endBracket = clean.indexOf(']')
            if (endBracket <= 1) return null
            val host = clean.substring(0, endBracket + 1)
            val rest = clean.substring(endBracket + 1)
            val port = when {
                rest.isEmpty() -> null
                rest.startsWith(":") -> rest.substring(1).toIntOrNull()?.takeIf { it in 1..65535 } ?: return null
                else -> return null
            }
            host to port
        } else {
            val colonCount = clean.count { it == ':' }
            if (colonCount > 1) return null
            if (colonCount == 1) {
                val host = clean.substringBefore(':')
                val port = clean.substringAfter(':').toIntOrNull()?.takeIf { it in 1..65535 } ?: return null
                if (host.isEmpty()) return null
                host to port
            } else {
                clean to null
            }
        }
    }

    private fun isValidLocalHostHeader(rawHost: String?): Boolean {
        if (rawHost.isNullOrBlank()) return false
        val (hostOnly, portPart) = parseHostAndPort(rawHost) ?: return false
        val expectedPort = actualPort
        if (portPart != null) {
            if (portPart != expectedPort) return false
        } else if (expectedPort != 80 && expectedPort != 443) {
            return false
        }
        if (hostOnly == "localhost" || hostOnly == "127.0.0.1" || hostOnly == "[::1]" || hostOnly == "servy.local") {
            return true
        }
        val bareHost = if (hostOnly.startsWith("[") && hostOnly.endsWith("]")) {
            hostOnly.substring(1, hostOnly.length - 1).substringBefore('%')
        } else {
            hostOnly
        }
        return addressesProvider().any { it.ip.substringBefore('%').equals(bareHost, ignoreCase = true) }
    }

    private fun isAllowedPostOrigin(headers: Map<String, String>, isTls: Boolean): Boolean {
        val secFetchSite = headers["sec-fetch-site"]?.trim()?.lowercase(Locale.US)
        if (secFetchSite != null && secFetchSite != "same-origin" && secFetchSite != "none") {
            return false
        }

        val hostHeader = headers["host"] ?: return false
        val (hostOnly, hostPortRaw) = parseHostAndPort(hostHeader) ?: return false
        val expectedScheme = if (isTls) "https" else "http"
        val defaultPort = if (isTls) 443 else 80
        val expectedPort = hostPortRaw ?: actualPort

        val rawOrigin = headers["origin"]?.trim()
        if (rawOrigin != null) {
            if (rawOrigin.equals("null", ignoreCase = true)) return false
            val originUri = runCatching { java.net.URI(rawOrigin) }.getOrNull() ?: return false
            val scheme = originUri.scheme?.lowercase(Locale.US) ?: return false
            if (scheme != expectedScheme) return false
            val originHost = originUri.host?.lowercase(Locale.US) ?: return false
            val originPort = if (originUri.port > 0) originUri.port else defaultPort
            return originHost == hostOnly && originPort == expectedPort
        }

        val rawReferer = headers["referer"]?.trim()
        if (rawReferer != null) {
            val refUri = runCatching { java.net.URI(rawReferer) }.getOrNull() ?: return false
            val refScheme = refUri.scheme?.lowercase(Locale.US) ?: return false
            if (refScheme != expectedScheme) return false
            val refHost = refUri.host?.lowercase(Locale.US) ?: return false
            val refPort = if (refUri.port > 0) refUri.port else defaultPort
            return refHost == hostOnly && refPort == expectedPort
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

    private class CountingOutputStream(private val target: OutputStream) : OutputStream() {
        var bytesWritten: Long = 0L
            private set

        override fun write(b: Int) {
            target.write(b)
            bytesWritten++
        }

        override fun write(b: ByteArray, off: Int, len: Int) {
            if (len <= 0) return
            target.write(b, off, len)
            bytesWritten += len
        }

        override fun flush() {
            target.flush()
        }
    }

    private fun recordServedBytes(
        deviceId: String,
        bytes: Long,
        clientIp: String = "",
        clientLabel: String = "",
        action: String = "",
        fileName: String = "",
    ) {
        if (bytes <= 0L) return
        onBytesTransferred(bytes)
        if (clientIp != "thumb" && clientIp != "render-image") {
            deviceRegistry.recordBytesServed(
                deviceId = deviceId,
                bytes = bytes,
                clientIp = clientIp,
                clientLabel = clientLabel,
                action = action,
                fileName = fileName,
            )
        }
    }

    private fun recordActivity(
        action: String,
        fileName: String,
        bytes: Long,
        clientIp: String,
        sourceDeviceId: String = DeviceHubRegistry.PHONE_DEVICE_ID,
        clientLabel: String = "",
    ) {
        val sourceName = deviceRegistry.getDeviceDisplayName(sourceDeviceId)
        if (clientIp != "thumb" && clientIp != "render-image") {
            deviceRegistry.recordTransferEvent(
                sourceDeviceId = sourceDeviceId,
                action = action,
                fileName = fileName,
                bytes = bytes,
                clientIp = clientIp,
                clientLabel = clientLabel,
            )
        }
        onActivity(
            TransferActivity(
                id = activitySeq.incrementAndGet().toLong(),
                action = action,
                fileName = fileName,
                bytes = bytes,
                clientIp = clientIp,
                sourceDeviceId = sourceDeviceId,
                sourceDeviceName = sourceName,
                clientLabel = clientLabel,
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
            409 -> "Conflict"
            415 -> "Unsupported Media Type"
            416 -> "Range Not Satisfiable"
            429 -> "Too Many Requests"
            503 -> "Service Unavailable"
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

    private fun writeNotModified(
        output: OutputStream,
        etag: String,
        cacheControl: String = "private, max-age=86400",
    ) {
        val sb = StringBuilder()
        sb.append("HTTP/1.1 304 Not Modified\r\n")
        sb.append("ETag: ").append(etag).append("\r\n")
        sb.append("Cache-Control: ").append(cacheControl).append("\r\n")
        sb.append("X-Content-Type-Options: nosniff\r\n")
        sb.append("Referrer-Policy: no-referrer\r\n")
        sb.append("Content-Length: 0\r\n\r\n")
        output.write(sb.toString().toByteArray(Charsets.US_ASCII))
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
        var count = 0
        while (true) {
            val line = readLineCrlf(input) ?: break
            if (line.isEmpty()) break
            count++
            if (count > MAX_HEADERS_COUNT) {
                throw IllegalArgumentException("Too many headers")
            }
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
