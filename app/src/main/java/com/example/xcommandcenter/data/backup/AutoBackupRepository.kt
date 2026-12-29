package com.example.xcommandcenter.data.backup

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import com.example.xcommandcenter.data.prefs.settingsStore
import com.example.xcommandcenter.domain.BackupNames
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.util.concurrent.TimeUnit

/** The daily backup's settings and how the last one went. */
data class AutoBackupSettings(
    val enabled: Boolean = false,
    /** The folder chosen with Android's folder picker, as a tree URI; null until one is chosen. */
    val folder: String? = null,
    val keep: Int = BackupNames.DEFAULT_KEEP,
    /** What each day's backup saves: the workbook, the complete backup, or both (§2.89). */
    val what: BackupWhat = BackupWhat.WORKBOOK,
    /** How many complete backups to keep, counted apart from the workbooks. */
    val keepComplete: Int = BackupNames.DEFAULT_KEEP,
    /** When the last backup ran, epoch millis; 0 for never. */
    val lastRun: Long = 0,
    /** Null when the last backup worked; otherwise what went wrong, in words. */
    val lastError: String? = null,
    /** The size in bytes of the last complete backup, images included (§2.100); 0 if none was made. */
    val lastCompleteSize: Long = 0,
)

/** What the daily backup saves. */
enum class BackupWhat(val label: String, val workbook: Boolean, val complete: Boolean) {
    WORKBOOK("Workbook", true, false),
    COMPLETE("Complete", false, true),
    BOTH("Both", true, true),
}

/**
 * Daily backups to a folder the user picks (local storage, or a cloud app that offers folders): the
 * same workbook as Export, one file a day named by date, keeping the newest [AutoBackupSettings.keep]
 * and deleting older ones. Other files in the folder are never touched. WorkManager runs it once a
 * day, also when the app is closed; see [AutoBackupWorker].
 */
class AutoBackupRepository(private val context: Context, private val backup: BackupRepository, private val complete: CompleteBackup) {
    private val enabledKey = booleanPreferencesKey("auto_backup_on")
    private val folderKey = stringPreferencesKey("auto_backup_folder")
    private val keepKey = intPreferencesKey("auto_backup_keep")
    private val whatKey = stringPreferencesKey("auto_backup_what")
    private val keepCompleteKey = intPreferencesKey("auto_backup_keep_complete")
    private val lastRunKey = longPreferencesKey("auto_backup_last_run")
    private val lastErrorKey = stringPreferencesKey("auto_backup_last_error")
    private val lastSizeKey = longPreferencesKey("auto_backup_last_size")

    val settings: Flow<AutoBackupSettings> = context.settingsStore.data.map { p ->
        AutoBackupSettings(
            enabled = p[enabledKey] ?: false,
            folder = p[folderKey],
            keep = p[keepKey] ?: BackupNames.DEFAULT_KEEP,
            what = BackupWhat.entries.firstOrNull { it.name == p[whatKey] } ?: BackupWhat.WORKBOOK,
            keepComplete = p[keepCompleteKey] ?: BackupNames.DEFAULT_KEEP,
            lastRun = p[lastRunKey] ?: 0,
            lastError = p[lastErrorKey],
            lastCompleteSize = p[lastSizeKey] ?: 0,
        )
    }

    /** Keeps access to [folder] across restarts, and turns daily backups on there. */
    suspend fun setFolder(folder: Uri) {
        val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
        context.contentResolver.takePersistableUriPermission(folder, flags)
        val old = settings.first().folder
        if (old != null && old != folder.toString()) {
            runCatching { context.contentResolver.releasePersistableUriPermission(Uri.parse(old), flags) }
        }
        context.settingsStore.edit { it[folderKey] = folder.toString() }
        setEnabled(true)
        // Back up straight away, so a folder chosen again after a failure is proven at once.
        runCatching { runNow() }
    }

    suspend fun setEnabled(on: Boolean) {
        context.settingsStore.edit { it[enabledKey] = on }
        schedule()
    }

    suspend fun setKeep(keep: Int) {
        context.settingsStore.edit { it[keepKey] = keep }
    }

