package com.example.xcommandcenter.ui.common

import androidx.compose.material3.DropdownMenu
import androidx.compose.foundation.layout.Box
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import com.example.xcommandcenter.R

/**
 * Frame shared by all detail screens: back, delete, save (stays) and save-and-close actions, a snackbar for the view
 * model's messages, and a scrolling column for the content. Navigates back once [closed], which a
 * successful save or a delete sets. Leaving with unsaved changes (back arrow or system back) asks
 * whether to save or discard them first.
 */
@Composable
fun DetailScaffold(
    title: String,
    viewModel: ItemDetailViewModel,
    onBack: () -> Unit,
    onSave: ((close: Boolean) -> Unit)?,
    onDelete: (() -> Unit)?,
    deleteWarning: String = "This also removes all of its links.",
    /** A second way to delete, offered beside the first in the confirmation: its button text and action. */
    deleteMore: Pair<String, () -> Unit>? = null,
    /** Extra actions in a ⋮ menu in the title bar, each given a way to close the menu; none without. */
    menu: (@Composable ColumnScope.(close: () -> Unit) -> Unit)? = null,
    /** Buttons in the title bar before the ⋮ menu, such as an idea's star. */
    actions: @Composable () -> Unit = {},
    content: @Composable ColumnScope.() -> Unit,
) {
    val snackbar = remember { SnackbarHostState() }
    var confirmDelete by rememberSaveable { mutableStateOf(false) }
    var confirmLeave by rememberSaveable { mutableStateOf(false) }
    val unsaved = onSave != null && viewModel.hasUnsavedChanges
    val leave = { if (unsaved) confirmLeave = true else onBack() }
    BackHandler(enabled = unsaved) { confirmLeave = true }

    LaunchedEffect(viewModel.closed) { if (viewModel.closed) onBack() }
    // Cleared only once shown: clearing first changes the key, which ends this effect and the snackbar.
    LaunchedEffect(viewModel.message) {
        viewModel.message?.let {
            snackbar.showSnackbar(it)
            viewModel.messageShown()
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(title, style = itemTextStyle(viewModel.type, LocalTextStyle.current)) },
                navigationIcon = {
                    IconButton(onClick = leave) {
                        Icon(painterResource(R.drawable.ic_arrow_back), contentDescription = "Back")
                    }
                },
                actions = {
                    actions()
                    if (menu != null) {
                        var open by remember { mutableStateOf(false) }
                        Box {
                            IconButton(onClick = { open = true }) {
                                Icon(painterResource(R.drawable.ic_more_vert), contentDescription = "More")
                            }
                            DropdownMenu(expanded = open, onDismissRequest = { open = false }) { menu { open = false } }
                        }
                    }
                    if (onDelete != null) {
                        IconButton(onClick = { confirmDelete = true }) {
                            Icon(painterResource(R.drawable.ic_delete), contentDescription = "Delete")
                        }
                    }
                    if (onSave != null) {
                        IconButton(onClick = { onSave(false) }) {
                            Icon(painterResource(R.drawable.ic_save), contentDescription = "Save")
                        }
                        IconButton(onClick = { onSave(true) }) {
                            Icon(painterResource(R.drawable.ic_check), contentDescription = "Save and close")
                        }
                    }
                },
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            content = content,
        )
    }

    if (confirmDelete && onDelete != null) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("Move to the recycle bin?") },
            text = { Text("$deleteWarning\n\nIt can be put back, with its links, from the recycle bin in Settings.") },
            confirmButton = {
                if (deleteMore == null) {
                    TextButton(onClick = { confirmDelete = false; onDelete() }) { Text("Move to bin") }
                } else {
                    // Stacked: two ways to delete, then Cancel.
                    Column(horizontalAlignment = Alignment.End) {
                        TextButton(onClick = { confirmDelete = false; onDelete() }) { Text("Move this one to bin") }
                        TextButton(onClick = { confirmDelete = false; deleteMore.second() }) { Text(deleteMore.first) }
                        TextButton(onClick = { confirmDelete = false }) { Text("Cancel") }
                    }
                }
            },
            dismissButton = if (deleteMore == null) ({ TextButton(onClick = { confirmDelete = false }) { Text("Cancel") } }) else null,
        )
    }

    if (confirmLeave && onSave != null) {
        AlertDialog(
            onDismissRequest = { confirmLeave = false },
            title = { Text("Unsaved changes") },
            text = { Text("Save your changes before leaving?") },
            // Save closes the screen once saved; if the form is invalid, its message shows and the screen stays.
            confirmButton = {
                TextButton(onClick = { confirmLeave = false; onSave(true) }) { Text("Save") }
            },
            dismissButton = {
                Row {
                    TextButton(onClick = { confirmLeave = false }) { Text("Keep editing") }
                    TextButton(onClick = { confirmLeave = false; onBack() }) { Text("Discard") }
                }
            },
        )
    }
}

/** An Excel workbook's MIME type, for the file pickers of export and import. */
const val XLSX_MIME = "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"

/** The type of a Word document (.docx), for picking an outline to import. */
const val DOCX_MIME = "application/vnd.openxmlformats-officedocument.wordprocessingml.document"

/** A Google Doc as Drive offers it to the file picker; read by asking Drive for it as [DOCX_MIME]. */
const val GOOGLE_DOC_MIME = "application/vnd.google-apps.document"
