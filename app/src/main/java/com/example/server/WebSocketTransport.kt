package com.example.server

import java.io.ByteArrayOutputStream
import java.io.Closeable
import java.io.EOFException
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

internal object WebSocketCodec {
    private const val WS_GUID = "258EAFA5-E914-47DA-95CA-C5AB0DC85B11"
    private const val B64_CHARS = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/"

    fun computeAcceptKey(clientKey: String): String {
        val sha1 = MessageDigest.getInstance("SHA-1")
            .digest((clientKey.trim() + WS_GUID).toByteArray(Charsets.US_ASCII))
        return base64Encode(sha1)
    }

    fun base64Encode(data: ByteArray): String {
        if (data.isEmpty()) return ""
        val sb = StringBuilder(((data.size + 2) / 3) * 4)
        var i = 0
        while (i < data.size) {
            val b0 = data[i++].toInt() and 0xFF
            val hasB1 = i < data.size
            val b1 = if (hasB1) data[i++].toInt() and 0xFF else 0
            val hasB2 = i < data.size
            val b2 = if (hasB2) data[i++].toInt() and 0xFF else 0

            sb.append(B64_CHARS[b0 ushr 2])
            sb.append(B64_CHARS[((b0 and 0x03) shl 4) or (b1 ushr 4)])
            sb.append(if (hasB1) B64_CHARS[((b1 and 0x0F) shl 2) or (b2 ushr 6)] else '=')
            sb.append(if (hasB2) B64_CHARS[b2 and 0x3F] else '=')
        }
        return sb.toString()
    }
}

