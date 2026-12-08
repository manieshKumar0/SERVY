package com.example.server

import org.xml.sax.Attributes
import org.xml.sax.helpers.DefaultHandler
import java.io.ByteArrayInputStream
import java.io.InputStream
import java.net.URLEncoder
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Locale
import java.util.zip.ZipInputStream
import javax.xml.parsers.SAXParserFactory

/**
 * Offline on-device renderer for Office documents (.pptx, .docx, .xlsx, .odp, .odt, .ods, .ppt, .doc, .xls),
 * eBooks (.epub), comics (.cbz), spreadsheets (.csv, .tsv), and archives (.zip, .apk, .jar)
 * so every common file opens cleanly in the browser without external CDN scripts.
 */
object DocumentPreviewer {

    data class AssetData(val mimeType: String, val bytes: ByteArray)

    private val TEXT_BINARY_EXTENSIONS = setOf("ppt", "doc", "xls")

    fun buildPreviewHtml(
        virtualPath: String,
        fileName: String,
        openStream: () -> InputStream?,
        assetBaseUrl: String = "/api/preview-asset",
    ): String? {
        val ext = fileName.substringAfterLast('.', "").lowercase(Locale.US)
        val encodedPath = URLEncoder.encode(virtualPath, "UTF-8")

        return when (ext) {
            "pptx" -> openStream()?.use { renderPptx(encodedPath, fileName, it, assetBaseUrl) }
            "odp" -> openStream()?.use { renderOdp(encodedPath, fileName, it, assetBaseUrl) }
            "docx" -> openStream()?.use { renderDocx(encodedPath, fileName, it, assetBaseUrl) }
            "odt" -> openStream()?.use { renderOdt(encodedPath, fileName, it, assetBaseUrl) }
            "xlsx" -> openStream()?.use { renderXlsx(fileName, it) }
            "ods" -> openStream()?.use { renderOds(fileName, it) }
            "csv", "tsv" -> openStream()?.use { renderDelimited(fileName, it, if (ext == "tsv") '\t' else ',') }
            "epub" -> openStream()?.use { renderEpub(encodedPath, fileName, it) }
            "cbz" -> openStream()?.use { renderCbz(encodedPath, fileName, it, assetBaseUrl) }
            "zip", "apk", "jar" -> openStream()?.use { renderArchiveIndex(fileName, it) }
            in TEXT_BINARY_EXTENSIONS -> openStream()?.use { renderLegacyOffice(fileName, ext, it) }
            else -> null
        }
    }

    private const val MAX_ZIP_ENTRIES = 5_000

    fun extractArchiveAsset(
        entryName: String,
        openStream: () -> InputStream?,
    ): AssetData? {
        val cleanEntry = entryName.replace('\\', '/').trimStart('/')
        if (cleanEntry.isBlank() || cleanEntry.contains("..")) return null
        val stream = openStream() ?: return null
        return stream.use { input ->
            ZipInputStream(input).use { zis ->
                var count = 0
                while (count < MAX_ZIP_ENTRIES) {
                    val ze = zis.nextEntry ?: break
                    count++
                    val norm = ze.name.replace('\\', '/').trimStart('/')
                    if (!ze.isDirectory && norm == cleanEntry) {
                        val bytes = readBounded(zis, 12 * 1024 * 1024)
                        val mime = assetMime(norm)
                        return@use AssetData(mime, bytes)
                    }
                }
                null
            }
        }
    }

    private fun renderPptx(encodedPath: String, fileName: String, stream: InputStream, assetBaseUrl: String): String {
        val entries = readZipEntries(stream, 24 * 1024 * 1024) { name ->
            name.startsWith("ppt/slides/slide") ||
                name.startsWith("ppt/slides/_rels/slide") ||
                name.startsWith("ppt/notesSlides/notesSlide") ||
                name.startsWith("ppt/notesSlides/_rels/")
        }

        val slideNames = entries.keys
            .filter { Regex("""^ppt/slides/slide\d+\.xml$""").matches(it) }
            .sortedBy { extractTrailingNumber(it) }

        if (slideNames.isEmpty()) {
            return wrapDocShell(fileName, "<div class='card'><p class='muted'>No readable slides found in this presentation.</p></div>")
        }

        val body = StringBuilder()
        body.append("<div class='deck-meta'>${esc(fileName)} · ${slideNames.size} slide${if (slideNames.size == 1) "" else "s"}</div>")

        slideNames.forEachIndexed { idx, slideName ->
            val slideNum = extractTrailingNumber(slideName)
            val xmlBytes = entries[slideName] ?: return@forEachIndexed
            val relsBytes = entries["ppt/slides/_rels/slide$slideNum.xml.rels"]
            val relMap = if (relsBytes != null) parseRelationships(relsBytes, "ppt/slides") else emptyMap()
            val parsed = parsePptxSlideXml(xmlBytes)

            val notesRelTarget = relMap.values.firstOrNull { it.contains("notesSlides/notesSlide") }
            val notesText = notesRelTarget?.let { entries[it] }?.let { extractAllTextRuns(it, "p", "t") }.orEmpty()

            body.append("<section class='slide-card'>")
            body.append("<div class='slide-badge'>Slide ${idx + 1}</div>")
            parsed.paragraphs.forEachIndexed { pIdx, para ->
                val cls = if (pIdx == 0) "slide-title" else "slide-line"
                body.append("<p class='$cls'>${esc(para)}</p>")
            }
            if (parsed.imageRelIds.isNotEmpty()) {
                body.append("<div class='media-row'>")
                parsed.imageRelIds.forEach { rId ->
                    val target = relMap[rId]
                    if (target != null && isRenderableImagePath(target)) {
                        val imgUrl = "$assetBaseUrl?path=$encodedPath&entry=${URLEncoder.encode(target, "UTF-8")}"
                        body.append("<img class='slide-img' src='$imgUrl' loading='lazy' alt=''>")
                    }
                }
                body.append("</div>")
            }
            if (notesText.isNotEmpty()) {
                body.append("<div class='slide-notes'><strong>Notes:</strong> ${esc(notesText.joinToString(" "))}</div>")
            }
            if (parsed.paragraphs.isEmpty() && parsed.imageRelIds.isEmpty()) {
                body.append("<p class='muted'>(Visual / shape slide)</p>")
            }
            body.append("</section>")
        }
        return wrapDocShell(fileName, body.toString())
    }