    suspend fun setKeepComplete(keep: Int) {
        context.settingsStore.edit { it[keepCompleteKey] = keep }
    }

    suspend fun setWhat(what: BackupWhat) {
        context.settingsStore.edit { it[whatKey] = what.name }
    }

    /** Registers the daily job when backups are on (keeping one already registered), or cancels it. */
    suspend fun schedule() {
        val s = settings.first()
        // Not set up in some test runners; on a phone it always is.
        val work = runCatching { WorkManager.getInstance(context) }.getOrNull() ?: return
        if (s.enabled && s.folder != null) {
            val request = PeriodicWorkRequestBuilder<AutoBackupWorker>(1, TimeUnit.DAYS)
                .setConstraints(Constraints.Builder().setRequiresBatteryNotLow(true).build())
                .build()
            work.enqueueUniquePeriodicWork(DAILY, ExistingPeriodicWorkPolicy.KEEP, request)
        } else {
            work.cancelUniqueWork(DAILY)
        }
    }

    /** "Back up now": runs the backup soon, in the background, whatever the time of day. */
    fun runNow() {
        WorkManager.getInstance(context).enqueueUniqueWork(NOW, ExistingWorkPolicy.REPLACE, OneTimeWorkRequestBuilder<AutoBackupWorker>().build())
    }

    /**
     * Whether Android still lets this app write to [folder]. Access can be withdrawn: when the app is
     * uninstalled and installed again, or by the folder's app (Google Drive does, at times).
     */
    fun hasAccess(folder: String?): Boolean {
        if (folder == null) return false
        val uri = Uri.parse(folder)
        return context.contentResolver.persistedUriPermissions.any { it.uri == uri && it.isWritePermission }
    }

