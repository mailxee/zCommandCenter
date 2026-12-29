package com.example.xcommandcenter.ui.common

import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.DropdownMenu
import com.example.xcommandcenter.domain.Profiles
import com.example.xcommandcenter.data.repository.PersonLists
import com.example.xcommandcenter.data.entity.PersonEntity
import androidx.compose.foundation.background
import android.text.format.DateFormat
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.clickable
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.foundation.combinedClickable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.draw.clip
import androidx.compose.material3.LocalMinimumInteractiveComponentSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.takeOrElse
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.foundation.text.InlineTextContent
import androidx.compose.foundation.text.appendInlineContent
import androidx.compose.ui.text.Placeholder
import androidx.compose.ui.text.PlaceholderVerticalAlign
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.xcommandcenter.R
import com.example.xcommandcenter.data.entity.BlockEntity
import com.example.xcommandcenter.data.entity.BookWithProgress
import com.example.xcommandcenter.data.entity.ChecklistCount
import com.example.xcommandcenter.data.entity.HabitEntity
import com.example.xcommandcenter.data.entity.ItemIndexEntry
import com.example.xcommandcenter.data.entity.NoteEntity
import com.example.xcommandcenter.data.entity.PlanEntity
import com.example.xcommandcenter.data.entity.QuoteEntity
import com.example.xcommandcenter.data.entity.TagEntity
import com.example.xcommandcenter.data.entity.TaskEntity
import com.example.xcommandcenter.domain.HabitCategory
import com.example.xcommandcenter.domain.HabitStats
import com.example.xcommandcenter.domain.ItemType
import com.example.xcommandcenter.domain.Priority
import com.example.xcommandcenter.domain.IdeaKind
import com.example.xcommandcenter.data.entity.IdeaEntity
import com.example.xcommandcenter.domain.TaskStatusFilter
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * The text of an item's card. Built by the functions below, so an item reads the same in its own
 * tab and as a linked item on another item's page. [priority] colors the card's edge and puts its
 * letter before the title; [meta] are small facts (due date, streak, chapter count) on one line;
 * [lines] are the longer texts.
 */
data class CardText(
    val title: String,
    val lines: List<String>,
    val done: Boolean = false,
    val emphasis: Boolean = false,
    val priority: Priority? = null,
    val meta: List<String> = emptyList(),
    /** For an idea: its kind, shown as an icon before the title. */
    val kind: IdeaKind? = null,
)

/** A habit with what its card shows: streak, mark count, and whether today needs a mark. */
data class HabitSummary(
    val habit: HabitEntity,
    val streak: Int,
    val totalMarks: Int,
    val scheduledToday: Boolean,
    val markedToday: Boolean,
    val marks: Set<LocalDate>,
    /** The time taken today, when recorded (§2.90). */
    val minutesToday: Int? = null,
) {
    val positive: Boolean get() = habit.category == HabitCategory.POSITIVE
}

fun habitSummary(habit: HabitEntity, marks: Set<LocalDate>, today: LocalDate, minutes: Map<LocalDate, Int> = emptyMap()): HabitSummary = HabitSummary(
    habit = habit,
    streak = HabitStats.streak(habit.category, habit.recurrence, habit.startDate, marks, today),
    totalMarks = marks.size,
    scheduledToday = HabitStats.isDue(habit.category, habit.recurrence, habit.startDate, marks, today),
    markedToday = today in marks,
    marks = marks,
    minutesToday = minutes[today]?.takeIf { today in marks },
)

fun taskCardText(task: TaskEntity, checklist: ChecklistCount?) = CardText(
    title = task.title,
    lines = emptyList(),
    done = task.completed,
    emphasis = task.priority == Priority.CRITICAL && !task.completed,
    priority = task.priority,
    meta = listOfNotNull(
        task.dueDate?.let { if (TaskStatusFilter.isPastDue(task.completed, it, LocalDate.now())) "Past due · ${it.short()}" else "Due ${it.short()}" },
        task.recurrence?.let { "Repeats: ${it.describe()}" },
        checklist?.let { "Checklist ${it.done}/${it.total}" },
        "Added ${java.time.Instant.ofEpochMilli(task.createdAt).atZone(java.time.ZoneId.systemDefault()).toLocalDate().short()}",
    ),
)

