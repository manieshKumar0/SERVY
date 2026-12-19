package com.example

import com.example.network.ServyRemoteClient
import com.example.network.TransferRetryPolicy
import java.io.BufferedReader
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.EOFException
import java.io.File
import java.io.IOException
import java.io.InputStreamReader
import java.net.InetAddress
import java.net.ServerSocket
import java.net.SocketException
import java.net.SocketTimeoutException
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TransferRetryAndTvTest {

    @Test
    fun `retry policy classifies status codes exceptions backoff and content range`() {
        assertEquals(500L, TransferRetryPolicy.backoffDelayMs(-1))
        assertEquals(500L, TransferRetryPolicy.backoffDelayMs(0))
        assertEquals(1_000L, TransferRetryPolicy.backoffDelayMs(1))
        assertEquals(10_000L, TransferRetryPolicy.backoffDelayMs(99))

        assertTrue(TransferRetryPolicy.isRetryableHttpCode(408))
        assertTrue(TransferRetryPolicy.isRetryableHttpCode(429))
        assertTrue(TransferRetryPolicy.isRetryableHttpCode(503))
        assertFalse(TransferRetryPolicy.isRetryableHttpCode(404))
        assertTrue(TransferRetryPolicy.isPermanentHttpCode(401))
        assertTrue(TransferRetryPolicy.isPermanentHttpCode(403))
        assertTrue(TransferRetryPolicy.isPermanentHttpCode(404))
        assertTrue(TransferRetryPolicy.isPermanentHttpCode(416))

        assertTrue(TransferRetryPolicy.isRetryableException(SocketTimeoutException("timeout")))
        assertTrue(TransferRetryPolicy.isRetryableException(SocketException("reset")))
        assertTrue(TransferRetryPolicy.isRetryableException(EOFException("dropped")))
        assertFalse(TransferRetryPolicy.isRetryableException(IOException("No space left on device")))
        assertFalse(TransferRetryPolicy.isRetryableException(IOException("Permission denied")))

        assertEquals(0L, TransferRetryPolicy.parseContentRangeStart("bytes 0-100/200"))
        assertEquals(4096L, TransferRetryPolicy.parseContentRangeStart("bytes 4096-8191/16384"))
        assertEquals(512L, TransferRetryPolicy.parseContentRangeStart("BYTES 512-*/1024"))
        assertNull(TransferRetryPolicy.parseContentRangeStart("bytes */1024"))
        assertNull(TransferRetryPolicy.parseContentRangeStart("items 0-5/10"))
        assertNull(TransferRetryPolicy.parseContentRangeStart(null))
    }

    @Test
    fun `downloadFile resumes via Range 206 after mid-stream connection drop`() {
        val fullPayload = ByteArray(128 * 1024) { idx -> ((idx * 31 + 7) and 0xFF).toByte() }
        val splitPoint = 48 * 1024
        val requestCount = AtomicInteger(0)
        val sawExpectedRange = AtomicBoolean(false)

        ServerSocket(0, 8, InetAddress.getByName("127.0.0.1")).use { server ->
            val t = thread(isDaemon = true) {
                while (!server.isClosed) {
                    val sock = try {
                        server.accept()
                    } catch (_: IOException) {
                        break
                    }
                    sock.use { s ->
                        val reader = BufferedReader(InputStreamReader(s.getInputStream(), Charsets.ISO_8859_1))
                        var rangeHeader: String? = null
                        while (true) {
                            val line = reader.readLine() ?: break
                            if (line.isEmpty()) break
                            if (line.startsWith("Range:", ignoreCase = true)) {
                                rangeHeader = line.substringAfter(':').trim()
                            }
                        }
                        val out = s.getOutputStream()
                        val reqNum = requestCount.incrementAndGet()
                        if (reqNum == 1) {
                            val hdr = "HTTP/1.1 200 OK\r\n" +
                                "Content-Length: ${fullPayload.size}\r\n" +
                                "Connection: close\r\n\r\n"
                            out.write(hdr.toByteArray(Charsets.ISO_8859_1))
                            out.write(fullPayload, 0, splitPoint)
                            out.flush()
                            // Intentionally close early to simulate a Wi-Fi drop.
                        } else {
                            if (rangeHeader == "bytes=$splitPoint-") {
                                sawExpectedRange.set(true)
                                val remaining = fullPayload.size - splitPoint
                                val hdr = "HTTP/1.1 206 Partial Content\r\n" +
                                    "Content-Range: bytes $splitPoint-${fullPayload.size - 1}/${fullPayload.size}\r\n" +
                                    "Content-Length: $remaining\r\n" +
                                    "Connection: close\r\n\r\n"
                                out.write(hdr.toByteArray(Charsets.ISO_8859_1))
                                out.write(fullPayload, splitPoint, remaining)
                                out.flush()
                            } else {
                                out.write("HTTP/1.1 400 Bad Request\r\nContent-Length: 0\r\nConnection: close\r\n\r\n".toByteArray(Charsets.ISO_8859_1))
                                out.flush()
                            }
                        }
                    }
                }
            }

            val notes = mutableListOf<String?>()
            val baos = ByteArrayOutputStream()
            ServyRemoteClient(
                host = "127.0.0.1",
                port = server.localPort,
                encrypted = false,
                pinnedFingerprintHex = null,
            ).use { client ->
                val result = client.downloadFile(
                    deviceId = "phone",
                    remotePath = "/video.bin",
                    output = baos,
                    onStatusChanged = { notes.add(it) },
                )
                assertTrue("Expected resumed download to succeed: ${result.exceptionOrNull()}", result.isSuccess)
                assertEquals(fullPayload.size.toLong(), result.getOrThrow())
            }
            server.close()
            t.join(1_000L)

            assertTrue("Expected Range resume header bytes=$splitPoint-", sawExpectedRange.get())
            assertEquals(2, requestCount.get())
            assertArrayEquals(fullPayload, baos.toByteArray())
            assertTrue("Expected retry status notification", notes.any { it != null && it.contains("Retrying") })
        }
    }

    @Test
    fun `downloadFile aborts instead of corrupting when server ignores Range with 200 OK`() {
        val fullPayload = ByteArray(64 * 1024) { it.toByte() }
        val requestCount = AtomicInteger(0)

        ServerSocket(0, 8, InetAddress.getByName("127.0.0.1")).use { server ->
            val t = thread(isDaemon = true) {
                while (!server.isClosed) {
                    val sock = try {
                        server.accept()
                    } catch (_: IOException) {
                        break
                    }
                    sock.use { s ->
                        val reader = BufferedReader(InputStreamReader(s.getInputStream(), Charsets.ISO_8859_1))
                        while (true) {
                            val line = reader.readLine() ?: break
                            if (line.isEmpty()) break
                        }
                        val out = s.getOutputStream()
                        val reqNum = requestCount.incrementAndGet()
                        val hdr = "HTTP/1.1 200 OK\r\nContent-Length: ${fullPayload.size}\r\nConnection: close\r\n\r\n"
                        out.write(hdr.toByteArray(Charsets.ISO_8859_1))
                        if (reqNum == 1) {
                            out.write(fullPayload, 0, 16 * 1024)
                        } else {
                            out.write(fullPayload)
                        }
                        out.flush()
                    }
                }
            }

            ServyRemoteClient(
                host = "127.0.0.1",
                port = server.localPort,
                encrypted = false,
                pinnedFingerprintHex = null,
            ).use { client ->
                val result = client.downloadFile(
                    deviceId = "phone",
                    remotePath = "/movie.bin",
                    output = ByteArrayOutputStream(),
                )
                assertTrue("Expected failure when server ignores Range", result.isFailure)
                val msg = result.exceptionOrNull()?.message.orEmpty()
                assertTrue("Expected range-ignore message, got: $msg", msg.contains("byte-range", ignoreCase = true))
            }
            server.close()
            t.join(1_000L)
        }
    }

    @Test
    fun `uploadFile retries transient 503 chunk failure without aborting staging`() {
        val payload = ByteArray(100 * 1024) { idx -> (idx % 251).toByte() }
        val chunkAttempts = AtomicInteger(0)
        val abortCalled = AtomicBoolean(false)

        ServerSocket(0, 8, InetAddress.getByName("127.0.0.1")).use { server ->
            val t = thread(isDaemon = true) {
                while (!server.isClosed) {
                    val sock = try {
                        server.accept()
                    } catch (_: IOException) {
                        break
                    }
                    sock.use { s ->
                        val input = s.getInputStream()
                        val headerBuf = ByteArrayOutputStream()
                        var prev3 = 0
                        var prev2 = 0
                        var prev1 = 0
                        while (true) {
                            val b = input.read()
                            if (b < 0) break
                            headerBuf.write(b)
                            if (prev3 == '\r'.code && prev2 == '\n'.code && prev1 == '\r'.code && b == '\n'.code) break
                            prev3 = prev2; prev2 = prev1; prev1 = b
                        }
                        val headerText = headerBuf.toString(Charsets.ISO_8859_1.name())
                        val requestLine = headerText.lineSequence().firstOrNull().orEmpty()
                        val contentLen = headerText.lineSequence()
                            .firstOrNull { it.startsWith("Content-Length:", ignoreCase = true) }
                            ?.substringAfter(':')
                            ?.trim()
                            ?.toIntOrNull() ?: 0
                        var remaining = contentLen
                        val sink = ByteArray(8192)
                        while (remaining > 0) {
                            val read = input.read(sink, 0, minOf(remaining, sink.size))
                            if (read <= 0) break
                            remaining -= read
                        }

                        val (code, body) = when {
                            requestLine.contains("/upload/init") ->
                                "200 OK" to """{"uploadId":"u123","chunkSize":65536}"""
                            requestLine.contains("/upload/chunk") -> {
                                if (chunkAttempts.incrementAndGet() == 1) {
                                    "503 Service Unavailable" to """{"error":"temporary blip"}"""
                                } else {
                                    "200 OK" to """{"ok":true}"""
                                }
                            }
                            requestLine.contains("/upload/finish") ->
                                "200 OK" to """{"name":"sample.bin"}"""
                            requestLine.contains("/upload/abort") -> {
                                abortCalled.set(true)
                                "200 OK" to """{"ok":true}"""
                            }
                            else -> "404 Not Found" to """{"error":"not found"}"""
                        }
                        val bodyBytes = body.toByteArray(Charsets.UTF_8)
                        val resp = "HTTP/1.1 $code\r\nContent-Type: application/json\r\nContent-Length: ${bodyBytes.size}\r\nConnection: close\r\n\r\n"
                        val out = s.getOutputStream()
                        out.write(resp.toByteArray(Charsets.ISO_8859_1))
                        out.write(bodyBytes)
                        out.flush()
                    }
                }
            }

            val notes = mutableListOf<String?>()
            ServyRemoteClient(
                host = "127.0.0.1",
                port = server.localPort,
                encrypted = false,
                pinnedFingerprintHex = null,
            ).use { client ->
                val result = client.uploadFile(
                    deviceId = "phone",
                    targetDirPath = "/",
                    fileName = "sample.bin",
                    totalSize = payload.size.toLong(),
                    inputStream = ByteArrayInputStream(payload),
                    onStatusChanged = { notes.add(it) },
                )
                assertTrue("Expected upload retry to succeed: ${result.exceptionOrNull()}", result.isSuccess)
                assertEquals("sample.bin", result.getOrThrow())
            }
            server.close()
            t.join(1_000L)

            assertFalse("Transient 503 must not abort staged upload", abortCalled.get())
            assertTrue("Expected chunk retry (>= 3 chunk requests for 2 chunks), got ${chunkAttempts.get()}", chunkAttempts.get() >= 3)
            assertTrue("Expected retry status notification", notes.any { it != null && it.contains("Retrying") })
        }
    }

    @Test
    fun `manifest declares optional Leanback launcher and custom banner exists`() {
        val manifestFile = File("src/main/AndroidManifest.xml")
        assertTrue("Manifest should exist at ${manifestFile.absolutePath}", manifestFile.exists())
        val xml = manifestFile.readText()
        assertTrue(xml.contains("android.software.leanback"))
        assertTrue(xml.contains("android.hardware.touchscreen"))
        assertTrue(xml.contains("android.intent.category.LEANBACK_LAUNCHER"))
        assertTrue(xml.contains("@drawable/img_tv_banner_1797668512821"))

        val bannerFile = File("src/main/res/drawable/img_tv_banner_1797668512821.jpg")
        assertTrue("TV banner image should exist and be non-empty", bannerFile.exists() && bannerFile.length() > 1_000L)
    }
}
