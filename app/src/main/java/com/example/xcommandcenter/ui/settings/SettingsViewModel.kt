package com.example.xcommandcenter.ui.settings

import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.xcommandcenter.data.backup.BackupRepository
import com.example.xcommandcenter.data.backup.ImportException
import com.example.xcommandcenter.data.entity.TagUsage
import com.example.xcommandcenter.data.backup.AutoBackupRepository
import com.example.xcommandcenter.data.backup.AutoBackupSettings
import com.example.xcommandcenter.data.prefs.ModeRepository
import com.example.xcommandcenter.data.prefs.ShareAccessRepository
import com.example.xcommandcenter.data.prefs.MapPrefsRepository
import com.example.xcommandcenter.domain.LineStyle
import com.example.xcommandcenter.domain.LineWidth
import com.example.xcommandcenter.domain.MapFilter
import com.example.xcommandcenter.domain.ShareApp
import com.example.xcommandcenter.domain.TabMode
import com.example.xcommandcenter.domain.TabModes
import com.example.xcommandcenter.data.entity.LinkLabelEntity
import com.example.xcommandcenter.data.prefs.ItemStyleRepository
import com.example.xcommandcenter.data.prefs.ReminderPrefsRepository
import com.example.xcommandcenter.data.prefs.RoutePrefsRepository
import com.example.xcommandcenter.data.repository.LinkRepository
import com.example.xcommandcenter.domain.LinkRoute
import com.example.xcommandcenter.domain.ThinkRoute
import com.example.xcommandcenter.domain.IdeaKind
import kotlinx.coroutines.flow.map
import com.example.xcommandcenter.data.prefs.TabOrderRepository
import com.example.xcommandcenter.data.repository.TagRepository
import com.example.xcommandcenter.domain.ItemStyle
import com.example.xcommandcenter.domain.ItemType
import com.example.xcommandcenter.domain.TabOrder
import com.example.xcommandcenter.reminder.ReminderScheduler
import java.time.LocalDate
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class SettingsViewModel(
    private val tabOrderRepository: TabOrderRepository,
    private val itemStyleRepository: ItemStyleRepository,
    private val reminderScheduler: ReminderScheduler,
    private val backup: BackupRepository,
    private val tags: TagRepository,
    private val reminderPrefs: ReminderPrefsRepository,
    private val routePrefs: RoutePrefsRepository,
    private val links: LinkRepository,
    private val modes: ModeRepository,
    private val autoBackup: AutoBackupRepository,
    private val shareAccess: ShareAccessRepository,
    private val mapPrefs: MapPrefsRepository,
    private val complete: com.example.xcommandcenter.data.backup.CompleteBackup,
    private val archivePrefs: com.example.xcommandcenter.data.prefs.ArchivePrefsRepository,
    private val images: com.example.xcommandcenter.data.repository.ImageRepository,
    private val desktop: com.example.xcommandcenter.desktop.DesktopAccess,
    desktopServer: com.example.xcommandcenter.desktop.DesktopServer,
) : ViewModel() {

    /** Desktop access (§2.103): whether it is on, where to open it, the pairing code and the paired browsers. */
    val desktopOn: StateFlow<Boolean> = desktop.enabled.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)
    val desktopStatus = desktopServer.status
    val desktopCode = desktop.code
    val desktopBrowsers: StateFlow<List<com.example.xcommandcenter.desktop.PairedBrowser>> =
        desktop.browsers.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    fun setDesktopOn(on: Boolean) {
        viewModelScope.launch { desktop.setEnabled(on) }
    }

    fun forgetBrowser(id: String) {
        viewModelScope.launch { desktop.forget(id) }
    }

    /** Where images are saved (§2.100): its full place, "" when it can't be reached, null when none is chosen. */
    val imagesFolderName: StateFlow<String?> = images.folder
        .map { f -> f?.let { autoBackup.folderPath(it).orEmpty() } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    fun chooseImagesFolder(folder: Uri) {
        viewModelScope.launch {
            try {
                images.setFolder(folder)
                message = "New images are saved in that folder now."
            } catch (e: SecurityException) {
                message = "That folder can't be kept for images. Try another."
            }
        }
    }

    /** Archiving tasks (§2.92). */
    val archiveDays: StateFlow<Int> = archivePrefs.days
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), com.example.xcommandcenter.domain.TaskArchive.DEFAULT_DAYS)
    val archiveHidden: StateFlow<Boolean> = archivePrefs.hiddenByDefault
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), true)

    fun setArchiveDays(days: Int) {
        viewModelScope.launch { archivePrefs.setDays(days) }
    }

    fun setArchiveHidden(hidden: Boolean) {
        viewModelScope.launch { archivePrefs.setHiddenByDefault(hidden) }
    }

    /** Tabs left off the main screen. */
    val hiddenTabs: StateFlow<Set<ItemType>> = tabOrderRepository.hidden
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptySet())

    fun setTabHidden(tab: ItemType, hide: Boolean) {
        viewModelScope.launch { tabOrderRepository.setHidden(tab, hide) }
    }


    /** Apps that asked to read the shared data, newest first. */
    val sharePending: StateFlow<List<ShareApp>> = shareAccess.pending
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /** Apps allowed to read the shared data. */
    val shareAllowed: StateFlow<List<ShareApp>> = shareAccess.allowed
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    fun allowShare(app: ShareApp) {
        viewModelScope.launch { shareAccess.allow(app) }
    }

    fun denyShare(app: ShareApp) {
        viewModelScope.launch { shareAccess.deny(app) }
    }

    fun revokeShare(app: ShareApp) {
        viewModelScope.launch { shareAccess.revoke(app) }
    }

    /** The daily backup's settings and how the last one went. */
    val autoBackupSettings: StateFlow<AutoBackupSettings> = autoBackup.settings
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), AutoBackupSettings())

    /** The chosen folder's full place (app, account or storage, folders); null if none or it can't be read. */
    val backupFolderName: StateFlow<String?> = autoBackup.settings
        .map { s -> s.folder?.let { autoBackup.folderPath(it) } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    fun chooseBackupFolder(folder: Uri) {
        viewModelScope.launch {
            try {
                autoBackup.setFolder(folder)
                message = "Daily backups go to that folder now; backing up once now…"
            } catch (e: SecurityException) {
                message = "That folder can't be kept for backups. Try another."
            }
        }
    }

    fun setAutoBackup(on: Boolean) {
        viewModelScope.launch { autoBackup.setEnabled(on) }
    }

    fun setBackupKeep(keep: Int) {
        viewModelScope.launch { autoBackup.setKeep(keep) }
    }

    fun setBackupKeepComplete(keep: Int) {
        viewModelScope.launch { autoBackup.setKeepComplete(keep) }
    }

    fun setBackupWhat(what: com.example.xcommandcenter.data.backup.BackupWhat) {
        viewModelScope.launch { autoBackup.setWhat(what) }
    }

    fun backUpNow() {
        autoBackup.runNow()
        message = "Backing up in the background…"
    }

    /** Which mode, Do or Think, shows each tab. */
    val tabModes: StateFlow<TabModes> = modes.tabModes
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), TabModes())

    fun setTabMode(tab: ItemType, mode: TabMode) {
        viewModelScope.launch { modes.setTabMode(tabModes.value, tab, mode) }
    }

    /** Every link label, with how many links carry it. */
    val labels: StateFlow<List<LinkLabelEntity>> = links.labels
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val labelUses: StateFlow<Map<Long, Int>> = links.labelUses
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyMap())

    /** The map's choices, for how each kind of link is drawn. */
    val mapFilter: StateFlow<MapFilter> = mapPrefs.filter
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), MapFilter())

    fun setLineStyle(kind: String, style: LineStyle) {
        viewModelScope.launch { mapPrefs.setStyle(kind, style) }
    }

    fun setLineWidth(kind: String, width: LineWidth) {
        viewModelScope.launch { mapPrefs.setWidth(kind, width) }
    }

    fun resetLines() {
        viewModelScope.launch {
            mapPrefs.resetLines()
            message = "Every kind of line is back to how it was drawn at first."
        }
    }

    /** Adds a label, or renames [id]'s; a blank [backward] makes it read the same both ways. */
    fun saveLabel(id: Long?, forward: String, backward: String) {
        if (forward.isBlank()) return
        viewModelScope.launch {
            if (id == null) links.addLabel(forward, backward) else links.renameLabel(id, forward, backward)
        }
    }

    /** Its links stay, without the label. */
    fun deleteLabel(label: LinkLabelEntity) {
        viewModelScope.launch {
            links.deleteLabel(label.id)
            mapPrefs.forgetLabel(label.id)
            message = "Deleted the label \"${label.forward}\"; its links stay, unlabelled."
        }
    }

    /** The suggested route of links: which layer each linking type sits in. */
    val route: StateFlow<LinkRoute> = routePrefs.route
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), LinkRoute())

    fun setLayer(type: ItemType, layer: Int) {
        viewModelScope.launch { routePrefs.setRoute(route.value.with(type, layer)) }
    }

    fun resetRoute() {
        viewModelScope.launch { routePrefs.setRoute(LinkRoute()) }
    }

    /** Think mode's route: a layer for each idea kind. */
    val thinkRoute: StateFlow<ThinkRoute> = routePrefs.thinkRoute
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), ThinkRoute())

    fun setThinkLayer(kind: IdeaKind, layer: Int) {
        viewModelScope.launch { routePrefs.setThinkRoute(thinkRoute.value.with(kind, layer)) }
    }

    fun resetThinkRoute() {
        viewModelScope.launch { routePrefs.setThinkRoute(ThinkRoute()) }
    }


    /** How many Tidy links findings ask for something, across every network, in both modes. */
    val tidySuggestions: StateFlow<Int> = links.observeGraph().map { g -> (g.analysis.findings + g.thinkAnalysis.findings).count { it.suggests } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), 0)

    /** Days until an open task's or plan's reminder is carried over; 0 is off. */
    val carryDays: StateFlow<Int> = reminderPrefs.carryDays
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), ReminderPrefsRepository.DEFAULT_CARRY_DAYS)

    fun setCarryDays(days: Int) {
        viewModelScope.launch { reminderPrefs.setCarryDays(days) }
    }

    /** Every tag in use, with its item count, for the Tags section. */
    val tagUsage: StateFlow<List<TagUsage>> = tags.observeUsage()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /** Takes the tag off every item and deletes it. */
    fun deleteTag(tag: TagUsage) {
        viewModelScope.launch {
            tags.delete(tag.id)
            message = "Deleted the tag \"${tag.name}\"."
        }
    }

    val order: StateFlow<List<ItemType>> = tabOrderRepository.order
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), TabOrder.default)

    /** True while an export, import or delete runs; the data buttons are disabled meanwhile. */
    var busy by mutableStateOf(false)
        private set

    /** Shown once in a snackbar, then cleared by the screen. */
    var message by mutableStateOf<String?>(null)
        private set

    fun messageShown() {
        message = null
    }

    fun move(from: Int, to: Int) {
        val updated = TabOrder.move(order.value, from, to)
        viewModelScope.launch { tabOrderRepository.setOrder(updated) }
    }

    fun reset() {
        viewModelScope.launch { tabOrderRepository.setOrder(TabOrder.default) }
    }

    /** Applied at once, like the tab order; the screen shows the result through the app-wide styles. */
    fun setStyle(tab: ItemType, style: ItemStyle) {
        viewModelScope.launch { itemStyleRepository.setStyle(tab, style) }
    }

    fun resetStyle(tab: ItemType) {
        viewModelScope.launch { itemStyleRepository.reset(tab) }
    }

    fun canScheduleExactReminders(): Boolean = reminderScheduler.canScheduleExact()

    /** Suggested name for an export, e.g. "ManageEverything-2026-10-25.xlsx". */
    fun exportFileName(): String = "ManageEverything-${LocalDate.now()}.xlsx"

    fun export(uri: Uri) = run("Export failed") {
        val count = backup.export(uri)
        "Exported $count ${if (count == 1) "item" else "items"} to Excel."
    }

    fun import(uri: Uri) = run("Import failed") {
        val result = backup.import(uri)
        val count = result.data.itemCount
        buildString {
            append("Imported $count ${if (count == 1) "item" else "items"}.")
            if (result.skipped > 0) append(" Skipped ${result.skipped} rows that referred to missing items.")
        }
    }

    /** Suggested name for a complete backup, e.g. "Manage Everything complete 2026-12-07.zip". */
    fun completeFileName(): String = com.example.xcommandcenter.domain.BackupNames.forDay(LocalDate.now(), com.example.xcommandcenter.domain.BackupNames.Kind.COMPLETE)

    fun saveComplete(uri: Uri) = run("Backup failed") {
        complete.write(uri)
        "Complete backup saved."
    }

    /** A complete backup waiting for its images folder to be chosen, and how many images it has (§2.100). */
    var restoreImages by mutableStateOf<Pair<Uri, Int>?>(null)
        private set

    /** Restores [uri], first asking for a folder for its images if it has any. */
    fun startRestore(uri: Uri) {
        viewModelScope.launch {
            val count = complete.imageCount(uri)
            if (count > 0) restoreImages = uri to count else restoreComplete(uri, null)
        }
    }

    fun cancelRestoreImages() {
        restoreImages = null
    }

    /** The folder chosen for the waiting backup's images; null restores without them. */
    fun restoreWithImages(folder: Uri?) {
        val uri = restoreImages?.first ?: return
        restoreImages = null
        restoreComplete(uri, folder)
    }

    private fun restoreComplete(uri: Uri, imagesFolder: Uri?) = run("Restore failed") {
        val restored = complete.restore(uri, imagesFolder)
        val day = restored.createdAt?.let { runCatching { java.time.Instant.parse(it).atZone(java.time.ZoneId.systemDefault()).toLocalDate() }.getOrNull() }
        buildString {
            append("Restored the complete backup" + (day?.let { " from $it" } ?: "") + ".")
            if (restored.images > 0) append(" ${restored.images} ${if (restored.images == 1) "image" else "images"} put in the images folder.")
            if (restored.imagesLeft > 0) append(" ${restored.imagesLeft} ${if (restored.imagesLeft == 1) "image wasn't" else "images weren't"} put back.")
        }
    }

    fun deleteEverything() = run("Delete failed") {
        backup.deleteEverything()
        // Settings are gone, the backup folder with them, so the daily job stops too.
        autoBackup.schedule()
        "Everything was deleted."
    }

    private fun run(failure: String, block: suspend () -> String) {
        if (busy) return
        busy = true
        viewModelScope.launch {
            message = try {
                block()
            } catch (e: ImportException) {
                e.message
            } catch (e: Exception) {
                "$failure: ${e.message ?: e.javaClass.simpleName}"
            } finally {
                busy = false
            }
        }
    }
}
