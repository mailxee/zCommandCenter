package com.example.xcommandcenter.ui.home

import com.example.xcommandcenter.data.entity.TaskEntity
import com.example.xcommandcenter.domain.Priority
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate

/** Each automatic sort orders by its own field, then newest added first (§2.94). */
class TaskSortTest {
    private val old = TaskEntity(id = 1, title = "Buy milk", createdAt = 1_000, priority = Priority.HIGH, dueDate = LocalDate.of(2026, 12, 20))
    private val mid = TaskEntity(id = 2, title = "call bank", createdAt = 2_000, updatedAt = 9_000)
    private val new = TaskEntity(id = 3, title = "Answer email", createdAt = 3_000, dueDate = LocalDate.of(2026, 12, 20), sortOrder = -1)
    private val all = listOf(old, mid, new)

    private fun ids(sort: TaskSort) = all.sortedWith(sort.comparator()).map { it.id }

    @Test
    fun eachSortUsesItsField() {
        assertEquals(listOf(3L, 2L, 1L), ids(TaskSort.ADDED))
        assertEquals(listOf(2L, 3L, 1L), ids(TaskSort.CHANGED))
        assertEquals(listOf(3L, 1L, 2L), ids(TaskSort.TITLE))
        assertEquals(listOf(1L, 3L, 2L), ids(TaskSort.DUE_DATE))
        assertEquals(listOf(3L, 1L, 2L), ids(TaskSort.CUSTOM))
    }

    @Test
    fun tiesGoNewestAddedFirst() {
        val a = TaskEntity(id = 1, title = "A", createdAt = 1_000)
        val b = TaskEntity(id = 2, title = "B", createdAt = 2_000)
        assertEquals(listOf(2L, 1L), listOf(a, b).sortedWith(TaskSort.PRIORITY.comparator()).map { it.id })
        assertEquals(listOf(2L, 1L), listOf(a, b).sortedWith(TaskSort.DUE_DATE.comparator()).map { it.id })
    }
}
