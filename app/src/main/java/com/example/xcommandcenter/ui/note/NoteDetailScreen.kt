package com.example.xcommandcenter.ui.note

import android.widget.Toast
import com.example.xcommandcenter.domain.ItemType
import com.example.xcommandcenter.ui.revise.RevisionMenuItem
import com.example.xcommandcenter.ui.revise.rememberRevisionToggle
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Checkbox
import androidx.compose.ui.Alignment
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import com.example.xcommandcenter.domain.TextOutline
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.TextButton
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import com.example.xcommandcenter.R
import com.example.xcommandcenter.domain.IdeaKind
import com.example.xcommandcenter.ui.common.KindIcon
import com.example.xcommandcenter.ui.common.clearListItemColors
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.xcommandcenter.domain.ItemRef
import com.example.xcommandcenter.ui.AppViewModelProvider
import com.example.xcommandcenter.ui.common.DetailScaffold
import com.example.xcommandcenter.ui.common.ImagesSection
import com.example.xcommandcenter.ui.common.LinkedItemsSection
import com.example.xcommandcenter.ui.common.RemindersSection
import com.example.xcommandcenter.ui.common.LinksInText
import com.example.xcommandcenter.ui.common.ListEditor
import com.example.xcommandcenter.ui.common.PriorityField
import com.example.xcommandcenter.ui.common.TagsSection
import com.example.xcommandcenter.ui.common.LevelSection

@Composable
fun NoteDetailScreen(
    onBack: () -> Unit,
    onOpen: (ItemRef) -> Unit,
    onTurnedIntoIdea: (ItemRef) -> Unit = {},
    viewModel: NoteDetailViewModel = viewModel(factory = AppViewModelProvider.Factory),
) {
    val id by viewModel.itemId.collectAsStateWithLifecycle()
    val note = viewModel.note
    var choosingKind by rememberSaveable { mutableStateOf(false) }
    var listAsIdeas by rememberSaveable { mutableStateOf(true) }
    var textListsAsIdeas by rememberSaveable { mutableStateOf(true) }
    val revision = rememberRevisionToggle()
    val context = LocalContext.current
    LaunchedEffect(viewModel.turnedInto) {
        viewModel.turnedInto?.let { idea ->
            // A toast, as the idea's page replaces this one.
            viewModel.turnedMessage?.let { Toast.makeText(context, it, Toast.LENGTH_SHORT).show() }
            onTurnedIntoIdea(idea)
        }
    }

    DetailScaffold(
        title = if (id == 0L) "New note" else "Note",
        viewModel = viewModel,
        onBack = onBack,
        onSave = viewModel::save,
        onDelete = if (id == 0L) null else viewModel::delete,
        menu = if (id == 0L) null else { close ->
            RevisionMenuItem(revision, ItemRef(ItemType.NOTE, id), note.title.ifBlank { "This note" }, close)
        },
    ) {
        OutlinedTextField(
            value = note.title,
            onValueChange = { v -> viewModel.update { it.copy(title = v) } },
            label = { Text("Title (optional)") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
            value = note.body,
            onValueChange = { v -> viewModel.update { it.copy(body = v) } },
            label = { Text("Note") },
            modifier = Modifier.fillMaxWidth(),
        )
        LinksInText(note.body)
        ListEditor(
            title = "List",
            lines = viewModel.list,
            checkable = false,
            onAdd = viewModel::addListItem,
            onUpdate = viewModel::updateListItem,
            onRemove = viewModel::removeListItem,
            onMove = viewModel::moveListItem,
        )
        PriorityField(note.priority) { p -> viewModel.update { it.copy(priority = p) } }
        RemindersSection(viewModel)
        ImagesSection(viewModel)
        TagsSection(viewModel)
        LevelSection(viewModel)
        LinkedItemsSection(viewModel, onOpen)
        OutlinedButton(onClick = { choosingKind = true }) {
            Icon(painterResource(R.drawable.ic_idea), contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text("Turn into idea")
        }
    }

    if (choosingKind) {
        AlertDialog(
            onDismissRequest = { choosingKind = false },
            title = { Text("Turn into idea") },
            text = {
                // Lists can become ideas under the new idea (§2.82); asked only for lists the note has.
                val hasList = viewModel.list.any { it.text.isNotBlank() }
                val hasTextLists = TextOutline.hasPoints(note.body)
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    Text(
                        "The note becomes an idea on the Ideas tab, taking its links, tags and reminders with it. Its text becomes the explanation." +
                            if (hasList && !listAsIdeas) " Its list becomes the idea's list." else "",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    if (hasList) {
                        CheckRow("Make the list's items ideas under it", listAsIdeas) { listAsIdeas = it }
                    }
                    if (hasTextLists) {
                        CheckRow("Make the lists in the text ideas under it", textListsAsIdeas) { textListsAsIdeas = it }
                    }
                    Spacer(Modifier.height(8.dp))
                    Text("Choose its kind", style = MaterialTheme.typography.labelLarge)
                    IdeaKind.entries.forEach { kind ->
                        ListItem(
                            colors = clearListItemColors(),
                            leadingContent = { KindIcon(kind) },
                            headlineContent = { Text(kind.label) },
                            modifier = Modifier.clickable {
                                choosingKind = false
                                viewModel.turnIntoIdea(kind, listAsIdeas = hasList && listAsIdeas, textListsAsIdeas = hasTextLists && textListsAsIdeas)
                            },
                        )
                    }
                }
            },
            confirmButton = {},
            dismissButton = { TextButton(onClick = { choosingKind = false }) { Text("Cancel") } },
        )
    }
}

/** A choice in the Turn into idea dialog: a checkbox and its label, the whole row tappable. */
@Composable
private fun CheckRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().toggleable(value = checked, role = Role.Checkbox, onValueChange = onChange).padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Checkbox(checked = checked, onCheckedChange = null)
        Spacer(Modifier.width(12.dp))
        Text(label, style = MaterialTheme.typography.bodyMedium)
    }
}
