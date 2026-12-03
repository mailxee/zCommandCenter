package com.example.xcommandcenter.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.xcommandcenter.R
import com.example.xcommandcenter.data.bin.RecycleBin
import com.example.xcommandcenter.data.entity.BinEntryEntity
import com.example.xcommandcenter.data.prefs.BinPrefsRepository
import com.example.xcommandcenter.ui.AppViewModelProvider
import com.example.xcommandcenter.ui.common.tabAccent
import com.example.xcommandcenter.ui.common.tabIcon
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

class BinViewModel(private val bin: RecycleBin, private val prefs: BinPrefsRepository) : ViewModel() {
    val entries: StateFlow<List<BinEntryEntity>?> = bin.entries.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
    val days: StateFlow<Int> = prefs.days.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), BinPrefsRepository.DEFAULT_DAYS)

    /** What a restore said, for a snackbar. */
    var message by mutableStateOf<String?>(null)
        private set

    init {
        viewModelScope.launch { bin.purge() }
    }

    fun setDays(days: Int) {
        viewModelScope.launch {
            prefs.setDays(days)
            bin.purge()
        }
    }

    fun restore(entry: BinEntryEntity) {
        viewModelScope.launch {
            message = try {
                bin.restore(entry.id)
                "Put back: ${entry.title}"
            } catch (e: RecycleBin.RestoreException) {
                "Couldn't put it back. ${e.message}"
            }
        }
    }

    fun deleteForever(entry: BinEntryEntity) {
        viewModelScope.launch { bin.deleteForever(entry.id) }
    }

    fun empty() {
        viewModelScope.launch { bin.empty() }
    }

    fun messageShown() {
        message = null
    }
}

/** Settings › Recycle bin (§2.83): what was deleted, newest first, to put back or delete for good. */
@Composable
fun BinScreen(onBack: () -> Unit, viewModel: BinViewModel = viewModel(factory = AppViewModelProvider.Factory)) {
    val entries by viewModel.entries.collectAsStateWithLifecycle()
    val days by viewModel.days.collectAsStateWithLifecycle()
    var confirmEmpty by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf<BinEntryEntity?>(null) }
    val snackbar = remember { SnackbarHostState() }
    viewModel.message?.let { text ->
        LaunchedEffect(text) {
            snackbar.showSnackbar(text, withDismissAction = true)
            viewModel.messageShown()
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Recycle bin") },
                navigationIcon = { IconButton(onClick = onBack) { Icon(painterResource(R.drawable.ic_arrow_back), contentDescription = "Back") } },
                actions = {
                    if (!entries.isNullOrEmpty()) TextButton(onClick = { confirmEmpty = true }) { Text("Empty bin") }
                },
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            item {
                Text(
                    "Deleted items stay here for ${daysText(days)}, then go for good. Putting one back brings back its links, tags and reminders.",
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
            item { BinDaysPicker(days, viewModel::setDays) }
            val list = entries
            if (list != null && list.isEmpty()) {
                item {
                    Text("The bin is empty.", style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 24.dp))
                }
            }
            items(list.orEmpty(), key = { it.id }) { entry ->
                BinRow(entry, days, onRestore = { viewModel.restore(entry) }, onDelete = { confirmDelete = entry })
            }
        }
    }

    if (confirmEmpty) {
        AlertDialog(
            onDismissRequest = { confirmEmpty = false },
            title = { Text("Empty the recycle bin?") },
            text = { Text("Everything in it is deleted for good. This can't be undone.") },
            confirmButton = { TextButton(onClick = { confirmEmpty = false; viewModel.empty() }) { Text("Empty bin") } },
            dismissButton = { TextButton(onClick = { confirmEmpty = false }) { Text("Cancel") } },
        )
    }
    confirmDelete?.let { entry ->
        AlertDialog(
            onDismissRequest = { confirmDelete = null },
            title = { Text("Delete for good?") },
            text = { Text("\"${entry.title}\" is deleted for good. This can't be undone.") },
            confirmButton = { TextButton(onClick = { confirmDelete = null; viewModel.deleteForever(entry) }) { Text("Delete for good") } },
            dismissButton = { TextButton(onClick = { confirmDelete = null }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun BinRow(entry: BinEntryEntity, days: Int, onRestore: () -> Unit, onDelete: () -> Unit) {
    val left = ((entry.deletedAt + days * DAY - System.currentTimeMillis()) / DAY).coerceAtLeast(0) + 1
    Card(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(start = 12.dp, top = 8.dp, bottom = 8.dp, end = 4.dp)) {
            Icon(painterResource(tabIcon(entry.type)), contentDescription = entry.type.singular, tint = tabAccent(entry.type))
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(entry.title, style = MaterialTheme.typography.bodyLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
                val with = if (entry.count > 1) " · ${entry.count} items" else ""
                Text(
                    "${entry.type.singular}$with · deleted ${dateText(entry.deletedAt)} · ${if (left == 1L) "1 day" else "$left days"} left",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            TextButton(onClick = onRestore) { Text("Restore") }
            IconButton(onClick = onDelete) { Icon(painterResource(R.drawable.ic_delete), contentDescription = "Delete for good") }
        }
    }
}

/** "Keep deleted items for": one of [BinPrefsRepository.CHOICES]. Also in Settings. */
@Composable
fun BinDaysPicker(days: Int, onPick: (Int) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
        Text("Keep deleted items for", style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
        Box {
            TextButton(onClick = { open = true }) { Text("${daysText(days)} ▾") }
            DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
                BinPrefsRepository.CHOICES.forEach { n ->
                    DropdownMenuItem(text = { Text(daysText(n)) }, onClick = { open = false; onPick(n) })
                }
            }
        }
    }
}

private fun daysText(n: Int) = when (n) {
    1 -> "1 day"
    365 -> "1 year"
    else -> "$n days"
}

private fun dateText(millis: Long): String =
    DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).format(Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault()))

private const val DAY = 24L * 60 * 60 * 1000