internal class WebSocketHostSession(
    private val deviceId: String,
    private val input: InputStream,
    private val output: OutputStream,
    private val registry: DeviceHubRegistry,
    private val hostIp: String = "",
    private val userAgentHint: String = "",
    private val setSocketTimeoutMs: (Int) -> Unit = {},
) : RemoteHostSession {

    internal class PooledSlab(
        val bytes: ByteArray,
        val length: Int,
        private val pooled: Boolean,
    ) : Closeable {
        private val released = AtomicBoolean(false)

        fun release() {
            if (pooled && released.compareAndSet(false, true)) {
                returnSlab1M(bytes)
            }
        }

        override fun close() {
            release()
        }
    }

    private sealed class RpcReply {
        data class JsonReply(val obj: Map<String, Any?>) : RpcReply()
        data class BytesReply(val statusCode: Int, val bytes: ByteArray) : RpcReply()
        data class PooledBytesReply(val statusCode: Int, val slab: PooledSlab) : RpcReply()
    }

    private data class PendingEntry(
        val fut: CompletableFuture<RpcReply>,
        val lane: DataLane? = null,
        val pooled: Boolean = false,
    )

    private data class CachedStat(val meta: RemoteFileMeta, val expiresAtMs: Long)

    internal inner class DataLane(
        val laneIndex: Int,
        private val laneInput: InputStream,
        private val laneOutput: OutputStream,
        private val laneSetSocketTimeoutMs: (Int) -> Unit,
    ) : Closeable {
        val inFlightReads = AtomicInteger(0)
        val closed = AtomicBoolean(false)
        private val laneWriteLock = Any()

        fun sendText(text: String) {
            writeWsFrame(laneOutput, laneWriteLock, closed, OPCODE_TEXT, text.toByteArray(Charsets.UTF_8))
        }

        fun sendBinaryChunkRpc(reqId: Int, metaUtf8: ByteArray, payload: ByteArray) {
            writeBinaryRpcFrame(laneOutput, laneWriteLock, closed, reqId, metaUtf8, payload)
        }

        private fun sendControlFrame(opcode: Int, payload: ByteArray) {
            val capped = if (payload.size > 125) payload.copyOf(125) else payload
            writeWsFrame(laneOutput, laneWriteLock, closed, opcode, capped)
        }

        fun runLoop() {
            val pingThread = Thread({
                try {
                    while (!closed.get() && !this@WebSocketHostSession.closed.get()) {
                        Thread.sleep(5_000L)
                        if (closed.get() || this@WebSocketHostSession.closed.get()) break
                        sendControlFrame(OPCODE_PING, ByteArray(0))
                    }
                } catch (_: InterruptedException) {
                    // Normal shutdown
                } catch (_: Throwable) {
                    close()
                }
            }, "servy-ws-lane-$deviceId-$laneIndex").apply {
                isDaemon = true
                start()
            }

            try {
                runCatching { laneSetSocketTimeoutMs(30_000) }
                sendText(
                    MiniJson.obj(
                        "type" to "welcome-lane",
                        "lane" to laneIndex,
                    )
                )
                val msgBuf = ByteArrayOutputStream()
                val hdrBuf = ByteArray(8)
                val maskBuf = ByteArray(4)
                var fragmentedOpcode = -1

                while (!closed.get() && !this@WebSocketHostSession.closed.get()) {
                    val frame = readWsFrame(laneInput, hdrBuf, maskBuf, allowPool = true) ?: break
                    when (frame.opcode) {
                        OPCODE_CLOSE -> {
                            runCatching { sendControlFrame(OPCODE_CLOSE, ByteArray(0)) }
                            break
                        }
                        OPCODE_PING -> {
                            registry.touchHost(deviceId, this@WebSocketHostSession)
                            sendControlFrame(OPCODE_PONG, frame.payload)
                        }
                        OPCODE_PONG -> {
                            registry.touchHost(deviceId, this@WebSocketHostSession)
                        }
                        OPCODE_TEXT, OPCODE_BINARY, OPCODE_CONT -> {
                            if (frame.opcode != OPCODE_CONT && frame.fin) {
                                msgBuf.reset()
                                fragmentedOpcode = -1
                                if (frame.opcode == OPCODE_BINARY) {
                                    if (frame.hasSplitBinaryHeader) {
                                        completeBinaryRpc(
                                            frame.binaryReqId,
                                            frame.binaryStatusCode,
                                            frame.payload,
                                            frame.payloadLength,
                                            frame.payloadPooled,
                                        )
                                    } else {
                                        handleBinaryMessage(frame.payload)
                                    }
                                } else if (frame.opcode == OPCODE_TEXT) {
                                    val txt = String(frame.payload, Charsets.UTF_8)
                                    val obj = runCatching { MiniJson.parseObject(txt) }.getOrNull()
                                    if (obj != null) {
                                        registry.touchHost(deviceId, this@WebSocketHostSession)
                                        val reqId = (obj["reqId"] as? Number)?.toInt()
                                        if (reqId != null) {
                                            pending.remove(reqId)?.fut?.complete(RpcReply.JsonReply(obj))
                                        }
                                    }
                                }
                            } else {
                                val effectiveOpcode = if (frame.opcode == OPCODE_CONT) fragmentedOpcode else frame.opcode
                                if (frame.opcode != OPCODE_CONT) {
                                    msgBuf.reset()
                                    fragmentedOpcode = frame.opcode
                                }
                                if (msgBuf.size() + frame.payload.size > MAX_FRAME_BYTES) {
                                    break
                                }
                                msgBuf.write(frame.payload)
                                if (frame.fin) {
                                    val fullBytes = msgBuf.toByteArray()
                                    msgBuf.reset()
                                    fragmentedOpcode = -1
                                    if (effectiveOpcode == OPCODE_BINARY) {
                                        handleBinaryMessage(fullBytes)
                                    }
                                }
                            }
                        }
                    }
                }
            } catch (_: Throwable) {
                // Lane closed or timed out
            } finally {
                pingThread.interrupt()
                close()
            }
        }

        override fun close() {
            if (!closed.compareAndSet(false, true)) return
            dataLanes.remove(this)
            val err = IOException("Data lane closed")
            for (entry in pending.entries) {
                if (entry.value.lane === this) {
                    val removed = pending.remove(entry.key)
                    removed?.fut?.completeExceptionally(err)
                }
            }
            runCatching { laneOutput.close() }
            runCatching { laneInput.close() }
        }
    }

    private val reqSeq = AtomicInteger(1)
    private val pending = ConcurrentHashMap<Int, PendingEntry>()
    private val statCache = ConcurrentHashMap<String, CachedStat>()
    private val dataLanes = CopyOnWriteArrayList<DataLane>()
    private val laneDispatchCursor = AtomicInteger(0)
    private val writeLock = Any()
    private val closed = AtomicBoolean(false)
    @Volatile
    private var attached = false
    @Volatile
    private var advertisedWritableRoots: List<String> = emptyList()
    val sessionNonce: String = randomNonceHex()

    companion object {
        private const val OPCODE_CONT = 0x0
        private const val OPCODE_TEXT = 0x1
        private const val OPCODE_BINARY = 0x2
        private const val OPCODE_CLOSE = 0x8
        private const val OPCODE_PING = 0x9
        private const val OPCODE_PONG = 0xA
        private const val MAX_FRAME_BYTES = 12 * 1024 * 1024
        private const val MAX_DATA_LANES = 6
        internal const val RECOMMENDED_LANES = 4
        internal const val POOL_SLAB_SIZE = 1024 * 1024
        private const val MAX_POOL_SLABS = 20
        private val slabPool1M = ArrayBlockingQueue<ByteArray>(MAX_POOL_SLABS)
        private const val RPC_TIMEOUT_MS = 25_000L
        private const val P2P_SIGNAL_TIMEOUT_MS = 4_000L
        private const val STAT_CACHE_TTL_MS = 15_000L
        private val nonceRng = SecureRandom()

        private fun borrowSlab1M(): ByteArray = slabPool1M.poll() ?: ByteArray(POOL_SLAB_SIZE)

        private fun returnSlab1M(buf: ByteArray) {
            if (buf.size == POOL_SLAB_SIZE) {
                slabPool1M.offer(buf)
            }
        }

        internal fun pooledSlabCount(): Int = slabPool1M.size

        private fun randomNonceHex(): String {
            val b = ByteArray(12)
            nonceRng.nextBytes(b)
            return b.joinToString("") { "%02x".format(it) }
        }

        fun readSingleTextMessage(input: InputStream): String? {
            val msgBuf = ByteArrayOutputStream()
            while (true) {
                val frame = readWsFrame(input) ?: return null
                when (frame.opcode) {
                    OPCODE_CLOSE -> return null
                    OPCODE_TEXT -> {
                        if (frame.fin) return String(frame.payload, Charsets.UTF_8)
                        msgBuf.reset()
                        msgBuf.write(frame.payload)
                    }
                    OPCODE_CONT -> {
                        if (msgBuf.size() + frame.payload.size > 64 * 1024) return null
                        msgBuf.write(frame.payload)
                        if (frame.fin) return String(msgBuf.toByteArray(), Charsets.UTF_8)
                    }
                    else -> Unit
                }
            }
        }

        fun sendCloseFrame(output: OutputStream, code: Int, reason: String) {
            val reasonBytes = reason.toByteArray(Charsets.UTF_8)
            val take = minOf(123, reasonBytes.size)
            val body = ByteArray(2 + take)
            body[0] = ((code ushr 8) and 0xFF).toByte()
            body[1] = (code and 0xFF).toByte()
            System.arraycopy(reasonBytes, 0, body, 2, take)
            runCatching {
                writeWsFrame(output, Any(), AtomicBoolean(false), OPCODE_CLOSE, body)
            }
        }

        private data class WsFrame(
            val fin: Boolean,
            val opcode: Int,
            val payload: ByteArray,
            val payloadLength: Int = payload.size,
            val payloadPooled: Boolean = false,
            val binaryReqId: Int = 0,
            val binaryStatusCode: Int = 0,
            val hasSplitBinaryHeader: Boolean = false,
        )

        private fun unmaskRange(buf: ByteArray, start: Int, end: Int, maskKey: ByteArray) {
            if (end <= start) return
            val m0 = maskKey[0].toInt()
            val m1 = maskKey[1].toInt()
            val m2 = maskKey[2].toInt()
            val m3 = maskKey[3].toInt()
            var i = start
            while (i < end && (i and 3) != 0) {
                val m = when (i and 3) {
                    0 -> m0
                    1 -> m1
                    2 -> m2
                    else -> m3
                }
                buf[i] = (buf[i].toInt() xor m).toByte()
                i++
            }
            val fastEnd = end - 7
            while (i < fastEnd) {
                buf[i] = (buf[i].toInt() xor m0).toByte()
                buf[i + 1] = (buf[i + 1].toInt() xor m1).toByte()
                buf[i + 2] = (buf[i + 2].toInt() xor m2).toByte()
                buf[i + 3] = (buf[i + 3].toInt() xor m3).toByte()
                buf[i + 4] = (buf[i + 4].toInt() xor m0).toByte()
                buf[i + 5] = (buf[i + 5].toInt() xor m1).toByte()
                buf[i + 6] = (buf[i + 6].toInt() xor m2).toByte()
                buf[i + 7] = (buf[i + 7].toInt() xor m3).toByte()
                i += 8
            }
            val fastEnd4 = end - 3
            while (i < fastEnd4) {
                buf[i] = (buf[i].toInt() xor m0).toByte()
                buf[i + 1] = (buf[i + 1].toInt() xor m1).toByte()
                buf[i + 2] = (buf[i + 2].toInt() xor m2).toByte()
                buf[i + 3] = (buf[i + 3].toInt() xor m3).toByte()
                i += 4
            }
            while (i < end) {
                val m = when (i and 3) {
                    0 -> m0
                    1 -> m1
                    2 -> m2
                    else -> m3
                }
                buf[i] = (buf[i].toInt() xor m).toByte()
                i++
            }
        }

        private fun readExactInto(input: InputStream, buf: ByteArray, n: Int, maskKey: ByteArray? = null) {
            var off = 0
            while (off < n) {
                val read = input.read(buf, off, n - off)
                if (read <= 0) throw EOFException("Unexpected WebSocket EOF")
                val nextOff = off + read
                if (maskKey != null) {
                    // Unmask while the freshly read TLS/socket slice is still hot in L1/L2 cache.
                    unmaskRange(buf, off, nextOff, maskKey)
                }
                off = nextOff
            }
        }

        private fun readExact(input: InputStream, n: Int, maskKey: ByteArray? = null): ByteArray {
            val buf = ByteArray(n)
            readExactInto(input, buf, n, maskKey)
            return buf
        }

        private fun readWsFrame(
            input: InputStream,
            hdrBuf: ByteArray = ByteArray(8),
            maskBuf: ByteArray = ByteArray(4),
            allowPool: Boolean = false,
        ): WsFrame? {
            val b1 = input.read()
            if (b1 == -1) return null
            val b2 = input.read()
            if (b2 == -1) return null

            val fin = (b1 and 0x80) != 0
            val opcode = b1 and 0x0F
            val masked = (b2 and 0x80) != 0
            var lenLong = (b2 and 0x7F).toLong()
            if (lenLong == 126L) {
                val hi = input.read()
                val lo = input.read()
                if (hi == -1 || lo == -1) return null
                lenLong = ((hi shl 8) or lo).toLong()
            } else if (lenLong == 127L) {
                var acc = 0L
                for (i in 0 until 8) {
                    val b = input.read()
                    if (b == -1) return null
                    acc = (acc shl 8) or (b.toLong() and 0xFFL)
                }
                lenLong = acc
            }
            if (lenLong < 0L || lenLong > MAX_FRAME_BYTES) {
                throw IOException("WebSocket frame too large: $lenLong")
            }
            val maskKey = if (masked) {
                readExactInto(input, maskBuf, 4, maskKey = null)
                maskBuf
            } else {
                null
            }
            val len = lenLong.toInt()
            if (fin && opcode == OPCODE_BINARY && len >= 8) {
                readExactInto(input, hdrBuf, 8, maskKey)
                val reqId = ((hdrBuf[0].toInt() and 0xFF) shl 24) or
                    ((hdrBuf[1].toInt() and 0xFF) shl 16) or
                    ((hdrBuf[2].toInt() and 0xFF) shl 8) or
                    (hdrBuf[3].toInt() and 0xFF)
                val statusCode = ((hdrBuf[4].toInt() and 0xFF) shl 24) or
                    ((hdrBuf[5].toInt() and 0xFF) shl 16) or
                    ((hdrBuf[6].toInt() and 0xFF) shl 8) or
                    (hdrBuf[7].toInt() and 0xFF)
                val bodyLen = len - 8
                val usePool = allowPool && bodyLen == POOL_SLAB_SIZE
                val body = when {
                    bodyLen == 0 -> ByteArray(0)
                    usePool -> borrowSlab1M()
                    else -> ByteArray(bodyLen)
                }
                if (bodyLen > 0) {
                    try {
                        // Header is 8 bytes (multiple of 4), so maskKey phase at body[0] stays aligned at 0.
                        readExactInto(input, body, bodyLen, maskKey)
                    } catch (t: Throwable) {
                        if (usePool) returnSlab1M(body)
                        throw t
                    }
                }
                return WsFrame(
                    fin = true,
                    opcode = OPCODE_BINARY,
                    payload = body,
                    payloadLength = bodyLen,
                    payloadPooled = usePool,
                    binaryReqId = reqId,
                    binaryStatusCode = statusCode,
                    hasSplitBinaryHeader = true,
                )
            }
            val payload = if (len > 0) readExact(input, len, maskKey) else ByteArray(0)
            return WsFrame(fin, opcode, payload)
        }

        private fun writeWsFrame(
            output: OutputStream,
            writeLock: Any,
            closed: AtomicBoolean,
            opcode: Int,
            payload: ByteArray,
        ) {
            val len = payload.size
            synchronized(writeLock) {
                if (closed.get() && opcode != OPCODE_CLOSE) throw IOException("WebSocket closed")
                output.write(0x80 or (opcode and 0x0F))
                when {
                    len <= 125 -> output.write(len)
                    len <= 65535 -> {
                        output.write(126)
                        output.write((len ushr 8) and 0xFF)
                        output.write(len and 0xFF)
                    }
                    else -> {
                        output.write(127)
                        val l = len.toLong()
                        for (shift in 56 downTo 0 step 8) {
                            output.write(((l ushr shift) and 0xFFL).toInt())
                        }
                    }
                }
                if (len > 0) {
                    output.write(payload)
                }
                output.flush()
            }
        }

        private fun writeBinaryRpcFrame(
            output: OutputStream,
            writeLock: Any,
            closed: AtomicBoolean,
            reqId: Int,
            metaUtf8: ByteArray,
            payload: ByteArray,
        ) {
            val totalLen = 8L + metaUtf8.size.toLong() + payload.size.toLong()
            if (totalLen > MAX_FRAME_BYTES) {
                throw IOException("Binary RPC frame too large: $totalLen")
            }
            val hdr = byteArrayOf(
                ((reqId ushr 24) and 0xFF).toByte(),
                ((reqId ushr 16) and 0xFF).toByte(),
                ((reqId ushr 8) and 0xFF).toByte(),
                (reqId and 0xFF).toByte(),
                ((metaUtf8.size ushr 24) and 0xFF).toByte(),
                ((metaUtf8.size ushr 16) and 0xFF).toByte(),
                ((metaUtf8.size ushr 8) and 0xFF).toByte(),
                (metaUtf8.size and 0xFF).toByte(),
            )
            synchronized(writeLock) {
                if (closed.get()) throw IOException("WebSocket closed")
                output.write(0x80 or OPCODE_BINARY)
                when {
                    totalLen <= 125L -> output.write(totalLen.toInt())
                    totalLen <= 65535L -> {
                        val len16 = totalLen.toInt()
                        output.write(126)
                        output.write((len16 ushr 8) and 0xFF)
                        output.write(len16 and 0xFF)
                    }
                    else -> {
                        output.write(127)
                        for (shift in 56 downTo 0 step 8) {
                            output.write(((totalLen ushr shift) and 0xFFL).toInt())
                        }
                    }
                }
                output.write(hdr)
                if (metaUtf8.isNotEmpty()) output.write(metaUtf8)
                if (payload.isNotEmpty()) output.write(payload)
                output.flush()
            }
        }
    }

    internal fun activeDataLaneCount(): Int = dataLanes.count { !it.closed.get() }

    internal fun attachDataLane(
        laneIndex: Int,
        hostSecret: String,
        candidateNonce: String,
        laneInput: InputStream,
        laneOutput: OutputStream,
        laneSetSocketTimeoutMs: (Int) -> Unit,
    ): DataLane? {
        if (closed.get() || !attached) return null
        if (candidateNonce.isBlank() ||
            !MessageDigest.isEqual(
                sessionNonce.toByteArray(Charsets.US_ASCII),
                candidateNonce.toByteArray(Charsets.US_ASCII),
            )
        ) {
            return null
        }
        if (!registry.verifyOwnerSecret(deviceId, hostSecret)) return null
        if (dataLanes.size >= MAX_DATA_LANES) return null

        val lane = DataLane(
            laneIndex = laneIndex,
            laneInput = laneInput,
            laneOutput = laneOutput,
            laneSetSocketTimeoutMs = laneSetSocketTimeoutMs,
        )
        dataLanes.add(lane)
        return lane
    }

    fun runLoop() {
        val pingThread = Thread({
            try {
                while (!closed.get()) {
                    Thread.sleep(5_000L)
                    if (closed.get()) break
                    if (attached) {
                        sendControlFrame(OPCODE_PING, ByteArray(0))
                    }
                }
            } catch (_: InterruptedException) {
                // Stopping normally
            } catch (_: Throwable) {
                close()
            }
        }, "servy-ws-ping-$deviceId").apply {
            isDaemon = true
            start()
        }

        try {
            // Require auth hello within 6 seconds
            runCatching { setSocketTimeoutMs(6_000) }
            val msgBuf = ByteArrayOutputStream()
            val hdrBuf = ByteArray(8)
            val maskBuf = ByteArray(4)
            var fragmentedOpcode = -1

            while (!closed.get()) {
                val frame = readWsFrame(input, hdrBuf, maskBuf, allowPool = true) ?: break
                when (frame.opcode) {
                    OPCODE_CLOSE -> {
                        sendControlFrame(OPCODE_CLOSE, ByteArray(0))
                        break
                    }
                    OPCODE_PING -> {
                        registry.touchHost(deviceId, this)
                        sendControlFrame(OPCODE_PONG, frame.payload)
                    }
                    OPCODE_PONG -> {
                        registry.touchHost(deviceId, this)
                    }
                    OPCODE_TEXT, OPCODE_BINARY, OPCODE_CONT -> {
                        if (frame.opcode != OPCODE_CONT && frame.fin) {
                            // Zero-copy fast path for single-frame messages (avoids ByteArrayOutputStream + toByteArray)
                            msgBuf.reset()
                            fragmentedOpcode = -1
                            if (frame.opcode == OPCODE_TEXT) {
                                handleTextMessage(String(frame.payload, Charsets.UTF_8))
                            } else if (frame.opcode == OPCODE_BINARY) {
                                if (frame.hasSplitBinaryHeader) {
                                    completeBinaryRpc(
                                        frame.binaryReqId,
                                        frame.binaryStatusCode,
                                        frame.payload,
                                        frame.payloadLength,
                                        frame.payloadPooled,
                                    )
                                } else {
                                    handleBinaryMessage(frame.payload)
                                }
                            }
                        } else {
                            val effectiveOpcode = if (frame.opcode == OPCODE_CONT) fragmentedOpcode else frame.opcode
                            if (frame.opcode != OPCODE_CONT) {
                                msgBuf.reset()
                                fragmentedOpcode = frame.opcode
                            }
                            if (msgBuf.size() + frame.payload.size > MAX_FRAME_BYTES) {
                                sendCloseWithCode(1009, "Message too large")
                                break
                            }
                            msgBuf.write(frame.payload)
                            if (frame.fin) {
                                val fullBytes = msgBuf.toByteArray()
                                msgBuf.reset()
                                fragmentedOpcode = -1
                                if (effectiveOpcode == OPCODE_TEXT) {
                                    handleTextMessage(String(fullBytes, Charsets.UTF_8))
                                } else if (effectiveOpcode == OPCODE_BINARY) {
                                    handleBinaryMessage(fullBytes)
                                }
                            }
                        }
                    }
                }
            }
        } catch (_: Throwable) {
            // Client disconnected or timed out
        } finally {
            pingThread.interrupt()
            close()
        }
    }

    private fun handleTextMessage(text: String) {
        val obj = runCatching { MiniJson.parseObject(text) }.getOrNull() ?: return
        if (!attached) {
            val type = obj["type"] as? String
            if (type != "hello") {
                sendCloseWithCode(4001, "Expected hello frame")
                close()
                return
            }
            val secret = obj["hostSecret"] as? String ?: ""
            val roots = parseStringList(obj["roots"])
            val writableRoots = parseStringList(obj["writableRoots"]).filter { roots.contains(it) }
            when (val res = registry.attachHostSession(deviceId, secret, roots, this, hostIp, userAgentHint, writableRoots)) {
                is DeviceHubRegistry.AttachResult.Ok -> {
                    attached = true
                    advertisedWritableRoots = writableRoots
                    runCatching { setSocketTimeoutMs(30_000) }
                    sendText(
                        MiniJson.obj(
                            "type" to "welcome",
                            "deviceId" to deviceId,
                            "sessionNonce" to sessionNonce,
                            "recommendedLanes" to RECOMMENDED_LANES,
                            "roots" to MiniJson.RawJson(MiniJson.arr(roots.map { "\"${MiniJson.escape(it)}\"" })),
                            "writableRoots" to MiniJson.RawJson(MiniJson.arr(writableRoots.map { "\"${MiniJson.escape(it)}\"" })),
                        )
                    )
                }
                is DeviceHubRegistry.AttachResult.Err -> {
                    sendCloseWithCode(res.wsCloseCode, res.reason)
                    close()
                }
            }
            return
        }

        registry.touchHost(deviceId, this)
        val type = obj["type"] as? String
        if (type == "roots") {
            statCache.clear()
            val nextRoots = parseStringList(obj["roots"])
            val nextWritable = parseStringList(obj["writableRoots"]).filter { nextRoots.contains(it) }
            advertisedWritableRoots = nextWritable
            registry.updateHostRoots(deviceId, this, nextRoots, nextWritable)
            return
        }
        if (type == "heartbeat" || type == "pong") {
            return
        }

        val reqId = (obj["reqId"] as? Number)?.toInt() ?: return
        val entry = pending.remove(reqId) ?: return
        entry.fut.complete(RpcReply.JsonReply(obj))
    }

    private fun handleBinaryMessage(bytes: ByteArray) {
        if (!attached || bytes.size < 8) return
        val reqId = ((bytes[0].toInt() and 0xFF) shl 24) or
            ((bytes[1].toInt() and 0xFF) shl 16) or
            ((bytes[2].toInt() and 0xFF) shl 8) or
            (bytes[3].toInt() and 0xFF)
        val statusCode = ((bytes[4].toInt() and 0xFF) shl 24) or
            ((bytes[5].toInt() and 0xFF) shl 16) or
            ((bytes[6].toInt() and 0xFF) shl 8) or
            (bytes[7].toInt() and 0xFF)
        val payload = if (bytes.size > 8) bytes.copyOfRange(8, bytes.size) else ByteArray(0)
        completeBinaryRpc(reqId, statusCode, payload)
    }

    private fun completeBinaryRpc(
        reqId: Int,
        statusCode: Int,
        payload: ByteArray,
        payloadLength: Int = payload.size,
        payloadPooled: Boolean = false,
    ) {
        if (!attached) {
            if (payloadPooled) returnSlab1M(payload)
            return
        }
        registry.touchHost(deviceId, this)
        val entry = pending.remove(reqId)
        if (entry == null) {
            if (payloadPooled) returnSlab1M(payload)
            return
        }
        if (entry.pooled) {
            val slab = PooledSlab(payload, payloadLength, payloadPooled)
            if (!entry.fut.complete(RpcReply.PooledBytesReply(statusCode, slab))) {
                slab.release()
            }
        } else {
            val owned = if (payloadPooled) {
                val copy = payload.copyOf(payloadLength)
                returnSlab1M(payload)
                copy
            } else {
                payload
            }
            entry.fut.complete(RpcReply.BytesReply(statusCode, owned))
        }
    }

    override fun listDirectory(virtualPath: String): Result<RemoteListResult> {
        val resp = sendRpc(
            MiniJson.obj("op" to "list", "path" to virtualPath)
        ) ?: return Result.failure(IOException("Device offline or timed out"))
        val json = (resp as? RpcReply.JsonReply)?.obj
            ?: return Result.failure(IOException("Invalid response from device"))
        if (json["ok"] != true) {
            return Result.failure(IOException(json["error"] as? String ?: "Not found"))
        }
        val rawEntries = json["entries"] as? List<*> ?: emptyList<Any?>()
        val parsed = rawEntries.mapNotNull { item ->
            val m = item as? Map<*, *> ?: return@mapNotNull null
            parseMeta(m)
        }
        val now = System.currentTimeMillis()
        parsed.forEach { statCache[it.path] = CachedStat(it, now + STAT_CACHE_TTL_MS) }
        return Result.success(
            RemoteListResult(
                path = json["path"] as? String ?: virtualPath,
                entries = parsed,
            )
        )
    }

    override fun stat(virtualPath: String): RemoteFileMeta? {
        val now = System.currentTimeMillis()
        val cached = statCache[virtualPath]
        if (cached != null && cached.expiresAtMs > now) {
            return cached.meta
        }
        val resp = sendRpc(
            MiniJson.obj("op" to "stat", "path" to virtualPath)
        ) as? RpcReply.JsonReply ?: return null
        if (resp.obj["ok"] != true) return null
        val metaMap = resp.obj["entry"] as? Map<*, *> ?: return null
        val meta = parseMeta(metaMap) ?: return null
        statCache[virtualPath] = CachedStat(meta, System.currentTimeMillis() + STAT_CACHE_TTL_MS)
        return meta
    }

    override fun sendP2pOffer(offerSdp: String): String? {
        if (closed.get() || !attached || offerSdp.isBlank()) return null
        val payload = MiniJson.obj("op" to "p2p-offer", "sdp" to offerSdp)
        val started = sendRpcAsync(payload, allowDataLane = false) ?: return null
        val (id, fut) = started
        val reply = try {
            fut.get(P2P_SIGNAL_TIMEOUT_MS, TimeUnit.MILLISECONDS) as? RpcReply.JsonReply
        } catch (_: Throwable) {
            pending.remove(id)
            null
        } ?: return null
        if (reply.obj["ok"] != true) return null
        return (reply.obj["sdp"] as? String)?.takeIf { it.isNotBlank() }
    }

    override fun writableRoots(): List<String> = advertisedWritableRoots

    override fun createDirectory(parentVirtualPath: String, name: String): Result<RemoteFileMeta> {
        if (!canWritePath(parentVirtualPath)) {
            return Result.failure(IOException("Target folder on device is read-only"))
        }
        val resp = sendRpc(
            MiniJson.obj("op" to "mkdir", "parent" to parentVirtualPath, "name" to name)
        ) ?: return Result.failure(IOException("Device offline or timed out"))
        val json = (resp as? RpcReply.JsonReply)?.obj
            ?: return Result.failure(IOException("Invalid response from device"))
        if (json["ok"] != true) {
            return Result.failure(IOException(json["error"] as? String ?: "Unable to create folder"))
        }
        statCache.clear()
        val entry = (json["entry"] as? Map<*, *>)?.let(::parseMeta)
            ?: RemoteFileMeta(
                name = name,
                path = parentVirtualPath.trimEnd('/') + "/" + name,
                isDirectory = true,
                size = 0L,
                lastModified = System.currentTimeMillis(),
                mimeType = "inode/directory",
                mediaKind = "OTHER",
                isMountRoot = false,
            )
        return Result.success(entry)
    }

    override fun initWrite(
        parentVirtualPath: String,
        fileName: String,
        totalSize: Long,
        lastModified: Long,
    ): Result<RemoteWriteInit> {
        if (!canWritePath(parentVirtualPath)) {
            return Result.failure(IOException("Target folder on device is read-only"))
        }
        val resp = sendRpc(
            MiniJson.obj(
                "op" to "write_init",
                "path" to parentVirtualPath,
                "name" to fileName,
                "size" to totalSize,
                "lastModified" to lastModified,
            )
        ) ?: return Result.failure(IOException("Device offline or timed out"))
        val json = (resp as? RpcReply.JsonReply)?.obj
            ?: return Result.failure(IOException("Invalid response from device"))
        if (json["ok"] != true) {
            return Result.failure(IOException(json["error"] as? String ?: "Remote upload rejected"))
        }
        val writeId = (json["writeId"] as? String)?.trim().orEmpty()
        if (writeId.isEmpty()) {
            return Result.failure(IOException("Missing write session id from device"))
        }
        val targetPath = (json["path"] as? String).orEmpty()
        val chunkSize = (json["chunkSize"] as? Number)?.toInt()?.coerceIn(256 * 1024, 8 * 1024 * 1024)
            ?: (4 * 1024 * 1024)
        return Result.success(RemoteWriteInit(writeId = writeId, targetPath = targetPath, chunkSize = chunkSize))
    }

    override fun writeChunk(writeId: String, offset: Long, bytes: ByteArray): Result<Unit> {
        if (closed.get() || !attached) return Result.failure(IOException("Device offline"))
        if (writeId.isBlank() || offset < 0L) return Result.failure(IOException("Invalid write chunk"))
        val metaUtf8 = MiniJson.obj(
            "op" to "write_chunk",
            "writeId" to writeId,
            "offset" to offset,
        ).toByteArray(Charsets.UTF_8)
        val started = sendBinaryChunkRpcAsync(metaUtf8, bytes)
            ?: return Result.failure(IOException("Unable to send chunk to device"))
        val (id, fut) = started
        val resp = try {
            fut.get(60_000L, TimeUnit.MILLISECONDS)
        } catch (t: Throwable) {
            pending.remove(id)
            return Result.failure(IOException(t.message ?: "Write chunk timed out"))
        }
        val json = (resp as? RpcReply.JsonReply)?.obj
            ?: return Result.failure(IOException("Invalid write acknowledgement"))
        if (json["ok"] != true) {
            return Result.failure(IOException(json["error"] as? String ?: "Write failed on device"))
        }
        return Result.success(Unit)
    }

    override fun finishWrite(writeId: String): Result<RemoteFileMeta> {
        if (closed.get() || !attached) return Result.failure(IOException("Device offline"))
        val started = sendRpcAsync(
            MiniJson.obj("op" to "write_finish", "writeId" to writeId),
            allowDataLane = false,
        ) ?: return Result.failure(IOException("Device offline"))
        val (id, fut) = started
        val resp = try {
            fut.get(60_000L, TimeUnit.MILLISECONDS)
        } catch (t: Throwable) {
            pending.remove(id)
            return Result.failure(IOException(t.message ?: "Finish write timed out"))
        }
        val json = (resp as? RpcReply.JsonReply)?.obj
            ?: return Result.failure(IOException("Invalid finish response"))
        if (json["ok"] != true) {
            return Result.failure(IOException(json["error"] as? String ?: "Unable to finalize file on device"))
        }
        statCache.clear()
        val entry = (json["entry"] as? Map<*, *>)?.let(::parseMeta)
            ?: RemoteFileMeta(
                name = (json["name"] as? String).orEmpty(),
                path = (json["path"] as? String).orEmpty(),
                isDirectory = false,
                size = (json["size"] as? Number)?.toLong()?.coerceAtLeast(0L) ?: 0L,
                lastModified = System.currentTimeMillis(),
                mimeType = "application/octet-stream",
                mediaKind = "OTHER",
                isMountRoot = false,
            )
        return Result.success(entry)
    }

    override fun abortWrite(writeId: String) {
        if (closed.get() || !attached || writeId.isBlank()) return
        runCatching {
            sendText(MiniJson.obj("op" to "write_abort", "writeId" to writeId))
        }
    }

    override fun readRange(virtualPath: String, start: Long, endInclusive: Long): ByteArray? {
        if (endInclusive < start || start < 0L) return ByteArray(0)
        return runCatching {
            readRangeAsync(virtualPath, start, endInclusive).get(RPC_TIMEOUT_MS, TimeUnit.MILLISECONDS)
        }.getOrNull()
    }

    override fun readRangeAsync(virtualPath: String, start: Long, endInclusive: Long): CompletableFuture<ByteArray?> =
        readRangeAsyncWithId(virtualPath, start, endInclusive, urgent = false).second

    override fun readRangeAsync(
        virtualPath: String,
        start: Long,
        endInclusive: Long,
        urgent: Boolean,
    ): CompletableFuture<ByteArray?> = readRangeAsyncWithId(virtualPath, start, endInclusive, urgent).second

    internal fun readRangePooledAsyncWithId(
        virtualPath: String,
        start: Long,
        endInclusive: Long,
        urgent: Boolean,
    ): Pair<Int, CompletableFuture<PooledSlab?>> {
        if (endInclusive < start || start < 0L) {
            return -1 to CompletableFuture.completedFuture(PooledSlab(ByteArray(0), 0, pooled = false))
        }
        val started = sendRpcAsync(
            if (urgent) {
                MiniJson.obj(
                    "op" to "read",
                    "path" to virtualPath,
                    "start" to start,
                    "end" to endInclusive,
                    "urgent" to true,
                )
            } else {
                MiniJson.obj(
                    "op" to "read",
                    "path" to virtualPath,
                    "start" to start,
                    "end" to endInclusive,
                )
            },
            allowDataLane = true,
            pooled = true,
        ) ?: return -1 to CompletableFuture.completedFuture(null)
        val (reqId, fut) = started
        val out = fut.thenApply<PooledSlab?> { resp ->
            when (resp) {
                is RpcReply.PooledBytesReply -> {
                    if (resp.statusCode == 0 || resp.statusCode == 1) {
                        resp.slab
                    } else {
                        resp.slab.release()
                        null
                    }
                }
                is RpcReply.BytesReply -> {
                    if (resp.statusCode == 0 || resp.statusCode == 1) {
                        PooledSlab(resp.bytes, resp.bytes.size, pooled = false)
                    } else {
                        null
                    }
                }
                is RpcReply.JsonReply -> null
            }
        }.exceptionally {
            pending.remove(reqId)
            null
        }
        return reqId to out
    }

    override fun readRangeAsyncWithId(
        virtualPath: String,
        start: Long,
        endInclusive: Long,
        urgent: Boolean,
    ): Pair<Int, CompletableFuture<ByteArray?>> {
        if (endInclusive < start || start < 0L) {
            return -1 to CompletableFuture.completedFuture(ByteArray(0))
        }
        val started = sendRpcAsync(
            if (urgent) {
                MiniJson.obj(
                    "op" to "read",
                    "path" to virtualPath,
                    "start" to start,
                    "end" to endInclusive,
                    "urgent" to true,
                )
            } else {
                MiniJson.obj(
                    "op" to "read",
                    "path" to virtualPath,
                    "start" to start,
                    "end" to endInclusive,
                )
            },
            allowDataLane = true,
            pooled = false,
        ) ?: return -1 to CompletableFuture.completedFuture(null)
        val (reqId, fut) = started
        val out = fut.thenApply<ByteArray?> { resp ->
            when (resp) {
                is RpcReply.BytesReply -> if (resp.statusCode == 0 || resp.statusCode == 1) resp.bytes else null
                is RpcReply.PooledBytesReply -> {
                    val outBytes = if (resp.statusCode == 0 || resp.statusCode == 1) {
                        resp.slab.bytes.copyOf(resp.slab.length)
                    } else {
                        null
                    }
                    resp.slab.release()
                    outBytes
                }
                is RpcReply.JsonReply -> null
            }
        }.exceptionally {
            pending.remove(reqId)
            null
        }
        return reqId to out
    }

    override fun cancelReadRequests(reqIds: List<Int>) {
        if (closed.get() || !attached || reqIds.isEmpty()) return
        val cancelledByLane = LinkedHashMap<DataLane?, MutableList<Int>>()
        for (id in reqIds) {
            if (id <= 0) continue
            val entry = pending.remove(id)
            if (entry != null) {
                entry.fut.cancel(false)
                cancelledByLane.getOrPut(entry.lane) { ArrayList() }.add(id)
            }
        }
        if (cancelledByLane.isEmpty()) return
        for ((lane, ids) in cancelledByLane) {
            val idsJson = ids.joinToString(",", prefix = "[", postfix = "]")
            val cancelMsg = "{\"op\":\"cancel\",\"ids\":$idsJson}"
            runCatching {
                if (lane != null && !lane.closed.get()) {
                    lane.sendText(cancelMsg)
                } else {
                    sendText(cancelMsg)
                }
            }
        }
    }

    override fun ping(): Boolean {
        if (closed.get() || !attached) return false
        return runCatching {
            sendControlFrame(OPCODE_PING, ByteArray(0))
            true
        }.getOrDefault(false)
    }

    override fun close() {
        if (!closed.compareAndSet(false, true)) return
        if (attached) {
            attached = false
            registry.detachHostSession(deviceId, this)
        }
        val err = IOException("Device went offline")
        pending.keys.forEach { key ->
            pending.remove(key)?.fut?.completeExceptionally(err)
        }
        statCache.clear()
        val lanesSnapshot = dataLanes.toList()
        dataLanes.clear()
        lanesSnapshot.forEach { runCatching { it.close() } }
        runCatching { output.close() }
        runCatching { input.close() }
    }

    private fun pickLeastLoadedLane(): DataLane? {
        val snapshot = dataLanes.toList()
        if (snapshot.isEmpty()) return null
        val n = snapshot.size
        val startIdx = (laneDispatchCursor.getAndIncrement() and 0x7FFFFFFF) % n
        var best: DataLane? = null
        var bestLoad = Int.MAX_VALUE
        for (offset in 0 until n) {
            val candidate = snapshot[(startIdx + offset) % n]
            if (candidate.closed.get()) continue
            val load = candidate.inFlightReads.get()
            if (load < bestLoad) {
                best = candidate
                bestLoad = load
                if (load == 0) break
            }
        }
        return best
    }

    private fun sendRpcAsync(
        payloadWithoutReqIdJson: String,
        allowDataLane: Boolean = false,
        pooled: Boolean = false,
    ): Pair<Int, CompletableFuture<RpcReply>>? {
        if (closed.get() || !attached) return null
        val id = reqSeq.getAndIncrement()
        val withId = "{\"reqId\":$id," + payloadWithoutReqIdJson.removePrefix("{")

        if (allowDataLane) {
            val lane = pickLeastLoadedLane()
            if (lane != null) {
                val fut = CompletableFuture<RpcReply>()
                pending[id] = PendingEntry(fut, lane, pooled = pooled)
                lane.inFlightReads.incrementAndGet()
                val decremented = AtomicBoolean(false)
                fun releaseLaneSlot() {
                    if (decremented.compareAndSet(false, true)) {
                        lane.inFlightReads.decrementAndGet()
                    }
                }
                fut.whenComplete { _, _ -> releaseLaneSlot() }
                val sentOnLane = try {
                    lane.sendText(withId)
                    true
                } catch (_: Throwable) {
                    pending.remove(id)
                    releaseLaneSlot()
                    runCatching { lane.close() }
                    false
                }
                if (sentOnLane) return id to fut
            }
        }

        val fut = CompletableFuture<RpcReply>()
        pending[id] = PendingEntry(fut, null, pooled = pooled)
        return try {
            sendText(withId)
            id to fut
        } catch (_: Throwable) {
            pending.remove(id)
            null
        }
    }

    private fun sendBinaryChunkRpcAsync(
        metaUtf8: ByteArray,
        payload: ByteArray,
    ): Pair<Int, CompletableFuture<RpcReply>>? {
        if (closed.get() || !attached) return null
        val id = reqSeq.getAndIncrement()
        val lane = pickLeastLoadedLane()
        if (lane != null) {
            val fut = CompletableFuture<RpcReply>()
            pending[id] = PendingEntry(fut, lane)
            lane.inFlightReads.incrementAndGet()
            val decremented = AtomicBoolean(false)
            fun releaseLaneSlot() {
                if (decremented.compareAndSet(false, true)) {
                    lane.inFlightReads.decrementAndGet()
                }
            }
            fut.whenComplete { _, _ -> releaseLaneSlot() }
            val sentOnLane = try {
                lane.sendBinaryChunkRpc(id, metaUtf8, payload)
                true
            } catch (_: Throwable) {
                pending.remove(id)
                releaseLaneSlot()
                runCatching { lane.close() }
                false
            }
            if (sentOnLane) return id to fut
        }

        val fut = CompletableFuture<RpcReply>()
        pending[id] = PendingEntry(fut, null)
        return try {
            writeBinaryRpcFrame(output, writeLock, closed, id, metaUtf8, payload)
            id to fut
        } catch (_: Throwable) {
            pending.remove(id)
            null
        }
    }

    private fun sendRpc(payloadWithoutReqIdJson: String): RpcReply? {
        val started = sendRpcAsync(payloadWithoutReqIdJson, allowDataLane = false) ?: return null
        val (id, fut) = started
        return try {
            fut.get(RPC_TIMEOUT_MS, TimeUnit.MILLISECONDS)
        } catch (_: Throwable) {
            pending.remove(id)
            null
        }
    }

    private fun parseMeta(m: Map<*, *>): RemoteFileMeta? {
        val name = m["name"] as? String ?: return null
        val path = m["path"] as? String ?: return null
        return RemoteFileMeta(
            name = name,
            path = path,
            isDirectory = m["isDirectory"] == true,
            size = (m["size"] as? Number)?.toLong()?.coerceAtLeast(0L) ?: 0L,
            lastModified = (m["lastModified"] as? Number)?.toLong()?.coerceAtLeast(0L) ?: 0L,
            mimeType = m["mimeType"] as? String ?: "application/octet-stream",
            mediaKind = m["mediaKind"] as? String ?: "OTHER",
            isMountRoot = m["isMountRoot"] == true,
        )
    }

    private fun parseStringList(raw: Any?): List<String> =
        (raw as? List<*>)?.mapNotNull { it as? String } ?: emptyList()

    private fun sendText(text: String) {
        writeWsFrame(output, writeLock, closed, OPCODE_TEXT, text.toByteArray(Charsets.UTF_8))
    }

    private fun sendControlFrame(opcode: Int, payload: ByteArray) {
        val capped = if (payload.size > 125) payload.copyOf(125) else payload
        writeWsFrame(output, writeLock, closed, opcode, capped)
    }

    private fun sendCloseWithCode(code: Int, reason: String) {
        val reasonBytes = reason.toByteArray(Charsets.UTF_8)
        val take = minOf(123, reasonBytes.size)
        val body = ByteArray(2 + take)
        body[0] = ((code ushr 8) and 0xFF).toByte()
        body[1] = (code and 0xFF).toByte()
        System.arraycopy(reasonBytes, 0, body, 2, take)
        runCatching { writeWsFrame(output, writeLock, closed, OPCODE_CLOSE, body) }
    }
}
