package com.example.xcommandcenter.ui.idea

import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.selection.selectable
import androidx.compose.material3.RadioButton
import androidx.compose.ui.platform.LocalContext
import androidx.compose.runtime.LaunchedEffect
import android.widget.Toast
import com.example.xcommandcenter.ui.revise.RevisionMenuItem
import com.example.xcommandcenter.ui.revise.rememberRevisionToggle
import com.example.xcommandcenter.ui.common.XLSX_MIME
import androidx.compose.material3.DropdownMenuItem
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.xcommandcenter.R
import com.example.xcommandcenter.data.entity.IdeaEntity
import com.example.xcommandcenter.domain.IdeaKind
import com.example.xcommandcenter.domain.ItemRef
import com.example.xcommandcenter.domain.ItemType
import com.example.xcommandcenter.domain.PlanTree
import com.example.xcommandcenter.ui.AppViewModelProvider
import com.example.xcommandcenter.ui.common.DetailScaffold
import com.example.xcommandcenter.ui.common.KindIcon
import com.example.xcommandcenter.ui.common.ImagesSection
import com.example.xcommandcenter.ui.common.LinkedItemsSection
import com.example.xcommandcenter.ui.common.LinksInText
import com.example.xcommandcenter.ui.common.ListEditor
import com.example.xcommandcenter.ui.common.PriorityField
import com.example.xcommandcenter.ui.common.RemindersSection
import com.example.xcommandcenter.ui.common.SectionTitle
import com.example.xcommandcenter.ui.common.TagsSection
import com.example.xcommandcenter.ui.common.LevelSection
import com.example.xcommandcenter.ui.common.clearListItemColors
import com.example.xcommandcenter.ui.common.kindColor