    /** The folder's name, as the file picker shows it; null when it can't be read (moved or access lost). */
    suspend fun folderName(folder: String): String? = withContext(Dispatchers.IO) {
        runCatching {
            val tree = Uri.parse(folder)
            val doc = DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))
            context.contentResolver.query(doc, arrayOf(DocumentsContract.Document.COLUMN_DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) c.getString(0) else null
            }
        }.getOrNull()
    }

    /**
     * Where [folder] is, in full: the app holding it (such as Drive, OneDrive or the phone's
     * storage), the account or storage it is in, and each folder down to it, as
     * "Drive · My Drive › Backups › Manage Everything". Parts a provider won't tell are left out;
     * null when the folder can't be read (moved or access lost).
     */
    suspend fun folderPath(folder: String): String? = withContext(Dispatchers.IO) {
        val name = folderName(folder) ?: return@withContext null
        runCatching {
            val tree = Uri.parse(folder)
            val authority = tree.authority.orEmpty()
            val resolver = context.contentResolver
            val treeId = DocumentsContract.getTreeDocumentId(tree)
            val doc = DocumentsContract.buildDocumentUriUsingTree(tree, treeId)
            val service = runCatching {
                context.packageManager.resolveContentProvider(authority, 0)?.loadLabel(context.packageManager)?.toString()
            }.getOrNull()
            // The provider's roots: an account, a drive, the phone's storage.
            val roots = runCatching {
                resolver.query(
                    DocumentsContract.buildRootsUri(authority),
                    arrayOf(DocumentsContract.Root.COLUMN_ROOT_ID, DocumentsContract.Root.COLUMN_TITLE, DocumentsContract.Root.COLUMN_SUMMARY, DocumentsContract.Root.COLUMN_DOCUMENT_ID),
                    null, null, null,
                )?.use { c ->
                    buildList { while (c.moveToNext()) add(FolderRoot(c.getString(0), c.getString(1), c.getString(2), c.getString(3))) }
                }
            }.getOrNull().orEmpty()
            // The folders from the root down, where the provider can tell them.
            val path = runCatching { DocumentsContract.findDocumentPath(resolver, doc) }.getOrNull()
            val names = path?.path?.mapNotNull { id ->
                if (id == treeId) name else displayName(DocumentsContract.buildDocumentUriUsingTree(tree, id))
            }
            val root = roots.firstOrNull { it.id == path?.rootId }
                ?: roots.firstOrNull { it.documentId != null && (treeId == it.documentId || treeId.startsWith(it.documentId)) }
            // The root's own folder is the root, already named.
            val folders = if (names != null && root != null && path.path.firstOrNull() == root.documentId) names.drop(1) else names
            BackupNames.folderPath(service, root?.label(), folders ?: BackupNames.pathFromId(treeId, name))
        }.getOrNull() ?: name
    }

    private class FolderRoot(val id: String?, val title: String?, val summary: String?, val documentId: String?) {
        /** "My Drive" with the account beside it when the provider gives one. */
        fun label(): String? = listOfNotNull(title?.takeIf { it.isNotBlank() }, summary?.takeIf { it.isNotBlank() && it != title }?.let { "($it)" })
            .joinToString(" ").ifBlank { null }
    }

    private fun displayName(doc: Uri): String? = runCatching {
        context.contentResolver.query(doc, arrayOf(DocumentsContract.Document.COLUMN_DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        }
    }.getOrNull()

    /**
     * Writes today's backup into the folder (replacing today's if there is one), then deletes the
     * oldest backups beyond the number to keep. Records how it went; returns false on failure.
     */
    suspend fun backUp(today: LocalDate = LocalDate.now()): Boolean = withContext(Dispatchers.IO) {
        val s = settings.first()
        val result = runCatching {
            val folder = s.folder ?: error("No folder chosen")
            if (!hasAccess(folder)) error(ACCESS_LOST)
            val tree = Uri.parse(folder)
            val resolver = context.contentResolver
            val parent = DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))
            val children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))
            fun list(): List<Pair<String, Uri>> = resolver.query(
                children,
                arrayOf(DocumentsContract.Document.COLUMN_DOCUMENT_ID, DocumentsContract.Document.COLUMN_DISPLAY_NAME),
                null, null, null,
            )?.use { c ->
                buildList { while (c.moveToNext()) add(c.getString(1) to DocumentsContract.buildDocumentUriUsingTree(tree, c.getString(0))) }
            } ?: error("The folder can't be read. Choose it again.")
            suspend fun save(kind: BackupNames.Kind, mime: String, keep: Int, write: suspend (Uri) -> Unit): Uri {
                val name = BackupNames.forDay(today, kind)
                val target = list().firstOrNull { it.first == name }?.second
                    ?: DocumentsContract.createDocument(resolver, parent, mime, name)
                    ?: error("A file can't be made in the folder")
                write(target)
                val existing = list()
                BackupNames.toDelete(existing.map { it.first }, keep, kind).forEach { old ->
                    existing.firstOrNull { it.first == old }?.second?.let { DocumentsContract.deleteDocument(resolver, it) }
                }
                return target
            }
            if (s.what.workbook) save(BackupNames.Kind.WORKBOOK, XLSX_MIME, s.keep) { backup.export(it) }
            if (s.what.complete) {
                val made = save(BackupNames.Kind.COMPLETE, CompleteBackup.MIME, s.keepComplete) { complete.write(it) }
                val size = runCatching {
                    resolver.query(made, arrayOf(DocumentsContract.Document.COLUMN_SIZE), null, null, null)?.use { c -> if (c.moveToFirst()) c.getLong(0) else 0L }
                }.getOrNull() ?: 0L
                context.settingsStore.edit { it[lastSizeKey] = size }
            }
        }
        context.settingsStore.edit { p ->
            p[lastRunKey] = System.currentTimeMillis()
            val error = result.exceptionOrNull()
            // The folder's app refusing (a SecurityException) means access went too; say so plainly.
            val message = if (error is SecurityException) ACCESS_LOST else error?.message ?: error?.javaClass?.simpleName
            if (message == null) p.remove(lastErrorKey) else p[lastErrorKey] = message
        }
        result.isSuccess
    }

    companion object {
        private const val DAILY = "daily-backup"
        private const val NOW = "backup-now"
        const val ACCESS_LOST = "Access to the backup folder was withdrawn (this happens when the app is reinstalled, " +
            "and Google Drive sometimes does it). Tap Change folder and choose it again."
        const val XLSX_MIME = "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"
    }
}
