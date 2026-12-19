package com.example

import com.example.network.InterfaceKind
import com.example.network.NetworkAddressInfo
import com.example.security.PasscodeSecurity
import com.example.server.BandwidthLimiter
import com.example.server.LocalHttpServer
import com.example.server.ServerConfig
import com.example.storage.StorageMount
import com.example.storage.VirtualStorage
import java.io.BufferedReader
import java.io.File
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.atomic.AtomicInteger
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class BandwidthAndHotspotTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun `bandwidth limiter paces capped transfers and skips delay when unlimited`() {
        val limiter = BandwidthLimiter(0)
        assertFalse(limiter.isLimited())
        assertEquals(0, limiter.getLimitMbps())
        assertEquals(8 * 1024 * 1024, limiter.sliceSize(20L * 1024L * 1024L, 8 * 1024 * 1024))

        val unlimitedStartNs = System.nanoTime()
        limiter.acquire(20L * 1024L * 1024L)
        val unlimitedElapsedMs = (System.nanoTime() - unlimitedStartNs) / 1_000_000L
        assertTrue("Unlimited acquire should finish immediately, took ${unlimitedElapsedMs}ms", unlimitedElapsedMs < 100L)

        // Set cap to 2 MB/s and confirm slice size shrinks to bounded 64KB..512KB slabs.
        limiter.setLimitMbps(2)
        assertTrue(limiter.isLimited())
        assertEquals(2, limiter.getLimitMbps())
        val cappedSlice = limiter.sliceSize(20L * 1024L * 1024L, 8 * 1024 * 1024)
        assertTrue("Capped slice should be bounded (64KB..512KB), got $cappedSlice", cappedSlice in (64 * 1024)..(512 * 1024))

        // Clamp negative and excessive values cleanly.
        limiter.setLimitMbps(-10)
        assertEquals(0, limiter.getLimitMbps())
        limiter.setLimitMbps(9999)
        assertEquals(BandwidthLimiter.MAX_LIMIT_MBPS, limiter.getLimitMbps())

        // Verify actual pacing math at 4 MB/s across 3 MB total payload (~450ms–1200ms considering initial burst).
        val paced = BandwidthLimiter(4)
        val startNs = System.nanoTime()
        val chunk = 256 * 1024L
        repeat(12) { paced.acquire(chunk) } // 3 MB total
        val elapsedMs = (System.nanoTime() - startNs) / 1_000_000L
        assertTrue("Expected paced 3 MB at 4 MB/s to take >= 450ms, took ${elapsedMs}ms", elapsedMs >= 450L)
    }

    @Test
    fun `api info exposes hotspot and cap fields and transfer settings enforces auth origin and bounds`() {
        val rootDir = tempFolder.newFolder("shared")
        val payloadFile = File(rootDir, "sample.bin")
        val payloadBytes = ByteArray(2 * 1024 * 1024) { (it % 251).toByte() }
        payloadFile.writeBytes(payloadBytes)

        val pin = "654321"
        val salt = PasscodeSecurity.generateSaltHex()
        val hash = PasscodeSecurity.hashPasscode(pin, salt)
        val persistedCap = AtomicInteger(-1)

        val storage = VirtualStorage(
            contentResolver = null,
            mountsProvider = { listOf(StorageMount(id = "root", name = "Shared", rootDir = rootDir)) },
        )

        val server = LocalHttpServer(
            config = ServerConfig(
                port = 0,
                encrypted = false,
                passcodeEnabled = true,
                passcodeHash = hash,
                passcodeSalt = salt,
                allowRemoteWrites = true,
                bandwidthCapMbps = 20,
            ),
            storage = storage,
            canWriteProvider = { true },
            addressesProvider = {
                listOf(NetworkAddressInfo(ip = "192.168.43.1", interfaceName = "wlan1", kind = InterfaceKind.HOTSPOT))
            },
            onBandwidthCapChanged = { persistedCap.set(it) },
        )

        server.start()
        try {
            val base = "http://127.0.0.1:${server.actualPort}"

            // 1. Unauthenticated GET /api/info hides hotspot/cap config fields
            val unauthInfo = httpRequest("$base/api/info", "GET")
            assertEquals(200, unauthInfo.code)
            assertTrue(unauthInfo.body.contains("\"authenticated\":false"))
            assertFalse(unauthInfo.body.contains("bandwidthCapMbps"))
            assertFalse(unauthInfo.body.contains("hotspotMode"))

            // 2. Unauthenticated POST /api/transfer-settings is rejected (401)
            val unauthPost = httpRequest(
                "$base/api/transfer-settings",
                "POST",
                body = "{\"bandwidthCapMbps\":50}",
            )
            assertEquals(401, unauthPost.code)

            // 3. Sign in with PIN and grab session cookie
            val authRes = httpRequest(
                "$base/api/auth",
                "POST",
                body = "{\"pin\":\"$pin\"}",
            )
            assertEquals(200, authRes.code)
            val cookie = authRes.setCookie.substringBefore(";")
            assertTrue(cookie.startsWith("servy_auth="))

            // 4. Authenticated GET /api/info exposes hotspotMode, zeroCopyActive, bandwidthCapMbps
            val infoRes = httpRequest("$base/api/info", "GET", cookie = cookie)
            assertEquals(200, infoRes.code)
            assertTrue("Expected hotspotMode:true in ${infoRes.body}", infoRes.body.contains("\"hotspotMode\":true"))
            assertTrue("Expected zeroCopyActive:true in ${infoRes.body}", infoRes.body.contains("\"zeroCopyActive\":true"))
            assertTrue("Expected bandwidthCapMbps:20 in ${infoRes.body}", infoRes.body.contains("\"bandwidthCapMbps\":20"))

            // 5. Cross-origin POST /api/transfer-settings is blocked by CSRF protection (raw socket so Origin isn't stripped by JDK)
            val csrfBody = "{\"bandwidthCapMbps\":50}"
            val csrfStatus = java.net.Socket("127.0.0.1", server.actualPort).use { sock ->
                sock.soTimeout = 5000
                val rawReq = "POST /api/transfer-settings HTTP/1.1\r\n" +
                    "Host: 127.0.0.1:${server.actualPort}\r\n" +
                    "Origin: https://evil.example\r\n" +
                    "Cookie: $cookie\r\n" +
                    "Content-Type: application/json\r\n" +
                    "Content-Length: ${csrfBody.toByteArray(Charsets.UTF_8).size}\r\n" +
                    "Connection: close\r\n\r\n" +
                    csrfBody
                sock.getOutputStream().write(rawReq.toByteArray(Charsets.UTF_8))
                sock.getOutputStream().flush()
                BufferedReader(InputStreamReader(sock.getInputStream(), Charsets.UTF_8)).readLine().orEmpty()
            }
            assertTrue("Expected 403 Forbidden for cross-origin POST, got: $csrfStatus", csrfStatus.contains(" 403 "))
            assertEquals(20, server.getBandwidthCapMbps())

            // 6. Out-of-range and non-integer inputs return 400 Bad Request
            listOf(
                "{\"bandwidthCapMbps\":-1}",
                "{\"bandwidthCapMbps\":501}",
                "{\"bandwidthCapMbps\":12.5}",
                "{\"bandwidthCapMbps\":\"50\"}",
                "{}",
            ).forEach { badBody ->
                val badRes = httpRequest(
                    "$base/api/transfer-settings",
                    "POST",
                    cookie = cookie,
                    origin = base,
                    body = badBody,
                )
                assertEquals("Expected 400 for body $badBody", 400, badRes.code)
            }
            assertEquals(20, server.getBandwidthCapMbps())

            // 7. Valid update applies live without restart and invokes callback
            val okRes = httpRequest(
                "$base/api/transfer-settings",
                "POST",
                cookie = cookie,
                origin = base,
                body = "{\"bandwidthCapMbps\":50}",
            )
            assertEquals(200, okRes.code)
            assertTrue(okRes.body.contains("\"bandwidthCapMbps\":50"))
            assertEquals(50, server.getBandwidthCapMbps())
            assertEquals(50, persistedCap.get())

            // 8. Download respects tight 1 MB/s cap while /api/stream runs unthrottled
            val cap1Res = httpRequest(
                "$base/api/transfer-settings",
                "POST",
                cookie = cookie,
                origin = base,
                body = "{\"bandwidthCapMbps\":1}",
            )
            assertEquals(200, cap1Res.code)

            val streamStartNs = System.nanoTime()
            val streamRes = httpDownload("$base/api/stream?path=/sample.bin", cookie = cookie)
            val streamMs = (System.nanoTime() - streamStartNs) / 1_000_000L
            assertEquals(200, streamRes.first)
            assertEquals(payloadBytes.size, streamRes.second)
            assertTrue("Expected unthrottled /api/stream to finish quickly, took ${streamMs}ms", streamMs < 1000L)

            val dlStartNs = System.nanoTime()
            val dlRes = httpDownload("$base/api/download?path=/sample.bin", cookie = cookie)
            val dlMs = (System.nanoTime() - dlStartNs) / 1_000_000L
            assertEquals(200, dlRes.first)
            assertEquals(payloadBytes.size, dlRes.second)
            assertTrue("Expected capped 2 MB /api/download at 1 MB/s to take >= 1200ms, took ${dlMs}ms", dlMs >= 1200L)
        } finally {
            server.close()
        }
    }

    private data class HttpRes(val code: Int, val body: String, val setCookie: String)

    private fun httpRequest(
        url: String,
        method: String,
        cookie: String? = null,
        origin: String? = null,
        body: String? = null,
    ): HttpRes {
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = method
            connectTimeout = 5000
            readTimeout = 5000
            instanceFollowRedirects = false
            if (cookie != null) setRequestProperty("Cookie", cookie)
            if (origin != null) setRequestProperty("Origin", origin)
            if (body != null) {
                doOutput = true
                setRequestProperty("Content-Type", "application/json")
            }
        }
        try {
            if (body != null) {
                conn.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
            }
            val code = conn.responseCode
            val stream = if (code >= 400) conn.errorStream else conn.inputStream
            val text = stream?.use { BufferedReader(InputStreamReader(it, Charsets.UTF_8)).readText() }.orEmpty()
            val setCookie = conn.getHeaderField("Set-Cookie").orEmpty()
            return HttpRes(code, text, setCookie)
        } finally {
            conn.disconnect()
        }
    }

    private fun httpDownload(url: String, cookie: String): Pair<Int, Int> {
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 5000
            readTimeout = 10_000
            setRequestProperty("Cookie", cookie)
        }
        try {
            val code = conn.responseCode
            var total = 0
            conn.inputStream.use { ins ->
                val buf = ByteArray(64 * 1024)
                while (true) {
                    val n = ins.read(buf)
                    if (n <= 0) break
                    total += n
                }
            }
            return code to total
        } finally {
            conn.disconnect()
        }
    }
}