    private fun renderOdp(encodedPath: String, fileName: String, stream: InputStream, assetBaseUrl: String): String {
        val entries = readZipEntries(stream, 16 * 1024 * 1024) { it == "content.xml" }
        val xml = entries["content.xml"] ?: return wrapDocShell(fileName, "<p class='muted'>Empty presentation.</p>")
        val slides = parseOpenDocumentPages(xml)
        val body = StringBuilder("<div class='deck-meta'>${esc(fileName)} · ${slides.size} slides</div>")
        slides.forEachIndexed { idx, slide ->
            body.append("<section class='slide-card'><div class='slide-badge'>Slide ${idx + 1}</div>")
            slide.lines.forEachIndexed { i, line ->
                body.append("<p class='${if (i == 0) "slide-title" else "slide-line"}'>${esc(line)}</p>")
            }
            if (slide.images.isNotEmpty()) {
                body.append("<div class='media-row'>")
                slide.images.forEach { target ->
                    if (isRenderableImagePath(target)) {
                        val imgUrl = "$assetBaseUrl?path=$encodedPath&entry=${URLEncoder.encode(target, "UTF-8")}"
                        body.append("<img class='slide-img' src='$imgUrl' loading='lazy' alt=''>")
                    }
                }
                body.append("</div>")
            }
            body.append("</section>")
        }
        return wrapDocShell(fileName, body.toString())
    }

    private fun renderDocx(encodedPath: String, fileName: String, stream: InputStream, assetBaseUrl: String): String {
        val entries = readZipEntries(stream, 20 * 1024 * 1024) {
            it == "word/document.xml" || it == "word/_rels/document.xml.rels"
        }
        val docXml = entries["word/document.xml"]
            ?: return wrapDocShell(fileName, "<div class='paper'><p class='muted'>Unable to parse Word document.</p></div>")
        val relMap = entries["word/_rels/document.xml.rels"]?.let { parseRelationships(it, "word") }.orEmpty()
        val html = parseDocxXmlToHtml(docXml, relMap, encodedPath, assetBaseUrl)
        return wrapDocShell(fileName, "<article class='paper'>$html</article>")
    }

    private fun renderOdt(encodedPath: String, fileName: String, stream: InputStream, assetBaseUrl: String): String {
        val entries = readZipEntries(stream, 16 * 1024 * 1024) { it == "content.xml" }
        val xml = entries["content.xml"] ?: return wrapDocShell(fileName, "<article class='paper'><p class='muted'>Empty document.</p></article>")
        val pages = parseOpenDocumentPages(xml)
        val sb = StringBuilder("<article class='paper'>")
        pages.forEach { p ->
            p.lines.forEach { sb.append("<p>${esc(it)}</p>") }
            p.images.forEach { img ->
                if (isRenderableImagePath(img)) {
                    val imgUrl = "$assetBaseUrl?path=$encodedPath&entry=${URLEncoder.encode(img, "UTF-8")}"
                    sb.append("<img class='doc-img' src='$imgUrl' loading='lazy' alt=''>")
                }
            }
        }
        sb.append("</article>")
        return wrapDocShell(fileName, sb.toString())
    }

    private fun renderXlsx(fileName: String, stream: InputStream): String {
        val entries = readZipEntries(stream, 24 * 1024 * 1024) {
            it == "xl/sharedStrings.xml" ||
                it == "xl/workbook.xml" ||
                it == "xl/_rels/workbook.xml.rels" ||
                it.startsWith("xl/worksheets/sheet")
        }
        val shared = entries["xl/sharedStrings.xml"]?.let(::parseXlsxSharedStrings).orEmpty()
        val sheetNames = parseXlsxSheetInfo(entries["xl/workbook.xml"], entries["xl/_rels/workbook.xml.rels"])
        val sheetPaths = if (sheetNames.isNotEmpty()) {
            sheetNames.filter { entries.containsKey(it.second) }
        } else {
            entries.keys.filter { Regex("""^xl/worksheets/sheet\d+\.xml$""").matches(it) }
                .sortedBy { extractTrailingNumber(it) }
                .mapIndexed { i, p -> "Sheet ${i + 1}" to p }
        }
        if (sheetPaths.isEmpty()) {
            return wrapDocShell(fileName, "<div class='paper'><p class='muted'>No sheets found in workbook.</p></div>")
        }

        val sb = StringBuilder()
        sb.append("<div class='sheet-tabs'>")
        sheetPaths.forEachIndexed { idx, (name, _) ->
            sb.append("<button class='stab${if (idx == 0) " active" else ""}' type='button' data-sheet-idx='$idx'>${esc(name)}</button>")
        }
        sb.append("</div>")

        sheetPaths.forEachIndexed { idx, (_, path) ->
            val rows = parseXlsxSheetRows(entries[path]!!, shared)
            sb.append("<div class='sheet-pane${if (idx == 0) "" else " hidden"}' data-sheet='$idx'>")
            sb.append(renderTableHtml(rows))
            sb.append("</div>")
        }
        return wrapDocShell(fileName, sb.toString())
    }

