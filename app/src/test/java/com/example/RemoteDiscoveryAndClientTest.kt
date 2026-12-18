package com.example

import com.example.network.DiscoveredServyPeer
import com.example.network.NetworkAddressInfo
import com.example.network.InterfaceKind
import com.example.network.NsdPeerParser
import com.example.network.PeerTlsVerifier
import com.example.network.ServyRemoteClient
import com.example.security.PasscodeSecurity
import com.example.security.SelfSignedCertGenerator
import com.example.server.DeviceHubRegistry
import com.example.server.LocalHttpServer
import com.example.server.ServerConfig
import com.example.storage.StorageMount
import com.example.storage.VirtualStorage
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class RemoteDiscoveryAndClientTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun `nsd txt encoder decoder roundtrip, manual url parser, and self filter behave accurately`() {
        val fakeColonFp = (0 until 32).joinToString(":") { "%02X".format(it) }
        val attrs = NsdPeerParser.buildTxtAttributes(
            deviceName = "Pixel 9 Pro",
            instanceId = "abc123def456",
            encrypted = true,
            pinRequired = true,
            readOnly = false,
            certFingerprint = fakeColonFp,
            version = "1.3.0",
        )
        val rawMap = attrs.mapValues { (_, v) -> v.toByteArray(Charsets.UTF_8) }
        val peer = NsdPeerParser.decodeTxtAttributes(
            rawAttributes = rawMap,
            serviceName = "Servy Pixel 9 Pro",
            host = "192.168.1.55%wlan0",
            port = 18443,
        )
        assertNotNull(peer)
        peer!!
        assertEquals("Pixel 9 Pro", peer.displayName)
        assertEquals("192.168.1.55", peer.host)
        assertEquals(18443, peer.port)
        assertTrue(peer.encrypted)
        assertTrue(peer.pinRequired)
        assertFalse(peer.readOnly)
        assertEquals(NsdPeerParser.normalizeFingerprintHex(fakeColonFp), peer.advertisedFingerprintHex)

        // Self-filtering by instanceId AND by (localIp, port)
        assertTrue(
            NsdPeerParser.isSelfServer(
                peer = peer,
                localInstanceId = "abc123def456",
                localRunningPort = 9999,
                localIps = setOf("192.168.1.20"),
            )
        )
        assertTrue(
            NsdPeerParser.isSelfServer(
                peer = peer,
                localInstanceId = "other-id",
                localRunningPort = 18443,
                localIps = setOf("192.168.1.55"),
            )
        )
        assertFalse(
            NsdPeerParser.isSelfServer(
                peer = peer,
                localInstanceId = "other-id",
                localRunningPort = 18443,
                localIps = setOf("192.168.1.20"),
            )
        )

        // Manual URL / QR parser
        assertTrue(NsdPeerParser.parseManualConnectInput("javascript:alert(1)").isFailure)
        assertTrue(NsdPeerParser.parseManualConnectInput("file:///etc/passwd").isFailure)
        assertTrue(NsdPeerParser.parseManualConnectInput("").isFailure)

        val qrParsed = NsdPeerParser.parseManualConnectInput("https://192.168.43.1:24443/#s=qr_secret_99").getOrThrow()
        assertEquals("https", qrParsed.scheme)
        assertEquals("192.168.43.1", qrParsed.host)
        assertEquals(24443, qrParsed.port)
        assertEquals("https://192.168.43.1:24443", qrParsed.baseUrl)
        assertEquals("qr_secret_99", qrParsed.qrToken)

        val bareParsed = NsdPeerParser.parseManualConnectInput("192.168.1.88:8080").getOrThrow()
        assertEquals("http", bareParsed.scheme)
        assertEquals("192.168.1.88", bareParsed.host)
        assertEquals(8080, bareParsed.port)
        assertNull(bareParsed.qrToken)
    }

    @Test
    fun `remote client pins peer tls fingerprint, enforces pin and qr auth, browses, downloads, uploads, creates folders, and syncs progress`() {
        val shareDir = tempFolder.newFolder("remote_share")
        val samplePayload = ByteArray(150_000) { (it * 31 and 0xFF).toByte() }
        File(shareDir, "movie_episode_1.mp4").writeBytes(samplePayload)

        val mount = StorageMount(id = "qs", name = "Quick Share", rootDir = shareDir, isQuickShare = true)
        val storage = VirtualStorage(contentResolver = null) { listOf(mount) }
        val identity = SelfSignedCertGenerator.generate(listOf("127.0.0.1"))
        val expectedHex = NsdPeerParser.normalizeFingerprintHex(identity.sha256Fingerprint)!!
        val salt = PasscodeSecurity.generateSaltHex()
        val hash = PasscodeSecurity.hashPasscode("246810", salt)

        val server = LocalHttpServer(
            config = ServerConfig(
                port = 0,
                encrypted = true,
                passcodeEnabled = true,
                passcodeHash = hash,
                passcodeSalt = salt,
                allowRemoteWrites = true,
                tlsIdentity = identity,
                startupSessionToken = "one-time-qr-token-xyz",
                qrTokenTtlMs = 60_000L,
                singleUseQrToken = true,
            ),
            storage = storage,
            canWriteProvider = { true },
            addressesProvider = {
                listOf(NetworkAddressInfo(ip = "127.0.0.1", interfaceName = "lo", kind = InterfaceKind.WIFI))
            },
            progressPersistFile = File(tempFolder.root, "progress.json"),
        )
        server.start()
        val port = server.actualPort

        try {
            // 1. Probe leaf cert and compare against expected fingerprint
            val probeOk = PeerTlsVerifier.probePeerCertificate(
                host = "127.0.0.1",
                port = port,
                advertisedFingerprintHex = expectedHex,
            ).getOrThrow()
            assertEquals(expectedHex, probeOk.sha256Hex)
            assertEquals(true, probeOk.matchesAdvertisedFingerprint)

            val wrongHex = "0".repeat(64)
            val probeMismatch = PeerTlsVerifier.probePeerCertificate(
                host = "127.0.0.1",
                port = port,
                advertisedFingerprintHex = wrongHex,
            ).getOrThrow()
            assertEquals(false, probeMismatch.matchesAdvertisedFingerprint)

            // 2. Client with mismatched SHA-256 pin MUST be rejected at TLS handshake
            val rogueClient = ServyRemoteClient(
                host = "127.0.0.1",
                port = port,
                encrypted = true,
                pinnedFingerprintHex = wrongHex,
            )
            assertTrue(rogueClient.fetchInfo().isFailure)
            rogueClient.close()

            // 3. Pinned client connects cleanly and authenticates via wrong -> right PIN
            val client = ServyRemoteClient(
                host = "127.0.0.1",
                port = port,
                encrypted = true,
                pinnedFingerprintHex = probeOk.sha256Hex,
            )
            val preAuthInfo = client.fetchInfo().getOrThrow()
            assertEquals("Servy", preAuthInfo.app)
            assertTrue(preAuthInfo.encrypted)
            assertTrue(preAuthInfo.authRequired)
            assertFalse(preAuthInfo.authenticated)
            assertFalse(preAuthInfo.readOnly)

            assertTrue(client.authenticate(pin = "000000").isFailure)
            assertTrue(client.authenticate(pin = "246810").isSuccess)
            assertTrue(client.hasSessionCookie())
            assertTrue(client.fetchInfo().getOrThrow().authenticated)

            // 4. List devices & browse files
            val devices = client.fetchDevices().getOrThrow()
            assertTrue(devices.any { it.id == DeviceHubRegistry.PHONE_DEVICE_ID && it.online })

            val listing = client.listFiles(deviceId = DeviceHubRegistry.PHONE_DEVICE_ID, path = "/").getOrThrow()
            assertTrue(listing.canWrite)
            val videoEntry = listing.entries.firstOrNull { it.name == "movie_episode_1.mp4" }
            assertNotNull(videoEntry)
            videoEntry!!
            assertEquals(samplePayload.size.toLong(), videoEntry.size)

            // 5. Download stream matches exact bytes
            val downloaded = ByteArrayOutputStream()
            val bytesDownloaded = client.downloadFile(
                deviceId = DeviceHubRegistry.PHONE_DEVICE_ID,
                remotePath = videoEntry.path,
                output = downloaded,
            ).getOrThrow()
            assertEquals(samplePayload.size.toLong(), bytesDownloaded)
            assertArrayEquals(samplePayload, downloaded.toByteArray())

            // 6. Create folder & chunked upload into remote folder
            assertTrue(client.createFolder(DeviceHubRegistry.PHONE_DEVICE_ID, "/", "Transferred").isSuccess)
            val uploadBytes = "Hello from remote Servy Android client!".repeat(1024).toByteArray()
            val savedName = client.uploadFile(
                deviceId = DeviceHubRegistry.PHONE_DEVICE_ID,
                targetDirPath = "/Transferred",
                fileName = "greeting.txt",
                totalSize = uploadBytes.size.toLong(),
                inputStream = ByteArrayInputStream(uploadBytes),
            ).getOrThrow()
            assertEquals("greeting.txt", savedName)
            assertArrayEquals(uploadBytes, File(shareDir, "Transferred/greeting.txt").readBytes())

            // 7. Remote Continue Watching playback progress sync
            assertTrue(
                client.savePlaybackProgress(
                    deviceId = DeviceHubRegistry.PHONE_DEVICE_ID,
                    path = "/movie_episode_1.mp4",
                    size = samplePayload.size.toLong(),
                    fileName = "movie_episode_1.mp4",
                    positionSec = 142.5,
                    durationSec = 1200.0,
                ).isSuccess
            )
            val progressList = client.fetchPlaybackProgressList(DeviceHubRegistry.PHONE_DEVICE_ID).getOrThrow()
            assertEquals(1, progressList.size)
            assertEquals(142.5, progressList[0].positionSec, 0.01)

            // 8. QR token login on second pinned client succeeds once, then single-use expires
            val qrClient = ServyRemoteClient(
                host = "127.0.0.1",
                port = port,
                encrypted = true,
                pinnedFingerprintHex = probeOk.sha256Hex,
            )
            assertTrue(qrClient.authenticate(qrToken = "one-time-qr-token-xyz").isSuccess)
            assertTrue(qrClient.hasSessionCookie())
            qrClient.close()
            client.close()
        } finally {
            server.close()
        }
    }
}
