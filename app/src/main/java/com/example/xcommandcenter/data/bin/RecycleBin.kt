package com.example.xcommandcenter.data.bin

import android.content.ContentValues
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import androidx.room.withTransaction
import androidx.sqlite.db.SupportSQLiteDatabase
import com.example.xcommandcenter.data.dao.BinDao
import com.example.xcommandcenter.data.db.AppDatabase
import com.example.xcommandcenter.data.entity.BinEntryEntity
import com.example.xcommandcenter.data.prefs.BinPrefsRepository
import com.example.xcommandcenter.data.repository.ReminderRepository
import com.example.xcommandcenter.domain.ItemRef
import com.example.xcommandcenter.domain.ItemType
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import org.json.JSONArray
import org.json.JSONObject

/**
 * The recycle bin (§2.83). Deleting goes through [keep]: in the delete's transaction, every row
 * the delete removes is read first (the item, what is stored with it, its links, tags and
 * reminders) and kept as JSON, column by column, so no item type needs code of its own here and a
 * column added later just takes its default on restore. Room's ids are AUTOINCREMENT, never
 * reused, so [restore] puts the rows back with their own ids, and links from other items find
 * them again. An entry is kept for the days set in Settings (see [BinPrefsRepository]).
 */
class RecycleBin(
    private val db: AppDatabase,
    private val dao: BinDao,
    private val prefs: BinPrefsRepository,
    private val reminders: () -> ReminderRepository,
    /** Deletes image files nothing needs any more, once entries leave the bin for good (§2.100). */
    private val sweepImages: suspend () -> Unit = {},
) {
    val entries: Flow<List<BinEntryEntity>> = dao.observeAll()

    /** The last thing put in the bin, for a snackbar with Undo; cleared once shown. */
    private val _lastKept = MutableStateFlow<BinEntryEntity?>(null)
    val lastKept: StateFlow<BinEntryEntity?> = _lastKept

    fun lastKeptShown(entry: BinEntryEntity) {
        _lastKept.compareAndSet(entry, null)
    }

    /**
     * Keeps [refs] (and what goes with them) in one entry named [title], then runs [delete], all in
     * one transaction. Nothing is kept for refs whose rows are already gone. [announce] offers Undo
     * on Home; not for something turned into something else.
     */
    suspend fun keep(refs: List<ItemRef>, title: String, announce: Boolean = true, delete: suspend () -> Unit) {
        val entry = db.withTransaction {
            val sql = db.openHelper.writableDatabase
            val (payload, count) = capture(sql, refs)
            delete()
            if (count == 0) null else {
                val e = BinEntryEntity(type = refs.first().type, itemId = refs.first().id, title = title.ifBlank { "Untitled" }, deletedAt = System.currentTimeMillis(), count = count, payload = payload)
                e.copy(id = dao.insert(e))
            }
        }
        if (entry != null && announce) _lastKept.value = entry
    }

    /** Keeps one item, titled from its own row. */
    suspend fun keep(ref: ItemRef, delete: suspend () -> Unit) = keep(listOf(ref), titleOf(ref), delete = delete)

    /** Moves image [imageId] of [owner] to the bin on its own (§2.100), as "Image of …". */
    suspend fun keepImage(imageId: Long, owner: ItemRef) {
        val title = "Image of ${titleOf(owner).ifBlank { "Untitled" }}"
        val entry = db.withTransaction {
            val sql = db.openHelper.writableDatabase
            val rows = JSONArray()
            sql.query("SELECT * FROM images WHERE id = ?", arrayOf<Any>(imageId)).use { c -> while (c.moveToNext()) rows.put(row(c)) }
            if (rows.length() == 0) return@withTransaction null
            sql.execSQL("DELETE FROM images WHERE id = ?", arrayOf<Any>(imageId))
            val payload = JSONObject().put("version", 1).put("moved", JSONArray()).put("rows", JSONObject().put("images", rows)).toString()
            val e = BinEntryEntity(type = owner.type, itemId = owner.id, title = title, deletedAt = System.currentTimeMillis(), count = 1, payload = payload)
            e.copy(id = dao.insert(e))
        }
        if (entry != null) _lastKept.value = entry
    }

    /** Why an entry couldn't be put back. */
    class RestoreException(message: String) : Exception(message)

    /**
     * Puts entry [id]'s rows back and removes the entry. A parent that is gone leaves the item at
     * the top level; links to items that are gone, and a gone link label, are dropped; tags are
     * matched by name. Ideas or plans moved up when it was deleted go back under it if they are
     * still where the delete put them. Throws [RestoreException] if it can't go back.
     */
    suspend fun restore(id: Long) {
        db.withTransaction {
            val entry = dao.get(id) ?: throw RestoreException("It is no longer in the bin.")
            val sql = db.openHelper.writableDatabase
            put(sql, JSONObject(entry.payload))
            dao.delete(id)
        }
        reminders().rescheduleAll()
    }

    suspend fun deleteForever(id: Long) {
        dao.delete(id)
        runCatching { sweepImages() }
    }

    suspend fun empty() {
        dao.deleteAll()
        runCatching { sweepImages() }
    }

    /** Deletes for good what has been in the bin longer than the days set; returns how many. */
    suspend fun purge(now: Long = System.currentTimeMillis()): Int =
        dao.deleteOlderThan(now - prefs.days.first() * DAY).also { if (it > 0) runCatching { sweepImages() } }

    /** The image files the bin's entries would bring back, so they are kept (§2.100). */
    suspend fun imageFiles(): Set<String> = dao.payloads().flatMapTo(HashSet()) { payload ->
        val rows = runCatching { JSONObject(payload).getJSONObject("rows").optJSONArray("images") }.getOrNull() ?: return@flatMapTo emptyList()
        (0 until rows.length()).map { rows.getJSONObject(it).optString("fileName") }.filter { it.isNotEmpty() }
    }

    // Reading what a delete removes.

    /** What each type keeps besides its own row: tables whose rows are its (by their column naming it). */
    private val owned: Map<ItemType, List<Pair<String, String>>> = mapOf(
        ItemType.TASK to listOf("checklist_items" to "taskId"),
        ItemType.HABIT to listOf("habit_marks" to "habitId"),
        ItemType.NOTE to listOf("note_list_items" to "noteId"),
        ItemType.BOOK to listOf("chapters" to "bookId"),
        ItemType.PERSON to listOf("person_profiles" to "personId", "person_items" to "personId"),
        ItemType.IDEA to listOf("idea_list_items" to "ideaId"),
        ItemType.DECISION to listOf(
            "decision_options" to "decisionId", "decision_criteria" to "decisionId",
            "decision_scores" to "decisionId", "decision_notes" to "decisionId",
        ),
    )

    private fun table(type: ItemType) = when (type) {
        ItemType.TASK -> "tasks"
        ItemType.HABIT -> "habits"
        ItemType.PLAN -> "plans"
        ItemType.NOTE -> "notes"
        ItemType.BOOK -> "books"
        ItemType.QUOTE -> "quotes"
        ItemType.BLOCK -> "blocks"
        ItemType.PERSON -> "people"
        ItemType.IDEA -> "ideas"
        ItemType.DECISION -> "decisions"
        ItemType.CHAPTER -> "chapters"
    }

    private suspend fun titleOf(ref: ItemRef): String = db.withTransaction {
        val column = when (ref.type) {
            ItemType.HABIT, ItemType.PERSON -> "name"
            ItemType.QUOTE -> "text"
            ItemType.DECISION -> "question"
            else -> "title"
        }
        db.openHelper.writableDatabase.query("SELECT $column FROM ${table(ref.type)} WHERE id = ?", arrayOf<Any>(ref.id)).use { c ->
            if (c.moveToFirst()) c.getString(0).orEmpty().lineSequence().firstOrNull().orEmpty().take(80) else ""
        }
    }

    private fun capture(sql: SupportSQLiteDatabase, refs: List<ItemRef>): Pair<String, Int> {
        val rows = LinkedHashMap<String, LinkedHashMap<String, JSONObject>>()
        fun add(table: String, where: String, vararg args: Any) {
            sql.query("SELECT * FROM $table WHERE $where", args).use { c ->
                while (c.moveToNext()) {
                    val row = row(c)
                    rows.getOrPut(table) { LinkedHashMap() }[row.toString()] = row
                }
            }
        }
        fun ids(query: String, vararg args: Any): List<Long> = sql.query(query, args).use { c -> buildList { while (c.moveToNext()) add(c.getLong(0)) } }

        var count = 0
        val moved = JSONArray()
        val all = refs.toSet()
        // Every item: its row, its own rows, then its links, tags and reminders (a book's chapters' too).
        val withRefs = refs.flatMap { ref ->
            if (ref.type == ItemType.BOOK) listOf(ref) + ids("SELECT id FROM chapters WHERE bookId = ?", ref.id).map { ItemRef(ItemType.CHAPTER, it) } else listOf(ref)
        }
        for (ref in refs) {
            val before = rows[table(ref.type)]?.size ?: 0
            add(table(ref.type), "id = ?", ref.id)
            if ((rows[table(ref.type)]?.size ?: 0) == before) continue
            count += 1
            owned[ref.type].orEmpty().forEach { (t, column) -> add(t, "$column = ?", ref.id) }
            if (ref.type == ItemType.BOOK) count += ids("SELECT id FROM chapters WHERE bookId = ?", ref.id).size
            // Plans and ideas under it move up a level when it goes; note which, to put them back.
            if (ref.type == ItemType.PLAN || ref.type == ItemType.IDEA) {
                ids("SELECT id FROM ${table(ref.type)} WHERE parentId = ?", ref.id).filter { ItemRef(ref.type, it) !in all }.forEach { child ->
                    moved.put(JSONObject().put("type", ref.type.name).put("id", child).put("under", ref.id))
                }
            }
        }
        for (ref in withRefs) {
            add("links", "(aType = ? AND aId = ?) OR (bType = ? AND bId = ?)", ref.type.name, ref.id, ref.type.name, ref.id)
            add("item_tags", "type = ? AND itemId = ?", ref.type.name, ref.id)
            add("reminders", "itemType = ? AND itemId = ?", ref.type.name, ref.id)
            add("images", "ownerType = ? AND ownerId = ?", ref.type.name, ref.id)
            add("item_levels", "itemType = ? AND itemId = ?", ref.type.name, ref.id)
        }
        rows["item_tags"]?.values?.map { it.getLong("tagId") }?.distinct()?.forEach { add("tags", "id = ?", it) }
        rows["links"]?.values?.mapNotNull { it.optLong("labelId", -1).takeIf { id -> id >= 0 && !it.isNull("labelId") } }?.distinct()?.forEach { add("link_labels", "id = ?", it) }

        val json = JSONObject().put("version", 1).put("moved", moved)
        val tables = JSONObject()
        rows.forEach { (t, r) -> tables.put(t, JSONArray(r.values.toList())) }
        json.put("rows", tables)
        return json.toString() to count
    }

    private fun row(c: Cursor): JSONObject {
        val o = JSONObject()
        for (i in 0 until c.columnCount) {
            val name = c.getColumnName(i)
            when (c.getType(i)) {
                Cursor.FIELD_TYPE_NULL -> o.put(name, JSONObject.NULL)
                Cursor.FIELD_TYPE_INTEGER -> o.put(name, c.getLong(i))
                Cursor.FIELD_TYPE_FLOAT -> o.put(name, c.getDouble(i))
                Cursor.FIELD_TYPE_BLOB -> o.put(name, android.util.Base64.encodeToString(c.getBlob(i), android.util.Base64.NO_WRAP))
                else -> o.put(name, c.getString(i))
            }
        }
        return o
    }

    // Putting rows back.

    /** Tables in the order rows go back: an item before its own rows, items before their links and tags. */
    private val order = listOf(
        "tasks", "checklist_items", "habits", "habit_marks", "plans", "notes", "note_list_items", "books", "chapters", "quotes",
        "blocks", "people", "person_profiles", "person_items", "ideas", "idea_list_items",
        "decisions", "decision_options", "decision_criteria", "decision_scores", "decision_notes", "link_labels", "tags", "item_tags", "links", "reminders",
        "images", "item_levels",
    )

    private fun exists(sql: SupportSQLiteDatabase, table: String, id: Long): Boolean =
        sql.query("SELECT 1 FROM $table WHERE id = ?", arrayOf<Any>(id)).use { it.moveToFirst() }

    private fun columns(sql: SupportSQLiteDatabase, table: String): Set<String> =
        sql.query("PRAGMA table_info($table)").use { c -> buildSet { while (c.moveToNext()) add(c.getString(c.getColumnIndexOrThrow("name"))) } }

    private fun put(sql: SupportSQLiteDatabase, json: JSONObject) {
        val tables = json.getJSONObject("rows")
        val tagIds = HashMap<Long, Long>()
        val labels = HashSet<Long>()
        // Parents set after everything is in, so an idea or plan can come back before its parent.
        val parents = mutableListOf<Triple<String, Long, Long>>()
        for (table in order) {
            val list = tables.optJSONArray(table) ?: continue
            val known = columns(sql, table)
            for (i in 0 until list.length()) {
                val row = list.getJSONObject(i)
                val values = ContentValues()
                row.keys().forEach { key -> if (key in known) putValue(values, key, row.get(key)) }
                when (table) {
                    "plans", "ideas" -> {
                        val parent = row.optLong("parentId", -1)
                        if (!row.isNull("parentId") && parent >= 0) parents += Triple(table, row.getLong("id"), parent)
                        values.putNull("parentId")
                    }
                    "chapters" -> if (!exists(sql, "books", row.getLong("bookId"))) throw RestoreException("Its book is no longer there.")
                    "blocks" -> {
                        // A schedule deleted meanwhile: the block goes to the first one.
                        val schedule = row.optLong("scheduleId", -1)
                        if (schedule >= 0 && !exists(sql, "schedules", schedule)) {
                            sql.query("SELECT id FROM schedules ORDER BY sortOrder, id LIMIT 1").use { c -> if (c.moveToFirst()) values.put("scheduleId", c.getLong(0)) }
                        }
                    }
                    "link_labels" -> {
                        val labelId = row.getLong("id")
                        // A label deleted meanwhile isn't brought back; links lose it (they'd have lost it anyway).
                        if (exists(sql, "link_labels", labelId)) labels += labelId
                        continue
                    }
                    "tags" -> {
                        val old = row.getLong("id")
                        val name = row.getString("name")
                        val existing = sql.query("SELECT id FROM tags WHERE name = ?", arrayOf<Any>(name)).use { c -> if (c.moveToFirst()) c.getLong(0) else null }
                        tagIds[old] = existing ?: run {
                            if (exists(sql, "tags", old)) values.remove("id")
                            sql.insert("tags", SQLiteDatabase.CONFLICT_ABORT, values)
                        }
                        continue
                    }
                    "item_tags" -> values.put("tagId", tagIds[row.getLong("tagId")] ?: continue)
                    "images" -> {
                        // An image back on its own needs its owner; with its owner, the owner is back already.
                        val owner = ItemType.valueOf(row.getString("ownerType"))
                        if (!exists(sql, table(owner), row.getLong("ownerId"))) {
                            if (tables.length() == 1) throw RestoreException("Its ${owner.singular.lowercase()} is no longer there.")
                            continue
                        }
                    }
                    "links" -> {
                        val a = ItemType.valueOf(row.getString("aType")) to row.getLong("aId")
                        val b = ItemType.valueOf(row.getString("bType")) to row.getLong("bId")
                        if (!exists(sql, table(a.first), a.second) || !exists(sql, table(b.first), b.second)) continue
                        if (!row.isNull("labelId") && row.getLong("labelId") !in labels) values.putNull("labelId")
                        sql.insert(table, SQLiteDatabase.CONFLICT_IGNORE, values)
                        continue
                    }
                }
                val inserted = sql.insert(table, if (table in OWN_ROWS) SQLiteDatabase.CONFLICT_ABORT else SQLiteDatabase.CONFLICT_IGNORE, values)
                if (inserted == -1L && table in OWN_ROWS) throw RestoreException("Something with its id is already there.")
            }
        }
        parents.forEach { (table, id, parent) ->
            if (exists(sql, table, parent)) sql.execSQL("UPDATE $table SET parentId = ? WHERE id = ?", arrayOf<Any>(parent, id))
        }
        // What moved up when it was deleted goes back under it, if still where it went.
        val moved = json.optJSONArray("moved") ?: JSONArray()
        for (i in 0 until moved.length()) {
            val m = moved.getJSONObject(i)
            val table = table(ItemType.valueOf(m.getString("type")))
            val under = m.getLong("under")
            val wasUnder = sql.query("SELECT parentId FROM $table WHERE id = ?", arrayOf<Any>(under)).use { c -> if (c.moveToFirst() && !c.isNull(0)) c.getLong(0) else null }
            sql.execSQL(
                "UPDATE $table SET parentId = ? WHERE id = ? AND parentId IS ?",
                arrayOf<Any?>(under, m.getLong("id"), wasUnder),
            )
        }
        // A chapter back among its book's: numbered again in order.
        tables.optJSONArray("chapters")?.let { list ->
            (0 until list.length()).map { list.getJSONObject(it).getLong("bookId") }.distinct().forEach { book ->
                val ids = sql.query("SELECT id FROM chapters WHERE bookId = ? ORDER BY position, id", arrayOf<Any>(book)).use { c -> buildList { while (c.moveToNext()) add(c.getLong(0)) } }
                ids.forEachIndexed { pos, id -> sql.execSQL("UPDATE chapters SET position = ? WHERE id = ?", arrayOf<Any>(pos, id)) }
            }
        }
    }

    private fun putValue(values: ContentValues, key: String, value: Any) {
        when (value) {
            JSONObject.NULL -> values.putNull(key)
            is Int -> values.put(key, value.toLong())
            is Long -> values.put(key, value)
            is Double -> values.put(key, value)
            is Boolean -> values.put(key, if (value) 1L else 0L)
            else -> values.put(key, value.toString())
        }
    }

    companion object {
        private const val DAY = 24L * 60 * 60 * 1000

        /** Item rows: putting one back where its id is taken is an error, not a skip. */
        private val OWN_ROWS = setOf("tasks", "habits", "plans", "notes", "books", "chapters", "quotes", "blocks", "people", "ideas", "decisions")
    }
}

/** Deletes through the bin when there is one (tests may leave it out), else for good. */
suspend fun RecycleBin?.keeping(ref: ItemRef, delete: suspend () -> Unit) {
    if (this == null) delete() else keep(ref, delete)
}