    private fun renderOds(fileName: String, stream: InputStream): String {
        val entries = readZipEntries(stream, 16 * 1024 * 1024) { it == "content.xml" }
        val xml = entries["content.xml"] ?: return wrapDocShell(fileName, "<div class='paper'><p class='muted'>Empty spreadsheet.</p></div>")
        val sheets = parseOdsTables(xml)
        if (sheets.isEmpty()) return wrapDocShell(fileName, "<div class='paper'><p class='muted'>No tables found.</p></div>")

        val sb = StringBuilder("<div class='sheet-tabs'>")
        sheets.forEachIndexed { idx, (name, _) ->
            sb.append("<button class='stab${if (idx == 0) " active" else ""}' type='button' data-sheet-idx='$idx'>${esc(name)}</button>")
        }
        sb.append("</div>")
        sheets.forEachIndexed { idx, (_, rows) ->
            sb.append("<div class='sheet-pane${if (idx == 0) "" else " hidden"}' data-sheet='$idx'>${renderTableHtml(rows)}</div>")
        }
        return wrapDocShell(fileName, sb.toString())
    }

    private fun renderDelimited(fileName: String, stream: InputStream, sep: Char): String {
        val raw = String(readBounded(stream, 2 * 1024 * 1024), Charsets.UTF_8)
        val rows = raw.lineSequence()
            .take(800)
            .filter { it.isNotEmpty() }
            .map { parseCsvLine(it, sep) }
            .toList()
        return wrapDocShell(fileName, "<div class='sheet-pane'>${renderTableHtml(rows)}</div>")
    }

    private fun renderEpub(encodedPath: String, fileName: String, stream: InputStream): String {
        val entries = readZipEntries(stream, 24 * 1024 * 1024) { true }
        val containerXml = entries["META-INF/container.xml"]
        val opfPath = containerXml?.let(::findOpfPath)
            ?: entries.keys.firstOrNull { it.endsWith(".opf", ignoreCase = true) }
        val opfBytes = opfPath?.let { entries[it] }
        val opfDir = opfPath?.substringBeforeLast('/', "")?.takeIf { it.isNotEmpty() }.orEmpty()
        val orderedDocs = if (opfBytes != null) {
            parseOpfReadingOrder(opfBytes, opfDir)
        } else {
            entries.keys.filter { it.endsWith(".xhtml", true) || it.endsWith(".html", true) || it.endsWith(".htm", true) }.sorted()
        }

        if (orderedDocs.isEmpty()) {
            return wrapDocShell(fileName, "<div class='paper'><p class='muted'>No readable chapters found in EPUB.</p></div>")
        }

        val sb = StringBuilder("<div class='deck-meta'>${esc(fileName)} · ${orderedDocs.size} sections</div>")
        var rendered = 0
        for (docPath in orderedDocs) {
            val bytes = entries[docPath] ?: continue
            val cleanText = extractPlainTextFromHtml(String(bytes, Charsets.UTF_8))
            if (cleanText.isNotBlank()) {
                sb.append("<section class='slide-card'>")
                cleanText.split("\n\n").forEach { para ->
                    val t = para.trim()
                    if (t.isNotEmpty()) sb.append("<p class='slide-line'>${esc(t)}</p>")
                }
                sb.append("</section>")
                rendered++
            }
            if (rendered >= 120) break
        }
        return wrapDocShell(fileName, sb.toString())
    }

    private fun renderCbz(encodedPath: String, fileName: String, stream: InputStream, assetBaseUrl: String): String {
        val pages = mutableListOf<String>()
        ZipInputStream(stream).use { zis ->
            var count = 0
            while (count < MAX_ZIP_ENTRIES) {
                val ze = zis.nextEntry ?: break
                count++
                val norm = ze.name.replace('\\', '/').trimStart('/')
                if (!ze.isDirectory && isRenderableImagePath(norm) && !norm.startsWith("__MACOSX")) {
                    pages.add(norm)
                }
            }
        }
        pages.sort()
        val sb = StringBuilder("<div class='deck-meta'>${esc(fileName)} · ${pages.size} pages</div><div class='comic-col'>")
        pages.take(250).forEach { p ->
            val src = "$assetBaseUrl?path=$encodedPath&entry=${URLEncoder.encode(p, "UTF-8")}"
            sb.append("<img class='comic-img' src='$src' loading='lazy' alt='${esc(p)}'>")
        }
        sb.append("</div>")
        return wrapDocShell(fileName, sb.toString())
    }

    private fun renderArchiveIndex(fileName: String, stream: InputStream): String {
        data class ZipRow(val name: String, val size: Long, val compressed: Long, val isDir: Boolean)
        val rows = mutableListOf<ZipRow>()
        var totalSize = 0L
        ZipInputStream(stream).use { zis ->
            var count = 0
            while (count < MAX_ZIP_ENTRIES) {
                val ze = zis.nextEntry ?: break
                count++
                val sz = ze.size.coerceAtLeast(0L)
                totalSize += sz
                if (rows.size < 1500) {
                    rows.add(ZipRow(ze.name, sz, ze.compressedSize.coerceAtLeast(0L), ze.isDirectory))
                }
            }
        }
        val sb = StringBuilder()
        sb.append("<div class='deck-meta'>${esc(fileName)} · ${rows.size} entries · ${fmtBytes(totalSize)} uncompressed</div>")
        sb.append("<div class='paper' style='padding:0;overflow:auto;'><table class='grid-tbl'><thead><tr><th>Path</th><th style='text-align:right'>Size</th></tr></thead><tbody>")
        rows.sortedWith(compareByDescending<ZipRow> { it.isDir }.thenBy { it.name.lowercase(Locale.US) })
            .forEach { r ->
                val sz = if (r.isDir) "Folder" else fmtBytes(r.size)
                sb.append("<tr><td style='font-family:ui-monospace,monospace;'>${esc(r.name)}</td><td style='text-align:right;white-space:nowrap;'>$sz</td></tr>")
            }
        sb.append("</tbody></table></div>")
        return wrapDocShell(fileName, sb.toString())
    }

