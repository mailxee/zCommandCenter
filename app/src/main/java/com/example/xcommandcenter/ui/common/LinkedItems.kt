package com.example.xcommandcenter.ui.common

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.takeOrElse
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.xcommandcenter.R
import com.example.xcommandcenter.data.entity.ItemIndexEntry
import com.example.xcommandcenter.data.entity.TreeNode
import com.example.xcommandcenter.domain.IdeaOutline
import com.example.xcommandcenter.domain.ItemRef
import com.example.xcommandcenter.domain.ItemType
import com.example.xcommandcenter.domain.LinkLabels
import com.example.xcommandcenter.domain.AppMode
import androidx.compose.foundation.layout.size
import com.example.xcommandcenter.ui.plan.CompletePlanDialog
import kotlinx.coroutines.flow.Flow

/** Secondary line for an entry: a chapter shows its book, books and quotes their author. */
fun ItemIndexEntry.describe(): String? = when (type) {
    ItemType.CHAPTER -> "Chapter in ${subtitle.orEmpty()}"
    else -> subtitle
}

/**
 * "Linked items" of a detail screen: labelled links first, grouped by their label as read from this
 * item ("Supported by"), then the rest grouped by tab. Each linked item is a card as in its own tab,
 * with the same checkbox or "today" chip, plus a button to remove the link; pressing and holding a
 * card changes its label. Also the link picker, which asks for a label once an item is chosen.
 */
@Composable
fun LinkedItemsSection(viewModel: ItemDetailViewModel, onOpen: (ItemRef) -> Unit) {
    HabitTimeDialog(viewModel.habitMarker)
    // Being under a plan isn't shown as a link (§2.106): a task's or habit's page has its Plan
    // section, and a plan's page its Tasks and Habits.
    val membership = membershipTabs(viewModel.type)
    val cards = viewModel.linkedCards.collectAsStateWithLifecycle().value.filter { it.ref.type !in membership }
    val readings by viewModel.linkLabels.collectAsStateWithLifecycle()
    val labels by viewModel.labels.collectAsStateWithLifecycle()
    val terms by viewModel.terms.collectAsStateWithLifecycle()
    val (mode, tabModes) = viewModel.modes.collectAsStateWithLifecycle().value
    // Items from the other mode end this item's network there; their groups say so with ⇄.
    fun crossing(group: List<ItemCardData>) = group.all { tabModes.isOtherMode(it.ref.type, mode) }
    var picking by rememberSaveable { mutableStateOf(false) }
    // The item whose link is being labelled: just picked (new) or held (existing).
    var labelling by remember { mutableStateOf<ItemIndexEntry?>(null) }
    var labellingNew by remember { mutableStateOf(false) }
    val saved = viewModel.itemId.collectAsState().value != 0L
    val selfName = viewModel.selfName

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Linked items", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
            TextButton(onClick = { picking = true }, enabled = saved) { Text("Add link") }
        }
        when {
            !saved -> HintText("Save this item to start linking it.")
            cards.isEmpty() -> HintText("Nothing linked yet.")
            else -> {
                val hold: (ItemCardData) -> Unit = { labelling = it.entry; labellingNew = false }
                // Labelled links, by label in the labels' order, then by which way they read.
                val labelled = cards.filter { it.ref in readings }
                labelled.groupBy { readings.getValue(it.ref).let { r -> r.label.id to (r.subject || r.label.symmetric) } }
                    .toList()
                    .sortedWith(compareBy({ (key, _) -> labels.indexOfFirst { it.id == key.first } }, { (key, _) -> !key.second }))
                    .forEach { (_, group) ->
                        val reading = readings.getValue(group.first().ref)
                        LabelHeading(reading.wording, contradiction = reading.label.key == LinkLabels.CONTRADICTS, other = mode.other.takeIf { crossing(group) })
                        group.forEach { card -> LinkedCard(card, viewModel, onOpen, onHold = hold) }
                    }
                ItemType.tabs.forEach { tab ->
                    val group = cards.filter { it.ref.type.tab == tab && it.ref !in readings }
                    if (group.isNotEmpty()) {
                        val labelStyle = itemTextStyle(tab, MaterialTheme.typography.labelLarge)
                        val other = if (crossing(group)) "  ⇄ ${mode.other.label}" else ""
                        Text(tab.tabLabel + other, style = labelStyle, color = labelStyle.color.takeOrElse { MaterialTheme.colorScheme.primary })
                        group.forEach { card -> LinkedCard(card, viewModel, onOpen, onHold = hold) }
                    }
                }
                if (labelled.isEmpty()) HintText("Tap the label button on a linked item to label its link.")
            }
        }
    }

    if (picking) {
        LinkPickerDialog(
            self = viewModel.ref,
            alreadyLinked = cards.map { it.ref }.toSet(),
            excludeTabs = membership,
            search = viewModel::searchLinkTargets,
            chapters = viewModel::chaptersOf,
            tree = viewModel::treeOf,
            onPick = { picking = false; labelling = it; labellingNew = true },
            onDismiss = { picking = false },
        )
    }
    labelling?.let { entry ->
        val current = readings[entry.ref]
        LinkLabelDialog(
            self = selfName,
            other = entry.title,
            labels = labels,
            initial = current?.let { LabelChoice(it.label.id, it.subject) },
            definition = { terms.ofLabel(it.id, it.key) },
            confirmLabel = if (labellingNew) "Link" else "Save",
            onConfirm = { choice ->
                viewModel.link(entry.ref, choice)
                labelling = null
            },
            onDismiss = { labelling = null },
        )
    }
    viewModel.linkedBlocked?.let {
        CompletePlanDialog(it, viewModel::completeLinkedWithSubplans, viewModel::dismissLinkedBlocked)
    }
}

