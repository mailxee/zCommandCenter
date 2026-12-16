package com.example.xcommandcenter.data.backup

import com.example.xcommandcenter.data.backup.WordOutline.Para
import com.example.xcommandcenter.domain.TextOutline
import java.io.InputStream
import java.util.zip.ZipInputStream

/**
 * Reads the other forms Google Drive may export a Google Doc as, when it won't give a Word
 * document (§2.96): a web page (plain, or zipped with its pictures) or plain text. Each is turned
 * into the same paragraphs a Word document gives, so the outline is read the same way.
 */
object GoogleDocExport {
    const val HTML = "text/html"
    const val ZIP = "application/zip"
    const val TEXT = "text/plain"
    const val PDF = "application/pdf"

    /** Whether this phone can read a PDF's text: Android's own PDF reader can from Android 15. */
    val readsPdf: Boolean get() = android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.VANILLA_ICE_CREAM

    fun read(mime: String, input: InputStream, now: Long = System.currentTimeMillis()): WordOutline.Result = when (mime) {
        HTML -> WordOutline.outline(html(input.readBytes().toString(Charsets.UTF_8)), null, now)
        ZIP -> WordOutline.outline(html(zippedPage(input)), null, now)
        TEXT -> WordOutline.outline(text(input.readBytes().toString(Charsets.UTF_8)), null, now)
        PDF -> {
            val lines = pdfLines(input)
            try {
                WordOutline.outline(pdf(lines), null, now)
            } catch (e: ImportException) {
                // Say what the PDF's text looked like, to see why no points were found in it.
                val start = lines.filter { it.text.isNotBlank() }.take(4).joinToString(" / ") { it.text.trim().take(40) }
                throw ImportException(
                    "${e.message} The PDF Drive gave starts: «$start». Sharing the doc as Word from the Google Docs app keeps its lists.",
                )
            }
        }
        else -> error("Can't read $mime")
    }

    /**
     * The lines of a PDF with where each starts and how tall it is, from Android's PDF reader. A
     * page's text may come with a box per line; if not, each line is found on the page by search.
     */
    private fun pdfLines(input: InputStream): List<PdfLine> {
        check(readsPdf) { "Reading a PDF needs Android 15 or later" }
        val file = java.io.File.createTempFile("gdoc", ".pdf")
        try {
            file.outputStream().use { input.copyTo(it) }
            return android.os.ParcelFileDescriptor.open(file, android.os.ParcelFileDescriptor.MODE_READ_ONLY).use { fd ->
                readPdf(fd)
            }
        } finally {
            file.delete()
        }
    }

    @androidx.annotation.RequiresApi(android.os.Build.VERSION_CODES.VANILLA_ICE_CREAM)
    private fun readPdf(fd: android.os.ParcelFileDescriptor): List<PdfLine> {
        val out = mutableListOf<PdfLine>()
        android.graphics.pdf.PdfRenderer(fd).use { renderer ->
            for (i in 0 until renderer.pageCount) {
                renderer.openPage(i).use { page ->
                    for (content in page.textContents) {
                        val lines = content.text.split(Regex("\r\n|\n|\r"))
                        val boxes = content.bounds
                        if (boxes.size == lines.size) {
                            lines.forEachIndexed { n, l -> out += PdfLine(l, boxes[n].left, kotlin.math.abs(boxes[n].height())) }
                            continue
                        }
                        var offset = 0
                        var lastLeft = 0f
                        for (l in lines) {
                            val at = content.text.indexOf(l, offset).coerceAtLeast(offset)
                            offset = at + l.length
                            if (l.isBlank()) {
                                out += PdfLine(l, lastLeft, 0f)
                                continue
                            }
                            val match = runCatching { page.searchText(l.trim().take(40)) }.getOrNull().orEmpty()
                                .filter { it.bounds.isNotEmpty() }
                                .minByOrNull { kotlin.math.abs(it.textStartIndex - at) }
                            val box = match?.bounds?.first()
                            if (box != null) lastLeft = box.left
                            out += PdfLine(l, box?.left ?: lastLeft, box?.let { kotlin.math.abs(it.height()) } ?: 0f)
                        }
                    }
                }
                out += PdfLine("", 0f, 0f) // a page break ends a paragraph
            }
        }
        return out
    }