@Composable
fun IdeaDetailScreen(
    onBack: () -> Unit,
    onOpen: (ItemRef) -> Unit,
    onCreateChild: (parentId: Long) -> Unit,
    onTurnedIntoNote: (ItemRef) -> Unit = {},
    viewModel: IdeaDetailViewModel = viewModel(factory = AppViewModelProvider.Factory),
) {
    val id by viewModel.itemId.collectAsStateWithLifecycle()
    val all by viewModel.allIdeas.collectAsStateWithLifecycle()
    val idea = viewModel.idea
    val terms by viewModel.terms.collectAsStateWithLifecycle()
    var choosingParent by rememberSaveable { mutableStateOf(false) }
    var addingExisting by rememberSaveable { mutableStateOf(false) }
    val parent = all.firstOrNull { it.id == idea.parentId }
    val children = if (id == 0L) emptyList() else all.filter { it.parentId == id }
    var turningIntoNote by rememberSaveable { mutableStateOf(false) }
    val revision = rememberRevisionToggle()
    val context = LocalContext.current
    LaunchedEffect(viewModel.turnedInto) {
        viewModel.turnedInto?.let { note ->
            // A toast, as the note's page replaces this one.
            viewModel.turnedMessage?.let { Toast.makeText(context, it, Toast.LENGTH_LONG).show() }
            onTurnedIntoNote(note)
        }
    }
    // The idea, everything under it and the links between them, as a file (§2.78).
    val exportLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(XLSX_MIME)) { uri ->
        uri?.let(viewModel::exportNetwork)
    }

    DetailScaffold(
        title = if (id == 0L) "New ${idea.kind.label.lowercase()}" else idea.kind.label,
        viewModel = viewModel,
        onBack = onBack,
        onSave = viewModel::save,
        onDelete = if (id == 0L) null else viewModel::delete,
        deleteWarning = viewModel.belowCount().let { below ->
            when (below) {
                0 -> "All of its links are removed."
                1 -> "It has 1 idea under it: move just this one to the bin (that idea moves up one level), or both. All of their links are removed."
                else -> "It has $below ideas under it: move just this one to the bin (they move up one level), or all of them. All of their links are removed."
            }
        },
        deleteMore = viewModel.belowCount().takeIf { it > 0 }?.let { below ->
            (if (below == 1) "Move it and the idea under it" else "Move it and the $below under it") to viewModel::deleteWithBelow
        },
        actions = {
            if (id != 0L) {
                IconButton(onClick = viewModel::toggleStar) {
                    Icon(
                        painterResource(if (viewModel.starred) R.drawable.ic_star else R.drawable.ic_star_outline),
                        contentDescription = if (viewModel.starred) "Unstar" else "Star",
                    )
                }
            }
        },
        menu = if (id == 0L) null else { close ->
            DropdownMenuItem(
                text = { Text("Export this network") },
                onClick = { close(); exportLauncher.launch(viewModel.networkFileName()) },
            )
            DropdownMenuItem(text = { Text("Turn into note") }, onClick = { close(); turningIntoNote = true })
            RevisionMenuItem(revision, ItemRef(ItemType.IDEA, id), idea.title, close)
        },
    ) {
        SectionTitle("Kind")
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            IdeaKind.entries.forEach { kind ->
                FilterChip(
                    selected = idea.kind == kind,
                    onClick = { viewModel.update { it.copy(kind = kind) } },
                    label = { Text(kind.label) },
                    leadingIcon = { KindIcon(kind, size = 18.dp) },
                    colors = FilterChipDefaults.filterChipColors(selectedContainerColor = kindColor(kind).copy(alpha = 0.18f)),
                )
            }
        }
        KindDefinition(idea.kind, terms.of(idea.kind))
        OutlinedTextField(
            value = idea.title,
            onValueChange = { v -> viewModel.update { it.copy(title = v) } },
            label = { Text(idea.kind.label) },
            modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
            value = idea.body,
            onValueChange = { v -> viewModel.update { it.copy(body = v) } },
            label = { Text("Explanation (optional)") },
            modifier = Modifier.fillMaxWidth(),
        )
        LinksInText(idea.body)
        ListEditor(
            title = "List",
            lines = viewModel.list,
            checkable = false,
            onAdd = viewModel::addListItem,
            onUpdate = viewModel::updateListItem,
            onRemove = viewModel::removeListItem,
            onMove = viewModel::moveListItem,
        )

        SectionTitle("Under")
        Row(verticalAlignment = Alignment.CenterVertically) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .weight(1f)
                    .then(if (parent != null) Modifier.clickable { onOpen(ItemRef(ItemType.IDEA, parent.id)) } else Modifier),
            ) {
                if (parent != null) {
                    KindIcon(parent.kind)
                    Spacer(Modifier.width(8.dp))
                }
                Text(
                    parent?.title ?: "Nothing (top level)",
                    style = MaterialTheme.typography.bodyLarge,
                    color = if (parent != null) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                )
            }
            OutlinedButton(onClick = { choosingParent = true }) { Text("Change") }
        }

        if (id != 0L) {
            SectionTitle("Under this")
            Card(Modifier.fillMaxWidth()) {
                if (children.isEmpty()) Text("Nothing yet.", modifier = Modifier.padding(16.dp))
                children.forEach { child ->
                    ListItem(
                        colors = clearListItemColors(),
                        leadingContent = { KindIcon(child.kind) },
                        headlineContent = { Text(child.title) },
                        modifier = Modifier.clickable { onOpen(ItemRef(ItemType.IDEA, child.id)) },
                    )
                }
                FlowRow(modifier = Modifier.padding(horizontal = 8.dp)) {
                    TextButton(onClick = { onCreateChild(id) }) { Text("New idea under this") }
                    TextButton(onClick = { addingExisting = true }) { Text("Add existing ideas") }
                }
            }
        }

        PriorityField(idea.priority) { p -> viewModel.update { it.copy(priority = p) } }
        RemindersSection(viewModel)
        ImagesSection(viewModel)
        TagsSection(viewModel)
        LevelSection(viewModel)
        LinkedItemsSection(viewModel, onOpen)
    }

    if (addingExisting) {
        // Not this idea or anything above it (that would make a loop), nor what is already under it.
        val above = generateSequence(idea.parentId) { pid -> all.firstOrNull { it.id == pid }?.parentId }.toSet()
        val stored = all.firstOrNull { it.id == id }?.parentId
        val aboveStored = generateSequence(stored) { pid -> all.firstOrNull { it.id == pid }?.parentId }.toSet()
        ExistingIdeasPicker(
            all = all,
            excluded = above + aboveStored + id + children.map { it.id },
            onAdd = { ids ->
                viewModel.addUnder(ids)
                addingExisting = false
            },
            onDismiss = { addingExisting = false },
        )
    }

    if (choosingParent) {
        IdeaPlacePicker(
            title = "Under",
            all = all,
            // An idea can't go under itself or anything below it.
            excluded = if (id == 0L) emptySet() else PlanTree.subtreeIds(id, all, { it.id }, { it.parentId }),
            onPick = { parentId ->
                viewModel.update { it.copy(parentId = parentId) }
                choosingParent = false
            },
            onDismiss = { choosingParent = false },
        )
    }

    if (turningIntoNote) {
        // Where the ideas under it go (§2.85): an indented list in the note's text, or its List.
        var asList by rememberSaveable { mutableStateOf(false) }
        AlertDialog(
            onDismissRequest = { turningIntoNote = false },
            title = { Text("Turn into note") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        "The idea becomes a note, taking its links, tags and reminders with it; its explanation becomes the note's text and its list the note's list." +
                            if (children.isNotEmpty()) " The ideas under it become a list in the note and go to the recycle bin." else "",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    if (children.isNotEmpty()) {
                        Text("Put the ideas under it", style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(top = 8.dp))
                        ChoiceRow("In the note's text, as an indented list", !asList) { asList = false }
                        ChoiceRow("In the note's List", asList) { asList = true }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { turningIntoNote = false; viewModel.turnIntoNote(asList) }) { Text("Turn into note") } },
            dismissButton = { TextButton(onClick = { turningIntoNote = false }) { Text("Cancel") } },
        )
    }
}

