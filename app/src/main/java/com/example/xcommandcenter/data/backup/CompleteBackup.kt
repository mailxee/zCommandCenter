package com.example.xcommandcenter.data.backup

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.net.Uri
import android.os.Build
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.byteArrayPreferencesKey
import androidx.datastore.preferences.core.doublePreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.room.Room
import androidx.sqlite.db.SupportSQLiteDatabase
import com.example.xcommandcenter.data.db.AppDatabase
import com.example.xcommandcenter.data.prefs.settingsStore
import com.example.xcommandcenter.data.repository.ReminderRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.time.Instant
import java.util.Base64
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/**
 * The complete backup (§2.89): every row of every table and every setting, in one zip file,
 * where the Excel workbook carries the items but not revision progress, the recycle bin, the
 * maps' arrangements or most settings.
 *
 * Inside the zip: `manifest.json` (what made it), `database.sqlite` (a database of the app's own
 * schema holding a copy of every table) and `settings.json` (every saved setting, typed). Rows are
 * copied table by table, by column name, so nothing here needs to know the tables: one added later
 * is backed up too. A backup from an older version is brought up to date by the app's own
 * migrations before it is read; one from a newer version is refused.
 */
class CompleteBackup(
    private val context: Context,
    private val database: AppDatabase,
    private val reminders: ReminderRepository,
    /** The images folder (§2.100); its files go in the backup's `images/`. */
    private val images: () -> com.example.xcommandcenter.data.repository.ImageRepository? = { null },
) {
    private val work get() = File(context.cacheDir, "complete-backup")

    /**
     * Writes a complete backup to [out], with [extra] entries after its own (the web app's
     * snapshot, §2.94; restoring ignores them). With [withImages], the image files that items or
     * the recycle bin name go in `images/` (§2.100); one missing from the folder is left out.
     * Returns how many rows went in.
     */
    suspend fun write(out: OutputStream, extra: Map<String, ByteArray> = emptyMap(), withImages: Boolean = false): Int = withContext(Dispatchers.IO) {
        val repo = images()
        val pictures: List<Pair<String, Uri>> = if (withImages && repo != null) {
            repo.keptNames().sorted().mapNotNull { name -> repo.uriOf(name)?.let { name to it } }
        } else emptyList()
        val dir = fresh()
        try {
            val file = File(dir, DB_ENTRY)
            createEmpty(file)
            var rows = 0
            SQLiteDatabase.openDatabase(file.path, null, SQLiteDatabase.OPEN_READWRITE).use { target ->
                target.beginTransaction()
                try {
                    // One transaction on the app's database: a consistent picture, whatever runs meanwhile.
                    database.runInTransaction {
                        val live = database.openHelper.writableDatabase
                        for (table in tables(live)) {
                            target.delete(table, null, null)
                            rows += copy(live.query("SELECT * FROM `$table`"), columns(target, table)) { target.insertOrThrow(table, null, it) }
                        }
                        target.delete(SEQUENCE, null, null)
                        copy(live.query("SELECT * FROM $SEQUENCE"), setOf("name", "seq")) { target.insertOrThrow(SEQUENCE, null, it) }
                    }
                    target.setTransactionSuccessful()
                } finally {
                    target.endTransaction()
                }
            }
            val settings = encodeSettings(context.settingsStore.data.first())
            ZipOutputStream(out).use { zip ->
                zip.putNextEntry(ZipEntry(MANIFEST))
                zip.write(manifest().put("images", pictures.size).toString(2).toByteArray())
                zip.closeEntry()
                zip.putNextEntry(ZipEntry(DB_ENTRY))
                file.inputStream().use { it.copyTo(zip) }
                zip.closeEntry()
                zip.putNextEntry(ZipEntry(SETTINGS))
                zip.write(settings.toString(2).toByteArray())
                zip.closeEntry()
                pictures.forEach { (name, uri) ->
                    val input = runCatching { context.contentResolver.openInputStream(uri) }.getOrNull() ?: return@forEach
                    input.use {
                        zip.putNextEntry(ZipEntry(IMAGES + name))
                        it.copyTo(zip)
                        zip.closeEntry()
                    }
                }
                extra.forEach { (name, bytes) ->
                    zip.putNextEntry(ZipEntry(name))
                    zip.write(bytes)
                    zip.closeEntry()
                }
            }
            rows
        } finally {
            dir.deleteRecursively()
        }
    }

    /** Writes a complete backup, images included, to the file at [uri]. */
    suspend fun write(uri: Uri): Int {
        val out = context.contentResolver.openOutputStream(uri, "wt") ?: error("Can't write to the chosen file")
        return out.use { write(it, withImages = true) }
    }

    /**
     * What a restore brought back: [images] files put in the images folder, [imagesLeft] in the
     * backup but not put back (no folder was given, or the folder couldn't be written to).
     */
    data class Restored(val rows: Int, val createdAt: String?, val images: Int = 0, val imagesLeft: Int = 0)

    /** How many images the backup at [uri] carries, from its manifest; 0 for an older backup or one that can't be read. */
    suspend fun imageCount(uri: Uri): Int = withContext(Dispatchers.IO) {
        runCatching {
            context.contentResolver.openInputStream(uri)?.use { input ->
                ZipInputStream(input).use { zip ->
                    while (true) {
                        val entry = zip.nextEntry ?: break
                        if (entry.name == MANIFEST) return@runCatching JSONObject(zip.readBounded(MAX_TEXT).decodeToString()).optInt("images", 0)
                    }
                    0
                }
            } ?: 0
        }.getOrDefault(0)
    }

    /**
     * Replaces every row and setting with the backup in [input]. The file is read and checked in
     * full first; anything wrong throws an [ImportException] and the current data stays. The
     * daily backup's own settings (its folder, what it saves, how many it keeps) are this phone's
     * and stay as they are: Android ties access to the folder to this install.
     */
    suspend fun restore(input: InputStream, imagesFolder: Uri? = null): Restored = withContext(Dispatchers.IO) {
        val dir = fresh()
        try {
            val file = File(dir, DB_ENTRY)
            val staged = File(dir, "images").apply { mkdirs() }
            var manifest: JSONObject? = null
            var settings: JSONObject? = null
            var sawDb = false
            ZipInputStream(input).use { zip ->
                while (true) {
                    val entry = zip.nextEntry ?: break
                    when (entry.name) {
                        MANIFEST -> manifest = JSONObject(zip.readBounded(MAX_TEXT).decodeToString())
                        SETTINGS -> settings = JSONObject(zip.readBounded(MAX_TEXT).decodeToString())
                        DB_ENTRY -> {
                            file.outputStream().use { out -> zip.copyBounded(out, MAX_DB) }
                            sawDb = true
                        }
                        else -> {
                            // Only this app's image names: nothing else is written, and no path leaves the folder.
                            val name = entry.name.removePrefix(IMAGES)
                            if (entry.name.startsWith(IMAGES) && com.example.xcommandcenter.data.repository.ImageRepository.OURS.matches(name)) {
                                File(staged, name).outputStream().use { out -> zip.copyBounded(out, MAX_IMAGE) }
                            }
                        }
                    }
                }
            }
            val m = manifest
            if (m == null || !sawDb || settings == null || m.optString("app") != APP) throw ImportException(NOT_ONE)
            if (m.optInt("format", 0) > FORMAT) throw ImportException(NEWER)
            val version = runCatching {
                SQLiteDatabase.openDatabase(file.path, null, SQLiteDatabase.OPEN_READONLY).use { it.version }
            }.getOrElse { throw ImportException(NOT_ONE) }
            if (version > AppDatabase.VERSION) throw ImportException(NEWER)
            if (version < 1) throw ImportException(NOT_ONE)
            // An older backup: the app's own migrations bring it up to date, as they would the app.
            runCatching { openRoom(file).apply { openHelper.writableDatabase }.close() }
                .onFailure { throw ImportException("This backup couldn't be brought up to date with this version of the app. Nothing was restored.") }
            val parsed = decodeSettings(settings)

            reminders.cancelAll()
            var rows = 0
            SQLiteDatabase.openDatabase(file.path, null, SQLiteDatabase.OPEN_READONLY).use { source ->
                database.runInTransaction {
                    val live = database.openHelper.writableDatabase
                    live.execSQL("PRAGMA defer_foreign_keys = ON")
                    val from = tables(source).toSet()
                    for (table in tables(live)) {
                        live.delete(table, null, null)
                        if (table !in from) continue
                        rows += copy(source.rawQuery("SELECT * FROM `$table`", null), columns(live, table)) {
                            live.insert(table, SQLiteDatabase.CONFLICT_ABORT, it)
                        }
                    }
                    live.delete(SEQUENCE, null, null)
                    copy(source.rawQuery("SELECT * FROM $SEQUENCE", null), setOf("name", "seq")) {
                        live.insert(SEQUENCE, SQLiteDatabase.CONFLICT_ABORT, it)
                    }
                }
            }
            context.settingsStore.edit { prefs ->
                val kept = prefs.asMap().filterKeys { isLocal(it.name) }
                prefs.clear()
                parsed.filterKeys { !isLocal(it.name) }.forEach { (key, value) -> prefs.putAny(key, value) }
                kept.forEach { (key, value) -> prefs.putAny(key, value) }
            }
            reminders.rescheduleAll()
            val pictures = staged.listFiles().orEmpty().sortedBy { it.name }
            var put = 0
            val repo = images()
            if (pictures.isNotEmpty() && imagesFolder != null && repo != null) {
                runCatching { repo.setFolder(imagesFolder) }
                for (picture in pictures) {
                    if (runCatching { repo.putFile(picture.name, picture.readBytes()) }.isSuccess) put++
                }
            }
            Restored(rows, m.optString("createdAt").ifEmpty { null }, put, pictures.size - put)
        } finally {
            dir.deleteRecursively()
        }
    }

    suspend fun restore(uri: Uri, imagesFolder: Uri? = null): Restored {
        val input = context.contentResolver.openInputStream(uri) ?: throw ImportException("The chosen file can't be opened.")
        return input.use { restore(it, imagesFolder) }
    }

    private fun fresh(): File = work.apply { deleteRecursively(); mkdirs() }

    /** A database of the app's schema with no rows (no sample data: Room's create callback isn't added). */
    private fun createEmpty(file: File) {
        openRoom(file).apply { openHelper.writableDatabase }.close()
        SQLiteDatabase.openDatabase(file.path, null, SQLiteDatabase.OPEN_READWRITE).use { db ->
            // A plain file, no write-ahead log beside it, so the one file is the whole database.
            db.disableWriteAheadLogging()
            tables(db).forEach { db.delete(it, null, null) }
            db.delete(SEQUENCE, null, null)
        }
        File(file.path + "-wal").delete()
        File(file.path + "-shm").delete()
    }

    private fun openRoom(file: File): AppDatabase =
        Room.databaseBuilder(context, AppDatabase::class.java, file.absolutePath)
            .addMigrations(*AppDatabase.MIGRATIONS)
            .setJournalMode(androidx.room.RoomDatabase.JournalMode.TRUNCATE)
            .build()

    private fun manifest() = JSONObject().apply {
        val info = runCatching { context.packageManager.getPackageInfo(context.packageName, 0) }.getOrNull()
        put("app", APP)
        put("format", FORMAT)
        put("databaseVersion", AppDatabase.VERSION)
        put("appVersion", info?.versionName ?: "")
        put("appVersionCode", info?.let { if (Build.VERSION.SDK_INT >= 28) it.longVersionCode else @Suppress("DEPRECATION") it.versionCode.toLong() } ?: 0L)
        put("createdAt", Instant.now().toString())
    }

    companion object {
        const val MIME = "application/zip"
        private const val APP = "Manage Everything"
        private const val FORMAT = 1
        private const val MANIFEST = "manifest.json"
        private const val DB_ENTRY = "database.sqlite"
        private const val SETTINGS = "settings.json"
        private const val SEQUENCE = "sqlite_sequence"
        private const val MAX_TEXT = 16L shl 20
        private const val MAX_DB = 1L shl 30
        private const val IMAGES = "images/"
        private const val MAX_IMAGE = 64L shl 20
        const val NOT_ONE = "This file isn't a Manage Everything complete backup. Nothing was restored."
        const val NEWER = "This backup was made by a newer version of the app. Update the app, then restore it. Nothing was restored."

        /** The daily backup's settings: this phone's, never taken from a backup or replaced by one. */
        fun isLocal(key: String): Boolean = key.startsWith("auto_backup_") || key.startsWith("desktop_") || key == com.example.xcommandcenter.data.repository.ImageRepository.FOLDER_KEY

        /** The app's own tables in [db]: Room's bookkeeping and SQLite's are left out. */
        private fun tables(db: SupportSQLiteDatabase): List<String> =
            db.query("SELECT name FROM sqlite_master WHERE type = 'table'").use(::names)

        private fun tables(db: SQLiteDatabase): List<String> =
            db.rawQuery("SELECT name FROM sqlite_master WHERE type = 'table'", null).use(::names)

        private fun names(c: Cursor): List<String> = buildList {
            while (c.moveToNext()) {
                val n = c.getString(0)
                if (!n.startsWith("sqlite_") && n != "android_metadata" && n != "room_master_table") add(n)
            }
        }

        private fun columns(db: SupportSQLiteDatabase, table: String): Set<String> =
            db.query("PRAGMA table_info(`$table`)").use { c -> buildSet { while (c.moveToNext()) add(c.getString(c.getColumnIndexOrThrow("name"))) } }

        private fun columns(db: SQLiteDatabase, table: String): Set<String> =
            db.rawQuery("PRAGMA table_info(`$table`)", null).use { c -> buildSet { while (c.moveToNext()) add(c.getString(c.getColumnIndexOrThrow("name"))) } }

        /** Each row of [rows], its columns that [into] has, handed to [insert]; returns the count. */
        private fun copy(rows: Cursor, into: Set<String>, insert: (ContentValues) -> Unit): Int = rows.use { c ->
            var n = 0
            val wanted = c.columnNames.withIndex().filter { it.value in into }
            while (c.moveToNext()) {
                val values = ContentValues()
                for ((i, name) in wanted) {
                    when (c.getType(i)) {
                        Cursor.FIELD_TYPE_NULL -> values.putNull(name)
                        Cursor.FIELD_TYPE_INTEGER -> values.put(name, c.getLong(i))
                        Cursor.FIELD_TYPE_FLOAT -> values.put(name, c.getDouble(i))
                        Cursor.FIELD_TYPE_BLOB -> values.put(name, c.getBlob(i))
                        else -> values.put(name, c.getString(i))
                    }
                }
                insert(values)
                n++
            }
            n
        }

        /** Every setting as `{"key": {"t": type, "v": value}}`, so each comes back with its own type. */
        fun encodeSettings(prefs: Preferences): JSONObject = JSONObject().apply {
            prefs.asMap().forEach { (key, value) ->
                if (isLocal(key.name)) return@forEach
                val (type, v) = when (value) {
                    is Boolean -> "boolean" to value
                    is Int -> "int" to value
                    is Long -> "long" to value
                    is Float -> "float" to value.toDouble()
                    is Double -> "double" to value
                    is String -> "string" to value
                    is Set<*> -> "stringSet" to JSONArray(value.map { it.toString() })
                    is ByteArray -> "bytes" to Base64.getEncoder().encodeToString(value)
                    else -> return@forEach
                }
                put(key.name, JSONObject().put("t", type).put("v", v))
            }
        }

        fun decodeSettings(json: JSONObject): Map<Preferences.Key<*>, Any> = buildMap {
            for (name in json.keys()) {
                val o = json.optJSONObject(name) ?: continue
                runCatching {
                    when (o.getString("t")) {
                        "boolean" -> put(booleanPreferencesKey(name), o.getBoolean("v"))
                        "int" -> put(intPreferencesKey(name), o.getInt("v"))
                        "long" -> put(longPreferencesKey(name), o.getLong("v"))
                        "float" -> put(floatPreferencesKey(name), o.getDouble("v").toFloat())
                        "double" -> put(doublePreferencesKey(name), o.getDouble("v"))
                        "string" -> put(stringPreferencesKey(name), o.getString("v"))
                        "stringSet" -> o.getJSONArray("v").let { a -> put(stringSetPreferencesKey(name), (0 until a.length()).map(a::getString).toSet()) }
                        "bytes" -> put(byteArrayPreferencesKey(name), Base64.getDecoder().decode(o.getString("v")))
                    }
                }
            }
        }

        @Suppress("UNCHECKED_CAST")
        private fun MutablePreferences.putAny(key: Preferences.Key<*>, value: Any) {
            set(key as Preferences.Key<Any>, value)
        }

        private fun InputStream.readBounded(max: Long): ByteArray {
            val out = java.io.ByteArrayOutputStream()
            copyBounded(out, max)
            return out.toByteArray()
        }

        /** Copies at most [max] bytes; a bigger entry isn't one of ours. */
        private fun InputStream.copyBounded(out: OutputStream, max: Long) {
            val buffer = ByteArray(64 * 1024)
            var total = 0L
            while (true) {
                val n = read(buffer)
                if (n < 0) break
                total += n
                if (total > max) throw ImportException(NOT_ONE)
                out.write(buffer, 0, n)
            }
        }
    }
}
