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

    fun read(mime: String, input: InputStream, now: Long = System.currentTimeMillis()): WordOutline.Result = when (mime) {
        HTML -> WordOutline.outline(html(input.readBytes().toString(Charsets.UTF_8)), null, now)
        ZIP -> WordOutline.outline(html(zippedPage(input)), null, now)
        TEXT -> WordOutline.outline(text(input.readBytes().toString(Charsets.UTF_8)), null, now)
        else -> error("Can't read $mime")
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
    internal fun text(text: String): List<Para> {
        val clean = text.removePrefix("﻿").replace("\r\n", "\n").replace('\r', '\n')
        val points = TextOutline.split(clean).points
        var next = 0
        val paras = mutableListOf<Para>()
        for (line in clean.lines()) {
            if (line.isBlank()) continue
            if (next < points.size && TextOutline.hasPoints(line)) {
                val p = points[next++]
                paras += Para(listOf(p.text to false), heading = null, list = p.depth, title = false)
            } else {
                paras += Para(listOf(line.trim() to false), heading = null, list = null, title = false)
            }
        }
        return paras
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
