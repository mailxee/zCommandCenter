package com.example.xcommandcenter.data.backup

import com.example.xcommandcenter.data.prefs.ModeRepository
import android.content.Context
import android.net.Uri
import com.example.xcommandcenter.ui.common.DOCX_MIME
import com.example.xcommandcenter.ui.common.GOOGLE_DOC_MIME
import android.provider.OpenableColumns
import com.example.xcommandcenter.data.dao.BackupDao
import com.example.xcommandcenter.data.prefs.ItemStyleRepository
import com.example.xcommandcenter.data.prefs.ScheduleChoiceRepository
import com.example.xcommandcenter.data.prefs.TabOrderRepository
import com.example.xcommandcenter.data.prefs.forgetIds
import com.example.xcommandcenter.data.prefs.clearSettings
import com.example.xcommandcenter.data.repository.ReminderRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext

/**
 * Export to and import from an Excel workbook (see [BackupFormat]), and wiping all data.
 * Alarms are not data: they are cancelled before data goes away and re-registered after an import.
 */
class BackupRepository(
    private val context: Context,
    private val dao: BackupDao,
    private val reminders: ReminderRepository,
    private val tabOrder: TabOrderRepository,
    private val itemStyles: ItemStyleRepository,
    private val scheduleChoice: ScheduleChoiceRepository,
    private val modes: ModeRepository,
) {
    /** Writes the whole database to [uri]; returns how many items (across the seven tabs) went in. */
    suspend fun export(uri: Uri): Int = withContext(Dispatchers.IO) {
        val data = dao.snapshot()
        val choice = scheduleChoice.choice.first()
        val sheets = BackupFormat.toSheets(
            data, tabOrder.order.first(), styles = itemStyles.styles.first(), tabModes = modes.tabModes.first(),
            scheduleChoice = BackupScheduleChoice(choice.selectedId, choice.automatic),
            hiddenTabs = tabOrder.hidden.first(),
        )
        val out = context.contentResolver.openOutputStream(uri, "wt") ?: error("Can't write to the chosen file")
        out.use { Xlsx.write(sheets, it) }
        data.itemCount
    }

    /**
     * Replaces all data with the workbook at [uri]. Everything is read and checked first; if
     * anything is wrong an [ImportException] says what, and the current data is left untouched.
     */
    suspend fun import(uri: Uri): ImportResult = withContext(Dispatchers.IO) {
        val sheets = read(uri)
        val result = BackupFormat.fromSheets(sheets)
        reminders.cancelAll()
        dao.replaceAll(result.data)
        forgetIds(context)
        reminders.rescheduleAll()
        result.settings?.let { settings ->
            tabOrder.setOrder(settings.tabOrder)
            settings.styles.forEach { (tab, style) -> itemStyles.setStyle(tab, style) }
            settings.tabModes?.let { modes.setTabModes(it) }
            settings.hiddenTabs?.let { tabOrder.setAllHidden(it) }
        }
        result.scheduleChoice?.let { scheduleChoice.restore(it.selectedId, it.automatic) }
        result
    }

    /**
     * Writes a network of ideas to [uri] (see [IdeaNetwork]): [rootId] and everything under it, or
     * with null every idea. Returns how many ideas went in.
     */
    suspend fun exportIdeas(uri: Uri, rootId: Long?): Int = withContext(Dispatchers.IO) {
        val network = IdeaNetwork.select(dao.snapshot(), rootId)
        val out = context.contentResolver.openOutputStream(uri, "wt") ?: error("Can't write to the chosen file")
        out.use { Xlsx.write(IdeaNetwork.toSheets(network), it) }
        network.ideas.size
    }

    /**
     * Adds the network of ideas at [uri] as copies, its top-level ideas under [parentId] (null: at
     * the top level). Nothing already here changes; an [ImportException] says why a file can't be used.
     */
    suspend fun importIdeas(uri: Uri, parentId: Long?): IdeaNetwork.Added = withContext(Dispatchers.IO) {
        val read = IdeaNetwork.fromSheets(read(uri))
        dao.addIdeas(read.network, parentId).copy(skipped = read.skipped)
    }

    /**
     * Reads the ideas in the file at [uri] for a look before they are added (§2.80): a network
     * file or backup (.xlsx), or with [word] an outline in a Word document (.docx). Nothing is
     * added; an [ImportException] says why a file can't be used.
     */
    suspend fun previewIdeas(uri: Uri, word: Boolean): IdeaImportPreview = withContext(Dispatchers.IO) {
        val fileName = displayName(uri)
        // A Google Doc's name has no extension, and may have a dot of its own ("Plan v1.2").
        val stem = fileName?.replace(Regex("\\.(docx|xlsx)$", RegexOption.IGNORE_CASE), "")?.trim()?.ifEmpty { null }
        if (word) {
            val outline = if (isGoogleDoc(uri)) {
                readGoogleDoc(uri)
            } else {
                try {
                    val bytes = (context.contentResolver.openInputStream(uri) ?: error("Can't open the chosen file")).use { it.readBytes() }
                    // A PDF shared to the app (e.g. Google Docs' "Send a copy" as PDF) is read as one.
                    if (bytes.size >= 4 && String(bytes, 0, 4, Charsets.ISO_8859_1) == "%PDF") {
                        if (!GoogleDocExport.readsPdf) {
                            throw ImportException("Reading a PDF needs Android 15 or later. Send the doc as Word (.docx) instead. Nothing was imported.")
                        }
                        GoogleDocExport.read(GoogleDocExport.PDF, bytes.inputStream())
                    } else {
                        WordOutline.read(bytes.inputStream())
                    }
                } catch (e: ImportException) {
                    throw e
                } catch (e: Exception) {
                    throw ImportException("This file couldn't be read as a Word document (.docx) or a PDF. Nothing was imported.")
                }
            }
            IdeaImportPreview(
                fileName = fileName, network = outline.network, rootTitle = outline.title ?: stem ?: "Imported ideas", wrap = true,
                notes = listOfNotNull(
                    outline.joined.takeIf { it > 0 }?.let { "$it ${if (it == 1) "paragraph that isn't a point was" else "paragraphs that aren't points were"} added to the explanation of the point above." },
                    outline.leftOut.takeIf { it > 0 }?.let { "$it ${if (it == 1) "paragraph" else "paragraphs"} before the first point ${if (it == 1) "was" else "were"} left out." },
                ),
            )
        } else {
            val read = IdeaNetwork.fromSheets(read(uri))
            IdeaImportPreview(
                fileName = fileName, network = read.network, rootTitle = stem ?: "Imported ideas", wrap = false, skipped = read.skipped,
                notes = listOfNotNull(
                    read.skipped.takeIf { it > 0 }?.let { "$it ${if (it == 1) "row" else "rows"} pointing at items outside the network will be left out." },
                ),
            )
        }
    }

    /** Adds a previewed network as copies, under a new idea named [rootTitle] if given, its top under [parentId]. */
    suspend fun addPreviewed(preview: IdeaImportPreview, rootTitle: String?, parentId: Long?): IdeaNetwork.Added = withContext(Dispatchers.IO) {
        val network = rootTitle?.trim()?.takeIf { it.isNotEmpty() }?.let { IdeaNetwork.wrap(preview.network, it) } ?: preview.network
        dao.addIdeas(network, parentId).copy(skipped = preview.skipped)
    }

    /** A Google Doc picked from Drive: a "virtual" file with no bytes of its own, only ways to export it. */
    private fun isGoogleDoc(uri: Uri): Boolean = runCatching {
        val r = context.contentResolver
        r.getType(uri) == GOOGLE_DOC_MIME ||
            (r.getType(uri) != DOCX_MIME && r.getStreamTypes(uri, DOCX_MIME)?.isNotEmpty() == true)
    }.getOrDefault(false)

    /**
     * A Google Doc, through one of the forms Drive will export it as (§2.96): a Word document if
     * offered, else a web page or plain text, else (from Android 15) a PDF. If none can be read, the message says what Drive
     * offered and what went wrong, so the cause can be found.
     */
    private fun readGoogleDoc(uri: Uri): WordOutline.Result {
        val r = context.contentResolver
        val offered = runCatching { r.getStreamTypes(uri, "*/*")?.toList() }.getOrNull().orEmpty()
        val wanted = listOf(DOCX_MIME, GoogleDocExport.HTML, GoogleDocExport.ZIP, GoogleDocExport.TEXT) +
            listOfNotNull(GoogleDocExport.PDF.takeIf { GoogleDocExport.readsPdf })
        // Drive may answer only for the exact type, so with nothing listed every one is tried.
        val tries = if (offered.isEmpty()) wanted else wanted.filter { w -> offered.any { it.substringBefore(';').equals(w, true) } }
        val problems = mutableListOf<String>()
        for (mime in tries) {
            try {
                val fd = r.openTypedAssetFileDescriptor(uri, mime, null) ?: error("nothing came")
                return fd.createInputStream().use { input ->
                    if (mime == DOCX_MIME) WordOutline.read(input) else GoogleDocExport.read(mime, input)
                }
            } catch (e: ImportException) {
                // No outline in it: another form won't have one either.
                if (e.message?.startsWith("No outline") == true) throw e
                problems += "$mime: ${e.message}"
            } catch (e: Exception) {
                problems += "$mime: ${e.javaClass.simpleName}${e.message?.let { m -> " $m" }.orEmpty()}"
            } catch (e: LinkageError) {
                // A phone whose PDF reader is missing a part.
                problems += "$mime: ${e.javaClass.simpleName}${e.message?.let { m -> " $m" }.orEmpty()}"
            }
        }
        throw ImportException(
            "Google Drive wouldn't hand over this Google Doc in a form that could be read. " +
                "Drive offers: ${offered.joinToString().ifEmpty { "nothing" }}. " +
                (if (problems.isEmpty()) "" else "Tried: ${problems.joinToString("; ")}. ") +
                "Instead, in the Google Docs app use ⋮ › Share & export › Send a copy › Word (.docx), and choose Manage Everything. Nothing was imported.",
        )
    }

    /** The name the file at [uri] is shown with, if the app that holds it says. */
    private fun displayName(uri: Uri): String? = runCatching {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        }
    }.getOrNull() ?: uri.lastPathSegment?.substringAfterLast('/')

    private fun read(uri: Uri): List<Sheet> = try {
        val input = context.contentResolver.openInputStream(uri) ?: error("Can't open the chosen file")
        input.use { Xlsx.read(it) }
    } catch (e: ImportException) {
        throw e
    } catch (e: Exception) {
        throw ImportException("This file couldn't be read as an Excel workbook (.xlsx). Nothing was imported.")
    }

    /**
     * Deletes every item, link, tag and habit mark, every saved setting (the glossary's definitions
     * and the link labels go back to the starting ones) and every pending reminder.
     */
    suspend fun deleteEverything() = withContext(Dispatchers.IO) {
        reminders.cancelAll()
        dao.deleteEverything()
        clearSettings(context)
    }
}
