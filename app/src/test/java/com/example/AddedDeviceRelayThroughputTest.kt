package com.example

import com.example.server.DeviceHubRegistry
import com.example.server.LocalHttpServer
import com.example.server.MiniJson
import com.example.server.ServerConfig
import com.example.server.WebDashboardHtml
import com.example.server.WebSocketHostSession
import com.example.storage.VirtualStorage
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.net.HttpURLConnection
import java.net.Socket
import java.net.URL
import java.util.concurrent.atomic.AtomicIntegerArray
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AddedDeviceRelayThroughputTest {

    private fun readHttpHeaders(input: InputStream): Pair<String, Map<String, String>> {
        val raw = ByteArrayOutputStream()
        var matched = 0
        while (true) {
            val b = input.read()
            if (b == -1) break
            raw.write(b)
            matched = when (matched) {
                0 -> if (b == '\r'.code) 1 else 0
                1 -> if (b == '\n'.code) 2 else if (b == '\r'.code) 1 else 0
                2 -> if (b == '\r'.code) 3 else 0
                3 -> if (b == '\n'.code) 4 else if (b == '\r'.code) 1 else 0
                else -> 0
            }
            if (matched == 4) break
        }
        val lines = raw.toString(Charsets.ISO_8859_1.name()).split("\r\n").filter { it.isNotEmpty() }
        val status = lines.firstOrNull().orEmpty()
        val headers = LinkedHashMap<String, String>()
        for (line in lines.drop(1)) {
            val idx = line.indexOf(':')
            if (idx > 0) headers[line.substring(0, idx).trim().lowercase()] = line.substring(idx + 1).trim()
        }
        return status to headers
    }

    private fun sendMaskedFrame(out: OutputStream, opcode: Int, payload: ByteArray, mask: ByteArray = byteArrayOf(0x37, 0xFA.toByte(), 0x21, 0x3D)) {
        val len = payload.size
        synchronized(out) {
            out.write(0x80 or (opcode and 0x0F))
            when {
                len <= 125 -> out.write(0x80 or len)
                len <= 65535 -> {
                    out.write(0x80 or 126)
                    out.write((len ushr 8) and 0xFF)
                    out.write(len and 0xFF)
                }
                else -> {
                    out.write(0x80 or 127)
                    val l = len.toLong()
                    for (shift in 56 downTo 0 step 8) {
                        out.write(((l ushr shift) and 0xFFL).toInt())
                    }
                }
            }
            out.write(mask)
            val masked = ByteArray(len)
            for (i in 0 until len) {
                masked[i] = (payload[i].toInt() xor mask[i and 3].toInt()).toByte()
            }
            out.write(masked)
            out.flush()
        }
    }

    private fun readServerFrame(inp: InputStream): Pair<Int, ByteArray>? {
        val b1 = inp.read()
        if (b1 == -1) return null
        val b2 = inp.read()
        if (b2 == -1) return null
        val opcode = b1 and 0x0F
        var len = (b2 and 0x7F).toLong()
        if (len == 126L) {
            len = ((inp.read() shl 8) or inp.read()).toLong()
        } else if (len == 127L) {
            len = 0L
            repeat(8) { len = (len shl 8) or (inp.read().toLong() and 0xFFL) }
        }
        val data = ByteArray(len.toInt())
        var off = 0
        while (off < data.size) {
            val n = inp.read(data, off, data.size - off)
            if (n <= 0) return null
            off += n
        }
        return opcode to data
    }

    @Test
    fun `four lane websocket relay preserves byte integrity across 1mb pooled slabs and tail chunk`() {
        assertEquals(4, WebSocketHostSession.RECOMMENDED_LANES)
        assertEquals(1024 * 1024, WebSocketHostSession.POOL_SLAB_SIZE)

        val storage = VirtualStorage(
            contentResolver = null,
            mountsProvider = { emptyList() },
            excludedPathsProvider = { emptySet() },
        )
        val registry = DeviceHubRegistry()
        val server = LocalHttpServer(
            config = ServerConfig(
                port = 0,
                encrypted = false,
                passcodeEnabled = false,
                allowRemoteWrites = false,
            ),
            storage = storage,
            canWriteProvider = { false },
            deviceRegistry = registry,
        )
        server.start()
        val port = server.actualPort

        // 10 MB + 123 KB (exercises exact 1 MB pooled slabs + non-aligned tail chunk + sliding prefetch)
        val totalBytes = 10 * 1024 * 1024 + 123_457
        val payloadData = ByteArray(totalBytes) { idx -> ((idx * 73 + (idx ushr 9) * 19 + 11) and 0xFF).toByte() }
        val laneCounts = AtomicIntegerArray(4)

        val sockets = mutableListOf<Socket>()
        val threads = mutableListOf<Thread>()

        try {
            // Create device tab
            val createConn = (URL("http://127.0.0.1:$port/api/devices").openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                doOutput = true
                setRequestProperty("Content-Type", "application/json")
            }
            createConn.outputStream.use {
                it.write("""{"name":"Laptop Host","kind":"desktop"}""".toByteArray(Charsets.UTF_8))
            }
            assertEquals(200, createConn.responseCode)
            val created = MiniJson.parseObject(createConn.inputStream.bufferedReader().readText())
            val devMap = created["device"] as Map<*, *>
            val devId = devMap["id"] as String
            val hostSecret = created["hostSecret"] as String
            createConn.disconnect()

            fun openWs(pathAndQuery: String): Triple<Socket, InputStream, OutputStream> {
                val sock = Socket("127.0.0.1", port)
                sock.soTimeout = 15_000
                sock.tcpNoDelay = true
                val out = sock.getOutputStream()
                val inp = sock.getInputStream()
                out.write(
                    (
                        "GET $pathAndQuery HTTP/1.1\r\n" +
                            "Host: 127.0.0.1:$port\r\n" +
                            "Origin: http://127.0.0.1:$port\r\n" +
                            "Upgrade: websocket\r\n" +
                            "Connection: Upgrade\r\n" +
                            "Sec-WebSocket-Key: dGhlIHNhbXBsZSBub25jZQ==\r\n" +
                            "Sec-WebSocket-Version: 13\r\n\r\n"
                        ).toByteArray(Charsets.US_ASCII)
                )
                out.flush()
                val (status, _) = readHttpHeaders(inp)
                assertTrue("Expected 101 Switching Protocols, got $status", status.contains("101"))
                sockets += sock
                return Triple(sock, inp, out)
            }

            val (_, primaryIn, primaryOut) = openWs("/ws/host?deviceId=$devId")
            sendMaskedFrame(
                primaryOut,
                0x1,
                MiniJson.obj(
                    "type" to "hello",
                    "hostSecret" to hostSecret,
                    "roots" to MiniJson.RawJson("""["Media"]"""),
                ).toByteArray(Charsets.UTF_8),
            )
            val welcome = MiniJson.parseObject(String(readServerFrame(primaryIn)!!.second, Charsets.UTF_8))
            assertEquals("welcome", welcome["type"])
            assertEquals(4, (welcome["recommendedLanes"] as Number).toInt())
            val sessionNonce = welcome["sessionNonce"] as String

            // Control responder on primary socket
            threads += Thread {
                try {
                    while (true) {
                        val f = readServerFrame(primaryIn) ?: break
                        if (f.first == 0x9) {
                            sendMaskedFrame(primaryOut, 0xA, f.second)
                        } else if (f.first == 0x8) {
                            break
                        } else if (f.first == 0x1) {
                            val req = MiniJson.parseObject(String(f.second, Charsets.UTF_8))
                            if (req["op"] == "stat") {
                                val reqId = (req["reqId"] as Number).toInt()
                                val reply = MiniJson.obj(
                                    "reqId" to reqId,
                                    "ok" to true,
                                    "entry" to MiniJson.RawJson(
                                        MiniJson.obj(
                                            "name" to "archive.bin",
                                            "path" to "/Media/archive.bin",
                                            "isDirectory" to false,
                                            "size" to totalBytes,
                                            "lastModified" to 1_700_000_000_000L,
                                            "mimeType" to "application/octet-stream",
                                            "mediaKind" to "OTHER",
                                            "isMountRoot" to false,
                                        )
                                    ),
                                )
                                sendMaskedFrame(primaryOut, 0x1, reply.toByteArray(Charsets.UTF_8))
                            }
                        }
                    }
                } catch (_: Throwable) {
                }
            }.apply { isDaemon = true; start() }

            // Attach 4 parallel data lanes using distinct 4-byte masks (forces non-trivial unmasking across lanes)
            for (laneIdx in 1..4) {
                val (ls, li, lo) = openWs("/ws/host?deviceId=$devId&role=data&lane=$laneIdx")
                val laneMask = byteArrayOf(
                    (0x11 * laneIdx).toByte(),
                    (0xA3 + laneIdx).toByte(),
                    (0x5C xor laneIdx).toByte(),
                    (0x9F - laneIdx * 7).toByte(),
                )
                sendMaskedFrame(
                    lo,
                    0x1,
                    MiniJson.obj(
                        "type" to "hello-lane",
                        "lane" to laneIdx,
                        "hostSecret" to hostSecret,
                        "sessionNonce" to sessionNonce,
                    ).toByteArray(Charsets.UTF_8),
                    mask = laneMask,
                )
                val wl = MiniJson.parseObject(String(readServerFrame(li)!!.second, Charsets.UTF_8))
                assertEquals("welcome-lane", wl["type"])
                assertEquals(laneIdx, (wl["lane"] as Number).toInt())

                threads += Thread {
                    try {
                        while (!ls.isClosed) {
                            val f = readServerFrame(li) ?: break
                            when (f.first) {
                                0x9 -> sendMaskedFrame(lo, 0xA, f.second, mask = laneMask)
                                0x8 -> break
                                0x1 -> {
                                    val req = MiniJson.parseObject(String(f.second, Charsets.UTF_8))
                                    if (req["op"] == "read") {
                                        val reqId = (req["reqId"] as Number).toInt()
                                        val start = (req["start"] as Number).toInt()
                                        val end = minOf((req["end"] as Number).toInt(), payloadData.size - 1)
                                        val len = end - start + 1
                                        val pkt = ByteArray(8 + len)
                                        pkt[0] = ((reqId ushr 24) and 0xFF).toByte()
                                        pkt[1] = ((reqId ushr 16) and 0xFF).toByte()
                                        pkt[2] = ((reqId ushr 8) and 0xFF).toByte()
                                        pkt[3] = (reqId and 0xFF).toByte()
                                        System.arraycopy(payloadData, start, pkt, 8, len)
                                        laneCounts.incrementAndGet(laneIdx - 1)
                                        sendMaskedFrame(lo, 0x2, pkt, mask = laneMask)
                                    }
                                }
                            }
                        }
                    } catch (_: Throwable) {
                    }
                }.apply { isDaemon = true; start() }
            }

            // Wait briefly for all 4 lanes to register
            val deadline = System.currentTimeMillis() + 3_000L
            while (System.currentTimeMillis() < deadline) {
                val active = registry.getActiveSession(devId) as? WebSocketHostSession
                if (active != null && active.activeDataLaneCount() == 4) break
                Thread.sleep(20)
            }
            val activeSession = registry.getActiveSession(devId) as WebSocketHostSession
            assertEquals("Expected all 4 data lanes active", 4, activeSession.activeDataLaneCount())

            // Download full file via HTTP attachment endpoint (same path mobile browsers use)
            val dlConn = (URL("http://127.0.0.1:$port/api/d/$devId/download?path=%2FMedia%2Farchive.bin").openConnection() as HttpURLConnection)
            assertEquals(200, dlConn.responseCode)
            val downloaded = dlConn.inputStream.readBytes()
            dlConn.disconnect()

            assertEquals(payloadData.size, downloaded.size)
            assertArrayEquals(payloadData, downloaded)

            // Verify work spread across all 4 data lanes
            for (i in 0 until 4) {
                assertTrue("Lane ${i + 1} should serve >=1 slab, counts=$laneCounts", laneCounts.get(i) >= 1)
            }
            // Verify 1 MB pooled slabs were returned to the pool
            assertTrue("Expected pooled 1MB slabs returned (>=1), got ${WebSocketHostSession.pooledSlabCount()}", WebSocketHostSession.pooledSlabCount() >= 1)
        } finally {
            sockets.forEach { runCatching { it.close() } }
            threads.forEach { it.interrupt() }
            server.close()
        }
    }

    @Test
    fun `dashboard host dispatcher and p2p channel reuse buffers and avoid single waiter deadlock`() {
        val html = WebDashboardHtml.HTML
        assertTrue("Expected reusable txBuf in read dispatcher", html.contains("ensureTxBuf(totalLen)"))
        assertTrue("Expected raised bgQueue bufferedAmount cap (4 MB)", html.contains("ws.bufferedAmount > 4 * 1024 * 1024"))
        assertTrue("Expected waitBufferResolvers queue instead of single overwrite slot", html.contains("const waitBufferResolvers = [];"))
        assertFalse("Old single waitBufferResolve slot must be removed", html.contains("let waitBufferResolve = null;"))
        assertTrue("Expected adaptive SCTP maxMessageSize negotiation", html.contains("pc.sctp.maxMessageSize"))
        assertTrue("Expected reusable P2P send buffer", html.contains("let p2pTxBuf = new Uint8Array(0);"))
    }
}
