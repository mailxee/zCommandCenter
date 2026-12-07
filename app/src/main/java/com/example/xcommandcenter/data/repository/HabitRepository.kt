package com.example.xcommandcenter.data.repository

import com.example.xcommandcenter.data.bin.keeping
import com.example.xcommandcenter.data.bin.RecycleBin
import com.example.xcommandcenter.data.dao.HabitDao
import com.example.xcommandcenter.data.entity.HabitEntity
import com.example.xcommandcenter.domain.ItemRef
import com.example.xcommandcenter.domain.ItemType
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.time.LocalDate

/** Owns habits and their marks. */
class HabitRepository(
    private val dao: HabitDao,
    private val reminders: ReminderRepository,
    private val bin: RecycleBin? = null,
) {
    fun observeAll(): Flow<List<HabitEntity>> = dao.observeAll()

    /** Mark dates per habit id. */
    fun observeAllMarks(): Flow<Map<Long, Set<LocalDate>>> =
        dao.observeAllMarks().map { marks -> marks.groupBy({ it.habitId }, { it.date }).mapValues { it.value.toSet() } }

    fun observeMarks(habitId: Long): Flow<Set<LocalDate>> =
        dao.observeMarks(habitId).map { marks -> marks.map { it.date }.toSet() }

    /** The time taken on each day it was recorded, per habit id (§2.90). */
    fun observeAllMinutes(): Flow<Map<Long, Map<LocalDate, Int>>> =
        dao.observeAllMarks().map { marks ->
            marks.filter { it.minutes != null }.groupBy { it.habitId }.mapValues { (_, m) -> m.associate { it.date to it.minutes!! } }
        }

    fun observeMinutes(habitId: Long): Flow<Map<LocalDate, Int>> =
        dao.observeMarks(habitId).map { marks -> marks.mapNotNull { m -> m.minutes?.let { m.date to it } }.toMap() }

    suspend fun get(id: Long): HabitEntity? = dao.get(id)

    /** The days [habitId] is marked, read once. */
    suspend fun markDates(habitId: Long): Set<LocalDate> = dao.markDates(habitId).toSet()

    /** A new habit gets a place in the list; an edited one keeps its place. Its reminders are saved by the caller. */
    suspend fun save(habit: HabitEntity): Long {
        val id = if (habit.id == 0L) {
            dao.insert(habit.copy(sortOrder = dao.newSortOrder()))
        } else {
            habit.id.also { dao.update(habit.copy(sortOrder = dao.get(habit.id)?.sortOrder ?: habit.sortOrder)) }
        }
        return id
    }

    suspend fun reorder(ids: List<Long>) = dao.reorder(ids)

    /** Marks can change when an "every N days" habit is next due, so its reminders follow. */
    suspend fun toggleMark(habitId: Long, date: LocalDate) {
        dao.toggleMark(habitId, date)
        reminders.sync(ItemRef(ItemType.HABIT, habitId))
    }

    /** Marks [date] (done for a positive habit, missed for a negative one), leaving it marked if it already was. */
    suspend fun mark(habitId: Long, date: LocalDate, minutes: Int? = null) {
        if (minutes == null) dao.setMark(habitId, date) else dao.setMark(habitId, date, minutes)
        reminders.sync(ItemRef(ItemType.HABIT, habitId))
    }

    /** Records or clears the time taken on a day already marked; an unmarked day is left alone. */
    suspend fun setMinutes(habitId: Long, date: LocalDate, minutes: Int?) = dao.updateMinutes(habitId, date, minutes)

    suspend fun delete(id: Long) {
        bin.keeping(ItemRef(ItemType.HABIT, id)) { dao.delete(id) }
        reminders.removeOrphans()
    }
}
