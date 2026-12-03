package com.example.xcommandcenter.ui.revise

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.example.xcommandcenter.data.repository.RevisionRepository
import com.example.xcommandcenter.domain.ItemRef
import com.example.xcommandcenter.domain.ItemType
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** Adding an idea, with or without what is under it, or a note to revision: what the dialog asks. */
data class RevisionAsk(val ref: ItemRef, val title: String, val below: Int)

/**
 * Putting items in and out of revision (§2.86), for a page's ⋮ and a card's long-press menu: which
 * items are set roots, the question to ask before adding one, and the change itself.
 */
class RevisionToggle(private val repo: RevisionRepository, private val scope: CoroutineScope) {
    /** Every set's root, so a menu can say Add or Remove. */
    val roots: StateFlow<Map<ItemRef, Long>> = repo.observeSets()
        .map { sets -> sets.associate { ItemRef(it.set.type, it.set.itemId) to it.set.id } }
        .stateIn(scope, SharingStarted.Eagerly, emptyMap())

    var ask by mutableStateOf<RevisionAsk?>(null)
        private set

    /** Set when something was added or removed, for a short message. */
    var done by mutableStateOf<String?>(null)

    /** An idea with ideas under it asks whether to take them too; anything else is added at once. */
    fun add(ref: ItemRef, title: String) {
        scope.launch {
            val below = if (ref.type == ItemType.IDEA) repo.countFor(ref, includeBelow = true) - 1 else 0
            if (below > 0) ask = RevisionAsk(ref, title, below) else confirm(ref, includeBelow = false)
        }
    }

    fun confirm(ref: ItemRef, includeBelow: Boolean) {
        ask = null
        scope.launch {
            repo.addSet(ref, includeBelow)
            done = "Added to revision"
        }
    }

    fun cancel() {
        ask = null
    }

    fun remove(ref: ItemRef) {
        val id = roots.value[ref] ?: return
        scope.launch {
            repo.removeSet(id)
            done = "Removed from revision"
        }
    }

    /** The menu entry's label and action for [ref]. */
    fun label(ref: ItemRef) = if (ref in roots.value) "Remove from revision" else "Add to revision"

    fun toggle(ref: ItemRef, title: String) = if (ref in roots.value) remove(ref) else add(ref, title)
}

/** For a page: its own [RevisionToggle]. */
class RevisionToggleViewModel(repo: RevisionRepository) : ViewModel() {
    val toggle = RevisionToggle(repo, viewModelScope)
}

/** Asks whether the ideas under an idea come into revision with it. */
@Composable
fun AddToRevisionDialog(toggle: RevisionToggle) {
    val ask = toggle.ask ?: return
    var below by remember(ask) { mutableStateOf(true) }
    AlertDialog(
        onDismissRequest = toggle::cancel,
        title = { Text("Add to revision") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("“${ask.title}” is revised idea by idea, with new ones coming in a few a day.")
                Row(
                    Modifier.fillMaxWidth().clickable { below = !below }.padding(vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(if (ask.below == 1) "Include the idea under it" else "Include the ${ask.below} ideas under it")
                        Text(
                            "Ideas added under it later come in too.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Switch(checked = below, onCheckedChange = null)
                }
            }
        },
        confirmButton = { TextButton(onClick = { toggle.confirm(ask.ref, below) }) { Text("Add") } },
        dismissButton = { TextButton(onClick = toggle::cancel) { Text("Cancel") } },
    )
}

/** A page's revision toggle, with its dialog and a toast when something changed. */
@Composable
fun rememberRevisionToggle(): RevisionToggle {
    val toggle = androidx.lifecycle.viewmodel.compose.viewModel<RevisionToggleViewModel>(factory = com.example.xcommandcenter.ui.AppViewModelProvider.Factory).toggle
    val context = androidx.compose.ui.platform.LocalContext.current
    toggle.done?.let { text ->
        androidx.compose.runtime.LaunchedEffect(text) {
            android.widget.Toast.makeText(context, text, android.widget.Toast.LENGTH_SHORT).show()
            toggle.done = null
        }
    }
    AddToRevisionDialog(toggle)
    return toggle
}

/** The ⋮ entry that puts [ref] into revision or takes it out. */
@Composable
fun RevisionMenuItem(toggle: RevisionToggle, ref: ItemRef, title: String, close: () -> Unit) {
    val roots by toggle.roots.collectAsStateWithLifecycle()
    androidx.compose.material3.DropdownMenuItem(
        text = { Text(if (ref in roots) "Remove from revision" else "Add to revision") },
        onClick = { close(); if (ref in roots) toggle.remove(ref) else toggle.add(ref, title) },
    )
}
