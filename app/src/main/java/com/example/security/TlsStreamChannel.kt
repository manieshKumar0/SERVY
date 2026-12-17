package com.example.security

import java.io.EOFException
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.nio.ByteBuffer
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLEngine
import javax.net.ssl.SSLEngineResult

/**
 * Pure-JSSE [SSLEngine] stream wrapper so we can peek the first byte of an incoming TCP socket
 * (to redirect accidental plain HTTP requests to HTTPS) and seamlessly run TLS on the same port
 * across all Android API levels (24+).
 */
class TlsStreamChannel(
    sslContext: SSLContext,
    private val rawIn: InputStream,
    private val rawOut: OutputStream,
    initialBytes: ByteArray,
) {
    private val engine: SSLEngine = sslContext.createSSLEngine().apply {
        useClientMode = false
        runCatching {
            val secureProtocols = supportedProtocols.filter { it == "TLSv1.3" || it == "TLSv1.2" }
            if (secureProtocols.isNotEmpty()) {
                enabledProtocols = secureProtocols.toTypedArray()
            }
        }
        runCatching {
            val preferredOrder = listOf(
                "TLS_AES_128_GCM_SHA256",
                "TLS_CHACHA20_POLY1305_SHA256",
                "TLS_AES_256_GCM_SHA384",
                "TLS_ECDHE_ECDSA_WITH_AES_128_GCM_SHA256",
                "TLS_ECDHE_ECDSA_WITH_CHACHA20_POLY1305_SHA256",
                "TLS_ECDHE_ECDSA_WITH_AES_256_GCM_SHA384",
                "TLS_ECDHE_RSA_WITH_AES_128_GCM_SHA256",
                "TLS_ECDHE_RSA_WITH_AES_256_GCM_SHA384",
            )
            val supported = supportedCipherSuites.toSet()
            val strongSuites = preferredOrder.filter { it in supported }
            if (strongSuites.isNotEmpty()) {
                enabledCipherSuites = strongSuites.toTypedArray()
            }
        }
    }

    private val wrapLock = Any()
    private var netIn: ByteBuffer = ByteBuffer.allocate(engine.session.packetBufferSize.coerceAtLeast(512 * 1024))
    private var netOut: ByteBuffer = ByteBuffer.allocate(engine.session.packetBufferSize.coerceAtLeast(512 * 1024))
    private var appIn: ByteBuffer = ByteBuffer.allocate(engine.session.applicationBufferSize.coerceAtLeast(512 * 1024))
    private val emptyBuf: ByteBuffer = ByteBuffer.allocate(0)

    init {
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
            while (!appIn.hasRemaining()) {
                if (!fillAppIn()) return -1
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
                            netOut = ByteBuffer.allocate(
                                engine.session.packetBufferSize.coerceAtLeast(netOut.capacity() * 2)
                            )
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
                rawOut.flush()
            }
        }

        override fun close() {
            synchronized(wrapLock) {
                runCatching {
                    engine.closeOutbound()
                    while (!engine.isOutboundDone) {
                        netOut.clear()
                        val res = engine.wrap(emptyBuf, netOut)
                        netOut.flip()
                        writeNetOut()
                        netOut.clear()
                        if (res.status == SSLEngineResult.Status.CLOSED) break
                    }
                    rawOut.flush()
                }
            }
        }
    }

    private fun fillAppIn(): Boolean {
        val batchTarget = minOf(128 * 1024, appIn.capacity() / 2)
        while (true) {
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
    }

    private fun wrapAndFlushEmpty(): SSLEngineResult {
        synchronized(wrapLock) {
            while (true) {
                netOut.clear()
                val res = engine.wrap(emptyBuf, netOut)
                if (res.status == SSLEngineResult.Status.BUFFER_OVERFLOW) {
                    netOut = ByteBuffer.allocate(
                        engine.session.packetBufferSize.coerceAtLeast(netOut.capacity() * 2)
                    )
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
        val needed = engine.session.applicationBufferSize.coerceAtLeast(appIn.capacity() * 2)
        val bigger = ByteBuffer.allocate(needed)
        bigger.put(appIn)
        bigger.flip()
        appIn = bigger
    }

    private fun readIntoNetIn() {
        if (!tryReadIntoNetIn()) throw EOFException("Unexpected EOF during TLS read")
    }

    private fun tryReadIntoNetIn(): Boolean {
        if (!netIn.hasRemaining()) {
            val bigger = ByteBuffer.allocate(netIn.capacity() * 2)
            netIn.flip()
            bigger.put(netIn)
            netIn = bigger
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