    private fun renderLegacyOffice(fileName: String, ext: String, stream: InputStream): String {
        val raw = readBounded(stream, 8 * 1024 * 1024)
        val lines = extractPrintableTextBlocks(raw)
        val sb = StringBuilder()
        sb.append("<div class='deck-meta'>${esc(fileName)} · Legacy .${ext.uppercase(Locale.US)} extracted text preview</div>")
        sb.append("<article class='paper'>")
        if (lines.isEmpty()) {
            sb.append("<p class='muted'>No embedded text blocks found in this binary file. Use Download to open locally.</p>")
        } else {
            lines.forEach { sb.append("<p>${esc(it)}</p>") }
        }
        sb.append("</article>")
        return wrapDocShell(fileName, sb.toString())
    }

    // ---- XML & format parsers ----

    private data class ParsedSlide(val paragraphs: List<String>, val imageRelIds: List<String>)

    private inline fun parseXml(
        xmlBytes: ByteArray,
        crossinline onStart: (tag: String, attrs: Attributes) -> Unit = { _, _ -> },
        crossinline onText: (text: String) -> Unit = {},
        crossinline onEnd: (tag: String) -> Unit = {},
    ) {
        runCatching {
            val factory = SAXParserFactory.newInstance().apply {
                isNamespaceAware = false
                runCatching { setFeature("http://apache.org/xml/features/disallow-doctype-decl", true) }
            }
            val parser = factory.newSAXParser()
            parser.parse(
                ByteArrayInputStream(xmlBytes),
                object : DefaultHandler() {
                    override fun startElement(uri: String?, localName: String?, qName: String?, attributes: Attributes) {
                        onStart(localTag(qName ?: localName), attributes)
                    }

                    override fun characters(ch: CharArray, start: Int, length: Int) {
                        if (length > 0) onText(String(ch, start, length))
                    }

                    override fun endElement(uri: String?, localName: String?, qName: String?) {
                        onEnd(localTag(qName ?: localName))
                    }
                },
            )
        }
    }

    private fun parsePptxSlideXml(xmlBytes: ByteArray): ParsedSlide {
        val paragraphs = mutableListOf<String>()
        val relIds = mutableListOf<String>()
        val currentPara = StringBuilder()
        var inText = false
        parseXml(
            xmlBytes,
            onStart = { local, attrs ->
                when (local) {
                    "p" -> currentPara.setLength(0)
                    "t" -> inText = true
                    "br" -> currentPara.append('\n')
                    "blip" -> attrLocal(attrs, "embed")?.let { relIds.add(it) }
                }
            },
            onText = { txt -> if (inText) currentPara.append(txt) },
            onEnd = { local ->
                if (local == "t") inText = false
                if (local == "p") {
                    val txt = currentPara.toString().trim()
                    if (txt.isNotEmpty()) paragraphs.add(txt)
                    currentPara.setLength(0)
                }
            },
        )
        return ParsedSlide(paragraphs, relIds.distinct())
    }

    private fun parseDocxXmlToHtml(xmlBytes: ByteArray, relMap: Map<String, String>, encodedPath: String, assetBaseUrl: String): String {
        val sb = StringBuilder()
        var inTable = false
        var inRow = false
        var inCell = false
        var inPara = false
        var inText = false
        var paraStyle = ""
        val paraBuf = StringBuilder()
        val cellBuf = StringBuilder()
        val paraImgs = mutableListOf<String>()

        parseXml(
            xmlBytes,
            onStart = { tag, attrs ->
                when (tag) {
                    "tbl" -> {
                        inTable = true
                        sb.append("<table class='grid-tbl'>")
                    }
                    "tr" -> if (inTable) { inRow = true; sb.append("<tr>") }
                    "tc" -> if (inRow) { inCell = true; cellBuf.setLength(0) }
                    "p" -> {
                        inPara = true
                        paraStyle = ""
                        paraBuf.setLength(0)
                        paraImgs.clear()
                    }
                    "pStyle" -> if (inPara) {
                        paraStyle = attrLocal(attrs, "val").orEmpty()
                    }
                    "t" -> if (inPara) inText = true
                    "br" -> if (inPara) paraBuf.append('\n')
                    "tab" -> if (inPara) paraBuf.append("  ")
                    "blip" -> attrLocal(attrs, "embed")?.let { paraImgs.add(it) }
                }
            },
            onText = { txt -> if (inPara && inText) paraBuf.append(txt) },
            onEnd = { tag ->
                when (tag) {
                    "t" -> inText = false
                    "p" -> {
                        val text = paraBuf.toString().trim()
                        val imgHtml = paraImgs.mapNotNull { rId ->
                            val target = relMap[rId]
                            if (target != null && isRenderableImagePath(target)) {
                                val src = "$assetBaseUrl?path=$encodedPath&entry=${URLEncoder.encode(target, "UTF-8")}"
                                "<img class='doc-img' src='$src' loading='lazy' alt=''>"
                            } else null
                        }.joinToString("")
                        if (inCell) {
                            if (text.isNotEmpty()) {
                                if (cellBuf.isNotEmpty()) cellBuf.append("<br>")
                                cellBuf.append(esc(text))
                            }
                            if (imgHtml.isNotEmpty()) cellBuf.append(imgHtml)
                        } else {
                            if (text.isNotEmpty()) {
                                val low = paraStyle.lowercase(Locale.US)
                                when {
                                    low.contains("title") || low.contains("heading1") -> sb.append("<h1>${esc(text)}</h1>")
                                    low.contains("heading2") -> sb.append("<h2>${esc(text)}</h2>")
                                    low.contains("heading3") -> sb.append("<h3>${esc(text)}</h3>")
                                    else -> sb.append("<p>${esc(text)}</p>")
                                }
                            }
                            if (imgHtml.isNotEmpty()) sb.append(imgHtml)
                        }
                        inPara = false
                    }
                    "tc" -> if (inCell) {
                        sb.append("<td>").append(cellBuf).append("</td>")
                        inCell = false
                    }
                    "tr" -> if (inRow) { sb.append("</tr>"); inRow = false }
                    "tbl" -> if (inTable) { sb.append("</table>"); inTable = false }
                }
            },
        )
        return sb.toString()
    }

