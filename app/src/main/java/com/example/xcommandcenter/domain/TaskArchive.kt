package com.example.xcommandcenter.domain

import com.example.xcommandcenter.data.entity.TaskEntity
import java.time.LocalDate

/**
 * Archiving tasks no one has touched for a while (§2.92): they get the [TAG] tag, which the Tasks
 * tab can start switched off. Nothing is deleted.
 */
object TaskArchive {
    const val TAG = "Archived"
    const val DEFAULT_DAYS = 30

    /** The lengths offered in Settings. */
    val CHOICES = listOf(7, 14, 30, 60, 90, 180, 365)

    private const val DAY = 24L * 60 * 60 * 1000

    /** When [task] was last changed: edited, ticked, its checklist or its date; before version 19, made or ticked. */
    fun lastChanged(task: TaskEntity): Long = task.updatedAt ?: maxOf(task.createdAt, task.completedAt ?: 0L)

    /**
     * The tasks to archive: open, not repeating, not due later than [today], not archived
     * already, and not changed for more than [days] days before [now].
     */
    fun candidates(tasks: List<TaskEntity>, archived: Set<Long>, days: Int, now: Long, today: LocalDate): List<TaskEntity> =
        tasks.filter { t ->
            !t.completed && t.recurrenceType == null && t.id !in archived &&
                (t.dueDate == null || !t.dueDate.isAfter(today)) &&
                lastChanged(t) < now - days * DAY
        }
}
