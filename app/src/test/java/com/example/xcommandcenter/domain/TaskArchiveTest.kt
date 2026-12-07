package com.example.xcommandcenter.domain

import com.example.xcommandcenter.data.entity.TaskEntity
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate

class TaskArchiveTest {
    private val day = 24L * 60 * 60 * 1000
    private val now = 1_000 * day
    private val today = LocalDate.of(2026, 12, 7)
    private fun task(id: Long, changedDaysAgo: Int, f: (TaskEntity) -> TaskEntity = { it }) =
        f(TaskEntity(id = id, title = "T$id", createdAt = now - changedDaysAgo * day))

    @Test
    fun onlyOpenOneOffTasksUntouchedForLongerAreArchived() {
        val tasks = listOf(
            task(1, 40),
            task(2, 10),
            task(3, 40) { it.copy(completed = true, completedAt = it.createdAt) },
            task(4, 40) { it.copy(recurrenceType = RecurrenceType.DAILY, dueDate = today) },
            task(5, 40) { it.copy(dueDate = today.plusDays(3)) },
            task(6, 40) { it.copy(dueDate = today.minusDays(3)) },
            task(7, 40) { it.copy(updatedAt = now - 2 * day) },
            task(8, 40),
        )
        assertEquals(listOf(1L, 6L), TaskArchive.candidates(tasks, archived = setOf(8L), days = 30, now = now, today = today).map { it.id })
        assertEquals(listOf(1L, 2L, 6L, 8L), TaskArchive.candidates(tasks, emptySet(), days = 7, now = now, today = today).map { it.id })
    }

    @Test
    fun lastChangedFallsBackToMadeOrTicked() {
        assertEquals(5L, TaskArchive.lastChanged(TaskEntity(title = "a", createdAt = 5)))
        assertEquals(9L, TaskArchive.lastChanged(TaskEntity(title = "a", createdAt = 5, completedAt = 9)))
        assertEquals(7L, TaskArchive.lastChanged(TaskEntity(title = "a", createdAt = 5, completedAt = 9, updatedAt = 7)))
    }
}