    private fun parseXlsxSharedStrings(xmlBytes: ByteArray): List<String> {
        val out = mutableListOf<String>()
        val buf = StringBuilder()
        var inSi = false
        var inText = false
        parseXml(
            xmlBytes,
            onStart = { t, _ ->
                if (t == "si") {
                    inSi = true
                    buf.setLength(0)
                } else if (t == "t" && inSi) {
                    inText = true
                }
            },
            onText = { txt -> if (inSi && inText) buf.append(txt) },
            onEnd = { t ->
                if (t == "t") inText = false
                if (t == "si" && inSi) {
                    out.add(buf.toString())
                    inSi = false
                }
            },
        )
        return out
    }

    private fun parseXlsxSheetInfo(wbBytes: ByteArray?, relsBytes: ByteArray?): List<Pair<String, String>> {
        if (wbBytes == null) return emptyList()
        val relMap = if (relsBytes != null) parseRelationships(relsBytes, "xl") else emptyMap()
        val out = mutableListOf<Pair<String, String>>()
        parseXml(
            wbBytes,
            onStart = { tag, attrs ->
                if (tag == "sheet") {
                    val name = attrLocal(attrs, "name") ?: "Sheet ${out.size + 1}"
                    val rId = attrLocal(attrs, "id")
                    val target = if (rId != null) relMap[rId] else null
                    if (target != null) out.add(name to target)
                }
            },
        )
        return out
    }

    private fun parseXlsxSheetRows(xmlBytes: ByteArray, shared: List<String>): List<List<String>> {
        val rows = mutableListOf<List<String>>()
        var currentRow = mutableListOf<Pair<Int, String>>()
        var inCell = false
        var inValue = false
        var cellType = ""
        var cellColIdx = -1
        val cellVal = StringBuilder()
        parseXml(
            xmlBytes,
            onStart = { t, attrs ->
                if (rows.size >= 600) return@parseXml
                when (t) {
                    "row" -> currentRow = mutableListOf()
                    "c" -> {
                        inCell = true
                        cellType = attrLocal(attrs, "t").orEmpty()
                        val ref = attrLocal(attrs, "r").orEmpty()
                        cellColIdx = colIndexFromRef(ref).takeIf { it >= 0 } ?: currentRow.size
                        cellVal.setLength(0)
                    }
                    "v", "t" -> if (inCell) inValue = true
                }
            },
            onText = { txt -> if (inCell && inValue) cellVal.append(txt) },
            onEnd = { t ->
                if (rows.size >= 600) return@parseXml
                when (t) {
                    "v", "t" -> inValue = false
                    "c" -> {
                        val rawVal = cellVal.toString()
                        val resolved = when (cellType) {
                            "s" -> rawVal.toIntOrNull()?.let { shared.getOrNull(it) } ?: rawVal
                            "b" -> if (rawVal == "1") "TRUE" else "FALSE"
                            else -> rawVal
                        }
                        if (cellColIdx < 40) currentRow.add(cellColIdx to resolved)
                        inCell = false
                    }
                    "row" -> {
                        val maxCol = (currentRow.maxOfOrNull { it.first } ?: -1).coerceAtMost(39)
                        val arr = MutableList(maxCol + 1) { "" }
                        currentRow.forEach { (col, v) -> if (col in arr.indices) arr[col] = v }
                        if (arr.any { it.isNotEmpty() }) rows.add(arr)
                    }
                }
            },
        )
        return rows
    }

    private data class OdfPage(val lines: List<String>, val images: List<String>)

    private fun parseOpenDocumentPages(xmlBytes: ByteArray): List<OdfPage> {
        val pages = mutableListOf<OdfPage>()
        var lines = mutableListOf<String>()
        var imgs = mutableListOf<String>()
        var hasExplicitPages = false
        var paraDepth = 0
        val paraBuf = StringBuilder()

        parseXml(
            xmlBytes,
            onStart = { t, attrs ->
                when (t) {
                    "page" -> {
                        hasExplicitPages = true
                        lines = mutableListOf()
                        imgs = mutableListOf()
                    }
                    "p", "h" -> {
                        if (paraDepth == 0) paraBuf.setLength(0)
                        paraDepth++
                    }
                    "s", "tab" -> if (paraDepth > 0) paraBuf.append(' ')
                    "image" -> attrLocal(attrs, "href")?.let { imgs.add(it.trimStart('/')) }
                }
            },
            onText = { txt -> if (paraDepth > 0) paraBuf.append(txt) },
            onEnd = { t ->
                when (t) {
                    "p", "h" -> {
                        if (paraDepth > 0) {
                            paraDepth--
                            if (paraDepth == 0) {
                                val txt = paraBuf.toString().trim()
                                if (txt.isNotEmpty()) lines.add(txt)
                            }
                        }
                    }
                    "page" -> pages.add(OdfPage(lines, imgs))
                }
            },
        )
        if (!hasExplicitPages && (lines.isNotEmpty() || imgs.isNotEmpty())) {
            pages.add(OdfPage(lines, imgs))
        }
        return pages
    }

