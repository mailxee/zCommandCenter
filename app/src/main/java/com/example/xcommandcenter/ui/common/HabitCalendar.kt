package com.example.xcommandcenter.ui.common

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.FilledTonalIconToggleButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.example.xcommandcenter.R
import com.example.xcommandcenter.data.entity.HabitEntity
import com.example.xcommandcenter.domain.HabitCategory
import com.example.xcommandcenter.domain.HabitStats
import com.example.xcommandcenter.domain.HabitTime
import androidx.compose.foundation.combinedClickable
import com.example.xcommandcenter.domain.ItemType
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.time.temporal.ChronoUnit
import java.util.Locale

/** How a calendar day shows: [PENDING] is today on a positive habit, not marked yet. */
enum class DayStatus { DONE, MISSED, PENDING, NONE }

/**
 * The same rule for every habit: a due day, from the start through today, is done or missed. A
 * positive habit stores its done days, so an unmarked past day is missed (today stays pending);
 * a negative habit stores its missed days, so an unmarked day is done. Any other day is [NONE],
 * unless it carries a mark from an earlier schedule.
 */
fun dayStatus(date: LocalDate, marked: Boolean, due: Boolean, positive: Boolean, start: LocalDate, today: LocalDate): DayStatus = when {
    marked -> if (positive) DayStatus.DONE else DayStatus.MISSED
    !due || date < start || date > today -> DayStatus.NONE
    !positive -> DayStatus.DONE
    date == today -> DayStatus.PENDING
    else -> DayStatus.MISSED
}

/**
 * A habit's done and missed days, a month at a time: swipe between months, from the habit's first
 * month (its start, or an earlier mark) to the current one, which it opens on. Done days are
 * tinted in the Habits tab's color, missed ones in red; today is outlined. With
 * [onToggle], tapping a due day from the start through today switches it between done and missed.
 */
@Composable
fun HabitCalendar(
    habit: HabitEntity,
    marks: Set<LocalDate>,
    onToggle: ((LocalDate) -> Unit)? = null,
    today: LocalDate = LocalDate.now(),
    /** The time taken each day, shown under it (§2.90). */
    minutes: Map<LocalDate, Int> = emptyMap(),
    /** Long-pressing a day done: for changing its time taken. */
    onLongPress: ((LocalDate) -> Unit)? = null,
) {
    val current = YearMonth.from(today)
    val first = listOfNotNull(YearMonth.from(habit.startDate), marks.minOrNull()?.let(YearMonth::from), current).min()
    val count = ChronoUnit.MONTHS.between(first, current).toInt() + 1
    val pager = rememberPagerState(initialPage = count - 1) { count }
    val due = remember(habit, marks, today) {
        HabitStats.dueDates(habit.category, habit.recurrence, habit.startDate, marks, today, until = today).toSet()
    }
    val positive = habit.category == HabitCategory.POSITIVE
    val status = { date: LocalDate -> dayStatus(date, date in marks, date in due, positive, habit.startDate, today) }
    HorizontalPager(state = pager, modifier = Modifier.fillMaxWidth()) { page ->
        MonthGrid(first.plusMonths(page.toLong()), status, today, onToggle, minutes, onLongPress, tall = habit.recordTime || minutes.isNotEmpty())
    }
}

private val monthTitle = DateTimeFormatter.ofPattern("MMMM yyyy")
private val dayName = DateTimeFormatter.ofPattern("EEEE d MMMM")

@Composable
private fun MonthGrid(
    month: YearMonth,
    status: (LocalDate) -> DayStatus,
    today: LocalDate,
    onToggle: ((LocalDate) -> Unit)?,
    minutes: Map<LocalDate, Int>,
    onLongPress: ((LocalDate) -> Unit)?,
    tall: Boolean,
) {
    val days = (1..month.lengthOfMonth()).map { month.atDay(it) }
    val done = days.count { status(it) == DayStatus.DONE }
    val missed = days.count { status(it) == DayStatus.MISSED }
    // Read only, the month is one summary; tappable, each day speaks for itself.
    val summary = Modifier.semantics(mergeDescendants = true) {
        contentDescription = "${month.format(monthTitle)}: done $done, missed $missed"
    }
    Column(
        verticalArrangement = Arrangement.spacedBy(2.dp),
        modifier = Modifier.fillMaxWidth().then(if (onToggle == null) summary else Modifier),
    ) {
        Text(
            month.format(monthTitle),
            style = MaterialTheme.typography.labelLarge,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth().padding(bottom = 2.dp),
        )
        Row(Modifier.fillMaxWidth()) {
            DayOfWeek.entries.forEach { day ->
                Text(
                    day.getDisplayName(TextStyle.NARROW, Locale.getDefault()),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.weight(1f),
                )
            }
        }
        // Monday first: blank cells before the 1st, then the days, in rows of seven.
        val lead = month.atDay(1).dayOfWeek.value - 1
        (List(lead) { null } + days).chunked(7).forEach { week ->
            Row(Modifier.fillMaxWidth()) {
                week.forEach { date ->
                    val s = date?.let(status) ?: DayStatus.NONE
                    DayCell(date, s, today, onToggle, minutes = date?.let(minutes::get), onLongPress = onLongPress?.takeIf { s == DayStatus.DONE }, tall = tall)
                }
                repeat(7 - week.size) { DayCell(null, DayStatus.NONE, today, null, tall = tall) }
            }
        }
    }
}