/** Critical items are also shown in red. */
private fun critical(priority: Priority, open: Boolean = true) = open && priority == Priority.CRITICAL

fun habitCardText(summary: HabitSummary) = CardText(
    title = summary.habit.name,
    lines = emptyList(),
    emphasis = critical(summary.habit.priority),
    priority = summary.habit.priority,
    meta = listOf(
        "${summary.habit.category.label} · ${summary.habit.recurrence.describe()}",
        if (summary.positive) "Streak ${summary.streak} · done ${times(summary.totalMarks)}"
        else "Clean streak ${summary.streak} · missed ${times(summary.totalMarks)}",
    ) + listOfNotNull(summary.minutesToday?.let { "Today: ${com.example.xcommandcenter.domain.HabitTime.format(it)}" }),
)

/** [hidden] says what a collapsed plan hides in the Plans outline. */
fun planCardText(plan: PlanEntity, hidden: String? = null) = CardText(
    title = plan.title,
    lines = listOfNotNull(plan.description.ifBlank { null }),
    done = plan.completed,
    emphasis = critical(plan.priority, open = !plan.completed),
    priority = plan.priority,
    meta = listOfNotNull(hidden),
)

/** [listCount] is the number of items in the note's list. */
fun noteCardText(note: NoteEntity, listCount: Int) = CardText(
    title = note.title.ifBlank { "Untitled" },
    lines = listOfNotNull(note.body.ifBlank { null }),
    emphasis = critical(note.priority),
    priority = note.priority,
    meta = listOfNotNull(if (listCount > 0) "List of ${listCount.items()}" else null),
)

/**
 * A decision (§2.105): its question, then what was chosen (or, while open, the context), and its
 * status, options and review date; a review that is due is emphasized.
 */
fun decisionCardText(decision: com.example.xcommandcenter.data.entity.DecisionEntity, options: List<String>?, today: java.time.LocalDate) = CardText(
    title = decision.question.ifBlank { "Untitled decision" },
    lines = listOfNotNull(
        options?.getOrNull(decision.chosen)?.takeIf { decision.status.frozen }?.let { "Chose: $it" } ?: decision.context.ifBlank { null },
    ),
    emphasis = critical(decision.priority) || decisionReviewDue(decision, today),
    priority = decision.priority,
    meta = listOfNotNull(
        decision.status.label,
        options?.size?.takeIf { it > 0 }?.let { if (it == 1) "1 option" else "$it options" },
        decision.reviewOn?.takeIf { decision.status == com.example.xcommandcenter.domain.DecisionStatus.DECIDED }?.let {
            if (!it.isAfter(today)) "Review due" else "Review ${it.display()}"
        },
    ),
)

/** A decided decision whose review date has come. */
fun decisionReviewDue(decision: com.example.xcommandcenter.data.entity.DecisionEntity, today: java.time.LocalDate): Boolean =
    decision.status == com.example.xcommandcenter.domain.DecisionStatus.DECIDED && decision.reviewOn?.isAfter(today) == false

/** Adds "🖼 2" to a card whose item has [count] images (§2.100). */
fun CardText.withImages(count: Int?): CardText = if (count == null || count <= 0) this else copy(meta = meta + "🖼 $count")

private fun Int.items(): String = if (this == 1) "1 item" else "$this items"

fun bookCardText(item: BookWithProgress) = CardText(
    title = item.book.title,
    lines = listOfNotNull(item.book.author.ifBlank { null }),
    emphasis = critical(item.book.priority),
    priority = item.book.priority,
    meta = listOfNotNull(
        "${item.chapterCount} chapters · ${item.internalizedCount} done",
        "Read ${times(item.book.readCount)}".takeIf { item.book.readCount > 0 },
        "Book done".takeIf { item.book.internalized },
    ),
)

