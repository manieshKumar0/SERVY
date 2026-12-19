package com.example

import com.example.network.SavedPeerBookmark
import com.example.network.SavedPeerStore
import com.example.server.LocalHttpServer
import com.example.server.PwaAssets
import com.example.server.ServerConfig
import com.example.server.WebDashboardHtml
import com.example.storage.VirtualStorage
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.atomic.AtomicLong
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class PwaAndSavedPeersTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun `saved peer store persists aliases pins ordering rename remove and lru cap`() {
        val file = File(tempFolder.root, "servy_saved_peers.json")
        val now = AtomicLong(1_000L)
        val store = SavedPeerStore(persistFile = file, clockMs = { now.incrementAndGet() })

        val first = store.upsert(
            displayName = "Living Room TV",
            host = "192.168.1.50",
            port = 18443,
            encrypted = true,
            pinnedFingerprintHex = "AABBCCDDEEFF0011",
            readOnly = true,
            pinRequired = true,
        )
        val second = store.upsert(
            displayName = "Office Tablet",
            host = "192.168.1.75",
            port = 18080,
            encrypted = false,
            pinnedFingerprintHex = "should-be-dropped-for-http",
            readOnly = false,
            pinRequired = false,
        )
        assertNull("HTTP peers must not retain TLS fingerprint pins", second.pinnedFingerprintHex)
        assertEquals("aabbccddeeff0011", first.pinnedFingerprintHex)

        // Most recent first
        assertEquals(listOf(second.id, first.id), store.list().map { it.id })

        // Reconnecting manually by IP:port preserves custom alias and existing TLS pin.
        val reconnected = store.upsert(
            displayName = "192.168.1.50:18443",
            host = "192.168.1.50",
            port = 18443,
            encrypted = true,
            pinnedFingerprintHex = null,
            readOnly = false,
            pinRequired = true,
        )
        assertEquals("Living Room TV", reconnected.displayName)
        assertEquals("aabbccddeeff0011", reconnected.pinnedFingerprintHex)

        // Reload from disk and verify persistence + rename + delete
        val reloaded = SavedPeerStore(persistFile = file, clockMs = { now.incrementAndGet() })
        assertEquals(2, reloaded.list().size)
        assertEquals("aabbccddeeff0011", reloaded.findPinnedFingerprint("192.168.1.50", 18443))
        val renamed = reloaded.rename(first.id, "Cinema TV")
        assertNotNull(renamed)
        assertEquals("Cinema TV", renamed?.displayName)
        assertEquals("Cinema TV", SavedPeerStore(persistFile = file).get(first.id)?.displayName)

        reloaded.remove(second.id)
        assertNull(SavedPeerStore(persistFile = file).get(second.id))

        // Verify raw JSON never stores auth cookies/PIN fields
        val raw = file.readText(Charsets.UTF_8).lowercase()
        assertFalse(raw.contains("cookie"))
        assertFalse(raw.contains("servy_auth"))
        assertFalse(raw.contains("passcode"))

        // Verify LRU max-bookmark cap
        for (i in 1..50) {
            reloaded.upsert(
                displayName = "Peer $i",
                host = "10.0.0.$i",
                port = 18443,
                encrypted = true,
                pinnedFingerprintHex = "00112233",
                readOnly = true,
                pinRequired = false,
            )
        }
        assertEquals(SavedPeerStore.MAX_BOOKMARKS, reloaded.list().size)
        assertNotNull(reloaded.get(SavedPeerBookmark.makeId("10.0.0.50", 18443, true)))
    }

    @Test
    fun `server exposes pwa manifest service worker icons and updated csp without auth`() {
        val fakePng192 = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A, 1, 2, 3)
        val fakePng512 = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A, 9, 8, 7)

        val storage = VirtualStorage(
            contentResolver = null,
            mountsProvider = { emptyList() },
            excludedPathsProvider = { emptySet() },
        )
        val server = LocalHttpServer(
            config = ServerConfig(
                port = 0,
                encrypted = false,
                passcodeEnabled = true,
                passcodeHash = "deadbeef",
                passcodeSalt = "cafebabe",
                allowRemoteWrites = false,
            ),
            storage = storage,
            canWriteProvider = { false },
            pwaIconPngProvider = { size -> if (size >= 384) fakePng512 else fakePng192 },
        )
        server.start()
        try {
            val base = "http://127.0.0.1:${server.actualPort}"

            // 1. Root HTML CSP allows manifest & worker and includes PWA metadata
            val rootConn = (URL("$base/").openConnection() as HttpURLConnection)
            assertEquals(200, rootConn.responseCode)
            val csp = rootConn.getHeaderField("Content-Security-Policy").orEmpty()
            assertTrue("Expected manifest-src 'self' in CSP: $csp", csp.contains("manifest-src 'self'"))
            assertTrue("Expected worker-src 'self' in CSP: $csp", csp.contains("worker-src 'self'"))
            val html = rootConn.inputStream.bufferedReader().readText()
            assertTrue(html.contains("""rel="manifest" href="/manifest.webmanifest""""))
            assertTrue(html.contains("""rel="apple-touch-icon" href="/pwa-icon-192.png""""))
            assertTrue(html.contains("navigator.serviceWorker.register('/sw.js'"))
            assertTrue(WebDashboardHtml.HTML.contains("beforeinstallprompt"))

            // 2. Web App Manifest
            val manifestConn = (URL("$base${PwaAssets.MANIFEST_PATH}").openConnection() as HttpURLConnection)
            assertEquals(200, manifestConn.responseCode)
            assertTrue(manifestConn.contentType.orEmpty().contains("manifest+json"))
            val manifestText = manifestConn.inputStream.bufferedReader().readText()
            assertTrue(manifestText.contains(""""display": "standalone""""))
            assertTrue(manifestText.contains("/pwa-icon-192.png"))
            assertTrue(manifestText.contains("/pwa-icon-512.png"))

            // 3. Service Worker
            val swConn = (URL("$base${PwaAssets.SERVICE_WORKER_PATH}").openConnection() as HttpURLConnection)
            assertEquals(200, swConn.responseCode)
            assertEquals("/", swConn.getHeaderField("Service-Worker-Allowed"))
            assertTrue(swConn.contentType.orEmpty().contains("javascript"))
            val swText = swConn.inputStream.bufferedReader().readText()
            assertTrue(swText.contains("startsWith('/api/')"))
            assertTrue(swText.contains("Servy Hub Unreachable"))

            // 4. Icons (192 PNG, 512 PNG, SVG, favicon)
            val png192Conn = (URL("$base${PwaAssets.ICON_192_PATH}").openConnection() as HttpURLConnection)
            assertEquals(200, png192Conn.responseCode)
            assertEquals("image/png", png192Conn.contentType)
            assertArrayEquals(fakePng192, png192Conn.inputStream.readBytes())

            val png512Conn = (URL("$base${PwaAssets.ICON_512_PATH}").openConnection() as HttpURLConnection)
            assertEquals(200, png512Conn.responseCode)
            assertEquals("image/png", png512Conn.contentType)
            assertArrayEquals(fakePng512, png512Conn.inputStream.readBytes())

            val svgConn = (URL("$base${PwaAssets.ICON_SVG_PATH}").openConnection() as HttpURLConnection)
            assertEquals(200, svgConn.responseCode)
            assertTrue(svgConn.contentType.orEmpty().contains("image/svg+xml"))
            assertTrue(svgConn.inputStream.bufferedReader().readText().contains("<svg"))

            val favConn = (URL("$base/favicon.ico").openConnection() as HttpURLConnection)
            assertEquals(200, favConn.responseCode)
            favConn.inputStream.close()
        } finally {
            server.close()
        }
    }
}