@Composable
private fun RowScope.DayCell(
    date: LocalDate?,
    status: DayStatus,
    today: LocalDate,
    onToggle: ((LocalDate) -> Unit)?,
    minutes: Int? = null,
    onLongPress: ((LocalDate) -> Unit)? = null,
    tall: Boolean = false,
) {
    Column(Modifier.weight(1f).height(if (tall) 40.dp else 28.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.height(28.dp), contentAlignment = Alignment.Center) { DayCircle(date, status, today, onToggle, onLongPress, minutes) }
        if (date != null && minutes != null && status == DayStatus.DONE) {
            Text(
                HabitTime.short(minutes),
                style = MaterialTheme.typography.labelSmall.copy(fontSize = androidx.compose.ui.unit.TextUnit(9f, androidx.compose.ui.unit.TextUnitType.Sp)),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
            )
        }
    }
}

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun DayCircle(date: LocalDate?, status: DayStatus, today: LocalDate, onToggle: ((LocalDate) -> Unit)?, onLongPress: ((LocalDate) -> Unit)?, minutes: Int?) {
    run {
        if (date == null) return
        val colors = MaterialTheme.colorScheme
        val fill = tabAccent(ItemType.HABIT)
        val isToday = date == today
        // Soft tints rather than solid circles, so a month of marks stays calm to look at.
        var circle = Modifier.size(24.dp)
        when (status) {
            DayStatus.DONE -> circle = circle.background(fill.copy(alpha = 0.22f), CircleShape)
            DayStatus.MISSED -> circle = circle.background(colors.error.copy(alpha = 0.12f), CircleShape)
            else -> Unit
        }
        if (isToday) circle = circle.border(1.5.dp, if (status == DayStatus.MISSED) colors.error else colors.primary, CircleShape)
        val tappable = onToggle != null && status != DayStatus.NONE && !date.isAfter(today)
        if (tappable) {
            val state = when (status) {
                DayStatus.DONE -> "done"
                DayStatus.MISSED -> "missed"
                else -> "not marked yet"
            }
            // Clickable before the cleared semantics, which would otherwise hide its action too.
            val time = minutes?.let { ", ${HabitTime.format(it)}" }.orEmpty()
            circle = circle
                .combinedClickable(
                    role = Role.Button,
                    onClickLabel = if (status == DayStatus.DONE) "Mark missed" else "Mark done",
                    onLongClickLabel = onLongPress?.let { "Time taken" },
                    onLongClick = onLongPress?.let { { it(date) } },
                ) { onToggle(date) }
                .clearAndSetSemantics { contentDescription = "${date.format(dayName)}, $state$time" }
        }
        Box(circle, contentAlignment = Alignment.Center) {
            Text(
                date.dayOfMonth.toString(),
                style = MaterialTheme.typography.labelSmall,
                fontWeight = if (status == DayStatus.DONE || status == DayStatus.MISSED || isToday) FontWeight.Bold else null,
                color = when {
                    status == DayStatus.DONE -> if (isDarkSurface()) fill else lerp(fill, Color.Black, 0.2f)
                    status == DayStatus.MISSED -> colors.error
                    status == DayStatus.NONE && date.isAfter(today) -> colors.onSurface.copy(alpha = 0.38f)
                    status == DayStatus.NONE -> colors.onSurfaceVariant
                    else -> colors.onSurface
                },
            )
        }
    }
}

/**
 * The last seven days, today at the right, marked as [HabitCalendar] marks a month: for a habit's
 * card. With [onToggle], each day the habit was due (or is marked) can be tapped anywhere in its
 * column, letter and number, to switch it between done and missed; later days and days it wasn't
 * due can't.
 */
@Composable
fun HabitWeek(habit: HabitEntity, marks: Set<LocalDate>, today: LocalDate = LocalDate.now(), onToggle: ((LocalDate) -> Unit)? = null) {
    val due = remember(habit, marks, today) {
        HabitStats.dueDates(habit.category, habit.recurrence, habit.startDate, marks, today, until = today).toSet()
    }
    val positive = habit.category == HabitCategory.POSITIVE
    val days = (6L downTo 0L).map { today.minusDays(it) }
    val status = days.associateWith { dayStatus(it, it in marks, it in due, positive, habit.startDate, today) }
    val summary = "Last 7 days: done ${status.values.count { it == DayStatus.DONE }}, missed ${status.values.count { it == DayStatus.MISSED }}"
    Row(
        Modifier.fillMaxWidth().then(
            if (onToggle == null) Modifier.clearAndSetSemantics { contentDescription = summary } else Modifier.semantics { contentDescription = summary },
        ),
    ) {
        days.forEach { date ->
            val dayStatus = status.getValue(date)
            val column = if (onToggle == null || dayStatus == DayStatus.NONE) Modifier else Modifier
                .clickable(role = Role.Button, onClickLabel = if (dayStatus == DayStatus.DONE) "Mark missed" else "Mark done") { onToggle(date) }
                .clearAndSetSemantics {
                    contentDescription = "${date.format(dayName)}, ${if (dayStatus == DayStatus.DONE) "done" else "missed"}"
                }
            Column(Modifier.weight(1f).then(column).padding(vertical = 2.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    date.dayOfWeek.getDisplayName(TextStyle.NARROW, Locale.getDefault()),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Row { DayCell(date, dayStatus, today, null) }
            }
        }
    }
}

/**
 * The card's button for marking today: a check for a positive habit, a cross for a negative one,
 * filled in the habit color, or red for a miss, once marked.
 */
@Composable
fun HabitTodayButton(positive: Boolean, marked: Boolean, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val on = if (positive) tabAccent(ItemType.HABIT) else colors.error
    FilledTonalIconToggleButton(
        checked = marked,
        onCheckedChange = { onClick() },
        colors = IconButtonDefaults.filledTonalIconToggleButtonColors(
            checkedContainerColor = on, checkedContentColor = onTabAccent(),
        ),
    ) {
        Icon(painterResource(if (positive) R.drawable.ic_check else R.drawable.ic_close), contentDescription = if (positive) "Done today" else "Missed today")
    }
}
