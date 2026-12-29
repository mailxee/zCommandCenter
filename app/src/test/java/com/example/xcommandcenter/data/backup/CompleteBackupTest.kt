package com.example.xcommandcenter.data.backup

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.doublePreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.mutablePreferencesOf
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.test.core.app.ApplicationProvider
import com.example.xcommandcenter.XCommandCenterApp
import com.example.xcommandcenter.data.entity.IdeaEntity
import com.example.xcommandcenter.data.prefs.settingsStore
import com.example.xcommandcenter.domain.AppMode
import com.example.xcommandcenter.domain.ItemRef
import com.example.xcommandcenter.domain.ItemType
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/** A complete backup brings back every table and setting, keeps this phone's daily backup settings, and refuses what isn't one (§2.89). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class CompleteBackupTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val c = (context as XCommandCenterApp).container
    private val keepKey = intPreferencesKey("auto_backup_keep")
    private val modeKey = stringPreferencesKey("app_mode")

    @Before
    fun clearSettings() = runBlocking<Unit> {
        context.settingsStore.edit { it.clear() }
    }

    private fun backup(): ByteArray = runBlocking { ByteArrayOutputStream().also { c.completeBackup.write(it) }.toByteArray() }

    private fun restore(bytes: ByteArray) = runBlocking { c.completeBackup.restore(ByteArrayInputStream(bytes)) }

    @Test
    fun everythingComesBackButTheDailyBackupSettingsStay() = runBlocking {
        val kept = c.ideaRepository.save(IdeaEntity(title = "Kept idea"))
        val binned = c.ideaRepository.save(IdeaEntity(title = "Binned idea"))
        c.ideaRepository.delete(binned)
        c.revisionRepository.addSet(ItemRef(ItemType.IDEA, kept))
        c.modeRepository.setMode(AppMode.THINK)
        context.settingsStore.edit { it[keepKey] = 14 }
        val bins = c.recycleBin.entries.first().size
        val sets = c.revisionRepository.setIds()
        val bytes = backup()

        // Things change after the backup.
        c.backupRepository.deleteEverything()
        val later = c.ideaRepository.save(IdeaEntity(title = "Made later"))
        c.modeRepository.setMode(AppMode.DO)
        context.settingsStore.edit { it[keepKey] = 3 }

        val restored = restore(bytes)
        assertTrue(restored.rows > 0)
        assertNotNull(restored.createdAt)
        assertEquals("Kept idea", c.ideaRepository.get(kept)?.title)
        assertNull(c.ideaRepository.get(later))
        assertEquals(bins, c.recycleBin.entries.first().size)
        assertTrue(bins > 0)
        assertEquals(sets, c.revisionRepository.setIds())
        val prefs = context.settingsStore.data.first()
        assertEquals(AppMode.THINK.name, prefs[modeKey])
        assertEquals("the daily backup's settings are this phone's", 3, prefs[keepKey])
        // Ids aren't handed out again, so the bin's entries can still come back as themselves.
        assertTrue(c.ideaRepository.save(IdeaEntity(title = "After")) > binned)
    }

    @Test
    fun aFileThatIsNotABackupChangesNothing() = runBlocking {
        val id = c.ideaRepository.save(IdeaEntity(title = "Still here"))
        val junk = ByteArrayOutputStream().also { out ->
            ZipOutputStream(out).use { it.putNextEntry(ZipEntry("hello.txt")); it.write("hi".toByteArray()); it.closeEntry() }
        }.toByteArray()
        for (bytes in listOf(junk, "not a zip".toByteArray())) {
            try {
                restore(bytes)
                fail("restored a file that isn't a backup")
            } catch (e: ImportException) {
                assertEquals(CompleteBackup.NOT_ONE, e.message)
            }
        }
        assertEquals("Still here", c.ideaRepository.get(id)?.title)
    }

    @Test
    fun imagesInABackupWithNoFolderGivenAreCountedAsNotPutBackAndOtherNamesAreIgnored() = runBlocking {
        val entries = linkedMapOf<String, ByteArray>()
        ZipInputStream(ByteArrayInputStream(backup())).use { zip ->
            while (true) entries[(zip.nextEntry ?: break).name] = zip.readBytes()
        }
        entries["images/idea-1-a1b2c3.jpg"] = byteArrayOf(1, 2, 3)
        entries["images/../escape.jpg"] = byteArrayOf(4)
        entries["images/holiday.jpg"] = byteArrayOf(5)
        val bytes = ByteArrayOutputStream().also { out ->
            ZipOutputStream(out).use { zip -> entries.forEach { (n, b) -> zip.putNextEntry(ZipEntry(n)); zip.write(b); zip.closeEntry() } }
        }.toByteArray()
        val restored = restore(bytes)
        assertEquals(0, restored.images)
        assertEquals(1, restored.imagesLeft)
    }

    @Test
    fun aBackupFromANewerVersionIsRefused() = runBlocking {
        val id = c.ideaRepository.save(IdeaEntity(title = "Untouched"))
        val dir = File(context.cacheDir, "newer").apply { deleteRecursively(); mkdirs() }
        val entries = mutableMapOf<String, ByteArray>()
        ZipInputStream(ByteArrayInputStream(backup())).use { zip ->
            while (true) entries[(zip.nextEntry ?: break).name] = zip.readBytes()
        }
        val db = File(dir, "db").apply { writeBytes(entries.getValue("database.sqlite")) }
        SQLiteDatabase.openDatabase(db.path, null, SQLiteDatabase.OPEN_READWRITE).use { it.version = 999 }
        entries["database.sqlite"] = db.readBytes()
        val bytes = ByteArrayOutputStream().also { out ->
            ZipOutputStream(out).use { zip -> entries.forEach { (n, b) -> zip.putNextEntry(ZipEntry(n)); zip.write(b); zip.closeEntry() } }
        }.toByteArray()
        try {
            restore(bytes)
            fail("restored a newer backup")
        } catch (e: ImportException) {
            assertEquals(CompleteBackup.NEWER, e.message)
        }
        assertEquals("Untouched", c.ideaRepository.get(id)?.title)
    }

    @Test
    fun settingsKeepTheirTypes() {
        val prefs = mutablePreferencesOf(
            booleanPreferencesKey("b") to true,
            intPreferencesKey("i") to 7,
            longPreferencesKey("l") to (1L shl 40),
            floatPreferencesKey("f") to 1.5f,
            doublePreferencesKey("d") to 2.25,
            stringPreferencesKey("s") to "text",
            stringSetPreferencesKey("ss") to setOf("a", "b"),
            intPreferencesKey("auto_backup_keep") to 30,
        )
        val back = CompleteBackup.decodeSettings(org.json.JSONObject(CompleteBackup.encodeSettings(prefs).toString()))
        assertEquals(prefs.asMap().filterKeys { !CompleteBackup.isLocal(it.name) }, back)
    }
}
