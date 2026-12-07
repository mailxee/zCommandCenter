package com.example.xcommandcenter.domain

import java.time.LocalDate

/** The daily backups' file names, one per day and kind, and which old ones to delete. */
object BackupNames {
    /** The two kinds of backup file, each kept and counted on its own (§2.89). */
    enum class Kind(val prefix: String, val suffix: String) {
        /** The Excel workbook, as Export makes. */
        WORKBOOK("Manage Everything backup ", ".xlsx"),

        /** Every table and setting (see `CompleteBackup`). */
        COMPLETE("Manage Everything complete ", ".zip"),
    }

    fun forDay(day: LocalDate, kind: Kind = Kind.WORKBOOK): String = "${kind.prefix}$day${kind.suffix}"

    /** The day a backup's file name is for, or null for any other file (those are never touched). */
    fun dayOf(name: String, kind: Kind = Kind.WORKBOOK): LocalDate? =
        name.takeIf { it.startsWith(kind.prefix) && it.endsWith(kind.suffix) }
            ?.removePrefix(kind.prefix)?.removeSuffix(kind.suffix)
            ?.let { runCatching { LocalDate.parse(it) }.getOrNull() }

    /** Of [names] in the folder, the [kind]'s backups beyond the newest [keep], oldest first; other files are left out. */
    fun toDelete(names: List<String>, keep: Int, kind: Kind = Kind.WORKBOOK): List<String> =
        names.mapNotNull { n -> dayOf(n, kind)?.let { n to it } }
            .sortedByDescending { it.second }
            .drop(keep.coerceAtLeast(1))
            .sortedBy { it.second }
            .map { it.first }

    /** The choices for how many to keep. */
    val keepChoices = listOf(3, 7, 14, 30)
    const val DEFAULT_KEEP = 7

    /**
     * A backup folder's full place for Settings: the app holding it, then its root (an account or
     * storage), then the folders down to it: "Drive · My Drive › Backups". Blank parts are left out.
     */
    fun folderPath(service: String?, root: String?, folders: List<String>): String {
        val trail = (listOfNotNull(root) + folders).map { it.trim() }.filter { it.isNotEmpty() }
        // A folder named like its root, first in line, is the root itself.
        val deduped = if (trail.size > 1 && trail[0].startsWith(trail[1])) listOf(trail[0]) + trail.drop(2) else trail
        return listOfNotNull(service?.trim()?.takeIf { it.isNotEmpty() }, deduped.joinToString(" › ").ifEmpty { null }).joinToString(" · ")
    }

    /**
     * The folders in a path-like document id, as the phone's storage gives them ("primary:Documents/Backups"),
     * the last one shown as [name]; just [name] for ids that aren't paths (cloud apps').
     */
    fun pathFromId(documentId: String, name: String): List<String> {
        val m = Regex("""^[^:/=;]+:([^:=;]*)$""").matchEntire(documentId) ?: return listOf(name)
        val parts = m.groupValues[1].split('/').filter { it.isNotEmpty() }
        return if (parts.isEmpty()) listOf(name) else parts.dropLast(1) + name
    }
}
