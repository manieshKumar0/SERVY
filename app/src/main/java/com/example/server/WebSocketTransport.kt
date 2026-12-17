package com.example.server

import java.io.ByteArrayOutputStream
import java.io.EOFException
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.security.MessageDigest
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ConcurrentHashMap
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

    private sealed class RpcReply {
        data class JsonReply(val obj: Map<String, Any?>) : RpcReply()
        data class BytesReply(val statusCode: Int, val bytes: ByteArray) : RpcReply()
    }

    private data class CachedStat(val meta: RemoteFileMeta, val expiresAtMs: Long)

    private val reqSeq = AtomicInteger(1)
    private val pending = ConcurrentHashMap<Int, CompletableFuture<RpcReply>>()
    private val statCache = ConcurrentHashMap<String, CachedStat>()
    private val writeLock = Any()
    private val closed = AtomicBoolean(false)
    @Volatile
    private var attached = false

    companion object {
        private const val OPCODE_CONT = 0x0
        private const val OPCODE_TEXT = 0x1
        private const val OPCODE_BINARY = 0x2
        private const val OPCODE_CLOSE = 0x8
        private const val OPCODE_PING = 0x9
        private const val OPCODE_PONG = 0xA
        private const val MAX_FRAME_BYTES = 12 * 1024 * 1024
        private const val RPC_TIMEOUT_MS = 25_000L
        private const val STAT_CACHE_TTL_MS = 15_000L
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
            var fragmentedOpcode = -1

            while (!closed.get()) {
                val frame = readFrame() ?: break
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
                                    completeBinaryRpc(frame.binaryReqId, frame.binaryStatusCode, frame.payload)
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
            when (val res = registry.attachHostSession(deviceId, secret, roots, this, hostIp, userAgentHint)) {
                is DeviceHubRegistry.AttachResult.Ok -> {
                    attached = true
                    runCatching { setSocketTimeoutMs(30_000) }
                    sendText(
                        MiniJson.obj(
                            "type" to "welcome",
                            "deviceId" to deviceId,
                            "roots" to MiniJson.RawJson(MiniJson.arr(roots.map { "\"${MiniJson.escape(it)}\"" })),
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
            registry.updateHostRoots(deviceId, this, parseStringList(obj["roots"]))
            return
        }
        if (type == "heartbeat" || type == "pong") {
            return
        }

        val reqId = (obj["reqId"] as? Number)?.toInt() ?: return
        val fut = pending.remove(reqId) ?: return
        fut.complete(RpcReply.JsonReply(obj))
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

    private fun completeBinaryRpc(reqId: Int, statusCode: Int, payload: ByteArray) {
        if (!attached) return
        registry.touchHost(deviceId, this)
        val fut = pending.remove(reqId) ?: return
        fut.complete(RpcReply.BytesReply(statusCode, payload))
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
            }
        ) ?: return -1 to CompletableFuture.completedFuture(null)
        val (reqId, fut) = started
        val out = fut.thenApply<ByteArray?> { resp ->
            when (resp) {
                is RpcReply.BytesReply -> if (resp.statusCode == 0 || resp.statusCode == 1) resp.bytes else null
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
        val cancelled = ArrayList<Int>(reqIds.size)
        for (id in reqIds) {
            if (id <= 0) continue
            val fut = pending.remove(id)
            if (fut != null) {
                fut.cancel(false)
                cancelled.add(id)
            }
        }
        if (cancelled.isEmpty()) return
        val idsJson = cancelled.joinToString(",", prefix = "[", postfix = "]")
        runCatching {
            sendText("{\"op\":\"cancel\",\"ids\":$idsJson}")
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
            pending.remove(key)?.completeExceptionally(err)
        }
        statCache.clear()
        runCatching { output.close() }
        runCatching { input.close() }
    }

    private fun sendRpcAsync(payloadWithoutReqIdJson: String): Pair<Int, CompletableFuture<RpcReply>>? {
        if (closed.get() || !attached) return null
        val id = reqSeq.getAndIncrement()
        val fut = CompletableFuture<RpcReply>()
        pending[id] = fut
        val withId = "{\"reqId\":$id," + payloadWithoutReqIdJson.removePrefix("{")
        return try {
            sendText(withId)
            id to fut
        } catch (_: Throwable) {
            pending.remove(id)
            null
        }
    }

    private fun sendRpc(payloadWithoutReqIdJson: String): RpcReply? {
        val started = sendRpcAsync(payloadWithoutReqIdJson) ?: return null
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

    private data class WsFrame(
        val fin: Boolean,
        val opcode: Int,
        val payload: ByteArray,
        val binaryReqId: Int = 0,
        val binaryStatusCode: Int = 0,
        val hasSplitBinaryHeader: Boolean = false,
    )

    private fun unmask(buf: ByteArray, maskKey: ByteArray) {
        val len = buf.size
        if (len == 0) return
        val m0 = maskKey[0].toInt() and 0xFF
        val m1 = maskKey[1].toInt() and 0xFF
        val m2 = maskKey[2].toInt() and 0xFF
        val m3 = maskKey[3].toInt() and 0xFF
        var i = 0
        val fastEnd = len - 3
        while (i < fastEnd) {
            buf[i] = ((buf[i].toInt() and 0xFF) xor m0).toByte()
            buf[i + 1] = ((buf[i + 1].toInt() and 0xFF) xor m1).toByte()
            buf[i + 2] = ((buf[i + 2].toInt() and 0xFF) xor m2).toByte()
            buf[i + 3] = ((buf[i + 3].toInt() and 0xFF) xor m3).toByte()
            i += 4
        }
        while (i < len) {
            val m = when (i and 3) {
                0 -> m0
                1 -> m1
                2 -> m2
                else -> m3
            }
            buf[i] = ((buf[i].toInt() and 0xFF) xor m).toByte()
            i++
        }
    }

    private fun readFrame(): WsFrame? {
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
        val maskKey = if (masked) readExact(4) else null
        val len = lenLong.toInt()
        if (fin && opcode == OPCODE_BINARY && len >= 8) {
            val hdr = readExact(8)
            if (maskKey != null) unmask(hdr, maskKey)
            val reqId = ((hdr[0].toInt() and 0xFF) shl 24) or
                ((hdr[1].toInt() and 0xFF) shl 16) or
                ((hdr[2].toInt() and 0xFF) shl 8) or
                (hdr[3].toInt() and 0xFF)
            val statusCode = ((hdr[4].toInt() and 0xFF) shl 24) or
                ((hdr[5].toInt() and 0xFF) shl 16) or
                ((hdr[6].toInt() and 0xFF) shl 8) or
                (hdr[7].toInt() and 0xFF)
            val bodyLen = len - 8
            val body = if (bodyLen > 0) readExact(bodyLen) else ByteArray(0)
            if (maskKey != null && bodyLen > 0) {
                // Header is 8 bytes (multiple of 4), so maskKey phase at body[0] stays aligned at 0
                unmask(body, maskKey)
            }
            return WsFrame(
                fin = true,
                opcode = OPCODE_BINARY,
                payload = body,
                binaryReqId = reqId,
                binaryStatusCode = statusCode,
                hasSplitBinaryHeader = true,
            )
        }
        val payload = if (len > 0) readExact(len) else ByteArray(0)
        if (maskKey != null && len > 0) {
            unmask(payload, maskKey)
        }
        return WsFrame(fin, opcode, payload)
    }

    private fun readExact(n: Int): ByteArray {
        val buf = ByteArray(n)
        var off = 0
        while (off < n) {
            val read = input.read(buf, off, n - off)
            if (read <= 0) throw EOFException("Unexpected WebSocket EOF")
            off += read
        }
        return buf
    }

    private fun sendText(text: String) {
        sendFrame(OPCODE_TEXT, text.toByteArray(Charsets.UTF_8))
    }

    private fun sendControlFrame(opcode: Int, payload: ByteArray) {
        val capped = if (payload.size > 125) payload.copyOf(125) else payload
        sendFrame(opcode, capped)
    }

    private fun sendCloseWithCode(code: Int, reason: String) {
        val reasonBytes = reason.toByteArray(Charsets.UTF_8)
        val take = minOf(123, reasonBytes.size)
        val body = ByteArray(2 + take)
        body[0] = ((code ushr 8) and 0xFF).toByte()
        body[1] = (code and 0xFF).toByte()
        System.arraycopy(reasonBytes, 0, body, 2, take)
        runCatching { sendFrame(OPCODE_CLOSE, body) }
    }

    private fun sendFrame(opcode: Int, payload: ByteArray) {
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
}
