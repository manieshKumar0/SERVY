package com.example.server

import java.io.ByteArrayOutputStream
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.security.MessageDigest
import java.util.Locale
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Semaphore
import java.util.concurrent.TimeUnit
import kotlin.math.abs

/**
 * Fetches official movie and TV series posters from free, no-API-key public endpoints
 * (iTunes Search API & TVmaze) and persists them permanently on disk so each title is
 * downloaded once and served forever straight from the Servy hub.
 */
class MoviePosterFetcher(
    private val posterDir: File?,
    private val clockMs: () -> Long = { System.currentTimeMillis() },
    private val httpGetBytes: (String) -> HttpBytesResult = ::defaultHttpsGet,
) {
    data class HttpBytesResult(
        val statusCode: Int,
        val bytes: ByteArray,
        val isTransientError: Boolean = false,
    )

    data class ParsedMediaTitle(
        val title: String,
        val year: Int?,
        val isTvSeries: Boolean,
        val season: Int?,
        val episode: Int?,
        val cacheKey: String,
    )

    sealed class PosterResult {
        data class Found(
            val bytes: ByteArray,
            val contentType: String,
            val etag: String,
            val source: String,
        ) : PosterResult()

        object NotFound : PosterResult()
        object Unavailable : PosterResult()
    }

    private data class IndexEntry(
        val status: String, // "hit" or "miss"
        val fileName: String,
        val contentType: String,
        val source: String,
        val etag: String,
        val updatedAtMs: Long,
    )

    private val lock = Any()
    private val index = LinkedHashMap<String, IndexEntry>()
    private val inFlight = ConcurrentHashMap<String, CompletableFuture<PosterResult>>()
    private val netPermits = Semaphore(MAX_CONCURRENT_FETCHES, true)
    @Volatile
    private var loaded = false

    fun lookupEtagIfCached(fileName: String, virtualPath: String = ""): String? {
        if (posterDir == null) return null
        val parsed = parseMediaTitle(fileName, virtualPath) ?: return null
        ensureLoaded()
        val entry = synchronized(lock) { index[parsed.cacheKey] } ?: return null
        if (entry.status != "hit" || entry.fileName.isBlank()) return null
        val file = File(posterDir, entry.fileName)
        return if (file.isFile && file.length() > 0L) entry.etag else null
    }

    fun getOrFetchPoster(
        fileName: String,
        virtualPath: String = "",
        forceRefresh: Boolean = false,
    ): PosterResult {
        val dir = posterDir ?: return PosterResult.Unavailable
        val parsed = parseMediaTitle(fileName, virtualPath) ?: return PosterResult.NotFound
        ensureLoaded()

        if (!forceRefresh) {
            val cached = readCachedEntry(dir, parsed.cacheKey)
            if (cached != null) return cached
        }

        val existing = inFlight[parsed.cacheKey]
        if (existing != null && !forceRefresh) {
            return runCatching { existing.get(12_000L, TimeUnit.MILLISECONDS) }.getOrDefault(PosterResult.Unavailable)
        }

        val created = CompletableFuture<PosterResult>()
        val winner = if (forceRefresh) {
            inFlight[parsed.cacheKey] = created
            created
        } else {
            inFlight.putIfAbsent(parsed.cacheKey, created) ?: created
        }
        if (winner !== created) {
            return runCatching { winner.get(12_000L, TimeUnit.MILLISECONDS) }.getOrDefault(PosterResult.Unavailable)
        }

        return try {
            val fetched = fetchAndPersist(dir, parsed)
            created.complete(fetched)
            fetched
        } catch (_: Throwable) {
            created.complete(PosterResult.Unavailable)
            PosterResult.Unavailable
        } finally {
            inFlight.remove(parsed.cacheKey, created)
        }
    }

    private fun readCachedEntry(dir: File, cacheKey: String): PosterResult? {
        val entry = synchronized(lock) { index[cacheKey] } ?: return null
        if (entry.status == "hit") {
            val file = File(dir, entry.fileName)
            val bytes = runCatching { if (file.isFile && file.length() in 1L..MAX_POSTER_BYTES.toLong()) file.readBytes() else null }.getOrNull()
            if (bytes != null && bytes.isNotEmpty()) {
                return PosterResult.Found(
                    bytes = bytes,
                    contentType = entry.contentType.ifBlank { detectImageContentType(bytes) ?: "image/jpeg" },
                    etag = entry.etag.ifBlank { makeEtag(cacheKey, bytes) },
                    source = "cache",
                )
            }
            // File was removed externally; purge stale index pointer
            synchronized(lock) { index.remove(cacheKey) }
            persistIndexLockedSafe(dir)
            return null
        }
        if (entry.status == "miss") {
            if (clockMs() - entry.updatedAtMs < MISS_CACHE_TTL_MS) {
                return PosterResult.NotFound
            }
            return null
        }
        return null
    }

    private fun fetchAndPersist(dir: File, parsed: ParsedMediaTitle): PosterResult {
        if (!netPermits.tryAcquire(5_000L, TimeUnit.MILLISECONDS)) {
            return PosterResult.Unavailable
        }
        return try {
            var sawTransientError = false
            val attempt = if (parsed.isTvSeries) {
                fetchFromTvMaze(parsed) { sawTransientError = true }
                    ?: fetchFromItunes(parsed, isTv = true) { sawTransientError = true }
            } else {
                fetchFromItunes(parsed, isTv = false) { sawTransientError = true }
                    ?: fetchFromTvMaze(parsed) { sawTransientError = true }
            }

            if (attempt != null) {
                val (rawBytes, contentType, source) = attempt
                val ext = when (contentType) {
                    "image/png" -> "png"
                    "image/webp" -> "webp"
                    else -> "jpg"
                }
                val fileName = "${sha256Hex(parsed.cacheKey).take(28)}.$ext"
                val etag = makeEtag(parsed.cacheKey, rawBytes)
                if (!dir.exists()) dir.mkdirs()
                val tmp = File(dir, "$fileName.tmp")
                val target = File(dir, fileName)
                runCatching {
                    tmp.writeBytes(rawBytes)
                    if (target.exists() && !target.delete()) {
                        // Ignore; renameTo may still overwrite on POSIX
                    }
                    if (!tmp.renameTo(target)) {
                        target.writeBytes(rawBytes)
                        tmp.delete()
                    }
                }
                val entry = IndexEntry(
                    status = "hit",
                    fileName = fileName,
                    contentType = contentType,
                    source = source,
                    etag = etag,
                    updatedAtMs = clockMs(),
                )
                synchronized(lock) {
                    index[parsed.cacheKey] = entry
                    persistIndexLocked(dir)
                }
                PosterResult.Found(
                    bytes = rawBytes,
                    contentType = contentType,
                    etag = etag,
                    source = source,
                )
            } else if (sawTransientError) {
                // Do not cache a miss when the hub is offline or an API timed out.
                PosterResult.Unavailable
            } else {
                val missEntry = IndexEntry(
                    status = "miss",
                    fileName = "",
                    contentType = "",
                    source = "none",
                    etag = "",
                    updatedAtMs = clockMs(),
                )
                synchronized(lock) {
                    index[parsed.cacheKey] = missEntry
                    persistIndexLocked(dir)
                }
                PosterResult.NotFound
            }
        } finally {
            netPermits.release()
        }
    }

    private fun fetchFromItunes(
        parsed: ParsedMediaTitle,
        isTv: Boolean,
        onTransientError: () -> Unit,
    ): Triple<ByteArray, String, String>? {
        val queries = LinkedHashSet<String>()
        queries.add(parsed.title)
        // Helpful fallback for titles like "Dune - Part One" or "Spider-Man - Across..."
        val strippedPart = parsed.title
            .replace(Regex("""\b(part\s+(one|two|three|four|five|six|i|ii|iii|iv|v|1|2|3|4|5))\b""", RegexOption.IGNORE_CASE), "")
            .replace(Regex("""\s+"""), " ")
            .trim()
        if (strippedPart.length >= 2 && !strippedPart.equals(parsed.title, ignoreCase = true)) {
            queries.add(strippedPart)
        }
        val media = if (isTv) "tvShow" else "movie"
        val entity = if (isTv) "tvSeason" else "movie"

        for (query in queries) {
            val encoded = URLEncoder.encode(query, "UTF-8")
            val apiUrl = "https://itunes.apple.com/search?term=$encoded&media=$media&entity=$entity&limit=8"
            val apiRes = httpGetBytes(apiUrl)
            if (apiRes.isTransientError || apiRes.statusCode !in 200..299) {
                onTransientError()
                return null
            }
            val obj = runCatching { MiniJson.parseObject(String(apiRes.bytes, Charsets.UTF_8)) }.getOrNull() ?: continue
            val results = obj["results"] as? List<*> ?: continue
            var bestScore = -1
            var bestUrl: String? = null
            var fallbackUrl: String? = null
            for (raw in results) {
                val m = raw as? Map<*, *> ?: continue
                val title = (if (isTv) m["collectionName"] else m["trackName"]) as? String
                    ?: m["trackName"] as? String
                    ?: m["collectionName"] as? String
                    ?: continue
                val art100 = (m["artworkUrl100"] as? String)?.trim().orEmpty()
                if (art100.isBlank()) continue
                val releaseDate = (m["releaseDate"] as? String).orEmpty()
                val relYear = releaseDate.take(4).toIntOrNull()
                val score = scoreMatch(parsed.title, parsed.year, title, relYear)
                if (score > bestScore && score >= MIN_MATCH_SCORE) {
                    bestScore = score
                    bestUrl = upgradeItunesArtworkUrl(art100, preferPortrait = !isTv)
                    fallbackUrl = forceHttps(art100)
                }
            }
            if (bestUrl != null) {
                val img = downloadValidatedImage(bestUrl, onTransientError)
                    ?: fallbackUrl?.takeIf { it != bestUrl }?.let { downloadValidatedImage(it, onTransientError) }
                if (img != null) {
                    return Triple(img.first, img.second, "itunes")
                }
            }
        }
        return null
    }

    private fun fetchFromTvMaze(
        parsed: ParsedMediaTitle,
        onTransientError: () -> Unit,
    ): Triple<ByteArray, String, String>? {
        val encoded = URLEncoder.encode(parsed.title, "UTF-8")
        val apiUrl = "https://api.tvmaze.com/singlesearch/shows?q=$encoded"
        val apiRes = httpGetBytes(apiUrl)
        if (apiRes.isTransientError) {
            onTransientError()
            return null
        }
        if (apiRes.statusCode == 404) return null
        if (apiRes.statusCode !in 200..299) {
            onTransientError()
            return null
        }
        val obj = runCatching { MiniJson.parseObject(String(apiRes.bytes, Charsets.UTF_8)) }.getOrNull() ?: return null
        val name = (obj["name"] as? String).orEmpty()
        val premiered = (obj["premiered"] as? String).orEmpty()
        val relYear = premiered.take(4).toIntOrNull()
        if (scoreMatch(parsed.title, parsed.year, name, relYear) < MIN_MATCH_SCORE) {
            return null
        }
        val imgMap = obj["image"] as? Map<*, *> ?: return null
        val candidateUrl = forceHttps(
            (imgMap["original"] as? String)?.takeIf { it.isNotBlank() }
                ?: (imgMap["medium"] as? String)?.takeIf { it.isNotBlank() }
                ?: return null
        )
        val img = downloadValidatedImage(candidateUrl, onTransientError) ?: return null
        return Triple(img.first, img.second, "tvmaze")
    }

    private fun downloadValidatedImage(
        rawUrl: String,
        onTransientError: () -> Unit,
    ): Pair<ByteArray, String>? {
        val url = forceHttps(rawUrl)
        if (!url.startsWith("https://")) return null
        val res = httpGetBytes(url)
        if (res.isTransientError || res.statusCode !in 200..299) {
            if (res.isTransientError) onTransientError()
            return null
        }
        if (res.bytes.isEmpty() || res.bytes.size > MAX_POSTER_BYTES) return null
        val contentType = detectImageContentType(res.bytes) ?: return null
        return res.bytes to contentType
    }

    private fun ensureLoaded() {
        if (loaded) return
        val dir = posterDir ?: return
        synchronized(lock) {
            if (loaded) return
            val indexFile = File(dir, INDEX_FILE_NAME)
            if (indexFile.isFile) {
                val parsed = runCatching {
                    MiniJson.parseObject(indexFile.readText(Charsets.UTF_8))
                }.getOrNull()
                val rawEntries = parsed?.get("entries") as? Map<*, *>
                if (rawEntries != null) {
                    for ((k, v) in rawEntries) {
                        val key = k as? String ?: continue
                        val m = v as? Map<*, *> ?: continue
                        val status = (m["status"] as? String).orEmpty()
                        if (status != "hit" && status != "miss") continue
                        index[key] = IndexEntry(
                            status = status,
                            fileName = (m["fileName"] as? String).orEmpty(),
                            contentType = (m["contentType"] as? String).orEmpty(),
                            source = (m["source"] as? String).orEmpty(),
                            etag = (m["etag"] as? String).orEmpty(),
                            updatedAtMs = (m["updatedAtMs"] as? Number)?.toLong() ?: 0L,
                        )
                    }
                }
            }
            loaded = true
        }
    }

    private fun persistIndexLockedSafe(dir: File) {
        synchronized(lock) {
            runCatching { persistIndexLocked(dir) }
        }
    }

    private fun persistIndexLocked(dir: File) {
        runCatching {
            if (!dir.exists()) dir.mkdirs()
            val entryFields = LinkedHashMap<String, Any?>()
            for ((key, entry) in index) {
                entryFields[key] = MiniJson.RawJson(
                    MiniJson.obj(
                        "status" to entry.status,
                        "fileName" to entry.fileName,
                        "contentType" to entry.contentType,
                        "source" to entry.source,
                        "etag" to entry.etag,
                        "updatedAtMs" to entry.updatedAtMs,
                    )
                )
            }
            val entriesJson = MiniJson.obj(*entryFields.entries.map { it.key to it.value }.toTypedArray())
            val rootJson = MiniJson.obj(
                "version" to 1,
                "entries" to MiniJson.RawJson(entriesJson),
            )
            val tmp = File(dir, "$INDEX_FILE_NAME.tmp")
            val target = File(dir, INDEX_FILE_NAME)
            tmp.writeText(rootJson, Charsets.UTF_8)
            if (!tmp.renameTo(target)) {
                target.writeText(rootJson, Charsets.UTF_8)
                tmp.delete()
            }
        }
    }

    companion object {
        private const val INDEX_FILE_NAME = "index.json"
        private const val MAX_POSTER_BYTES = 2 * 1024 * 1024
        private const val MAX_CONCURRENT_FETCHES = 3
        private const val MISS_CACHE_TTL_MS = 7L * 24L * 60L * 60L * 1000L
        private const val MIN_MATCH_SCORE = 55

        private val VIDEO_EXT_REGEX by lazy { Regex("""\.(mkv|mp4|avi|mov|m4v|webm|ts|wmv|flv|mpg|mpeg|m2ts)$""", RegexOption.IGNORE_CASE) }
        private val CAMERA_CLIP_REGEX by lazy {
            Regex(
                """^(img|vid|pxl|dsc|dji|mvi|mov|screen[_\s-]?recording|screenshot|whatsapp[_\s-]?video|win)[_\s-]?\d{4,}""",
                RegexOption.IGNORE_CASE,
            )
        }
        private val TV_PATTERN_REGEX by lazy {
            Regex(
                """(?i)(?:^|[\s._()\[\]-])(?:S(\d{1,2})[\s._-]*E(\d{1,3})|(\d{1,2})x(\d{2,3})|Season[\s._-]*(\d{1,2})(?:[\s._-]+(?:Episode|Ep)[\s._-]*(\d{1,3}))?|(?:Episode|Ep)[\s._-]*(\d{1,3}))(?=$|[\s._()\[\]-])""",
            )
        }
        private val YEAR_TOKEN_REGEX by lazy { Regex("""\b(19[2-9]\d|20[0-3]\d)\b""") }
        // Escape ] and } explicitly: Android's ICU4C regex engine rejects bare } outside a character class.
        private val BRACKET_TAG_REGEX by lazy { Regex("""\[[^\]]*\]|\{[^\}]*\}""") }
        private val RELEASE_STOP_REGEX by lazy {
            Regex(
                """(?i)\b(2160p|1080p|720p|480p|360p|4k|8k|uhd|fhd|hd|bluray|blu-ray|bdrip|brrip|web-dl|webdl|webrip|web|hdtv|dvdrip|hdrip|remux|hdr10\+|hdr10|hdr|dovi|dv|sdr|x264|x265|h\.?264|h\.?265|hevc|av1|xvid|divx|aac|ac3|eac3|e-ac-3|dts(?:-hd)?|truehd|atmos|flac|opus|mp3|ddp\d*(?:\.\d)?|dd\d*(?:\.\d)?|ma|amzn|nf|netflix|dsnp|atvp|hmax|max|hulu|pcok|pmtp|proper|repack|rerip|extended|unrated|directors?\.?cut|theatrical|imax|multi|dual|subbed|dubbed|esub|hc|cam|telesync|10bit|8bit|yts|yify|rarbg|sparks|evo|galaxyrg|pahe|psa|tigole|qxr|criterion|open\.?matte)\b""",
            )
        }
        private val PAREN_EMPTY_OR_TECH_REGEX by lazy {
            Regex(
                """\((?:[^\)]*(?:1080p|2160p|720p|480p|bluray|web|x264|x265|hevc|hdr|yts|rarbg|aac|dts|ma)[^\)]*|\s*)\)""",
                RegexOption.IGNORE_CASE,
            )
        }
        private val NON_ALNUM_REGEX by lazy { Regex("""[^a-z0-9]+""") }

        fun parseMediaTitle(rawName: String, virtualPath: String = ""): ParsedMediaTitle? {
            val base = rawName.trim().substringAfterLast('/').substringAfterLast('\\')
            if (base.isBlank()) return null
            val withoutExt = base.replace(VIDEO_EXT_REGEX, "").trim()
            if (withoutExt.isBlank()) return null
            if (CAMERA_CLIP_REGEX.containsMatchIn(withoutExt)) return null

            var working = withoutExt
                .replace(BRACKET_TAG_REGEX, " ")
                .replace(PAREN_EMPTY_OR_TECH_REGEX, " ")
                .replace('_', ' ')
                .replace('.', ' ')

            val pathLower = virtualPath.lowercase(Locale.US)
            val pathHintsTv = pathLower.contains("/tv/") ||
                pathLower.contains("/tv shows/") ||
                pathLower.contains("/shows/") ||
                pathLower.contains("/series/") ||
                pathLower.contains("/anime/")
            var isTv = false
            var season: Int? = null
            var episode: Int? = null

            val tvMatch = TV_PATTERN_REGEX.find(working)
            if (tvMatch != null) {
                isTv = true
                season = (tvMatch.groupValues[1].ifBlank { tvMatch.groupValues[3] }.ifBlank { tvMatch.groupValues[5] }).toIntOrNull()
                episode = (tvMatch.groupValues[2].ifBlank { tvMatch.groupValues[4] }.ifBlank { tvMatch.groupValues[6] }.ifBlank { tvMatch.groupValues[7] }).toIntOrNull()
                val beforeTv = working.substring(0, tvMatch.range.first).trim()
                if (beforeTv.isNotBlank()) {
                    working = beforeTv
                }
            } else {
                val seasonPack = Regex("""(?i)(?:^|[\s._()\[\]-])S(\d{1,2})(?=$|[\s._()\[\]-])""").find(working)
                if (seasonPack != null && seasonPack.range.first > 1) {
                    isTv = true
                    season = seasonPack.groupValues[1].toIntOrNull()
                    working = working.substring(0, seasonPack.range.first).trim()
                } else if (pathHintsTv && !pathLower.contains("/movies/")) {
                    isTv = true
                }
            }

            // Cut off at the first technical release token if it appears after the title
            val stopMatch = RELEASE_STOP_REGEX.find(working)
            if (stopMatch != null && stopMatch.range.first > 1) {
                working = working.substring(0, stopMatch.range.first).trim()
            }

            // Extract release year (prefer the last year not at position 0 so "2012 (2009)" / "Blade Runner 2049 2017" work)
            val yearMatches = YEAR_TOKEN_REGEX.findAll(working).toList()
            var year: Int? = null
            if (yearMatches.isNotEmpty()) {
                val chosen = yearMatches.lastOrNull { it.range.first > 0 }
                if (chosen != null) {
                    year = chosen.groupValues[1].toIntOrNull()
                    working = working.substring(0, chosen.range.first).trim()
                }
            }

            val cleaned = working
                .replace('(', ' ')
                .replace(')', ' ')
                .replace(Regex("""\s*-\s*-\s*"""), " - ")
                .replace(Regex("""\s*[:|–—-]+\s*$"""), "")
                .replace(Regex("""\s*[-–—]\s*"""), " ")
                .replace(Regex("""\s+"""), " ")
                .trim()

            if (cleaned.length < 2) return null
            if (cleaned.all { it.isDigit() || it.isWhitespace() } && year == null) return null

            val normKey = normalizeTitle(cleaned)
            if (normKey.isBlank()) return null
            val cacheKey = buildString {
                append(if (isTv) "tv" else "movie")
                append('|')
                append(normKey)
                append('|')
                append(year?.toString() ?: "")
            }
            return ParsedMediaTitle(
                title = cleaned,
                year = year,
                isTvSeries = isTv,
                season = season,
                episode = episode,
                cacheKey = cacheKey,
            )
        }

        internal fun normalizeTitle(raw: String): String =
            raw.lowercase(Locale.US)
                .replace("&", " and ")
                .replace(NON_ALNUM_REGEX, " ")
                .trim()

        internal fun scoreMatch(queryTitle: String, queryYear: Int?, candTitle: String, candYear: Int?): Int {
            val q = normalizeTitle(queryTitle)
            val c = normalizeTitle(candTitle)
            if (q.isBlank() || c.isBlank()) return 0
            var score = when {
                q == c -> 80
                c.startsWith(q) || q.startsWith(c) -> {
                    val shorter = minOf(q.length, c.length).toDouble()
                    val longer = maxOf(q.length, c.length).toDouble()
                    (55.0 + 20.0 * (shorter / longer)).toInt()
                }
                else -> {
                    val qTokens = q.split(' ').filter { it.isNotEmpty() }.toSet()
                    val cTokens = c.split(' ').filter { it.isNotEmpty() }.toSet()
                    val common = qTokens.intersect(cTokens).size
                    if (common == 0) 0 else ((common.toDouble() / maxOf(qTokens.size, cTokens.size)) * 70.0).toInt()
                }
            }
            if (queryYear != null && candYear != null) {
                val diff = abs(queryYear - candYear)
                score += when {
                    diff == 0 -> 25
                    diff == 1 -> 12
                    diff <= 2 -> 0
                    else -> -25
                }
            }
            return score
        }

        internal fun upgradeItunesArtworkUrl(rawUrl: String, preferPortrait: Boolean): String {
            val secure = forceHttps(rawUrl)
            val sizeToken = if (preferPortrait) "600x900bb" else "600x600bb"
            return secure.replace(Regex("""\d+x\d+bb\.(jpg|jpeg|png|webp)$""", RegexOption.IGNORE_CASE)) { m ->
                "$sizeToken.${m.groupValues[1]}"
            }
        }

        private fun forceHttps(url: String): String =
            if (url.startsWith("http://", ignoreCase = true)) {
                "https://" + url.substring(7)
            } else {
                url
            }

        internal fun detectImageContentType(bytes: ByteArray): String? {
            if (bytes.size < 12) return null
            if (bytes[0] == 0xFF.toByte() && bytes[1] == 0xD8.toByte() && bytes[2] == 0xFF.toByte()) {
                return "image/jpeg"
            }
            if (bytes[0] == 0x89.toByte() && bytes[1] == 0x50.toByte() && bytes[2] == 0x4E.toByte() && bytes[3] == 0x47.toByte()) {
                return "image/png"
            }
            if (bytes[0] == 'R'.code.toByte() && bytes[1] == 'I'.code.toByte() && bytes[2] == 'F'.code.toByte() && bytes[3] == 'F'.code.toByte() &&
                bytes[8] == 'W'.code.toByte() && bytes[9] == 'E'.code.toByte() && bytes[10] == 'B'.code.toByte() && bytes[11] == 'P'.code.toByte()
            ) {
                return "image/webp"
            }
            return null
        }

        private fun sha256Hex(value: String): String {
            val digest = MessageDigest.getInstance("SHA-256").digest(value.toByteArray(Charsets.UTF_8))
            return buildString(digest.size * 2) {
                for (b in digest) {
                    val v = b.toInt() and 0xFF
                    append("0123456789abcdef"[v ushr 4])
                    append("0123456789abcdef"[v and 0x0F])
                }
            }
        }

        private fun makeEtag(cacheKey: String, bytes: ByteArray): String =
            "\"p-${sha256Hex("$cacheKey|${bytes.size}").take(20)}\""

        private fun defaultHttpsGet(rawUrl: String): HttpBytesResult {
            var current = rawUrl
            var redirects = 0
            while (redirects < 4) {
                if (!current.startsWith("https://")) {
                    return HttpBytesResult(0, ByteArray(0), isTransientError = true)
                }
                val conn = try {
                    (URL(current).openConnection() as HttpURLConnection).apply {
                        instanceFollowRedirects = false
                        connectTimeout = 2_500
                        readTimeout = 3_500
                        requestMethod = "GET"
                        setRequestProperty("User-Agent", "Servy/1.3.5 (Android LAN Media Hub)")
                        setRequestProperty("Accept", "application/json,image/*;q=0.9")
                    }
                } catch (_: Throwable) {
                    return HttpBytesResult(0, ByteArray(0), isTransientError = true)
                }
                try {
                    val code = conn.responseCode
                    if (code in listOf(301, 302, 303, 307, 308)) {
                        val loc = conn.getHeaderField("Location")?.trim().orEmpty()
                        if (loc.isBlank()) return HttpBytesResult(code, ByteArray(0), isTransientError = true)
                        current = URL(URL(current), loc).toString()
                        redirects++
                        continue
                    }
                    val stream = if (code in 200..299) conn.inputStream else conn.errorStream
                    val data = if (stream != null) {
                        stream.use { s ->
                            val out = ByteArrayOutputStream()
                            val buf = ByteArray(16 * 1024)
                            var total = 0
                            while (true) {
                                val n = s.read(buf)
                                if (n <= 0) break
                                total += n
                                if (total > MAX_POSTER_BYTES) {
                                    return HttpBytesResult(code, ByteArray(0), isTransientError = false)
                                }
                                out.write(buf, 0, n)
                            }
                            out.toByteArray()
                        }
                    } else {
                        ByteArray(0)
                    }
                    val transient = code >= 500 || code == 429
                    return HttpBytesResult(code, data, isTransientError = transient)
                } catch (_: Throwable) {
                    return HttpBytesResult(0, ByteArray(0), isTransientError = true)
                } finally {
                    conn.disconnect()
                }
            }
            return HttpBytesResult(0, ByteArray(0), isTransientError = true)
        }
    }
}