    private fun parseOdsTables(xmlBytes: ByteArray): List<Pair<String, List<List<String>>>> {
        val tables = mutableListOf<Pair<String, List<List<String>>>>()
        var tableName = ""
        var rows = mutableListOf<List<String>>()
        var curRow = mutableListOf<String>()
        var inTable = false
        var inRow = false
        var inCell = false
        var paraDepth = 0
        val cellBuf = StringBuilder()
        parseXml(
            xmlBytes,
            onStart = { t, attrs ->
                when (t) {
                    "table" -> {
                        inTable = true
                        tableName = attrLocal(attrs, "name") ?: "Sheet ${tables.size + 1}"
                        rows = mutableListOf()
                    }
                    "table-row" -> if (inTable && rows.size < 500) {
                        inRow = true
                        curRow = mutableListOf()
                    }
                    "table-cell" -> if (inRow && curRow.size < 40) {
                        inCell = true
                        cellBuf.setLength(0)
                    }
                    "p" -> if (inCell) {
                        if (paraDepth == 0 && cellBuf.isNotEmpty()) cellBuf.append(' ')
                        paraDepth++
                    }
                    "s", "tab" -> if (paraDepth > 0) cellBuf.append(' ')
                }
            },
            onText = { txt -> if (inCell && paraDepth > 0) cellBuf.append(txt) },
            onEnd = { t ->
                when (t) {
                    "p" -> if (paraDepth > 0) paraDepth--
                    "table-cell" -> if (inCell) {
                        curRow.add(cellBuf.toString().trim())
                        inCell = false
                    }
                    "table-row" -> if (inRow) {
                        if (curRow.any { it.isNotEmpty() }) rows.add(curRow)
                        inRow = false
                    }
                    "table" -> if (inTable) {
                        tables.add(tableName to rows)
                        inTable = false
                    }
                }
            },
        )
        return tables
    }

    private fun parseRelationships(relsBytes: ByteArray, baseFolder: String): Map<String, String> {
        val map = LinkedHashMap<String, String>()
        parseXml(
            relsBytes,
            onStart = { tag, attrs ->
                if (tag == "Relationship") {
                    val id = attrLocal(attrs, "Id")
                    val target = attrLocal(attrs, "Target")
                    if (!id.isNullOrBlank() && !target.isNullOrBlank()) {
                        map[id] = resolveZipRel(baseFolder, target)
                    }
                }
            },
        )
        return map
    }

    private fun findOpfPath(containerXml: ByteArray): String? {
        var found: String? = null
        parseXml(
            containerXml,
            onStart = { tag, attrs ->
                if (found == null && tag == "rootfile") {
                    val fp = attrLocal(attrs, "full-path")
                    if (!fp.isNullOrBlank()) found = fp.trimStart('/')
                }
            },
        )
        return found
    }

    private fun parseOpfReadingOrder(opfBytes: ByteArray, opfDir: String): List<String> {
        val manifest = LinkedHashMap<String, String>()
        val spineIds = mutableListOf<String>()
        parseXml(
            opfBytes,
            onStart = { tag, attrs ->
                when (tag) {
                    "item" -> {
                        val id = attrLocal(attrs, "id")
                        val href = attrLocal(attrs, "href")
                        if (!id.isNullOrBlank() && !href.isNullOrBlank()) {
                            manifest[id] = resolveZipRel(opfDir, href.substringBefore('#'))
                        }
                    }
                    "itemref" -> attrLocal(attrs, "idref")?.let { spineIds.add(it) }
                }
            },
        )
        val ordered = spineIds.mapNotNull { manifest[it] }
        return if (ordered.isNotEmpty()) ordered else manifest.values.filter {
            it.endsWith(".xhtml", true) || it.endsWith(".html", true) || it.endsWith(".htm", true)
        }
    }

    // ---- Low-level helpers ----

    private fun extractAllTextRuns(xmlBytes: ByteArray, paraTag: String, textTag: String): List<String> {
        val list = mutableListOf<String>()
        val buf = StringBuilder()
        var inText = false
        parseXml(
            xmlBytes,
            onStart = { tag, _ ->
                when (tag) {
                    paraTag -> buf.setLength(0)
                    textTag -> inText = true
                }
            },
            onText = { txt -> if (inText) buf.append(txt) },
            onEnd = { tag ->
                if (tag == textTag) inText = false
                if (tag == paraTag) {
                    val s = buf.toString().trim()
                    if (s.isNotEmpty()) list.add(s)
                    buf.setLength(0)
                }
            },
        )
        return list
    }

    private fun extractPrintableTextBlocks(raw: ByteArray): List<String> {
        val blocks = LinkedHashSet<String>()
        // Scan UTF-16LE sequences first (common in binary .doc / .ppt / .xls)
        if (raw.size >= 8) {
            val sb = StringBuilder()
            var i = 0
            while (i + 1 < raw.size) {
                val c = ByteBuffer.wrap(raw, i, 2).order(ByteOrder.LITTLE_ENDIAN).short.toInt() and 0xFFFF
                if (c in 0x20..0x7E || c == 0x0A || c == 0x0D) {
                    sb.append(if (c == 0x0D) '\n' else c.toChar())
                } else {
                    flushCandidate(sb, blocks)
                }
                i += 2
            }
            flushCandidate(sb, blocks)
        }
        // Fallback ASCII scan if few UTF-16LE blocks found
        if (blocks.size < 4) {
            val sb = StringBuilder()
            for (b in raw) {
                val c = b.toInt() and 0xFF
                if (c in 0x20..0x7E || c == 0x0A) sb.append(c.toChar()) else flushCandidate(sb, blocks)
            }
            flushCandidate(sb, blocks)
        }
        return blocks.take(600)
    }

    private fun flushCandidate(sb: StringBuilder, out: MutableSet<String>) {
        if (sb.length >= 6) {
            val clean = sb.toString().trim()
            if (clean.length >= 6 && clean.any { it.isLetterOrDigit() } &&
                !clean.contains("Microsoft Word") &&
                !clean.contains("Root Entry") &&
                !clean.contains("SummaryInformation")
            ) {
                out.add(clean)
            }
        }
        sb.setLength(0)
    }

