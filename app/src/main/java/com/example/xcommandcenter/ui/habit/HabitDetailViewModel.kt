package com.example.xcommandcenter.ui.habit

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import com.example.xcommandcenter.data.entity.HabitEntity
import com.example.xcommandcenter.data.repository.HabitRepository
import com.example.xcommandcenter.data.repository.LinkRepository
import com.example.xcommandcenter.data.repository.ReminderRepository
import com.example.xcommandcenter.data.repository.TagRepository
import com.example.xcommandcenter.domain.HabitHandoff
import com.example.xcommandcenter.domain.ItemType
import com.example.xcommandcenter.ui.common.ItemCardSource
import com.example.xcommandcenter.ui.common.ItemDetailViewModel
import com.example.xcommandcenter.ui.common.nextReminder
import com.example.xcommandcenter.ui.common.recurrenceError
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.LocalDateTime

class HabitDetailViewModel(
    savedStateHandle: SavedStateHandle,
    private val repository: HabitRepository,
    links: LinkRepository,
    tags: TagRepository,
    cards: ItemCardSource,
    reminders: ReminderRepository,
) : ItemDetailViewModel(savedStateHandle, ItemType.HABIT, links, tags, cards, reminders) {

    /** The habit being edited. */
    var habit by mutableStateOf(HabitEntity(name = ""))
        private set

    /** The last saved version; history and streaks follow its schedule, not unsaved edits. */
    var saved by mutableStateOf<HabitEntity?>(null)
        private set

    // Numeric fields are edited as text so the user can clear them while typing.
    var dayOfMonthText by mutableStateOf("1")
    var intervalText by mutableStateOf("2")

    /** The target per session, in minutes, edited as text; blank for none. */
    var targetText by mutableStateOf("")

    /** The time taken each day it was recorded (§2.90). */
    val minutes: StateFlow<Map<LocalDate, Int>> = itemId
        .flatMapLatest { id -> if (id == 0L) flowOf(emptyMap()) else repository.observeMinutes(id) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyMap())

    val marks: StateFlow<Set<LocalDate>> = itemId
        .flatMapLatest { id -> if (id == 0L) flowOf(emptySet()) else repository.observeMarks(id) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptySet())

    /**
     * When the reminder at [minute] of the day next goes off, by the schedule as edited (saving
     * keeps it) and the marks, skipping today once it is marked.
     */
    fun nextReminder(minute: Long): LocalDateTime? {
        val edited = habit.copy(
            dayOfMonth = dayOfMonthText.toIntOrNull() ?: habit.dayOfMonth,
            intervalDays = intervalText.toIntOrNull()?.takeIf { it > 0 } ?: habit.intervalDays,
        )
        return edited.nextReminder(minute, LocalDateTime.now(), marks.value)
    }

    init {
        val id = itemId.value
        if (id != 0L) viewModelScope.launch {
            val loaded = repository.get(id) ?: return@launch onMissing()
            load(loaded)
            markClean()
        }
        markClean()
    }

    private var prefilled = false

    /**
     * Fills in a new habit from another app's request (Daily, Positive and Medium are already the
     * defaults). Once per screen, so a rotation keeps the user's edits; the prefilled form counts as
     * unchanged, so leaving it doesn't ask first, and nothing is saved until the user saves.
     */
    fun prefill(draft: HabitHandoff.NewHabit) {
        if (prefilled || itemId.value != 0L) return
        prefilled = true
        habit = habit.copy(name = draft.name, notes = draft.notes, startDate = draft.startDate)
        markClean()
    }

    override fun formState(): Any = listOf(habit, dayOfMonthText, intervalText, targetText)

    private fun load(loaded: HabitEntity) {
        habit = loaded
        saved = loaded
        dayOfMonthText = loaded.dayOfMonth.toString()
        intervalText = loaded.intervalDays.toString()
        targetText = loaded.targetMinutes?.toString().orEmpty()
    }

    fun update(transform: (HabitEntity) -> HabitEntity) {
        habit = transform(habit)
    }

    fun toggleMark(date: LocalDate) {
        val s = saved ?: return
        if (itemId.value != 0L) habitMarker.toggle(s, date, date in marks.value)
    }

    /** Changes the time taken on a day done. */
    fun editMinutes(date: LocalDate) {
        val s = saved ?: return
        habitMarker.edit(s, date, minutes.value[date])
    }

    fun save(close: Boolean) {
        val dayOfMonth = dayOfMonthText.toIntOrNull()
        val interval = intervalText.toIntOrNull()
        val error = if (habit.name.isBlank()) {
            "A name is required"
        } else {
            recurrenceError(habit.recurrenceType, habit.weekdays, dayOfMonthText, intervalText)
        }
        if (error != null) {
            message = error
            return
        }
        val toSave = habit.copy(
            id = itemId.value,
            name = habit.name.trim(),
            dayOfMonth = dayOfMonth ?: habit.dayOfMonth,
            intervalDays = interval ?: habit.intervalDays,
            targetMinutes = targetText.toIntOrNull()?.takeIf { it > 0 },
        )
        viewModelScope.launch {
            val id = repository.save(toSave)
            load(toSave.copy(id = id))
            onSaved(id, close)
        }
    }

    fun delete() = deleteThen { repository.delete(it) }
}
