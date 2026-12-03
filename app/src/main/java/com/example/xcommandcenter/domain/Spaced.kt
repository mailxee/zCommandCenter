package com.example.xcommandcenter.domain

import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Spaced repetition for the Revise tab (§2.86), after the SM-2 method as Anki uses it: each idea
 * has an ease (how fast its gaps grow, 2.5 to start) and a gap in days. Rating it sets the next gap.
 */
object Spaced {
    enum class Rating(val label: String) { AGAIN("Again"), HARD("Hard"), GOOD("Good"), EASY("Easy") }

    /** Where an idea stands: its gap in days, ease, reviews in a row remembered, and times forgotten. */
    data class State(val intervalDays: Int = 0, val ease: Double = START_EASE, val reps: Int = 0, val lapses: Int = 0)

    /** What a rating leads to: the new state, and when it is due again, as minutes from now. */
    data class Next(val state: State, val dueInMinutes: Long)

    const val START_EASE = 2.5
    private const val MIN_EASE = 1.3

    /** Forgotten ideas come back this soon, later in the same review. */
    const val AGAIN_MINUTES = 10L

    fun rate(s: State, rating: Rating): Next {
        val good = when (s.reps) {
            0 -> 1
            1 -> 3
            else -> max(s.intervalDays + 1, (s.intervalDays * s.ease).roundToInt())
        }
        return when (rating) {
            Rating.AGAIN -> Next(State(0, max(MIN_EASE, s.ease - 0.2), 0, s.lapses + 1), AGAIN_MINUTES)
            Rating.HARD -> {
                val days = if (s.reps == 0) 1 else max(s.intervalDays + 1, (s.intervalDays * 1.2).roundToInt()).coerceAtMost(good)
                Next(State(days, max(MIN_EASE, s.ease - 0.15), s.reps + 1, s.lapses), days * DAY)
            }
            Rating.GOOD -> Next(State(good, s.ease, s.reps + 1, s.lapses), good * DAY)
            Rating.EASY -> {
                val days = if (s.reps == 0) 4 else max(good + 1, (good * 1.3).roundToInt())
                Next(State(days, s.ease + 0.15, s.reps + 1, s.lapses), days * DAY)
            }
        }
    }

    /** What each button would set, for the labels under them: "10 min", "1 d", "3 d", "2 mo". */
    fun preview(s: State): Map<Rating, String> = Rating.entries.associateWith { gap(rate(s, it).dueInMinutes) }

    fun gap(minutes: Long): String {
        val days = minutes / DAY
        return when {
            minutes < 60 -> "$minutes min"
            days < 1 -> "${minutes / 60} h"
            days < 31 -> "$days d"
            days < 365 -> "${(days / 30.0).roundToInt()} mo"
            else -> String.format(java.util.Locale.ROOT, "%.1f y", days / 365.0)
        }
    }

    private const val DAY = 24L * 60
}