    private fun renderTableHtml(rows: List<List<String>>): String {
        if (rows.isEmpty()) return "<p class='muted' style='padding:20px;'>Sheet is empty.</p>"
        val colCount = rows.maxOf { it.size }.coerceAtLeast(1)
        val sb = StringBuilder("<table class='grid-tbl'>")
        rows.forEachIndexed { rIdx, row ->
            val tag = if (rIdx == 0) "th" else "td"
            sb.append("<tr>")
            for (c in 0 until colCount) {
                sb.append("<$tag>${esc(row.getOrElse(c) { "" })}</$tag>")
            }
            sb.append("</tr>")
        }
        sb.append("</table>")
        return sb.toString()
    }

    private fun parseCsvLine(line: String, sep: Char): List<String> {
        if (sep == '\t') return line.split('\t')
        val out = mutableListOf<String>()
        val sb = StringBuilder()
        var inQuotes = false
        var i = 0
        while (i < line.length) {
            val ch = line[i]
            if (ch == '"') {
                if (inQuotes && i + 1 < line.length && line[i + 1] == '"') {
                    sb.append('"')
                    i++
                } else {
                    inQuotes = !inQuotes
                }
            } else if (ch == sep && !inQuotes) {
                out.add(sb.toString())
                sb.setLength(0)
            } else {
                sb.append(ch)
            }
            i++
        }
        out.add(sb.toString())
        return out
    }

    private fun colIndexFromRef(ref: String): Int {
        if (ref.isEmpty()) return -1
        var col = 0
        var seen = false
        for (ch in ref) {
            if (ch in 'A'..'Z') {
                seen = true
                col = col * 26 + (ch - 'A' + 1)
            } else if (ch in 'a'..'z') {
                seen = true
                col = col * 26 + (ch - 'a' + 1)
            } else break
        }
        return if (seen) col - 1 else -1
    }

    private fun resolveZipRel(baseFolder: String, relativeTarget: String): String {
        val raw = if (relativeTarget.startsWith("/")) {
            relativeTarget.trimStart('/')
        } else if (baseFolder.isEmpty()) {
            relativeTarget
        } else {
            "$baseFolder/$relativeTarget"
        }
        val stack = ArrayDeque<String>()
        raw.split('/').forEach { seg ->
            when (seg) {
                "", "." -> Unit
                ".." -> if (stack.isNotEmpty()) stack.removeLast()
                else -> stack.addLast(seg)
            }
        }
        return stack.joinToString("/")
    }

    private fun readZipEntries(
        stream: InputStream,
        maxTotalBytes: Int,
        predicate: (String) -> Boolean,
    ): Map<String, ByteArray> {
        val map = LinkedHashMap<String, ByteArray>()
        var total = 0
        ZipInputStream(stream).use { zis ->
            var count = 0
            while (total < maxTotalBytes && count < MAX_ZIP_ENTRIES) {
                val ze = zis.nextEntry ?: break
                count++
                val norm = ze.name.replace('\\', '/').trimStart('/')
                if (!ze.isDirectory && predicate(norm)) {
                    val bytes = readBounded(zis, minOf(4 * 1024 * 1024, maxTotalBytes - total))
                    total += bytes.size
                    map[norm] = bytes
                }
            }
        }
        return map
    }

