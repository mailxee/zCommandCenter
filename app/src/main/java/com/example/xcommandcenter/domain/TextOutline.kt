package com.example.xcommandcenter.domain

/**
 * The lists typed into a piece of text (§2.82): lines starting with a bullet ("-", "*", "•", "–",
 * "+"), a number ("1.", "2)", "1.2") or a letter ("a)", "b."), nested by how far they are indented
 * (or, unindented, by the parts of a number like "1.2"). A line indented under a point, right after
 * it, continues that point. Everything else is the text's [Result.rest].
 */
object TextOutline {
    /** One list line: its text without the bullet, its depth (0 at the left), and its parent's index in the list. */
    data class Point(val text: String, val depth: Int, val parent: Int?)

    data class Result(val points: List<Point>, val rest: String)

    // A number is a list number with a dot or bracket after it, or in parts ("1.2"): "2026 was good" isn't a point.
    private val marker = Regex("""^([ \t]*)([-*•–+●○■◦▪]|\d+(?:\.\d+)*[.)]|\d+(?:\.\d+)+|[a-z][.)])[ \t]+(?:\[[ xX]\][ \t]+)?(.*\S.*)$""")

    /** Whether [text] has any list line in it. */
    fun hasPoints(text: String): Boolean = text.lineSequence().any { marker.matches(it) }

    fun split(text: String): Result {
        val points = mutableListOf<Point>()
        val rest = mutableListOf<String>()
        // The open points, for depth and parents: (indent, half a step more per part of a number like "1.2"; index).
        val open = ArrayDeque<Pair<Double, Int>>()
        var lastIndent = -1
        for (line in text.lines()) {
            val m = marker.matchEntire(line)
            if (m != null) {
                val indent = width(m.groupValues[1])
                val bullet = m.groupValues[2]
                // "1.2." unindented sits one level under "1.".
                val numbered = if (indent == 0 && bullet.first().isDigit()) bullet.trimEnd('.', ')').count { it == '.' } else 0
                val key = indent + numbered * 0.5
                while (open.isNotEmpty() && open.last().first >= key) open.removeLast()
                points += Point(m.groupValues[3].trim(), open.size, open.lastOrNull()?.second)
                open.addLast(key to points.lastIndex)
                lastIndent = indent
                continue
            }
            // A line indented past its point's bullet, straight after it, continues it.
            if (lastIndent >= 0 && line.isNotBlank() && width(line.takeWhile { it == ' ' || it == '\t' }) > lastIndent) {
                val last = points.removeAt(points.lastIndex)
                points += last.copy(text = last.text + " " + line.trim())
                continue
            }
            lastIndent = -1
            // A blank line between points keeps them one list; other text ends it.
            if (line.isNotBlank()) open.clear()
            rest += line
        }
        return Result(points, rest.joinToString("\n").replace(Regex("""\n{3,}"""), "\n\n").trim())
    }

    private fun width(indent: String): Int = indent.sumOf { if (it == '\t') 4 else 1 }
}