/** The tabs whose links to an item of [type] mean being under a plan (§2.106). */
fun membershipTabs(type: ItemType): Set<ItemType> = when (type) {
    ItemType.TASK, ItemType.HABIT -> setOf(ItemType.PLAN)
    ItemType.PLAN -> setOf(ItemType.TASK, ItemType.HABIT)
    else -> emptySet()
}

/**
 * Items linked to something else shown on this page, such as a book's chapter: a [title], then the
 * cards with their usual controls. Links are added and removed on that item's own page.
 */
@Composable
fun LinkedCardsGroup(title: String, cards: List<ItemCardData>, viewModel: ItemDetailViewModel, onOpen: (ItemRef) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(title, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
        cards.forEach { card -> LinkedCard(card, viewModel, onOpen, removable = false) }
    }
}

/** A label's wording heading the links that carry it; a contradiction in the error colour. */
@Composable
private fun LabelHeading(wording: String, contradiction: Boolean, other: AppMode? = null) {
    val color = if (contradiction) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        Icon(painterResource(R.drawable.ic_label), contentDescription = null, tint = color, modifier = Modifier.size(14.dp))
        Text(
            wording.replaceFirstChar { it.uppercase() } + (other?.let { "  ⇄ ${it.label}" } ?: ""),
            style = MaterialTheme.typography.labelLarge,
            color = color,
        )
    }
}