fun quoteCardText(quote: QuoteEntity): CardText {
    val attribution = listOf(quote.author, quote.source).filter { it.isNotBlank() }.joinToString(", ")
    return CardText(
        title = "“${quote.text}”",
        lines = listOfNotNull(attribution.ifBlank { null }?.let { "— $it" }),
        emphasis = critical(quote.priority),
        priority = quote.priority,
    )
}

/** A person: their bio, and which platforms they are on and how many items they have. */
fun personCardText(person: PersonEntity, lists: PersonLists?) = CardText(
    title = person.name,
    lines = listOfNotNull(person.bio.ifBlank { null }),
    emphasis = critical(person.priority),
    priority = person.priority,
    meta = listOfNotNull(
        lists?.profiles?.map { Profiles.platformOf(it).label }?.distinct()?.joinToString(" · ")?.ifBlank { null },
        lists?.items?.size?.takeIf { it > 0 }?.items(),
    ),
)

/**
 * An idea: its kind's icon before the title, and its explanation. [parent] names the idea it sits
 * under, for cards shown away from the Ideas outline; [hidden] says what a collapsed idea hides.
 */
/** [listCount] is the number of items in the idea's list. */
fun ideaCardText(idea: IdeaEntity, parent: IdeaEntity? = null, hidden: String? = null, listCount: Int = 0) = CardText(
    title = idea.title,
    lines = listOfNotNull(idea.body.ifBlank { null }),
    emphasis = critical(idea.priority),
    priority = idea.priority,
    meta = listOfNotNull("★ Starred".takeIf { idea.starredAt != null }, idea.kind.label, parent?.let { "under ${it.title}" }, if (listCount > 0) "List of ${listCount.items()}" else null, hidden),
    kind = idea.kind,
)

/** "7:00 – 7:45 AM": a block's time of day. */
fun blockTimeText(block: BlockEntity): String = "${minuteText(block.startMinute)} – ${minuteText(block.endMinute)}"

/** [schedule] names the block's schedule, when there is more than one to tell apart. */
fun blockCardText(block: BlockEntity, schedule: String? = null) = CardText(
    title = block.title,
    lines = listOfNotNull(block.notes.ifBlank { null }),
    meta = listOfNotNull(schedule, blockTimeText(block)),
)

/** Chapters have no tab of their own; their card names the book they are in. */
fun chapterCardText(entry: ItemIndexEntry) = CardText(entry.title, listOfNotNull(entry.describe()))

/** "Nov 1" (or "1 Nov", as the phone's language orders them) this year, the full date in any other. */
private fun LocalDate.short(): String = if (year == LocalDate.now().year) format(shortDate) else display()

private val shortDate by lazy {
    DateTimeFormatter.ofPattern(DateFormat.getBestDateTimePattern(Locale.getDefault(), "MMMd"))
}

fun times(count: Int): String = if (count == 1) "once" else "$count times"

/**
 * An item's card: the priority's letter, the title in its tab's style with the item's tags after
 * it, a row of small facts, detail lines, and its [reminder] line (see [reminderLine]; not shown
 * once the item is done). What it is linked to (a line per tab, in the user's tab order:
 * "Tasks: …") is folded away behind a button with the number of links. Used by the tab lists and
 * by the linked items on detail pages. In the Plans outline, [outline] makes it a row of its
 * top-level plan's card ([shape] squares the joins): smaller, indented, with tree lines.
 * [onLongClick], given on the main screen's tabs, is pressing and holding the card: it shows the
 * item's network (link mode).
 */
