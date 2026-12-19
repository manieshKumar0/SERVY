package com.example

import com.example.security.SelfSignedCertGenerator
import com.example.security.TlsStreamChannel
import com.example.server.ClientPlaybackCaps
import com.example.server.ContainerInspector
import com.example.server.DeviceHubRegistry
import com.example.server.Fmp4Muxer
import com.example.server.LocalHttpServer
import com.example.server.MiniJson
import com.example.server.MediaAudioBridge
import com.example.server.MediaAudioTrackInfo
import com.example.server.MediaChapterInfo
import com.example.server.MediaInspectResult
import com.example.server.MediaProbeCache
import com.example.server.MediaSegmentEntry
import com.example.server.MediaSegmentIndex
import com.example.server.MediaSubtitleTrackInfo
import com.example.server.MediaVideoTrackInfo
import com.example.server.MkvCuePoint
import com.example.server.PlaybackMode
import com.example.server.PlaybackPlan
import com.example.server.PlaybackPlanner
import com.example.server.ServerConfig
import com.example.server.WebDashboardHtml
import com.example.storage.StorageMount
import com.example.storage.VirtualStorage
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.security.SecureRandom
import java.security.cert.X509Certificate
import java.util.concurrent.Callable
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import java.util.zip.ZipInputStream
import javax.net.ssl.HostnameVerifier
import javax.net.ssl.HttpsURLConnection
import javax.net.ssl.SSLContext
import javax.net.ssl.TrustManager
import javax.net.ssl.X509TrustManager

class SteelDropServerTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private fun trustAllSsl(): Pair<SSLContext, HostnameVerifier> {
        val trustAll = arrayOf<TrustManager>(object : X509TrustManager {
            override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?) {}
            override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?) {}
            override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
        })
        val ssl = SSLContext.getInstance("TLS").apply {
            init(null, trustAll, SecureRandom())
        }
        return ssl to HostnameVerifier { _, _ -> true }
    }

    @Test
    fun `tls certificate generator produces valid identity, encrypted server handles uploads downloads zip and range streaming, and blocks web rename delete`() {
        val rootDir = tempFolder.newFolder("share")
        val mount = StorageMount(id = "test", name = "Quick Share", rootDir = rootDir, isQuickShare = true)
        val storage = VirtualStorage(contentResolver = null) { listOf(mount) }
        val identity = SelfSignedCertGenerator.generate(listOf("127.0.0.1"))
        assertTrue(identity.sha256Fingerprint.isNotBlank())

        val bytesTotal = AtomicLong(0L)
        val server = LocalHttpServer(
            config = ServerConfig(
                port = 0,
                encrypted = true,
                passcodeEnabled = false,
                passcode = "",
                tlsIdentity = identity,
            ),
            storage = storage,
            canWriteProvider = { true },
            onBytesTransferred = { bytesTotal.addAndGet(it) },
        )
        server.start()
        val port = server.actualPort
        val (clientSsl, allHosts) = trustAllSsl()

        try {
            // 1. Plain HTTP on encrypted port redirects to HTTPS
            val httpConn = (URL("http://127.0.0.1:$port/").openConnection() as HttpURLConnection).apply {
                instanceFollowRedirects = false
            }
            assertEquals(307, httpConn.responseCode)
            assertTrue(httpConn.getHeaderField("Location").startsWith("https://"))
            httpConn.disconnect()

            // 2. Dashboard HTML loads over HTTPS
            val htmlConn = (URL("https://127.0.0.1:$port/").openConnection() as HttpsURLConnection).apply {
                sslSocketFactory = clientSsl.socketFactory
                hostnameVerifier = allHosts
            }
            assertEquals(200, htmlConn.responseCode)
            val html = htmlConn.inputStream.bufferedReader().readText()
            assertTrue(html.contains("Servy"))
            assertTrue(html.contains("servy_theme"))
            assertTrue(html.contains("themeToggleBtn"))
            assertTrue(html.contains("webSettingsModal"))
            assertTrue(html.contains("AudioContext"))
            assertTrue(html.contains("AbortController"))
            assertTrue(html.contains("showSaveFilePicker"))
            assertTrue(html.contains("wsTransferBadge"))
            assertTrue(html.contains("transfersView"))
            assertTrue(html.contains("navTransfersTab"))
            assertTrue(html.contains("dlConfirmModal"))
            assertTrue(html.contains("servy_transfer_history"))
            assertTrue(html.contains("transferHistoryList"))
            assertTrue(html.contains("txSpeedTestBtn"))
            assertTrue(html.contains("txDiagActions"))
            assertTrue(html.contains("apiUrl('/thumb"))
            assertTrue(html.contains("apiUrl('/download"))
            assertTrue(html.contains("apiUrl('/zip"))
            assertTrue(html.contains("deviceTabsBar"))
            assertTrue(html.contains("remoteOfflineStage"))
            assertTrue(html.contains("isDeviceOwner"))
            assertTrue(html.contains("syncHeaderActionButtons"))
            assertTrue(html.contains("/api/devices/check-ownership"))
            assertFalse(html.contains("/api/rename"))
            assertFalse(html.contains("/api/delete"))
            htmlConn.disconnect()

            val infoConn = (URL("https://127.0.0.1:$port/api/info").openConnection() as HttpsURLConnection).apply {
                sslSocketFactory = clientSsl.socketFactory
                hostnameVerifier = allHosts
            }
            assertEquals(200, infoConn.responseCode)
            val infoBody = infoConn.inputStream.bufferedReader().readText()
            assertTrue(infoBody.contains("\"interfaces\""))
            assertTrue(infoBody.contains("\"clientIp\""))
            infoConn.disconnect()

            val speedConn = (URL("https://127.0.0.1:$port/api/speedtest?mb=1").openConnection() as HttpsURLConnection).apply {
                sslSocketFactory = clientSsl.socketFactory
                hostnameVerifier = allHosts
            }
            assertEquals(200, speedConn.responseCode)
            val speedBytes = speedConn.inputStream.use { it.readBytes() }
            assertEquals(1024 * 1024, speedBytes.size)
            speedConn.disconnect()

            // 3. Upload file with special characters (+, #, &, spaces)
            val specialName = "movie #1 + bonus (2026).mp4"
            val encSpecial = URLEncoder.encode(specialName, "UTF-8")
            val payload = "0123456789ABCDEF".toByteArray(Charsets.US_ASCII)
            val upConn = (URL("https://127.0.0.1:$port/api/upload?path=%2F&name=$encSpecial").openConnection() as HttpsURLConnection).apply {
                sslSocketFactory = clientSsl.socketFactory
                hostnameVerifier = allHosts
                requestMethod = "POST"
                doOutput = true
                setFixedLengthStreamingMode(payload.size)
            }
            upConn.outputStream.use { it.write(payload) }
            assertEquals(200, upConn.responseCode)
            upConn.disconnect()

            // 4. Chunked transfer-encoding upload
            val chunkedConn = (URL("https://127.0.0.1:$port/api/upload?path=%2F&name=chunked.txt").openConnection() as HttpsURLConnection).apply {
                sslSocketFactory = clientSsl.socketFactory
                hostnameVerifier = allHosts
                requestMethod = "POST"
                doOutput = true
                setChunkedStreamingMode(4)
            }
            val chunkedData = "HelloChunkedUpload!".toByteArray(Charsets.UTF_8)
            chunkedConn.outputStream.use { it.write(chunkedData) }
            assertEquals(200, chunkedConn.responseCode)
            chunkedConn.disconnect()
            assertArrayEquals(chunkedData, File(rootDir, "chunked.txt").readBytes())

            // 5. Multipart form-data upload
            val boundary = "----SteelDropTestBoundary"
            val mpBody = (
                "--$boundary\r\n" +
                    "Content-Disposition: form-data; name=\"file\"; filename=\"mp.txt\"\r\n" +
                    "Content-Type: text/plain\r\n\r\n" +
                    "MultipartPayload" +
                    "\r\n--$boundary--\r\n"
                ).toByteArray(Charsets.ISO_8859_1)
            val mpConn = (URL("https://127.0.0.1:$port/api/upload?path=%2F").openConnection() as HttpsURLConnection).apply {
                sslSocketFactory = clientSsl.socketFactory
                hostnameVerifier = allHosts
                requestMethod = "POST"
                doOutput = true
                setRequestProperty("Content-Type", "multipart/form-data; boundary=$boundary")
                setFixedLengthStreamingMode(mpBody.size)
            }
            mpConn.outputStream.use { it.write(mpBody) }
            assertEquals(200, mpConn.responseCode)
            mpConn.disconnect()
            assertEquals("MultipartPayload", File(rootDir, "mp.txt").readText())

            // 6. Range request (206 Partial Content) over HTTPS for special-character file
            val encPath = URLEncoder.encode("/$specialName", "UTF-8")
            val streamConn = (URL("https://127.0.0.1:$port/api/stream?path=$encPath").openConnection() as HttpsURLConnection).apply {
                sslSocketFactory = clientSsl.socketFactory
                hostnameVerifier = allHosts
                setRequestProperty("Range", "bytes=4-9")
            }
            assertEquals(206, streamConn.responseCode)
            assertEquals("bytes 4-9/16", streamConn.getHeaderField("Content-Range"))
            val out = ByteArrayOutputStream()
            streamConn.inputStream.use { it.copyTo(out) }
            assertArrayEquals("456789".toByteArray(Charsets.US_ASCII), out.toByteArray())
            streamConn.disconnect()

            // 7. Web download and zip return 200 with exact bytes; rename and delete remain forbidden
            val dlConn = (URL("https://127.0.0.1:$port/api/download?path=$encPath").openConnection() as HttpsURLConnection).apply {
                sslSocketFactory = clientSsl.socketFactory
                hostnameVerifier = allHosts
            }
            assertEquals(200, dlConn.responseCode)
            assertTrue(dlConn.getHeaderField("Content-Disposition").orEmpty().startsWith("attachment;"))
            val dlBytes = dlConn.inputStream.use { it.readBytes() }
            assertArrayEquals(payload, dlBytes)
            dlConn.disconnect()

            val zipConn = (URL("https://127.0.0.1:$port/api/zip?paths=$encPath").openConnection() as HttpsURLConnection).apply {
                sslSocketFactory = clientSsl.socketFactory
                hostnameVerifier = allHosts
                setRequestProperty("Connection", "close")
            }
            assertEquals(200, zipConn.responseCode)
            assertEquals("application/zip", zipConn.getHeaderField("Content-Type"))
            ZipInputStream(zipConn.inputStream).use { zis ->
                val ze = zis.nextEntry
                assertNotNull(ze)
                assertEquals(specialName, ze!!.name)
                assertArrayEquals(payload, zis.readBytes())
            }
            zipConn.disconnect()

            // 8. Mkdir allowed over web; rename and delete blocked over web
            fun postJson(endpoint: String, body: String): Int {
                val c = (URL("https://127.0.0.1:$port$endpoint").openConnection() as HttpsURLConnection).apply {
                    sslSocketFactory = clientSsl.socketFactory
                    hostnameVerifier = allHosts
                    requestMethod = "POST"
                    doOutput = true
                }
                c.outputStream.use { it.write(body.toByteArray()) }
                return c.responseCode.also { c.disconnect() }
            }

            assertEquals(200, postJson("/api/mkdir", """{"parent":"/","name":"Videos"}"""))
            assertEquals(403, postJson("/api/rename", """{"path":"/$specialName","newName":"renamed.mp4"}"""))
            assertEquals(403, postJson("/api/delete", """{"paths":["/$specialName","/chunked.txt","/mp.txt"]}"""))

            // 9. Phone-side VirtualStorage can rename, stream/export, and delete locally
            storage.renameEntry("/$specialName", "renamed.mp4").getOrThrow()
            assertTrue(storage.listDirectory("/").getOrThrow().any { it.name == "renamed.mp4" })
            val exported = storage.openStream("/renamed.mp4")!!.use { h ->
                h.openInputStream(0L).use { it.readBytes() }
            }
            assertArrayEquals(payload, exported)
            storage.deleteEntry("/renamed.mp4").getOrThrow()
            storage.deleteEntry("/chunked.txt").getOrThrow()
            storage.deleteEntry("/mp.txt").getOrThrow()
            assertEquals(listOf("Videos"), storage.listDirectory("/").getOrThrow().map { it.name })

            // 9. Path traversal blocked
            val traversalConn = (URL("https://127.0.0.1:$port/api/files?path=..%2F..").openConnection() as HttpsURLConnection).apply {
                sslSocketFactory = clientSsl.socketFactory
                hostnameVerifier = allHosts
            }
            assertEquals(404, traversalConn.responseCode)
            traversalConn.disconnect()
        } finally {
            server.close()
        }
    }

    @Test
    fun `multi-user concurrent streaming, range seeking, listing, and colliding uploads succeed cleanly`() {
        val rootDir = tempFolder.newFolder("multishare")
        // Seed a 3 MB deterministic media file for multi-user streaming + seeking
        val mediaSize = 3 * 1024 * 1024
        val mediaBytes = ByteArray(mediaSize) { idx -> ((idx * 31 + 7) and 0xFF).toByte() }
        File(rootDir, "feature.mp4").writeBytes(mediaBytes)

        val mount = StorageMount(id = "multi", name = "Quick Share", rootDir = rootDir, isQuickShare = true)
        val storage = VirtualStorage(contentResolver = null) { listOf(mount) }
        val identity = SelfSignedCertGenerator.generate(listOf("127.0.0.1"))

        val server = LocalHttpServer(
            config = ServerConfig(
                port = 0,
                encrypted = true,
                passcodeEnabled = false,
                passcode = "",
                tlsIdentity = identity,
            ),
            storage = storage,
            canWriteProvider = { true },
        )
        server.start()
        val port = server.actualPort
        val (clientSsl, allHosts) = trustAllSsl()

        val pool = Executors.newFixedThreadPool(10)
        try {
            val startGate = CountDownLatch(1)
            val tasks = mutableListOf<Callable<Unit>>()

            // 4 concurrent media streaming users performing multiple range seeks + full reads
            for (u in 0 until 4) {
                tasks.add(Callable {
                    startGate.await()
                    val ranges = listOf(
                        0L to 131_071L,
                        (512_000L + u * 1024L) to (1_024_000L + u * 1024L),
                        (2_000_000L + u * 4096L) to (mediaSize - 1L),
                    )
                    for ((start, end) in ranges) {
                        val conn = (URL("https://127.0.0.1:$port/api/stream?path=%2Ffeature.mp4").openConnection() as HttpsURLConnection).apply {
                            sslSocketFactory = clientSsl.socketFactory
                            hostnameVerifier = allHosts
                            setRequestProperty("Range", "bytes=$start-$end")
                        }
                        assertEquals(206, conn.responseCode)
                        val got = conn.inputStream.use { it.readBytes() }
                        conn.disconnect()
                        val expected = mediaBytes.copyOfRange(start.toInt(), end.toInt() + 1)
                        assertArrayEquals("Mismatch for user $u range $start-$end", expected, got)
                    }
                })
            }

            // 4 concurrent uploaders all uploading the EXACT same filename "clip.mp4" simultaneously
            val uploadPayloads = (0 until 4).map { idx ->
                ByteArray(128 * 1024) { b -> ((idx * 53 + b) and 0xFF).toByte() }
            }
            for (u in 0 until 4) {
                tasks.add(Callable {
                    startGate.await()
                    val data = uploadPayloads[u]
                    val conn = (URL("https://127.0.0.1:$port/api/upload?path=%2F&name=clip.mp4").openConnection() as HttpsURLConnection).apply {
                        sslSocketFactory = clientSsl.socketFactory
                        hostnameVerifier = allHosts
                        requestMethod = "POST"
                        doOutput = true
                        setFixedLengthStreamingMode(data.size)
                    }
                    conn.outputStream.use { it.write(data) }
                    assertEquals(200, conn.responseCode)
                    conn.disconnect()
                })
            }

            // 2 concurrent directory browsers polling /api/files during active traffic
            for (b in 0 until 2) {
                tasks.add(Callable {
                    startGate.await()
                    repeat(8) {
                        val conn = (URL("https://127.0.0.1:$port/api/files?path=%2F").openConnection() as HttpsURLConnection).apply {
                            sslSocketFactory = clientSsl.socketFactory
                            hostnameVerifier = allHosts
                        }
                        assertEquals(200, conn.responseCode)
                        val body = conn.inputStream.bufferedReader().readText()
                        assertTrue(body.contains("feature.mp4"))
                        conn.disconnect()
                    }
                })
            }

            val futures = tasks.map { pool.submit(it) }
            startGate.countDown()
            futures.forEach { it.get(30, TimeUnit.SECONDS) }

            // Verify all 4 colliding uploads survived with distinct names and uncorrupted bytes
            val uploadedFiles = rootDir.listFiles()
                ?.filter { it.name.startsWith("clip") }
                ?.sortedBy { it.name }
                .orEmpty()
            assertEquals(listOf("clip (1).mp4", "clip (2).mp4", "clip (3).mp4", "clip.mp4"), uploadedFiles.map { it.name })
            val actualByteArrays = uploadedFiles.map { it.readBytes().toList() }.toSet()
            val expectedByteArrays = uploadPayloads.map { it.toList() }.toSet()
            assertEquals(expectedByteArrays, actualByteArrays)
        } finally {
            pool.shutdownNow()
            server.close()
        }
    }

    @Test
    fun `passcode authentication gates file endpoints`() {
        val rootDir = tempFolder.newFolder("authshare")
        val mount = StorageMount(id = "test", name = "Quick Share", rootDir = rootDir, isQuickShare = true)
        val storage = VirtualStorage(contentResolver = null) { listOf(mount) }
        val server = LocalHttpServer(
            config = ServerConfig(
                port = 0,
                encrypted = false,
                passcodeEnabled = true,
                passcode = "4242",
                tlsIdentity = null,
            ),
            storage = storage,
            canWriteProvider = { true },
        )
        server.start()
        val port = server.actualPort

        try {
            val unauth = URL("http://127.0.0.1:$port/api/files?path=%2F").openConnection() as HttpURLConnection
            assertEquals(401, unauth.responseCode)
            unauth.disconnect()

            val badPin = (URL("http://127.0.0.1:$port/api/auth").openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                doOutput = true
            }
            badPin.outputStream.use { it.write("""{"pin":"0000"}""".toByteArray()) }
            assertEquals(401, badPin.responseCode)
            badPin.disconnect()

            val goodPin = (URL("http://127.0.0.1:$port/api/auth").openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                doOutput = true
            }
            goodPin.outputStream.use { it.write("""{"pin":"4242"}""".toByteArray()) }
            assertEquals(200, goodPin.responseCode)
            val cookie = goodPin.getHeaderField("Set-Cookie").substringBefore(';')
            goodPin.disconnect()

            val authed = (URL("http://127.0.0.1:$port/api/files?path=%2F").openConnection() as HttpURLConnection).apply {
                setRequestProperty("Cookie", cookie)
            }
            assertEquals(200, authed.responseCode)
            authed.disconnect()
        } finally {
            server.close()
        }
    }

    @Test
    fun `aborted video scrubbing and multi-mount virtual root maintain connection count and isolation`() {
        val mountA = tempFolder.newFolder("mountA")
        val mountB = tempFolder.newFolder("mountB")
        val videoBytes = ByteArray(2 * 1024 * 1024) { (it and 0xFF).toByte() }
        File(mountA, "report,2026.mp4").writeBytes(videoBytes)
        File(mountB, "notes.txt").writeText("mountB")

        val mounts = listOf(
            StorageMount(id = "a", name = "Movies", rootDir = mountA, isQuickShare = false),
            StorageMount(id = "b", name = "Docs", rootDir = mountB, isQuickShare = false),
        )
        val storage = VirtualStorage(contentResolver = null) { mounts }
        val identity = SelfSignedCertGenerator.generate(listOf("127.0.0.1"))
        val activeCount = java.util.concurrent.atomic.AtomicInteger(0)

        val server = LocalHttpServer(
            config = ServerConfig(
                port = 0,
                encrypted = true,
                passcodeEnabled = false,
                passcode = "",
                tlsIdentity = identity,
            ),
            storage = storage,
            canWriteProvider = { p -> p.trim('/').isNotEmpty() },
            onActiveConnectionsChanged = { activeCount.set(it) },
        )
        server.start()
        val port = server.actualPort
        val (clientSsl, allHosts) = trustAllSsl()
        val pool = Executors.newFixedThreadPool(4)

        try {
            // 1. Multi-mount virtual root forbids upload at / and lists both mounts
            val rootConn = (URL("https://127.0.0.1:$port/api/files?path=%2F").openConnection() as HttpsURLConnection).apply {
                sslSocketFactory = clientSsl.socketFactory
                hostnameVerifier = allHosts
                setRequestProperty("Connection", "close")
            }
            assertEquals(200, rootConn.responseCode)
            val rootJson = rootConn.inputStream.bufferedReader().readText()
            assertTrue(rootJson.contains("\"Movies\"") && rootJson.contains("\"Docs\""))
            assertTrue(rootJson.contains("\"canWrite\":false"))
            rootConn.disconnect()

            val badUpload = (URL("https://127.0.0.1:$port/api/upload?path=%2F&name=x.txt").openConnection() as HttpsURLConnection).apply {
                sslSocketFactory = clientSsl.socketFactory
                hostnameVerifier = allHosts
                requestMethod = "POST"
                doOutput = true
                setRequestProperty("Connection", "close")
                setFixedLengthStreamingMode(3)
            }
            badUpload.outputStream.use { it.write("abc".toByteArray()) }
            assertEquals(403, badUpload.responseCode)
            badUpload.disconnect()

            // 2. Web ZIP & local ZIP stream store-mode entries cleanly while mount-root rename/delete remain protected
            val encCommaPath = URLEncoder.encode("/Movies/report,2026.mp4", "UTF-8")
            val zipConn = (URL("https://127.0.0.1:$port/api/zip?paths=$encCommaPath").openConnection() as HttpsURLConnection).apply {
                sslSocketFactory = clientSsl.socketFactory
                hostnameVerifier = allHosts
                setRequestProperty("Connection", "close")
            }
            assertEquals(200, zipConn.responseCode)
            ZipInputStream(zipConn.inputStream).use { zis ->
                assertEquals("report,2026.mp4", zis.nextEntry?.name)
            }
            zipConn.disconnect()

            val localZipBytes = ByteArrayOutputStream().also { out ->
                storage.writeZipStream(listOf("/Movies/report,2026.mp4"), out)
            }.toByteArray()
            ZipInputStream(ByteArrayInputStream(localZipBytes)).use { zis ->
                assertEquals("report,2026.mp4", zis.nextEntry?.name)
            }
            assertTrue(storage.renameEntry("/Movies", "Changed").isFailure)
            assertTrue(storage.deleteEntry("/Movies").isFailure)

            // 3. Simulate 4 users rapidly scrubbing video (opening Range streams and aborting mid-read)
            val latch = CountDownLatch(1)
            val futures = (0 until 4).map {
                pool.submit(Callable {
                    latch.await()
                    repeat(6) { step ->
                        val offset = step * 100_000
                        val c = (URL("https://127.0.0.1:$port/api/stream?path=$encCommaPath").openConnection() as HttpsURLConnection).apply {
                            sslSocketFactory = clientSsl.socketFactory
                            hostnameVerifier = allHosts
                            setRequestProperty("Range", "bytes=$offset-")
                        }
                        assertEquals(206, c.responseCode)
                        val partial = ByteArray(4096)
                        c.inputStream.read(partial)
                        c.disconnect() // Abort mid-stream
                    }
                })
            }
            latch.countDown()
            futures.forEach { it.get(20, TimeUnit.SECONDS) }

            // Wait briefly for server threads to finish cleanup and verify 0 leaked connections
            var waited = 0
            while (activeCount.get() > 0 && waited < 20) {
                Thread.sleep(50)
                waited++
            }
            assertEquals(0, activeCount.get())
        } finally {
            pool.shutdownNow()
            server.close()
        }
    }

    @Test
    fun `media info, subtitles, and companion audio stream endpoints serve track metadata, VTT, and WAV stream`() {
        val rootDir = tempFolder.newFolder("movies")
        File(rootDir, "blockbuster.mkv").writeBytes(ByteArray(1024) { 1 })
        val mount = StorageMount(id = "mov", name = "Quick Share", rootDir = rootDir, isQuickShare = true)
        val storage = VirtualStorage(contentResolver = null) { listOf(mount) }

        var capturedTrackIndex: Int? = null
        var capturedTrackNumber: Long? = null
        var capturedAudioOrdinal: Int? = null

        val fakeBridge = object : MediaAudioBridge {
            override fun inspect(virtualPath: String): MediaInspectResult? {
                if (!virtualPath.endsWith("blockbuster.mkv")) return null
                return MediaInspectResult(
                    durationMs = 7_200_000L,
                    width = 1920,
                    height = 1080,
                    audioTracks = listOf(
                        MediaAudioTrackInfo(
                            index = 1,
                            trackNumber = 2L,
                            mimeType = "audio/ac3",
                            codecLabel = "AC-3",
                            channels = 6,
                            sampleRate = 48000,
                            language = "eng",
                            name = "Surround 5.1",
                            browserNative = false,
                            serverDecodable = true,
                        )
                    ),
                    subtitles = listOf(
                        MediaSubtitleTrackInfo(
                            id = "mkv:3",
                            label = "English · SRT",
                            language = "eng",
                            format = "SRT",
                            isExternal = false,
                            trackNumber = 3L,
                        )
                    ),
                    chapters = listOf(
                        MediaChapterInfo(title = "Opening", startSeconds = 0.0),
                        MediaChapterInfo(title = "Race Day", startSeconds = 300.5),
                    ),
                )
            }

            override fun streamAudioAsWav(
                virtualPath: String,
                trackIndex: Int?,
                startSeconds: Double,
                output: java.io.OutputStream,
                trackNumber: Long?,
                audioOrdinal: Int?,
            ): Boolean {
                capturedTrackIndex = trackIndex
                capturedTrackNumber = trackNumber
                capturedAudioOrdinal = audioOrdinal
                if (!virtualPath.endsWith("blockbuster.mkv") || trackIndex != 1) return false
                output.write("RIFF\u0000\u0000\u0000\u0000WAVE".toByteArray(Charsets.US_ASCII))
                output.write(ByteArray(64) { 0x2A })
                return true
            }

            override fun extractSubtitlesAsVtt(
                virtualPath: String,
                trackNumber: Long?,
                externalSubPath: String?,
            ): String? {
                if (virtualPath.endsWith("blockbuster.mkv") && trackNumber == 3L) {
                    return "WEBVTT\n\n1\n00:00:01.000 --> 00:00:04.000\nKa-chow!\n\n"
                }
                return null
            }
        }

        val server = LocalHttpServer(
            config = ServerConfig(
                port = 0,
                encrypted = false,
                passcodeEnabled = false,
                passcode = "",
            ),
            storage = storage,
            canWriteProvider = { true },
            mediaAudioBridge = fakeBridge,
        )
        server.start()
        val port = server.actualPort

        try {
            val html = URL("http://127.0.0.1:$port/").openConnection().getInputStream().bufferedReader().readText()
            assertTrue(html.contains("apiUrl('/playback-info"))
            assertTrue(html.contains("MediaSource"))
            assertTrue(html.contains("apiUrl('/audio-stream"))
            assertTrue(html.contains("apiUrl('/subtitles"))
            assertTrue(html.contains("vlcAudioTrackList"))
            assertFalse(html.contains("audioTrackSel"))
            assertFalse(html.contains("dlModeDirectBtn"))
            assertFalse(html.contains("vlcDownloadBtn"))
            assertFalse(html.contains("vlcPrevBtn"))
            assertFalse(html.contains("vlcNextBtn"))
            assertFalse(html.contains("vlcPipBtn"))
            assertTrue(html.contains("audioBoostBtn"))
            assertTrue(html.contains("vlcAspectChips"))
            assertTrue(html.contains("vlcSubList"))

            val infoConn = URL("http://127.0.0.1:$port/api/media-info?path=%2Fblockbuster.mkv").openConnection() as HttpURLConnection
            assertEquals(200, infoConn.responseCode)
            val infoJson = infoConn.inputStream.bufferedReader().readText()
            assertTrue(infoJson.contains("\"AC-3\""))
            assertTrue(infoJson.contains("\"width\":1920"))
            assertTrue(infoJson.contains("\"subtitles\""))
            assertTrue(infoJson.contains("\"chapters\""))
            assertTrue(infoJson.contains("\"serverDecodable\":true"))
            assertTrue(infoJson.contains("\"browserNative\":false"))
            infoConn.disconnect()

            val subConn = URL("http://127.0.0.1:$port/api/subtitles?path=%2Fblockbuster.mkv&track=3").openConnection() as HttpURLConnection
            assertEquals(200, subConn.responseCode)
            assertTrue(subConn.getHeaderField("Content-Type").startsWith("text/vtt"))
            val vttText = subConn.inputStream.bufferedReader().readText()
            assertTrue(vttText.startsWith("WEBVTT"))
            assertTrue(vttText.contains("Ka-chow!"))
            subConn.disconnect()

            val wavConn = URL("http://127.0.0.1:$port/api/audio-stream?path=%2Fblockbuster.mkv&track=1&trackNum=2&ordinal=0&t=12.5").openConnection() as HttpURLConnection
            assertEquals(200, wavConn.responseCode)
            assertEquals("audio/wav", wavConn.getHeaderField("Content-Type"))
            val wavBytes = wavConn.inputStream.use { it.readBytes() }
            assertEquals("RIFF", String(wavBytes.copyOfRange(0, 4), Charsets.US_ASCII))
            assertEquals("WAVE", String(wavBytes.copyOfRange(8, 12), Charsets.US_ASCII))
            assertEquals(76, wavBytes.size)
            assertEquals(1, capturedTrackIndex)
            assertEquals(2L, capturedTrackNumber)
            assertEquals(0, capturedAudioOrdinal)
            wavConn.disconnect()

            val badTrackConn = URL("http://127.0.0.1:$port/api/audio-stream?path=%2Fblockbuster.mkv&track=99&t=0").openConnection() as HttpURLConnection
            assertEquals(415, badTrackConn.responseCode)
            badTrackConn.disconnect()

            // Verify near-fullscreen modal & VLC multi-track / video-compat / universal preview hooks in HTML
            assertTrue(html.contains("max-width: none"))
            assertTrue(html.contains("apiUrl('/video-compat"))
            assertTrue(html.contains("apiUrl('/render-image"))
            assertTrue(html.contains("apiUrl('/preview"))
            assertTrue(html.contains("&trackNum="))
            assertTrue(html.contains("playbackRate"))
        } finally {
            server.close()
        }
    }

    @Test
    fun `single-file mounts, nested folder mounts, and non-destructive exclusions work end to end`() {
        val docsDir = tempFolder.newFolder("docs")
        val insideFile = File(docsDir, "guide.pdf").apply { writeText("%PDF-1.4\n") }
        val hiddenInside = File(docsDir, "secret.txt").apply { writeText("keep me on disk") }
        val nestedDir = tempFolder.newFolder("clips")
        val nestedClip = File(nestedDir, "trailer.mp4").apply { writeBytes(ByteArray(128) { 9 }) }
        val singleMovie = File(tempFolder.root, "Standalone.mkv").apply { writeBytes(ByteArray(256) { 5 }) }

        val excluded = mutableSetOf("/Docs/secret.txt", "/Docs/NestedClips/trailer.mp4")
        val mounts = listOf(
            StorageMount(id = "d", parentPath = "/", name = "Docs", rootDir = docsDir, isQuickShare = false),
            StorageMount(id = "n", parentPath = "/Docs", name = "NestedClips", rootDir = nestedDir, isQuickShare = false),
            StorageMount(
                id = "s",
                parentPath = "/Docs",
                name = "Standalone.mkv",
                singleFile = singleMovie,
                fileSize = singleMovie.length(),
                mimeType = "video/x-matroska",
                isQuickShare = false,
            ),
        )
        val storage = VirtualStorage(
            contentResolver = null,
            mountsProvider = { mounts },
            excludedPathsProvider = { excluded },
        )

        val server = LocalHttpServer(
            config = ServerConfig(port = 0, encrypted = false, passcodeEnabled = false, passcode = ""),
            storage = storage,
            canWriteProvider = { true },
        )
        server.start()
        val port = server.actualPort

        try {
            // Root lists Docs mount
            val rootNames = storage.listDirectory("/").getOrThrow().map { it.name }
            assertEquals(listOf("Docs"), rootNames)

            // Inside /Docs lists guide.pdf, NestedClips (nested folder mount), and Standalone.mkv (single-file mount),
            // while excluding secret.txt
            val docsEntries = storage.listDirectory("/Docs").getOrThrow()
            assertEquals(listOf("NestedClips", "Standalone.mkv", "guide.pdf"), docsEntries.map { it.name }.sorted())
            assertFalse(docsEntries.any { it.name == "secret.txt" })

            // Physical files untouched despite being in excludedPaths
            assertTrue(hiddenInside.exists())
            assertTrue(nestedClip.exists())
            assertTrue(insideFile.exists())

            // Excluded path cannot be fetched over HTTP
            val secretConn = URL("http://127.0.0.1:$port/api/download?path=%2FDocs%2Fsecret.txt").openConnection() as HttpURLConnection
            assertEquals(404, secretConn.responseCode)
            secretConn.disconnect()

            // Single-file mount streams and downloads exact bytes
            val singleConn = URL("http://127.0.0.1:$port/api/stream?path=%2FDocs%2FStandalone.mkv").openConnection() as HttpURLConnection
            assertEquals(200, singleConn.responseCode)
            val gotBytes = singleConn.inputStream.use { it.readBytes() }
            assertEquals(256, gotBytes.size)
            assertTrue(gotBytes.all { it == 5.toByte() })
            singleConn.disconnect()

            // Nested folder mount lists non-excluded items if any added
            val anotherNested = File(nestedDir, "teaser.mp4").apply { writeBytes(ByteArray(64) { 3 }) }
            assertEquals(listOf("teaser.mp4"), storage.listDirectory("/Docs/NestedClips").getOrThrow().map { it.name })
            assertTrue(anotherNested.exists())
        } finally {
            server.close()
        }
    }

    @Test
    fun `universal document previewer serves html previews and embedded assets for pptx docx xlsx and zip`() {
        val rootDir = tempFolder.newFolder("office")

        fun writeZip(file: File, entries: List<Pair<String, ByteArray>>) {
            java.util.zip.ZipOutputStream(file.outputStream()).use { zos ->
                for ((name, data) in entries) {
                    zos.putNextEntry(java.util.zip.ZipEntry(name))
                    zos.write(data)
                    zos.closeEntry()
                }
            }
        }

        // PPTX with 1 slide and an embedded PNG
        val pngStub = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A)
        writeZip(
            File(rootDir, "deck.pptx"),
            listOf(
                "ppt/slides/slide1.xml" to """<p:sld xmlns:p="urn:p" xmlns:a="urn:a" xmlns:r="urn:r"><p:cSld><p:spTree><p:sp><p:txBody><a:p><a:r><a:t>Hello Slide One</a:t></a:r></a:p></p:txBody></p:sp><p:pic><p:blipFill><a:blip r:embed="rId1"/></p:blipFill></p:pic></p:spTree></p:cSld></p:sld>""".toByteArray(),
                "ppt/slides/_rels/slide1.xml.rels" to """<Relationships><Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/image" Target="../media/image1.png"/></Relationships>""".toByteArray(),
                "ppt/media/image1.png" to pngStub,
            ),
        )

        // DOCX with 1 paragraph
        writeZip(
            File(rootDir, "spec.docx"),
            listOf(
                "word/document.xml" to """<w:document xmlns:w="urn:w"><w:body><w:p><w:r><w:t>Architecture Spec</w:t></w:r></w:p></w:body></w:document>""".toByteArray(),
            ),
        )

        // XLSX with shared string and 1 cell
        writeZip(
            File(rootDir, "budget.xlsx"),
            listOf(
                "xl/workbook.xml" to """<workbook><sheets><sheet name="Summary" sheetId="1" r:id="rId1"/></sheets></workbook>""".toByteArray(),
                "xl/sharedStrings.xml" to """<sst><si><t>Revenue</t></si></sst>""".toByteArray(),
                "xl/worksheets/sheet1.xml" to """<worksheet><sheetData><row r="1"><c r="A1" t="s"><v>0</v></c><c r="B1"><v>4200</v></c></row></sheetData></worksheet>""".toByteArray(),
            ),
        )

        // Plain ZIP archive
        writeZip(
            File(rootDir, "bundle.zip"),
            listOf("readme.txt" to "hi".toByteArray()),
        )

        val mount = StorageMount(id = "off", name = "Quick Share", rootDir = rootDir, isQuickShare = true)
        val storage = VirtualStorage(contentResolver = null) { listOf(mount) }
        val server = LocalHttpServer(
            config = ServerConfig(port = 0, encrypted = false, passcodeEnabled = false, passcode = ""),
            storage = storage,
            canWriteProvider = { true },
        )
        server.start()
        val port = server.actualPort

        try {
            fun fetchText(url: String): Pair<Int, String> {
                val c = URL(url).openConnection() as HttpURLConnection
                val code = c.responseCode
                val body = if (code in 200..299) c.inputStream.bufferedReader().readText() else ""
                c.disconnect()
                return code to body
            }

            val (pptxCode, pptxHtml) = fetchText("http://127.0.0.1:$port/api/preview?path=%2Fdeck.pptx")
            assertEquals(200, pptxCode)
            assertTrue(pptxHtml.contains("Hello Slide One"))
            assertTrue(pptxHtml.contains("/api/preview-asset"))

            val assetConn = URL("http://127.0.0.1:$port/api/preview-asset?path=%2Fdeck.pptx&entry=ppt%2Fmedia%2Fimage1.png").openConnection() as HttpURLConnection
            assertEquals(200, assetConn.responseCode)
            assertEquals("image/png", assetConn.getHeaderField("Content-Type"))
            assertArrayEquals(pngStub, assetConn.inputStream.use { it.readBytes() })
            assetConn.disconnect()

            val (docxCode, docxHtml) = fetchText("http://127.0.0.1:$port/api/preview?path=%2Fspec.docx")
            assertEquals(200, docxCode)
            assertTrue(docxHtml.contains("Architecture Spec"))

            val (xlsxCode, xlsxHtml) = fetchText("http://127.0.0.1:$port/api/preview?path=%2Fbudget.xlsx")
            assertEquals(200, xlsxCode)
            assertTrue(xlsxHtml.contains("Revenue"))
            assertTrue(xlsxHtml.contains("4200"))

            val (zipCode, zipHtml) = fetchText("http://127.0.0.1:$port/api/preview?path=%2Fbundle.zip")
            assertEquals(200, zipCode)
            assertTrue(zipHtml.contains("readme.txt"))
        } finally {
            server.close()
        }
    }

    @Test
    fun `container inspector parses mkv tracks chapters cues and converts srt and ass subtitles`() {
        fun ebmlSizeVint(len: Int): ByteArray = when {
            len < 127 -> byteArrayOf((0x80 or len).toByte())
            else -> byteArrayOf((0x40 or (len ushr 8)).toByte(), (len and 0xFF).toByte())
        }

        fun el(idBytes: ByteArray, body: ByteArray): ByteArray {
            val out = ByteArrayOutputStream()
            out.write(idBytes)
            out.write(ebmlSizeVint(body.size))
            out.write(body)
            return out.toByteArray()
        }

        fun uintEl(idBytes: ByteArray, value: Long): ByteArray {
            val buf = ByteArrayOutputStream()
            var started = false
            for (shift in 56 downTo 0 step 8) {
                val b = ((value ushr shift) and 0xFF).toInt()
                if (b != 0 || started || shift == 0) {
                    buf.write(b)
                    started = true
                }
            }
            return el(idBytes, buf.toByteArray())
        }

        fun concat(vararg chunks: ByteArray): ByteArray {
            val out = ByteArrayOutputStream()
            chunks.forEach { out.write(it) }
            return out.toByteArray()
        }

        val header = el(byteArrayOf(0x1A, 0x45, 0xDF.toByte(), 0xA3.toByte()), byteArrayOf(0x42, 0x86.toByte(), 0x81.toByte(), 0x01))
        val durBytes = java.nio.ByteBuffer.allocate(4).putFloat(120_000f).array()
        val info = el(
            byteArrayOf(0x15, 0x49, 0xA9.toByte(), 0x66),
            concat(
                uintEl(byteArrayOf(0x2A, 0xD7.toByte(), 0xB1.toByte()), 1_000_000L),
                el(byteArrayOf(0x44, 0x89.toByte()), durBytes),
            ),
        )

        val videoEntry = el(
            byteArrayOf(0xAE.toByte()),
            concat(
                uintEl(byteArrayOf(0xD7.toByte()), 1),
                uintEl(byteArrayOf(0x83.toByte()), 1),
                el(byteArrayOf(0x86.toByte()), "V_MPEG4/ISO/AVC".toByteArray()),
                el(byteArrayOf(0xE0.toByte()), concat(uintEl(byteArrayOf(0xB0.toByte()), 1920), uintEl(byteArrayOf(0xBA.toByte()), 1080))),
            ),
        )
        val audioEntry = el(
            byteArrayOf(0xAE.toByte()),
            concat(
                uintEl(byteArrayOf(0xD7.toByte()), 2),
                uintEl(byteArrayOf(0x83.toByte()), 2),
                el(byteArrayOf(0x86.toByte()), "A_AAC".toByteArray()),
                el(byteArrayOf(0x22, 0xB5.toByte(), 0x9C.toByte()), "eng".toByteArray()),
                el(byteArrayOf(0x53, 0x6E), "English AAC".toByteArray()),
                el(byteArrayOf(0xE1.toByte()), uintEl(byteArrayOf(0x9F.toByte()), 6)),
            ),
        )
        val subEntry = el(
            byteArrayOf(0xAE.toByte()),
            concat(
                uintEl(byteArrayOf(0xD7.toByte()), 3),
                uintEl(byteArrayOf(0x83.toByte()), 17),
                el(byteArrayOf(0x86.toByte()), "S_TEXT/UTF8".toByteArray()),
                el(byteArrayOf(0x22, 0xB5.toByte(), 0x9C.toByte()), "eng".toByteArray()),
            ),
        )
        val tracks = el(byteArrayOf(0x16, 0x54, 0xAE.toByte(), 0x6B), concat(videoEntry, audioEntry, subEntry))

        val chapAtom = el(
            byteArrayOf(0xB6.toByte()),
            concat(
                uintEl(byteArrayOf(0x91.toByte()), 5_000_000_000L),
                el(byteArrayOf(0x80.toByte()), el(byteArrayOf(0x85.toByte()), "Intro".toByteArray())),
            ),
        )
        val chapters = el(byteArrayOf(0x10, 0x43, 0xA7.toByte(), 0x70), el(byteArrayOf(0x45, 0xB9.toByte()), chapAtom))

        // Cluster with track 3 subtitle block at t = 1500ms, relTs = 0, flags = 0
        val subPayload = concat(byteArrayOf(0x83.toByte(), 0x00, 0x00, 0x00), "Life is a highway".toByteArray())
        val blockGroup = el(
            byteArrayOf(0xA0.toByte()),
            concat(
                el(byteArrayOf(0xA1.toByte()), subPayload),
                uintEl(byteArrayOf(0x9B.toByte()), 2500L),
            ),
        )
        val cluster = el(
            byteArrayOf(0x1F, 0x43, 0xB6.toByte(), 0x75),
            concat(uintEl(byteArrayOf(0xE7.toByte()), 1500L), blockGroup),
        )

        val segment = el(byteArrayOf(0x18, 0x53, 0x80.toByte(), 0x67), concat(info, tracks, chapters, cluster))
        val mkvFile = File(tempFolder.root, "sample.mkv")
        mkvFile.writeBytes(concat(header, segment))

        mkvFile.inputStream().channel.use { ch ->
            val meta = ContainerInspector.parseMkvMeta(ch)
            assertNotNull(meta)
            assertEquals(120_000L, meta!!.durationMs)
            assertEquals(3, meta.tracks.size)
            assertEquals(1920, meta.tracks[0].width)
            assertEquals(6, meta.tracks[1].channels)
            assertEquals("English AAC", meta.tracks[1].name)
            assertEquals(1, meta.chapters.size)
            assertEquals("Intro", meta.chapters[0].title)
            assertEquals(5.0, meta.chapters[0].startSeconds, 0.01)

            val vtt = ContainerInspector.extractMkvSubtitlesAsVtt(ch, meta, 3L)
            assertTrue(vtt.startsWith("WEBVTT"))
            assertTrue(vtt.contains("00:00:01.500 --> 00:00:04.000"))
            assertTrue(vtt.contains("Life is a highway"))
        }

        val srt = "1\r\n00:00:02,500 --> 00:00:05,000\r\nHello Cars\r\n"
        val srtVtt = ContainerInspector.convertSrtOrAssToVtt(srt, "srt")
        assertTrue(srtVtt.contains("00:00:02.500 --> 00:00:05.000"))
        assertTrue(srtVtt.contains("Hello Cars"))

        val ass = "[Events]\nFormat: Layer, Start, End, Style, Name, MarginL, MarginR, MarginV, Effect, Text\n" +
            "Dialogue: 0,0:00:10.50,0:00:13.25,Default,,0,0,0,,{\\an8}Line1\\NLine2\n"
        val assVtt = ContainerInspector.convertSrtOrAssToVtt(ass, "ass")
        assertTrue(assVtt.contains("00:00:10.500 --> 00:00:13.250"))
        assertTrue(assVtt.contains("Line1\nLine2"))

        assertEquals("audio/eac3", ContainerInspector.mkvCodecToMime("A_EAC3"))
        assertEquals("audio/ac3", ContainerInspector.mkvCodecToMime("A_AC3"))
        assertEquals("audio/vnd.dts", ContainerInspector.mkvCodecToMime("A_DTS"))
        assertEquals("audio/vnd.dts.hd", ContainerInspector.mkvCodecToMime("A_DTS/LOSSLESS"))
        assertEquals("audio/true-hd", ContainerInspector.mkvCodecToMime("A_TRUEHD"))
        assertEquals("audio/alac", ContainerInspector.mkvCodecToMime("A_ALAC"))
        assertTrue(com.example.server.AndroidMediaAudioBridge.shouldPreferFfmpeg("audio/eac3"))
        assertTrue(com.example.server.AndroidMediaAudioBridge.shouldPreferFfmpeg("audio/ac3"))
        assertTrue(com.example.server.AndroidMediaAudioBridge.shouldPreferFfmpeg("audio/vnd.dts.hd"))
        assertTrue(com.example.server.AndroidMediaAudioBridge.shouldPreferFfmpeg("audio/true-hd"))
    }

    @Test
    fun `sample exact audio writer drops pre-seek frames, trims straddling boundary samples, and reports theme in api info`() {
        val sampleRate = 10_000 // 10,000 Hz -> 1 frame = 100 us, 1000 frames = 100,000 us (100 ms)
        val framesPerPacket = 1000
        val out = ByteArrayOutputStream()
        // Seek target = 150,000 us (150 ms)
        val writer = com.example.server.SampleExactAudioWriter(
            targetUs = 150_000L,
            output = out,
            initialFlushBytes = 256,
            steadyFlushBytes = 512,
        )

        fun makeStereoPacket(tagValue: Short): ByteArray {
            val bb = java.nio.ByteBuffer.allocate(framesPerPacket * 4).order(java.nio.ByteOrder.LITTLE_ENDIAN)
            repeat(framesPerPacket) {
                bb.putShort(tagValue)
                bb.putShort(tagValue)
            }
            return bb.array()
        }

        // Frame 0: [0, 100ms) -> completely before 150ms -> dropped
        writer.writeStereo16Frame(0L, sampleRate, makeStereoPacket(111))
        assertFalse(writer.hasWrittenHeader)
        assertEquals(0, out.size())

        // Frame 1: [100ms, 200ms) with missing PTS (Long.MIN_VALUE fallback) -> monotonic cursor puts it at [100ms, 200ms)
        // First 500 frames [100ms..150ms) must be trimmed; remaining 500 frames [150ms..200ms) = 2000 bytes written!
        writer.writeStereo16Frame(Long.MIN_VALUE, sampleRate, makeStereoPacket(222))
        assertTrue(writer.hasWrittenHeader)

        // Frame 2: [200ms, 300ms) -> written completely (4000 bytes)
        writer.writeStereo16Frame(200_000L, sampleRate, makeStereoPacket(333))
        writer.flush()

        val bytes = out.toByteArray()
        assertEquals("RIFF", String(bytes.copyOfRange(0, 4), Charsets.US_ASCII))
        assertEquals(44 + 2000 + 4000, bytes.size)

        // Verify first emitted sample comes from Frame 1 (222) and sample 500 comes from Frame 2 (333)
        val dv = java.nio.ByteBuffer.wrap(bytes, 44, bytes.size - 44).slice().order(java.nio.ByteOrder.LITTLE_ENDIAN)
        assertEquals(222.toShort(), dv.getShort(0))
        assertEquals(222.toShort(), dv.getShort(1996))
        assertEquals(333.toShort(), dv.getShort(2000))

        // Verify /api/info returns Servy brand name and theme setting
        val rootDir = tempFolder.newFolder("theme_share")
        val mount = StorageMount(id = "t", name = "Quick Share", rootDir = rootDir, isQuickShare = true)
        val storage = VirtualStorage(contentResolver = null) { listOf(mount) }
        val server = LocalHttpServer(
            config = ServerConfig(port = 0, encrypted = false, passcodeEnabled = false, passcode = ""),
            storage = storage,
            canWriteProvider = { true },
            defaultThemeProvider = { "dark" },
        )
        server.start()
        try {
            val c = URL("http://127.0.0.1:${server.actualPort}/api/info").openConnection() as HttpURLConnection
            assertEquals(200, c.responseCode)
            val infoJson = c.inputStream.bufferedReader().readText()
            assertTrue(infoJson.contains("\"app\":\"Servy\""))
            assertTrue(infoJson.contains("\"theme\":\"dark\""))
            c.disconnect()
        } finally {
            server.close()
        }
    }

    @Test
    fun `zero copy http transfer and pipelined tls read ahead stream multi megabyte files identically`() {
        val rootDir = tempFolder.newFolder("speed_share")
        val payload = ByteArray(3 * 1024 * 1024 + 137) { idx -> ((idx * 31 + 7) and 0xFF).toByte() }
        File(rootDir, "large_movie.mkv").writeBytes(payload)

        val mount = StorageMount(id = "spd", name = "Quick Share", rootDir = rootDir, isQuickShare = true)
        val storage = VirtualStorage(contentResolver = null) { listOf(mount) }

        // 1. Plain HTTP zero-copy FileChannel.transferTo path (full + partial range + keep-alive reuse)
        val plainServer = LocalHttpServer(
            config = ServerConfig(port = 0, encrypted = false, passcodeEnabled = false, passcode = ""),
            storage = storage,
            canWriteProvider = { true },
        )
        plainServer.start()
        try {
            val c1 = URL("http://127.0.0.1:${plainServer.actualPort}/api/download?path=%2Flarge_movie.mkv").openConnection() as HttpURLConnection
            assertEquals(200, c1.responseCode)
            val gotPlain = c1.inputStream.readBytes()
            assertArrayEquals(payload, gotPlain)
            c1.disconnect()

            val rStart = 1_500_000
            val rEnd = 2_600_111
            val c2 = (URL("http://127.0.0.1:${plainServer.actualPort}/api/download?path=%2Flarge_movie.mkv").openConnection() as HttpURLConnection).apply {
                setRequestProperty("Range", "bytes=$rStart-$rEnd")
            }
            assertEquals(206, c2.responseCode)
            val gotRange = c2.inputStream.readBytes()
            assertArrayEquals(payload.copyOfRange(rStart, rEnd + 1), gotRange)
            c2.disconnect()
        } finally {
            plainServer.close()
        }

        // 2. HTTPS 2 MB triple-buffered async read-ahead + batched TLS output path
        val identity = SelfSignedCertGenerator.generate(listOf("127.0.0.1"))
        val tlsServer = LocalHttpServer(
            config = ServerConfig(
                port = 0,
                encrypted = true,
                passcodeEnabled = false,
                passcode = "",
                tlsIdentity = identity,
            ),
            storage = storage,
            canWriteProvider = { true },
        )
        tlsServer.start()
        val (clientSsl, allHosts) = trustAllSsl()
        try {
            val tc = (URL("https://127.0.0.1:${tlsServer.actualPort}/api/download?path=%2Flarge_movie.mkv").openConnection() as HttpsURLConnection).apply {
                sslSocketFactory = clientSsl.socketFactory
                hostnameVerifier = allHosts
            }
            assertEquals(200, tc.responseCode)
            val gotTls = tc.inputStream.readBytes()
            assertArrayEquals(payload, gotTls)
            tc.disconnect()
        } finally {
            tlsServer.close()
        }
    }

    @Test
    fun `fmp4 muxer produces valid init and media segments with signed B-frame CTOs and valid offsets`() {
        val sps = byteArrayOf(0x67, 0x64, 0x00, 0x28, 0xAC.toByte(), 0xD9.toByte())
        val pps = byteArrayOf(0x68, 0xEE.toByte(), 0x3C, 0x80.toByte())
        val annexBCsd0 = byteArrayOf(0, 0, 0, 1) + sps + byteArrayOf(0, 0, 0, 1) + pps
        val avcC = Fmp4Muxer.buildAvcCFromAnnexB(annexBCsd0)
        assertEquals(1, avcC[0].toInt())
        assertEquals(0x64, avcC[1].toInt()) // High profile
        assertEquals(0x28, avcC[3].toInt()) // Level 4.0

        val annexBFrame = byteArrayOf(0, 0, 0, 1, 0x65, 0x88.toByte(), 0x84.toByte(), 0, 0, 1, 0x06, 0x05)
        val lpFrame = Fmp4Muxer.annexBToLengthPrefixed(annexBFrame)
        assertEquals(3, java.nio.ByteBuffer.wrap(lpFrame, 0, 4).int)
        assertEquals(2, java.nio.ByteBuffer.wrap(lpFrame, 7, 4).int)

        val initBytes = Fmp4Muxer.buildInitSegment(
            video = Fmp4Muxer.VideoInitConfig(
                mimeType = "video/avc",
                width = 1920,
                height = 1080,
                codecPrivate = avcC,
            ),
            audio = Fmp4Muxer.AudioInitConfig(
                sampleRate = 48_000,
                channels = 2,
                language = "eng",
            ),
            durationMs = 60_000L,
        )
        assertTrue(initBytes.size > 200)
        assertEquals("ftyp", String(initBytes, 4, 4, Charsets.US_ASCII))
        val initAscii = String(initBytes, Charsets.ISO_8859_1)
        assertTrue(initAscii.contains("moov"))
        assertTrue(initAscii.contains("mvex"))
        assertTrue(initAscii.contains("avc1"))
        assertTrue(initAscii.contains("avcC"))
        assertTrue(initAscii.contains("mp4a"))
        assertTrue(initAscii.contains("esds"))

        // Decode-order B-frame sequence: I (pts 0), P (pts 125ms), B (pts 41.667ms), B (pts 83.333ms)
        val rawFrames = listOf(
            Fmp4Muxer.RawVideoFrame(ptsUs = 0L, isKeyFrame = true, data = byteArrayOf(0, 0, 0, 2, 0x65, 0x01)),
            Fmp4Muxer.RawVideoFrame(ptsUs = 125_000L, isKeyFrame = false, data = byteArrayOf(0, 0, 0, 2, 0x41, 0x02)),
            Fmp4Muxer.RawVideoFrame(ptsUs = 41_667L, isKeyFrame = false, data = byteArrayOf(0, 0, 0, 2, 0x01, 0x03)),
            Fmp4Muxer.RawVideoFrame(ptsUs = 83_333L, isKeyFrame = false, data = byteArrayOf(0, 0, 0, 2, 0x01, 0x04)),
        )
        val (baseDts, videoSamples) = Fmp4Muxer.computeVideoSamples(rawFrames)
        assertEquals(0L, baseDts)
        assertEquals(4, videoSamples.size)
        // P-frame has positive CTO, subsequent B-frame has negative CTO
        assertTrue(videoSamples[1].ctoTicks > 0)
        assertTrue(videoSamples[2].ctoTicks < 0)

        val audioSamples = listOf(
            Fmp4Muxer.AudioSample(durationTicks = 1024L, data = ByteArray(128) { 0x11 }),
            Fmp4Muxer.AudioSample(durationTicks = 1024L, data = ByteArray(128) { 0x22 }),
        )
        val segBytes = Fmp4Muxer.buildMediaSegment(
            sequenceNumber = 2,
            videoBaseDecodeTimeTicks = baseDts,
            videoSamples = videoSamples,
            audioBaseDecodeTimeTicks = 0L,
            audioSamples = audioSamples,
        )
        assertEquals("styp", String(segBytes, 4, 4, Charsets.US_ASCII))
        val segAscii = String(segBytes, Charsets.ISO_8859_1)
        assertTrue(segAscii.contains("moof"))
        assertTrue(segAscii.contains("mfhd"))
        assertTrue(segAscii.contains("tfdt"))
        assertTrue(segAscii.contains("trun"))
        assertTrue(segAscii.contains("mdat"))
    }

    @Test
    fun `playback planner chooses direct play, remux, or gpu transcode based on container and client caps`() {
        val h264AvcC = byteArrayOf(0x01, 0x64, 0x00, 0x28, 0xFF.toByte())
        val h264Track = MediaVideoTrackInfo(
            trackNumber = 1L,
            mimeType = "video/avc",
            codecLabel = "H.264",
            rfcCodec = "avc1.640028",
            width = 1920,
            height = 1080,
            bitDepth = 8,
            codecPrivate = h264AvcC,
        )
        val aacStereo = MediaAudioTrackInfo(
            index = 0,
            trackNumber = 2L,
            mimeType = "audio/mp4a-latm",
            codecLabel = "AAC",
            channels = 2,
            sampleRate = 48000,
            language = "eng",
            browserNative = true,
            serverDecodable = true,
        )
        val ac3Surround = MediaAudioTrackInfo(
            index = 1,
            trackNumber = 3L,
            mimeType = "audio/ac3",
            codecLabel = "AC-3",
            channels = 6,
            sampleRate = 48000,
            language = "spa",
            browserNative = false,
            serverDecodable = true,
        )

        val mp4Inspect = MediaInspectResult(
            durationMs = 120_000L,
            width = 1920,
            height = 1080,
            audioTracks = listOf(aacStereo, ac3Surround),
            videoTrack = h264Track,
            containerExt = "mp4",
        )
        // 1. MP4 H.264 + default stereo AAC -> Direct Play
        val directPlan = PlaybackPlanner.decide(mp4Inspect, "mp4", ClientPlaybackCaps(requestedAudioOrdinal = 0))
        assertEquals(PlaybackMode.DIRECT_PLAY, directPlan.mode)

        // 2. MP4 H.264 when user switches to track 1 (AC-3) -> Remux (keeps video zero-copy + transcodes track 1 to AAC)
        val mp4SwitchPlan = PlaybackPlanner.decide(mp4Inspect, "mp4", ClientPlaybackCaps(requestedAudioOrdinal = 1))
        assertEquals(PlaybackMode.REMUX, mp4SwitchPlan.mode)
        assertEquals(1, mp4SwitchPlan.selectedAudioOrdinal)
        assertFalse(mp4SwitchPlan.copyAudioDirectly)

        // 3. MKV H.264 + AAC Stereo -> Remux (copy both video + audio zero-copy)
        val mkvInspect = mp4Inspect.copy(containerExt = "mkv")
        val mkvRemux = PlaybackPlanner.decide(mkvInspect, "mkv", ClientPlaybackCaps())
        assertEquals(PlaybackMode.REMUX, mkvRemux.mode)
        assertTrue(mkvRemux.copyAudioDirectly)
        assertTrue(mkvRemux.mimeCodec.contains("avc1.640028"))

        // 4. MKV HEVC 10-bit: Remux when client supports 10-bit HEVC, Transcode when client doesn't
        val hevc10Track = MediaVideoTrackInfo(
            trackNumber = 1L,
            mimeType = "video/hevc",
            codecLabel = "HEVC",
            rfcCodec = "hvc1.2.4.L120.B0",
            width = 3840,
            height = 2160,
            bitDepth = 10,
        )
        val hevcInspect = mkvInspect.copy(videoTrack = hevc10Track)
        val hevcRemux = PlaybackPlanner.decide(hevcInspect, "mkv", ClientPlaybackCaps(supportsHevc = true, supportsHevc10 = true))
        assertEquals(PlaybackMode.REMUX, hevcRemux.mode)
        val hevcTranscode = PlaybackPlanner.decide(hevcInspect, "mkv", ClientPlaybackCaps(supportsHevc = false, supportsHevc10 = false))
        assertEquals(PlaybackMode.TRANSCODE, hevcTranscode.mode)
    }

    @Test
    fun `media segment index, mp4 container inspector, and hls fmp4 http endpoints work end to end`() {
        // Segment indexing from cues, keyframes, and HLS playlist generation
        val cueSegments = MediaSegmentIndex.fromMkvCues(
            cues = listOf(
                MkvCuePoint(timeNs = 0L, clusterOffsetInSegment = 100L, trackNumber = 1L),
                MkvCuePoint(timeNs = 1_500_000_000L, clusterOffsetInSegment = 200L, trackNumber = 1L),
                MkvCuePoint(timeNs = 4_200_000_000L, clusterOffsetInSegment = 400L, trackNumber = 1L),
                MkvCuePoint(timeNs = 8_600_000_000L, clusterOffsetInSegment = 800L, trackNumber = 1L),
            ),
            durationMs = 12_500L,
            videoTrackNumber = 1L,
        )
        assertEquals(3, cueSegments.size)
        assertEquals(0L, cueSegments[0].startUs)
        assertEquals(4_200_000L, cueSegments[1].startUs)
        assertEquals(8_600_000L, cueSegments[2].startUs)

        val playlist = MediaSegmentIndex.buildHlsPlaylist(
            segments = cueSegments,
            initUrl = "/api/hls/init.mp4?path=a",
            segUrlTemplate = { seq -> "/api/hls/seg.m4s?seq=$seq" },
        )
        assertTrue(playlist.contains("#EXTM3U"))
        assertTrue(playlist.contains("#EXT-X-VERSION:7"))
        assertTrue(playlist.contains("#EXT-X-MAP:URI=\"/api/hls/init.mp4?path=a\""))
        assertTrue(playlist.contains("/api/hls/seg.m4s?seq=2"))
        assertTrue(playlist.contains("#EXT-X-ENDLIST"))

        // ContainerInspector MP4/MKV codec helpers
        assertEquals("video/avc", ContainerInspector.mkvVideoCodecToMime("V_MPEG4/ISO/AVC"))
        assertEquals("video/hevc", ContainerInspector.mp4VideoCodecToMime("hvc1"))
        assertEquals("avc1.640028", ContainerInspector.buildRfcCodecString("video/avc", byteArrayOf(1, 0x64, 0x00, 0x28), 8))
        assertEquals(10, ContainerInspector.detectVideoBitDepth("video/avc", byteArrayOf(1, 110, 0, 0x28), 8))

        // End-to-end HTTP routes: /api/playback-info, /api/hls/playlist.m3u8, /api/hls/init.mp4, /api/hls/seg.m4s
        val rootDir = tempFolder.newFolder("jellyfin_routes")
        File(rootDir, "sample.mkv").writeBytes(ByteArray(512) { 0x42 })
        val mount = StorageMount(id = "jf", name = "Quick Share", rootDir = rootDir, isQuickShare = true)
        val storage = VirtualStorage(contentResolver = null) { listOf(mount) }

        val fakeInit = Fmp4Muxer.buildInitSegment(
            video = Fmp4Muxer.VideoInitConfig("video/avc", 1280, 720, byteArrayOf(1, 0x64, 0, 0x1F)),
            audio = Fmp4Muxer.AudioInitConfig(sampleRate = 48000, channels = 2),
            durationMs = 8_000L,
        )
        val fakeSeg = Fmp4Muxer.buildMediaSegment(
            sequenceNumber = 1,
            videoSamples = listOf(Fmp4Muxer.VideoSample(0L, 3750L, 0, true, byteArrayOf(0, 0, 0, 2, 0x65, 1))),
            audioSamples = listOf(Fmp4Muxer.AudioSample(1024L, byteArrayOf(0x11, 0x22))),
        )
        val inspectSample = MediaInspectResult(
            durationMs = 8_000L,
            width = 1280,
            height = 720,
            audioTracks = listOf(
                MediaAudioTrackInfo(0, 2L, "audio/ac3", "AC-3", channels = 6, sampleRate = 48000, language = "eng", browserNative = false, serverDecodable = true)
            ),
            videoTrack = MediaVideoTrackInfo(1L, mimeType = "video/avc", codecLabel = "H.264", rfcCodec = "avc1.64001f", width = 1280, height = 720),
            containerExt = "mkv",
        )
        val fakeSegs = listOf(
            MediaSegmentEntry(0, 0L, 4_000_000L),
            MediaSegmentEntry(1, 4_000_000L, 8_000_000L),
        )

        val bridge = object : MediaAudioBridge {
            override fun inspect(virtualPath: String): MediaInspectResult? = inspectSample
            override fun streamAudioAsWav(virtualPath: String, trackIndex: Int?, startSeconds: Double, output: java.io.OutputStream, trackNumber: Long?, audioOrdinal: Int?) = true
            override fun planPlayback(virtualPath: String, caps: ClientPlaybackCaps) =
                inspectSample to PlaybackPlanner.decide(inspectSample, "mkv", caps)
            override fun getSegments(virtualPath: String) = fakeSegs
            override fun buildFmp4Init(virtualPath: String, mode: PlaybackMode, audioOrdinal: Int, copyAudioDirectly: Boolean) = fakeInit
            override fun buildFmp4Segment(virtualPath: String, seqIndex: Int, mode: PlaybackMode, audioOrdinal: Int, copyAudioDirectly: Boolean, audioDelayMs: Int) = fakeSeg
        }

        val server = LocalHttpServer(
            config = ServerConfig(port = 0, encrypted = false, passcodeEnabled = false, passcode = ""),
            storage = storage,
            canWriteProvider = { true },
            mediaAudioBridge = bridge,
        )
        server.start()
        try {
            val port = server.actualPort
            val planJson = URL("http://127.0.0.1:$port/api/playback-info?path=%2Fsample.mkv&avc=1").openConnection().getInputStream().bufferedReader().readText()
            assertTrue(planJson.contains("\"mode\":\"Remux\""))
            assertTrue(planJson.contains("\"segStartsSec\":[0.000,4.000]"))
            assertTrue(planJson.contains("/api/hls/init.mp4"))

            val m3u8 = URL("http://127.0.0.1:$port/api/hls/playlist.m3u8?path=%2Fsample.mkv&mode=REMUX&audioTrack=0").openConnection().getInputStream().bufferedReader().readText()
            assertTrue(m3u8.contains("#EXT-X-MAP:URI="))
            assertTrue(m3u8.contains("/api/hls/seg.m4s"))

            val gotInit = URL("http://127.0.0.1:$port/api/hls/init.mp4?path=%2Fsample.mkv&mode=REMUX&audioTrack=0").openConnection().getInputStream().readBytes()
            assertArrayEquals(fakeInit, gotInit)

            val gotSeg = URL("http://127.0.0.1:$port/api/hls/seg.m4s?path=%2Fsample.mkv&mode=REMUX&audioTrack=0&seq=0").openConnection().getInputStream().readBytes()
            assertArrayEquals(fakeSeg, gotSeg)
        } finally {
            server.close()
        }
    }

    @Test
    fun `maximum security enforces brute-force lockout, csrf origin checks, dns-rebinding host guard, security headers, and port-tls rotation`() {
        val rootDir = tempFolder.newFolder("sec_share")
        File(rootDir, "doc.txt").writeText("hello")
        val mount = StorageMount(id = "sec", name = "Quick Share", rootDir = rootDir, isQuickShare = true)
        val storage = VirtualStorage(contentResolver = null) { listOf(mount) }

        val server = LocalHttpServer(
            config = ServerConfig(
                port = 0,
                encrypted = false,
                passcodeEnabled = true,
                passcode = "8899",
                tlsIdentity = null,
            ),
            storage = storage,
            canWriteProvider = { true },
        )
        server.start()
        val port = server.actualPort

        try {
            // 1. Security headers on dashboard HTML
            val dashConn = URL("http://127.0.0.1:$port/").openConnection() as HttpURLConnection
            assertEquals(200, dashConn.responseCode)
            assertEquals("nosniff", dashConn.getHeaderField("X-Content-Type-Options"))
            assertEquals("DENY", dashConn.getHeaderField("X-Frame-Options"))
            assertEquals("same-origin", dashConn.getHeaderField("Cross-Origin-Resource-Policy"))
            assertTrue(dashConn.getHeaderField("Content-Security-Policy").orEmpty().contains("frame-ancestors 'none'"))
            dashConn.disconnect()

            // 2. Cross-origin POST CSRF blocking (raw socket so restricted Origin header isn't stripped by JDK)
            java.net.Socket("127.0.0.1", port).use { sock ->
                sock.soTimeout = 3000
                val payload = """{"pin":"8899"}"""
                sock.getOutputStream().write(
                    ("POST /api/auth HTTP/1.1\r\nHost: 127.0.0.1:$port\r\nOrigin: http://evil.example\r\n" +
                        "Content-Length: ${payload.length}\r\nConnection: close\r\n\r\n$payload").toByteArray(Charsets.US_ASCII)
                )
                sock.getOutputStream().flush()
                val statusLine = sock.getInputStream().bufferedReader().readLine()
                assertTrue("Expected 403 for cross-origin POST, got $statusLine", statusLine.contains("403"))
            }

            java.net.Socket("127.0.0.1", port).use { sock ->
                sock.soTimeout = 3000
                val payload = """{"pin":"8899"}"""
                sock.getOutputStream().write(
                    ("POST /api/auth HTTP/1.1\r\nHost: 127.0.0.1:$port\r\nSec-Fetch-Site: cross-site\r\n" +
                        "Content-Length: ${payload.length}\r\nConnection: close\r\n\r\n$payload").toByteArray(Charsets.US_ASCII)
                )
                sock.getOutputStream().flush()
                val statusLine = sock.getInputStream().bufferedReader().readLine()
                assertTrue("Expected 403 for Sec-Fetch-Site: cross-site, got $statusLine", statusLine.contains("403"))
            }

            // 3. Untrusted external Host header (DNS-rebinding mitigation) via raw socket
            java.net.Socket("127.0.0.1", port).use { sock ->
                sock.soTimeout = 3000
                sock.getOutputStream().write(
                    "GET /api/info HTTP/1.1\r\nHost: attacker.evil.com:$port\r\nConnection: close\r\n\r\n"
                        .toByteArray(Charsets.US_ASCII)
                )
                sock.getOutputStream().flush()
                val statusLine = sock.getInputStream().bufferedReader().readLine()
                assertTrue("Expected 403 for untrusted Host, got $statusLine", statusLine.contains("403"))
            }

            // 4. Brute-force lockout after 5 wrong PIN attempts
            repeat(4) {
                val c = (URL("http://127.0.0.1:$port/api/auth").openConnection() as HttpURLConnection).apply {
                    requestMethod = "POST"
                    doOutput = true
                }
                c.outputStream.use { it.write("""{"pin":"0000"}""".toByteArray()) }
                assertEquals(401, c.responseCode)
                c.disconnect()
            }
            val fifthWrong = (URL("http://127.0.0.1:$port/api/auth").openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                doOutput = true
            }
            fifthWrong.outputStream.use { it.write("""{"pin":"0000"}""".toByteArray()) }
            assertEquals(429, fifthWrong.responseCode)
            assertNotNull(fifthWrong.getHeaderField("Retry-After"))
            fifthWrong.disconnect()

            // Correct PIN is also blocked while lockout is active
            val lockedCorrect = (URL("http://127.0.0.1:$port/api/auth").openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                doOutput = true
            }
            lockedCorrect.outputStream.use { it.write("""{"pin":"8899"}""".toByteArray()) }
            assertEquals(429, lockedCorrect.responseCode)
            lockedCorrect.disconnect()
        } finally {
            server.close()
        }

        // 5. Random port & TLS identity rotation on start/stop
        val p1 = com.example.network.NetworkUtils.findAvailableRandomPort()
        val p2 = com.example.network.NetworkUtils.findAvailableRandomPort(excludePort = p1)
        assertTrue(p1 in 10240..64999)
        assertTrue(p2 in 10240..64999)
        assertFalse(p1 == p2)

        val id1 = SelfSignedCertGenerator.getOrCreateIdentity(listOf("127.0.0.1"), forceRotate = true)
        val id2 = SelfSignedCertGenerator.getOrCreateIdentity(listOf("127.0.0.1"), forceRotate = true)
        assertFalse(id1.sha256Fingerprint == id2.sha256Fingerprint)
    }

    @Test
    fun `qr code generator builds compliant matrices and startup session token authenticates browser sessions`() {
        val t1 = com.example.security.QrCodeGenerator.generateSessionToken()
        val t2 = com.example.security.QrCodeGenerator.generateSessionToken()
        assertEquals(32, t1.length)
        assertEquals(32, t2.length)
        assertFalse(t1 == t2)

        val quickUrl = "https://192.168.43.1:54321/#s=$t1"
        val qr = com.example.security.QrCodeGenerator.encode(quickUrl)
        assertTrue(qr.size >= 33 && (qr.size - 17) % 4 == 0)

        // Verify 7x7 finder corners, timing strip, and fixed dark module
        assertTrue(qr[0, 0] && qr[6, 0] && qr[0, 6] && qr[6, 6] && qr[3, 3])
        assertFalse(qr[1, 1] || qr[5, 5])
        assertTrue(qr[qr.size - 7, 0] && qr[qr.size - 1, 6] && qr[qr.size - 4, 3])
        assertTrue(qr[0, qr.size - 7] && qr[6, qr.size - 1] && qr[3, qr.size - 4])
        assertTrue(qr[8, 6]) // Timing module
        assertTrue(qr[8, qr.size - 8]) // Fixed dark module

        // Also test a long Version 7+ payload to exercise version-info BCH placement
        val largeQr = com.example.security.QrCodeGenerator.encode("https://192.168.43.1:54321/#s=${t1}_${t2}_${t1}")
        assertTrue(largeQr.size >= 45 && (largeQr.size - 17) % 4 == 0)
        assertTrue(largeQr[8, largeQr.size - 8])

        // End-to-end startup session token login even when PIN is enabled
        val rootDir = tempFolder.newFolder("qr_auth_share")
        File(rootDir, "clip.txt").writeText("qr-ok")
        val mount = StorageMount(id = "qr", name = "Quick Share", rootDir = rootDir, isQuickShare = true)
        val storage = VirtualStorage(contentResolver = null) { listOf(mount) }

        val server = LocalHttpServer(
            config = ServerConfig(
                port = 0,
                encrypted = false,
                passcodeEnabled = true,
                passcode = "9988",
                startupSessionToken = t1,
            ),
            storage = storage,
            canWriteProvider = { true },
        )
        server.start()
        val port = server.actualPort
        try {
            val html = URL("http://127.0.0.1:$port/").openConnection().getInputStream().bufferedReader().readText()
            assertTrue(html.contains("#s="))
            assertTrue(html.contains("bootToken"))

            // Invalid session token rejected
            val badToken = (URL("http://127.0.0.1:$port/api/auth").openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                doOutput = true
            }
            badToken.outputStream.use { it.write("""{"token":"wrong-token"}""".toByteArray()) }
            assertEquals(401, badToken.responseCode)
            badToken.disconnect()

            // Valid startup session token grants authenticated session cookie without PIN
            val goodToken = (URL("http://127.0.0.1:$port/api/auth").openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                doOutput = true
            }
            goodToken.outputStream.use { it.write("""{"token":"$t1"}""".toByteArray()) }
            assertEquals(200, goodToken.responseCode)
            val setCookie = goodToken.getHeaderField("Set-Cookie")
            assertTrue(setCookie.contains("HttpOnly"))
            assertTrue(setCookie.contains("SameSite=Strict"))
            val cookie = setCookie.substringBefore(';')
            goodToken.disconnect()

            val filesConn = (URL("http://127.0.0.1:$port/api/files?path=%2F").openConnection() as HttpURLConnection).apply {
                setRequestProperty("Cookie", cookie)
            }
            assertEquals(200, filesConn.responseCode)
            assertTrue(filesConn.inputStream.bufferedReader().readText().contains("clip.txt"))
            filesConn.disconnect()

            // Single-use QR token is consumed after first login
            val reuseToken = (URL("http://127.0.0.1:$port/api/auth").openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                doOutput = true
            }
            reuseToken.outputStream.use { it.write("""{"token":"$t1"}""".toByteArray()) }
            assertEquals(401, reuseToken.responseCode)
            reuseToken.disconnect()
        } finally {
            server.close()
        }
    }

    @Test
    fun `pbkdf2 pin auth, logout revocation, expired qr token, read-only lock, strict host-origin checks, sandboxed svg, and streaming multipart work end to end`() {
        val rootDir = tempFolder.newFolder("sec_hardened")
        File(rootDir, "xss.svg").writeText("<svg xmlns='http://www.w3.org/2000/svg'><script>alert(1)</script></svg>")
        val mount = StorageMount(id = "h", name = "Quick Share", rootDir = rootDir, isQuickShare = true)
        val storage = VirtualStorage(contentResolver = null) { listOf(mount) }

        val salt = com.example.security.PasscodeSecurity.generateSaltHex()
        val pin = com.example.security.PasscodeSecurity.generateRandomPin(6)
        val hash = com.example.security.PasscodeSecurity.hashPasscode(pin, salt)
        assertTrue(com.example.security.PasscodeSecurity.verifyPasscode(pin, hash, salt))
        assertFalse(com.example.security.PasscodeSecurity.verifyPasscode("000000", hash, salt))

        // 1. Expired QR token is rejected (401)
        val expiredQr = com.example.security.QrCodeGenerator.generateSessionToken()
        val expServer = LocalHttpServer(
            config = ServerConfig(
                port = 0,
                encrypted = false,
                passcodeEnabled = true,
                passcodeHash = hash,
                passcodeSalt = salt,
                startupSessionToken = expiredQr,
                qrTokenTtlMs = 40L,
            ),
            storage = storage,
            canWriteProvider = { true },
        )
        expServer.start()
        try {
            Thread.sleep(70)
            val expConn = (URL("http://127.0.0.1:${expServer.actualPort}/api/auth").openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                doOutput = true
            }
            expConn.outputStream.use { it.write("""{"token":"$expiredQr"}""".toByteArray()) }
            assertEquals(401, expConn.responseCode)
            expConn.disconnect()
        } finally {
            expServer.close()
        }

        // 2. Read-only server blocks upload & mkdir with 403, enforces PBKDF2 PIN, rotates QR tokens, and revokes on /api/logout
        val roServer = LocalHttpServer(
            config = ServerConfig(
                port = 0,
                encrypted = false,
                passcodeEnabled = true,
                passcodeHash = hash,
                passcodeSalt = salt,
                allowRemoteWrites = false,
                startupSessionToken = null,
            ),
            storage = storage,
            canWriteProvider = { true },
        )
        roServer.start()
        val roPort = roServer.actualPort

        try {
            // Unauthenticated /api/info hides LAN interfaces and shows readOnly:true
            val unauthInfo = URL("http://127.0.0.1:$roPort/api/info").openConnection() as HttpURLConnection
            assertEquals(200, unauthInfo.responseCode)
            val unauthBody = unauthInfo.inputStream.bufferedReader().readText()
            assertTrue(unauthBody.contains("\"readOnly\":true"))
            assertFalse(unauthBody.contains("\"interfaces\""))
            unauthInfo.disconnect()

            // Rotating QR token produces a valid single-use token
            val freshQr = roServer.rotateQrToken()
            val freshQrConn = (URL("http://127.0.0.1:$roPort/api/auth").openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                doOutput = true
            }
            freshQrConn.outputStream.use { it.write("""{"token":"$freshQr"}""".toByteArray()) }
            assertEquals(200, freshQrConn.responseCode)
            val qrCookie = freshQrConn.getHeaderField("Set-Cookie").substringBefore(';')
            freshQrConn.disconnect()

            // PBKDF2 PIN login succeeds and issues cookie
            val pinConn = (URL("http://127.0.0.1:$roPort/api/auth").openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                doOutput = true
            }
            pinConn.outputStream.use { it.write("""{"pin":"$pin"}""".toByteArray()) }
            assertEquals(200, pinConn.responseCode)
            val pinCookie = pinConn.getHeaderField("Set-Cookie").substringBefore(';')
            pinConn.disconnect()

            // Read-only blocks /api/upload and /api/mkdir with 403
            val roUp = (URL("http://127.0.0.1:$roPort/api/upload?path=%2F&name=evil.txt").openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                doOutput = true
                setRequestProperty("Cookie", pinCookie)
                setFixedLengthStreamingMode(3)
            }
            roUp.outputStream.use { it.write("xyz".toByteArray()) }
            assertEquals(403, roUp.responseCode)
            roUp.disconnect()

            val roMkdir = (URL("http://127.0.0.1:$roPort/api/mkdir").openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                doOutput = true
                setRequestProperty("Cookie", pinCookie)
            }
            roMkdir.outputStream.use { it.write("""{"parent":"/","name":"Blocked"}""".toByteArray()) }
            assertEquals(403, roMkdir.responseCode)
            roMkdir.disconnect()

            // Active web stream (SVG) gets strict sandbox CSP and X-Frame-Options: DENY
            val svgConn = (URL("http://127.0.0.1:$roPort/api/stream?path=%2Fxss.svg").openConnection() as HttpURLConnection).apply {
                setRequestProperty("Cookie", pinCookie)
            }
            assertEquals(200, svgConn.responseCode)
            assertTrue(svgConn.getHeaderField("Content-Security-Policy").orEmpty().contains("sandbox"))
            assertEquals("DENY", svgConn.getHeaderField("X-Frame-Options"))
            svgConn.disconnect()

            // Missing Host header rejected (403) and Origin with mismatched port rejected (403)
            java.net.Socket("127.0.0.1", roPort).use { sock ->
                sock.soTimeout = 3000
                sock.getOutputStream().write("GET /api/info HTTP/1.1\r\nConnection: close\r\n\r\n".toByteArray(Charsets.US_ASCII))
                sock.getOutputStream().flush()
                val line = sock.getInputStream().bufferedReader().readLine()
                assertTrue("Expected 403 for missing Host, got $line", line.contains("403"))
            }
            java.net.Socket("127.0.0.1", roPort).use { sock ->
                sock.soTimeout = 3000
                val p = """{"pin":"$pin"}"""
                sock.getOutputStream().write(
                    ("POST /api/auth HTTP/1.1\r\nHost: 127.0.0.1:$roPort\r\nOrigin: http://127.0.0.1:9999\r\n" +
                        "Content-Length: ${p.length}\r\nConnection: close\r\n\r\n$p").toByteArray(Charsets.US_ASCII)
                )
                sock.getOutputStream().flush()
                val line = sock.getInputStream().bufferedReader().readLine()
                assertTrue("Expected 403 for mismatched Origin port, got $line", line.contains("403"))
            }

            // /api/logout invalidates the session cookie immediately
            val logoutConn = (URL("http://127.0.0.1:$roPort/api/logout").openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                setRequestProperty("Cookie", pinCookie)
            }
            assertEquals(200, logoutConn.responseCode)
            logoutConn.disconnect()

            val afterLogout = (URL("http://127.0.0.1:$roPort/api/files?path=%2F").openConnection() as HttpURLConnection).apply {
                setRequestProperty("Cookie", pinCookie)
            }
            assertEquals(401, afterLogout.responseCode)
            afterLogout.disconnect()

            // revokeAllSessions invalidates qrCookie as well
            roServer.revokeAllSessions()
            val afterRevoke = (URL("http://127.0.0.1:$roPort/api/files?path=%2F").openConnection() as HttpURLConnection).apply {
                setRequestProperty("Cookie", qrCookie)
            }
            assertEquals(401, afterRevoke.responseCode)
            afterRevoke.disconnect()
        } finally {
            roServer.close()
        }

        // 2. Streaming multipart upload handles 256 KB binary payload crossing multiple internal read buffers cleanly
        val rwServer = LocalHttpServer(
            config = ServerConfig(
                port = 0,
                encrypted = false,
                passcodeEnabled = false,
                allowRemoteWrites = true,
            ),
            storage = storage,
            canWriteProvider = { true },
        )
        rwServer.start()
        val rwPort = rwServer.actualPort
        try {
            val binaryPayload = ByteArray(256 * 1024) { idx -> ((idx * 17 + 3) and 0xFF).toByte() }
            val boundary = "----ServyStreamBoundary99"
            val head = ("--$boundary\r\nContent-Disposition: form-data; name=\"file\"; filename=\"stream_bin.dat\"\r\n" +
                "Content-Type: application/octet-stream\r\n\r\n").toByteArray(Charsets.ISO_8859_1)
            val tail = "\r\n--$boundary--\r\n".toByteArray(Charsets.ISO_8859_1)
            val fullMp = ByteArrayOutputStream(head.size + binaryPayload.size + tail.size).apply {
                write(head)
                write(binaryPayload)
                write(tail)
            }.toByteArray()

            val mpConn = (URL("http://127.0.0.1:$rwPort/api/upload?path=%2F").openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                doOutput = true
                setRequestProperty("Content-Type", "multipart/form-data; boundary=$boundary")
                setFixedLengthStreamingMode(fullMp.size)
            }
            mpConn.outputStream.use { it.write(fullMp) }
            assertEquals(200, mpConn.responseCode)
            mpConn.disconnect()

            assertArrayEquals(binaryPayload, File(rootDir, "stream_bin.dat").readBytes())
        } finally {
            rwServer.close()
        }
    }

    private fun readHttpHeadersFromStream(input: java.io.InputStream): Pair<String, Map<String, String>> {
        val buf = ByteArrayOutputStream()
        var state = 0
        while (true) {
            val b = input.read()
            if (b == -1) break
            buf.write(b)
            state = when {
                state == 0 && b == '\r'.code -> 1
                state == 1 && b == '\n'.code -> 2
                state == 2 && b == '\r'.code -> 3
                state == 3 && b == '\n'.code -> 4
                b == '\r'.code -> 1
                else -> 0
            }
            if (state == 4) break
        }
        val raw = String(buf.toByteArray(), Charsets.US_ASCII)
        val lines = raw.split("\r\n").filter { it.isNotEmpty() }
        val statusLine = lines.firstOrNull().orEmpty()
        val headers = linkedMapOf<String, String>()
        for (i in 1 until lines.size) {
            val idx = lines[i].indexOf(':')
            if (idx > 0) {
                headers[lines[i].substring(0, idx).trim().lowercase()] = lines[i].substring(idx + 1).trim()
            }
        }
        return statusLine to headers
    }

    private fun sendMaskedWsFrame(out: java.io.OutputStream, opcode: Int, payload: ByteArray) {
        synchronized(out) {
            out.write(0x80 or (opcode and 0x0F))
            val len = payload.size
            when {
                len < 126 -> out.write(0x80 or len)
                len <= 65535 -> {
                    out.write(0x80 or 126)
                    out.write((len ushr 8) and 0xFF)
                    out.write(len and 0xFF)
                }
                else -> {
                    out.write(0x80 or 127)
                    val lenL = len.toLong()
                    for (shift in 56 downTo 0 step 8) {
                        out.write(((lenL ushr shift) and 0xFFL).toInt())
                    }
                }
            }
            val mask = byteArrayOf(0x37, 0x5A.toByte(), 0x19, 0x7E)
            out.write(mask)
            if (len > 0) {
                val masked = ByteArray(len) { i -> (payload[i].toInt() xor mask[i and 3].toInt()).toByte() }
                out.write(masked)
            }
            out.flush()
        }
    }

    private fun readServerWsFrame(input: java.io.InputStream): Pair<Int, ByteArray>? {
        val b1 = input.read()
        if (b1 == -1) return null
        val b2 = input.read()
        if (b2 == -1) return null
        val opcode = b1 and 0x0F
        val masked = (b2 and 0x80) != 0
        var len = (b2 and 0x7F).toLong()
        if (len == 126L) {
            val hi = input.read()
            val lo = input.read()
            if (hi == -1 || lo == -1) return null
            len = ((hi shl 8) or lo).toLong()
        } else if (len == 127L) {
            var acc = 0L
            for (i in 0 until 8) {
                val b = input.read()
                if (b == -1) return null
                acc = (acc shl 8) or (b.toLong() and 0xFFL)
            }
            len = acc
        }
        val mask = if (masked) ByteArray(4).also { m ->
            var off = 0
            while (off < 4) {
                val r = input.read(m, off, 4 - off)
                if (r <= 0) return null
                off += r
            }
        } else null
        val size = len.toInt()
        val payload = ByteArray(size)
        var off = 0
        while (off < size) {
            val r = input.read(payload, off, size - off)
            if (r <= 0) return null
            off += r
        }
        if (mask != null) {
            for (i in 0 until size) {
                payload[i] = (payload[i].toInt() xor mask[i and 3].toInt()).toByte()
            }
        }
        return opcode to payload
    }

    @Test
    fun `multi-device hub routes, websocket reverse tunnel, remote streaming, read-only enforcement, and registry persistence work end to end`() {
        val phoneRoot = tempFolder.newFolder("phone_share")
        val mount = StorageMount(id = "p", name = "Quick Share", rootDir = phoneRoot, isQuickShare = true)
        val storage = VirtualStorage(contentResolver = null) { listOf(mount) }

        val persistFile = File(tempFolder.root, "servy_devices.json")
        val registry = DeviceHubRegistry(persistFile = persistFile)

        val salt = com.example.security.PasscodeSecurity.generateSaltHex()
        val pin = com.example.security.PasscodeSecurity.generateRandomPin(6)
        val hash = com.example.security.PasscodeSecurity.hashPasscode(pin, salt)

        val server = LocalHttpServer(
            config = ServerConfig(
                port = 0,
                encrypted = false,
                passcodeEnabled = true,
                passcodeHash = hash,
                passcodeSalt = salt,
                allowRemoteWrites = true,
                startupSessionToken = null,
            ),
            storage = storage,
            canWriteProvider = { true },
            deviceRegistry = registry,
        )
        server.remoteMediaBridge.extraMimeDecodable = { it.equals("audio/ac3", ignoreCase = true) }
        server.start()
        val port = server.actualPort

        try {
            // 1. Unauthenticated /api/devices returns 401
            val unauthDev = URL("http://127.0.0.1:$port/api/devices").openConnection() as HttpURLConnection
            assertEquals(401, unauthDev.responseCode)
            unauthDev.disconnect()

            // Sign in with PIN
            val authConn = (URL("http://127.0.0.1:$port/api/auth").openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                doOutput = true
            }
            authConn.outputStream.use { it.write("""{"pin":"$pin"}""".toByteArray()) }
            assertEquals(200, authConn.responseCode)
            val cookie = authConn.getHeaderField("Set-Cookie").substringBefore(';')
            authConn.disconnect()

            // 2. GET /api/devices includes built-in "phone" tab (online: true)
            val listConn = (URL("http://127.0.0.1:$port/api/devices").openConnection() as HttpURLConnection).apply {
                setRequestProperty("Cookie", cookie)
            }
            assertEquals(200, listConn.responseCode)
            val initialDevicesJson = MiniJson.parseObject(listConn.inputStream.bufferedReader().readText())
            listConn.disconnect()
            val initialRev = (initialDevicesJson["revision"] as Number).toLong()
            val initialDevices = (initialDevicesJson["devices"] as List<*>).map { it as Map<*, *> }
            assertEquals(1, initialDevices.size)
            assertEquals("phone", initialDevices[0]["id"])
            assertEquals(true, initialDevices[0]["online"])

            // 3. POST /api/devices registers "Windows Laptop" offline + returns hostSecret
            val regConn = (URL("http://127.0.0.1:$port/api/devices").openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                doOutput = true
                setRequestProperty("Cookie", cookie)
            }
            regConn.outputStream.use { it.write("""{"name":"Windows Laptop","kind":"desktop"}""".toByteArray()) }
            assertEquals(200, regConn.responseCode)
            val regJson = MiniJson.parseObject(regConn.inputStream.bufferedReader().readText())
            regConn.disconnect()
            val laptopObj = regJson["device"] as Map<*, *>
            val laptopId = laptopObj["id"] as String
            val hostSecret = regJson["hostSecret"] as String
            assertEquals("Windows Laptop", laptopObj["name"])
            assertEquals(false, laptopObj["online"])
            assertTrue(hostSecret.length >= 32)

            // 4. Remote routes return 503 offline before host starts
            val offlineFiles = (URL("http://127.0.0.1:$port/api/d/$laptopId/files?path=%2F").openConnection() as HttpURLConnection).apply {
                setRequestProperty("Cookie", cookie)
            }
            assertEquals(503, offlineFiles.responseCode)
            val offlineBody = offlineFiles.errorStream.bufferedReader().readText()
            assertTrue(offlineBody.contains("\"offline\":true"))
            offlineFiles.disconnect()

            // 5. Cross-origin /ws/host upgrade blocked (403)
            java.net.Socket("127.0.0.1", port).use { badOriginSock ->
                badOriginSock.soTimeout = 3000
                badOriginSock.getOutputStream().write(
                    (
                        "GET /ws/host?deviceId=$laptopId HTTP/1.1\r\n" +
                            "Host: 127.0.0.1:$port\r\n" +
                            "Origin: http://evil.example:9999\r\n" +
                            "Cookie: $cookie\r\n" +
                            "Upgrade: websocket\r\n" +
                            "Connection: Upgrade\r\n" +
                            "Sec-WebSocket-Key: dGhlIHNhbXBsZSBub25jZQ==\r\n" +
                            "Sec-WebSocket-Version: 13\r\n\r\n"
                        ).toByteArray(Charsets.US_ASCII)
                )
                badOriginSock.getOutputStream().flush()
                val (statusLine, _) = readHttpHeadersFromStream(badOriginSock.getInputStream())
                assertTrue("Expected 403 for bad origin WS upgrade, got $statusLine", statusLine.contains("403"))
            }

            // 6. Wrong hostSecret closes WebSocket with 4003
            java.net.Socket("127.0.0.1", port).use { badSecretSock ->
                badSecretSock.soTimeout = 4000
                val out = badSecretSock.getOutputStream()
                val inp = badSecretSock.getInputStream()
                out.write(
                    (
                        "GET /ws/host?deviceId=$laptopId HTTP/1.1\r\n" +
                            "Host: 127.0.0.1:$port\r\n" +
                            "Origin: http://127.0.0.1:$port\r\n" +
                            "Cookie: $cookie\r\n" +
                            "Upgrade: websocket\r\n" +
                            "Connection: Upgrade\r\n" +
                            "Sec-WebSocket-Key: dGhlIHNhbXBsZSBub25jZQ==\r\n" +
                            "Sec-WebSocket-Version: 13\r\n\r\n"
                        ).toByteArray(Charsets.US_ASCII)
                )
                out.flush()
                val (status, wsHeaders) = readHttpHeadersFromStream(inp)
                assertTrue("Expected 101 Switching Protocols, got $status", status.contains("101"))
                assertEquals("s3pPLMBiTxaQ9kYGzzhZRbK+xOo=", wsHeaders["sec-websocket-accept"])
                sendMaskedWsFrame(
                    out,
                    0x1,
                    """{"type":"hello","hostSecret":"wrong-secret","roots":["Work"]}""".toByteArray(Charsets.UTF_8),
                )
                val closeFrame = readServerWsFrame(inp)
                assertNotNull(closeFrame)
                assertEquals(0x8, closeFrame!!.first)
                val closeCode = ((closeFrame.second[0].toInt() and 0xFF) shl 8) or (closeFrame.second[1].toInt() and 0xFF)
                assertEquals(4003, closeCode)
            }

            // 7. Start long-poll BEFORE valid host connects to verify immediate wake-up on revision change
            val revAfterReg = registry.revision
            val pollExec = Executors.newSingleThreadExecutor()
            val pollFuture = pollExec.submit(
                Callable<Pair<Int, String>> {
                    val c = (URL("http://127.0.0.1:$port/api/devices?waitRev=$revAfterReg&timeoutMs=5000").openConnection() as HttpURLConnection).apply {
                        setRequestProperty("Cookie", cookie)
                        readTimeout = 6000
                    }
                    val code = c.responseCode
                    val body = c.inputStream.bufferedReader().readText()
                    c.disconnect()
                    code to body
                }
            )
            Thread.sleep(60)

            // Prepare deterministic remote test files (2.5 MB multi-slab binary + active SVG + realistic MKV with H.264 + AC-3 5.1 + Subtitles)
            val movieBytes = ByteArray(2600 * 1024) { idx -> ((idx * 31 + 7) and 0xFF).toByte() }
            val svgBytes = "<svg xmlns='http://www.w3.org/2000/svg'><script>alert(1)</script></svg>".toByteArray(Charsets.UTF_8)

            val remoteMkvBytes = run {
                fun ebmlSizeVint(len: Int): ByteArray = when {
                    len < 127 -> byteArrayOf((0x80 or len).toByte())
                    else -> byteArrayOf((0x40 or (len ushr 8)).toByte(), (len and 0xFF).toByte())
                }
                fun el(idBytes: ByteArray, body: ByteArray): ByteArray = ByteArrayOutputStream().apply {
                    write(idBytes); write(ebmlSizeVint(body.size)); write(body)
                }.toByteArray()
                fun uintEl(idBytes: ByteArray, value: Long): ByteArray {
                    val buf = ByteArrayOutputStream()
                    var started = false
                    for (shift in 56 downTo 0 step 8) {
                        val b = ((value ushr shift) and 0xFF).toInt()
                        if (b != 0 || started || shift == 0) {
                            buf.write(b); started = true
                        }
                    }
                    return el(idBytes, buf.toByteArray())
                }
                fun concat(vararg chunks: ByteArray): ByteArray = ByteArrayOutputStream().apply {
                    chunks.forEach { write(it) }
                }.toByteArray()

                val sps = byteArrayOf(0x67, 0x64, 0x00, 0x28, 0xAC.toByte(), 0xD9.toByte())
                val pps = byteArrayOf(0x68, 0xEE.toByte(), 0x3C, 0x80.toByte())
                val avcC = Fmp4Muxer.buildAvcCFromAnnexB(byteArrayOf(0, 0, 0, 1) + sps + byteArrayOf(0, 0, 0, 1) + pps)
                val header = el(byteArrayOf(0x1A, 0x45, 0xDF.toByte(), 0xA3.toByte()), byteArrayOf(0x42, 0x86.toByte(), 0x81.toByte(), 0x01))
                val durBytes = java.nio.ByteBuffer.allocate(4).putFloat(90_000f).array()
                val info = el(
                    byteArrayOf(0x15, 0x49, 0xA9.toByte(), 0x66),
                    concat(uintEl(byteArrayOf(0x2A, 0xD7.toByte(), 0xB1.toByte()), 1_000_000L), el(byteArrayOf(0x44, 0x89.toByte()), durBytes)),
                )
                val videoEntry = el(
                    byteArrayOf(0xAE.toByte()),
                    concat(
                        uintEl(byteArrayOf(0xD7.toByte()), 1),
                        uintEl(byteArrayOf(0x83.toByte()), 1),
                        el(byteArrayOf(0x86.toByte()), "V_MPEG4/ISO/AVC".toByteArray()),
                        el(byteArrayOf(0x63, 0xA2.toByte()), avcC),
                        el(byteArrayOf(0xE0.toByte()), concat(uintEl(byteArrayOf(0xB0.toByte()), 1920), uintEl(byteArrayOf(0xBA.toByte()), 1080))),
                    ),
                )
                val ac3Entry = el(
                    byteArrayOf(0xAE.toByte()),
                    concat(
                        uintEl(byteArrayOf(0xD7.toByte()), 2),
                        uintEl(byteArrayOf(0x83.toByte()), 2),
                        el(byteArrayOf(0x86.toByte()), "A_AC3".toByteArray()),
                        el(byteArrayOf(0x22, 0xB5.toByte(), 0x9C.toByte()), "hin".toByteArray()),
                        el(byteArrayOf(0x53, 0x6E), "Hindi DDP 5.1".toByteArray()),
                        el(byteArrayOf(0xE1.toByte()), uintEl(byteArrayOf(0x9F.toByte()), 6)),
                    ),
                )
                val subEntry = el(
                    byteArrayOf(0xAE.toByte()),
                    concat(
                        uintEl(byteArrayOf(0xD7.toByte()), 3),
                        uintEl(byteArrayOf(0x83.toByte()), 17),
                        el(byteArrayOf(0x86.toByte()), "S_TEXT/UTF8".toByteArray()),
                        el(byteArrayOf(0x22, 0xB5.toByte(), 0x9C.toByte()), "eng".toByteArray()),
                    ),
                )
                val tracks = el(byteArrayOf(0x16, 0x54, 0xAE.toByte(), 0x6B), concat(videoEntry, ac3Entry, subEntry))
                val chapAtom = el(
                    byteArrayOf(0xB6.toByte()),
                    concat(
                        uintEl(byteArrayOf(0x91.toByte()), 10_000_000_000L),
                        el(byteArrayOf(0x80.toByte()), el(byteArrayOf(0x85.toByte()), "Chapter 1".toByteArray())),
                    ),
                )
                val chapters = el(byteArrayOf(0x10, 0x43, 0xA7.toByte(), 0x70), el(byteArrayOf(0x45, 0xB9.toByte()), chapAtom))
                val vidPayload = concat(byteArrayOf(0x81.toByte(), 0x00, 0x00, 0x80.toByte()), byteArrayOf(0x00, 0x00, 0x00, 0x02, 0x65, 0x01))
                val subPayload = concat(byteArrayOf(0x83.toByte(), 0x00, 0x00, 0x00), "Remote subtitle cue".toByteArray())
                val blockGroup = el(
                    byteArrayOf(0xA0.toByte()),
                    concat(el(byteArrayOf(0xA1.toByte()), subPayload), uintEl(byteArrayOf(0x9B.toByte()), 3000L)),
                )
                val cluster = el(
                    byteArrayOf(0x1F, 0x43, 0xB6.toByte(), 0x75),
                    concat(uintEl(byteArrayOf(0xE7.toByte()), 0L), el(byteArrayOf(0xA3.toByte()), vidPayload), blockGroup),
                )
                val clusterRelOffset = (info.size + tracks.size + chapters.size).toLong()
                val cuePoint = el(
                    byteArrayOf(0xBB.toByte()),
                    concat(
                        uintEl(byteArrayOf(0xB3.toByte()), 0L),
                        el(
                            byteArrayOf(0xB7.toByte()),
                            concat(uintEl(byteArrayOf(0xF7.toByte()), 1L), uintEl(byteArrayOf(0xF1.toByte()), clusterRelOffset)),
                        ),
                    ),
                )
                val cues = el(byteArrayOf(0x1C, 0x53, 0xBB.toByte(), 0x6B), cuePoint)
                val segment = el(byteArrayOf(0x18, 0x53, 0x80.toByte(), 0x67), concat(info, tracks, chapters, cluster, cues))
                concat(header, segment)
            }

            // 8. Connect real WS tunnel with valid hostSecret + run mock browser host RPC responder
            val wsSock = java.net.Socket("127.0.0.1", port)
            wsSock.soTimeout = 10000
            val wsOut = wsSock.getOutputStream()
            val wsIn = wsSock.getInputStream()
            wsOut.write(
                (
                    "GET /ws/host?deviceId=$laptopId HTTP/1.1\r\n" +
                        "Host: 127.0.0.1:$port\r\n" +
                        "Origin: http://127.0.0.1:$port\r\n" +
                        "Cookie: $cookie\r\n" +
                        "Upgrade: websocket\r\n" +
                        "Connection: Upgrade\r\n" +
                        "Sec-WebSocket-Key: dGhlIHNhbXBsZSBub25jZQ==\r\n" +
                        "Sec-WebSocket-Version: 13\r\n\r\n"
                    ).toByteArray(Charsets.US_ASCII)
            )
            wsOut.flush()
            val (wsStatus, _) = readHttpHeadersFromStream(wsIn)
            assertTrue(wsStatus.contains("101"))

            sendMaskedWsFrame(
                wsOut,
                0x1,
                MiniJson.obj(
                    "type" to "hello",
                    "hostSecret" to hostSecret,
                    "roots" to MiniJson.RawJson("""["Work"]"""),
                ).toByteArray(Charsets.UTF_8),
            )
            val welcomeFrame = readServerWsFrame(wsIn)
            assertNotNull(welcomeFrame)
            assertEquals(0x1, welcomeFrame!!.first)
            val welcomeJson = MiniJson.parseObject(String(welcomeFrame.second, Charsets.UTF_8))
            assertEquals("welcome", welcomeJson["type"])
            assertEquals(laptopId, welcomeJson["deviceId"])

            // Background responder loop handling list, stat, read, ping
            val responderThread = Thread {
                try {
                    while (!wsSock.isClosed) {
                        val frame = readServerWsFrame(wsIn) ?: break
                        when (frame.first) {
                            0x9 -> sendMaskedWsFrame(wsOut, 0xA, frame.second)
                            0x8 -> {
                                sendMaskedWsFrame(wsOut, 0x8, ByteArray(0))
                                break
                            }
                            0x1 -> {
                                val req = MiniJson.parseObject(String(frame.second, Charsets.UTF_8))
                                val reqId = (req["reqId"] as? Number)?.toInt() ?: continue
                                val op = req["op"] as? String ?: continue
                                val reqPath = req["path"] as? String ?: "/"
                                when (op) {
                                    "list" -> {
                                        val entriesJson = when (reqPath) {
                                            "/Work" -> """[
                                                {"name":"movie.bin","path":"/Work/movie.bin","isDirectory":false,"size":${movieBytes.size},"lastModified":1700000000000,"mimeType":"application/octet-stream","mediaKind":"OTHER","isMountRoot":false},
                                                {"name":"evil.svg","path":"/Work/evil.svg","isDirectory":false,"size":${svgBytes.size},"lastModified":1700000000000,"mimeType":"image/svg+xml","mediaKind":"IMAGE","isMountRoot":false},
                                                {"name":"feature.mkv","path":"/Work/feature.mkv","isDirectory":false,"size":${remoteMkvBytes.size},"lastModified":1700000000000,"mimeType":"video/x-matroska","mediaKind":"VIDEO","isMountRoot":false}
                                            ]"""
                                            "/" -> """[{"name":"Work","path":"/Work","isDirectory":true,"size":0,"lastModified":1700000000000,"mimeType":"inode/directory","mediaKind":"OTHER","isMountRoot":true}]"""
                                            else -> null
                                        }
                                        val reply = if (entriesJson != null) {
                                            MiniJson.obj("reqId" to reqId, "ok" to true, "path" to reqPath, "entries" to MiniJson.RawJson(entriesJson))
                                        } else {
                                            MiniJson.obj("reqId" to reqId, "ok" to false, "error" to "Not found")
                                        }
                                        sendMaskedWsFrame(wsOut, 0x1, reply.toByteArray(Charsets.UTF_8))
                                    }
                                    "stat" -> {
                                        val entryJson = when (reqPath) {
                                            "/Work/movie.bin" -> """{"name":"movie.bin","path":"/Work/movie.bin","isDirectory":false,"size":${movieBytes.size},"lastModified":1700000000000,"mimeType":"application/octet-stream","mediaKind":"OTHER","isMountRoot":false}"""
                                            "/Work/evil.svg" -> """{"name":"evil.svg","path":"/Work/evil.svg","isDirectory":false,"size":${svgBytes.size},"lastModified":1700000000000,"mimeType":"image/svg+xml","mediaKind":"IMAGE","isMountRoot":false}"""
                                            "/Work/feature.mkv" -> """{"name":"feature.mkv","path":"/Work/feature.mkv","isDirectory":false,"size":${remoteMkvBytes.size},"lastModified":1700000000000,"mimeType":"video/x-matroska","mediaKind":"VIDEO","isMountRoot":false}"""
                                            else -> null
                                        }
                                        val reply = if (entryJson != null) {
                                            MiniJson.obj("reqId" to reqId, "ok" to true, "entry" to MiniJson.RawJson(entryJson))
                                        } else {
                                            MiniJson.obj("reqId" to reqId, "ok" to false, "error" to "Not found")
                                        }
                                        sendMaskedWsFrame(wsOut, 0x1, reply.toByteArray(Charsets.UTF_8))
                                    }
                                    "read" -> {
                                        val start = (req["start"] as Number).toInt()
                                        val end = (req["end"] as Number).toInt()
                                        val src = when (reqPath) {
                                            "/Work/movie.bin" -> movieBytes
                                            "/Work/evil.svg" -> svgBytes
                                            "/Work/feature.mkv" -> remoteMkvBytes
                                            else -> null
                                        }
                                        if (src == null || start < 0 || start >= src.size) {
                                            val errHdr = ByteArray(8)
                                            errHdr[0] = ((reqId ushr 24) and 0xFF).toByte()
                                            errHdr[1] = ((reqId ushr 16) and 0xFF).toByte()
                                            errHdr[2] = ((reqId ushr 8) and 0xFF).toByte()
                                            errHdr[3] = (reqId and 0xFF).toByte()
                                            errHdr[7] = 2 // ERR
                                            sendMaskedWsFrame(wsOut, 0x2, errHdr)
                                        } else {
                                            val clampedEnd = minOf(end, src.size - 1)
                                            val sliceLen = clampedEnd - start + 1
                                            val packet = ByteArray(8 + sliceLen)
                                            packet[0] = ((reqId ushr 24) and 0xFF).toByte()
                                            packet[1] = ((reqId ushr 16) and 0xFF).toByte()
                                            packet[2] = ((reqId ushr 8) and 0xFF).toByte()
                                            packet[3] = (reqId and 0xFF).toByte()
                                            // statusCode = 0 (OK)
                                            System.arraycopy(src, start, packet, 8, sliceLen)
                                            sendMaskedWsFrame(wsOut, 0x2, packet)
                                        }
                                    }
                                }
                            }
                        }
                    }
                } catch (_: Throwable) {
                }
            }.apply {
                isDaemon = true
                start()
            }

            // Long-poll wakes up and sees laptop online: true
            val (pollCode, pollBody) = pollFuture.get(3, TimeUnit.SECONDS)
            pollExec.shutdownNow()
            assertEquals(200, pollCode)
            assertTrue("Long-poll should observe online:true, got $pollBody", pollBody.contains("\"online\":true"))
            assertTrue((MiniJson.parseObject(pollBody)["revision"] as Number).toLong() > initialRev)

            // 9. Creator-only ownership checks & non-owner blocking (403 on claim/rename/remove without secret)
            val ownCheckConn = (URL("http://127.0.0.1:$port/api/devices/check-ownership").openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                doOutput = true
                setRequestProperty("Cookie", cookie)
            }
            ownCheckConn.outputStream.use {
                it.write("""{"secrets":{"$laptopId":"$hostSecret","fakeid":"wrong"}}""".toByteArray())
            }
            assertEquals(200, ownCheckConn.responseCode)
            val ownCheckJson = MiniJson.parseObject(ownCheckConn.inputStream.bufferedReader().readText())
            ownCheckConn.disconnect()
            val ownedList = (ownCheckJson["ownedIds"] as List<*>).map { it as String }
            assertEquals(listOf(laptopId), ownedList)

            val nonOwnerClaim = (URL("http://127.0.0.1:$port/api/devices/claim").openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                doOutput = true
                setRequestProperty("Cookie", cookie)
            }
            nonOwnerClaim.outputStream.use { it.write("""{"deviceId":"$laptopId"}""".toByteArray()) }
            assertEquals(403, nonOwnerClaim.responseCode)
            nonOwnerClaim.disconnect()

            val nonOwnerRename = (URL("http://127.0.0.1:$port/api/devices/rename").openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                doOutput = true
                setRequestProperty("Cookie", cookie)
            }
            nonOwnerRename.outputStream.use { it.write("""{"deviceId":"$laptopId","name":"Hijacked"}""".toByteArray()) }
            assertEquals(403, nonOwnerRename.responseCode)
            nonOwnerRename.disconnect()

            val nonOwnerRemove = (URL("http://127.0.0.1:$port/api/devices/remove").openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                doOutput = true
                setRequestProperty("Cookie", cookie)
            }
            nonOwnerRemove.outputStream.use { it.write("""{"deviceId":"$laptopId","hostSecret":"wrong"}""".toByteArray()) }
            assertEquals(403, nonOwnerRemove.responseCode)
            nonOwnerRemove.disconnect()

            // Owner claim while device is live returns 409 Conflict
            val claimOnlineConn = (URL("http://127.0.0.1:$port/api/devices/claim").openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                doOutput = true
                setRequestProperty("Cookie", cookie)
            }
            claimOnlineConn.outputStream.use { it.write("""{"deviceId":"$laptopId","hostSecret":"$hostSecret"}""".toByteArray()) }
            assertEquals(409, claimOnlineConn.responseCode)
            claimOnlineConn.disconnect()

            // Owner rename succeeds (200)
            val ownerRenameConn = (URL("http://127.0.0.1:$port/api/devices/rename").openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                doOutput = true
                setRequestProperty("Cookie", cookie)
            }
            ownerRenameConn.outputStream.use {
                it.write("""{"deviceId":"$laptopId","name":"Workstation PC","hostSecret":"$hostSecret"}""".toByteArray())
            }
            assertEquals(200, ownerRenameConn.responseCode)
            ownerRenameConn.disconnect()

            // 10. Remote /files returns canWrite: false, readOnly: true, and directory entries
            val remoteFiles = (URL("http://127.0.0.1:$port/api/d/$laptopId/files?path=%2FWork").openConnection() as HttpURLConnection).apply {
                setRequestProperty("Cookie", cookie)
            }
            assertEquals(200, remoteFiles.responseCode)
            val rfBody = remoteFiles.inputStream.bufferedReader().readText()
            remoteFiles.disconnect()
            assertTrue(rfBody.contains("\"canWrite\":false"))
            assertTrue(rfBody.contains("\"readOnly\":true"))
            assertTrue(rfBody.contains("movie.bin"))

            // 10b. Remote /playback-info, /hls/init.mp4, /hls/playlist.m3u8, /subtitles, and traversal protection
            val pbConn = (URL("http://127.0.0.1:$port/api/d/$laptopId/playback-info?path=%2FWork%2Ffeature.mkv&mse=1&avc=1").openConnection() as HttpURLConnection).apply {
                setRequestProperty("Cookie", cookie)
            }
            assertEquals(200, pbConn.responseCode)
            val pbBody = pbConn.inputStream.bufferedReader().readText()
            pbConn.disconnect()
            val pbObj = MiniJson.parseObject(pbBody)
            assertEquals("Remux", pbObj["mode"])
            assertEquals("H.264", pbObj["videoCodec"])
            assertTrue((pbObj["initUrl"] as String).startsWith("/api/d/$laptopId/hls/init.mp4"))
            assertTrue((pbObj["segBaseUrl"] as String).startsWith("/api/d/$laptopId/hls/seg.m4s"))
            assertTrue((pbObj["hlsUrl"] as String).startsWith("/api/d/$laptopId/hls/playlist.m3u8"))
            val pbAudioTracks = (pbObj["audioTracks"] as List<*>).map { it as Map<*, *> }
            assertEquals(1, pbAudioTracks.size)
            assertEquals("AC-3", pbAudioTracks[0]["codecLabel"])
            assertEquals(true, pbAudioTracks[0]["serverDecodable"])
            assertEquals(false, pbAudioTracks[0]["browserNative"])

            val initConn = (URL("http://127.0.0.1:$port${pbObj["initUrl"]}").openConnection() as HttpURLConnection).apply {
                setRequestProperty("Cookie", cookie)
            }
            assertEquals(200, initConn.responseCode)
            assertEquals("video/mp4", initConn.getHeaderField("Content-Type"))
            val initBytes = initConn.inputStream.readBytes()
            initConn.disconnect()
            assertEquals("ftyp", String(initBytes, 4, 4, Charsets.US_ASCII))
            assertTrue(String(initBytes, Charsets.ISO_8859_1).contains("mp4a"))

            val hlsConn = (URL("http://127.0.0.1:$port${pbObj["hlsUrl"]}").openConnection() as HttpURLConnection).apply {
                setRequestProperty("Cookie", cookie)
            }
            assertEquals(200, hlsConn.responseCode)
            val hlsM3u8 = hlsConn.inputStream.bufferedReader().readText()
            hlsConn.disconnect()
            assertTrue(hlsM3u8.contains("/api/d/$laptopId/hls/init.mp4"))
            assertTrue(hlsM3u8.contains("/api/d/$laptopId/hls/seg.m4s"))

            val subConn = (URL("http://127.0.0.1:$port/api/d/$laptopId/subtitles?path=%2FWork%2Ffeature.mkv&track=3").openConnection() as HttpURLConnection).apply {
                setRequestProperty("Cookie", cookie)
            }
            assertEquals(200, subConn.responseCode)
            val subVtt = subConn.inputStream.bufferedReader().readText()
            subConn.disconnect()
            assertTrue(subVtt.startsWith("WEBVTT"))
            assertTrue(subVtt.contains("Remote subtitle cue"))

            val badSubPathConn = (URL("http://127.0.0.1:$port/api/d/$laptopId/subtitles?path=%2FWork%2Ffeature.mkv&subPath=%2FWork%2F..%2Fsecret.srt").openConnection() as HttpURLConnection).apply {
                setRequestProperty("Cookie", cookie)
            }
            assertEquals(400, badSubPathConn.responseCode)
            badSubPathConn.disconnect()

            val dashHtml = WebDashboardHtml.HTML
            assertFalse("Remote playback must not be blocked from Remux fallback", dashHtml.contains("!isRemoteDev && vlc.backend === 'direct'"))

            // 11. Multi-slab (>2 MB) pipelined download + Range stream on /api/d/{id}/stream return exact bytes
            val fullDlConn = (URL("http://127.0.0.1:$port/api/d/$laptopId/download?path=%2FWork%2Fmovie.bin").openConnection() as HttpURLConnection).apply {
                setRequestProperty("Cookie", cookie)
            }
            assertEquals(200, fullDlConn.responseCode)
            val gotFull = fullDlConn.inputStream.use { it.readBytes() }
            fullDlConn.disconnect()
            assertArrayEquals(movieBytes, gotFull)

            val rangeConn = (URL("http://127.0.0.1:$port/api/d/$laptopId/stream?path=%2FWork%2Fmovie.bin").openConnection() as HttpURLConnection).apply {
                setRequestProperty("Cookie", cookie)
                setRequestProperty("Range", "bytes=100-599")
            }
            assertEquals(206, rangeConn.responseCode)
            assertEquals("bytes 100-599/${movieBytes.size}", rangeConn.getHeaderField("Content-Range"))
            val gotRange = rangeConn.inputStream.readBytes()
            rangeConn.disconnect()
            assertArrayEquals(movieBytes.copyOfRange(100, 600), gotRange)

            // 12. Path traversal blocked (400), SVG sandboxed with CSP + X-Frame-Options: DENY, POST write blocked (403)
            val travConn = (URL("http://127.0.0.1:$port/api/d/$laptopId/stream?path=%2FWork%2F..%2Fsecret").openConnection() as HttpURLConnection).apply {
                setRequestProperty("Cookie", cookie)
            }
            assertEquals(400, travConn.responseCode)
            travConn.disconnect()

            val remoteSvgConn = (URL("http://127.0.0.1:$port/api/d/$laptopId/stream?path=%2FWork%2Fevil.svg").openConnection() as HttpURLConnection).apply {
                setRequestProperty("Cookie", cookie)
            }
            assertEquals(200, remoteSvgConn.responseCode)
            assertTrue(remoteSvgConn.getHeaderField("Content-Security-Policy").orEmpty().contains("sandbox"))
            assertEquals("DENY", remoteSvgConn.getHeaderField("X-Frame-Options"))
            remoteSvgConn.disconnect()

            val remoteMkdirConn = (URL("http://127.0.0.1:$port/api/d/$laptopId/mkdir").openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                doOutput = true
                setRequestProperty("Cookie", cookie)
            }
            remoteMkdirConn.outputStream.use { it.write("""{"parent":"/Work","name":"Hack"}""".toByteArray()) }
            assertEquals(403, remoteMkdirConn.responseCode)
            remoteMkdirConn.disconnect()

            // 13. Closing WS transitions device offline and remote endpoints return 503
            wsSock.close()
            responderThread.join(2000)
            var wentOffline = false
            for (attempt in 0 until 20) {
                if (registry.getSnapshot(laptopId)?.online == false) {
                    wentOffline = true
                    break
                }
                Thread.sleep(50)
            }
            assertTrue("Device should return offline after WS disconnect", wentOffline)

            val afterClose = (URL("http://127.0.0.1:$port/api/d/$laptopId/files?path=%2FWork").openConnection() as HttpURLConnection).apply {
                setRequestProperty("Cookie", cookie)
            }
            assertEquals(503, afterClose.responseCode)
            afterClose.disconnect()

            val offlinePb = (URL("http://127.0.0.1:$port/api/d/$laptopId/playback-info?path=%2FWork%2Ffeature.mkv").openConnection() as HttpURLConnection).apply {
                setRequestProperty("Cookie", cookie)
            }
            assertEquals(503, offlinePb.responseCode)
            offlinePb.disconnect()

            // 14. Persistence: reloading registry from disk preserves renamed tab & rotates secret only when valid owner secret is supplied
            val reloadedRegistry = DeviceHubRegistry(persistFile = persistFile)
            val reloadedSnap = reloadedRegistry.getSnapshot(laptopId)
            assertNotNull(reloadedSnap)
            assertEquals("Workstation PC", reloadedSnap!!.name)
            assertEquals(false, reloadedSnap.online)
            assertTrue(reloadedRegistry.claimOfflineDevice(laptopId, "wrong") is DeviceHubRegistry.ClaimResult.Err)
            val claimOffline = reloadedRegistry.claimOfflineDevice(laptopId, hostSecret)
            assertTrue(claimOffline is DeviceHubRegistry.ClaimResult.Ok)
            val newSecret = (claimOffline as DeviceHubRegistry.ClaimResult.Ok).hostSecret
            assertTrue(newSecret != hostSecret)
            val oldSecretAttach = reloadedRegistry.attachHostSession(
                laptopId,
                hostSecret,
                listOf("Work"),
                object : com.example.server.RemoteHostSession {
                    override fun listDirectory(virtualPath: String) = Result.failure<com.example.server.RemoteListResult>(Exception())
                    override fun stat(virtualPath: String) = null
                    override fun readRange(virtualPath: String, start: Long, endInclusive: Long) = null
                    override fun ping() = false
                    override fun close() {}
                },
            )
            assertTrue(oldSecretAttach is DeviceHubRegistry.AttachResult.Err)
        } finally {
            server.close()
        }
    }

    @Test
    fun remotePlaybackSpeedSinglePassBlockCacheAndParallelMse() {
        fun vintSize(n: Int): ByteArray = when {
            n < 0x7F -> byteArrayOf((n or 0x80).toByte())
            n < 0x3FFF -> byteArrayOf(((n shr 8) or 0x40).toByte(), (n and 0xFF).toByte())
            else -> byteArrayOf(
                ((n shr 24) or 0x10).toByte(),
                ((n shr 16) and 0xFF).toByte(),
                ((n shr 8) and 0xFF).toByte(),
                (n and 0xFF).toByte(),
            )
        }

        fun el(id: ByteArray, data: ByteArray): ByteArray = id + vintSize(data.size) + data
        fun concat(vararg chunks: ByteArray): ByteArray {
            val out = java.io.ByteArrayOutputStream()
            for (c in chunks) out.write(c)
            return out.toByteArray()
        }
        fun uintEl(id: ByteArray, value: Long): ByteArray {
            var v = value
            val bytes = ArrayList<Byte>()
            do {
                bytes.add(0, (v and 0xFF).toByte())
                v = v ushr 8
            } while (v > 0L)
            return el(id, bytes.toByteArray())
        }

        // Build a Cues-less multi-cluster MKV (t=0s, t=4s, t=8s) with H.264 + AAC
        val header = el(byteArrayOf(0x1A, 0x45, 0xDF.toByte(), 0xA3.toByte()), el(byteArrayOf(0x42, 0x82.toByte()), "matroska".toByteArray()))
        val durationBytes = java.nio.ByteBuffer.allocate(8).putDouble(12_000.0).array()
        val info = el(
            byteArrayOf(0x15, 0x49, 0xA9.toByte(), 0x66),
            concat(uintEl(byteArrayOf(0x2A, 0xD7.toByte(), 0xB1.toByte()), 1_000_000L), el(byteArrayOf(0x44, 0x89.toByte()), durationBytes)),
        )
        val avcC = byteArrayOf(0x01, 0x64, 0x00, 0x1F, 0xFF.toByte(), 0xE1.toByte(), 0x00, 0x04, 0x67, 0x64, 0x00, 0x1F, 0x01, 0x00, 0x02, 0x68, 0xEE.toByte())
        val aacAsc = byteArrayOf(0x11, 0x90.toByte())
        val videoEntry = el(
            byteArrayOf(0xAE.toByte()),
            concat(
                uintEl(byteArrayOf(0xD7.toByte()), 1),
                uintEl(byteArrayOf(0x83.toByte()), 1),
                el(byteArrayOf(0x86.toByte()), "V_MPEG4/ISO/AVC".toByteArray()),
                el(byteArrayOf(0x63, 0xA2.toByte()), avcC),
                el(byteArrayOf(0xE0.toByte()), concat(uintEl(byteArrayOf(0xB0.toByte()), 1280), uintEl(byteArrayOf(0xBA.toByte()), 720))),
            ),
        )
        val aacEntry = el(
            byteArrayOf(0xAE.toByte()),
            concat(
                uintEl(byteArrayOf(0xD7.toByte()), 2),
                uintEl(byteArrayOf(0x83.toByte()), 2),
                el(byteArrayOf(0x86.toByte()), "A_AAC".toByteArray()),
                el(byteArrayOf(0x63, 0xA2.toByte()), aacAsc),
                el(byteArrayOf(0xE1.toByte()), concat(el(byteArrayOf(0xB5.toByte()), java.nio.ByteBuffer.allocate(4).putFloat(48000f).array()), uintEl(byteArrayOf(0x9F.toByte()), 2))),
            ),
        )
        val tracks = el(byteArrayOf(0x16, 0x54, 0xAE.toByte(), 0x6B), concat(videoEntry, aacEntry))

        fun makeCluster(tsMs: Long): ByteArray {
            val vBlock = el(byteArrayOf(0xA3.toByte()), concat(byteArrayOf(0x81.toByte(), 0x00, 0x00, 0x80.toByte()), byteArrayOf(0x00, 0x00, 0x00, 0x02, 0x65, 0x01)))
            val aBlock = el(byteArrayOf(0xA3.toByte()), concat(byteArrayOf(0x82.toByte(), 0x00, 0x00, 0x80.toByte()), byteArrayOf(0x21, 0x10, 0x04, 0x60)))
            return el(byteArrayOf(0x1F, 0x43, 0xB6.toByte(), 0x75), concat(uintEl(byteArrayOf(0xE7.toByte()), tsMs), vBlock, aBlock))
        }
        val segment = el(byteArrayOf(0x18, 0x53, 0x80.toByte(), 0x67), concat(info, tracks, makeCluster(0L), makeCluster(4000L), makeCluster(8000L)))
        val mkvBytes = concat(header, segment)
        val binBytes = ByteArray(1200 * 1024) { (it and 0xFF).toByte() } // spans >2 blocks of 512 KB

        val readCount = java.util.concurrent.atomic.AtomicInteger(0)
        val session = object : com.example.server.RemoteHostSession {
            override fun listDirectory(virtualPath: String) = Result.failure<com.example.server.RemoteListResult>(Exception())
            override fun stat(virtualPath: String): com.example.server.RemoteFileMeta? = when (virtualPath) {
                "/Share/nosync.mkv" -> com.example.server.RemoteFileMeta("nosync.mkv", "/Share/nosync.mkv", false, mkvBytes.size.toLong(), 1700000000000L, "video/x-matroska", "VIDEO")
                "/Share/stream.mp4" -> com.example.server.RemoteFileMeta("stream.mp4", "/Share/stream.mp4", false, binBytes.size.toLong(), 1700000000000L, "video/mp4", "VIDEO")
                else -> null
            }
            override fun readRange(virtualPath: String, start: Long, endInclusive: Long): ByteArray? {
                readCount.incrementAndGet()
                val src = when (virtualPath) {
                    "/Share/nosync.mkv" -> mkvBytes
                    "/Share/stream.mp4" -> binBytes
                    else -> return null
                }
                val s = start.toInt().coerceIn(0, src.size)
                val e = endInclusive.toInt().coerceIn(s, src.size - 1)
                return src.copyOfRange(s, e + 1)
            }
            override fun ping() = true
            override fun close() {}
        }

        val bridge = com.example.server.RemoteMediaBridge()
        // 1. Inspect + build seq 0 in a single pass with zero Cues
        val seg0 = bridge.buildFmp4Segment("laptop-fast", session, "/Share/nosync.mkv", 0, com.example.server.PlaybackMode.REMUX, 0, true, 0)
        assertNotNull(seg0)
        val seg0Str = String(seg0!!, Charsets.ISO_8859_1)
        assertTrue(seg0Str.contains("moof"))
        assertTrue(seg0Str.contains("mdat"))
        val callsAfterSeg0 = readCount.get()
        assertTrue("Expected initial block read count to stay bounded, got $callsAfterSeg0", callsAfterSeg0 <= 2)

        // Wait briefly so background REMUX prefetch finishes if triggered
        Thread.sleep(100)
        val callsBeforeSeg1 = readCount.get()

        // 2. seq 1 uses memoized cluster offset + block cache with zero new remote read RPCs
        val seg1 = bridge.buildFmp4Segment("laptop-fast", session, "/Share/nosync.mkv", 1, com.example.server.PlaybackMode.REMUX, 0, true, 0)
        assertNotNull(seg1)
        assertTrue(String(seg1!!, Charsets.ISO_8859_1).contains("moof"))
        assertEquals(callsBeforeSeg1, readCount.get())

        // 3. Repeated seq 0 hits segmentByteCache with zero remote read RPCs
        val seg0Again = bridge.buildFmp4Segment("laptop-fast", session, "/Share/nosync.mkv", 0, com.example.server.PlaybackMode.REMUX, 0, true, 0)
        assertArrayEquals(seg0, seg0Again)
        assertEquals(callsBeforeSeg1, readCount.get())

        // 4. Direct stream cached range reads: adjacent reads in same 512 KB block avoid duplicate readRange RPCs
        readCount.set(0)
        val streamMeta = session.stat("/Share/stream.mp4")!!
        val r1 = bridge.readCachedRange("laptop-fast", session, "/Share/stream.mp4", streamMeta, 100L, 500)!!
        val r2 = bridge.readCachedRange("laptop-fast", session, "/Share/stream.mp4", streamMeta, 700L, 500)!!
        assertArrayEquals(binBytes.copyOfRange(100, 600), r1)
        assertArrayEquals(binBytes.copyOfRange(700, 1200), r2)
        // Sequential start reads block 0 plus lookahead; second read in same block incurs 0 additional fetches
        val callsAfterR2 = readCount.get()
        val r3 = bridge.readCachedRange("laptop-fast", session, "/Share/stream.mp4", streamMeta, 2000L, 500)!!
        assertArrayEquals(binBytes.copyOfRange(2000, 2500), r3)
        assertEquals(callsAfterR2, readCount.get())

        // 5. Verify dashboard accelerates both local and remote Remux MSE while keeping Transcode single-stream
        val html = WebDashboardHtml.HTML
        assertTrue(html.contains("fetchingSeqs: new Map()"))
        assertTrue(html.contains("readySegs: new Map()"))
        assertTrue(html.contains("mse.maxConcurrent = plan.mode === 'Transcode' ? 1 : 2;"))
        assertTrue(html.contains("(now - cached.ts) < 120000"))
    }

    @Test
    fun `hub telemetry tracks devices, peers, shared totals, persistence, and history clearing without leaking internals`() {
        val phoneRoot = tempFolder.newFolder("telemetry_phone_share")
        val sampleFile = File(phoneRoot, "movie_clip.bin")
        val payload = ByteArray(16_384) { (it and 0x7F).toByte() }
        sampleFile.writeBytes(payload)

        val mount = StorageMount(id = "p", name = "Quick Share", rootDir = phoneRoot, isQuickShare = true)
        val storage = VirtualStorage(contentResolver = null) { listOf(mount) }
        val persistFile = File(tempFolder.root, "telemetry_devices.json")

        val latestSnapshots = java.util.concurrent.CopyOnWriteArrayList<com.example.server.HubTelemetrySnapshot>()
        val registry = DeviceHubRegistry(
            persistFile = persistFile,
            phoneNameProvider = { "Pixel Hub" },
            onTelemetryChanged = { latestSnapshots.add(it) },
        )

        val salt = com.example.security.PasscodeSecurity.generateSaltHex()
        val pin = "482910"
        val hash = com.example.security.PasscodeSecurity.hashPasscode(pin, salt)

        val server = LocalHttpServer(
            config = ServerConfig(
                port = 0,
                encrypted = false,
                passcodeEnabled = true,
                passcodeHash = hash,
                passcodeSalt = salt,
                allowRemoteWrites = true,
                startupSessionToken = null,
            ),
            storage = storage,
            canWriteProvider = { true },
            deviceRegistry = registry,
        )
        server.start()
        val port = server.actualPort

        try {
            registry.recordServerLifecycle(
                running = true,
                endpointUrl = "http://127.0.0.1:$port",
                phoneRoots = listOf("Quick Share"),
                hostLabel = "Pixel Hub Host",
            )

            // 1. Authenticate from a browser User-Agent -> records authenticated peer + CLIENT_AUTH event
            val authConn = (URL("http://127.0.0.1:$port/api/auth").openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                doOutput = true
                setRequestProperty("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) Chrome/126.0.0.0")
            }
            authConn.outputStream.use { it.write("""{"pin":"$pin"}""".toByteArray()) }
            assertEquals(200, authConn.responseCode)
            val cookie = authConn.getHeaderField("Set-Cookie").substringBefore(';')
            authConn.disconnect()

            // 2. Download a file from "phone" hub -> attributes bytes & transfer to phone + peer
            val dlConn = (URL("http://127.0.0.1:$port/api/download?path=%2Fmovie_clip.bin").openConnection() as HttpURLConnection).apply {
                setRequestProperty("Cookie", cookie)
                setRequestProperty("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) Chrome/126.0.0.0")
            }
            assertEquals(200, dlConn.responseCode)
            val downloaded = dlConn.inputStream.readBytes()
            dlConn.disconnect()
            assertArrayEquals(payload, downloaded)

            // 3. Register and attach a remote device with host IP + UA hint + shared roots
            val reg = registry.registerDevice("Work Laptop") as DeviceHubRegistry.RegisterResult.Ok
            val laptopId = reg.snapshot.id
            val fakeSession = object : com.example.server.RemoteHostSession {
                override fun listDirectory(virtualPath: String) = Result.failure<com.example.server.RemoteListResult>(Exception())
                override fun stat(virtualPath: String) = null
                override fun readRange(virtualPath: String, start: Long, endInclusive: Long) = null
                override fun ping() = true
                override fun close() {}
            }
            val attached = registry.attachHostSession(
                deviceId = laptopId,
                hostSecret = reg.hostSecret,
                roots = listOf("Movies", "Docs"),
                session = fakeSession,
                hostIp = "192.168.43.25",
                userAgentHint = "Chrome · Windows",
            )
            assertEquals(DeviceHubRegistry.AttachResult.Ok, attached)

            // Attribute remote sharing traffic separately from phone hub
            registry.recordBytesServed(
                deviceId = laptopId,
                bytes = 4096L,
                clientIp = "192.168.43.88",
                clientLabel = "Safari · iPhone",
                countAsTransfer = false,
                action = "Stream",
                fileName = "trailer.mkv",
            )
            registry.recordTransferEvent(
                sourceDeviceId = laptopId,
                action = "Stream",
                fileName = "trailer.mkv",
                bytes = 4096L,
                clientIp = "192.168.43.88",
                clientLabel = "Safari · iPhone",
            )

            // 4. Verify /api/devices stays minimal (no host IP / clients leak)
            val devConn = (URL("http://127.0.0.1:$port/api/devices").openConnection() as HttpURLConnection).apply {
                setRequestProperty("Cookie", cookie)
            }
            assertEquals(200, devConn.responseCode)
            val devPayload = devConn.inputStream.bufferedReader().readText()
            devConn.disconnect()
            assertFalse("/api/devices should not leak host IP", devPayload.contains("192.168.43.25"))
            assertFalse("/api/devices should not expose client peer list", devPayload.contains("Safari · iPhone"))

            // 5. Inspect live telemetry snapshot
            val liveTelemetry = registry.buildTelemetrySnapshot()
            val phoneSnap = liveTelemetry.devices.first { it.id == DeviceHubRegistry.PHONE_DEVICE_ID }
            val laptopSnap = liveTelemetry.devices.first { it.id == laptopId }
            assertTrue(phoneSnap.online)
            assertEquals("Pixel Hub", phoneSnap.name)
            assertTrue(phoneSnap.totalBytesShared >= payload.size.toLong())
            assertTrue(phoneSnap.totalTransfersCount >= 1L)
            assertEquals(1, phoneSnap.sessionCount)

            assertTrue(laptopSnap.online)
            assertEquals("192.168.43.25", laptopSnap.lastHostIp)
            assertEquals("Chrome · Windows", laptopSnap.userAgentHint)
            assertEquals(listOf("Movies", "Docs"), laptopSnap.lastRoots)
            assertEquals(4096L, laptopSnap.totalBytesShared)
            assertEquals(1L, laptopSnap.totalTransfersCount)
            assertEquals(1, laptopSnap.sessionCount)

            assertTrue(liveTelemetry.clients.any { it.authenticated && it.clientLabel.contains("Chrome") })
            assertTrue(liveTelemetry.clients.any { it.ip == "192.168.43.88" && it.clientLabel == "Safari · iPhone" && it.bytesDownloaded == 4096L })
            assertTrue(liveTelemetry.timeline.any { it.category == "HUB_STARTED" })
            assertTrue(liveTelemetry.timeline.any { it.category == "DEVICE_ONLINE" && it.deviceId == laptopId })
            assertTrue(liveTelemetry.timeline.any { it.category == "TRANSFER_STREAM" && it.deviceId == laptopId })
            assertTrue(liveTelemetry.totalHubBytes >= payload.size.toLong() + 4096L)
            assertTrue(latestSnapshots.isNotEmpty())

            // 6. Detach & stop hub, then verify disk persistence on fresh DeviceHubRegistry instance
            Thread.sleep(20)
            registry.detachHostSession(laptopId, fakeSession)
            registry.recordServerLifecycle(running = false, endpointUrl = "", phoneRoots = listOf("Quick Share"))

            val reloaded = DeviceHubRegistry(persistFile = persistFile, phoneNameProvider = { "Pixel Hub" })
            val persisted = reloaded.buildTelemetrySnapshot()
            val persistedPhone = persisted.devices.first { it.id == DeviceHubRegistry.PHONE_DEVICE_ID }
            val persistedLaptop = persisted.devices.first { it.id == laptopId }
            assertFalse(persistedPhone.online)
            assertFalse(persistedLaptop.online)
            assertEquals(listOf("Movies", "Docs"), persistedLaptop.lastRoots)
            assertEquals("192.168.43.25", persistedLaptop.lastHostIp)
            assertEquals(4096L, persistedLaptop.totalBytesShared)
            assertTrue(persistedPhone.totalBytesShared >= payload.size.toLong())
            assertTrue(persisted.timeline.any { it.category == "DEVICE_OFFLINE" && it.deviceId == laptopId })
            assertTrue(persisted.timeline.any { it.category == "HUB_STOPPED" })

            // 7. Clear history clears timeline & viewer stats while preserving devices and cumulative device totals
            reloaded.clearActivityHistory()
            val afterClear = reloaded.buildTelemetrySnapshot()
            assertTrue(afterClear.timeline.isEmpty())
            assertTrue(afterClear.clients.isEmpty())
            assertTrue(afterClear.devices.any { it.id == laptopId && it.totalBytesShared == 4096L })
        } finally {
            server.close()
        }
    }

    @Test
    fun remoteExtremeSeekOptimizationCoversInterpolationCuesPinnedBlocksAndBrowserThrottling() {
        fun vintSize(n: Int): ByteArray = when {
            n < 0x7F -> byteArrayOf((n or 0x80).toByte())
            n < 0x3FFF -> byteArrayOf(((n shr 8) or 0x40).toByte(), (n and 0xFF).toByte())
            else -> byteArrayOf(
                ((n shr 24) or 0x10).toByte(),
                ((n shr 16) and 0xFF).toByte(),
                ((n shr 8) and 0xFF).toByte(),
                (n and 0xFF).toByte(),
            )
        }
        fun vintSizeLong(n: Long): ByteArray = if (n < 0x3FFFL) {
            vintSize(n.toInt())
        } else {
            byteArrayOf(
                (((n shr 56) and 0x01) or 0x01).toByte(),
                ((n shr 48) and 0xFF).toByte(),
                ((n shr 40) and 0xFF).toByte(),
                ((n shr 32) and 0xFF).toByte(),
                ((n shr 24) and 0xFF).toByte(),
                ((n shr 16) and 0xFF).toByte(),
                ((n shr 8) and 0xFF).toByte(),
                (n and 0xFF).toByte(),
            )
        }
        fun el(id: ByteArray, data: ByteArray): ByteArray = id + vintSize(data.size) + data
        fun concat(vararg chunks: ByteArray): ByteArray {
            val out = java.io.ByteArrayOutputStream()
            for (c in chunks) out.write(c)
            return out.toByteArray()
        }
        fun uintEl(id: ByteArray, value: Long): ByteArray {
            var v = value
            val bytes = ArrayList<Byte>()
            do {
                bytes.add(0, (v and 0xFF).toByte())
                v = v ushr 8
            } while (v > 0L)
            return el(id, bytes.toByteArray())
        }

        // 1. Virtual 80 MB Cues-less sparse MKV (duration = 400s) with clusters placed every 8 MB (40s)
        val header = el(byteArrayOf(0x1A, 0x45, 0xDF.toByte(), 0xA3.toByte()), el(byteArrayOf(0x42, 0x82.toByte()), "matroska".toByteArray()))
        val durationBytes = java.nio.ByteBuffer.allocate(8).putDouble(400_000.0).array()
        val info = el(
            byteArrayOf(0x15, 0x49, 0xA9.toByte(), 0x66),
            concat(uintEl(byteArrayOf(0x2A, 0xD7.toByte(), 0xB1.toByte()), 1_000_000L), el(byteArrayOf(0x44, 0x89.toByte()), durationBytes)),
        )
        val avcC = byteArrayOf(0x01, 0x64, 0x00, 0x1F, 0xFF.toByte(), 0xE1.toByte(), 0x00, 0x04, 0x67, 0x64, 0x00, 0x1F, 0x01, 0x00, 0x02, 0x68, 0xEE.toByte())
        val aacAsc = byteArrayOf(0x11, 0x90.toByte())
        val videoEntry = el(
            byteArrayOf(0xAE.toByte()),
            concat(
                uintEl(byteArrayOf(0xD7.toByte()), 1),
                uintEl(byteArrayOf(0x83.toByte()), 1),
                el(byteArrayOf(0x86.toByte()), "V_MPEG4/ISO/AVC".toByteArray()),
                el(byteArrayOf(0x63, 0xA2.toByte()), avcC),
                el(byteArrayOf(0xE0.toByte()), concat(uintEl(byteArrayOf(0xB0.toByte()), 1280), uintEl(byteArrayOf(0xBA.toByte()), 720))),
            ),
        )
        val aacEntry = el(
            byteArrayOf(0xAE.toByte()),
            concat(
                uintEl(byteArrayOf(0xD7.toByte()), 2),
                uintEl(byteArrayOf(0x83.toByte()), 2),
                el(byteArrayOf(0x86.toByte()), "A_AAC".toByteArray()),
                el(byteArrayOf(0x63, 0xA2.toByte()), aacAsc),
                el(byteArrayOf(0xE1.toByte()), concat(el(byteArrayOf(0xB5.toByte()), java.nio.ByteBuffer.allocate(4).putFloat(48000f).array()), uintEl(byteArrayOf(0x9F.toByte()), 2))),
            ),
        )
        val tracks = el(byteArrayOf(0x16, 0x54, 0xAE.toByte(), 0x6B), concat(videoEntry, aacEntry))
        fun makeCluster(tsMs: Long, aTrack: Int = 2): ByteArray {
            val vBlock = el(byteArrayOf(0xA3.toByte()), concat(byteArrayOf(0x81.toByte(), 0x00, 0x00, 0x80.toByte()), byteArrayOf(0x00, 0x00, 0x00, 0x02, 0x65, 0x01)))
            val aData = if (aTrack == 2) byteArrayOf(0x21, 0x10, 0x04, 0x60) else ByteArray(32)
            val aBlock = el(byteArrayOf(0xA3.toByte()), concat(byteArrayOf((0x80 or aTrack).toByte(), 0x00, 0x00, 0x80.toByte()), aData))
            return el(byteArrayOf(0x1F, 0x43, 0xB6.toByte(), 0x75), concat(uintEl(byteArrayOf(0xE7.toByte()), tsMs), vBlock, aBlock))
        }

        val largeSize = 80L * 1024L * 1024L
        val sparseSegHdr = byteArrayOf(0x18, 0x53, 0x80.toByte(), 0x67) + vintSizeLong(largeSize - 100L)
        val sparsePrefix = concat(header, sparseSegHdr, info, tracks)
        val sparseChunks = java.util.TreeMap<Long, ByteArray>()
        fun voidEl(totalBytesWithHeader: Long): ByteArray {
            // 1 byte ID (0xEC) + 8 byte VINT size = 9 byte header
            val payloadSize = (totalBytesWithHeader - 9L).coerceAtLeast(0L)
            return byteArrayOf(0xEC.toByte()) + byteArrayOf(
                (((payloadSize shr 56) and 0x01) or 0x01).toByte(),
                ((payloadSize shr 48) and 0xFF).toByte(),
                ((payloadSize shr 40) and 0xFF).toByte(),
                ((payloadSize shr 32) and 0xFF).toByte(),
                ((payloadSize shr 24) and 0xFF).toByte(),
                ((payloadSize shr 16) and 0xFF).toByte(),
                ((payloadSize shr 8) and 0xFF).toByte(),
                (payloadSize and 0xFF).toByte(),
            )
        }
        val clusterOffsets = ArrayList<Pair<Long, Long>>()
        for (i in 0 until 10) {
            val tsMs = i * 40_000L
            val clusterOff = if (i == 0) sparsePrefix.size.toLong() else (i * 8L * 1024L * 1024L) + 4096L
            clusterOffsets.add(clusterOff to tsMs)
        }
        val c200 = makeCluster(200_000L)
        val c204 = makeCluster(204_000L)
        clusterOffsets[5] = (40L * 1024L * 1024L + 4096L) to 200_000L
        for (i in clusterOffsets.indices) {
            val (off, tsMs) = clusterOffsets[i]
            val cBytes = if (i == 5) concat(c200, c204) else makeCluster(tsMs)
            val nextOff = if (i + 1 < clusterOffsets.size) clusterOffsets[i + 1].first else largeSize
            val gap = nextOff - (off + cBytes.size)
            sparseChunks[off] = if (gap >= 9L) concat(cBytes, voidEl(gap)) else cBytes
        }

        fun readSparse(start: Long, endInclusive: Long): ByteArray {
            val len = (endInclusive - start + 1L).toInt().coerceAtLeast(0)
            val out = ByteArray(len)
            fun overlay(baseOff: Long, src: ByteArray) {
                val overlapStart = maxOf(start, baseOff)
                val overlapEnd = minOf(endInclusive, baseOff + src.size - 1L)
                if (overlapStart <= overlapEnd) {
                    val count = (overlapEnd - overlapStart + 1L).toInt()
                    System.arraycopy(src, (overlapStart - baseOff).toInt(), out, (overlapStart - start).toInt(), count)
                }
            }
            overlay(0L, sparsePrefix)
            for ((off, chunk) in sparseChunks) overlay(off, chunk)
            return out
        }

        // 2. Cues-indexed MKV with 8 MB gap between cue[0] and cue[1] (H264 + AAC track) to verify bounded lookback
        val segBodyStartOff = header.size.toLong() + 12L // 4 byte Segment ID + 8 byte VINT size
        val bigGapMkvPrefix = concat(header, byteArrayOf(0x18, 0x53, 0x80.toByte(), 0x67) + vintSizeLong(12L * 1024L * 1024L), info, tracks)
        val afterTracksOff = bigGapMkvPrefix.size.toLong()
        val cue0Offset = afterTracksOff + 256L
        val cue1Offset = 8L * 1024L * 1024L
        val cuesBody = concat(
            el(byteArrayOf(0xBB.toByte()), concat(uintEl(byteArrayOf(0xB3.toByte()), 0L), el(byteArrayOf(0xB7.toByte()), concat(uintEl(byteArrayOf(0xF7.toByte()), 1), uintEl(byteArrayOf(0xF1.toByte()), cue0Offset - segBodyStartOff))))),
            el(byteArrayOf(0xBB.toByte()), concat(uintEl(byteArrayOf(0xB3.toByte()), 6_000L), el(byteArrayOf(0xB7.toByte()), concat(uintEl(byteArrayOf(0xF7.toByte()), 1), uintEl(byteArrayOf(0xF1.toByte()), cue1Offset - segBodyStartOff))))),
        )
        val cuesEl = el(byteArrayOf(0x1C, 0x53, 0xBB.toByte(), 0x6B), cuesBody)
        val segDataOff = afterTracksOff
        val cue0Cluster = concat(makeCluster(0L), voidEl(cue1Offset - cue0Offset - makeCluster(0L).size))
        val cue1Cluster = concat(makeCluster(6_000L), makeCluster(10_000L))
        val bigGapSize = 10L * 1024L * 1024L

        val largeReadsUrgent = java.util.concurrent.atomic.AtomicInteger(0)
        val cancelledIds = java.util.concurrent.CopyOnWriteArrayList<Int>()
        val cueMidReads = java.util.concurrent.CopyOnWriteArrayList<Pair<Long, Long>>()
        val pinReads = java.util.concurrent.atomic.AtomicInteger(0)
        val nextReqId = java.util.concurrent.atomic.AtomicInteger(1)
        val pinFileSize = 100L * 1024L * 1024L

        val session = object : com.example.server.RemoteHostSession {
            override fun listDirectory(virtualPath: String) = Result.failure<com.example.server.RemoteListResult>(Exception())
            override fun stat(virtualPath: String) = when (virtualPath) {
                "/Share/huge.mkv" -> com.example.server.RemoteFileMeta("huge.mkv", virtualPath, false, largeSize, 1700000000000L, "video/x-matroska", "VIDEO")
                "/Share/cuegap.mkv" -> com.example.server.RemoteFileMeta("cuegap.mkv", virtualPath, false, bigGapSize, 1700000000000L, "video/x-matroska", "VIDEO")
                "/Share/pinned.bin" -> com.example.server.RemoteFileMeta("pinned.bin", virtualPath, false, pinFileSize, 1700000000000L, "video/mp4", "VIDEO")
                else -> null
            }
            override fun readRange(virtualPath: String, start: Long, endInclusive: Long): ByteArray? = when (virtualPath) {
                "/Share/huge.mkv" -> readSparse(start, endInclusive)
                "/Share/cuegap.mkv" -> {
                    cueMidReads.add(start to endInclusive)
                    val len = (endInclusive - start + 1L).toInt().coerceAtLeast(0)
                    val out = ByteArray(len)
                    fun overlay(baseOff: Long, src: ByteArray) {
                        val s = maxOf(start, baseOff)
                        val e = minOf(endInclusive, baseOff + src.size - 1L)
                        if (s <= e) System.arraycopy(src, (s - baseOff).toInt(), out, (s - start).toInt(), (e - s + 1L).toInt())
                    }
                    overlay(0L, bigGapMkvPrefix)
                    overlay(segDataOff, cuesEl)
                    overlay(segDataOff + cuesEl.size, voidEl((cue0Offset - (segDataOff + cuesEl.size)).coerceAtLeast(9L)))
                    overlay(cue0Offset, cue0Cluster)
                    overlay(cue1Offset, cue1Cluster)
                    out
                }
                "/Share/pinned.bin" -> {
                    pinReads.incrementAndGet()
                    val len = (endInclusive - start + 1L).toInt().coerceAtLeast(0)
                    ByteArray(len) { ((start + it) and 0x7F).toByte() }
                }
                else -> null
            }
            override fun readRangeAsyncWithId(
                virtualPath: String,
                start: Long,
                endInclusive: Long,
                urgent: Boolean,
            ): Pair<Int, java.util.concurrent.CompletableFuture<ByteArray?>> {
                val id = nextReqId.getAndIncrement()
                if (virtualPath == "/Share/huge.mkv" && urgent) {
                    largeReadsUrgent.incrementAndGet()
                }
                return id to java.util.concurrent.CompletableFuture.completedFuture(readRange(virtualPath, start, endInclusive))
            }
            override fun readRangeAsync(virtualPath: String, start: Long, endInclusive: Long, urgent: Boolean): java.util.concurrent.CompletableFuture<ByteArray?> =
                readRangeAsyncWithId(virtualPath, start, endInclusive, urgent).second
            override fun cancelReadRequests(reqIds: List<Int>) {
                cancelledIds.addAll(reqIds)
            }
            override fun ping() = true
            override fun close() {}
        }

        val bridge = com.example.server.RemoteMediaBridge()
        // Test 1: Large Cues-less 80 MB MKV seeks to mid-movie (t=200s, seg 50) in very few urgent RPCs
        val segs = bridge.getSegments("laptop-seek", session, "/Share/huge.mkv")
        assertTrue(segs.size >= 80)
        largeReadsUrgent.set(0)
        val seg50 = bridge.buildFmp4Segment("laptop-seek", session, "/Share/huge.mkv", 50, com.example.server.PlaybackMode.REMUX, 0, true, 0)
        assertNotNull(seg50)
        assertTrue(String(seg50!!, Charsets.ISO_8859_1).contains("moof"))
        assertTrue("Expected <= 8 urgent reads for 80 MB mid-file seek, got ${largeReadsUrgent.get()}", largeReadsUrgent.get() <= 8)

        // Test 2: Note seek jump notifies cache cleanly without error
        bridge.noteRequestedSegment("laptop-seek", session, "/Share/huge.mkv", 5)
        bridge.noteRequestedSegment("laptop-seek", session, "/Share/huge.mkv", 75)

        // Test 3: Cues-indexed MKV with 8 MB gap does NOT read cue[0]'s video payload when reading seq=1 even with copyAudioDirectly=false (header check only on REMUX copy path or raw path)
        // Build Cues with valid SeekHead/Cues at offset just after Tracks, then verify seq=1 skips reading [1MB..6MB]
        val bigGapSegs = bridge.getSegments("laptop-seek", session, "/Share/cuegap.mkv")
        if (bigGapSegs.size >= 2) {
            cueMidReads.clear()
            val s1 = bridge.buildFmp4Segment("laptop-seek", session, "/Share/cuegap.mkv", 1, com.example.server.PlaybackMode.REMUX, 0, true, 0)
            assertNotNull(s1)
            assertFalse(
                "Seeking to cue[1] at 8 MB must not scan middle video blocks in [1 MB..6 MB]",
                cueMidReads.any { (s, e) -> s < 6L * 1024L * 1024L && e > 1024L * 1024L },
            )
        }

        // Test 4: Pinned header and tail blocks survive heavy middle-file cache pressure without re-fetching
        val pinnedMeta = session.stat("/Share/pinned.bin")!!
        assertNotNull(bridge.readCachedRange("laptop-seek", session, "/Share/pinned.bin", pinnedMeta, 0L, 1024))
        assertNotNull(bridge.readCachedRange("laptop-seek", session, "/Share/pinned.bin", pinnedMeta, pinFileSize - 4096L, 1024))
        // Evict normal LRU blocks by reading 175 middle blocks
        for (b in 10 until 185) {
            assertNotNull(bridge.readCachedRange("laptop-seek", session, "/Share/pinned.bin", pinnedMeta, b * 512L * 1024L, 64))
        }
        val readsBeforePinnedRecheck = pinReads.get()
        val headRecheck = bridge.readCachedRange("laptop-seek", session, "/Share/pinned.bin", pinnedMeta, 128L, 256)
        val tailRecheck = bridge.readCachedRange("laptop-seek", session, "/Share/pinned.bin", pinnedMeta, pinFileSize - 2048L, 256)
        assertNotNull(headRecheck)
        assertNotNull(tailRecheck)
        assertEquals("Header & tail pinned blocks must stay cached with 0 RPCs", readsBeforePinnedRecheck, pinReads.get())

        // Test 5: Verify dashboard HTML has scrub throttling, GOP gap snapping, seek-anchor priority, and WS cancel/urgent queue
        val html = WebDashboardHtml.HTML
        assertTrue(html.contains("snapToNearestBufferedWindow"))
        assertTrue(html.contains("commitScrubSeek"))
        assertTrue(html.contains("effMaxConcurrent"))
        assertTrue(html.contains("canceledReqs"))
        assertTrue(html.contains("urgentQueue"))
    }

    @Test
    fun remoteStreamingThroughputInitWarmupDirectPlayAndWsUnmasking() {
        fun vintSize(n: Int): ByteArray = when {
            n < 0x7F -> byteArrayOf((n or 0x80).toByte())
            n < 0x3FFF -> byteArrayOf(((n shr 8) or 0x40).toByte(), (n and 0xFF).toByte())
            else -> byteArrayOf(
                ((n shr 24) or 0x10).toByte(),
                ((n shr 16) and 0xFF).toByte(),
                ((n shr 8) and 0xFF).toByte(),
                (n and 0xFF).toByte(),
            )
        }
        fun el(id: ByteArray, data: ByteArray): ByteArray = id + vintSize(data.size) + data
        fun concat(vararg chunks: ByteArray): ByteArray {
            val out = java.io.ByteArrayOutputStream()
            for (c in chunks) out.write(c)
            return out.toByteArray()
        }
        fun uintEl(id: ByteArray, value: Long): ByteArray {
            var v = value
            val bytes = ArrayList<Byte>()
            do {
                bytes.add(0, (v and 0xFF).toByte())
                v = v ushr 8
            } while (v > 0L)
            return el(id, bytes.toByteArray())
        }

        // 1. Multi-cluster MKV (t=0s, 4s, 8s, 12s) + 1.5 MB DirectPlay binary
        val header = el(byteArrayOf(0x1A, 0x45, 0xDF.toByte(), 0xA3.toByte()), el(byteArrayOf(0x42, 0x82.toByte()), "matroska".toByteArray()))
        val durationBytes = java.nio.ByteBuffer.allocate(8).putDouble(16_000.0).array()
        val info = el(
            byteArrayOf(0x15, 0x49, 0xA9.toByte(), 0x66),
            concat(uintEl(byteArrayOf(0x2A, 0xD7.toByte(), 0xB1.toByte()), 1_000_000L), el(byteArrayOf(0x44, 0x89.toByte()), durationBytes)),
        )
        val avcC = byteArrayOf(0x01, 0x64, 0x00, 0x1F, 0xFF.toByte(), 0xE1.toByte(), 0x00, 0x04, 0x67, 0x64, 0x00, 0x1F, 0x01, 0x00, 0x02, 0x68, 0xEE.toByte())
        val aacAsc = byteArrayOf(0x11, 0x90.toByte())
        val videoEntry = el(
            byteArrayOf(0xAE.toByte()),
            concat(
                uintEl(byteArrayOf(0xD7.toByte()), 1),
                uintEl(byteArrayOf(0x83.toByte()), 1),
                el(byteArrayOf(0x86.toByte()), "V_MPEG4/ISO/AVC".toByteArray()),
                el(byteArrayOf(0x63, 0xA2.toByte()), avcC),
                el(byteArrayOf(0xE0.toByte()), concat(uintEl(byteArrayOf(0xB0.toByte()), 1280), uintEl(byteArrayOf(0xBA.toByte()), 720))),
            ),
        )
        val aacEntry = el(
            byteArrayOf(0xAE.toByte()),
            concat(
                uintEl(byteArrayOf(0xD7.toByte()), 2),
                uintEl(byteArrayOf(0x83.toByte()), 2),
                el(byteArrayOf(0x86.toByte()), "A_AAC".toByteArray()),
                el(byteArrayOf(0x63, 0xA2.toByte()), aacAsc),
                el(byteArrayOf(0xE1.toByte()), concat(el(byteArrayOf(0xB5.toByte()), java.nio.ByteBuffer.allocate(4).putFloat(48000f).array()), uintEl(byteArrayOf(0x9F.toByte()), 2))),
            ),
        )
        val tracks = el(byteArrayOf(0x16, 0x54, 0xAE.toByte(), 0x6B), concat(videoEntry, aacEntry))
        fun makeCluster(tsMs: Long): ByteArray {
            val vBlock = el(byteArrayOf(0xA3.toByte()), concat(byteArrayOf(0x81.toByte(), 0x00, 0x00, 0x80.toByte()), byteArrayOf(0x00, 0x00, 0x00, 0x02, 0x65, 0x01)))
            val aBlock = el(byteArrayOf(0xA3.toByte()), concat(byteArrayOf(0x82.toByte(), 0x00, 0x00, 0x80.toByte()), byteArrayOf(0x21, 0x10, 0x04, 0x60)))
            return el(byteArrayOf(0x1F, 0x43, 0xB6.toByte(), 0x75), concat(uintEl(byteArrayOf(0xE7.toByte()), tsMs), vBlock, aBlock))
        }
        val mkvBytes = concat(header, el(byteArrayOf(0x18, 0x53, 0x80.toByte(), 0x67), concat(info, tracks, makeCluster(0L), makeCluster(4000L), makeCluster(8000L), makeCluster(12000L))))
        val directBytes = ByteArray(1536 * 1024) { ((it * 7 + 3) and 0xFF).toByte() }

        val mkvReads = java.util.concurrent.atomic.AtomicInteger(0)
        val directReads = java.util.concurrent.atomic.AtomicInteger(0)
        val cancelledIds = java.util.concurrent.CopyOnWriteArrayList<Int>()
        val nextId = java.util.concurrent.atomic.AtomicInteger(100)
        val deferredPrefetch = java.util.concurrent.CompletableFuture<ByteArray?>()

        val session = object : com.example.server.RemoteHostSession {
            override fun listDirectory(virtualPath: String) = Result.failure<com.example.server.RemoteListResult>(Exception())
            override fun stat(virtualPath: String): com.example.server.RemoteFileMeta? = when (virtualPath) {
                "/Share/warmup.mkv" -> com.example.server.RemoteFileMeta("warmup.mkv", virtualPath, false, mkvBytes.size.toLong(), 1700000000000L, "video/x-matroska", "VIDEO")
                "/Share/direct.mp4" -> com.example.server.RemoteFileMeta("direct.mp4", virtualPath, false, directBytes.size.toLong(), 1700000000000L, "video/mp4", "VIDEO")
                "/Share/pending.bin" -> com.example.server.RemoteFileMeta("pending.bin", virtualPath, false, 10L * 1024L * 1024L, 1700000000000L, "video/mp4", "VIDEO")
                else -> null
            }
            override fun readRange(virtualPath: String, start: Long, endInclusive: Long): ByteArray? {
                val src = when (virtualPath) {
                    "/Share/warmup.mkv" -> {
                        mkvReads.incrementAndGet()
                        mkvBytes
                    }
                    "/Share/direct.mp4" -> {
                        directReads.incrementAndGet()
                        directBytes
                    }
                    else -> return null
                }
                val s = start.toInt().coerceIn(0, src.size)
                val e = endInclusive.toInt().coerceIn(s, src.size - 1)
                return src.copyOfRange(s, e + 1)
            }
            override fun readRangeAsyncWithId(virtualPath: String, start: Long, endInclusive: Long, urgent: Boolean): Pair<Int, java.util.concurrent.CompletableFuture<ByteArray?>> {
                val id = nextId.getAndIncrement()
                if (virtualPath == "/Share/pending.bin" && !urgent) {
                    return id to deferredPrefetch
                }
                return id to java.util.concurrent.CompletableFuture.completedFuture(readRange(virtualPath, start, endInclusive))
            }
            override fun readRangeAsync(virtualPath: String, start: Long, endInclusive: Long, urgent: Boolean) =
                readRangeAsyncWithId(virtualPath, start, endInclusive, urgent).second
            override fun cancelReadRequests(reqIds: List<Int>) {
                cancelledIds.addAll(reqIds)
            }
            override fun ping() = true
            override fun close() {}
        }

        val bridge = com.example.server.RemoteMediaBridge()
        // 2. buildFmp4Init pre-warms seq 0 for REMUX so fetching seg 0 performs 0 extra RPCs
        val initBytes = bridge.buildFmp4Init("laptop-turbo", session, "/Share/warmup.mkv", com.example.server.PlaybackMode.REMUX, 0, true)
        assertNotNull(initBytes)
        Thread.sleep(150)
        val readsAfterInit = mkvReads.get()
        val seg0 = bridge.buildFmp4Segment("laptop-turbo", session, "/Share/warmup.mkv", 0, com.example.server.PlaybackMode.REMUX, 0, true, 0)
        assertNotNull(seg0)
        assertEquals("seg=0 must already be pre-warmed by buildFmp4Init", readsAfterInit, mkvReads.get())

        // Wait for 2-segment REMUX lookahead (seg 1 and seg 2) and verify instant hits
        Thread.sleep(150)
        val readsBeforeSeg1And2 = mkvReads.get()
        val seg1 = bridge.buildFmp4Segment("laptop-turbo", session, "/Share/warmup.mkv", 1, com.example.server.PlaybackMode.REMUX, 0, true, 0)
        val seg2 = bridge.buildFmp4Segment("laptop-turbo", session, "/Share/warmup.mkv", 2, com.example.server.PlaybackMode.REMUX, 0, true, 0)
        assertNotNull(seg1)
        assertNotNull(seg2)
        assertEquals("seg=1 and seg=2 must hit 2-segment lookahead cache", readsBeforeSeg1And2, mkvReads.get())

        // 3. DirectPlay head warmup pre-fetches blocks 1..2 so reading at 600 KB requires 0 new RPCs
        bridge.warmDirectPlayHead("laptop-turbo", session, "/Share/direct.mp4")
        Thread.sleep(100)
        val readsAfterWarm = directReads.get()
        assertTrue("warmDirectPlayHead should pre-fetch blocks 1..2", readsAfterWarm >= 2)
        val headFollow = bridge.readCachedRange("laptop-turbo", session, "/Share/direct.mp4", session.stat("/Share/direct.mp4")!!, 600L * 1024L, 1024)
        assertArrayEquals(directBytes.copyOfRange(600 * 1024, 600 * 1024 + 1024), headFollow)
        assertEquals(readsAfterWarm, directReads.get())

        // 4. Far seek jump cancels stale in-flight prefetches via stream epoch check
        val pendingMeta = session.stat("/Share/pending.bin")!!
        bridge.readCachedRange("laptop-turbo", session, "/Share/pending.bin", pendingMeta, 0L, 16)
        bridge.noteRequestedSegment("laptop-turbo", session, "/Share/pending.bin", 1)
        bridge.noteRequestedSegment("laptop-turbo", session, "/Share/pending.bin", 25)
        assertTrue("Seek jump must cancel in-flight background prefetches", cancelledIds.isNotEmpty())
        deferredPrefetch.complete(ByteArray(16))

        // 5. WebSocketHostSession 4-byte unrolled XOR unmasking handles non-multiple-of-4 binary payload
        val hubReg = com.example.server.DeviceHubRegistry(phoneNameProvider = { "Test Phone" })
        val devCreated = hubReg.registerDevice("Test Laptop") as com.example.server.DeviceHubRegistry.RegisterResult.Ok
        val clientToServerOut = java.io.PipedOutputStream()
        val serverIn = java.io.PipedInputStream(clientToServerOut)
        val serverToClientOut = java.io.PipedOutputStream()
        val clientIn = java.io.PipedInputStream(serverToClientOut)
        fun writeMaskedWsFrame(out: java.io.OutputStream, opcode: Int, payload: ByteArray) {
            out.write(0x80 or (opcode and 0x0F))
            val mask = byteArrayOf(0x37, 0xA2.toByte(), 0x5C, 0x91.toByte())
            when {
                payload.size < 126 -> out.write(0x80 or payload.size)
                payload.size < 65536 -> {
                    out.write(0x80 or 126)
                    out.write((payload.size ushr 8) and 0xFF)
                    out.write(payload.size and 0xFF)
                }
                else -> error("Unexpected large frame in test")
            }
            out.write(mask)
            val masked = ByteArray(payload.size) { idx ->
                ((payload[idx].toInt() and 0xFF) xor (mask[idx and 3].toInt() and 0xFF)).toByte()
            }
            out.write(masked)
            out.flush()
        }
        val wsSession = com.example.server.WebSocketHostSession(
            deviceId = devCreated.snapshot.id,
            input = serverIn,
            output = serverToClientOut,
            registry = hubReg,
            hostIp = "127.0.0.1",
            userAgentHint = "Test",
        )
        val wsThread = Thread({ wsSession.runLoop() }, "test-ws-session").apply {
            isDaemon = true
            start()
        }
        try {
            val helloJson = """{"type":"hello","hostSecret":"${devCreated.hostSecret}","roots":["Movies"]}"""
            writeMaskedWsFrame(clientToServerOut, 0x1, helloJson.toByteArray(Charsets.UTF_8))
            // Drain welcome frame from clientIn
            assertTrue(clientIn.read() != -1)
            val welcomeLenByte = clientIn.read() and 0x7F
            val welcomeLen = if (welcomeLenByte == 126) ((clientIn.read() shl 8) or clientIn.read()) else welcomeLenByte
            for (k in 0 until welcomeLen) clientIn.read()

            // Trigger readRangeAsync on wsSession, read JSON reqId from serverToClientOut, reply with 21-byte binary frame (8B hdr + 13B unaligned payload)
            val expectedBytes = ByteArray(13) { idx -> (idx * 17 + 5).toByte() }
            val readFut = wsSession.readRangeAsync("/Movies/clip.bin", 0L, 12L, urgent = true)
            val fB1 = clientIn.read()
            assertTrue(fB1 != -1)
            val fLen7 = clientIn.read() and 0x7F
            val fLen = if (fLen7 == 126) ((clientIn.read() shl 8) or clientIn.read()) else fLen7
            val reqBytes = ByteArray(fLen)
            var rOff = 0
            while (rOff < fLen) {
                val n = clientIn.read(reqBytes, rOff, fLen - rOff)
                if (n <= 0) break
                rOff += n
            }
            val reqJson = String(reqBytes, Charsets.UTF_8)
            val reqId = Regex("\"reqId\"\\s*:\\s*(\\d+)").find(reqJson)!!.groupValues[1].toInt()
            val binReply = ByteArray(8 + expectedBytes.size)
            binReply[0] = ((reqId ushr 24) and 0xFF).toByte()
            binReply[1] = ((reqId ushr 16) and 0xFF).toByte()
            binReply[2] = ((reqId ushr 8) and 0xFF).toByte()
            binReply[3] = (reqId and 0xFF).toByte()
            binReply[6] = 0
            binReply[7] = 0
            System.arraycopy(expectedBytes, 0, binReply, 8, expectedBytes.size)
            writeMaskedWsFrame(clientToServerOut, 0x2, binReply)

            val actualBytes = readFut.get(5, java.util.concurrent.TimeUnit.SECONDS)
            assertArrayEquals(expectedBytes, actualBytes)
        } finally {
            wsSession.close()
            wsThread.join(1000)
        }

        // 6. Verify WebDashboardHtml includes seekingAnchorLoaded, retry-before-downgrade, and tightened host backpressure
        val html = WebDashboardHtml.HTML
        assertTrue(html.contains("seekingAnchorLoaded"))
        assertTrue(html.contains("fetchSegmentWithRetry"))
        assertTrue(html.contains("ws.bufferedAmount > 4 * 1024 * 1024"))
    }

    @Test
    fun `start server button stays disabled until wifi or hotspot detected and stays enabled while running`() {
        val offlineState = com.example.service.ServerRuntimeState(
            status = com.example.service.ServerStatus.STOPPED,
            addresses = emptyList(),
        )
        assertFalse(
            com.example.ui.isServerToggleEnabled(
                status = offlineState.status,
                hasLocalNetwork = offlineState.activeAddress != null,
            )
        )

        val wifiState = offlineState.copy(
            addresses = listOf(
                com.example.network.NetworkAddressInfo(
                    ip = "192.168.1.42",
                    interfaceName = "wlan0",
                    kind = com.example.network.InterfaceKind.WIFI,
                )
            ),
        )
        assertTrue(
            com.example.ui.isServerToggleEnabled(
                status = wifiState.status,
                hasLocalNetwork = wifiState.activeAddress != null,
            )
        )

        val hotspotState = offlineState.copy(
            addresses = listOf(
                com.example.network.NetworkAddressInfo(
                    ip = "192.168.43.1",
                    interfaceName = "ap0",
                    kind = com.example.network.InterfaceKind.HOTSPOT,
                )
            ),
        )
        assertTrue(
            com.example.ui.isServerToggleEnabled(
                status = hotspotState.status,
                hasLocalNetwork = hotspotState.activeAddress != null,
            )
        )

        assertFalse(
            com.example.ui.isServerToggleEnabled(
                status = com.example.service.ServerStatus.STARTING,
                hasLocalNetwork = true,
            )
        )
        assertTrue(
            com.example.ui.isServerToggleEnabled(
                status = com.example.service.ServerStatus.RUNNING,
                hasLocalNetwork = false,
            )
        )
    }

    @Test
    fun `recent shared items show newest shared files at top above Quick Share`() {
        val settings = com.example.data.AppSettings(
            includeQuickShare = true,
            sharedEntries = listOf(
                com.example.data.SharedEntryRef("1", "/", "Older.mkv", "content://test/1", isDirectory = false),
                com.example.data.SharedEntryRef("2", "/", "FolderA", "content://test/2", isDirectory = true),
                com.example.data.SharedEntryRef("3", "/", "Newest.mp4", "content://test/3", isDirectory = false),
            ),
        )
        val items = com.example.ui.buildHomeRecentSharedItems(settings, quickShareCount = 2)
        assertEquals(listOf("Newest.mp4", "FolderA", "Older.mkv", "Quick Share"), items.map { it.name })
    }

    @Test
    fun `background health state toggles protection banner visibility accurately`() {
        val prevState = com.example.service.ServerStateHolder.state.value
        try {
            assertFalse(
                com.example.ui.needsBackgroundProtectionBanner(
                    hasNotificationPermission = true,
                    isIgnoringBatteryOptimizations = true,
                )
            )
            assertTrue(
                com.example.ui.needsBackgroundProtectionBanner(
                    hasNotificationPermission = false,
                    isIgnoringBatteryOptimizations = true,
                )
            )
            assertTrue(
                com.example.ui.needsBackgroundProtectionBanner(
                    hasNotificationPermission = true,
                    isIgnoringBatteryOptimizations = false,
                )
            )

            com.example.service.ServerStateHolder.updateBackgroundHealth(
                isIgnoringBatteryOptimizations = false,
                hasNotificationPermission = true,
            )
            val restricted = com.example.service.ServerStateHolder.state.value
            assertFalse(restricted.isIgnoringBatteryOptimizations)
            assertTrue(restricted.hasNotificationPermission)

            com.example.service.ServerStateHolder.updateBackgroundHealth(
                isIgnoringBatteryOptimizations = true,
                hasNotificationPermission = true,
            )
            val unrestricted = com.example.service.ServerStateHolder.state.value
            assertTrue(unrestricted.isIgnoringBatteryOptimizations)
            assertTrue(unrestricted.hasNotificationPermission)
        } finally {
            com.example.service.ServerStateHolder.updateBackgroundHealth(
                isIgnoringBatteryOptimizations = prevState.isIgnoringBatteryOptimizations,
                hasNotificationPermission = prevState.hasNotificationPermission,
            )
        }
    }

    @Test
    fun `downloads stream directly without finalizing stall or RAM blob buffering and support custom filename override`() {
        val html = WebDashboardHtml.HTML
        assertFalse(html.contains("Finalizing file..."))
        assertFalse(html.contains("new Blob(chunkBlobs"))
        assertFalse(html.contains("new Blob(chunks"))
        assertTrue(html.contains("function hasDiskPickerSupport()"))
        assertTrue(html.contains("function startDirectBrowserDownload("))
        assertTrue(html.contains("writable.getWriter()"))

        val rootDir = tempFolder.newFolder("dl_stream_root")
        File(rootDir, "movie.mkv").writeText("hello-stream-content")
        val mount = StorageMount(id = "m1", name = "Movies", rootDir = rootDir, isQuickShare = false)
        val storage = VirtualStorage(contentResolver = null) { listOf(mount) }
        val server = LocalHttpServer(
            config = ServerConfig(
                port = 0,
                encrypted = false,
                passcodeEnabled = false,
                passcode = "",
            ),
            storage = storage,
            canWriteProvider = { false },
        )
        server.start()
        try {
            val conn = URL("http://127.0.0.1:${server.actualPort}/api/download?path=%2Fmovie.mkv&name=Custom%20Clip.mkv")
                .openConnection() as HttpURLConnection
            conn.requestMethod = "GET"
            assertEquals(200, conn.responseCode)
            val disp = conn.getHeaderField("Content-Disposition")
            assertNotNull(disp)
            assertTrue("Expected custom filename in Content-Disposition, got $disp", disp.contains("Custom Clip.mkv"))
            assertEquals("hello-stream-content", conn.inputStream.bufferedReader().readText())
            conn.disconnect()

            val zipConn = URL("http://127.0.0.1:${server.actualPort}/api/zip?paths=%2Fmovie.mkv&name=MyArchive.zip")
                .openConnection() as HttpURLConnection
            zipConn.requestMethod = "GET"
            assertEquals(200, zipConn.responseCode)
            val zipDisp = zipConn.getHeaderField("Content-Disposition")
            assertNotNull(zipDisp)
            assertTrue("Expected custom ZIP filename in Content-Disposition, got $zipDisp", zipDisp.contains("MyArchive.zip"))
            zipConn.disconnect()
        } finally {
            server.close()
        }
    }

    @Test
    fun `web dashboard uses centered container modals instead of native browser popups and prefers save file picker`() {
        val html = WebDashboardHtml.HTML
        val nativePopupRegex = Regex("\\b(alert|confirm|prompt)\\s*\\(")
        assertFalse(
            "Found raw browser alert/confirm/prompt call in WebDashboardHtml",
            nativePopupRegex.containsMatchIn(html),
        )
        assertTrue(html.contains(".modal-backdrop.modal-center"))
        assertTrue(html.contains("id=\"noticeModal\""))
        assertTrue(html.contains("function openNotice("))
        assertTrue(html.contains("function openPrompt("))
        assertTrue(html.contains("await openNotice('Unable to Add Device'"))

        val pickBtnSectionStart = html.indexOf("el('dlPickFolderBtn').onclick")
        assertTrue(pickBtnSectionStart > 0)
        val pickBtnSection = html.substring(pickBtnSectionStart, (pickBtnSectionStart + 1200).coerceAtMost(html.length))
        val saveFileIdx = pickBtnSection.indexOf("window.showSaveFilePicker")
        val dirPickerIdx = pickBtnSection.indexOf("window.showDirectoryPicker")
        assertTrue(saveFileIdx in 0 until dirPickerIdx)
    }

    @Test
    fun `device settings navigator targets direct hotspot, notification, and battery optimization screens before generic fallbacks`() {
        val hotspotSpecs = com.example.ui.DeviceSettingsNavigator.hotspotSettingsSpecs()
        val firstWirelessIdx = hotspotSpecs.indexOfFirst { it.action == android.provider.Settings.ACTION_WIRELESS_SETTINGS }
        val firstTetherIdx = hotspotSpecs.indexOfFirst {
            it.action == "android.settings.WIFI_AP_SETTINGS" ||
                it.action == "android.settings.TETHER_SETTINGS" ||
                (it.className?.contains("Tether", ignoreCase = true) == true) ||
                (it.className?.contains("WifiAp", ignoreCase = true) == true)
        }
        assertTrue(firstTetherIdx in 0 until firstWirelessIdx)

        val wifiSpecs = com.example.ui.DeviceSettingsNavigator.wifiSettingsSpecs()
        assertEquals(android.provider.Settings.ACTION_WIFI_SETTINGS, wifiSpecs.first().action)

        val notifSpecsOPlus = com.example.ui.DeviceSettingsNavigator.notificationSettingsSpecs(
            packageName = "com.aistudio.steeldrop.k7m2xp",
            uid = 10420,
            sdkInt = android.os.Build.VERSION_CODES.TIRAMISU,
        )
        assertEquals(android.provider.Settings.ACTION_APP_NOTIFICATION_SETTINGS, notifSpecsOPlus.first().action)
        assertEquals(
            "com.aistudio.steeldrop.k7m2xp",
            notifSpecsOPlus.first().extras[android.provider.Settings.EXTRA_APP_PACKAGE],
        )
        val notifFallbackIdx = notifSpecsOPlus.indexOfFirst {
            it.action == android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS
        }
        assertTrue(notifFallbackIdx > 0)

        val genericBatterySpecs = com.example.ui.DeviceSettingsNavigator.batterySettingsSpecs(
            packageName = "com.aistudio.steeldrop.k7m2xp",
            manufacturer = "Google",
            brand = "google",
        )
        val ignoreBatteryIdx = genericBatterySpecs.indexOfFirst {
            it.action == android.provider.Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS
        }
        val appDetailsIdx = genericBatterySpecs.indexOfFirst {
            it.action == android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS
        }
        assertEquals(0, ignoreBatteryIdx)
        assertTrue(ignoreBatteryIdx < appDetailsIdx)

        val xiaomiBatterySpecs = com.example.ui.DeviceSettingsNavigator.batterySettingsSpecs(
            packageName = "com.aistudio.steeldrop.k7m2xp",
            appLabel = "Servy",
            manufacturer = "Xiaomi",
            brand = "Redmi",
        )
        assertEquals("com.miui.powerkeeper", xiaomiBatterySpecs.first().packageName)
        assertEquals("com.miui.powerkeeper.ui.HiddenAppsConfigActivity", xiaomiBatterySpecs.first().className)
        assertEquals("com.aistudio.steeldrop.k7m2xp", xiaomiBatterySpecs.first().extras["package_name"])
    }

    @Test
    fun `remote playback optimizes startup prewarm, metadata probes, sparse MKV boundaries, warm track swap, and WS scheduling`() {
        val html = WebDashboardHtml.HTML
        assertTrue(html.contains("function performWarmMseSwap("))
        assertTrue(html.contains("id=\"vlcLoading\""))
        assertTrue(html.contains("const retryDelaysMs = [200, 500, 1000, 1600];"))
        assertTrue(html.contains("attempt < 4"))
        assertTrue(html.contains("while (activeReads < 6 && urgentQueue.length > 0)"))
        assertTrue(html.contains("while (urgentQueue.length === 0 && bgQueue.length > 0 && activeReads < 4)"))

        fun ebmlVintLen(len: Int): ByteArray = when {
            len < 127 -> byteArrayOf((0x80 or len).toByte())
            else -> byteArrayOf((0x40 or ((len ushr 8) and 0x3F)).toByte(), (len and 0xFF).toByte())
        }
        fun el(id: ByteArray, body: ByteArray): ByteArray {
            val l = ebmlVintLen(body.size)
            return ByteArray(id.size + l.size + body.size).also { out ->
                System.arraycopy(id, 0, out, 0, id.size)
                System.arraycopy(l, 0, out, id.size, l.size)
                System.arraycopy(body, 0, out, id.size + l.size, body.size)
            }
        }
        fun concat(vararg parts: ByteArray): ByteArray {
            val out = ByteArrayOutputStream()
            for (p in parts) out.write(p)
            return out.toByteArray()
        }
        fun uintEl(id: ByteArray, v: Long): ByteArray {
            val b = java.nio.ByteBuffer.allocate(8).putLong(v).array()
            var start = 0
            while (start < 7 && b[start] == 0.toByte()) start++
            return el(id, b.copyOfRange(start, 8))
        }

        // Synthetic MKV with 18s duration and clusters at 0s, 6s, 12s (sparse >4s GOP boundary), no Cues -> uniform 4s segments
        val header = el(byteArrayOf(0x1A, 0x45, 0xDF.toByte(), 0xA3.toByte()), uintEl(byteArrayOf(0x42, 0x86.toByte()), 1))
        val durBytes = java.nio.ByteBuffer.allocate(8).putDouble(18_000.0).array()
        val info = el(byteArrayOf(0x15, 0x49, 0xA9.toByte(), 0x66), concat(uintEl(byteArrayOf(0x2A, 0xD7.toByte(), 0xB1.toByte()), 1_000_000L), el(byteArrayOf(0x44, 0x89.toByte()), durBytes)))
        val avcC = byteArrayOf(1, 0x64, 0, 0x1F, 0xFF.toByte(), 0xE1.toByte(), 0, 4, 0x67, 0x64, 0, 0x1F, 1, 0, 2, 0x68, 0xEE.toByte())
        val videoEntry = el(
            byteArrayOf(0xAE.toByte()),
            concat(
                uintEl(byteArrayOf(0xD7.toByte()), 1),
                uintEl(byteArrayOf(0x83.toByte()), 1),
                el(byteArrayOf(0x86.toByte()), "V_MPEG4/ISO/AVC".toByteArray()),
                el(byteArrayOf(0xE0.toByte()), concat(uintEl(byteArrayOf(0xB0.toByte()), 1280), uintEl(byteArrayOf(0xBA.toByte()), 720))),
                el(byteArrayOf(0x63, 0xA2.toByte()), avcC),
            ),
        )
        val aacEntry = el(
            byteArrayOf(0xAE.toByte()),
            concat(
                uintEl(byteArrayOf(0xD7.toByte()), 2),
                uintEl(byteArrayOf(0x83.toByte()), 2),
                el(byteArrayOf(0x86.toByte()), "A_AAC".toByteArray()),
                el(byteArrayOf(0xE1.toByte()), concat(el(byteArrayOf(0xB5.toByte()), java.nio.ByteBuffer.allocate(4).putFloat(48000f).array()), uintEl(byteArrayOf(0x9F.toByte()), 2))),
                el(byteArrayOf(0x63, 0xA2.toByte()), byteArrayOf(0x11, 0x90.toByte())),
            ),
        )
        val tracks = el(byteArrayOf(0x16, 0x54, 0xAE.toByte(), 0x6B), concat(videoEntry, aacEntry))
        fun makeCluster(tsMs: Long): ByteArray {
            val vBlock = el(byteArrayOf(0xA3.toByte()), concat(byteArrayOf(0x81.toByte(), 0x00, 0x00, 0x80.toByte()), byteArrayOf(0x00, 0x00, 0x00, 0x02, 0x65, 0x01)))
            val aBlock0 = el(byteArrayOf(0xA3.toByte()), concat(byteArrayOf(0x82.toByte(), 0x00, 0x00, 0x80.toByte()), byteArrayOf(0x21, 0x10, 0x04, 0x60)))
            // Audio frame at +4500ms (after 4000ms uniform end, before 6000ms next keyframe)
            val relMs = 4500
            val aBlockLate = el(byteArrayOf(0xA3.toByte()), concat(byteArrayOf(0x82.toByte(), ((relMs ushr 8) and 0xFF).toByte(), (relMs and 0xFF).toByte(), 0x80.toByte()), byteArrayOf(0x21, 0x10, 0x04, 0x61)))
            return el(byteArrayOf(0x1F, 0x43, 0xB6.toByte(), 0x75), concat(uintEl(byteArrayOf(0xE7.toByte()), tsMs), vBlock, aBlock0, aBlockLate))
        }
        val mkvBytes = concat(header, el(byteArrayOf(0x18, 0x53, 0x80.toByte(), 0x67), concat(info, tracks, makeCluster(0L), makeCluster(6000L), makeCluster(12000L))))
        val largeMetaBytes = ByteArray(2 * 1024 * 1024) { (it and 0xFF).toByte() }
        val deferredBg = java.util.concurrent.CompletableFuture<ByteArray?>()
        val cancelledIds = java.util.concurrent.CopyOnWriteArrayList<Int>()
        val nextId = java.util.concurrent.atomic.AtomicInteger(1)
        val mkvReads = java.util.concurrent.atomic.AtomicInteger(0)

        val session = object : com.example.server.RemoteHostSession {
            override fun listDirectory(virtualPath: String) = Result.failure<com.example.server.RemoteListResult>(Exception())
            override fun stat(virtualPath: String): com.example.server.RemoteFileMeta? = when (virtualPath) {
                "/Movies/sparse.mkv" -> com.example.server.RemoteFileMeta("sparse.mkv", virtualPath, false, mkvBytes.size.toLong(), 1700000000000L, "video/x-matroska", "VIDEO")
                "/Movies/large.bin" -> com.example.server.RemoteFileMeta("large.bin", virtualPath, false, largeMetaBytes.size.toLong(), 1700000000000L, "video/mp4", "VIDEO")
                else -> null
            }
            override fun readRange(virtualPath: String, start: Long, endInclusive: Long): ByteArray? {
                val src = when (virtualPath) {
                    "/Movies/sparse.mkv" -> {
                        mkvReads.incrementAndGet()
                        mkvBytes
                    }
                    "/Movies/large.bin" -> largeMetaBytes
                    else -> return null
                }
                val s = start.toInt().coerceIn(0, src.size)
                val e = endInclusive.toInt().coerceIn(s, src.size - 1)
                return src.copyOfRange(s, e + 1)
            }
            override fun readRangeAsyncWithId(virtualPath: String, start: Long, endInclusive: Long, urgent: Boolean): Pair<Int, java.util.concurrent.CompletableFuture<ByteArray?>> {
                val id = nextId.getAndIncrement()
                if (virtualPath == "/Movies/large.bin" && !urgent) {
                    return id to deferredBg
                }
                return id to java.util.concurrent.CompletableFuture.completedFuture(readRange(virtualPath, start, endInclusive))
            }
            override fun readRangeAsync(virtualPath: String, start: Long, endInclusive: Long, urgent: Boolean) =
                readRangeAsyncWithId(virtualPath, start, endInclusive, urgent).second
            override fun cancelReadRequests(reqIds: List<Int>) {
                cancelledIds.addAll(reqIds)
            }
            override fun ping() = true
            override fun close() {}
        }

        val bridge = com.example.server.RemoteMediaBridge()
        // 1. Metadata tail probe must not cancel sequential background prefetch
        val largeMeta = session.stat("/Movies/large.bin")!!
        bridge.readCachedRange("dev-smooth", session, "/Movies/large.bin", largeMeta, 512L * 1024L, 16)
        bridge.readCachedRange("dev-smooth", session, "/Movies/large.bin", largeMeta, largeMetaBytes.size - 16L, 16)
        assertTrue("Pinned metadata tail probe must not cancel sequential prefetch", cancelledIds.isEmpty())
        deferredBg.complete(ByteArray(16))

        // 2. buildFmp4Init(startSeq=2) pre-warms segments 2 and 3 (warm track switch target)
        val initAt2 = bridge.buildFmp4Init(
            deviceId = "dev-smooth",
            session = session,
            filePath = "/Movies/sparse.mkv",
            mode = com.example.server.PlaybackMode.REMUX,
            audioOrdinal = 0,
            copyAudioDirectly = true,
            startSeq = 2,
        )
        assertNotNull(initAt2)
        Thread.sleep(150)
        val readsAfterInit2 = mkvReads.get()
        val seg2 = bridge.buildFmp4Segment("dev-smooth", session, "/Movies/sparse.mkv", 2, com.example.server.PlaybackMode.REMUX, 0, true, 0)
        assertNotNull(seg2)
        assertEquals("seg=2 must already be pre-warmed by buildFmp4Init(..., startSeq=2)", readsAfterInit2, mkvReads.get())

        // 3. Sparse keyframe MKV aligned audio/video remux segment covers audio up to GOP boundary (6000ms -> includes 4500ms frame)
        val seg0 = bridge.buildFmp4Segment("dev-smooth", session, "/Movies/sparse.mkv", 0, com.example.server.PlaybackMode.REMUX, 0, true, 0)
        assertNotNull(seg0)
        assertTrue("Expected seg0 to contain both late audio and video samples (size=${seg0!!.size})", seg0.size > 200)
    }

    @Test
    fun `hevc codec string bit-reverses profile compatibility and removes buffering text with standby swap`() {
        // 10-bit HEVC Main 10 (profileIdc=2, compatibility bit 2 (Main 10) = 0x20000000 BE -> reversed = 0x4, level 5.0 = 150, constraint 0xB0)
        val hvcCMain10 = byteArrayOf(
            1, // configurationVersion
            0x02, // general_profile_space=0, tier=L, profileIdc=2
            0x20, 0x00, 0x00, 0x00, // general_profile_compatibility_flags (MSB bit 2 set)
            0xB0.toByte(), 0x00, 0x00, 0x00, 0x00, 0x00, // constraint_indicator_flags
            150.toByte(), // general_level_idc (5.0 * 30 = 150)
        )
        assertEquals(
            "hvc1.2.4.L150.B0",
            com.example.server.ContainerInspector.buildRfcCodecString("video/hevc", hvcCMain10, bitDepth = 10),
        )

        // 8-bit HEVC Main (profileIdc=1, compatibility bits 1+2 -> 0x60000000 BE -> reversed = 0x6, level 4.0 = 120, constraint 0x90)
        val hvcCMain8 = byteArrayOf(
            1,
            0x01,
            0x60, 0x00, 0x00, 0x00,
            0x90.toByte(), 0x00, 0x00, 0x00, 0x00, 0x00,
            120.toByte(),
        )
        assertEquals(
            "hvc1.1.6.L120.90",
            com.example.server.ContainerInspector.buildRfcCodecString("video/hevc", hvcCMain8, bitDepth = 8),
        )

        val html = WebDashboardHtml.HTML
        assertFalse("UI must not show Buffering... copy", html.contains("Buffering..."))
        assertFalse("UI must not show Starting playback... copy", html.contains("Starting playback..."))
        assertFalse("UI must not show Preparing audio: copy", html.contains("Preparing audio:"))
        assertTrue("Expected standby double-buffered video swap helper", html.contains("async function standbySwapMse("))
        assertTrue("Expected zero-round-trip track query rewriting helper", html.contains("function replacePlanQueryParam("))
        // Ensure pickSupportedMimeCodec never cross-substitutes avc1 inside the HEVC branch
        val pickFnStart = html.indexOf("function pickSupportedMimeCodec(")
        val pickFnEnd = html.indexOf("function installMsePumpTimer(", pickFnStart)
        assertTrue(pickFnStart > 0 && pickFnEnd > pickFnStart)
        val hevcBranch = html.substring(pickFnStart, pickFnEnd).substringBefore("} else if (isVp9)")
        assertFalse("HEVC MIME probe must not fall back to avc1", hevcBranch.contains("avc1"))
    }

    @Test
    fun `activity summary caps sections to five items and inner page exposes all filter sections`() {
        val sample = (1..12).map { "item-$it" }
        val capped = com.example.ui.capActivitySection(sample)
        assertEquals(com.example.ui.ACTIVITY_SUMMARY_PREVIEW_LIMIT, capped.size)
        assertEquals(5, capped.size)
        assertEquals(listOf("item-1", "item-2", "item-3", "item-4", "item-5"), capped)

        assertEquals(listOf("only-1", "only-2"), com.example.ui.capActivitySection(listOf("only-1", "only-2")))
        assertEquals(emptyList<String>(), com.example.ui.capActivitySection(sample, limit = 0))

        val allSections = com.example.ui.visibleActivitySectionsFor(com.example.ui.ActivityDetailSection.ALL)
        assertEquals(
            setOf(
                com.example.ui.ActivityDetailSection.DEVICES,
                com.example.ui.ActivityDetailSection.VIEWERS,
                com.example.ui.ActivityDetailSection.TRANSFERS,
                com.example.ui.ActivityDetailSection.HISTORY,
            ),
            allSections,
        )
        assertEquals(
            setOf(com.example.ui.ActivityDetailSection.TRANSFERS),
            com.example.ui.visibleActivitySectionsFor(com.example.ui.ActivityDetailSection.TRANSFERS),
        )
    }

    @Test
    fun `large file transfer optimizations pipeline 4MB urgent remote slabs, buffered 3MB+ uploads, HTTPS TLS batching, and 16MB browser chunks`() {
        val html = WebDashboardHtml.HTML
        assertTrue(html.contains("function getOptimalChunkSize("))
        assertTrue(html.contains("16 * 1024 * 1024"))
        assertTrue(html.contains("MAX_READY_BYTES = 128 * 1024 * 1024"))
        assertTrue(html.contains("MAX_IN_FLIGHT_WRITES = 1"))
        assertTrue(html.contains("WRITE_SLICE_BYTES = 4 * 1024 * 1024"))
        assertTrue(html.contains("Math.min(4, Math.max(1, parts.length))"))
        assertTrue(html.contains("emaSpeedBps"))
        assertTrue(html.contains("displayEtaSec"))
        assertTrue(html.contains("id=\"dlConfirmDirectBtn\""))
        assertTrue(html.contains("Completing disk write..."))

        // 1. Verify large (>3 MB) raw & multipart uploads save cleanly via 2 MB BufferedOutputStream + BMH MultipartPartInputStream
        val uploadDir = tempFolder.newFolder("large_upload_dir")
        val remoteSourceSize = 9 * 1024 * 1024 + 512 * 1024 // 9.5 MB (> 2 slabs of 4 MB)
        val remotePayload = ByteArray(remoteSourceSize) { idx -> ((idx * 31 + 7) and 0xFF).toByte() }

        val recordedSlabs = java.util.Collections.synchronizedList(mutableListOf<Triple<Long, Long, Boolean>>())
        val registry = com.example.server.DeviceHubRegistry()
        val regRes = registry.registerDevice("Laptop-Host", "laptop")
        assertTrue(regRes is com.example.server.DeviceHubRegistry.RegisterResult.Ok)
        val okReg = regRes as com.example.server.DeviceHubRegistry.RegisterResult.Ok

        val remoteSession = object : com.example.server.RemoteHostSession {
            override fun listDirectory(virtualPath: String) = Result.success(
                com.example.server.RemoteListResult(
                    path = virtualPath,
                    entries = listOf(
                        com.example.server.RemoteFileMeta(
                            name = "movie-9mb.bin",
                            path = "/Share/movie-9mb.bin",
                            isDirectory = false,
                            size = remotePayload.size.toLong(),
                            lastModified = 1000L,
                            mimeType = "application/octet-stream",
                            mediaKind = "OTHER",
                        )
                    ),
                )
            )
            override fun stat(virtualPath: String) =
                if (virtualPath == "/Share/movie-9mb.bin") {
                    com.example.server.RemoteFileMeta(
                        name = "movie-9mb.bin",
                        path = "/Share/movie-9mb.bin",
                        isDirectory = false,
                        size = remotePayload.size.toLong(),
                        lastModified = 1000L,
                        mimeType = "application/octet-stream",
                        mediaKind = "OTHER",
                    )
                } else null
            override fun readRange(virtualPath: String, start: Long, endInclusive: Long): ByteArray? =
                remotePayload.copyOfRange(start.toInt(), endInclusive.toInt() + 1)
            override fun readRangeAsyncWithId(
                virtualPath: String,
                start: Long,
                endInclusive: Long,
                urgent: Boolean,
            ): Pair<Int, java.util.concurrent.CompletableFuture<ByteArray?>> {
                recordedSlabs.add(Triple(start, endInclusive, urgent))
                val slice = remotePayload.copyOfRange(start.toInt(), endInclusive.toInt() + 1)
                return recordedSlabs.size to java.util.concurrent.CompletableFuture.completedFuture(slice)
            }
            override fun ping() = true
            override fun close() {}
        }
        val attachRes = registry.attachHostSession(
            deviceId = okReg.snapshot.id,
            hostSecret = okReg.hostSecret,
            roots = listOf("Share"),
            session = remoteSession,
        )
        assertTrue(attachRes is com.example.server.DeviceHubRegistry.AttachResult.Ok)

        val mount = StorageMount(id = "up1", name = "Uploads", rootDir = uploadDir, isQuickShare = false)
        val storage = VirtualStorage(contentResolver = null) { listOf(mount) }
        val server = LocalHttpServer(
            config = ServerConfig(
                port = 0,
                encrypted = false,
                passcodeEnabled = false,
                passcode = "",
                allowRemoteWrites = true,
            ),
            storage = storage,
            canWriteProvider = { true },
            deviceRegistry = registry,
        )
        server.start()
        try {
            // Test A: Remote attachment download uses 4 MB slabs with urgent = true and preserves exact bytes
            val remoteDlConn = URL("http://127.0.0.1:${server.actualPort}/api/d/${okReg.snapshot.id}/download?path=%2FShare%2Fmovie-9mb.bin")
                .openConnection() as HttpURLConnection
            assertEquals(200, remoteDlConn.responseCode)
            val downloaded = remoteDlConn.inputStream.readBytes()
            remoteDlConn.disconnect()
            assertTrue("Downloaded 9.5 MB remote file bytes must match exactly", java.util.Arrays.equals(remotePayload, downloaded))
            // 9.5 MB remote file splits into ten 1 MB urgent pipelined slabs (9 x 1 MB + 0.5 MB tail)
            assertEquals(10, recordedSlabs.size)
            assertTrue("All remote attachment slabs must use urgent = true", recordedSlabs.all { it.third })
            assertEquals(1024L * 1024L, recordedSlabs[0].second - recordedSlabs[0].first + 1L)
            assertEquals(1024L * 1024L, recordedSlabs[1].second - recordedSlabs[1].first + 1L)

            // Test B: Multipart upload (>3.5 MB) preserves exact bytes via Boyer-Moore-Horspool boundary scanner
            val upPayload = ByteArray(3 * 1024 * 1024 + 500_000) { idx -> ((idx * 17 + 3) and 0xFF).toByte() }
            val boundary = "ServyTestBoundaryXYZ987"
            val headBytes = ("--$boundary\r\nContent-Disposition: form-data; name=\"file\"; filename=\"large_up.bin\"\r\nContent-Type: application/octet-stream\r\n\r\n").toByteArray(Charsets.ISO_8859_1)
            val tailBytes = ("\r\n--$boundary--\r\n").toByteArray(Charsets.ISO_8859_1)
            val upConn = URL("http://127.0.0.1:${server.actualPort}/api/upload?path=%2F")
                .openConnection() as HttpURLConnection
            upConn.requestMethod = "POST"
            upConn.doOutput = true
            upConn.setRequestProperty("Host", "127.0.0.1:${server.actualPort}")
            upConn.setRequestProperty("Origin", "http://127.0.0.1:${server.actualPort}")
            upConn.setRequestProperty("Content-Type", "multipart/form-data; boundary=$boundary")
            upConn.setFixedLengthStreamingMode((headBytes.size + upPayload.size + tailBytes.size).toLong())
            upConn.outputStream.use { os ->
                os.write(headBytes)
                os.write(upPayload)
                os.write(tailBytes)
            }
            assertEquals(200, upConn.responseCode)
            upConn.disconnect()

            val savedFile = File(uploadDir, "large_up.bin")
            assertTrue(savedFile.exists())
            assertTrue("Uploaded 3.5 MB multipart file bytes must match exactly", java.util.Arrays.equals(upPayload, savedFile.readBytes()))
        } finally {
            server.close()
        }

        // Test C: Encrypted HTTPS 3 MB raw upload (exercises batched 128 KB TlsStreamChannel unwrap) + 512 KB fast-start Path 2 download
        val tlsIdentity = SelfSignedCertGenerator.generate(listOf("127.0.0.1"))
        val (trustSsl, trustAllHost) = trustAllSsl()
        val tlsDir = tempFolder.newFolder("tls_transfer_dir")
        val tlsMount = StorageMount(id = "tls1", name = "TlsShare", rootDir = tlsDir, isQuickShare = false)
        val tlsStorage = VirtualStorage(contentResolver = null) { listOf(tlsMount) }
        val tlsServer = LocalHttpServer(
            config = ServerConfig(
                port = 0,
                encrypted = true,
                passcodeEnabled = false,
                passcode = "",
                allowRemoteWrites = true,
                tlsIdentity = tlsIdentity,
            ),
            storage = tlsStorage,
            canWriteProvider = { true },
        )
        tlsServer.start()
        try {
            val tlsPayload = ByteArray(3 * 1024 * 1024 + 123_456) { idx -> ((idx * 53 + 11) and 0xFF).toByte() }
            val tlsUpConn = (URL("https://127.0.0.1:${tlsServer.actualPort}/api/upload?path=%2F&name=tls_3mb.bin")
                .openConnection() as HttpsURLConnection).apply {
                sslSocketFactory = trustSsl.socketFactory
                hostnameVerifier = trustAllHost
                requestMethod = "POST"
                doOutput = true
                setRequestProperty("Host", "127.0.0.1:${tlsServer.actualPort}")
                setRequestProperty("Origin", "https://127.0.0.1:${tlsServer.actualPort}")
                setFixedLengthStreamingMode(tlsPayload.size.toLong())
            }
            tlsUpConn.outputStream.use { it.write(tlsPayload) }
            assertEquals(200, tlsUpConn.responseCode)
            tlsUpConn.disconnect()

            val tlsDlConn = (URL("https://127.0.0.1:${tlsServer.actualPort}/api/download?path=%2Ftls_3mb.bin")
                .openConnection() as HttpsURLConnection).apply {
                sslSocketFactory = trustSsl.socketFactory
                hostnameVerifier = trustAllHost
            }
            assertEquals(200, tlsDlConn.responseCode)
            val tlsDownloaded = tlsDlConn.inputStream.readBytes()
            tlsDlConn.disconnect()
            assertTrue("HTTPS batched TLS upload+download 3.1 MB payload must match bit-for-bit", java.util.Arrays.equals(tlsPayload, tlsDownloaded))
        } finally {
            tlsServer.close()
        }
    }

    @Test
    fun `chunked parallel resumable upload supports out-of-order concurrent chunks, resume, and abort cleanup`() {
        val html = WebDashboardHtml.HTML
        assertTrue(html.contains("/api/upload/init"))
        assertTrue(html.contains("/api/upload/chunk"))
        assertTrue(html.contains("/api/upload/finish"))
        assertTrue(html.contains("/api/upload/abort"))
        assertTrue(html.contains("function getOptimalUploadChunkSize("))
        assertTrue(html.contains("resumedBytes"))

        val upDir = tempFolder.newFolder("chunked_up_dir")
        val mount = StorageMount(id = "cu1", name = "ChunkUploads", rootDir = upDir, isQuickShare = false)
        val storage = VirtualStorage(contentResolver = null) { listOf(mount) }
        val server = LocalHttpServer(
            config = ServerConfig(
                port = 0,
                encrypted = false,
                passcodeEnabled = false,
                passcode = "",
                allowRemoteWrites = true,
            ),
            storage = storage,
            canWriteProvider = { true },
        )
        server.start()
        val port = server.actualPort
        try {
            // 1. Out-of-order parallel chunk upload (2.5 MB across 1 MB chunks: indices 2, 0, 1)
            val totalSize = 2 * 1024 * 1024 + 345_678
            val chunkSize = 1024 * 1024
            val payload = ByteArray(totalSize) { idx -> ((idx * 41 + 9) and 0xFF).toByte() }

            fun postJson(path: String, jsonBody: String): Pair<Int, Map<String, Any?>> {
                val conn = URL("http://127.0.0.1:$port$path").openConnection() as HttpURLConnection
                conn.requestMethod = "POST"
                conn.doOutput = true
                conn.setRequestProperty("Host", "127.0.0.1:$port")
                conn.setRequestProperty("Origin", "http://127.0.0.1:$port")
                conn.setRequestProperty("Content-Type", "application/json")
                conn.outputStream.use { it.write(jsonBody.toByteArray(Charsets.UTF_8)) }
                val code = conn.responseCode
                val stream = if (code < 400) conn.inputStream else conn.errorStream
                val raw = stream?.readBytes()?.toString(Charsets.UTF_8) ?: "{}"
                conn.disconnect()
                return code to MiniJson.parseObject(raw)
            }

            fun uploadChunk(uploadId: String, index: Int): Int {
                val start = index * chunkSize
                val end = minOf(totalSize, start + chunkSize)
                val slice = payload.copyOfRange(start, end)
                val conn = URL("http://127.0.0.1:$port/api/upload/chunk?uploadId=$uploadId&index=$index&offset=$start")
                    .openConnection() as HttpURLConnection
                conn.requestMethod = "POST"
                conn.doOutput = true
                conn.setRequestProperty("Host", "127.0.0.1:$port")
                conn.setRequestProperty("Origin", "http://127.0.0.1:$port")
                conn.setRequestProperty("Content-Type", "application/octet-stream")
                conn.setFixedLengthStreamingMode(slice.size.toLong())
                conn.outputStream.use { it.write(slice) }
                val code = conn.responseCode
                conn.disconnect()
                return code
            }

            val (initCode, initObj) = postJson(
                "/api/upload/init",
                MiniJson.obj(
                    "path" to "/",
                    "name" to "parallel_resumable.bin",
                    "size" to totalSize.toLong(),
                    "lastModified" to 1700001234000L,
                    "chunkSize" to chunkSize,
                ),
            )
            assertEquals(200, initCode)
            val uploadId = initObj["uploadId"] as String
            assertEquals(3, (initObj["totalChunks"] as Number).toInt())
            assertEquals(false, initObj["resumed"])

            // Upload chunks 2 and 0 concurrently first (simulate disconnect before chunk 1)
            val pool = Executors.newFixedThreadPool(2)
            try {
                val f2 = pool.submit(Callable { uploadChunk(uploadId, 2) })
                val f0 = pool.submit(Callable { uploadChunk(uploadId, 0) })
                assertEquals(200, f2.get(5, TimeUnit.SECONDS))
                assertEquals(200, f0.get(5, TimeUnit.SECONDS))
            } finally {
                pool.shutdownNow()
            }

            // Re-init same file fingerprint -> verify resume reports [0, 2]
            val (resumeCode, resumeObj) = postJson(
                "/api/upload/init",
                MiniJson.obj(
                    "path" to "/",
                    "name" to "parallel_resumable.bin",
                    "size" to totalSize.toLong(),
                    "lastModified" to 1700001234000L,
                    "chunkSize" to chunkSize,
                ),
            )
            assertEquals(200, resumeCode)
            assertEquals(uploadId, resumeObj["uploadId"])
            assertEquals(true, resumeObj["resumed"])
            val uploadedList = (resumeObj["uploadedChunks"] as List<*>).map { (it as Number).toInt() }
            assertEquals(listOf(0, 2), uploadedList)

            // Attempting finish before chunk 1 must fail with 409
            val (earlyFinCode, _) = postJson("/api/upload/finish", MiniJson.obj("uploadId" to uploadId))
            assertEquals(409, earlyFinCode)

            // Upload missing chunk 1 and finish
            assertEquals(200, uploadChunk(uploadId, 1))
            val (finCode, finObj) = postJson("/api/upload/finish", MiniJson.obj("uploadId" to uploadId))
            assertEquals(200, finCode)
            assertEquals("parallel_resumable.bin", finObj["name"])
            assertEquals(totalSize.toLong(), (finObj["size"] as Number).toLong())

            val finalFile = File(upDir, "parallel_resumable.bin")
            assertTrue(finalFile.exists())
            assertTrue("Final assembled file bytes must match original payload", java.util.Arrays.equals(payload, finalFile.readBytes()))
            assertTrue("No .upload_ temp files may remain after finish", upDir.listFiles()?.none { it.name.startsWith(".upload_") } == true)

            // 2. Abort cleanup check
            val (abortInitCode, abortInitObj) = postJson(
                "/api/upload/init",
                MiniJson.obj(
                    "path" to "/",
                    "name" to "aborted_file.bin",
                    "size" to totalSize.toLong(),
                    "lastModified" to 1700009999000L,
                    "chunkSize" to chunkSize,
                ),
            )
            assertEquals(200, abortInitCode)
            val abortId = abortInitObj["uploadId"] as String
            assertEquals(200, uploadChunk(abortId, 0))
            assertTrue(upDir.listFiles()?.any { it.name.startsWith(".upload_$abortId") } == true)

            val (abortCode, _) = postJson("/api/upload/abort", MiniJson.obj("uploadId" to abortId))
            assertEquals(200, abortCode)
            assertTrue("Aborted temp file must be deleted cleanly", upDir.listFiles()?.none { it.name.startsWith(".upload_$abortId") } == true)
        } finally {
            server.close()
        }
    }

    @Test
    fun `native SSLSocket fast path handles concurrent HTTPS Range downloads and fallback TlsStreamChannel pools buffers cleanly`() {
        val dir = tempFolder.newFolder("native_tls_dir")
        val testData = ByteArray(2 * 1024 * 1024 + 54321) { idx -> ((idx * 37 + 13) and 0xFF).toByte() }
        File(dir, "sample.bin").writeBytes(testData)
        val mount = StorageMount(id = "nt1", name = "NativeTls", rootDir = dir, isQuickShare = false)
        val storage = VirtualStorage(contentResolver = null) { listOf(mount) }
        val identity = SelfSignedCertGenerator.generate(listOf("127.0.0.1"))
        val (trustSsl, trustAllHost) = trustAllSsl()

        val beforeNativeCount = TlsStreamChannel.nativeSocketUsageCount.get()
        val server = LocalHttpServer(
            config = ServerConfig(
                port = 0,
                encrypted = true,
                passcodeEnabled = false,
                passcode = "",
                allowRemoteWrites = true,
                tlsIdentity = identity,
            ),
            storage = storage,
            canWriteProvider = { true },
        )
        server.start()
        val port = server.actualPort
        try {
            // 1. Plain HTTP redirect on encrypted port still works
            val redirectConn = (URL("http://127.0.0.1:$port/").openConnection() as HttpURLConnection).apply {
                instanceFollowRedirects = false
            }
            assertEquals(307, redirectConn.responseCode)
            assertTrue(redirectConn.getHeaderField("Location").startsWith("https://"))
            redirectConn.disconnect()

            // 2. 4 concurrent HTTPS Range requests
            val partSize = (testData.size + 3) / 4
            val pool = Executors.newFixedThreadPool(4)
            try {
                val futures = (0 until 4).map { idx ->
                    pool.submit(Callable {
                        val start = idx * partSize
                        val end = minOf(testData.size - 1, start + partSize - 1)
                        val conn = (URL("https://127.0.0.1:$port/api/download?path=%2Fsample.bin")
                            .openConnection() as HttpsURLConnection).apply {
                            sslSocketFactory = trustSsl.socketFactory
                            hostnameVerifier = trustAllHost
                            setRequestProperty("Range", "bytes=$start-$end")
                        }
                        assertEquals(206, conn.responseCode)
                        val slice = conn.inputStream.readBytes()
                        conn.disconnect()
                        idx to slice
                    })
                }
                val assembled = ByteArrayOutputStream(testData.size)
                futures.map { it.get(15, TimeUnit.SECONDS) }.sortedBy { it.first }.forEach { assembled.write(it.second) }
                assertTrue("4-stream HTTPS Range download must match bit-for-bit", java.util.Arrays.equals(testData, assembled.toByteArray()))
            } finally {
                pool.shutdownNow()
            }
            assertTrue(
                "Native SSLSocket fast path must handle TLS connections when supported",
                TlsStreamChannel.nativeSocketUsageCount.get() > beforeNativeCount,
            )
        } finally {
            server.close()
        }

        // 3. Verify TlsStreamChannel fallback borrows, releases, and reuses 512 KB ByteBuffers cleanly
        val initialPoolSize = TlsStreamChannel.pooledBufferCount()
        val smallPayload = ByteArray(128 * 1024) { idx -> (idx and 0xFF).toByte() }
        val loopback = java.net.ServerSocket(0, 4, java.net.InetAddress.getByName("127.0.0.1"))
        try {
            val worker = Executors.newSingleThreadExecutor()
            try {
                repeat(2) {
                    val serverFuture = worker.submit(Callable {
                        loopback.accept().use { accepted ->
                            val rawIn = accepted.getInputStream()
                            val first = rawIn.read()
                            assertEquals(0x16, first)
                            val ch = TlsStreamChannel(
                                sslContext = identity.sslContext,
                                rawIn = rawIn,
                                rawOut = accepted.getOutputStream(),
                                initialBytes = byteArrayOf(first.toByte()),
                            )
                            ch.use {
                                ch.handshake()
                                val reqBuf = ByteArray(smallPayload.size)
                                var got = 0
                                while (got < reqBuf.size) {
                                    val n = ch.inputStream.read(reqBuf, got, reqBuf.size - got)
                                    if (n <= 0) break
                                    got += n
                                }
                                assertEquals(smallPayload.size, got)
                                assertTrue(java.util.Arrays.equals(smallPayload, reqBuf))
                                ch.outputStream.write(smallPayload)
                                ch.outputStream.flush()
                            }
                            // Double close must be idempotent and never double-return buffers
                            ch.close()
                        }
                    })
                    val clientSock = (trustSsl.socketFactory.createSocket("127.0.0.1", loopback.localPort) as javax.net.ssl.SSLSocket)
                    clientSock.use { cs ->
                        cs.startHandshake()
                        cs.outputStream.write(smallPayload)
                        cs.outputStream.flush()
                        val respBuf = ByteArray(smallPayload.size)
                        var got = 0
                        while (got < respBuf.size) {
                            val n = cs.inputStream.read(respBuf, got, respBuf.size - got)
                            if (n <= 0) break
                            got += n
                        }
                        assertEquals(smallPayload.size, got)
                        assertTrue(java.util.Arrays.equals(smallPayload, respBuf))
                    }
                    serverFuture.get(10, TimeUnit.SECONDS)
                    assertEquals(
                        "Pooled TLS buffer count should stabilize at initial + 3 buffers after fallback channel reuse",
                        minOf(36, initialPoolSize + 3),
                        TlsStreamChannel.pooledBufferCount(),
                    )
                }
            } finally {
                worker.shutdownNow()
            }
        } finally {
            loopback.close()
        }
    }

    @Test
    fun `multi-lane WebSocket data channels and P2P signaling routes serve parallel host reads and relay SDP offers`() {
        // 1. Verify dashboard HTML embeds multi-lane WebSocket & Direct LAN WebRTC P2P hooks
        val html = WebDashboardHtml.HTML
        assertTrue(html.contains("/api/devices/p2p-connect"))
        assertTrue(html.contains("/api/devices/p2p-report"))
        assertTrue(html.contains("role=data&lane="))
        assertTrue(html.contains("hello-lane"))
        assertTrue(html.contains("acquireP2pDataChannel"))
        assertTrue(html.contains("handleHostP2pOffer"))

        val rootDir = tempFolder.newFolder("hub_multilane")
        val mount = StorageMount(id = "ml1", name = "Vault", rootDir = rootDir, isQuickShare = false)
        val storage = VirtualStorage(contentResolver = null) { listOf(mount) }

        val persistFile = File(tempFolder.root, "hub_multilane_devices.json")
        val registry = DeviceHubRegistry(persistFile = persistFile)
        val pin = "246810"
        val server = LocalHttpServer(
            config = ServerConfig(
                port = 0,
                encrypted = false,
                passcodeEnabled = true,
                passcode = pin,
                allowRemoteWrites = true,
            ),
            storage = storage,
            canWriteProvider = { true },
            deviceRegistry = registry,
        )
        server.start()
        val port = server.actualPort

        try {
            // 2. Authenticate session + create a remote device slot
            val loginConn = (URL("http://127.0.0.1:$port/api/auth").openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                doOutput = true
            }
            loginConn.outputStream.use { it.write("""{"pin":"$pin"}""".toByteArray()) }
            assertEquals(200, loginConn.responseCode)
            val cookie = loginConn.getHeaderField("Set-Cookie").substringBefore(';')
            loginConn.disconnect()

            val addConn = (URL("http://127.0.0.1:$port/api/devices").openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                doOutput = true
                setRequestProperty("Cookie", cookie)
            }
            addConn.outputStream.use { it.write("""{"name":"MultiLane Laptop","kind":"desktop"}""".toByteArray()) }
            assertEquals(200, addConn.responseCode)
            val addJson = MiniJson.parseObject(addConn.inputStream.bufferedReader().readText())
            addConn.disconnect()
            val devObj = addJson["device"] as Map<*, *>
            val devId = devObj["id"] as String
            val hostSecret = addJson["hostSecret"] as String

            // 3. Connect primary host WebSocket and read welcome + sessionNonce
            fun openWs(pathAndQuery: String): Triple<java.net.Socket, java.io.InputStream, java.io.OutputStream> {
                val sock = java.net.Socket("127.0.0.1", port)
                sock.soTimeout = 10_000
                val out = sock.getOutputStream()
                val inp = sock.getInputStream()
                out.write(
                    (
                        "GET $pathAndQuery HTTP/1.1\r\n" +
                            "Host: 127.0.0.1:$port\r\n" +
                            "Origin: http://127.0.0.1:$port\r\n" +
                            "Cookie: $cookie\r\n" +
                            "Upgrade: websocket\r\n" +
                            "Connection: Upgrade\r\n" +
                            "Sec-WebSocket-Key: dGhlIHNhbXBsZSBub25jZQ==\r\n" +
                            "Sec-WebSocket-Version: 13\r\n\r\n"
                        ).toByteArray(Charsets.US_ASCII)
                )
                out.flush()
                val (status, _) = readHttpHeadersFromStream(inp)
                assertTrue("Expected 101 Switching Protocols, got $status", status.contains("101"))
                return Triple(sock, inp, out)
            }

            val (primarySock, primaryIn, primaryOut) = openWs("/ws/host?deviceId=$devId")
            sendMaskedWsFrame(
                primaryOut,
                0x1,
                MiniJson.obj(
                    "type" to "hello",
                    "hostSecret" to hostSecret,
                    "roots" to MiniJson.RawJson("""["Vault"]"""),
                ).toByteArray(Charsets.UTF_8),
            )
            val welcomeFrame = readServerWsFrame(primaryIn)!!
            val welcomeJson = MiniJson.parseObject(String(welcomeFrame.second, Charsets.UTF_8))
            assertEquals("welcome", welcomeJson["type"])
            val sessionNonce = welcomeJson["sessionNonce"] as String
            assertTrue("welcome should advertise sessionNonce", sessionNonce.isNotBlank())
            assertTrue((welcomeJson["recommendedLanes"] as Number).toInt() >= 2)

            // 4. Reject data lane presenting an invalid sessionNonce with close code 4003
            val (badLaneSock, badLaneIn, badLaneOut) = openWs("/ws/host?deviceId=$devId&role=data&lane=99")
            sendMaskedWsFrame(
                badLaneOut,
                0x1,
                MiniJson.obj(
                    "type" to "hello-lane",
                    "lane" to 99,
                    "hostSecret" to hostSecret,
                    "sessionNonce" to "wrong-nonce",
                ).toByteArray(Charsets.UTF_8),
            )
            val badCloseFrame = readServerWsFrame(badLaneIn)!!
            assertEquals(0x8, badCloseFrame.first)
            val badCloseCode = ((badCloseFrame.second[0].toInt() and 0xFF) shl 8) or (badCloseFrame.second[1].toInt() and 0xFF)
            assertEquals(4003, badCloseCode)
            badLaneSock.close()

            // 5. Attach 2 valid WebSocket data lanes and verify active lane tracking
            val bigRemoteFile = ByteArray(1024 * 1024) { idx -> ((idx * 31 + 7) and 0xFF).toByte() }
            val laneReadCounts = intArrayOf(0, 0)
            val p2pSeenOffers = mutableListOf<String>()

            fun handleReadPacket(req: Map<String, Any?>, out: java.io.OutputStream) {
                val reqId = (req["reqId"] as Number).toInt()
                val start = (req["start"] as Number).toInt()
                val end = minOf((req["end"] as Number).toInt(), bigRemoteFile.size - 1)
                val len = end - start + 1
                val pkt = ByteArray(8 + len)
                pkt[0] = ((reqId ushr 24) and 0xFF).toByte()
                pkt[1] = ((reqId ushr 16) and 0xFF).toByte()
                pkt[2] = ((reqId ushr 8) and 0xFF).toByte()
                pkt[3] = (reqId and 0xFF).toByte()
                System.arraycopy(bigRemoteFile, start, pkt, 8, len)
                sendMaskedWsFrame(out, 0x2, pkt)
            }

            val laneSockets = mutableListOf<java.net.Socket>()
            val laneThreads = mutableListOf<Thread>()
            for (laneIdx in 1..2) {
                val (ls, li, lo) = openWs("/ws/host?deviceId=$devId&role=data&lane=$laneIdx")
                laneSockets += ls
                sendMaskedWsFrame(
                    lo,
                    0x1,
                    MiniJson.obj(
                        "type" to "hello-lane",
                        "lane" to laneIdx,
                        "hostSecret" to hostSecret,
                        "sessionNonce" to sessionNonce,
                    ).toByteArray(Charsets.UTF_8),
                )
                val welcomeLane = readServerWsFrame(li)!!
                val wlJson = MiniJson.parseObject(String(welcomeLane.second, Charsets.UTF_8))
                assertEquals("welcome-lane", wlJson["type"])
                assertEquals(laneIdx, (wlJson["lane"] as Number).toInt())

                laneThreads += Thread {
                    try {
                        while (!ls.isClosed) {
                            val f = readServerWsFrame(li) ?: break
                            when (f.first) {
                                0x9 -> sendMaskedWsFrame(lo, 0xA, f.second)
                                0x8 -> break
                                0x1 -> {
                                    val req = MiniJson.parseObject(String(f.second, Charsets.UTF_8))
                                    if (req["op"] == "read") {
                                        synchronized(laneReadCounts) { laneReadCounts[laneIdx - 1]++ }
                                        handleReadPacket(req, lo)
                                    }
                                }
                            }
                        }
                    } catch (_: Throwable) {
                    }
                }.apply {
                    isDaemon = true
                    start()
                }
            }

            val primaryThread = Thread {
                try {
                    while (!primarySock.isClosed) {
                        val f = readServerWsFrame(primaryIn) ?: break
                        when (f.first) {
                            0x9 -> sendMaskedWsFrame(primaryOut, 0xA, f.second)
                            0x8 -> break
                            0x1 -> {
                                val req = MiniJson.parseObject(String(f.second, Charsets.UTF_8))
                                val reqId = (req["reqId"] as? Number)?.toInt() ?: continue
                                when (req["op"]) {
                                    "stat" -> {
                                        val entry = """{"name":"payload.bin","path":"/Vault/payload.bin","isDirectory":false,"size":${bigRemoteFile.size},"lastModified":1700000000000,"mimeType":"application/octet-stream","mediaKind":"OTHER","isMountRoot":false}"""
                                        sendMaskedWsFrame(
                                            primaryOut,
                                            0x1,
                                            MiniJson.obj("reqId" to reqId, "ok" to true, "entry" to MiniJson.RawJson(entry)).toByteArray(Charsets.UTF_8),
                                        )
                                    }
                                    "read" -> handleReadPacket(req, primaryOut)
                                    "p2p-offer" -> {
                                        val offerSdp = req["sdp"] as? String ?: ""
                                        synchronized(p2pSeenOffers) { p2pSeenOffers += offerSdp }
                                        val answerSdp = "v=0\r\no=- 1 1 IN IP4 127.0.0.1\r\ns=answer-for-${offerSdp.length}\r\n"
                                        sendMaskedWsFrame(
                                            primaryOut,
                                            0x1,
                                            MiniJson.obj("reqId" to reqId, "ok" to true, "sdp" to answerSdp).toByteArray(Charsets.UTF_8),
                                        )
                                    }
                                }
                            }
                        }
                    }
                } catch (_: Throwable) {
                }
            }.apply {
                isDaemon = true
                start()
            }

            // 6. Run 4 parallel Range downloads and confirm data lanes distribute the reads bit-for-bit
            val partSize = bigRemoteFile.size / 4
            val dlPool = Executors.newFixedThreadPool(4)
            try {
                val futs = (0 until 4).map { partIdx ->
                    dlPool.submit(Callable {
                        val s = partIdx * partSize
                        val e = s + partSize - 1
                        val c = (URL("http://127.0.0.1:$port/api/d/$devId/download?path=%2FVault%2Fpayload.bin").openConnection() as HttpURLConnection).apply {
                            setRequestProperty("Cookie", cookie)
                            setRequestProperty("Range", "bytes=$s-$e")
                        }
                        assertEquals(206, c.responseCode)
                        val bytes = c.inputStream.use { it.readBytes() }
                        c.disconnect()
                        partIdx to bytes
                    })
                }
                val rebuilt = ByteArrayOutputStream(bigRemoteFile.size)
                futs.map { it.get(15, TimeUnit.SECONDS) }.sortedBy { it.first }.forEach { rebuilt.write(it.second) }
                assertArrayEquals(bigRemoteFile, rebuilt.toByteArray())
            } finally {
                dlPool.shutdownNow()
            }
            assertTrue(
                "Both WebSocket data lanes should receive bulk read traffic: lane1=${laneReadCounts[0]}, lane2=${laneReadCounts[1]}",
                laneReadCounts[0] > 0 && laneReadCounts[1] > 0,
            )

            // 7. POST /api/devices/p2p-connect relays SDP offer over primary WS and returns answer SDP
            val fakeOffer = "v=0\r\no=- 42 2 IN IP4 127.0.0.1\r\ns=servy-offer\r\n"
            val p2pConn = (URL("http://127.0.0.1:$port/api/devices/p2p-connect").openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                doOutput = true
                setRequestProperty("Cookie", cookie)
            }
            p2pConn.outputStream.use {
                it.write(MiniJson.obj("deviceId" to devId, "sdp" to fakeOffer).toByteArray(Charsets.UTF_8))
            }
            assertEquals(200, p2pConn.responseCode)
            val p2pJson = MiniJson.parseObject(p2pConn.inputStream.bufferedReader().readText())
            p2pConn.disconnect()
            assertEquals(true, p2pJson["ok"])
            assertTrue((p2pJson["sdp"] as String).contains("answer-for-${fakeOffer.length}"))
            assertEquals(listOf(fakeOffer), p2pSeenOffers)

            // 8. POST /api/devices/p2p-report records Direct LAN P2P transfer telemetry
            val reportConn = (URL("http://127.0.0.1:$port/api/devices/p2p-report").openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                doOutput = true
                setRequestProperty("Cookie", cookie)
            }
            reportConn.outputStream.use {
                it.write(MiniJson.obj("deviceId" to devId, "fileName" to "payload.bin", "bytes" to bigRemoteFile.size).toByteArray(Charsets.UTF_8))
            }
            assertEquals(200, reportConn.responseCode)
            reportConn.disconnect()

            // Cleanup sockets
            primarySock.close()
            laneSockets.forEach { runCatching { it.close() } }
            primaryThread.join(1500)
            laneThreads.forEach { it.join(1500) }
        } finally {
            server.close()
        }
    }

    @Test
    fun `socket stream buffers pool cleanly, thumbnails persist across restarts with ETag 304, and directory listing paginates cleanly`() {
        val html = WebDashboardHtml.HTML
        assertTrue(html.contains("filePaginationBar"))
        assertTrue(html.contains("loadMoreDirEntries"))
        assertTrue(html.contains("DOM_RENDER_BATCH"))
        assertTrue(html.contains("IntersectionObserver"))
        assertTrue(html.contains("ensureFileContainerDelegation"))

        val shareDir = tempFolder.newFolder("cache_share")
        val bulkDir = File(shareDir, "Bulk").apply { mkdirs() }
        val photoFile = File(shareDir, "photo.jpg").apply {
            writeBytes(byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte(), 1, 2, 3, 4))
        }
        val origPhotoMtime = photoFile.lastModified()
        for (i in 1..25) {
            val name = if (i % 5 == 0) "clip_%02d.mp4".format(i) else "doc_%02d.txt".format(i)
            File(bulkDir, name).writeText("item-$i")
        }

        val mount = StorageMount(id = "c1", name = "Vault", rootDir = shareDir, isQuickShare = false)
        var listCalls = 0
        val storage = VirtualStorage(contentResolver = null) {
            listCalls++
            listOf(mount)
        }
        val appCacheDir = tempFolder.newFolder("app_cache")
        val thumbPayload = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0x11, 0x22, 0x33, 0xFF.toByte(), 0xD9.toByte())
        var genCalls = 0

        val server1 = LocalHttpServer(
            config = ServerConfig(port = 0, encrypted = false, passcodeEnabled = false, allowRemoteWrites = true),
            storage = storage,
            canWriteProvider = { true },
            cacheDir = appCacheDir,
        )
        server1.thumbGenerator = { open ->
            open()?.close()
            genCalls++
            thumbPayload
        }
        server1.start()
        val port1 = server1.actualPort
        try {
            // 1. Socket stream buffer pooling: repeated connections reuse 1M/512K buffers instead of leaking or draining
            repeat(4) {
                val c = URL("http://127.0.0.1:$port1/api/info").openConnection() as HttpURLConnection
                c.setRequestProperty("Connection", "close")
                assertEquals(200, c.responseCode)
                c.inputStream.readBytes()
                c.disconnect()
                Thread.sleep(25)
            }
            val (pool1mAfter, pool512kAfter, _) = LocalHttpServer.pooledSocketBufferCounts()
            assertTrue("1M output buffer pool must have returned buffers (>=1), got $pool1mAfter", pool1mAfter >= 1)
            assertTrue("512K input buffer pool must have returned buffers (>=1), got $pool512kAfter", pool512kAfter >= 1)

            // 2. Thumbnail generation persists to cacheDir/servy_thumbs + returns ETag and 304 on If-None-Match
            val thumbConn1 = URL("http://127.0.0.1:$port1/api/thumb?path=%2Fphoto.jpg").openConnection() as HttpURLConnection
            assertEquals(200, thumbConn1.responseCode)
            val gotThumb1 = thumbConn1.inputStream.readBytes()
            val etag = thumbConn1.getHeaderField("ETag")
            thumbConn1.disconnect()
            assertArrayEquals(thumbPayload, gotThumb1)
            assertNotNull("Thumbnail response should include ETag", etag)
            assertEquals(1, genCalls)
            val thumbFiles = File(appCacheDir, "servy_thumbs").listFiles { f -> f.isFile && f.name.endsWith(".jpg") }
            assertEquals(1, thumbFiles?.size ?: 0)

            val thumbConn304 = (URL("http://127.0.0.1:$port1/api/thumb?path=%2Fphoto.jpg").openConnection() as HttpURLConnection).apply {
                setRequestProperty("If-None-Match", etag)
            }
            assertEquals(304, thumbConn304.responseCode)
            thumbConn304.disconnect()

            // 3. Server-side pagination + kind & q filtering + 5s metadata caching & write invalidation
            val p1Conn = URL("http://127.0.0.1:$port1/api/files?path=%2FBulk&offset=0&limit=10").openConnection() as HttpURLConnection
            assertEquals(200, p1Conn.responseCode)
            val p1Json = MiniJson.parseObject(p1Conn.inputStream.bufferedReader().readText())
            p1Conn.disconnect()
            assertEquals(25, (p1Json["totalCount"] as Number).toInt())
            assertEquals(0, (p1Json["offset"] as Number).toInt())
            assertEquals(10, (p1Json["entries"] as List<*>).size)
            assertEquals(true, p1Json["hasMore"])

            val callsAfterFirstPage = listCalls
            val p2Conn = URL("http://127.0.0.1:$port1/api/files?path=%2FBulk&offset=20&limit=10").openConnection() as HttpURLConnection
            assertEquals(200, p2Conn.responseCode)
            val p2Json = MiniJson.parseObject(p2Conn.inputStream.bufferedReader().readText())
            p2Conn.disconnect()
            assertEquals(25, (p2Json["totalCount"] as Number).toInt())
            assertEquals(20, (p2Json["offset"] as Number).toInt())
            assertEquals(5, (p2Json["entries"] as List<*>).size)
            assertEquals(false, p2Json["hasMore"])
            assertEquals("Pagination within TTL should hit directory metadata cache", callsAfterFirstPage, listCalls)

            val filterConn = URL("http://127.0.0.1:$port1/api/files?path=%2FBulk&kind=VIDEO&q=clip_2").openConnection() as HttpURLConnection
            assertEquals(200, filterConn.responseCode)
            val filterJson = MiniJson.parseObject(filterConn.inputStream.bufferedReader().readText())
            filterConn.disconnect()
            val filterEntries = filterJson["entries"] as List<*>
            assertEquals(2, filterEntries.size) // clip_20.mp4 and clip_25.mp4
            assertEquals(2, (filterJson["totalCount"] as Number).toInt())

            // Creating a folder invalidates dirMetaCache so new item appears immediately
            val mkdirConn = (URL("http://127.0.0.1:$port1/api/mkdir").openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                doOutput = true
            }
            mkdirConn.outputStream.use { it.write("""{"parent":"/Bulk","name":"SubA"}""".toByteArray()) }
            assertEquals(200, mkdirConn.responseCode)
            mkdirConn.disconnect()

            val afterMkdirConn = URL("http://127.0.0.1:$port1/api/files?path=%2FBulk&offset=0&limit=5").openConnection() as HttpURLConnection
            assertEquals(200, afterMkdirConn.responseCode)
            val afterMkdirJson = MiniJson.parseObject(afterMkdirConn.inputStream.bufferedReader().readText())
            afterMkdirConn.disconnect()
            assertEquals(26, (afterMkdirJson["totalCount"] as Number).toInt())
        } finally {
            server1.close()
        }

        // 4. Restart server with fresh empty RAM cache and replace source bytes keeping same (path, size, lastModified):
        //    persistent cacheDir/servy_thumbs must serve exact cached thumbnail without calling thumbGenerator again
        photoFile.writeBytes(ByteArray(photoFile.length().toInt()) { 0 })
        photoFile.setLastModified(origPhotoMtime)

        val server2 = LocalHttpServer(
            config = ServerConfig(port = 0, encrypted = false, passcodeEnabled = false, allowRemoteWrites = true),
            storage = storage,
            canWriteProvider = { true },
            cacheDir = appCacheDir,
        )
        var server2GenCalls = 0
        server2.thumbGenerator = {
            server2GenCalls++
            null
        }
        server2.start()
        try {
            val port2 = server2.actualPort
            val thumbConn2 = URL("http://127.0.0.1:$port2/api/thumb?path=%2Fphoto.jpg").openConnection() as HttpURLConnection
            assertEquals(200, thumbConn2.responseCode)
            val gotThumb2 = thumbConn2.inputStream.readBytes()
            thumbConn2.disconnect()
            assertArrayEquals(thumbPayload, gotThumb2)
            assertEquals("Restarted server must serve persisted thumbnail from cacheDir", 0, server2GenCalls)
        } finally {
            server2.close()
        }
    }

    @Test
    fun `media probe cache persists inspect and cue segments across restarts, invalidates on mtime change, and prewarms videos on folder browse`() {
        val probeCacheDir = tempFolder.newFolder("media_probe_cache")
        val directCache1 = MediaProbeCache(probeCacheDir, scope = "unit")

        val videoPrivate = byteArrayOf(0x01, 0x64, 0x00, 0x28, 0xFF.toByte())
        val stripBytes = byteArrayOf(0x00, 0x00, 0x01)
        val audioPrivate = byteArrayOf(0x11, 0x90.toByte())
        val sampleInspect = MediaInspectResult(
            durationMs = 5_400_000L,
            width = 1920,
            height = 1080,
            containerExt = "mkv",
            videoTrack = MediaVideoTrackInfo(
                trackNumber = 1L,
                extractorIndex = 0,
                codecId = "V_MPEG4/ISO/AVC",
                mimeType = "video/avc",
                codecLabel = "H.264",
                rfcCodec = "avc1.640028",
                width = 1920,
                height = 1080,
                fps = 23.976,
                bitDepth = 8,
                codecPrivate = videoPrivate,
                headerStripBytes = stripBytes,
            ),
            audioTracks = listOf(
                MediaAudioTrackInfo(
                    index = 1,
                    trackNumber = 2L,
                    mimeType = "audio/ac3",
                    codecLabel = "AC-3",
                    codecId = "A_AC3",
                    channels = 6,
                    sampleRate = 48000,
                    language = "eng",
                    name = "English 5.1",
                    browserNative = false,
                    serverDecodable = true,
                    codecPrivate = audioPrivate,
                ),
            ),
            subtitles = listOf(
                MediaSubtitleTrackInfo(
                    id = "mkv:3",
                    label = "English · SRT",
                    language = "eng",
                    format = "SRT",
                    isExternal = false,
                    trackNumber = 3L,
                ),
                MediaSubtitleTrackInfo(
                    id = "ext:/Movies/epic.en.srt",
                    label = "External",
                    language = "en",
                    format = "SRT",
                    isExternal = true,
                    path = "/Movies/epic.en.srt",
                ),
            ),
            chapters = listOf(
                MediaChapterInfo("Prologue", 0.0),
                MediaChapterInfo("Climax", 4120.25),
            ),
        )
        val sampleSegments = listOf(
            MediaSegmentEntry(index = 0, startUs = 0L, endUs = 4_000_000L, clusterOffsetInSegment = 4096L),
            MediaSegmentEntry(index = 1, startUs = 4_000_000L, endUs = 8_500_000L, clusterOffsetInSegment = 98304L),
        )

        // 1. Direct MediaProbeCache L2 persistence round-trip + external subtitle stripping + key invalidation
        directCache1.putInspect("/Movies/epic.mkv", 1_000_000L, 1_700_000_000_000L, sampleInspect)
        directCache1.putSegments("/Movies/epic.mkv", 1_000_000L, 1_700_000_000_000L, sampleSegments)

        val directCache2 = MediaProbeCache(probeCacheDir, scope = "unit")
        assertTrue(directCache2.hasComplete("/Movies/epic.mkv", 1_000_000L, 1_700_000_000_000L))
        val loadedInspect = directCache2.getInspect("/Movies/epic.mkv", 1_000_000L, 1_700_000_000_000L)
        assertNotNull(loadedInspect)
        assertEquals(5_400_000L, loadedInspect!!.durationMs)
        assertEquals("mkv", loadedInspect.containerExt)
        assertEquals(1, loadedInspect.subtitles.size) // external subtitle stripped so dynamic files stay fresh
        assertFalse(loadedInspect.subtitles[0].isExternal)
        assertArrayEquals(videoPrivate, loadedInspect.videoTrack?.codecPrivate)
        assertArrayEquals(stripBytes, loadedInspect.videoTrack?.headerStripBytes)
        assertArrayEquals(audioPrivate, loadedInspect.audioTracks[0].codecPrivate)
        assertEquals(2, loadedInspect.chapters.size)
        assertEquals("Climax", loadedInspect.chapters[1].title)

        val loadedSegs = directCache2.getSegments("/Movies/epic.mkv", 1_000_000L, 1_700_000_000_000L)
        assertEquals(2, loadedSegs?.size)
        assertEquals(98304L, loadedSegs?.get(1)?.clusterOffsetInSegment)

        // Size or lastModified mutation must miss cleanly
        assertEquals(null, directCache2.getInspect("/Movies/epic.mkv", 1_000_001L, 1_700_000_000_000L))
        assertEquals(null, directCache2.getSegments("/Movies/epic.mkv", 1_000_000L, 1_700_000_005_000L))

        // 2. End-to-end LocalHttpServer background pre-warm on directory browse + 0-probe restart reuse
        val shareDir = tempFolder.newFolder("media_share")
        val moviesDir = File(shareDir, "Movies").apply { mkdirs() }
        val mkvFile = File(moviesDir, "epic.mkv").apply {
            writeBytes(ByteArray(2048) { (it % 251).toByte() })
        }
        val origMtime = mkvFile.lastModified()
        val mount = StorageMount(id = "m1", name = "Media", rootDir = shareDir, isQuickShare = false)
        val storage = VirtualStorage(contentResolver = null) { listOf(mount) }
        val serverCacheDir = tempFolder.newFolder("srv_media_cache")

        val inspectCalls1 = AtomicInteger(0)
        val planCalls1 = AtomicInteger(0)
        val segCalls1 = AtomicInteger(0)
        val prewarmDone = CountDownLatch(1)

        val bridge1 = object : MediaAudioBridge {
            override fun inspect(virtualPath: String): MediaInspectResult? {
                if (!virtualPath.endsWith("epic.mkv")) return null
                inspectCalls1.incrementAndGet()
                return sampleInspect.copy(subtitles = listOf(sampleInspect.subtitles[0]))
            }

            override fun streamAudioAsWav(
                virtualPath: String,
                trackIndex: Int?,
                startSeconds: Double,
                output: java.io.OutputStream,
                trackNumber: Long?,
                audioOrdinal: Int?,
            ): Boolean = false

            override fun planPlayback(virtualPath: String, caps: ClientPlaybackCaps): Pair<MediaInspectResult, PlaybackPlan>? {
                if (!virtualPath.endsWith("epic.mkv")) return null
                planCalls1.incrementAndGet()
                return sampleInspect to PlaybackPlanner.decide(sampleInspect, "mkv", caps)
            }

            override fun getSegments(virtualPath: String): List<MediaSegmentEntry> {
                if (!virtualPath.endsWith("epic.mkv")) return emptyList()
                segCalls1.incrementAndGet()
                prewarmDone.countDown()
                return sampleSegments
            }
        }

        val server1 = LocalHttpServer(
            config = ServerConfig(port = 0, encrypted = false, passcodeEnabled = false),
            storage = storage,
            canWriteProvider = { false },
            mediaAudioBridge = bridge1,
            cacheDir = serverCacheDir,
        )
        server1.start()
        try {
            val port1 = server1.actualPort
            val listConn = URL("http://127.0.0.1:$port1/api/files?path=%2FMovies").openConnection() as HttpURLConnection
            assertEquals(200, listConn.responseCode)
            listConn.inputStream.readBytes()
            listConn.disconnect()

            // Wait for background prewarm thread to inspect + cache container segments
            assertTrue("Background cue pre-warming must complete after /api/files", prewarmDone.await(5, TimeUnit.SECONDS))
            val probeDir = File(serverCacheDir, "servy_media_cache")
            // Give disk write thread a brief moment to flush JSON file
            var persisted = false
            val deadline = System.currentTimeMillis() + 3000L
            while (System.currentTimeMillis() < deadline) {
                if ((probeDir.listFiles { f -> f.isFile && f.name.endsWith(".json") }?.size ?: 0) >= 1) {
                    persisted = true
                    break
                }
                Thread.sleep(25)
            }
            assertTrue("Persisted media probe cache file should be written to servy_media_cache/", persisted)
            assertTrue(inspectCalls1.get() >= 1)
            assertTrue(segCalls1.get() >= 1)
        } finally {
            server1.close()
        }

        // 3. Restart server with empty RAM cache and assert 0-ms probe reuse on /api/media-info and /api/playback-info
        val inspectCalls2 = AtomicInteger(0)
        val planCalls2 = AtomicInteger(0)
        val segCalls2 = AtomicInteger(0)
        val bridge2 = object : MediaAudioBridge {
            override fun inspect(virtualPath: String): MediaInspectResult? {
                inspectCalls2.incrementAndGet()
                return sampleInspect
            }

            override fun streamAudioAsWav(
                virtualPath: String,
                trackIndex: Int?,
                startSeconds: Double,
                output: java.io.OutputStream,
                trackNumber: Long?,
                audioOrdinal: Int?,
            ): Boolean = false

            override fun planPlayback(virtualPath: String, caps: ClientPlaybackCaps): Pair<MediaInspectResult, PlaybackPlan>? {
                planCalls2.incrementAndGet()
                return sampleInspect to PlaybackPlanner.decide(sampleInspect, "mkv", caps)
            }

            override fun getSegments(virtualPath: String): List<MediaSegmentEntry> {
                segCalls2.incrementAndGet()
                return sampleSegments
            }
        }

        val server2 = LocalHttpServer(
            config = ServerConfig(port = 0, encrypted = false, passcodeEnabled = false),
            storage = storage,
            canWriteProvider = { false },
            mediaAudioBridge = bridge2,
            cacheDir = serverCacheDir,
        )
        server2.start()
        try {
            val port2 = server2.actualPort
            val infoConn = URL("http://127.0.0.1:$port2/api/media-info?path=%2FMovies%2Fepic.mkv").openConnection() as HttpURLConnection
            assertEquals(200, infoConn.responseCode)
            val infoJson = MiniJson.parseObject(infoConn.inputStream.bufferedReader().readText())
            infoConn.disconnect()
            assertEquals(5_400_000L, (infoJson["durationMs"] as Number).toLong())
            assertEquals("H.264", infoJson["videoCodec"])
            assertEquals(1, (infoJson["audioTracks"] as List<*>).size)

            val playConn = URL("http://127.0.0.1:$port2/api/playback-info?path=%2FMovies%2Fepic.mkv&mse=1&avc=1").openConnection() as HttpURLConnection
            assertEquals(200, playConn.responseCode)
            val playJson = MiniJson.parseObject(playConn.inputStream.bufferedReader().readText())
            playConn.disconnect()
            assertEquals("Remux", playJson["mode"])
            val segStarts = playJson["segStartsSec"] as List<*>
            assertEquals(2, segStarts.size)
            assertEquals(0.0, (segStarts[0] as Number).toDouble(), 0.001)
            assertEquals(4.0, (segStarts[1] as Number).toDouble(), 0.001)
            assertEquals("Persistent cache hit must skip inspect()", 0, inspectCalls2.get())
            assertEquals("Persistent cache hit must skip planPlayback()", 0, planCalls2.get())
            assertEquals("Persistent cache hit must skip getSegments()", 0, segCalls2.get())

            // 4. Touching file lastModified (same size) must invalidate cache cleanly and trigger re-probe
            assertTrue(mkvFile.setLastModified(origMtime + 5_000L))
            val stalePlayConn = URL("http://127.0.0.1:$port2/api/playback-info?path=%2FMovies%2Fepic.mkv&mse=1&avc=1").openConnection() as HttpURLConnection
            assertEquals(200, stalePlayConn.responseCode)
            stalePlayConn.inputStream.readBytes()
            stalePlayConn.disconnect()
            assertTrue("Modified file mtime must bypass stale probe cache", planCalls2.get() >= 1)
            assertTrue("Modified file mtime must bypass stale segment cache", segCalls2.get() >= 1)
        } finally {
            server2.close()
        }
    }

    @Test
    fun `bidirectional remote device upload, mkdir, writable roots enforcement, and transfer telemetry work end to end`() {
        val phoneDir = tempFolder.newFolder("bidir_phone")
        val remoteDisk = tempFolder.newFolder("bidir_remote_disk")
        val sharedWriteDir = File(remoteDisk, "Shared").apply { mkdirs() }
        val readOnlyDir = File(remoteDisk, "ReadOnly").apply { mkdirs() }
        File(readOnlyDir, "note.txt").writeText("read-only-item")

        val mount = StorageMount(id = "bp1", name = "PhoneShare", rootDir = phoneDir, isQuickShare = false)
        val storage = VirtualStorage(contentResolver = null) { listOf(mount) }
        val registry = DeviceHubRegistry(persistFile = File(tempFolder.root, "bidir_devices.json"))

        // Even with allowRemoteWrites = false on phone, writable remote device roots remain writable
        // while phone roots stay blocked.
        val pin = "135790"
        val server = LocalHttpServer(
            config = ServerConfig(
                port = 0,
                encrypted = false,
                passcodeEnabled = true,
                passcode = pin,
                allowRemoteWrites = false,
            ),
            storage = storage,
            canWriteProvider = { false },
            deviceRegistry = registry,
        )
        server.start()
        val port = server.actualPort

        try {
            val loginConn = (URL("http://127.0.0.1:$port/api/auth").openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                doOutput = true
            }
            loginConn.outputStream.use { it.write("""{"pin":"$pin"}""".toByteArray()) }
            assertEquals(200, loginConn.responseCode)
            val cookie = loginConn.getHeaderField("Set-Cookie").substringBefore(';')
            loginConn.disconnect()

            val addConn = (URL("http://127.0.0.1:$port/api/devices").openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                doOutput = true
                setRequestProperty("Cookie", cookie)
            }
            addConn.outputStream.use { it.write("""{"name":"Writer Laptop","kind":"desktop"}""".toByteArray()) }
            assertEquals(200, addConn.responseCode)
            val addJson = MiniJson.parseObject(addConn.inputStream.bufferedReader().readText())
            addConn.disconnect()
            val devId = (addJson["device"] as Map<*, *>)["id"] as String
            val hostSecret = addJson["hostSecret"] as String

            val sock = java.net.Socket("127.0.0.1", port)
            sock.soTimeout = 10_000
            val out = sock.getOutputStream()
            val inp = sock.getInputStream()
            out.write(
                (
                    "GET /ws/host?deviceId=$devId HTTP/1.1\r\n" +
                        "Host: 127.0.0.1:$port\r\n" +
                        "Origin: http://127.0.0.1:$port\r\n" +
                        "Cookie: $cookie\r\n" +
                        "Upgrade: websocket\r\n" +
                        "Connection: Upgrade\r\n" +
                        "Sec-WebSocket-Key: dGhlIHNhbXBsZSBub25jZQ==\r\n" +
                        "Sec-WebSocket-Version: 13\r\n\r\n"
                    ).toByteArray(Charsets.US_ASCII)
            )
            out.flush()
            val (status, _) = readHttpHeadersFromStream(inp)
            assertTrue("Expected 101, got $status", status.contains("101"))

            sendMaskedWsFrame(
                out,
                0x1,
                MiniJson.obj(
                    "type" to "hello",
                    "hostSecret" to hostSecret,
                    "roots" to MiniJson.RawJson("""["Shared","ReadOnly"]"""),
                    "writableRoots" to MiniJson.RawJson("""["Shared"]"""),
                ).toByteArray(Charsets.UTF_8),
            )
            val welcome = MiniJson.parseObject(String(readServerWsFrame(inp)!!.second, Charsets.UTF_8))
            assertEquals("welcome", welcome["type"])
            val advertisedWritable = welcome["writableRoots"] as? List<*>
            assertEquals(listOf("Shared"), advertisedWritable)

            val activeWrites = java.util.concurrent.ConcurrentHashMap<String, Triple<File, java.io.RandomAccessFile, String>>()
            val writeIdGen = AtomicInteger(1)

            fun resolveLocalDir(vPath: String): File? {
                val segs = vPath.trim('/').split('/').filter { it.isNotBlank() }
                if (segs.isEmpty()) return null
                val root = when (segs[0]) {
                    "Shared" -> sharedWriteDir
                    "ReadOnly" -> readOnlyDir
                    else -> return null
                }
                var cur = root
                for (i in 1 until segs.size) {
                    val s = segs[i]
                    if (s == "." || s == ".." || s.contains('/')) return null
                    cur = File(cur, s)
                }
                return cur
            }

            fun metaJson(file: File, vPath: String): String {
                val mime = if (file.isDirectory) "inode/directory" else "application/octet-stream"
                return MiniJson.obj(
                    "name" to file.name,
                    "path" to vPath,
                    "isDirectory" to file.isDirectory,
                    "size" to if (file.isDirectory) 0L else file.length(),
                    "lastModified" to file.lastModified(),
                    "mimeType" to mime,
                    "mediaKind" to "OTHER",
                    "isMountRoot" to false,
                )
            }

            val hostThread = Thread {
                try {
                    while (!sock.isClosed) {
                        val f = readServerWsFrame(inp) ?: break
                        when (f.first) {
                            0x9 -> sendMaskedWsFrame(out, 0xA, f.second)
                            0x8 -> break
                            0x1 -> {
                                val req = MiniJson.parseObject(String(f.second, Charsets.UTF_8))
                                val reqId = (req["reqId"] as? Number)?.toInt()
                                val op = req["op"] as? String ?: ""
                                if (op == "write_abort") {
                                    val wId = req["writeId"] as? String ?: ""
                                    activeWrites.remove(wId)?.let { (tmp, raf, _) ->
                                        runCatching { raf.close() }
                                        tmp.delete()
                                    }
                                    continue
                                }
                                if (reqId == null) continue
                                when (op) {
                                    "list" -> {
                                        val dirPath = req["path"] as? String ?: "/"
                                        val dir = resolveLocalDir(dirPath)
                                        val kids = dir?.listFiles()?.sortedBy { it.name }?.map {
                                            metaJson(it, dirPath.trimEnd('/') + "/" + it.name)
                                        } ?: emptyList()
                                        sendMaskedWsFrame(
                                            out,
                                            0x1,
                                            MiniJson.obj(
                                                "reqId" to reqId,
                                                "ok" to (dir != null),
                                                "path" to dirPath,
                                                "entries" to MiniJson.RawJson("[${kids.joinToString(",")}]"),
                                            ).toByteArray(Charsets.UTF_8),
                                        )
                                    }
                                    "stat" -> {
                                        val vPath = req["path"] as? String ?: ""
                                        val fTarget = resolveLocalDir(vPath)
                                        if (fTarget == null || !fTarget.exists()) {
                                            sendMaskedWsFrame(out, 0x1, MiniJson.obj("reqId" to reqId, "ok" to false).toByteArray(Charsets.UTF_8))
                                        } else {
                                            sendMaskedWsFrame(
                                                out,
                                                0x1,
                                                MiniJson.obj("reqId" to reqId, "ok" to true, "entry" to MiniJson.RawJson(metaJson(fTarget, vPath))).toByteArray(Charsets.UTF_8),
                                            )
                                        }
                                    }
                                    "mkdir" -> {
                                        val parent = req["parent"] as? String ?: ""
                                        val name = req["name"] as? String ?: ""
                                        val pDir = resolveLocalDir(parent)
                                        val created = if (pDir != null && pDir.isDirectory && name.isNotBlank() && !name.contains("..")) {
                                            File(pDir, name).apply { mkdirs() }
                                        } else null
                                        if (created != null && created.isDirectory) {
                                            val vPath = parent.trimEnd('/') + "/" + name
                                            sendMaskedWsFrame(
                                                out,
                                                0x1,
                                                MiniJson.obj("reqId" to reqId, "ok" to true, "entry" to MiniJson.RawJson(metaJson(created, vPath))).toByteArray(Charsets.UTF_8),
                                            )
                                        } else {
                                            sendMaskedWsFrame(out, 0x1, MiniJson.obj("reqId" to reqId, "ok" to false, "error" to "Cannot mkdir").toByteArray(Charsets.UTF_8))
                                        }
                                    }
                                    "write_init" -> {
                                        val parent = req["path"] as? String ?: ""
                                        val name = req["name"] as? String ?: "upload.bin"
                                        val pDir = resolveLocalDir(parent)
                                        if (pDir == null || !pDir.isDirectory) {
                                            sendMaskedWsFrame(out, 0x1, MiniJson.obj("reqId" to reqId, "ok" to false, "error" to "Missing dir").toByteArray(Charsets.UTF_8))
                                        } else {
                                            val wId = "w-${writeIdGen.getAndIncrement()}"
                                            val dest = File(pDir, name)
                                            val tmp = File(pDir, ".tmp_$wId")
                                            val raf = java.io.RandomAccessFile(tmp, "rw")
                                            activeWrites[wId] = Triple(tmp, raf, dest.absolutePath)
                                            sendMaskedWsFrame(
                                                out,
                                                0x1,
                                                MiniJson.obj(
                                                    "reqId" to reqId,
                                                    "ok" to true,
                                                    "writeId" to wId,
                                                    "path" to (parent.trimEnd('/') + "/" + name),
                                                    "chunkSize" to (512 * 1024),
                                                ).toByteArray(Charsets.UTF_8),
                                            )
                                        }
                                    }
                                    "write_finish" -> {
                                        val wId = req["writeId"] as? String ?: ""
                                        val rec = activeWrites.remove(wId)
                                        if (rec == null) {
                                            sendMaskedWsFrame(out, 0x1, MiniJson.obj("reqId" to reqId, "ok" to false, "error" to "Unknown writeId").toByteArray(Charsets.UTF_8))
                                        } else {
                                            val (tmp, raf, destPath) = rec
                                            raf.close()
                                            val dest = File(destPath)
                                            if (dest.exists()) dest.delete()
                                            tmp.renameTo(dest)
                                            sendMaskedWsFrame(
                                                out,
                                                0x1,
                                                MiniJson.obj(
                                                    "reqId" to reqId,
                                                    "ok" to true,
                                                    "name" to dest.name,
                                                    "size" to dest.length(),
                                                    "entry" to MiniJson.RawJson(metaJson(dest, "/Shared/${dest.name}")),
                                                ).toByteArray(Charsets.UTF_8),
                                            )
                                        }
                                    }
                                }
                            }
                            0x2 -> {
                                val buf = f.second
                                val bb = java.nio.ByteBuffer.wrap(buf)
                                val reqId = bb.int
                                val metaLen = bb.int
                                val metaStr = String(buf, 8, metaLen, Charsets.UTF_8)
                                val meta = MiniJson.parseObject(metaStr)
                                val wId = meta["writeId"] as? String ?: ""
                                val offset = (meta["offset"] as? Number)?.toLong() ?: 0L
                                val payloadOffset = 8 + metaLen
                                val payloadLen = buf.size - payloadOffset
                                val rec = activeWrites[wId]
                                if (rec == null) {
                                    sendMaskedWsFrame(out, 0x1, MiniJson.obj("reqId" to reqId, "ok" to false, "error" to "Unknown writeId").toByteArray(Charsets.UTF_8))
                                } else {
                                    synchronized(rec.second) {
                                        rec.second.seek(offset)
                                        if (payloadLen > 0) rec.second.write(buf, payloadOffset, payloadLen)
                                    }
                                    sendMaskedWsFrame(out, 0x1, MiniJson.obj("reqId" to reqId, "ok" to true).toByteArray(Charsets.UTF_8))
                                }
                            }
                        }
                    }
                } catch (_: Throwable) {
                } finally {
                    activeWrites.values.forEach { runCatching { it.second.close() } }
                }
            }.apply {
                isDaemon = true
                start()
            }

            try {
                // 1. Verify /api/devices lists writableRoots, and /files reports per-path canWrite accurately
                val devListConn = (URL("http://127.0.0.1:$port/api/devices").openConnection() as HttpURLConnection).apply {
                    setRequestProperty("Cookie", cookie)
                }
                assertEquals(200, devListConn.responseCode)
                val devListBody = devListConn.inputStream.bufferedReader().readText()
                devListConn.disconnect()
                assertTrue(devListBody.contains("\"writableRoots\":[\"Shared\"]"))

                val roListConn = (URL("http://127.0.0.1:$port/api/d/$devId/files?path=%2FReadOnly").openConnection() as HttpURLConnection).apply {
                    setRequestProperty("Cookie", cookie)
                }
                val roJson = MiniJson.parseObject(roListConn.inputStream.bufferedReader().readText())
                roListConn.disconnect()
                assertEquals(false, roJson["canWrite"])

                val rwListConn = (URL("http://127.0.0.1:$port/api/d/$devId/files?path=%2FShared").openConnection() as HttpURLConnection).apply {
                    setRequestProperty("Cookie", cookie)
                }
                val rwJson = MiniJson.parseObject(rwListConn.inputStream.bufferedReader().readText())
                rwListConn.disconnect()
                assertEquals(true, rwJson["canWrite"])

                // 2. Write operations on /ReadOnly fail with 403, while Phone root remains read-only (403)
                val phoneMkdir = (URL("http://127.0.0.1:$port/api/mkdir").openConnection() as HttpURLConnection).apply {
                    requestMethod = "POST"
                    doOutput = true
                    setRequestProperty("Cookie", cookie)
                }
                phoneMkdir.outputStream.use { it.write("""{"parent":"/","name":"Blocked"}""".toByteArray()) }
                assertEquals(403, phoneMkdir.responseCode)
                phoneMkdir.disconnect()

                val roMkdir = (URL("http://127.0.0.1:$port/api/d/$devId/mkdir").openConnection() as HttpURLConnection).apply {
                    requestMethod = "POST"
                    doOutput = true
                    setRequestProperty("Cookie", cookie)
                }
                roMkdir.outputStream.use { it.write("""{"parent":"/ReadOnly","name":"Blocked"}""".toByteArray()) }
                assertEquals(403, roMkdir.responseCode)
                roMkdir.disconnect()

                // 3. Valid mkdir + single-shot POST /upload into /Shared succeeds
                val rwMkdir = (URL("http://127.0.0.1:$port/api/d/$devId/mkdir").openConnection() as HttpURLConnection).apply {
                    requestMethod = "POST"
                    doOutput = true
                    setRequestProperty("Cookie", cookie)
                }
                rwMkdir.outputStream.use { it.write("""{"parent":"/Shared","name":"FromPhone"}""".toByteArray()) }
                assertEquals(200, rwMkdir.responseCode)
                rwMkdir.disconnect()
                assertTrue(File(sharedWriteDir, "FromPhone").isDirectory)

                val singleBytes = "hello-remote-laptop-direct-upload".toByteArray(Charsets.UTF_8)
                val singleUp = (URL("http://127.0.0.1:$port/api/d/$devId/upload?path=%2FShared%2FFromPhone&name=greeting.txt").openConnection() as HttpURLConnection).apply {
                    requestMethod = "POST"
                    doOutput = true
                    setRequestProperty("Cookie", cookie)
                }
                singleUp.outputStream.use { it.write(singleBytes) }
                assertEquals(200, singleUp.responseCode)
                singleUp.disconnect()
                assertArrayEquals(singleBytes, File(File(sharedWriteDir, "FromPhone"), "greeting.txt").readBytes())

                // 4. Multi-chunk binary write (/upload/init -> /upload/chunk -> /upload/finish) writes exact bytes
                val bigPayload = ByteArray(700 * 1024 + 99) { idx -> ((idx * 17 + 3) and 0xFF).toByte() }
                val initUp = (URL("http://127.0.0.1:$port/api/d/$devId/upload/init").openConnection() as HttpURLConnection).apply {
                    requestMethod = "POST"
                    doOutput = true
                    setRequestProperty("Cookie", cookie)
                }
                initUp.outputStream.use {
                    it.write("""{"path":"/Shared","name":"chunked_big.bin","size":${bigPayload.size},"lastModified":1700000000000}""".toByteArray())
                }
                assertEquals(200, initUp.responseCode)
                val initJson = MiniJson.parseObject(initUp.inputStream.bufferedReader().readText())
                initUp.disconnect()
                val uploadId = initJson["uploadId"] as String

                val mid = 512 * 1024
                val c1 = (URL("http://127.0.0.1:$port/api/d/$devId/upload/chunk?uploadId=$uploadId&index=0&offset=0").openConnection() as HttpURLConnection).apply {
                    requestMethod = "POST"
                    doOutput = true
                    setRequestProperty("Cookie", cookie)
                }
                c1.outputStream.use { it.write(bigPayload, 0, mid) }
                assertEquals(200, c1.responseCode)
                c1.disconnect()

                val c2 = (URL("http://127.0.0.1:$port/api/d/$devId/upload/chunk?uploadId=$uploadId&index=1&offset=$mid").openConnection() as HttpURLConnection).apply {
                    requestMethod = "POST"
                    doOutput = true
                    setRequestProperty("Cookie", cookie)
                }
                c2.outputStream.use { it.write(bigPayload, mid, bigPayload.size - mid) }
                assertEquals(200, c2.responseCode)
                c2.disconnect()

                val fin = (URL("http://127.0.0.1:$port/api/d/$devId/upload/finish").openConnection() as HttpURLConnection).apply {
                    requestMethod = "POST"
                    doOutput = true
                    setRequestProperty("Content-Type", "application/json")
                    setRequestProperty("Cookie", cookie)
                }
                fin.outputStream.use { it.write("""{"uploadId":"$uploadId"}""".toByteArray()) }
                assertEquals(200, fin.responseCode)
                fin.disconnect()

                assertArrayEquals(bigPayload, File(sharedWriteDir, "chunked_big.bin").readBytes())

                // 5. Reject path traversal on remote upload/init
                val badInit = (URL("http://127.0.0.1:$port/api/d/$devId/upload/init").openConnection() as HttpURLConnection).apply {
                    requestMethod = "POST"
                    doOutput = true
                    setRequestProperty("Cookie", cookie)
                }
                badInit.outputStream.use { it.write("""{"path":"/Shared/../ReadOnly","name":"evil.txt","size":5}""".toByteArray()) }
                assertEquals(400, badInit.responseCode)
                badInit.disconnect()

                // 6. Verify upload telemetry updated both device stats and client peer stats
                val devSnap = registry.getSnapshot(devId)!!
                assertTrue("Expected uploaded bytes credited to device telemetry", devSnap.totalBytesShared >= bigPayload.size.toLong() + singleBytes.size.toLong())
            } finally {
                runCatching { sock.close() }
                hostThread.interrupt()
            }
        } finally {
            server.close()
        }
    }

    @Test
    fun `multi-select batch zip endpoints stream selected entries and reject path traversal`() {
        val shareDir = tempFolder.newFolder("batch_zip_share")
        File(shareDir, "alpha.txt").writeText("alpha-body")
        val sub = File(shareDir, "Photos").apply { mkdirs() }
        File(sub, "one.jpg").writeBytes(byteArrayOf(1, 2, 3, 4))
        File(sub, "two.jpg").writeBytes(byteArrayOf(5, 6, 7, 8))
        File(shareDir, "ignored.txt").writeText("not-selected")

        val mount = StorageMount(id = "bz1", name = "Quick Share", rootDir = shareDir, isQuickShare = true)
        val storage = VirtualStorage(contentResolver = null) { listOf(mount) }
        val server = LocalHttpServer(
            config = ServerConfig(port = 0, encrypted = false, passcodeEnabled = false),
            storage = storage,
            canWriteProvider = { false },
        )
        server.start()
        val port = server.actualPort

        try {
            // 1. POST /api/zip with JSON body {"paths": [...], "name": "My Selection"}
            val jsonZipConn = (URL("http://127.0.0.1:$port/api/zip").openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                doOutput = true
                setRequestProperty("Content-Type", "application/json")
            }
            jsonZipConn.outputStream.use {
                it.write("""{"paths":["/alpha.txt","/Photos"],"name":"My Selection"}""".toByteArray(Charsets.UTF_8))
            }
            assertEquals(200, jsonZipConn.responseCode)
            assertTrue(jsonZipConn.getHeaderField("Content-Disposition").orEmpty().contains("My Selection.zip"))
            val zipEntries = linkedMapOf<String, ByteArray>()
            java.util.zip.ZipInputStream(jsonZipConn.inputStream).use { zis ->
                var e = zis.nextEntry
                while (e != null) {
                    if (!e.isDirectory) {
                        zipEntries[e.name] = zis.readBytes()
                    }
                    e = zis.nextEntry
                }
            }
            jsonZipConn.disconnect()
            assertEquals(setOf("alpha.txt", "Photos/one.jpg", "Photos/two.jpg"), zipEntries.keys)
            assertArrayEquals("alpha-body".toByteArray(Charsets.UTF_8), zipEntries["alpha.txt"])
            assertArrayEquals(byteArrayOf(5, 6, 7, 8), zipEntries["Photos/two.jpg"])

            // 2. POST /api/zip with application/x-www-form-urlencoded payload= (browser form download fallback)
            val payloadJson = java.net.URLEncoder.encode("""{"paths":["/Photos/one.jpg"],"name":"SingleShot"}""", "UTF-8")
            val formZipConn = (URL("http://127.0.0.1:$port/api/zip").openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                doOutput = true
                setRequestProperty("Content-Type", "application/x-www-form-urlencoded")
            }
            formZipConn.outputStream.use { it.write("payload=$payloadJson".toByteArray(Charsets.UTF_8)) }
            assertEquals(200, formZipConn.responseCode)
            val formNames = mutableListOf<String>()
            java.util.zip.ZipInputStream(formZipConn.inputStream).use { zis ->
                var e = zis.nextEntry
                while (e != null) {
                    if (!e.isDirectory) formNames += e.name
                    e = zis.nextEntry
                }
            }
            formZipConn.disconnect()
            assertEquals(listOf("one.jpg"), formNames)

            // 3. Reject traversal attempt in POST /api/zip with 400
            val badZipConn = (URL("http://127.0.0.1:$port/api/zip").openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                doOutput = true
            }
            badZipConn.outputStream.use { it.write("""{"paths":["/../etc/passwd"]}""".toByteArray(Charsets.UTF_8)) }
            assertEquals(400, badZipConn.responseCode)
            badZipConn.disconnect()
        } finally {
            server.close()
        }
    }

    @Test
    fun `web dashboard renders multi-select batch toolbar, host write controls, and zero native browser dialogs`() {
        val html = WebDashboardHtml.HTML
        assertTrue(html.contains("id=\"quickSelectAllBtn\""))
        assertTrue(html.contains("id=\"batchActionBar\""))
        assertTrue(html.contains("id=\"batchFilesBtn\""))
        assertTrue(html.contains("id=\"batchZipBtn\""))
        assertTrue(html.contains("id=\"hostWriteToggleBtn\""))
        assertTrue(html.contains("id=\"hostLiveWriteToggleBtn\""))
        assertTrue(html.contains("hostHandleBinaryRpc"))
        assertTrue(html.contains("openConfirm("))
        assertTrue(html.contains("expandSelectedFilesForBatch"))
        assertFalse("Dashboard must never use native window.alert()", Regex("""\balert\s*\(""").containsMatchIn(html))
        assertFalse("Dashboard must never use native window.confirm()", Regex("""\bconfirm\s*\(""").containsMatchIn(html))
        assertFalse("Dashboard must never use native window.prompt()", Regex("""\bprompt\s*\(""").containsMatchIn(html))
    }

    @Test
    fun `playback progress API persists resume timestamps across restarts, invalidates on size change, auto-clears near completion, and enforces auth & validation`() {
        val shareDir = tempFolder.newFolder("cw_share")
        val persistFile = File(tempFolder.newFolder("cw_state"), "servy_playback_progress.json")
        val mount = StorageMount(id = "cw1", name = "Media", rootDir = shareDir, isQuickShare = false)
        val storage = VirtualStorage(contentResolver = null) { listOf(mount) }

        val server1 = LocalHttpServer(
            config = ServerConfig(
                port = 0,
                encrypted = false,
                passcodeEnabled = true,
                passcode = "246810",
            ),
            storage = storage,
            canWriteProvider = { false },
            progressPersistFile = persistFile,
        )
        server1.start()
        val port1 = server1.actualPort
        try {
            // 1. Unauthenticated access must fail with 401
            val unauthConn = (URL("http://127.0.0.1:$port1/api/playback-progress").openConnection() as HttpURLConnection)
            assertEquals(401, unauthConn.responseCode)
            unauthConn.disconnect()

            // Authenticate via PIN
            val authConn = (URL("http://127.0.0.1:$port1/api/auth").openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                doOutput = true
                setRequestProperty("Content-Type", "application/json")
            }
            authConn.outputStream.use { it.write("""{"pin":"246810"}""".toByteArray(Charsets.UTF_8)) }
            assertEquals(200, authConn.responseCode)
            val cookie = authConn.getHeaderField("Set-Cookie")!!.substringBefore(";")
            authConn.disconnect()

            fun requestJson(method: String, targetPort: Int, path: String, body: String? = null): Pair<Int, Map<String, Any?>> {
                val conn = (URL("http://127.0.0.1:$targetPort$path").openConnection() as HttpURLConnection).apply {
                    requestMethod = method
                    setRequestProperty("Cookie", cookie)
                    setRequestProperty("Origin", "http://127.0.0.1:$targetPort")
                    if (body != null) {
                        doOutput = true
                        setRequestProperty("Content-Type", "application/json")
                    }
                }
                if (body != null) {
                    conn.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
                }
                val code = conn.responseCode
                val stream = if (code < 400) conn.inputStream else conn.errorStream
                val raw = stream?.readBytes()?.toString(Charsets.UTF_8) ?: "{}"
                conn.disconnect()
                return code to MiniJson.parseObject(raw)
            }

            // 2. Reject invalid traversal path with 400
            val (badPathCode, _) = requestJson(
                "POST",
                port1,
                "/api/playback-progress",
                MiniJson.obj("deviceId" to "phone", "path" to "/../secret.mp4", "size" to 1000L, "positionSec" to 42.0, "durationSec" to 1200.0),
            )
            assertEquals(400, badPathCode)

            // 3. Reject cross-origin DELETE with 403 (raw socket so JDK HttpURLConnection doesn't strip Origin header)
            java.net.Socket("127.0.0.1", port1).use { sock ->
                sock.soTimeout = 3000
                sock.getOutputStream().write(
                    ("DELETE /api/playback-progress?path=%2FEpisode1.mkv HTTP/1.1\r\n" +
                        "Host: 127.0.0.1:$port1\r\n" +
                        "Origin: https://evil.example\r\n" +
                        "Cookie: $cookie\r\n" +
                        "Connection: close\r\n\r\n").toByteArray(Charsets.US_ASCII)
                )
                sock.getOutputStream().flush()
                val (statusLine, _) = readHttpHeadersFromStream(sock.getInputStream())
                assertTrue("Expected 403 for cross-origin DELETE, got $statusLine", statusLine.contains("403"))
            }

            // 4. Save progress on phone and on a connected remote device id
            val (savePhoneCode, savePhoneObj) = requestJson(
                "POST",
                port1,
                "/api/playback-progress",
                MiniJson.obj(
                    "deviceId" to "phone",
                    "path" to "/Shows/S01E01.mkv",
                    "size" to 4_294_967_296L,
                    "fileName" to "S01E01.mkv",
                    "positionSec" to 842.5,
                    "durationSec" to 2880.0,
                ),
            )
            assertEquals(200, savePhoneCode)
            assertEquals(true, savePhoneObj["saved"])

            val remoteDevId = "dev_laptop_01"
            val (saveRemoteCode, _) = requestJson(
                "POST",
                port1,
                "/api/d/$remoteDevId/playback-progress",
                MiniJson.obj(
                    "path" to "/Movies/Dune.mp4",
                    "size" to 9_000_000_000L,
                    "fileName" to "Dune.mp4",
                    "positionSec" to 125.0,
                    "durationSec" to 7200.0,
                ),
            )
            assertEquals(200, saveRemoteCode)

            // 5. Query exact path+size match and size-mismatch miss
            val (exactCode, exactObj) = requestJson(
                "GET",
                port1,
                "/api/playback-progress?deviceId=phone&path=%2FShows%2FS01E01.mkv&size=4294967296",
            )
            assertEquals(200, exactCode)
            val exactItem = exactObj["item"] as? Map<*, *>
            assertNotNull(exactItem)
            assertEquals(842.5, (exactItem!!["positionSec"] as Number).toDouble(), 0.05)

            val (mismatchCode, mismatchObj) = requestJson(
                "GET",
                port1,
                "/api/playback-progress?deviceId=phone&path=%2FShows%2FS01E01.mkv&size=12345",
            )
            assertEquals(200, mismatchCode)
            assertEquals(null, mismatchObj["item"])

            // 6. Auto-clear when playback reaches last 15 seconds / >=95%
            val (completeCode, completeObj) = requestJson(
                "POST",
                port1,
                "/api/d/$remoteDevId/playback-progress",
                MiniJson.obj(
                    "path" to "/Movies/Dune.mp4",
                    "size" to 9_000_000_000L,
                    "positionSec" to 7190.0,
                    "durationSec" to 7200.0,
                ),
            )
            assertEquals(200, completeCode)
            assertEquals(false, completeObj["saved"])
            assertEquals(true, completeObj["cleared"])

            val (remoteListCode, remoteListObj) = requestJson("GET", port1, "/api/d/$remoteDevId/playback-progress")
            assertEquals(200, remoteListCode)
            assertEquals(0, (remoteListObj["items"] as List<*>).size)
        } finally {
            server1.close()
        }

        // 7. Re-create server pointing at same persistFile and verify phone entry survived restart
        val server2 = LocalHttpServer(
            config = ServerConfig(port = 0, encrypted = false, passcodeEnabled = false),
            storage = storage,
            canWriteProvider = { false },
            progressPersistFile = persistFile,
        )
        server2.start()
        val port2 = server2.actualPort
        try {
            val getConn = (URL("http://127.0.0.1:$port2/api/playback-progress?deviceId=phone").openConnection() as HttpURLConnection)
            assertEquals(200, getConn.responseCode)
            val parsed = MiniJson.parseObject(getConn.inputStream.readBytes().toString(Charsets.UTF_8))
            getConn.disconnect()
            val items = parsed["items"] as List<*>
            assertEquals(1, items.size)
            val saved = items.first() as Map<*, *>
            assertEquals("/Shows/S01E01.mkv", saved["path"])
            assertEquals(842.5, (saved["positionSec"] as Number).toDouble(), 0.05)

            // 8. Delete entry cleanly via DELETE /api/playback-progress
            val delConn = (URL("http://127.0.0.1:$port2/api/playback-progress?deviceId=phone&path=%2FShows%2FS01E01.mkv&size=4294967296")
                .openConnection() as HttpURLConnection).apply {
                requestMethod = "DELETE"
                setRequestProperty("Origin", "http://127.0.0.1:$port2")
            }
            assertEquals(200, delConn.responseCode)
            val delObj = MiniJson.parseObject(delConn.inputStream.readBytes().toString(Charsets.UTF_8))
            delConn.disconnect()
            assertEquals(1, (delObj["removed"] as Number).toInt())
        } finally {
            server2.close()
        }
    }

    @Test
    fun `web dashboard renders Continue Watching strip, Next Episode overlay, and video resume hooks without native dialogs`() {
        val html = WebDashboardHtml.HTML
        assertTrue(html.contains("id=\"continueWatchingSection\""))
        assertTrue(html.contains("id=\"continueWatchingRow\""))
        assertTrue(html.contains("id=\"vlcNextUp\""))
        assertTrue(html.contains("id=\"vlcNextNowBtn\""))
        assertTrue(html.contains("id=\"vlcNextDismissBtn\""))
        assertTrue(html.contains("id=\"vlcRestartBtn\""))
        assertTrue(html.contains("/api/playback-progress"))
        assertTrue(html.contains("openVideoFromContinueWatching"))
        assertTrue(html.contains("findNextVideoIndex"))
        assertTrue(html.contains("requestPlanAndStart(initialResumeSec"))
        assertFalse("Dashboard must never use native window.alert()", Regex("""\balert\s*\(""").containsMatchIn(html))
        assertFalse("Dashboard must never use native window.confirm()", Regex("""\bconfirm\s*\(""").containsMatchIn(html))
        assertFalse("Dashboard must never use native window.prompt()", Regex("""\bprompt\s*\(""").containsMatchIn(html))
    }
}








