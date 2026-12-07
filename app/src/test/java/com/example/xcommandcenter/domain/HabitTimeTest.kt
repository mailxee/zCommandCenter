package com.example.xcommandcenter.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate

class HabitTimeTest {
    @Test
    fun timesReadInHoursAndMinutes() {
        assertEquals("45 min", HabitTime.format(45))
        assertEquals("1 h", HabitTime.format(60))
        assertEquals("1 h 20 min", HabitTime.format(80))
        assertEquals("1h20", HabitTime.short(80))
        assertEquals("30", HabitTime.short(30))
    }

    @Test
    fun weekMonthAverageAndTarget() {
        val today = LocalDate.of(2026, 12, 9) // a Wednesday
        val minutes = mapOf(
            LocalDate.of(2026, 12, 7) to 30, // Monday: this week
            LocalDate.of(2026, 12, 9) to 20,
            LocalDate.of(2026, 12, 2) to 40, // last week, this month
            LocalDate.of(2026, 11, 30) to 10, // last month
        )
        val s = HabitTime.stats(minutes, target = 30, today = today)
        assertEquals(50, s.week)
        assertEquals(90, s.month)
        assertEquals(4, s.sessions)
        assertEquals(25, s.average)
        assertEquals(2, s.onTarget)
        assertNull(HabitTime.stats(emptyMap(), null, today).average)
    }
}
