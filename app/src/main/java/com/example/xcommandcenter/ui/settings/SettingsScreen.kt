package com.example.xcommandcenter.ui.settings

import com.example.xcommandcenter.ui.common.XLSX_MIME
import com.example.xcommandcenter.data.backup.BackupWhat
import com.example.xcommandcenter.data.backup.CompleteBackup
import com.example.xcommandcenter.domain.BackupNames
import androidx.compose.material3.Switch
import com.example.xcommandcenter.ui.common.KindIcon
import com.example.xcommandcenter.domain.IdeaKind
import androidx.compose.foundation.layout.height
import com.example.xcommandcenter.domain.TabMode
import androidx.compose.material3.OutlinedTextField
import com.example.xcommandcenter.domain.LinkLabels
import com.example.xcommandcenter.data.entity.LinkLabelEntity
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.ui.Alignment
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.foundation.layout.Box
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import android.content.Context
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.material3.Tab
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.runtime.getValue
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import com.example.xcommandcenter.data.prefs.ReminderPrefsRepository
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.xcommandcenter.R
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.size
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import com.example.xcommandcenter.ui.common.tabIcon
import com.example.xcommandcenter.ui.common.tabAccent
import com.example.xcommandcenter.domain.LinkRoute
import com.example.xcommandcenter.data.entity.TagUsage
import com.example.xcommandcenter.domain.ItemType
import com.example.xcommandcenter.domain.TabOrder
import com.example.xcommandcenter.reminder.Notifications
import com.example.xcommandcenter.ui.AppViewModelProvider
import com.example.xcommandcenter.ui.common.DragHandle
import com.example.xcommandcenter.ui.common.LocalItemStyles
import com.example.xcommandcenter.ui.common.SectionTitle
import com.example.xcommandcenter.ui.common.clearListItemColors
import com.example.xcommandcenter.ui.common.itemTextStyle
import sh.calvin.reorderable.ReorderableColumn

/** The tabs of Settings (§2.104), in order. */
internal val SETTINGS_TABS = listOf("Tabs", "Tasks", "Links", "Data", "Connect")
private const val SETTINGS_UI = "settings_ui"
private const val LAST_TAB = "last_tab"

