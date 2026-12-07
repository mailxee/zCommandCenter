package com.example.xcommandcenter.domain

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.temporal.TemporalAdjusters

/** Time taken on a habit (§2.90): how it reads, and the totals on the habit's page. */
object HabitTime {
    /** The quick choices when asking. */
    val quick = listOf(5, 10, 15, 30, 45, 60)

    /** "45 min", "1 h", "1 h 20 min". */
    fun format(minutes: Int): String {
        val h = minutes / 60
        val m = minutes % 60
        return when {
            h == 0 -> "$m min"
            m == 0 -> "$h h"
            else -> "$h h $m min"
        }
    }

    /** A short form for a calendar day: "45", "1h", "1h20". */
    fun short(minutes: Int): String {
        val h = minutes / 60
        val m = minutes % 60
        return when {
            h == 0 -> "$m"
            m == 0 -> "${h}h"
            else -> "${h}h$m"
        }
    }

    data class Stats(
        val week: Int,
        val month: Int,
        /** Sessions with a time recorded, ever. */
        val sessions: Int,
        /** Average minutes per recorded session; null with none. */
        val average: Int?,
        /** Sessions that reached the target; null without a target. */
        val onTarget: Int?,
    )

    /** Totals for the week (Monday to Sunday) and month holding [today], from each day's minutes. */
    fun stats(minutes: Map<LocalDate, Int>, target: Int?, today: LocalDate): Stats {
        val monday = today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
        val sum = { from: LocalDate -> minutes.filterKeys { !it.isBefore(from) && !it.isAfter(today) }.values.sum() }
        return Stats(
            week = sum(monday),
            month = sum(today.withDayOfMonth(1)),
            sessions = minutes.size,
            average = if (minutes.isEmpty()) null else (minutes.values.sum().toDouble() / minutes.size).let { Math.round(it).toInt() },
            onTarget = target?.let { t -> minutes.values.count { it >= t } },
        )
    }
}