@Composable
fun ItemCard(
    type: ItemType,
    text: CardText,
    links: List<ItemIndexEntry>,
    onClick: () -> Unit,
    tags: List<TagEntity> = emptyList(),
    reminder: String? = null,
    leading: (@Composable () -> Unit)? = null,
    trailing: (@Composable () -> Unit)? = null,
    footer: (@Composable () -> Unit)? = null,
    shape: Shape = RoundedCornerShape(12.dp),
    outline: OutlineGuides? = null,
    onLongClick: (() -> Unit)? = null,
    longClickLabel: String = "More actions",
    actions: List<CardAction> = emptyList(),
) {
    val haptics = LocalHapticFeedback.current
    val depth = outline?.depth ?: 0
    val child = depth > 0
    // A strip down the left edge in the priority's color, faded once the item is done.
    val strip = text.priority?.takeIf { !child }?.let { priorityColor(it).copy(alpha = if (text.done) 0.35f else 1f) }
    val guideColor = MaterialTheme.colorScheme.outlineVariant
    // "Show all linked items" and "Hide all" (§2.84) reach every card; each can still be toggled.
    val fold = LocalLinksFold.current
    var showLinks by rememberSaveable { mutableStateOf(fold.open) }
    var foldApplied by rememberSaveable { mutableIntStateOf(fold.version) }
    LaunchedEffect(fold) {
        if (fold.version != foldApplied) {
            showLinks = fold.open
            foldApplied = fold.version
        }
    }
    var menu by remember { mutableStateOf(false) }
    val content: @Composable ColumnScope.() -> Unit = {
        Column(
            Modifier.drawBehind {
                if (strip != null) drawRect(strip, size = Size(StripWidth.toPx(), size.height))
            },
        ) {
            Row(
                Modifier
                    .then(if (outline != null) Modifier.drawBehind { drawGuides(outline, guideColor) } else Modifier)
                    .padding(
                        start = CardPadding + StripWidth + OutlineIndent * depth,
                        top = if (child) 4.dp else CardPadding,
                        end = CardPadding,
                        bottom = if (child) 4.dp else CardPadding,
                    ),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                // A compact checkbox, so it takes less of the card's width.
                leading?.let { CompositionLocalProvider(LocalMinimumInteractiveComponentSize provides 40.dp) { it() } }
                Column(Modifier.weight(1f).padding(horizontal = 4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    CardTitle(type, text, tags, small = child)
                    MetaRow(text.meta, links.size, showLinks) { showLinks = !showLinks }
                    text.lines.forEach { line ->
                        Text(
                            linkified(line),
                            style = if (child) MaterialTheme.typography.bodySmall else MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = if (child) 1 else 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    if (reminder != null && !text.done) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            Icon(
                                painterResource(R.drawable.ic_notifications),
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(14.dp),
                            )
                            Text(
                                reminder,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                    AnimatedVisibility(visible = showLinks && links.isNotEmpty()) {
                        // The links read as a footnote, apart from the item's own text.
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            HorizontalDivider(Modifier.padding(vertical = 2.dp), color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
                            LinkLines(links)
                        }
                    }
                }
                trailing?.invoke()
            }
            // Full width below the text and controls, such as a habit's week.
            footer?.let { Box(Modifier.padding(start = CardPadding + StripWidth, end = CardPadding, bottom = CardPadding)) { it() } }
        }
    }
    // Material's clickable Card takes no long press, so the card's content handles both. A long
    // press opens the card's menu: its network, its linked items, and [actions] (§2.84).
    Box {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = shape,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        // An outline's rows join into one card, so they cast no shadows onto each other.
        elevation = CardDefaults.cardElevation(defaultElevation = if (outline != null) 0.dp else 1.dp),
    ) {
        Column(
            Modifier.combinedClickable(
                onClick = onClick,
                onLongClick = onLongClick?.let {
                    {
                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                        menu = true
                    }
                },
                onLongClickLabel = if (onLongClick != null) longClickLabel else null,
            ),
            content = content,
        )
    }
    DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
        DropdownMenuItem(text = { Text("Show network") }, onClick = { menu = false; onLongClick?.invoke() })
        if (links.isNotEmpty()) {
            DropdownMenuItem(
                text = { Text(if (showLinks) "Hide linked items" else "Show linked items") },
                onClick = { menu = false; showLinks = !showLinks },
            )
        }
        actions.forEach { action ->
            DropdownMenuItem(text = { Text(action.label) }, onClick = { menu = false; action.onClick() })
        }
    }
    }
}

/** "Show all linked items" or "Hide all": a new [version] sets every card's linked items to [open] (§2.84). */
data class LinksFold(val open: Boolean, val version: Int)

val LocalLinksFold = compositionLocalOf { LinksFold(open = false, version = 0) }

/** One more entry in a card's long-press menu, such as "Collapse all below". */
data class CardAction(val label: String, val onClick: () -> Unit)

private val StripWidth = 4.dp
private val OutlineIndent = 28.dp

/**
 * Where a row sits in an outline (the Plans tab): its [depth], whether the line at each level
 * above it carries on below it ([continues], one per level), and whether children follow it.
 */
data class OutlineGuides(val depth: Int, val continues: List<Boolean>, val hasChildrenBelow: Boolean)

/**
 * The outline's tree lines: from each parent's checkbox down past its children, with a short
 * branch to each child's checkbox.
 */
private fun DrawScope.drawGuides(outline: OutlineGuides, color: Color) {
    val stroke = 1.5.dp.toPx()
    val center = size.height / 2
    if (outline.depth > 0) {
        val start = (CardPadding + StripWidth + OutlineIndent * outline.depth).toPx()
        drawLine(color.copy(alpha = 0.6f), Offset(start, 0f), Offset(size.width, 0f), 1.dp.toPx())
    }
    fun x(level: Int) = (CardPadding + StripWidth + OutlineIndent * level + 20.dp).toPx()
    for (level in 0 until outline.depth) {
        val last = level == outline.depth - 1
        if (outline.continues[level]) {
            drawLine(color, Offset(x(level), 0f), Offset(x(level), size.height), stroke)
        } else if (last) {
            drawLine(color, Offset(x(level), 0f), Offset(x(level), center), stroke)
        }
        if (last) drawLine(color, Offset(x(level), center), Offset(x(level + 1) - 14.dp.toPx(), center), stroke)
    }
    if (outline.hasChildrenBelow) {
        drawLine(color, Offset(x(outline.depth), center + 12.dp.toPx()), Offset(x(outline.depth), size.height), stroke)
    }
}
private val CardPadding = 8.dp

/**
 * The priority's letter (C, H, M or L), then the title in the tab's style (a critical item red, a
 * done one struck through), then the tags, smaller, wrapping on after it.
 */
@Composable
private fun CardTitle(type: ItemType, text: CardText, tags: List<TagEntity>, small: Boolean = false) {
    val titleStyle = itemTextStyle(type, if (small) MaterialTheme.typography.titleSmall else MaterialTheme.typography.titleMedium)
    val decoration = TextDecoration.combine(listOfNotNull(titleStyle.textDecoration, TextDecoration.LineThrough.takeIf { text.done }))
    val tagStyle = SpanStyle(
        color = MaterialTheme.colorScheme.tertiary,
        fontSize = MaterialTheme.typography.labelMedium.fontSize,
        fontWeight = FontWeight.Medium,
        fontStyle = FontStyle.Normal,
        textDecoration = TextDecoration.None,
    )
    val priority = text.priority
    Text(
        buildAnnotatedString {
            if (text.kind != null) {
                appendInlineContent(KindKey, text.kind.label)
                append(" ")
            }
            if (priority != null) {
                appendInlineContent(PriorityKey, priority.label)
                append(" ")
            }
            withStyle(SpanStyle(textDecoration = decoration)) { append(text.title) }
            tags.forEach { tag ->
                append("  ")
                // Each tag stays whole on one line.
                withStyle(tagStyle) { append(tag.label().replace(" ", "\u00A0")) }
            }
        },
        style = titleStyle.copy(textDecoration = null),
        color = if (text.emphasis) MaterialTheme.colorScheme.error else titleStyle.color.takeOrElse { MaterialTheme.colorScheme.onSurface },
        maxLines = 3,
        overflow = TextOverflow.Ellipsis,
        inlineContent = buildMap {
            if (priority != null) {
                put(PriorityKey, InlineTextContent(Placeholder(20.sp, 18.sp, PlaceholderVerticalAlign.TextCenter)) { PriorityLetter(priority, text.done) })
            }
            text.kind?.let { kind ->
                put(KindKey, InlineTextContent(Placeholder(18.sp, 18.sp, PlaceholderVerticalAlign.TextCenter)) { KindIcon(kind, size = 18.dp) })
            }
        },
    )
}

private const val PriorityKey = "priority"
private const val KindKey = "kind"

/** The priority's first letter on a tint of its color. */
@Composable
private fun PriorityLetter(priority: Priority, done: Boolean) {
    val color = priorityColor(priority).copy(alpha = if (done) 0.5f else 1f)
    Box(
        Modifier
            .fillMaxSize()
            .padding(end = 2.dp)
            .background(color.copy(alpha = 0.14f), RoundedCornerShape(5.dp))
            .clearAndSetSemantics { contentDescription = "${priority.label} priority" },
        contentAlignment = Alignment.Center,
    ) {
        Text(priority.label.take(1), style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold, color = color)
    }
}

/**
 * The card's small facts in one wrapping line, then, when the item has links, a button with their
 * count that shows or hides them.
 */
@Composable
private fun MetaRow(meta: List<String>, linkCount: Int, showLinks: Boolean, onToggleLinks: () -> Unit) {
    if (meta.isEmpty() && linkCount == 0) return
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
        itemVerticalAlignment = Alignment.CenterVertically,
    ) {
        if (meta.isNotEmpty()) {
            Text(
                meta.joinToString("  ·  "),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (linkCount > 0) {
            val colors = MaterialTheme.colorScheme
            val color = if (showLinks) colors.onPrimaryContainer else colors.primary
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(3.dp),
                modifier = Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .background(if (showLinks) colors.primaryContainer else colors.primary.copy(alpha = 0.08f))
                    .clickable(onClickLabel = if (showLinks) "Hide links" else "Show links", onClick = onToggleLinks)
                    .semantics(mergeDescendants = true) { contentDescription = if (linkCount == 1) "1 link" else "$linkCount links" }
                    .padding(horizontal = 6.dp, vertical = 2.dp),
            ) {
                Icon(painterResource(R.drawable.ic_link), contentDescription = null, tint = color, modifier = Modifier.size(14.dp))
                Text("$linkCount", style = MaterialTheme.typography.labelMedium, color = color)
                Icon(
                    painterResource(if (showLinks) R.drawable.ic_expand_less else R.drawable.ic_expand_more),
                    contentDescription = null,
                    tint = color,
                    modifier = Modifier.size(14.dp),
                )
            }
        }
    }
}

/** An item's links, one line per tab in the user's tab order: the tab's name, then its items, each in its tab's style. */
@Composable
fun LinkLines(links: List<ItemIndexEntry>, maxLines: Int = 2) {
    val styles = LocalItemStyles.current
    val dark = isDarkSurface()
    LocalTabOrder.current.forEach { tab ->
        val group = links.filter { it.type.tab == tab }
        if (group.isNotEmpty()) {
            Text(
                buildAnnotatedString {
                    // The tab's name in the tab's color, its items quieter, each in its tab's style.
                    withStyle(styles[tab].toSpanStyle(dark).merge(SpanStyle(color = tabAccent(tab)))) { append("${tab.tabLabel}: ") }
                    // Blocks of the same name in different schedules are told apart by their schedule.
                    val repeated = group.groupingBy { it.type to it.title }.eachCount().filterValues { it > 1 }.keys
                    group.forEachIndexed { index, entry ->
                        if (index > 0) append(" · ")
                        val label = linkLabel(entry).let { if (entry.type == ItemType.BLOCK && (entry.type to entry.title) in repeated) "$it (${entry.subtitle})" else it }
                        withStyle(styles[entry.type].toSpanStyle(dark)) { append(label) }
                    }
                },
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = maxLines,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

private fun linkLabel(entry: ItemIndexEntry): String {
    val title = entry.title.let { if (it.length > 40) it.take(39) + "…" else it }
    return if (entry.type == ItemType.CHAPTER) "$title (${entry.subtitle})" else title
}
