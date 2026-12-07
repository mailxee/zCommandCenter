package com.example.xcommandcenter.ui.common

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.xcommandcenter.XCommandCenterApp
import com.example.xcommandcenter.data.entity.HabitEntity
import com.example.xcommandcenter.domain.HabitCategory
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDate

/** A habit that records time asks before it is marked; others are marked at once (§2.90). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class HabitMarkerTest {
    private val repo = (ApplicationProvider.getApplicationContext<Context>() as XCommandCenterApp).container.habitRepository
    private val marker = HabitMarker(repo, CoroutineScope(Dispatchers.Unconfined))
    private val today = LocalDate.now()

    private fun habit(record: Boolean, category: HabitCategory = HabitCategory.POSITIVE) = runBlocking {
        val h = HabitEntity(name = "Practise", category = category, recordTime = record, targetMinutes = 30, startDate = today.minusDays(5))
        h.copy(id = repo.save(h))
    }

    private fun settle(check: suspend () -> Boolean) {
        repeat(300) { if (runBlocking { check() }) return; Thread.sleep(10) }
        assertTrue(runBlocking { check() })
    }

    private fun minutes(id: Long) = runBlocking { repo.observeMinutes(id).first() }

    @Test
    fun askingThenSavingMarksWithTheTime() {
        val h = habit(record = true)
        marker.toggle(h, today, marked = false)
        assertNotNull(marker.ask)
        assertTrue(runBlocking { repo.markDates(h.id) }.isEmpty())
        marker.answer(25)
        settle { minutes(h.id) == mapOf(today to 25) }
        // Changing it later, then clearing it, keeps the day done.
        marker.edit(h, today, 25)
        marker.answer(40)
        settle { minutes(h.id) == mapOf(today to 40) }
        marker.edit(h, today, 40)
        marker.answer(null)
        settle { minutes(h.id).isEmpty() }
        assertEquals(setOf(today), runBlocking { repo.markDates(h.id) })
    }

    @Test
    fun skipMarksWithoutATimeAndCancelMarksNothing() {
        val h = habit(record = true)
        marker.toggle(h, today, marked = false)
        marker.cancel()
        assertTrue(runBlocking { repo.markDates(h.id) }.isEmpty())
        marker.toggle(h, today, marked = false)
        marker.answer(null)
        settle { repo.markDates(h.id) == setOf(today) }
        assertTrue(minutes(h.id).isEmpty())
    }

    @Test
    fun othersAreMarkedAtOnce() {
        for (h in listOf(habit(record = false), habit(record = true, category = HabitCategory.NEGATIVE))) {
            marker.toggle(h, today, marked = false)
            assertNull(marker.ask)
            settle { repo.markDates(h.id) == setOf(today) }
        }
    }
}