/** The kind's definition under the picker, so the choice is easy to make. */
@Composable
fun KindDefinition(kind: IdeaKind, definition: String) {
    val color = kindColor(kind)
    Surface(shape = RoundedCornerShape(10.dp), color = color.copy(alpha = 0.10f), modifier = Modifier.fillMaxWidth()) {
        Row(Modifier.padding(10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Icon(painterResource(R.drawable.ic_info), contentDescription = null, tint = color, modifier = Modifier.size(18.dp))
            Text(
                buildAnnotatedString {
                    withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append(kind.label + ": ") }
                    append(definition)
                },
                style = MaterialTheme.typography.bodyMedium,
            )
        }
    }
}

/**
 * Picks ideas that already exist to put under this one. Each shows where it is now; the ideas
 * under a picked one come along with it.
 */
@Composable
private fun ExistingIdeasPicker(all: List<IdeaEntity>, excluded: Set<Long>, onAdd: (List<Long>) -> Unit, onDismiss: () -> Unit) {
    val byId = all.associateBy { it.id }
    val options = PlanTree.flatten(all, { it.id }, { it.parentId }).map { it.node }.filter { it.id !in excluded }
    var picked by remember { mutableStateOf(listOf<Long>()) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Add existing ideas") },
        text = {
            if (options.isEmpty()) {
                Text("Every other idea is already under this one or above it.")
            } else {
                LazyColumn(Modifier.heightIn(max = 420.dp)) {
                    items(options, key = { it.id }) { option ->
                        val checked = option.id in picked
                        val toggle = { picked = if (checked) picked - option.id else picked + option.id }
                        ListItem(
                            colors = clearListItemColors(),
                            leadingContent = { KindIcon(option.kind) },
                            headlineContent = { Text(option.title) },
                            supportingContent = { Text(option.parentId?.let { byId[it] }?.let { "Now under ${it.title}" } ?: "Now top level") },
                            trailingContent = { Checkbox(checked = checked, onCheckedChange = { toggle() }) },
                            modifier = Modifier.clickable { toggle() },
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onAdd(picked) }, enabled = picked.isNotEmpty()) {
                Text(if (picked.size > 1) "Add ${picked.size}" else "Add")
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

/** One choice in the Turn into note dialog: a radio button and its label, the whole row tappable. */
@Composable
private fun ChoiceRow(label: String, selected: Boolean, onClick: () -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth().selectable(selected = selected, onClick = onClick, role = Role.RadioButton),
    ) {
        RadioButton(selected = selected, onClick = null)
        Spacer(Modifier.width(8.dp))
        Text(label, style = MaterialTheme.typography.bodyMedium)
    }
}
