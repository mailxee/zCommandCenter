package com.example.xcommandcenter.data.repository

import com.example.xcommandcenter.data.bin.keeping
import com.example.xcommandcenter.data.bin.RecycleBin
import androidx.room.RoomDatabase
import androidx.room.withTransaction
import com.example.xcommandcenter.data.backup.WordOutline
import com.example.xcommandcenter.domain.TextOutline
import com.example.xcommandcenter.data.dao.IdeaDao
import com.example.xcommandcenter.data.entity.IdeaEntity
import com.example.xcommandcenter.data.entity.IdeaListItemEntity
import com.example.xcommandcenter.domain.IdeaKind
import com.example.xcommandcenter.domain.ItemRef
import com.example.xcommandcenter.domain.ItemType
import com.example.xcommandcenter.domain.PlanTree
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

class IdeaRepository(
    private val dao: IdeaDao,
    private val notes: NoteRepository,
    private val reminders: ReminderRepository,
    /** For doing a change of several steps all or not at all; null in tests that build the repository alone. */
    private val database: RoomDatabase? = null,
    private val bin: RecycleBin? = null,
) {
    fun observeAll(): Flow<List<IdeaEntity>> = dao.observeAll()

    suspend fun get(id: Long): IdeaEntity? = dao.get(id)

    suspend fun listItems(ideaId: Long): List<IdeaListItemEntity> = dao.listItems(ideaId)

    /** List item texts per idea id, for the search. */
    fun observeListTexts(): Flow<Map<Long, List<String>>> =
        dao.observeAllListItems().map { items -> items.groupBy({ it.ideaId }, { it.text }) }

    /** Number of list items per idea id. */
    fun observeListCounts(): Flow<Map<Long, Int>> =
        dao.observeListCounts().map { counts -> counts.associate { it.ideaId to it.total } }

    /**
     * Rejects a parent that would put the idea inside its own subtree. [list], when given,
     * becomes the idea's whole list.
     */
    suspend fun save(idea: IdeaEntity, list: List<IdeaListItemEntity>? = null): Long {
        val parentId = idea.parentId
        if (idea.id != 0L && parentId != null) {
            val forbidden = PlanTree.subtreeIds(idea.id, dao.getAll(), { it.id }, { it.parentId })
            require(parentId !in forbidden) { "An idea can't go under itself or an idea below it" }
        }
        val id = dao.save(idea)
        if (list != null) dao.replaceListItems(id, list)
        return id
    }

    /** Puts the existing idea [id] under [parentId], refusing a move into its own subtree. */
    suspend fun moveUnder(id: Long, parentId: Long) {
        val forbidden = PlanTree.subtreeIds(id, dao.getAll(), { it.id }, { it.parentId })
        require(parentId !in forbidden) { "An idea can't go under itself or an idea below it" }
        dao.setParent(id, parentId)
    }

    suspend fun reorder(ids: List<Long>) = dao.reorder(ids)

    /** Also removes the reminders of what was deleted. */
    suspend fun delete(id: Long) {
        bin.keeping(ItemRef(ItemType.IDEA, id)) { dao.delete(id) }
        reminders.removeOrphans()
    }

    /** What [fromNote] made: the idea, and how many ideas went under it. */
    data class FromNote(val id: Long, val under: Int)

    /**
     * Makes note [noteId] into an idea of [kind] and deletes the note, in one transaction (§2.82).
     * The note's title (or the start of its text) becomes the idea and its text the explanation.
     * With [listAsIdeas] each item of its list becomes an idea under it (else the list is the
     * idea's list); with [textListsAsIdeas] so does each list typed into its text, nested as
     * indented, the rest of the text staying the explanation. An item's name and explanation are
     * split as an outline's are ("Name: more"). Its links, tags, reminders and priority move to the
     * idea. Null if the note is gone.
     */
    suspend fun fromNote(noteId: Long, kind: IdeaKind, listAsIdeas: Boolean = false, textListsAsIdeas: Boolean = false): FromNote? =
        inTransaction {
            val note = notes.get(noteId) ?: return@inTransaction null
            val items = notes.listItems(noteId).sortedBy { it.position }.map { it.text.trim() }.filter { it.isNotEmpty() }
            val outline = if (textListsAsIdeas) TextOutline.split(note.body) else TextOutline.Result(emptyList(), note.body.trim())
            val text = outline.rest
            val firstLine = text.lineSequence().firstOrNull { it.isNotBlank() }?.trim().orEmpty()
            val title = note.title.trim().ifBlank { firstLine.take(120) }.ifBlank { "Untitled" }
            val bodyText = if (note.title.isBlank()) text.removePrefix(firstLine).trim() else text
            val id = dao.save(IdeaEntity(title = title, body = bodyText, kind = kind, priority = note.priority, createdAt = note.createdAt))
            dao.replaceListItems(id, if (listAsIdeas) emptyList() else items.mapIndexed { i, t -> IdeaListItemEntity(ideaId = 0, position = i, text = t) })

            // The text's points first, as they come in it, then the list's items, each under the new idea.
            val points = outline.points + if (listAsIdeas) items.map { TextOutline.Point(it, 0, null) } else emptyList()
            val made = ArrayList<Long>(points.size)
            val nextOrder = HashMap<Long, Int>()
            points.forEach { point ->
                val parent = point.parent?.let(made::get) ?: id
                val order = nextOrder.getOrDefault(parent, 0)
                nextOrder[parent] = order + 1
                val (name, explanation) = nameOf(point.text)
                made += dao.save(IdeaEntity(title = name, body = explanation, parentId = parent, sortOrder = order, createdAt = note.createdAt))
            }

            val from = ItemRef(ItemType.NOTE, noteId)
            val to = ItemRef(ItemType.IDEA, id)
            dao.moveLinks(from, to)
            dao.moveTags(ItemType.NOTE, noteId, ItemType.IDEA, id)
            reminders.replace(to, reminders.times(from))
            notes.deleteForGood(noteId)
            FromNote(id, made.size)
        }

    /** A list item's name and explanation, as an outline's point: a **bold** start, the text before a ":", or its first sentence. */
    private fun nameOf(text: String): Pair<String, String> {
        val bold = Regex("""^\*\*(.+?)\*\*(.*)$""").matchEntire(text)
        val runs = if (bold != null) listOf(bold.groupValues[1] to true, bold.groupValues[2] to false) else listOf(text to false)
        val (name, explanation) = WordOutline.split(runs.map { (t, b) -> t.replace("**", "") to b })
        return name to explanation
    }

    private suspend fun <T> inTransaction(block: suspend () -> T): T = if (database != null) database.withTransaction { block() } else block()
}
