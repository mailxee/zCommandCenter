package com.example.xcommandcenter.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate

class BackupNamesTest {
    @Test
    fun `a day's name reads back as that day, and other files as none`() {
        val day = LocalDate.of(2026, 11, 9)
        assertEquals(day, BackupNames.dayOf(BackupNames.forDay(day)))
        assertNull(BackupNames.dayOf("notes.xlsx"))
        assertNull(BackupNames.dayOf("Manage Everything backup soon.xlsx"))
    }

    @Test
    fun `only backups beyond the newest kept are deleted, oldest first`() {
        val names = (1..5).map { BackupNames.forDay(LocalDate.of(2026, 11, it)) }.shuffled() + "holiday.xlsx"
        assertEquals(
            listOf(BackupNames.forDay(LocalDate.of(2026, 11, 1)), BackupNames.forDay(LocalDate.of(2026, 11, 2))),
            BackupNames.toDelete(names, keep = 3),
        )
        assertEquals(emptyList<String>(), BackupNames.toDelete(names, keep = 7))
    }

    @Test
    fun workbooksAndCompleteBackupsAreKeptApart() {
        val day = java.time.LocalDate.of(2026, 12, 7)
        assertEquals("Manage Everything complete 2026-12-07.zip", BackupNames.forDay(day, BackupNames.Kind.COMPLETE))
        val names = (1..4).flatMap { d ->
            val date = day.minusDays(d.toLong())
            listOf(BackupNames.forDay(date), BackupNames.forDay(date, BackupNames.Kind.COMPLETE))
        }
        assertEquals(listOf("Manage Everything complete 2026-12-03.zip"), BackupNames.toDelete(names, 3, BackupNames.Kind.COMPLETE))
        assertEquals(listOf("Manage Everything backup 2026-12-03.xlsx", "Manage Everything backup 2026-12-04.xlsx"), BackupNames.toDelete(names, 2))
    }

    @Test
    fun aFolderShowsWithItsAppRootAndPath() {
        assertEquals("Drive · My Drive (me@example.com) › Backups › Manage Everything",
            BackupNames.folderPath("Drive", "My Drive (me@example.com)", listOf("Backups", "Manage Everything")))
        // A first folder named like the root is the root.
        assertEquals("Drive · My Drive (me@example.com) › Backups", BackupNames.folderPath("Drive", "My Drive (me@example.com)", listOf("My Drive", "Backups")))
        assertEquals("OneDrive › Backups", BackupNames.folderPath(null, "OneDrive", listOf("Backups")))
        assertEquals("Files · Backups", BackupNames.folderPath("Files", null, listOf("Backups")))
    }

    @Test
    fun thePhonesStorageIdsArePaths() {
        assertEquals(listOf("Documents", "Backups"), BackupNames.pathFromId("primary:Documents/Backups", "Backups"))
        assertEquals(listOf("Internal storage"), BackupNames.pathFromId("primary:", "Internal storage"))
        assertEquals(listOf("Backups"), BackupNames.pathFromId("acc=1;doc=encoded=abc", "Backups"))
    }
}
