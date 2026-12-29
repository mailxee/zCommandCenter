package com.example.xcommandcenter.ui.habit

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Switch
import androidx.compose.ui.text.input.KeyboardType
import com.example.xcommandcenter.domain.HabitTime
import com.example.xcommandcenter.ui.common.HabitTimeDialog
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.example.xcommandcenter.data.entity.HabitEntity
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.xcommandcenter.domain.HabitCategory
import com.example.xcommandcenter.domain.HabitStats
import com.example.xcommandcenter.domain.ItemRef
import com.example.xcommandcenter.domain.RecurrenceType
import com.example.xcommandcenter.ui.AppViewModelProvider
import com.example.xcommandcenter.ui.common.DetailScaffold
import com.example.xcommandcenter.ui.common.HabitCalendar
import com.example.xcommandcenter.ui.common.HabitTodayButton
import com.example.xcommandcenter.ui.common.LinkedItemsSection
import com.example.xcommandcenter.ui.common.RemindersSection
import com.example.xcommandcenter.ui.common.LinksInText
import com.example.xcommandcenter.ui.common.PriorityField
import com.example.xcommandcenter.ui.common.RecurrenceFields
import com.example.xcommandcenter.ui.common.SectionTitle
import com.example.xcommandcenter.ui.common.TagsSection
import com.example.xcommandcenter.ui.common.LevelSection
import com.example.xcommandcenter.ui.common.times
import java.time.LocalDate