/** [removable] offers a button that removes the link to this page's item; [onHold] changes its label. */
@Composable
private fun LinkedCard(
    card: ItemCardData,
    viewModel: ItemDetailViewModel,
    onOpen: (ItemRef) -> Unit,
    removable: Boolean = true,
    onHold: ((ItemCardData) -> Unit)? = null,
) {
    val control = card.control
    ItemCard(
        type = card.ref.type,
        text = card.text,
        links = card.links,
        onClick = { onOpen(card.ref) },
        onLongClick = onHold?.let { { it(card) } },
        longClickLabel = "Label this link",
        tags = card.tags,
        reminder = card.reminder,
        leading = when (control) {
            is CardControl.Task -> {
                { Checkbox(checked = control.completed, onCheckedChange = { viewModel.setLinkedTaskCompleted(card.ref.id, it) }) }
            }
            is CardControl.Plan -> {
                { Checkbox(checked = control.plan.completed, onCheckedChange = { viewModel.setLinkedPlanCompleted(control.plan, it) }, enabled = control.plan.role == null) }
            }
            else -> null
        },
        trailing = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (control is CardControl.Habit) {
                    HabitTodayButton(control.positive, control.markedToday) { viewModel.toggleLinkedHabitToday(card.ref.id) }
                }
                if (onHold != null) {
                    IconButton(onClick = { onHold(card) }) {
                        Icon(painterResource(R.drawable.ic_label), contentDescription = "Label this link", tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                if (removable) {
                    IconButton(onClick = { viewModel.unlink(card.ref) }) {
                        Icon(painterResource(R.drawable.ic_close), contentDescription = "Remove link")
                    }
                }
            }
        },
    )
}

@Composable
private fun HintText(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

/**
 * Two steps: choose a tab, then search and choose an item from it. Ideas and plans show as their
 * tree, top level first, each opening on demand; a search looks through all of them and shows the
 * hits with the items above them.
 */
@Composable
fun LinkPickerDialog(
    self: ItemRef,
    alreadyLinked: Set<ItemRef>,
    search: (ItemType, String) -> Flow<List<ItemIndexEntry>>,
    chapters: (bookId: Long) -> Flow<List<ItemIndexEntry>>,
    tree: (ItemType) -> Flow<List<TreeNode>>,
    onPick: (ItemIndexEntry) -> Unit,
    onDismiss: () -> Unit,
    /** Tabs not offered. */
    excludeTabs: Set<ItemType> = emptySet(),
    /** Starts in this tab, with no way to change it, under [onlyTitle]. */
    onlyTab: ItemType? = null,
    onlyTitle: String? = null,
) {
    var tab by rememberSaveable { mutableStateOf(onlyTab) }
    var query by rememberSaveable { mutableStateOf("") }
    // In the Books tab, the book picked first; its chapters (and the whole book) are then offered.
    var bookId by rememberSaveable { mutableStateOf<Long?>(null) }
    var bookTitle by rememberSaveable { mutableStateOf("") }
    val bookStep = bookId

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(onlyTitle ?: tab?.let { if (it == ItemType.BOOK) "Link a book or chapter" else "Link a ${it.singular.lowercase()}" } ?: "Link to which tab?")
        },
        text = {
            val selected = tab
            if (selected == null) {
                Column {
                    val hidden = LocalHiddenTabs.current
                    ItemType.tabs.filter { it !in hidden && it !in excludeTabs }.forEach { option ->
                        ListItem(
                            colors = clearListItemColors(),
                            headlineContent = { Text(option.tabLabel, style = itemTextStyle(option, LocalTextStyle.current)) },
                            modifier = Modifier.clickable { tab = option },
                        )
                    }
                }
            } else if (bookStep != null) {
                val found by remember(bookStep) { chapters(bookStep) }.collectAsState(initial = emptyList())
                val book = ItemIndexEntry(ItemType.BOOK, bookStep, bookTitle, null)
                val words = query.trim()
                val matches = found.filter { it.ref != self && it.title.contains(words, ignoreCase = true) }
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(bookTitle, style = itemTextStyle(ItemType.BOOK, MaterialTheme.typography.titleSmall), maxLines = 2, overflow = TextOverflow.Ellipsis)
                    if (found.size > 8 || words.isNotEmpty()) {
                        OutlinedTextField(
                            value = query,
                            onValueChange = { query = it },
                            label = { Text("Search chapters") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                    LazyColumn(Modifier.heightIn(max = 360.dp)) {
                        if (book.ref != self) {
                            item(key = "book") {
                                PickerRow("Whole book", "Links the book itself", book.ref in alreadyLinked, ItemType.BOOK) { onPick(book) }
                                HorizontalDivider()
                            }
                        }
                        if (found.isEmpty()) item(key = "none") { Text("This book has no chapters.", Modifier.padding(vertical = 12.dp)) }
                        else if (matches.isEmpty()) item(key = "none") { Text("No matches.", Modifier.padding(vertical = 12.dp)) }
                        items(matches, key = { "${it.type}-${it.id}" }) { entry ->
                            PickerRow(entry.title, null, entry.ref in alreadyLinked, ItemType.CHAPTER) { onPick(entry) }
                            HorizontalDivider()
                        }
                    }
                }
            } else if (selected == ItemType.IDEA || selected == ItemType.PLAN) {
                TreePickerStep(selected, self, alreadyLinked, query, { query = it }, search, tree, onPick)
            } else {
                val results by remember(selected, query) { search(selected, query) }.collectAsState(initial = emptyList())
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = query,
                        onValueChange = { query = it },
                        label = { Text("Search by title") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    // A book is picked to show its chapters, so the book this page is about stays on the list.
                    val candidates = results.filter { it.ref != self || selected == ItemType.BOOK }
                    if (candidates.isEmpty()) Text("No matches.")
                    LazyColumn(Modifier.heightIn(max = 360.dp)) {
                        items(candidates, key = { "${it.type}-${it.id}" }) { entry ->
                            if (entry.type == ItemType.BOOK) {
                                // Opens the book's chapters; linking is done there, the whole book included.
                                PickerRow(entry.title, entry.describe(), linked = false, ItemType.BOOK, more = true) {
                                    bookId = entry.id
                                    bookTitle = entry.title
                                    query = ""
                                }
                            } else {
                                PickerRow(entry.title, entry.describe(), entry.ref in alreadyLinked, entry.type) { onPick(entry) }
                            }
                            HorizontalDivider()
                        }
                    }
                }
            }
        },
        confirmButton = {
            when {
                bookStep != null -> TextButton(onClick = { bookId = null; query = "" }) { Text("Back to books") }
                tab != null && onlyTab == null -> TextButton(onClick = { tab = null; query = "" }) { Text("Change tab") }
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

/** The ideas or plans as an outline: top level first, each node opened with its arrow. */
@Composable
private fun TreePickerStep(
    tab: ItemType,
    self: ItemRef,
    alreadyLinked: Set<ItemRef>,
    query: String,
    onQuery: (String) -> Unit,
    search: (ItemType, String) -> Flow<List<ItemIndexEntry>>,
    tree: (ItemType) -> Flow<List<TreeNode>>,
    onPick: (ItemIndexEntry) -> Unit,
) {
    // Everything in the tab, so a search can show the items above each hit; filtered here.
    val entries by remember(tab) { search(tab, "") }.collectAsState(initial = emptyList())
    val nodes by remember(tab) { tree(tab) }.collectAsState(initial = emptyList())
    var expanded by rememberSaveable(tab) { mutableStateOf(emptyList<Long>()) }
    val words = query.trim()
    val place = nodes.associateBy { it.id }
    val ordered = entries.sortedWith(compareBy({ place[it.id]?.sortOrder ?: 0 }, { it.title.lowercase() }))
    val rows = IdeaOutline.rows(
        nodes = ordered,
        id = { it.id },
        parentId = { place[it.id]?.parentId },
        // While searching every branch with a hit stays open.
        collapsed = if (words.isEmpty()) ordered.map { it.id }.toSet() - expanded.toSet() else emptySet(),
        narrowed = words.isNotEmpty(),
        hit = { it.title.contains(words, ignoreCase = true) },
    )
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(
            value = query,
            onValueChange = onQuery,
            label = { Text("Search all ${tab.tabLabel.lowercase()}") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        if (rows.isEmpty()) Text(if (words.isEmpty()) "Nothing here yet." else "No matches.")
        LazyColumn(Modifier.heightIn(max = 360.dp)) {
            items(rows, key = { it.node.id }) { row ->
                val entry = row.node
                val isSelf = entry.ref == self
                val open = !row.collapsed && row.childCount > 0
                PickerRow(
                    title = entry.title,
                    detail = listOfNotNull(
                        entry.describe().takeIf { tab == ItemType.IDEA },
                        "This one".takeIf { isSelf },
                    ).joinToString(" · ").ifEmpty { null },
                    linked = entry.ref in alreadyLinked,
                    type = entry.type,
                    enabled = !isSelf,
                    indent = row.depth,
                    toggle = if (row.childCount == 0 || words.isNotEmpty()) null else {
                        {
                            expanded = if (open) expanded - entry.id else expanded + entry.id
                        }
                    },
                    open = open,
                    childCount = row.childCount,
                ) { onPick(entry) }
                HorizontalDivider()
            }
        }
    }
}

/**
 * One choice in the link picker; [more] marks a book, which opens its chapters instead of linking.
 * In a tree, [indent] is the depth and [toggle] opens or closes the item's [childCount] children.
 */
@Composable
private fun PickerRow(
    title: String,
    detail: String?,
    linked: Boolean,
    type: ItemType,
    more: Boolean = false,
    enabled: Boolean = true,
    indent: Int = 0,
    toggle: (() -> Unit)? = null,
    open: Boolean = false,
    childCount: Int = 0,
    onClick: () -> Unit,
) {
    ListItem(
        colors = clearListItemColors(),
        headlineContent = {
            Text(title, style = itemTextStyle(type, LocalTextStyle.current), maxLines = 2, overflow = TextOverflow.Ellipsis)
        },
        supportingContent = {
            val lines = listOfNotNull(detail, if (linked) "Already linked" else null)
            if (lines.isNotEmpty()) Text(lines.joinToString(" · "))
        },
        trailingContent = when {
            more -> {
                { Icon(painterResource(R.drawable.ic_expand_more), contentDescription = "Show chapters", Modifier.rotate(-90f)) }
            }
            toggle != null -> {
                {
                    IconButton(onClick = toggle) {
                        Icon(
                            painterResource(if (open) R.drawable.ic_expand_less else R.drawable.ic_expand_more),
                            contentDescription = if (open) "Hide $childCount below" else "Show $childCount below",
                        )
                    }
                }
            }
            else -> null
        },
        modifier = Modifier
            .padding(start = (indent * 16).dp)
            .clickable(enabled = enabled && !linked, onClickLabel = if (more) "Show chapters" else "Link") { onClick() },
    )
}
