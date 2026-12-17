package com.example.security

import java.io.ByteArrayInputStream
import java.io.Closeable
import java.io.EOFException
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.io.SequenceInputStream
import java.net.InetAddress
import java.net.Socket
import java.net.SocketAddress
import java.nio.ByteBuffer
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLEngine
import javax.net.ssl.SSLEngineResult
import javax.net.ssl.SSLSocket

/**
 * TLS transport helper that preserves first-byte plain-HTTP vs TLS ClientHello peeking
 * on a single port across all Android API levels (24+):
 * 1) Fast path (`tryCreateNativeServerSocket`): upgrades the accepted socket directly to a
 *    native platform [SSLSocket] (Android Conscrypt / BoringSSL or JVM JSSE) via the standard
 *    public `SSLSocketFactory.createSocket(Socket, host, port, autoClose)` API over a thin
 *    peeked-byte stream adapter, eliminating Kotlin `SSLEngine` wrap/unwrap buffer copies.
 * 2) Fallback path (`TlsStreamChannel`): pooled-buffer [SSLEngine] stream wrapper for older
 *    devices or providers requiring raw `FileDescriptor` sockets, reusing 512 KB [ByteBuffer]s
 *    across connections via a bounded lock-free pool.
 */
class TlsStreamChannel(
    sslContext: SSLContext,
    private val rawIn: InputStream,
    private val rawOut: OutputStream,
    initialBytes: ByteArray,
) : Closeable {

    private class PeekedSocket(
        private val delegate: Socket,
        peeked: ByteArray,
    ) : Socket() {
        private val combinedIn = SequenceInputStream(ByteArrayInputStream(peeked), delegate.getInputStream())

        override fun getInputStream(): InputStream = combinedIn
        override fun getOutputStream(): OutputStream = delegate.getOutputStream()
        override fun isConnected(): Boolean = delegate.isConnected
        override fun isClosed(): Boolean = delegate.isClosed
        override fun isBound(): Boolean = delegate.isBound
        override fun isInputShutdown(): Boolean = delegate.isInputShutdown
        override fun isOutputShutdown(): Boolean = delegate.isOutputShutdown
        override fun getInetAddress(): InetAddress? = delegate.inetAddress
        override fun getLocalAddress(): InetAddress? = delegate.localAddress
        override fun getPort(): Int = delegate.port
        override fun getLocalPort(): Int = delegate.localPort
        override fun getRemoteSocketAddress(): SocketAddress? = delegate.remoteSocketAddress
        override fun getLocalSocketAddress(): SocketAddress? = delegate.localSocketAddress
        override fun setSoTimeout(timeout: Int) {
            delegate.soTimeout = timeout
        }

        override fun getSoTimeout(): Int = delegate.soTimeout
        override fun setTcpNoDelay(on: Boolean) {
            delegate.tcpNoDelay = on
        }

        override fun getTcpNoDelay(): Boolean = delegate.tcpNoDelay
        override fun setReceiveBufferSize(size: Int) {
            delegate.receiveBufferSize = size
        }

        override fun getReceiveBufferSize(): Int = delegate.receiveBufferSize
        override fun setSendBufferSize(size: Int) {
            delegate.sendBufferSize = size
        }

        override fun getSendBufferSize(): Int = delegate.sendBufferSize
        override fun setKeepAlive(on: Boolean) {
            delegate.keepAlive = on
        }

        override fun getKeepAlive(): Boolean = delegate.keepAlive
        override fun shutdownInput() = delegate.shutdownInput()
        override fun shutdownOutput() = delegate.shutdownOutput()
        override fun close() = delegate.close()
    }

    companion object {
        const val POOLED_BUFFER_BYTES = 512 * 1024
        private const val MAX_POOLED_BUFFERS = 36 // up to 12 concurrent fallback sockets

        private val PREFERRED_PROTOCOLS = listOf("TLSv1.3", "TLSv1.2")
        private val PREFERRED_CIPHERS = listOf(
            "TLS_AES_128_GCM_SHA256",
            "TLS_CHACHA20_POLY1305_SHA256",
            "TLS_AES_256_GCM_SHA384",
            "TLS_ECDHE_ECDSA_WITH_AES_128_GCM_SHA256",
            "TLS_ECDHE_ECDSA_WITH_CHACHA20_POLY1305_SHA256",
            "TLS_ECDHE_ECDSA_WITH_AES_256_GCM_SHA384",
            "TLS_ECDHE_RSA_WITH_AES_128_GCM_SHA256",
            "TLS_ECDHE_RSA_WITH_AES_256_GCM_SHA384",
        )

        private val tlsBufferPool = ArrayBlockingQueue<ByteBuffer>(MAX_POOLED_BUFFERS)
        private val nativeWrapperSupported = AtomicBoolean(true)

        internal val nativeSocketUsageCount = AtomicInteger(0)
        internal val fallbackChannelUsageCount = AtomicInteger(0)

        internal fun pooledBufferCount(): Int = tlsBufferPool.size

        private fun borrowBuffer(minCapacity: Int): ByteBuffer {
            if (minCapacity <= POOLED_BUFFER_BYTES) {
                val pooled = tlsBufferPool.poll()
                if (pooled != null) {
                    pooled.clear()
                    return pooled
                }
                return ByteBuffer.allocate(POOLED_BUFFER_BYTES)
            }
            return ByteBuffer.allocate(minCapacity)
        }

        private fun returnBuffer(buf: ByteBuffer?) {
            if (buf != null && buf.capacity() == POOLED_BUFFER_BYTES) {
                buf.clear()
                tlsBufferPool.offer(buf)
            }
        }

        private fun selectProtocols(supported: Array<String>?): Array<String>? {
            if (supported == null) return null
            val chosen = supported.filter { it in PREFERRED_PROTOCOLS }
            return if (chosen.isNotEmpty()) chosen.toTypedArray() else null
        }

        private fun selectCiphers(supported: Array<String>?): Array<String>? {
            if (supported == null) return null
            val set = supported.toSet()
            val chosen = PREFERRED_CIPHERS.filter { it in set }
            return if (chosen.isNotEmpty()) chosen.toTypedArray() else null
        }

        /**
         * Wraps an already-accepted TCP [Socket] whose first ClientHello byte(s) were peeked
         * into [peeked] as a native server-mode [SSLSocket] (Conscrypt/BoringSSL on Android,
         * JSSE on JVM). Returns `null` without consuming [rawSocket] if unsupported by the
         * device's TLS provider so the caller can fall back cleanly to [TlsStreamChannel].
         */
        fun tryCreateNativeServerSocket(
            sslContext: SSLContext,
            rawSocket: Socket,
            peeked: ByteArray,
        ): SSLSocket? {
            if (!nativeWrapperSupported.get()) return null
            val host = rawSocket.inetAddress?.hostAddress ?: "127.0.0.1"
            val port = rawSocket.port.takeIf { it > 0 } ?: 443
            val wrapped = PeekedSocket(rawSocket, peeked)
            val sock = try {
                sslContext.socketFactory.createSocket(
                    wrapped,
                    host,
                    port,
                    true,
                ) as? SSLSocket
            } catch (_: UnsupportedOperationException) {
                nativeWrapperSupported.set(false)
                return null
            } catch (_: Throwable) {
                return null
            } ?: return null

            return try {
                if (sock.useClientMode) {
                    sock.useClientMode = false
                }
                runCatching {
                    selectProtocols(sock.supportedProtocols)?.let { sock.enabledProtocols = it }
                }
                runCatching {
                    selectCiphers(sock.supportedCipherSuites)?.let { sock.enabledCipherSuites = it }
                }
                nativeSocketUsageCount.incrementAndGet()
                sock
            } catch (_: Throwable) {
                // Configuration failed before handshake started; rawSocket was not consumed
                null
            }
        }
    }

    private val engine: SSLEngine = sslContext.createSSLEngine().apply {
        useClientMode = false
        runCatching {
            selectProtocols(supportedProtocols)?.let { enabledProtocols = it }
        }
        runCatching {
            selectCiphers(supportedCipherSuites)?.let { enabledCipherSuites = it }
        }
    }

    private val wrapLock = Any()
    private val released = AtomicBoolean(false)
    private var netIn: ByteBuffer = borrowBuffer(engine.session.packetBufferSize.coerceAtLeast(POOLED_BUFFER_BYTES))
    private var netOut: ByteBuffer = borrowBuffer(engine.session.packetBufferSize.coerceAtLeast(POOLED_BUFFER_BYTES))
    private var appIn: ByteBuffer = borrowBuffer(engine.session.applicationBufferSize.coerceAtLeast(POOLED_BUFFER_BYTES))
    private val emptyBuf: ByteBuffer = ByteBuffer.allocate(0)

    init {
        fallbackChannelUsageCount.incrementAndGet()
        if (initialBytes.isNotEmpty()) {
            netIn.put(initialBytes)
        }
        appIn.flip()
    }

    fun handshake() {
        engine.beginHandshake()
        var status = engine.handshakeStatus
        while (status != SSLEngineResult.HandshakeStatus.FINISHED &&
            status != SSLEngineResult.HandshakeStatus.NOT_HANDSHAKING
        ) {
            when (status) {
                SSLEngineResult.HandshakeStatus.NEED_TASK -> {
                    runDelegatedTasks()
                    status = engine.handshakeStatus
                }

                SSLEngineResult.HandshakeStatus.NEED_WRAP -> {
                    val res = wrapAndFlushEmpty()
                    if (res.status == SSLEngineResult.Status.CLOSED) {
                        throw EOFException("TLS closed during handshake wrap")
                    }
                    status = res.handshakeStatus
                }

                SSLEngineResult.HandshakeStatus.NEED_UNWRAP -> {
                    if (netIn.position() == 0) {
                        readIntoNetIn()
                    }
                    netIn.flip()
                    appIn.compact()
                    val res = engine.unwrap(netIn, appIn)
                    netIn.compact()
                    appIn.flip()

                    when (res.status) {
                        SSLEngineResult.Status.BUFFER_UNDERFLOW -> readIntoNetIn()
                        SSLEngineResult.Status.BUFFER_OVERFLOW -> growAppIn()
                        SSLEngineResult.Status.CLOSED -> throw EOFException("TLS closed during handshake unwrap")
                        SSLEngineResult.Status.OK -> Unit
                    }
                    status = res.handshakeStatus
                }

                else -> status = engine.handshakeStatus
            }
        }
    }

    val inputStream: InputStream = object : InputStream() {
        private val single = ByteArray(1)

        override fun read(): Int {
            val n = read(single, 0, 1)
            return if (n == -1) -1 else single[0].toInt() and 0xFF
        }

        override fun read(b: ByteArray, off: Int, len: Int): Int {
            if (len == 0) return 0
            if (released.get()) return -1
            while (!appIn.hasRemaining()) {
                if (released.get() || !fillAppIn()) return -1
            }
            val count = minOf(len, appIn.remaining())
            appIn.get(b, off, count)
            return count
        }
    }

    val outputStream: OutputStream = object : OutputStream() {
        private val single = ByteArray(1)

        override fun write(b: Int) {
            single[0] = b.toByte()
            write(single, 0, 1)
        }

        override fun write(b: ByteArray, off: Int, len: Int) {
            if (len == 0) return
            val src = ByteBuffer.wrap(b, off, len)
            synchronized(wrapLock) {
                if (released.get()) throw IOException("TLS channel closed")
                val minRoom = engine.session.packetBufferSize.coerceAtLeast(20 * 1024)
                while (src.hasRemaining()) {
                    if (netOut.remaining() < minRoom) {
                        netOut.flip()
                        writeNetOut()
                        netOut.clear()
                    }
                    val res = engine.wrap(src, netOut)
                    when (res.status) {
                        SSLEngineResult.Status.OK -> Unit
                        SSLEngineResult.Status.BUFFER_OVERFLOW -> {
                            netOut.flip()
                            writeNetOut()
                            val prev = netOut
                            netOut = ByteBuffer.allocate(
                                engine.session.packetBufferSize.coerceAtLeast(prev.capacity() * 2)
                            )
                            returnBuffer(prev)
                        }
                        SSLEngineResult.Status.CLOSED -> throw IOException("TLS connection closed")
                        else -> Unit
                    }
                }
                if (netOut.position() > 0) {
                    netOut.flip()
                    writeNetOut()
                    netOut.clear()
                }
            }
        }

        override fun flush() {
            synchronized(wrapLock) {
                if (!released.get()) {
                    rawOut.flush()
                }
            }
        }

        override fun close() {
            this@TlsStreamChannel.close()
        }
    }

    override fun close() {
        if (!released.compareAndSet(false, true)) return
        val inBuf = netIn
        val outBuf = netOut
        val appBuf = appIn
        try {
            synchronized(wrapLock) {
                runCatching {
                    engine.closeOutbound()
                    while (!engine.isOutboundDone) {
                        outBuf.clear()
                        val res = engine.wrap(emptyBuf, outBuf)
                        outBuf.flip()
                        if (outBuf.hasRemaining()) {
                            val len = outBuf.remaining()
                            rawOut.write(outBuf.array(), outBuf.arrayOffset() + outBuf.position(), len)
                            outBuf.position(outBuf.limit())
                        }
                        outBuf.clear()
                        if (res.status == SSLEngineResult.Status.CLOSED) break
                    }
                    rawOut.flush()
                }
            }
        } finally {
            returnBuffer(inBuf)
            returnBuffer(outBuf)
            returnBuffer(appBuf)
        }
    }

    private fun fillAppIn(): Boolean {
        val batchTarget = minOf(128 * 1024, appIn.capacity() / 2)
        while (!released.get()) {
            if (netIn.position() > 0) {
                netIn.flip()
                appIn.compact()
                var lastStatus = SSLEngineResult.Status.OK
                val maxPacket = engine.session.applicationBufferSize.coerceAtLeast(16 * 1024)
                do {
                    val res = engine.unwrap(netIn, appIn)
                    when (res.handshakeStatus) {
                        SSLEngineResult.HandshakeStatus.NEED_TASK -> runDelegatedTasks()
                        SSLEngineResult.HandshakeStatus.NEED_WRAP -> wrapAndFlushEmpty()
                        else -> Unit
                    }
                    lastStatus = res.status
                } while (
                    lastStatus == SSLEngineResult.Status.OK &&
                    netIn.hasRemaining() &&
                    appIn.position() < batchTarget &&
                    appIn.remaining() >= maxPacket
                )
                netIn.compact()
                appIn.flip()

                if (appIn.hasRemaining()) return true

                when (lastStatus) {
                    SSLEngineResult.Status.CLOSED -> return false
                    SSLEngineResult.Status.BUFFER_OVERFLOW -> {
                        growAppIn()
                        continue
                    }
                    SSLEngineResult.Status.BUFFER_UNDERFLOW -> {
                        if (!tryReadIntoNetIn()) return false
                    }
                    SSLEngineResult.Status.OK -> {
                        if (netIn.position() == 0 && !tryReadIntoNetIn()) return false
                    }
                }
            } else {
                if (!tryReadIntoNetIn()) return false
            }
        }
        return false
    }

    private fun wrapAndFlushEmpty(): SSLEngineResult {
        synchronized(wrapLock) {
            while (true) {
                netOut.clear()
                val res = engine.wrap(emptyBuf, netOut)
                if (res.status == SSLEngineResult.Status.BUFFER_OVERFLOW) {
                    val prev = netOut
                    netOut = ByteBuffer.allocate(
                        engine.session.packetBufferSize.coerceAtLeast(prev.capacity() * 2)
                    )
                    returnBuffer(prev)
                    continue
                }
                netOut.flip()
                writeNetOut()
                netOut.clear()
                rawOut.flush()
                return res
            }
        }
    }

    private fun runDelegatedTasks() {
        var task = engine.delegatedTask
        while (task != null) {
            task.run()
            task = engine.delegatedTask
        }
    }

    private fun growAppIn() {
        val prev = appIn
        val needed = engine.session.applicationBufferSize.coerceAtLeast(prev.capacity() * 2)
        val bigger = ByteBuffer.allocate(needed)
        bigger.put(prev)
        bigger.flip()
        appIn = bigger
        returnBuffer(prev)
    }

    private fun readIntoNetIn() {
        if (!tryReadIntoNetIn()) throw EOFException("Unexpected EOF during TLS read")
    }

    private fun tryReadIntoNetIn(): Boolean {
        if (released.get()) return false
        if (!netIn.hasRemaining()) {
            val prev = netIn
            val bigger = ByteBuffer.allocate(prev.capacity() * 2)
            prev.flip()
            bigger.put(prev)
            netIn = bigger
            returnBuffer(prev)
        }
        val buf = netIn.array()
        val offset = netIn.arrayOffset() + netIn.position()
        val avail = netIn.remaining()
        val read = rawIn.read(buf, offset, avail)
        if (read <= 0) return false
        netIn.position(netIn.position() + read)
        return true
    }

    private fun writeNetOut() {
        if (netOut.hasRemaining()) {
            val len = netOut.remaining()
            rawOut.write(netOut.array(), netOut.arrayOffset() + netOut.position(), len)
            netOut.position(netOut.limit())
        }
    }
}