@Composable
fun SettingsScreen(
    onBack: () -> Unit,
    onTidy: () -> Unit = {},
    onGlossary: () -> Unit = {},
    onBin: () -> Unit = {},
    viewModel: SettingsViewModel = viewModel(factory = AppViewModelProvider.Factory),
    binViewModel: BinViewModel = viewModel(factory = AppViewModelProvider.Factory),
) {
    val order by viewModel.order.collectAsStateWithLifecycle()
    val tabModes by viewModel.tabModes.collectAsStateWithLifecycle()
    val hiddenTabs by viewModel.hiddenTabs.collectAsStateWithLifecycle()
    val tagUsage by viewModel.tagUsage.collectAsStateWithLifecycle()
    var deletingTag by remember { mutableStateOf<TagUsage?>(null) }
    val context = LocalContext.current
    val snackbar = remember { SnackbarHostState() }
    var confirmDelete by rememberSaveable { mutableStateOf(false) }
    var pendingImport by rememberSaveable { mutableStateOf<Uri?>(null) }
    var pendingRestore by rememberSaveable { mutableStateOf<Uri?>(null) }
    val saveCompleteLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(CompleteBackup.MIME)) { uri ->
        uri?.let(viewModel::saveComplete)
    }
    val restoreLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        pendingRestore = uri
    }
    // Cancelling the picker leaves the question open, so the restore isn't lost.
    val restoreImagesFolder = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { tree ->
        if (tree != null) viewModel.restoreWithImages(tree)
    }
    var editingStyle by rememberSaveable { mutableStateOf<String?>(null) }
    val exportLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(XLSX_MIME)) { uri ->
        uri?.let(viewModel::export)
    }
    // Some file pickers label .xlsx files as generic binary data, so accept that too.
    val importLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        pendingImport = uri
    }
    viewModel.message?.let { text ->
        LaunchedEffect(text) {
            snackbar.showSnackbar(text, withDismissAction = true, duration = SnackbarDuration.Long)
            viewModel.messageShown()
        }
    }
    // Settings opens on the tab used last (kept on this phone only).
    val uiPrefs = remember { context.getSharedPreferences(SETTINGS_UI, Context.MODE_PRIVATE) }
    var settingsTab by rememberSaveable { mutableIntStateOf(uiPrefs.getInt(LAST_TAB, 0).coerceIn(0, SETTINGS_TABS.lastIndex)) }
    LaunchedEffect(settingsTab) { uiPrefs.edit().putInt(LAST_TAB, settingsTab).apply() }
    var exactAllowed by remember { mutableStateOf(true) }
    var notificationsAllowed by remember { mutableStateOf(true) }
    // Permissions can change in system settings while we are away; re-check on return.
    LifecycleResumeEffect(Unit) {
        exactAllowed = viewModel.canScheduleExactReminders()
        notificationsAllowed = Notifications.hasPermission(context)
        onPauseOrDispose { }
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            TopAppBar(
                title = { Text("Settings") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(painterResource(R.drawable.ic_arrow_back), contentDescription = "Back")
                    }
                },
            )
        },
    ) { padding ->
      Column(Modifier.fillMaxSize().padding(padding)) {
        PrimaryTabRow(selectedTabIndex = settingsTab) {
            SETTINGS_TABS.forEachIndexed { i, name ->
                Tab(selected = settingsTab == i, onClick = { settingsTab = i }, text = { Text(name, maxLines = 1) })
            }
        }
        // Each tab scrolls by itself, starting at its top.
        key(settingsTab) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            when (settingsTab) {
            0 -> {
                SectionTitle("Tabs")
                Text(
                    "Drag tabs by their handle to change their order on the main screen. Tap a tab to give its items their own look; " +
                        "it is used wherever an item is shown, including where other tabs list it as linked. " +
                        "Do, Both or Think chooses which side of the app shows the tab. Untick a tab to hide it: its items stay, " +
                        "and still show where they are linked, but the tab leaves the main screen and the link picker.",
                    style = MaterialTheme.typography.bodyMedium,
                )
                val styles = LocalItemStyles.current
                Card(Modifier.fillMaxWidth()) {
                    // A local copy follows the drag; it is replaced when the stored order changes.
                    var tabs by remember(order) { mutableStateOf(order) }
                    ReorderableColumn(
                        list = tabs,
                        onSettle = { from, to ->
                            tabs = TabOrder.move(tabs, from, to)
                            viewModel.move(from, to)
                        },
                    ) { index, tab, _ ->
                        key(tab) {
                            ReorderableItem {
                                ListItem(
                                    colors = clearListItemColors(),
                                    headlineContent = { Text(tab.tabLabel, style = itemTextStyle(tab, LocalTextStyle.current)) },
                                    supportingContent = {
                                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                            Text(styles[tab].summary)
                                            val current = tabModes.of(tab)
                                            SingleChoiceSegmentedButtonRow(Modifier.width(186.dp).height(32.dp)) {
                                                TabMode.entries.forEachIndexed { i, option ->
                                                    SegmentedButton(
                                                        selected = current == option,
                                                        onClick = { viewModel.setTabMode(tab, option) },
                                                        shape = SegmentedButtonDefaults.itemShape(i, TabMode.entries.size),
                                                        icon = {},
                                                        modifier = Modifier.semantics { contentDescription = "${tab.tabLabel}: ${option.label}" },
                                                    ) { Text(option.label, style = MaterialTheme.typography.labelMedium, maxLines = 1) }
                                                }
                                            }
                                        }
                                    },
                                    leadingContent = {
                                        val shown = tab !in hiddenTabs
                                        Checkbox(
                                            checked = shown,
                                            onCheckedChange = { checked -> viewModel.setTabHidden(tab, !checked) },
                                            // The last tab shown stays: the main screen needs one.
                                            enabled = !shown || ItemType.tabs.any { it != tab && it !in hiddenTabs },
                                            modifier = Modifier.semantics { contentDescription = if (shown) "Hide ${tab.tabLabel}" else "Show ${tab.tabLabel}" },
                                        )
                                    },
                                    trailingContent = {
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            TextButton(onClick = { editingStyle = tab.name }) { Text("Style") }
                                            DragHandle(
                                                Modifier.draggableHandle(),
                                                onMoveUp = if (index > 0) ({ viewModel.move(index, index - 1) }) else null,
                                                onMoveDown = if (index < tabs.lastIndex) ({ viewModel.move(index, index + 1) }) else null,
                                            )
                                        }
                                    },
                                    modifier = Modifier.clickable { editingStyle = tab.name },
                                )
                            }
                        }
                    }
                }
                TextButton(onClick = viewModel::reset) { Text("Reset to default order") }

                SectionTitle("Tags")
                if (tagUsage.isEmpty()) {
                    Text("No tags yet. Add them on an item's page.", style = MaterialTheme.typography.bodyMedium)
                } else {
                    Text(
                        "Deleting a tag takes it off every item that has it. The items themselves are kept.",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    Card(Modifier.fillMaxWidth()) {
                        tagUsage.forEach { tag ->
                            key(tag.id) {
                                ListItem(
                                    colors = clearListItemColors(),
                                    headlineContent = { Text("#${tag.name}") },
                                    supportingContent = { Text(itemCount(tag.uses)) },
                                    trailingContent = {
                                        IconButton(onClick = { deletingTag = tag }) {
                                            Icon(painterResource(R.drawable.ic_delete), contentDescription = "Delete tag ${tag.name}")
                                        }
                                    },
                                )
                            }
                        }
                    }
                }

                SectionTitle("Glossary")
                Card(Modifier.fillMaxWidth().clickable(onClick = onGlossary)) {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(12.dp)) {
                        Icon(painterResource(R.drawable.ic_glossary), contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text("Glossary", style = MaterialTheme.typography.bodyLarge)
                            Text(
                                "What visions, beliefs, labels and the rest mean to you",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Text("Open", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                    }
                }
            }
            1 -> {
                SectionTitle("Reminders")
                Text(
                    if (notificationsAllowed) "Notifications are allowed."
                    else "Notifications are off, so reminders cannot be shown.",
                    style = MaterialTheme.typography.bodyMedium,
                )
                if (!notificationsAllowed) {
                    OutlinedButton(onClick = {
                        context.startActivity(
                            Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                                .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName),
                        )
                    }) { Text("Open notification settings") }
                }
                Text(
                    if (exactAllowed) "Reminders fire at the exact time you set."
                    else "Exact alarms are not allowed, so reminders may arrive a few minutes late.",
                    style = MaterialTheme.typography.bodyMedium,
                )
                if (!exactAllowed && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    OutlinedButton(onClick = {
                        context.startActivity(
                            Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, Uri.parse("package:${context.packageName}")),
                        )
                    }) { Text("Allow exact reminders") }
                }
                CarryOverSetting(viewModel)
                TaskArchiveSettings(viewModel)
            }
            2 -> {
                LinksSettings(viewModel, onTidy)
                LinkLabelsSettings(viewModel)
                MapLinesSettings(viewModel)
            }
            3 -> {
                DailyBackupSettings(viewModel)
                SectionTitle("Data")
                Text(
                    "Export saves your items to an Excel workbook you can read and edit: one sheet per tab, plus chapters, habit history, links, tags, website levels, reminders " +
                        "and these settings (tab order and item styles). " +
                        "Importing a workbook replaces all current data.",
                    style = MaterialTheme.typography.bodyMedium,
                )
                if (viewModel.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { exportLauncher.launch(viewModel.exportFileName()) }, enabled = !viewModel.busy) {
                        Text("Export to Excel")
                    }
                    OutlinedButton(onClick = { importLauncher.launch(arrayOf(XLSX_MIME, "application/octet-stream")) }, enabled = !viewModel.busy) {
                        Text("Import from Excel")
                    }
                }
                Text(
                    "A complete backup also keeps what the workbook doesn't: revision progress, the recycle bin, how each map is arranged, " +
                        "and every setting. It is one .zip file, for restoring this app, not for reading.",
                    style = MaterialTheme.typography.bodyMedium,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { saveCompleteLauncher.launch(viewModel.completeFileName()) }, enabled = !viewModel.busy) {
                        Text("Save complete backup")
                    }
                    OutlinedButton(onClick = { restoreLauncher.launch(arrayOf(CompleteBackup.MIME, "application/x-zip-compressed", "application/octet-stream")) }, enabled = !viewModel.busy) {
                        Text("Restore")
                    }
                }
                ImagesFolderSettings(viewModel)
                SectionTitle("Recycle bin")
                val binDays by binViewModel.days.collectAsStateWithLifecycle()
                val binEntries by binViewModel.entries.collectAsStateWithLifecycle()
                Card(Modifier.fillMaxWidth().clickable(onClick = onBin)) {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(12.dp)) {
                        Icon(painterResource(R.drawable.ic_delete), contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text("Recycle bin", style = MaterialTheme.typography.bodyLarge)
                            Text(
                                binEntries?.size?.let { if (it == 0) "Empty" else if (it == 1) "1 deleted item" else "$it deleted items" } ?: "",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Text("Open", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                    }
                }
                BinDaysPicker(binDays, binViewModel::setDays)
                Button(
                    onClick = { confirmDelete = true },
                    enabled = !viewModel.busy,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError,
                    ),
                ) { Text("Delete everything") }
            }
            else -> {
                DesktopSettings(viewModel)
                DataSharingSettings(viewModel)
            }
            }
        }
        }
      }
    }

    pendingRestore?.let { uri ->
        AlertDialog(
            onDismissRequest = { pendingRestore = null },
            title = { Text("Restore the complete backup?") },
            text = {
                Text(
                    "Everything in the app, every item and every setting, will be replaced by the backup. " +
                        "The daily backup's own settings stay as they are on this phone. " +
                        "Save a complete backup first if you want to keep the current data.",
                )
            },
            confirmButton = {
                TextButton(onClick = { pendingRestore = null; viewModel.startRestore(uri) }) { Text("Restore") }
            },
            dismissButton = { TextButton(onClick = { pendingRestore = null }) { Text("Cancel") } },
        )
    }

    viewModel.restoreImages?.let { (_, count) ->
        AlertDialog(
            onDismissRequest = viewModel::cancelRestoreImages,
            title = { Text("Where should the images go?") },
            text = {
                Text(
                    "This backup has $count ${if (count == 1) "image" else "images"}. Choose the folder to put them in, " +
                        "or make a new one in the picker (for example in Documents). New images are saved there too.",
                )
            },
            confirmButton = { TextButton(onClick = { restoreImagesFolder.launch(com.example.xcommandcenter.ui.common.documentsFolder) }) { Text("Choose folder") } },
            dismissButton = { TextButton(onClick = { viewModel.restoreWithImages(null) }) { Text("Restore without images") } },
        )
    }

    pendingImport?.let { uri ->
        AlertDialog(
            onDismissRequest = { pendingImport = null },
            title = { Text("Replace all data?") },
            text = {
                Text(
                    "Everything in the app (items, links, tags, habit history, reminders, and the tab order and item styles) " +
                        "will be replaced by the workbook. " +
                        "Export first if you want to keep a copy of the current data.",
                )
            },
            confirmButton = {
                TextButton(onClick = { pendingImport = null; viewModel.import(uri) }) { Text("Replace") }
            },
            dismissButton = { TextButton(onClick = { pendingImport = null }) { Text("Cancel") } },
        )
    }

    ItemType.tabs.firstOrNull { it.name == editingStyle }?.let { tab ->
        ItemStyleDialog(
            tab = tab,
            style = LocalItemStyles.current[tab],
            onChange = { viewModel.setStyle(tab, it) },
            onReset = { viewModel.resetStyle(tab) },
            onDismiss = { editingStyle = null },
        )
    }

    deletingTag?.let { tag ->
        AlertDialog(
            onDismissRequest = { deletingTag = null },
            title = { Text("Delete #${tag.name}?") },
            text = { Text("The tag is taken off ${itemCount(tag.uses)}. The items themselves are kept.") },
            confirmButton = {
                TextButton(
                    onClick = { deletingTag = null; viewModel.deleteTag(tag) },
                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
                ) { Text("Delete") }
            },
            dismissButton = { TextButton(onClick = { deletingTag = null }) { Text("Cancel") } },
        )
    }

    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("Delete everything?") },
            text = {
                Text(
                    "This permanently deletes all items, links, tags, habit history, pending reminders and settings. " +
                        "It can't be undone. Export first if you want a backup.",
                )
            },
            confirmButton = {
                TextButton(
                    onClick = { confirmDelete = false; viewModel.deleteEverything() },
                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
                ) { Text("Delete everything") }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Cancel") } },
        )
    }
}