    private fun zippedPage(input: InputStream): String {
        ZipInputStream(input).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: break
                if (entry.name.endsWith(".html", ignoreCase = true) || entry.name.endsWith(".htm", ignoreCase = true)) {
                    return zip.readBytes().toString(Charsets.UTF_8)
                }
            }
        }
        error("No web page in the zip")
    }

    /**
     * A plain-text export: list lines (Google writes "*", "●", "○" or "■" bullets, indented by
     * level) are points, other lines plain paragraphs. A text export has no headings or bold.
     */
    internal fun text(text: String): List<Para> =
        paras(text.removePrefix("\uFEFF").replace("\r\n", "\n").replace('\r', '\n').lines().map { Line(it) }, joinWrapped = false)

    /** A line of text, its indentation written as spaces, and the heading level its size gives, if any. */
    internal data class Line(val text: String, val heading: Int? = null, val title: Boolean = false)

    // Bullets as PDFs and other exports may write them, made the plain one TextOutline reads.
    private val glyph = Regex("""^([ \t]*)[●○■◦▪\u2022\u25AA\u25CF\u25CB\u25A0\uF0B7\uF0A7\uF06E\uF0FC][ \t]*""")

    /**
     * Lines into paragraphs: list lines are points, nested by indentation, a line indented past a
     * point's bullet straight after it continues the point, and other lines are plain paragraphs
     * (with [joinWrapped], as in a PDF, consecutive plain lines are one paragraph wrapped).
     */
    private fun paras(raw: List<Line>, joinWrapped: Boolean): List<Para> {
        val lines = raw.map { it.copy(text = glyph.replace(it.text) { m -> m.groupValues[1] + "• " }) }
        val points = TextOutline.split(lines.joinToString("\n") { it.text }).points
        var next = 0
        var pointIndent = -1
        val paras = mutableListOf<Para>()
        for (line in lines) {
            val text = line.text
            if (text.isBlank()) {
                pointIndent = -1
                paras += Para(emptyList(), null, null, false) // a break between plain paragraphs
                continue
            }
            val indent = text.takeWhile { it == ' ' || it == '\t' }.sumOf { if (it == '\t') 4 else 1 }
            val isPoint = next < points.size && TextOutline.hasPoints(text)
            if (isPoint && (line.heading != null || line.title)) next++ // a numbered heading: still a heading
            if (line.heading == null && !line.title && isPoint) {
                val p = points[next++]
                paras += Para(listOf(p.text to false), heading = null, list = p.depth, title = false)
                pointIndent = indent
                continue
            }
            // Already part of the point above (TextOutline joined it on).
            if (pointIndent >= 0 && indent > pointIndent && line.heading == null) continue
            pointIndent = -1
            val last = paras.lastOrNull()
            if (joinWrapped && line.heading == null && !line.title && last != null && last.runs.isNotEmpty() &&
                last.heading == null && last.list == null && !last.title
            ) {
                paras[paras.lastIndex] = last.copy(runs = listOf(last.text + " " + text.trim() to false))
            } else {
                paras += Para(listOf(text.trim() to false), heading = line.heading, list = null, title = line.title)
            }
        }
        return paras.filter { it.runs.isNotEmpty() }
    }

    /** A line of a PDF page: its text, how far from the left it starts and how tall it is, in points. */
    data class PdfLine(val text: String, val left: Float, val height: Float)

    /**
     * A PDF's lines into paragraphs. Indentation comes from where each line starts; a line taller
     * than most is a heading, the tallest sizes the higher levels, and a first line taller than all
     * the rest, alone in its size, is the title. Bold is lost in a PDF.
     */
    internal fun pdf(lines: List<PdfLine>): List<Para> {
        val shown = lines.filter { it.text.isNotBlank() }
        if (shown.isEmpty()) return emptyList()
        val margin = shown.minOf { it.left }
        val body = shown.map { it.height }.filter { it > 0 }.sorted().let { if (it.isEmpty()) 0f else it[it.size / 2] }
        // Sizes clearly above the body's, biggest first, each a heading level.
        val sizes = mutableListOf<Float>()
        if (body > 0) {
            shown.map { it.height }.filter { it > body * 1.15f }.sortedDescending().forEach { h ->
                if (sizes.none { kotlin.math.abs(it - h) < body * 0.1f }) sizes += h
            }
        }
        fun level(h: Float) = sizes.indexOfFirst { kotlin.math.abs(it - h) < body * 0.1f }.takeIf { it >= 0 && body > 0 && h > body * 1.15f }
        val first = shown.first()
        val titleLevel = level(first.height)?.takeIf { it == 0 && shown.count { l -> level(l.height) == 0 } == 1 }
        val out = shown.map { l ->
            val spaces = " ".repeat(((l.left - margin) / 6f).toInt().coerceIn(0, 60))
            if (l === first && titleLevel != null) {
                Line(spaces + l.text.trim(), title = true)
            } else {
                // With a title on its own size, the sizes below it are the heading levels.
                Line(spaces + l.text.trim(), heading = level(l.height)?.let { if (titleLevel != null) it - 1 else it })
            }
        }
        return paras(out, joinWrapped = true)
    }

    private val token = Regex("""<!--.*?-->|<[^>]*>|[^<]+""", RegexOption.DOT_MATCHES_ALL)
    private val tagName = Regex("""^</?\s*([a-zA-Z0-9]+)""")
    private val classAttr = Regex("""class\s*=\s*["']([^"']*)["']""", RegexOption.IGNORE_CASE)
    private val styleAttr = Regex("""style\s*=\s*["']([^"']*)["']""", RegexOption.IGNORE_CASE)
    private val cssRule = Regex("""([^{}]+)\{([^}]*)}""")
    private val boldCss = Regex("""font-weight\s*:\s*(bold|[6-9]00)""", RegexOption.IGNORE_CASE)
    private val listLevel = Regex("""lst-kix_\w+-(\d+)""")

    /**
     * A web-page export. Google writes each list level as its own flat list with a class ending in
     * the level ("lst-kix_abc-1"), and bold as a class set to font-weight 700; other pages nest
     * their lists and use <b> or <strong>. Both are read.
     */
    internal fun html(page: String): List<Para> {
        val boldClasses = HashSet<String>()
        Regex("""<style[^>]*>(.*?)</style>""", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE)).findAll(page).forEach { style ->
            cssRule.findAll(style.groupValues[1]).filter { boldCss.containsMatchIn(it.groupValues[2]) }.forEach { rule ->
                Regex("""\.([\w-]+)""").findAll(rule.groupValues[1]).forEach { boldClasses += it.groupValues[1] }
            }
        }
        val body = Regex("""<body[^>]*>(.*)</body>""", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE)).find(page)?.groupValues?.get(1) ?: page

        val paras = mutableListOf<Para>()
        val lists = ArrayDeque<Int?>() // the open lists, with the level their class gives
        val inline = ArrayDeque<Pair<String, Boolean>>() // open inline tags and whether they make text bold
        var runs: MutableList<Pair<String, Boolean>>? = null
        var heading: Int? = null
        var list: Int? = null
        var title = false
        var skip = 0 // inside <script>, <style> or <head>

        fun flush() {
            runs?.let { if (it.any { r -> r.first.isNotBlank() }) paras += Para(it.toList(), heading, list, title) }
            runs = null
            heading = null
            list = null
            title = false
        }
        fun start(heading0: Int?, list0: Int?, title0: Boolean) {
            flush()
            runs = mutableListOf()
            heading = heading0
            list = list0
            title = title0
        }
        fun bold(tag: String): Boolean {
            val name = tagName.find(tag)?.groupValues?.get(1)?.lowercase()
            if (name == "b" || name == "strong") return true
            if (styleAttr.find(tag)?.groupValues?.get(1)?.let { boldCss.containsMatchIn(it) } == true) return true
            return classAttr.find(tag)?.groupValues?.get(1)?.split(Regex("\\s+"))?.any { it in boldClasses } == true
        }

        for (m in token.findAll(body)) {
            val t = m.value
            if (t.startsWith("<!--")) continue
            if (!t.startsWith("<")) {
                if (skip > 0) continue
                val text = decode(t).replace(Regex("\\s+"), " ")
                if (text.isEmpty()) continue
                val isBold = inline.any { it.second }
                if (runs == null) start(null, null, false)
                runs?.add(text to isBold)
                continue
            }
            val name = tagName.find(t)?.groupValues?.get(1)?.lowercase() ?: continue
            val closing = t.startsWith("</")
            if (name == "script" || name == "style" || name == "head") {
                if (closing) skip = maxOf(0, skip - 1) else if (!t.endsWith("/>")) skip++
                continue
            }
            if (skip > 0) continue
            when (name) {
                "ul", "ol" -> if (closing) {
                    flush()
                    lists.removeLastOrNull()
                } else {
                    flush()
                    lists.addLast(classAttr.find(t)?.groupValues?.get(1)?.let { listLevel.find(it) }?.groupValues?.get(1)?.toInt())
                }
                "li" -> if (closing) flush() else start(null, lists.lastOrNull() ?: (lists.size - 1).coerceAtLeast(0), false)
                "h1", "h2", "h3", "h4", "h5", "h6" -> if (closing) flush() else start(name[1].digitToInt() - 1, null, false)
                // A paragraph inside a list item stays part of it.
                "p", "div" -> if (closing) {
                    if (list == null) flush()
                } else if (list == null) {
                    start(null, null, classAttr.find(t)?.groupValues?.get(1)?.split(Regex("\\s+"))?.contains("title") == true)
                }
                "br" -> runs?.add(" " to false)
                "span", "b", "strong", "a", "i", "em", "u", "sup", "sub", "font" -> if (closing) {
                    val i = inline.indexOfLast { it.first == name }
                    if (i >= 0) repeat(inline.size - i) { inline.removeLast() }
                } else if (!t.endsWith("/>")) {
                    inline.addLast(name to bold(t))
                }
            }
        }
        flush()
        return paras
    }

    private fun decode(s: String): String = Regex("""&(#x[0-9a-fA-F]+|#\d+|[a-zA-Z]+);""").replace(s) {
        val e = it.groupValues[1]
        when {
            e.startsWith("#x") -> e.drop(2).toIntOrNull(16)?.let { c -> String(Character.toChars(c)) } ?: it.value
            e.startsWith("#") -> e.drop(1).toIntOrNull()?.let { c -> String(Character.toChars(c)) } ?: it.value
            else -> when (e.lowercase()) {
                "amp" -> "&"; "lt" -> "<"; "gt" -> ">"; "quot" -> "\""; "apos" -> "'"; "nbsp" -> " "
                "rsquo" -> "’"; "lsquo" -> "‘"; "rdquo" -> "”"; "ldquo" -> "“"; "ndash" -> "–"; "mdash" -> "—"; "hellip" -> "…"
                else -> it.value
            }
        }
    }
}
