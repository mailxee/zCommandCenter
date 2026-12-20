package com.example.xcommandcenter.domain

/**
 * The Schedule tab's vertical axis when some time is folded away: each minute of the day sits
 * [perMinute] units below the previous one, except that a folded stretch shrinks to its bar: a
 * folded gap of free time to a bar, the blank end of a long block to a slim strip (§2.99). Units
 * are whatever the caller measures in (dp on screen).
 */
class ScheduleAxis(folds: List<Fold>, private val perMinute: Float) {
    /** Minutes [start] to [end] shown as [bar] units. */
    data class Fold(val start: Int, val end: Int, val bar: Float)

    constructor(folded: List<Pair<Int, Int>>, perMinute: Float, bar: Float) : this(folded.map { Fold(it.first, it.second, bar) }, perMinute)

    private val folded = folds.sortedBy { it.start }

    /** Where [minute] sits; inside a folded stretch, that is the top of its bar. */
    fun y(minute: Int): Float {
        var y = minute * perMinute
        for (f in folded) {
            when {
                minute >= f.end -> y -= (f.end - f.start) * perMinute - f.bar
                minute > f.start -> return y(f.start)
                else -> break
            }
        }
        return y
    }

    val height: Float get() = y(DAY)

    /** The minute at [y], or null when [y] falls on a folded gap's bar. */
    fun minuteAt(y: Float): Int? {
        var top = 0f
        var minute = 0
        for (f in folded) {
            val spanEnd = top + (f.start - minute) * perMinute
            if (y < spanEnd) return (minute + ((y - top) / perMinute).toInt()).coerceIn(0, DAY - 1)
            if (y < spanEnd + f.bar) return null
            top = spanEnd + f.bar
            minute = f.end
        }
        return (minute + ((y - top) / perMinute).toInt()).coerceIn(0, DAY - 1)
    }

    /** True when [minute] is hidden inside a folded stretch (its edges stay visible). */
    fun hides(minute: Int): Boolean = folded.any { minute > it.start && minute < it.end }

    companion object {
        const val DAY = 24 * 60

        /** Free time this long or longer can be folded. */
        const val MIN_GAP = 120

        /** A block's blank end this long or longer folds (§2.99); less isn't worth a strip. */
        const val MIN_BLOCK_FOLD = 10

        /**
         * A block's place in the day and how much of it its text needs, from its start.
         * [open] is true when the user has opened it to its full length.
         */
        data class Busy(val start: Int, val end: Int, val text: Int, val open: Boolean)

        /**
         * The stretches of the blocks' blank ends to fold (§2.99): time inside some block that is
         * past that block's text, not within any block's text (blocks side by side share the day's
         * axis), and not in a block that is open; each at least [min] minutes.
         */
        fun blockFolds(blocks: List<Busy>, min: Int = MIN_BLOCK_FOLD): List<Pair<Int, Int>> {
            val tail = BooleanArray(DAY)
            val keep = BooleanArray(DAY)
            for (b in blocks) {
                val start = b.start.coerceIn(0, DAY)
                val end = b.end.coerceIn(start, DAY)
                val textEnd = (start + b.text).coerceIn(start, end)
                if (b.open) {
                    for (m in start until end) keep[m] = true
                } else {
                    for (m in start until textEnd) keep[m] = true
                    for (m in textEnd until end) tail[m] = true
                }
            }
            val result = mutableListOf<Pair<Int, Int>>()
            var m = 0
            while (m < DAY) {
                if (tail[m] && !keep[m]) {
                    val from = m
                    while (m < DAY && tail[m] && !keep[m]) m++
                    if (m - from >= min) result += from to m
                } else {
                    m++
                }
            }
            return result
        }

        /**
         * The stretches of the day with no block, at least [min] minutes long, before, between and
         * after the [busy] intervals (start, end in minutes of the day). None when nothing is busy.
         */
        fun gaps(busy: List<Pair<Int, Int>>, min: Int = MIN_GAP): List<Pair<Int, Int>> {
            if (busy.isEmpty()) return emptyList()
            val result = mutableListOf<Pair<Int, Int>>()
            var free = 0
            busy.sortedBy { it.first }.forEach { (start, end) ->
                if (start - free >= min) result += free to start
                free = maxOf(free, end)
            }
            if (DAY - free >= min) result += free to DAY
            return result
        }
    }
}

/** "2 h", "45 min", "1 h 15 min". */
fun durationText(minutes: Int): String = when {
    minutes < 60 -> "$minutes min"
    minutes % 60 == 0 -> "${minutes / 60} h"
    else -> "${minutes / 60} h ${minutes % 60} min"
}
