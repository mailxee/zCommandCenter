package com.example.xcommandcenter.domain

import com.example.xcommandcenter.domain.Spaced.Rating
import org.junit.Assert.assertEquals
import org.junit.Test

/** The Revise tab's spaced repetition (§2.86). */
class SpacedTest {
    private fun days(n: Spaced.Next) = n.dueInMinutes / (24 * 60)

    @Test
    fun aNewIdeaComesBackSoonOrLaterByRating() {
        val new = Spaced.State()
        assertEquals(Spaced.AGAIN_MINUTES, Spaced.rate(new, Rating.AGAIN).dueInMinutes)
        assertEquals(1, days(Spaced.rate(new, Rating.HARD)))
        assertEquals(1, days(Spaced.rate(new, Rating.GOOD)))
        assertEquals(4, days(Spaced.rate(new, Rating.EASY)))
    }

    @Test
    fun gapsGrowWithEaseAndForgettingStartsOver() {
        val second = Spaced.rate(Spaced.State(), Rating.GOOD).state
        assertEquals(3, days(Spaced.rate(second, Rating.GOOD)))
        val third = Spaced.State(intervalDays = 3, reps = 2)
        assertEquals(8, days(Spaced.rate(third, Rating.GOOD)))
        assertEquals(4, days(Spaced.rate(third, Rating.HARD)))
        assertEquals(10, days(Spaced.rate(third, Rating.EASY)))
        val forgot = Spaced.rate(third, Rating.AGAIN).state
        assertEquals(0, forgot.reps)
        assertEquals(1, forgot.lapses)
        assertEquals(2.3, forgot.ease, 1e-9)
        assertEquals(1.3, Spaced.rate(Spaced.State(ease = 1.35), Rating.AGAIN).state.ease, 1e-9)
    }

    @Test
    fun gapsReadShort() {
        assertEquals("10 min", Spaced.gap(10))
        assertEquals("3 d", Spaced.gap(3 * 24 * 60))
        assertEquals("2 mo", Spaced.gap(60L * 24 * 60))
        assertEquals("1.5 y", Spaced.gap(548L * 24 * 60))
        assertEquals(mapOf(Rating.AGAIN to "10 min", Rating.HARD to "1 d", Rating.GOOD to "1 d", Rating.EASY to "4 d"), Spaced.preview(Spaced.State()))
    }
}