private fun itemCount(n: Int) = if (n == 1) "1 item" else "$n items"


/**
 * How long after a task's or plan's reminder goes off, with the item still open and no later
 * reminder, the reminder repeats (see `ReminderCarry`).
 */
@Composable
private fun CarryOverSetting(viewModel: SettingsViewModel) {
    val days by viewModel.carryDays.collectAsStateWithLifecycle()
    val choices = ReminderPrefsRepository.choices
    Text("Carry over a reminder when its task or plan is still open", style = MaterialTheme.typography.bodyLarge)
    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
        choices.forEachIndexed { i, n ->
            SegmentedButton(
                selected = n == days,
                onClick = { viewModel.setCarryDays(n) },
                shape = SegmentedButtonDefaults.itemShape(i, choices.size),
            ) { Text(if (n == 0) "Off" else if (n == 1) "1 day" else "$n days", maxLines = 1) }
        }
    }
    Text(
        if (days == 0) "Reminders go off once."
        else "After this long, if the item isn't completed and has no later reminder, the reminder is repeated at the same time of day.",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

/**
 * The suggested route of links (`LinkRoute`): a layer for each linking type, used by the map's rows
 * and the Tidy links suggestions, and the way to Tidy links.
 */
@Composable
private fun LinksSettings(viewModel: SettingsViewModel, onTidy: () -> Unit) {
    val route by viewModel.route.collectAsStateWithLifecycle()
    val suggestions by viewModel.tidySuggestions.collectAsStateWithLifecycle()
    SectionTitle("Links")
    Text(
        "Suggested route: how links usually run, from layer 1 at the top down. Items in the same layer are linked sideways; " +
            "notes, quotes, books, people and blocks always end the route. Only used for the map and Tidy links: linking is never blocked.",
        style = MaterialTheme.typography.bodyMedium,
    )
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(horizontal = 12.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            LinkRoute.types.forEach { type ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(painterResource(tabIcon(type)), contentDescription = null, tint = tabAccent(type), modifier = Modifier.size(20.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(type.tabLabel, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
                    val current = route.layers[type] ?: LinkRoute.DEFAULT.getValue(type)
                    val choices = LinkRoute.choices.toList()
                    SingleChoiceSegmentedButtonRow(Modifier.width(196.dp)) {
                        choices.forEachIndexed { i, n ->
                            SegmentedButton(
                                selected = n == current,
                                onClick = { viewModel.setLayer(type, n) },
                                shape = SegmentedButtonDefaults.itemShape(i, choices.size),
                                icon = {},
                                modifier = Modifier.semantics { contentDescription = "${type.tabLabel} in layer $n" },
                            ) { Text("$n") }
                        }
                    }
                }
            }
        }
    }
    TextButton(onClick = viewModel::resetRoute) { Text("Reset to default route") }
    val thinkRoute by viewModel.thinkRoute.collectAsStateWithLifecycle()
    Text(
        "Think route: the same for Think mode's map, one layer per kind of idea. Sources (notes, quotes, books, people) come after the ideas, " +
            "and Do mode's items last.",
        style = MaterialTheme.typography.bodyMedium,
    )
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(horizontal = 12.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            IdeaKind.entries.forEach { kind ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    KindIcon(kind)
                    Spacer(Modifier.width(8.dp))
                    Text(kind.plural, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
                    val current = thinkRoute.layerSet(kind)
                    val choices = LinkRoute.choices.toList()
                    SingleChoiceSegmentedButtonRow(Modifier.width(196.dp)) {
                        choices.forEachIndexed { i, n ->
                            SegmentedButton(
                                selected = n == current,
                                onClick = { viewModel.setThinkLayer(kind, n) },
                                shape = SegmentedButtonDefaults.itemShape(i, choices.size),
                                icon = {},
                                modifier = Modifier.semantics { contentDescription = "${kind.plural} in layer $n" },
                            ) { Text("$n") }
                        }
                    }
                }
            }
        }
    }
    TextButton(onClick = viewModel::resetThinkRoute) { Text("Reset to default Think route") }
    Card(Modifier.fillMaxWidth().clickable(onClick = onTidy)) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(12.dp)) {
            Icon(painterResource(R.drawable.ic_map), contentDescription = null, tint = MaterialTheme.colorScheme.primary)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text("Tidy links", style = MaterialTheme.typography.bodyLarge)
                Text(
                    when (suggestions) {
                        0 -> "No suggestions in either mode"
                        1 -> "1 suggestion across Do and Think"
                        else -> "$suggestions suggestions across Do and Think"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Text("Open", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
        }
    }
}

/** The labels links can carry, each with its two wordings and how many links use it. */
@Composable
private fun LinkLabelsSettings(viewModel: SettingsViewModel) {
    val labels by viewModel.labels.collectAsStateWithLifecycle()
    val uses by viewModel.labelUses.collectAsStateWithLifecycle()
    // The label being edited; a blank one (id 0) is a new label.
    var editing by remember { mutableStateOf<LinkLabelEntity?>(null) }
    SectionTitle("Link labels")
    Text(
        "Words a link can carry, like \"supports\" or \"leads to\", with a wording for each end. Pick one when linking, " +
            "or press and hold a linked item to change it. Leave the second wording blank for a label that reads the same both ways.",
        style = MaterialTheme.typography.bodyMedium,
    )
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(horizontal = 12.dp, vertical = 4.dp)) {
            labels.forEach { label ->
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth().clickable(onClickLabel = "Edit") { editing = label }.padding(vertical = 6.dp),
                ) {
                    val warn = label.key == LinkLabels.CONTRADICTS
                    Icon(
                        painterResource(R.drawable.ic_label), contentDescription = null,
                        tint = if (warn) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp),
                    )
                    Spacer(Modifier.width(10.dp))
                    Text(listOfNotNull(label.forward, label.backward).joinToString(" · "), style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
                    val n = uses[label.id] ?: 0
                    Text(if (n == 1) "1 link" else "$n links", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Icon(
                        painterResource(R.drawable.ic_edit), contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(start = 10.dp).size(18.dp),
                    )
                }
            }
            TextButton(onClick = { editing = LinkLabelEntity(forward = "") }) { Text("Add label") }
        }
    }
    editing?.let { label ->
        var forward by remember(label) { mutableStateOf(label.forward) }
        var backward by remember(label) { mutableStateOf(label.backward.orEmpty()) }
        AlertDialog(
            onDismissRequest = { editing = null },
            title = { Text(if (label.id == 0L) "New label" else "Edit label") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(forward, { forward = it }, label = { Text("One way (\"supports\")") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(backward, { backward = it }, label = { Text("The other way (\"supported by\")") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    Text(
                        "Blank if it reads the same both ways, like \"contradicts\".",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            },
            confirmButton = {
                TextButton(
                    enabled = forward.isNotBlank(),
                    onClick = {
                        viewModel.saveLabel(label.id.takeIf { it != 0L }, forward, backward)
                        editing = null
                    },
                ) { Text("Save") }
            },
            dismissButton = {
                Row {
                    if (label.id != 0L) {
                        TextButton(onClick = { viewModel.deleteLabel(label); editing = null }) {
                            Text("Delete", color = MaterialTheme.colorScheme.error)
                        }
                    }
                    TextButton(onClick = { editing = null }) { Text("Cancel") }
                }
            },
        )
    }
}

/** Archiving tasks (§2.92): after how long untouched, and whether the Archived tag starts switched off. */
@Composable
private fun TaskArchiveSettings(viewModel: SettingsViewModel) {
    val days by viewModel.archiveDays.collectAsStateWithLifecycle()
    val hidden by viewModel.archiveHidden.collectAsStateWithLifecycle()
    var open by remember { mutableStateOf(false) }
    SectionTitle("Archiving tasks")
    Text(
        "Archive untouched tasks, in the Tasks tab's ⋮ menu, gives the Archived tag to open tasks not changed for this long. " +
            "Repeating tasks and tasks due later are left out, and nothing is deleted.",
        style = MaterialTheme.typography.bodyMedium,
    )
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
        Text("Archive after", style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
        Box {
            TextButton(onClick = { open = true }) { Text("${archiveDaysText(days)} ▾") }
            DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
                com.example.xcommandcenter.domain.TaskArchive.CHOICES.forEach { n ->
                    DropdownMenuItem(text = { Text(archiveDaysText(n)) }, onClick = { open = false; viewModel.setArchiveDays(n) })
                }
            }
        }
    }
    Row(
        Modifier.fillMaxWidth().clickable { viewModel.setArchiveHidden(!hidden) },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text("Hide archived tasks at first", style = MaterialTheme.typography.bodyLarge)
            Text(
                "The Archived tag starts switched off (crossed out) at the top of the Tasks tab. Tap it to show them.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Switch(checked = hidden, onCheckedChange = null)
    }
}

private fun archiveDaysText(n: Int) = when (n) {
    365 -> "1 year"
    else -> "$n days"
}

/** How many of one kind of daily backup to keep. */
@Composable
private fun KeepChoices(label: String, keep: Int, set: (Int) -> Unit) {
    Text(label, style = MaterialTheme.typography.bodyMedium)
    val choices = BackupNames.keepChoices
    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
        choices.forEachIndexed { i, n ->
            SegmentedButton(
                selected = keep == n,
                onClick = { set(n) },
                shape = SegmentedButtonDefaults.itemShape(i, choices.size),
                icon = {},
            ) { Text("$n") }
        }
    }
}

private const val LOCAL_NETWORK = "android.permission.ACCESS_LOCAL_NETWORK"

/** Desktop access (§2.103): on or off, the address to open on the computer, the pairing code and the paired browsers. */
@Composable
private fun DesktopSettings(viewModel: SettingsViewModel) {
    val context = LocalContext.current
    val on by viewModel.desktopOn.collectAsStateWithLifecycle()
    val status by viewModel.desktopStatus.collectAsStateWithLifecycle()
    val code by viewModel.desktopCode.collectAsStateWithLifecycle()
    val browsers by viewModel.desktopBrowsers.collectAsStateWithLifecycle()
    // From Android 17, Android drops what a computer sends to the app without the local network
    // permission ("Nearby devices"), so it is asked for when the switch is turned on.
    val needsPermission = Build.VERSION.SDK_INT >= 37
    fun permitted() = !needsPermission ||
        androidx.core.content.ContextCompat.checkSelfPermission(context, LOCAL_NETWORK) == android.content.pm.PackageManager.PERMISSION_GRANTED
    var allowed by remember { mutableStateOf(permitted()) }
    var refused by remember { mutableStateOf(false) }
    val askPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        allowed = granted
        refused = !granted
        if (granted) {
            viewModel.setDesktopOn(true)
            // A server already running (from before) needs a restart to be let through.
            com.example.xcommandcenter.desktop.DesktopService.stop(context)
            com.example.xcommandcenter.desktop.DesktopService.start(context)
        }
    }
    androidx.lifecycle.compose.LifecycleResumeEffect(Unit) {
        allowed = permitted()
        onPauseOrDispose {}
    }
    val turn: (Boolean) -> Unit = { want ->
        if (want && !permitted()) askPermission.launch(LOCAL_NETWORK) else viewModel.setDesktopOn(want)
    }
    // The service follows the switch, also after the app was closed and reopened.
    LaunchedEffect(on) {
        if (on) com.example.xcommandcenter.desktop.DesktopService.start(context) else com.example.xcommandcenter.desktop.DesktopService.stop(context)
    }
    SectionTitle("Desktop access")
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Use from a computer", style = MaterialTheme.typography.bodyLarge)
                    Text(
                        "Open the app in a browser on a computer on the same Wi-Fi, and edit there. It stays on until you turn it off.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(checked = on, onCheckedChange = turn)
            }
            if (!allowed && (on || refused)) {
                Text(
                    "A computer can't reach the app until you allow Nearby devices for it. If Android doesn't ask, " +
                        "open App info › Permissions › Nearby devices and choose Allow.",
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodyMedium,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { askPermission.launch(LOCAL_NETWORK) }) { Text("Allow") }
                    OutlinedButton(onClick = {
                        context.startActivity(
                            android.content.Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS)
                                .setData(android.net.Uri.fromParts("package", context.packageName, null)),
                        )
                    }) { Text("App info") }
                }
            }
            if (on) {
                val s = status
                when {
                    s.error != null -> Text(s.error, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
                    s.address == null -> Text(if (s.running) "Connect the phone to Wi-Fi to see the address." else "Starting…", style = MaterialTheme.typography.bodyMedium)
                    else -> {
                        Text("On the computer, open", style = MaterialTheme.typography.bodyMedium)
                        androidx.compose.foundation.text.selection.SelectionContainer {
                            Text(s.address, style = MaterialTheme.typography.titleMedium)
                        }
                        Text("Pairing code: ${code.take(3)} ${code.drop(3)}", style = MaterialTheme.typography.titleMedium)
                        Text(
                            "The browser first warns that the connection isn't private, because the phone made its own certificate. " +
                                "Choose Advanced, then Proceed (or Continue). Then type the pairing code; each browser needs it once.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
            if (browsers.isNotEmpty()) {
                Text("Paired browsers", style = MaterialTheme.typography.bodyMedium)
                val format = java.text.DateFormat.getDateTimeInstance(java.text.DateFormat.MEDIUM, java.text.DateFormat.SHORT)
                browsers.forEach { b ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(b.name, style = MaterialTheme.typography.bodyMedium)
                            Text("Last used ${format.format(java.util.Date(b.seenAt))}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        TextButton(onClick = { viewModel.forgetBrowser(b.id) }) { Text("Remove") }
                    }
                }
            }
        }
    }
}

/** The folder images are saved in (§2.100), chosen with Android's folder picker. */
@Composable
private fun ImagesFolderSettings(viewModel: SettingsViewModel) {
    val name by viewModel.imagesFolderName.collectAsStateWithLifecycle()
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        uri?.let(viewModel::chooseImagesFolder)
    }
    SectionTitle("Images folder")
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                when {
                    name == null -> "Not chosen yet. You'll be asked when you first add an image."
                    name!!.isEmpty() -> "The folder can't be reached: choose it again"
                    else -> "In $name"
                },
                style = MaterialTheme.typography.bodyMedium,
            )
            Text(
                "Images added to people, ideas and notes are saved here as files. If you change the folder, move the files already saved into the new one in your Files app, so they are found.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            OutlinedButton(onClick = { pick.launch(com.example.xcommandcenter.ui.common.documentsFolder) }) { Text(if (name == null) "Choose folder" else "Change folder") }
        }
    }
}

/**
 * Daily backups: a folder picked once with Android's folder picker (the phone's storage, or a
 * cloud app that offers folders), how many to keep, how the last one went, and "Back up now".
 */
@Composable
private fun DailyBackupSettings(viewModel: SettingsViewModel) {
    val settings by viewModel.autoBackupSettings.collectAsStateWithLifecycle()
    val folderName by viewModel.backupFolderName.collectAsStateWithLifecycle()
    val pickFolder = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        uri?.let(viewModel::chooseBackupFolder)
    }
    SectionTitle("Daily backup")
    Text(
        "Once a day, the workbook (as Export makes), the complete backup, or both, are saved to a folder you choose: on the phone, or in a cloud app that offers folders " +
            "(such as Google Drive, OneDrive or Nextcloud). Each day's file is named by its date, and the oldest are deleted beyond the number to keep. " +
            "If a backup fails (Google Drive sometimes withdraws access), a notification tells you.",
        style = MaterialTheme.typography.bodyMedium,
    )
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Back up every day", style = MaterialTheme.typography.bodyLarge)
                    Text(
                        when {
                            settings.folder == null -> "Choose a folder first"
                            folderName == null -> "The folder can't be reached: choose it again"
                            else -> "To $folderName"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(checked = settings.enabled && settings.folder != null, enabled = settings.folder != null, onCheckedChange = viewModel::setAutoBackup)
            }
            Text("Save", style = MaterialTheme.typography.bodyMedium)
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                BackupWhat.entries.forEachIndexed { i, w ->
                    SegmentedButton(
                        selected = settings.what == w,
                        onClick = { viewModel.setBackupWhat(w) },
                        shape = SegmentedButtonDefaults.itemShape(i, BackupWhat.entries.size),
                        icon = {},
                    ) { Text(w.label) }
                }
            }
            if (settings.what.workbook) KeepChoices(if (settings.what.complete) "Workbooks to keep" else "Backups to keep", settings.keep, viewModel::setBackupKeep)
            if (settings.what.complete) KeepChoices(if (settings.what.workbook) "Complete backups to keep" else "Backups to keep", settings.keepComplete, viewModel::setBackupKeepComplete)
            if (settings.lastRun > 0) {
                val time = java.text.DateFormat.getDateTimeInstance(java.text.DateFormat.MEDIUM, java.text.DateFormat.SHORT).format(java.util.Date(settings.lastRun))
                Text(
                    if (settings.lastError == null) {
                        "Last backup: $time" + (if (settings.what.complete && settings.lastCompleteSize > 0) " · complete backup ${android.text.format.Formatter.formatShortFileSize(LocalContext.current, settings.lastCompleteSize)}, images included" else "")
                    } else "Last backup failed ($time): ${settings.lastError}",
                    style = MaterialTheme.typography.bodySmall,
                    color = if (settings.lastError == null) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.error,
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { pickFolder.launch(null) }) { Text(if (settings.folder == null) "Choose folder" else "Change folder") }
                OutlinedButton(onClick = viewModel::backUpNow, enabled = settings.folder != null) { Text("Back up now") }
            }
        }
    }
}