@Composable
fun HabitDetailScreen(
    onBack: () -> Unit,
    onOpen: (ItemRef) -> Unit,
    viewModel: HabitDetailViewModel = viewModel(factory = AppViewModelProvider.Factory),
) {
    val id by viewModel.itemId.collectAsStateWithLifecycle()
    val marks by viewModel.marks.collectAsStateWithLifecycle()
    val minutes by viewModel.minutes.collectAsStateWithLifecycle()
    val habit = viewModel.habit
    HabitTimeDialog(viewModel.habitMarker)

    DetailScaffold(
        title = if (id == 0L) "New habit" else "Habit",
        viewModel = viewModel,
        onBack = onBack,
        onSave = viewModel::save,
        onDelete = if (id == 0L) null else viewModel::delete,
        deleteWarning = "This also removes its history and all of its links.",
    ) {
        viewModel.saved?.let { saved -> TodayMark(saved, marks, viewModel::toggleMark) }
        OutlinedTextField(
            value = habit.name,
            onValueChange = { v -> viewModel.update { it.copy(name = v) } },
            label = { Text("Name") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        // The history next, so marking a past day needs no scrolling; the other fields follow.
        viewModel.saved?.let { saved ->
            val today = LocalDate.now()
            val positive = saved.category == HabitCategory.POSITIVE
            val streak = HabitStats.streak(saved.category, saved.recurrence, saved.startDate, marks, today)
            Text(
                if (positive) "Current streak: $streak · Done ${times(marks.size)}"
                else "Clean streak: $streak · Missed ${times(marks.size)}",
                style = MaterialTheme.typography.bodyLarge,
            )
            if (positive && (saved.recordTime || minutes.isNotEmpty())) TimeStats(minutes, saved.targetMinutes, today)
            Text(
                "Tap a due day to switch it between done (green) and missed (red). Swipe for other months." +
                    if (positive && saved.recordTime) " Press and hold a day done to change its time." else "",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            HabitCalendar(
                saved, marks, onToggle = viewModel::toggleMark, today = today,
                minutes = if (positive) minutes else emptyMap(),
                onLongPress = if (positive) viewModel::editMinutes else null,
            )
        }

        SectionTitle("Category")
        HabitCategory.entries.forEach { category ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                RadioButton(
                    selected = habit.category == category,
                    onClick = { viewModel.update { it.copy(category = category) } },
                )
                Text(
                    when (category) {
                        HabitCategory.POSITIVE -> "Positive: mark each time you do it"
                        HabitCategory.NEGATIVE -> "Negative: mark only when you miss it"
                    },
                )
            }
        }

        if (habit.category == HabitCategory.POSITIVE) {
            SectionTitle("Time taken")
            Row(
                Modifier.fillMaxWidth().clickable { viewModel.update { it.copy(recordTime = !it.recordTime) } },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text("Record time taken")
                    Text(
                        "Asks how long it took each time you mark it done. Skip leaves it out.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(checked = habit.recordTime, onCheckedChange = null)
            }
            if (habit.recordTime) {
                OutlinedTextField(
                    value = viewModel.targetText,
                    onValueChange = { v -> viewModel.targetText = v.filter(Char::isDigit).take(4) },
                    label = { Text("Target per session (minutes, optional)") },
                    supportingText = { Text("A guide only: the habit counts as done whatever the time.") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }

        SectionTitle("Recurrence")
        RecurrenceFields(
            type = habit.recurrenceType,
            weekdays = habit.weekdays,
            dayOfMonthText = viewModel.dayOfMonthText,
            intervalText = viewModel.intervalText,
            onType = { type -> if (type != null) viewModel.update { it.copy(recurrenceType = type) } },
            onWeekdays = { mask -> viewModel.update { it.copy(weekdays = mask) } },
            onDayOfMonth = { viewModel.dayOfMonthText = it },
            onInterval = { viewModel.intervalText = it },
            intervalHelp = "Counted from the habit's start date.",
        )
        if (habit.recurrenceType == RecurrenceType.EVERY_N_DAYS) {
            Text(
                "If a due day is missed, the habit is due again the next day, and every day until it's done. " +
                    "The N days then count from the day it was done.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        RemindersSection(viewModel, viewModel::nextReminder)

        OutlinedTextField(
            value = habit.notes,
            onValueChange = { v -> viewModel.update { it.copy(notes = v) } },
            label = { Text("Notes") },
            modifier = Modifier.fillMaxWidth(),
        )
        LinksInText(habit.notes)
        PriorityField(habit.priority) { p -> viewModel.update { it.copy(priority = p) } }
        com.example.xcommandcenter.ui.common.PlanHomeSection(viewModel, onOpen)
        TagsSection(viewModel)
        LevelSection(viewModel)
        LinkedItemsSection(viewModel, onOpen)
    }
}

/** This week's and month's time, the average per session, and how often the target was reached. */
@Composable
private fun TimeStats(minutes: Map<LocalDate, Int>, target: Int?, today: LocalDate) {
    val s = HabitTime.stats(minutes, target, today)
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(
            "Time: this week ${HabitTime.format(s.week)} · this month ${HabitTime.format(s.month)}",
            style = MaterialTheme.typography.bodyLarge,
        )
        Text(
            listOfNotNull(
                s.average?.let { "Average ${HabitTime.format(it)} over ${times(s.sessions)}" } ?: "No times recorded yet",
                target?.let { t -> "target ${HabitTime.format(t)}" + (s.onTarget?.let { n -> if (s.sessions > 0) ", reached $n of ${s.sessions}" else "" } ?: "") },
            ).joinToString(" · "),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/**
 * Marks today from the top of the page, as the card's button does: done for a positive habit,
 * missed for a negative one. Shown on a day the habit is due, or already marked.
 */
@Composable
private fun TodayMark(saved: HabitEntity, marks: Set<LocalDate>, onToggle: (LocalDate) -> Unit) {
    val today = LocalDate.now()
    val positive = saved.category == HabitCategory.POSITIVE
    val marked = today in marks
    val due = HabitStats.isDue(saved.category, saved.recurrence, saved.startDate, marks, today)
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        if (due || marked) {
            HabitTodayButton(positive, marked) { onToggle(today) }
            Text(
                when {
                    positive && marked -> "Done today"
                    positive -> "Mark done today"
                    marked -> "Missed today"
                    else -> "Mark missed today"
                },
                style = MaterialTheme.typography.bodyLarge,
            )
        } else {
            Text("Not due today", style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
