package com.example.xcommandcenter.ui.common

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.example.xcommandcenter.data.entity.HabitEntity
import com.example.xcommandcenter.data.repository.HabitRepository
import com.example.xcommandcenter.domain.HabitCategory
import com.example.xcommandcenter.domain.HabitHandoff
import com.example.xcommandcenter.domain.HabitTime
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import java.time.LocalDate

/** Asking for the time taken on [habit] on [date]: when marking it done, or changing a day already done. */
data class TimeAsk(
    val habit: HabitEntity,
    val date: LocalDate,
    val current: Int?,
    /** A day already marked: Save changes its time, and the other button clears it. */
    val editing: Boolean,
    val onMarked: () -> Unit = {},
)

/**
 * Marking habits done from anywhere (§2.90): a positive habit that records time asks for it first,
 * with Skip to mark it without one; everything else is marked at once.
 */
class HabitMarker(private val repo: HabitRepository, private val scope: CoroutineScope) {
    var ask by mutableStateOf<TimeAsk?>(null)
        private set

    /** Switches [date] of [habit]; [marked] is how it is now. [onChanged] runs once it has changed. */
    fun toggle(habit: HabitEntity, date: LocalDate, marked: Boolean, onChanged: () -> Unit = {}) {
        if (!marked && asks(habit)) {
            ask = TimeAsk(habit, date, current = null, editing = false, onMarked = onChanged)
        } else {
            scope.launch {
                repo.toggleMark(habit.id, date)
                onChanged()
            }
        }
    }

    /** Today's mark of the habit with [id], from a card that only knows the id. */
    fun toggleToday(id: Long) {
        scope.launch {
            val habit = repo.get(id) ?: return@launch
            val today = LocalDate.now()
            toggle(habit, today, today in repo.markDates(id))
        }
    }

    /** Changes the time recorded on a day already marked. */
    fun edit(habit: HabitEntity, date: LocalDate, current: Int?) {
        ask = TimeAsk(habit, date, current, editing = true)
    }

    /** Save with [minutes], or with null: Skip (marked without a time) or Clear (the time removed). */
    fun answer(minutes: Int?) {
        val a = ask ?: return
        ask = null
        scope.launch {
            if (a.editing) {
                repo.setMinutes(a.habit.id, a.date, minutes)
            } else {
                repo.mark(a.habit.id, a.date, minutes)
                a.onMarked()
            }
        }
    }

    fun cancel() {
        ask = null
    }

    companion object {
        fun asks(habit: HabitEntity) = habit.recordTime && habit.category == HabitCategory.POSITIVE
    }
}

/** The question [marker] is asking, if any. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun HabitTimeDialog(marker: HabitMarker) {
    val ask = marker.ask ?: return
    var hours by rememberSaveable(ask) { mutableStateOf(ask.current?.let { (it / 60).takeIf { h -> h > 0 }?.toString() } ?: "") }
    var mins by rememberSaveable(ask) { mutableStateOf(ask.current?.let { (it % 60).toString() } ?: "") }
    val total = (hours.toIntOrNull() ?: 0) * 60 + (mins.toIntOrNull() ?: 0)
    AlertDialog(
        onDismissRequest = marker::cancel,
        title = { Text(if (ask.editing) "Time taken" else "How long did it take?") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    "${ask.habit.name} · ${HabitHandoff.dayLabel(ask.date, LocalDate.now())}" +
                        (ask.habit.targetMinutes?.let { " · target ${HabitTime.format(it)}" } ?: ""),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    HabitTime.quick.forEach { q ->
                        FilterChip(
                            selected = total == q,
                            onClick = { hours = if (q >= 60) (q / 60).toString() else ""; mins = (q % 60).toString() },
                            label = { Text(HabitTime.format(q)) },
                        )
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = hours, onValueChange = { v -> hours = v.filter(Char::isDigit).take(2) },
                        label = { Text("Hours") }, singleLine = true, modifier = Modifier.width(96.dp),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    )
                    OutlinedTextField(
                        value = mins, onValueChange = { v -> mins = v.filter(Char::isDigit).take(3) },
                        label = { Text("Minutes") }, singleLine = true, modifier = Modifier.width(110.dp),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    )
                }
            }
        },
        confirmButton = { TextButton(onClick = { marker.answer(total) }, enabled = total > 0) { Text("Save") } },
        dismissButton = {
            when {
                !ask.editing -> TextButton(onClick = { marker.answer(null) }) { Text("Skip") }
                ask.current != null -> TextButton(onClick = { marker.answer(null) }) { Text("Clear") }
                else -> TextButton(onClick = marker::cancel) { Text("Cancel") }
            }
        },
    )
}