    private fun readBounded(stream: InputStream, maxBytes: Int): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        val buf = ByteArray(16 * 1024)
        var total = 0
        while (total < maxBytes) {
            val n = stream.read(buf, 0, minOf(buf.size, maxBytes - total))
            if (n <= 0) break
            out.write(buf, 0, n)
            total += n
        }
        return out.toByteArray()
    }

    private fun localTag(rawName: String?): String = rawName?.substringAfter(':') ?: ""

    private fun attrLocal(attrs: Attributes, localName: String): String? {
        for (i in 0 until attrs.length) {
            if (localTag(attrs.getQName(i).ifEmpty { attrs.getLocalName(i) }) == localName) {
                return attrs.getValue(i)
            }
        }
        return null
    }

    private fun extractTrailingNumber(name: String): Int =
        Regex("""(\d+)\.\w+$""").find(name)?.groupValues?.getOrNull(1)?.toIntOrNull() ?: 0

    private fun isRenderableImagePath(path: String): Boolean {
        val ext = path.substringAfterLast('.', "").lowercase(Locale.US)
        return ext in setOf("png", "jpg", "jpeg", "gif", "webp", "svg", "bmp")
    }

    private fun assetMime(path: String): String = when (path.substringAfterLast('.', "").lowercase(Locale.US)) {
        "png" -> "image/png"
        "jpg", "jpeg" -> "image/jpeg"
        "gif" -> "image/gif"
        "webp" -> "image/webp"
        "svg" -> "image/svg+xml"
        "bmp" -> "image/bmp"
        else -> "application/octet-stream"
    }

    private fun extractPlainTextFromHtml(html: String): String =
        html.replace(Regex("(?is)<style.*?</style>"), "")
            .replace(Regex("(?is)<script.*?</script>"), "")
            .replace(Regex("(?i)</?(p|div|h1|h2|h3|h4|h5|h6|li|br|tr)[^>]*>"), "\n\n")
            .replace(Regex("<[^>]+>"), " ")
            .replace("&nbsp;", " ")
            .replace("&amp;", "&")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace("&quot;", "\"")
            .replace("&#39;", "'")
            .replace(Regex("[ \\t]+"), " ")
            .replace(Regex("\\n{3,}"), "\n\n")
            .trim()

    private fun fmtBytes(b: Long): String {
        if (b <= 0L) return "0 B"
        val u = arrayOf("B", "KB", "MB", "GB")
        var v = b.toDouble()
        var idx = 0
        while (v >= 1024 && idx < u.lastIndex) {
            v /= 1024
            idx++
        }
        return if (idx == 0) "${v.toInt()} B" else String.format(Locale.US, "%.1f %s", v, u[idx])
    }

    private fun esc(s: String): String =
        s.replace("&", "&amp;")
            .replace("<", "&lt;")
            .replace(">", "&gt;")
            .replace("\"", "&quot;")
            .replace("'", "&#39;")

    private const val SHEET_SCRIPT_BODY = """
document.querySelectorAll('.stab[data-sheet-idx]').forEach(btn => {
  btn.addEventListener('click', () => {
    const idx = Number(btn.dataset.sheetIdx);
    document.querySelectorAll('.sheet-pane').forEach(p => p.classList.toggle('hidden', Number(p.dataset.sheet) !== idx));
    document.querySelectorAll('.stab').forEach(b => b.classList.toggle('active', b === btn));
  });
});
"""

    val SCRIPT_CSP_SOURCE: String by lazy {
        val digest = java.security.MessageDigest.getInstance("SHA-256")
            .digest(SHEET_SCRIPT_BODY.toByteArray(Charsets.UTF_8))
        "'sha256-${encodeBase64(digest)}'"
    }

    private fun encodeBase64(data: ByteArray): String {
        val alphabet = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/"
        val sb = StringBuilder(((data.size + 2) / 3) * 4)
        var i = 0
        while (i < data.size) {
            val b0 = data[i++].toInt() and 0xFF
            val hasB1 = i < data.size
            val b1 = if (hasB1) data[i++].toInt() and 0xFF else 0
            val hasB2 = i < data.size
            val b2 = if (hasB2) data[i++].toInt() and 0xFF else 0
            sb.append(alphabet[b0 ushr 2])
            sb.append(alphabet[((b0 and 0x03) shl 4) or (b1 ushr 4)])
            sb.append(if (hasB1) alphabet[((b1 and 0x0F) shl 2) or (b2 ushr 6)] else '=')
            sb.append(if (hasB2) alphabet[b2 and 0x3F] else '=')
        }
        return sb.toString()
    }

    private fun wrapDocShell(title: String, bodyHtml: String): String = """
<!DOCTYPE html>
<html lang="en">
<head>
<meta charset="UTF-8">
<meta name="viewport" content="width=device-width, initial-scale=1.0">
<title>${esc(title)}</title>
<style>
  * { box-sizing: border-box; margin: 0; padding: 0; }
  body {
    font-family: -apple-system, BlinkMacSystemFont, "Segoe UI", Roboto, Inter, sans-serif;
    background: #E9ECEF;
    color: #212529;
    padding: 20px 20px 44px;
    line-height: 1.55;
  }
  .deck-meta {
    max-width: 980px;
    margin: 0 auto 14px;
    font-size: 13px;
    font-weight: 600;
    color: #495057;
  }
  .slide-card, .paper {
    max-width: 980px;
    margin: 0 auto 16px;
    background: #FFFFFF;
    border: 1px solid #DEE2E6;
    border-radius: 14px;
    padding: 24px 28px;
    box-shadow: 0 4px 16px rgba(33,37,41,0.06);
  }
  .slide-badge {
    display: inline-block;
    font-size: 11px;
    font-weight: 700;
    text-transform: uppercase;
    letter-spacing: 0.05em;
    padding: 3px 9px;
    border-radius: 999px;
    background: #E9ECEF;
    color: #495057;
    margin-bottom: 12px;
  }
  .slide-title { font-size: 20px; font-weight: 700; margin-bottom: 10px; color: #212529; }
  .slide-line { font-size: 15px; margin-bottom: 8px; color: #343A40; white-space: pre-wrap; }
  .slide-notes {
    margin-top: 14px;
    padding-top: 12px;
    border-top: 1px solid #E9ECEF;
    font-size: 13px;
    color: #6C757D;
  }
  .media-row { display: flex; flex-wrap: wrap; gap: 12px; margin-top: 12px; }
  .slide-img, .doc-img {
    max-width: 100%;
    max-height: 460px;
    border-radius: 8px;
    border: 1px solid #DEE2E6;
    display: block;
    margin: 8px 0;
  }
  .paper h1 { font-size: 22px; margin: 14px 0 8px; }
  .paper h2 { font-size: 18px; margin: 12px 0 6px; }
  .paper h3 { font-size: 15px; margin: 10px 0 4px; }
  .paper p { margin-bottom: 10px; font-size: 14.5px; color: #212529; white-space: pre-wrap; }
  .muted { color: #6C757D; font-size: 14px; }
  .sheet-tabs {
    display: flex;
    flex-wrap: wrap;
    gap: 6px;
    margin-bottom: 12px;
  }
  .stab {
    padding: 7px 14px;
    border-radius: 8px;
    border: 1px solid #CED4DA;
    background: #F8F9FA;
    color: #495057;
    font-size: 13px;
    font-weight: 600;
    cursor: pointer;
  }
  .stab.active { background: #212529; color: #F8F9FA; border-color: #212529; }
  .sheet-pane {
    background: #FFFFFF;
    border: 1px solid #DEE2E6;
    border-radius: 12px;
    overflow: auto;
    max-height: calc(100vh - 90px);
  }
  .hidden { display: none; }
  .grid-tbl { width: 100%; border-collapse: collapse; font-size: 13px; }
  .grid-tbl th, .grid-tbl td {
    border: 1px solid #E9ECEF;
    padding: 8px 12px;
    text-align: left;
    vertical-align: top;
  }
  .grid-tbl th {
    background: #F8F9FA;
    font-weight: 700;
    position: sticky;
    top: 0;
  }
  .grid-tbl tr:nth-child(even) td { background: #FAFBFB; }
  .comic-col { max-width: 960px; margin: 0 auto; display: flex; flex-direction: column; gap: 12px; align-items: center; }
  .comic-img { max-width: 100%; border-radius: 8px; box-shadow: 0 4px 16px rgba(0,0,0,0.12); }
</style>
</head>
<body>
$bodyHtml
<script>$SHEET_SCRIPT_BODY</script>
</body>
</html>
""".trimIndent()
}
