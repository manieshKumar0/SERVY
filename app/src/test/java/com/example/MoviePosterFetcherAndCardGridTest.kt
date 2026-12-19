package com.example

import com.example.server.LocalHttpServer
import com.example.server.MoviePosterFetcher
import com.example.server.ServerConfig
import com.example.server.WebDashboardHtml
import com.example.storage.VirtualStorage
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.atomic.AtomicInteger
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

class MoviePosterFetcherAndCardGridTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    // Minimal valid JPEG magic-byte payload
    private val fakeJpeg = byteArrayOf(
        0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte(),
        0x00, 0x10, 'J'.code.toByte(), 'F'.code.toByte(), 'I'.code.toByte(), 'F'.code.toByte(), 0x00, 0x01,
        0x01, 0x02, 0x03, 0x04, 0xFF.toByte(), 0xD9.toByte(),
    )

    @Test
    fun `parses movie and tv filenames cleanly and skips camera clips`() {
        val dune1 = MoviePosterFetcher.parseMediaTitle("Dune - Part One 2021 1080p.BluRay.x264.mkv", "/JellyfinMedia/Movies/Dune - Part One 2021 1080p.BluRay.x264.mkv")
        assertNotNull(dune1)
        assertEquals("Dune Part One", dune1!!.title)
        assertEquals(2021, dune1.year)
        assertFalse(dune1.isTvSeries)

        val dune2 = MoviePosterFetcher.parseMediaTitle("Dune - Part Two 2024 1080p.WEB-DL.mkv")
        assertNotNull(dune2)
        assertEquals("Dune Part Two", dune2!!.title)
        assertEquals(2024, dune2.year)
        assertFalse(dune2.isTvSeries)

        val longlegs = MoviePosterFetcher.parseMediaTitle("Longlegs.2024.1080p.BluRay.x265-RARBG.mp4")
        assertNotNull(longlegs)
        assertEquals("Longlegs", longlegs!!.title)
        assertEquals(2024, longlegs.year)

        val bladeRunner = MoviePosterFetcher.parseMediaTitle("Blade.Runner.2049.2017.2160p.UHD.REMUX.mkv")
        assertNotNull(bladeRunner)
        assertEquals("Blade Runner 2049", bladeRunner!!.title)
        assertEquals(2017, bladeRunner.year)

        val ep1 = MoviePosterFetcher.parseMediaTitle("Breaking.Bad.S01E01.1080p.BluRay.mkv")
        val ep2 = MoviePosterFetcher.parseMediaTitle("Breaking.Bad.S01E02.1080p.BluRay.mkv")
        assertNotNull(ep1)
        assertNotNull(ep2)
        assertTrue(ep1!!.isTvSeries)
        assertEquals("Breaking Bad", ep1.title)
        assertEquals(1, ep1.season)
        assertEquals(1, ep1.episode)
        assertEquals("All episodes of a show must share one cached poster key", ep1.cacheKey, ep2!!.cacheKey)

        val wanda = MoviePosterFetcher.parseMediaTitle("WandaVision.S01.1080pBluRay.10bit.mkv", "/JellyfinMedia/TV Shows/WandaVision.S01.1080pBluRay.10bit.mkv")
        assertNotNull(wanda)
        assertEquals("WandaVision", wanda!!.title)
        assertTrue(wanda.isTvSeries)

        val bracketed = MoviePosterFetcher.parseMediaTitle("[YTS.MX] Dune - Part Two (2024) {HDR} [1080p].mkv")
        assertNotNull(bracketed)
        assertEquals("Dune Part Two", bracketed!!.title)
        assertEquals(2024, bracketed.year)

        // Ensure Android ICU4C-unsafe bare ] / } pattern is gone from MoviePosterFetcher
        val fetcherSrc = File("src/main/java/com/example/server/MoviePosterFetcher.kt").readText(Charsets.UTF_8)
        assertFalse("BRACKET_TAG_REGEX must escape ] and } for Android ICU4C", fetcherSrc.contains("""Regex(\"\"\"\[[^\]]*]|\{[^}]*}\"\"\")"""))
        assertTrue("BRACKET_TAG_REGEX must escape ] and }", fetcherSrc.contains("""\[[^\]]*\]|\{[^\}]*\}"""))

        assertNull(MoviePosterFetcher.parseMediaTitle("VID_20251201_142233.mp4"))
        assertNull(MoviePosterFetcher.parseMediaTitle("IMG_9012.mp4"))
        assertNull(MoviePosterFetcher.parseMediaTitle("Screen_Recording_20260101.mp4"))
    }

    @Test
    fun `fetches movie and tv posters once, saves permanently across restarts, and skips caching offline failures`() {
        val posterDir = tempFolder.newFolder("servy_posters")
        val now = AtomicLong(1_000_000L)
        val calls = AtomicInteger(0)
        var offline = false

        val fetcher = MoviePosterFetcher(
            posterDir = posterDir,
            clockMs = { now.get() },
            httpGetBytes = { url ->
                calls.incrementAndGet()
                if (offline) {
                    MoviePosterFetcher.HttpBytesResult(0, ByteArray(0), isTransientError = true)
                } else if (url.contains("itunes.apple.com")) {
                    val json = """{"resultCount":1,"results":[{"trackName":"Longlegs","releaseDate":"2024-07-12T07:00:00Z","artworkUrl100":"https://is1-ssl.mzstatic.com/image/thumb/Video/100x100bb.jpg"}]}"""
                    MoviePosterFetcher.HttpBytesResult(200, json.toByteArray(Charsets.UTF_8))
                } else if (url.contains("mzstatic.com")) {
                    assertTrue("Expected upgraded 600x900 poster URL: $url", url.contains("600x900bb.jpg"))
                    MoviePosterFetcher.HttpBytesResult(200, fakeJpeg)
                } else if (url.contains("api.tvmaze.com")) {
                    val json = """{"name":"Breaking Bad","premiered":"2008-01-20","image":{"medium":"http://static.tvmaze.com/m.jpg","original":"http://static.tvmaze.com/o.jpg"}}"""
                    MoviePosterFetcher.HttpBytesResult(200, json.toByteArray(Charsets.UTF_8))
                } else if (url.contains("static.tvmaze.com")) {
                    assertTrue("Expected HTTPS upgraded TVmaze URL: $url", url.startsWith("https://"))
                    MoviePosterFetcher.HttpBytesResult(200, fakeJpeg)
                } else {
                    MoviePosterFetcher.HttpBytesResult(404, ByteArray(0))
                }
            },
        )

        // 1. Offline attempt must NOT cache a permanent miss
        offline = true
        val offlineRes = fetcher.getOrFetchPoster("Longlegs.2024.1080p.BluRay.mkv")
        assertTrue(offlineRes is MoviePosterFetcher.PosterResult.Unavailable)

        // 2. Coming online fetches movie poster & saves permanently
        offline = false
        val firstHit = fetcher.getOrFetchPoster("Longlegs.2024.1080p.BluRay.mkv")
        assertTrue(firstHit is MoviePosterFetcher.PosterResult.Found)
        firstHit as MoviePosterFetcher.PosterResult.Found
        assertEquals("itunes", firstHit.source)
        assertEquals("image/jpeg", firstHit.contentType)
        assertArrayEquals(fakeJpeg, firstHit.bytes)
        val callsAfterMovie = calls.get()

        // 3. New instance (simulates app restart) serves from disk forever with ZERO network calls
        now.addAndGet(365L * 24L * 60L * 60L * 1000L * 5L) // +5 years
        val reloaded = MoviePosterFetcher(
            posterDir = posterDir,
            clockMs = { now.get() },
            httpGetBytes = { throw AssertionError("Cached poster must never hit the network again: $it") },
        )
        val cachedHit = reloaded.getOrFetchPoster("Longlegs.2024.1080p.BluRay.mkv")
        assertTrue(cachedHit is MoviePosterFetcher.PosterResult.Found)
        cachedHit as MoviePosterFetcher.PosterResult.Found
        assertEquals("cache", cachedHit.source)
        assertArrayEquals(fakeJpeg, cachedHit.bytes)
        assertEquals(callsAfterMovie, calls.get())

        // 4. TV series fetches once and shares poster across episodes
        val tv1 = fetcher.getOrFetchPoster("Breaking.Bad.S01E01.1080p.mkv")
        assertTrue(tv1 is MoviePosterFetcher.PosterResult.Found)
        assertEquals("tvmaze", (tv1 as MoviePosterFetcher.PosterResult.Found).source)
        val callsAfterTv1 = calls.get()
        val tv2 = fetcher.getOrFetchPoster("Breaking.Bad.S03E09.1080p.mkv")
        assertTrue(tv2 is MoviePosterFetcher.PosterResult.Found)
        assertEquals("cache", (tv2 as MoviePosterFetcher.PosterResult.Found).source)
        assertEquals(callsAfterTv1, calls.get())
    }

    @Test
    fun `server exposes immutable poster endpoint with 304 and dashboard renders four-column poster grid without card checkboxes`() {
        val posterDir = tempFolder.newFolder("http_posters")
        val fetcher = MoviePosterFetcher(
            posterDir = posterDir,
            httpGetBytes = { url ->
                if (url.contains("itunes.apple.com")) {
                    val json = """{"resultCount":1,"results":[{"trackName":"Dune","releaseDate":"2021-10-22T07:00:00Z","artworkUrl100":"https://is1-ssl.mzstatic.com/image/thumb/100x100bb.jpg"}]}"""
                    MoviePosterFetcher.HttpBytesResult(200, json.toByteArray(Charsets.UTF_8))
                } else {
                    MoviePosterFetcher.HttpBytesResult(200, fakeJpeg)
                }
            },
        )
        val storage = VirtualStorage(
            contentResolver = null,
            mountsProvider = { emptyList() },
            excludedPathsProvider = { emptySet() },
        )
        val server = LocalHttpServer(
            config = ServerConfig(
                port = 0,
                encrypted = false,
                passcodeEnabled = false,
                allowRemoteWrites = false,
            ),
            storage = storage,
            canWriteProvider = { false },
            posterDir = posterDir,
            posterFetcher = fetcher,
        )
        server.start()
        try {
            val base = "http://127.0.0.1:${server.actualPort}"
            val c1 = URL("$base/api/poster?path=%2FMovies%2FDune.2021.1080p.mkv&name=Dune.2021.1080p.mkv").openConnection() as HttpURLConnection
            assertEquals(200, c1.responseCode)
            assertEquals("image/jpeg", c1.contentType)
            assertTrue(c1.getHeaderField("Cache-Control").orEmpty().contains("immutable"))
            val etag = c1.getHeaderField("ETag")
            assertNotNull(etag)
            assertArrayEquals(fakeJpeg, c1.inputStream.readBytes())
            c1.disconnect()

            val c304 = (URL("$base/api/poster?path=%2FMovies%2FDune.2021.1080p.mkv&name=Dune.2021.1080p.mkv").openConnection() as HttpURLConnection).apply {
                setRequestProperty("If-None-Match", etag)
            }
            assertEquals(304, c304.responseCode)
            c304.disconnect()
        } finally {
            server.close()
        }

        // Verify 4-column poster card layout & removal of checkbox from grid cards
        val html = WebDashboardHtml.HTML
        assertTrue("Grid must use 4 columns on desktop", html.contains("grid-template-columns: repeat(4, minmax(0, 1fr));"))
        assertTrue("Grid cards must render floating top-right download button", html.contains("card-media-dl"))
        assertTrue("Grid cards must render bottom footer with three-dot menu", html.contains("card-foot") && html.contains("card-menu-btn"))
        assertTrue("Grid cards must request /poster endpoint with thumbnail fallback", html.contains("apiUrl('/poster?path=") && html.contains("data-fallback-src="))
        assertFalse("Old grid card-actions checkbox row must be removed", html.contains("'<div class=\"card-actions\">' + checkBtn + dlBtn"))
    }
}
