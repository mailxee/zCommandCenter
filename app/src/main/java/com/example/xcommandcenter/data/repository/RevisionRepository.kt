package com.example.xcommandcenter.data.repository

import com.example.xcommandcenter.data.backup.WordOutline
import com.example.xcommandcenter.data.dao.IdeaDao
import com.example.xcommandcenter.data.dao.NoteDao
import com.example.xcommandcenter.data.dao.RevisionDao
import com.example.xcommandcenter.data.entity.IdeaEntity
import com.example.xcommandcenter.data.entity.NoteEntity
import com.example.xcommandcenter.data.entity.RevisionCardEntity
import com.example.xcommandcenter.data.entity.RevisionSetEntity
import com.example.xcommandcenter.data.prefs.RevisionPrefsRepository
import com.example.xcommandcenter.domain.IdeaKind
import com.example.xcommandcenter.domain.ItemRef
import com.example.xcommandcenter.domain.ItemType
import com.example.xcommandcenter.domain.Spaced
import com.example.xcommandcenter.domain.TextOutline
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import java.time.LocalDate
import java.time.ZoneId

/**
 * The Revise tab (§2.86): sets of ideas or notes to revise, each item's spaced repetition, and a
 * set as a tree to read. A set is an idea with the ideas under it (as they are now, so ideas added
 * under it later join), or a note, whose lists read as points under it.
 */
class RevisionRepository(
    private val dao: RevisionDao,
    private val ideas: IdeaDao,
    private val notes: NoteDao,
    private val prefs: RevisionPrefsRepository,
    private val clock: () -> Long = System::currentTimeMillis,
    private val zone: () -> ZoneId = ZoneId::systemDefault,
) {
    /** One line of the Revise tab. [revised] is the share of its items reviewed at least once. */
    data class SetSummary(
        val set: RevisionSetEntity,
        val title: String,
        val kind: IdeaKind?,
        val count: Int,
        val due: Int,
        val new: Int,
        val revised: Float,
        val nextDue: Long?,
        val lastReviewed: Long?,
    )

    /** The tab's top card: what today's review holds. */
    data class Today(val due: Int, val new: Int, val reviewedToday: Int, val streak: Int) {
        val total: Int get() = due + new
    }

    /** One place in a set's tree: an idea or a note (with [ref]), or a point of a note's lists. */
    data class Node(
        val key: String,
        val ref: ItemRef?,
        val title: String,
        val body: String,
        val list: List<String>,
        val kind: IdeaKind?,
        val parent: String?,
        val children: List<String>,
    )

    data class Tree(val set: RevisionSetEntity, val root: String, val nodes: Map<String, Node>, val order: List<String>) {
        fun node(key: String) = nodes.getValue(key)
        fun keyOf(ref: ItemRef): String? = key(ref).takeIf { it in nodes }
    }

    val newPerDay: Flow<Int> = prefs.newPerDay

    suspend fun setNewPerDay(n: Int) = prefs.setNewPerDay(n)

    /** The set rooted at [ref], if there is one: for "Add to revision" or "Remove from revision". */
    fun observeSetFor(ref: ItemRef): Flow<RevisionSetEntity?> =
        dao.observeSets().map { sets -> sets.firstOrNull { it.type == ref.type && it.itemId == ref.id } }

    /** Each set whose idea or note is still there, with its counts. */
    fun observeSets(): Flow<List<SetSummary>> = combine(dao.observeSets(), dao.observeCards(), ideas.observeAll(), notes.observeAll(), prefs.newPerDay) { sets, cards, allIdeas, allNotes, perDay ->
        val now = clock()
        val end = endOfDay(now)
        val byRef = cards.associateBy { ItemRef(it.type, it.itemId) }
        val world = World(allIdeas, allNotes)
        var allowance = allowance(cards, perDay, now)
        sets.mapNotNull { set ->
            val members = world.members(set) ?: return@mapNotNull null
            val own = members.mapNotNull { byRef[it] }
            val new = own.count { it.due == null }
            val newToday = minOf(new, allowance).also { allowance -= it }
            SetSummary(
                set, world.title(set), world.kind(set), members.size,
                due = own.count { it.due != null && it.due <= end }, new = newToday,
                revised = if (members.isEmpty()) 0f else own.count { it.reviews > 0 } / members.size.toFloat(),
                nextDue = own.mapNotNull { it.due }.filter { it > end }.minOrNull(),
                lastReviewed = own.mapNotNull { it.lastReviewed }.maxOrNull(),
            )
        }
    }

    fun observeToday(): Flow<Today> = combine(observeSets(), dao.observeCards()) { sets, cards ->
        val now = clock()
        val start = startOfDay(now)
        val reviewed = cards.count { (it.lastReviewed ?: 0) >= start }
        Today(sets.sumOf { it.due }, sets.sumOf { it.new }, reviewed, streak(cards, now))
    }

    /** Makes [ref] a revision set (with what is under it, for an idea, when [includeBelow]). */
    suspend fun addSet(ref: ItemRef, includeBelow: Boolean = true): Long {
        val existing = dao.sets().firstOrNull { it.type == ref.type && it.itemId == ref.id }
        val id = existing?.id ?: dao.insertSet(RevisionSetEntity(type = ref.type, itemId = ref.id, includeBelow = includeBelow, createdAt = clock()))
        sync()
        return id
    }

    suspend fun removeSet(id: Long) {
        dao.deleteSet(id)
        sync()
    }

    /** How many items adding [ref] would bring: it, and for an idea those under it. */
    suspend fun countFor(ref: ItemRef, includeBelow: Boolean): Int =
        World(ideas.getAll(), emptyList()).members(RevisionSetEntity(type = ref.type, itemId = ref.id, includeBelow = includeBelow), noteExists = true)?.size ?: 0

    /**
     * Gives every item in a set a card (new ones not yet due) and drops the cards of items no
     * longer in any set. An item that is gone (deleted, perhaps in the recycle bin) keeps its card,
     * so it comes back with its progress if put back.
     */
    suspend fun sync() {
        val world = World(ideas.getAll(), notes.getAll())
        val members = dao.sets().flatMap { world.members(it).orEmpty() }.toSet()
        val cards = dao.cards()
        val have = cards.map { ItemRef(it.type, it.itemId) }.toSet()
        dao.insertCards((members - have).map { RevisionCardEntity(type = it.type, itemId = it.id) })
        dao.deleteCards(cards.filter { ItemRef(it.type, it.itemId).let { r -> r !in members && world.exists(r) } }.map { it.id })
    }

    /**
     * Today's review, in order: what is due (soonest first), then new items, a set at a time in
     * reading order, up to the new ideas a day. Only set [setId]'s when given.
     */
    suspend fun queue(setId: Long? = null): List<ItemRef> {
        sync()
        val now = clock()
        val end = endOfDay(now)
        val world = World(ideas.getAll(), notes.getAll())
        val cards = dao.cards()
        val byRef = cards.associateBy { ItemRef(it.type, it.itemId) }
        val sets = dao.sets()
        val order = LinkedHashSet<ItemRef>()
        sets.forEach { set -> world.members(set)?.let(order::addAll) }
        val chosen = if (setId == null) order else sets.firstOrNull { it.id == setId }?.let { world.members(it) }.orEmpty().toSet()
        val due = chosen.mapNotNull { byRef[it] }.filter { it.due != null && it.due <= end }.sortedBy { it.due }.map { ItemRef(it.type, it.itemId) }
        val allowance = allowance(cards, prefs.newPerDay.first(), now)
        val new = order.filter { it in chosen && byRef[it]?.due == null }.take(allowance)
        return due + new
    }

    suspend fun card(ref: ItemRef): RevisionCardEntity? = dao.card(ref.type, ref.id)

    fun observeCards(): Flow<List<RevisionCardEntity>> = dao.observeCards()

    suspend fun setIds(): List<Long> = dao.sets().map { it.id }

    /** Records how well [ref] was remembered and sets when it comes back. */
    suspend fun rate(ref: ItemRef, rating: Spaced.Rating) {
        val now = clock()
        val card = dao.card(ref.type, ref.id) ?: RevisionCardEntity(type = ref.type, itemId = ref.id).also { dao.insertCards(listOf(it)) }.let { dao.card(ref.type, ref.id)!! }
        val next = Spaced.rate(card.state, rating)
        dao.update(
            card.copy(
                due = now + next.dueInMinutes * 60_000, introducedAt = card.introducedAt ?: now,
                intervalDays = next.state.intervalDays, ease = next.state.ease, reps = next.state.reps, lapses = next.state.lapses,
                lastReviewed = now, lastRating = rating.name, reviews = card.reviews + 1,
            ),
        )
    }

    /** Set [setId] as a tree, for reading; null if it or its item is gone. */
    suspend fun tree(setId: Long): Tree? = dao.set(setId)?.let { treeOf(it) }

    /** One idea on its own to read, as a starred idea is (§2.97); not a set, so it has id 0. */
    suspend fun ideaTree(ideaId: Long): Tree? = treeOf(RevisionSetEntity(type = ItemType.IDEA, itemId = ideaId, includeBelow = false))

    private suspend fun treeOf(set: RevisionSetEntity): Tree? {
        val nodes = LinkedHashMap<String, Node>()
        when (set.type) {
            ItemType.IDEA -> {
                val all = ideas.getAll()
                val root = all.firstOrNull { it.id == set.itemId } ?: return null
                val byParent = all.groupBy { it.parentId }
                suspend fun add(idea: IdeaEntity, parent: String?) {
                    val kids = if (set.includeBelow) byParent[idea.id].orEmpty().sortedWith(compareBy({ it.sortOrder }, { it.id })) else emptyList()
                    val key = key(ItemRef(ItemType.IDEA, idea.id))
                    nodes[key] = Node(key, ItemRef(ItemType.IDEA, idea.id), idea.title, idea.body, ideas.listItems(idea.id).sortedBy { it.position }.map { it.text }, idea.kind, parent, kids.map { key(ItemRef(ItemType.IDEA, it.id)) })
                    kids.forEach { add(it, key) }
                }
                add(root, null)
            }
            ItemType.NOTE -> {
                val note = notes.get(set.itemId) ?: return null
                val ref = ItemRef(ItemType.NOTE, note.id)
                val rootKey = key(ref)
                val outline = TextOutline.split(note.body)
                val items = notes.listItems(note.id).sortedBy { it.position }.map { it.text.trim() }.filter { it.isNotEmpty() }
                // The text's points nest as typed; the list's items follow at the top.
                val points = outline.points.map { it.text to it.parent?.let { p -> "$rootKey/t$p" } } +
                    items.map { it to null }
                val keys = points.indices.map { i -> if (i < outline.points.size) "$rootKey/t$i" else "$rootKey/l${i - outline.points.size}" }
                val children = keys.indices.groupBy({ points[it].second ?: rootKey }, { keys[it] })
                val (title, body) = noteTitle(note, outline.rest)
                nodes[rootKey] = Node(rootKey, ref, title, body, emptyList(), null, null, children[rootKey].orEmpty())
                fun addPoint(i: Int) {
                    val (name, explanation) = pointName(points[i].first)
                    nodes[keys[i]] = Node(keys[i], null, name, explanation, emptyList(), null, points[i].second ?: rootKey, children[keys[i]].orEmpty())
                    children[keys[i]].orEmpty().forEach { k -> addPoint(keys.indexOf(k)) }
                }
                children[rootKey].orEmpty().forEach { addPoint(keys.indexOf(it)) }
            }
            else -> return null
        }
        val order = mutableListOf<String>()
        val rootKey = nodes.keys.first()
        fun walk(k: String) { order += k; nodes.getValue(k).children.forEach(::walk) }
        walk(rootKey)
        return Tree(set, rootKey, nodes, order)
    }

    // What is in a set, from the ideas and notes as they are.
    private class World(allIdeas: List<IdeaEntity>, allNotes: List<NoteEntity>) {
        private val ideas = allIdeas.associateBy { it.id }
        private val byParent = allIdeas.groupBy { it.parentId }
        private val notes = allNotes.associateBy { it.id }

        fun exists(ref: ItemRef) = when (ref.type) {
            ItemType.IDEA -> ref.id in ideas
            ItemType.NOTE -> ref.id in notes
            else -> false
        }

        /** Null when the set's own item is gone. */
        fun members(set: RevisionSetEntity, noteExists: Boolean = false): List<ItemRef>? = when (set.type) {
            ItemType.IDEA -> ideas[set.itemId]?.let { root ->
                if (!set.includeBelow) listOf(ItemRef(ItemType.IDEA, root.id))
                else buildList {
                    fun walk(idea: IdeaEntity) {
                        add(ItemRef(ItemType.IDEA, idea.id))
                        byParent[idea.id].orEmpty().sortedWith(compareBy({ it.sortOrder }, { it.id })).forEach(::walk)
                    }
                    walk(root)
                }
            }
            ItemType.NOTE -> if (noteExists || set.itemId in notes) listOf(ItemRef(ItemType.NOTE, set.itemId)) else null
            else -> null
        }

        fun title(set: RevisionSetEntity) = when (set.type) {
            ItemType.IDEA -> ideas[set.itemId]?.title.orEmpty()
            else -> notes[set.itemId]?.let { noteTitle(it, it.body).first }.orEmpty()
        }

        fun kind(set: RevisionSetEntity) = if (set.type == ItemType.IDEA) ideas[set.itemId]?.kind else null
    }

    private fun allowance(cards: List<RevisionCardEntity>, perDay: Int, now: Long): Int {
        val start = startOfDay(now)
        return (perDay - cards.count { (it.introducedAt ?: -1) >= start }).coerceAtLeast(0)
    }

    /** Days in a row, up to today (or yesterday, if nothing yet today), with a review. */
    private fun streak(cards: List<RevisionCardEntity>, now: Long): Int {
        val days = cards.mapNotNull { it.lastReviewed }.map { day(it) }.toSet()
        var d = day(now)
        if (d !in days) d = d.minusDays(1)
        var n = 0
        while (d in days) { n++; d = d.minusDays(1) }
        return n
    }

    private fun day(millis: Long): LocalDate = java.time.Instant.ofEpochMilli(millis).atZone(zone()).toLocalDate()
    private fun startOfDay(now: Long) = day(now).atStartOfDay(zone()).toInstant().toEpochMilli()
    private fun endOfDay(now: Long) = day(now).plusDays(1).atStartOfDay(zone()).toInstant().toEpochMilli() - 1

    /**
     * A place found by searching (§2.98): in set [setId], or the starred idea [ideaId] read on its
     * own; its [key] in that tree, its [path] of titles above it, and the [snippet] that matched.
     */
    data class Hit(val setId: Long?, val ideaId: Long?, val key: String, val title: String, val kind: IdeaKind?, val path: List<String>, val snippet: String?)

    /**
     * Searches every set and every starred idea (§2.98): what contains every word of [query] in its
     * title, explanation or list. A starred idea already found in a set is not found twice.
     */
    suspend fun search(query: String, starred: List<Long>): List<Hit> {
        val words = words(query)
        if (words.isEmpty()) return emptyList()
        val hits = mutableListOf<Hit>()
        val seen = HashSet<ItemRef>()
        for (id in setIds()) {
            val tree = tree(id) ?: continue
            hits += search(tree, tree.root, words).map { it.copy(setId = id) }
            tree.order.mapNotNullTo(seen) { k -> tree.node(k).ref }
        }
        for (ideaId in starred) {
            if (ItemRef(ItemType.IDEA, ideaId) in seen) continue
            val tree = ideaTree(ideaId) ?: continue
            hits += search(tree, tree.root, words).map { it.copy(ideaId = ideaId) }
        }
        return hits
    }

    companion object {
        fun key(ref: ItemRef) = "${ref.type.name}:${ref.id}"

        /** The words of a search, lowercase; a place matches when it has them all. */
        fun words(query: String): List<String> = query.lowercase().split(Regex("\\s+")).filter { it.isNotEmpty() }

        /** The places at [from] and below it in [tree] that have every one of [words], in reading order. */
        fun search(tree: Tree, from: String, words: List<String>): List<Hit> {
            if (words.isEmpty() || from !in tree.nodes) return emptyList()
            val hits = mutableListOf<Hit>()
            fun walk(k: String) {
                val node = tree.node(k)
                val text = (listOf(node.title, node.body) + node.list).joinToString("\n").lowercase()
                if (words.all { it in text }) {
                    val path = generateSequence(node.parent) { tree.node(it).parent }.map { tree.node(it).title }.toList().asReversed()
                    hits += Hit(null, null, k, node.title, node.kind, path, snippet(node, words))
                }
                node.children.forEach(::walk)
            }
            walk(from)
            return hits
        }

        /** The line of the explanation or list where a word was found, when not in the title. */
        private fun snippet(node: Node, words: List<String>): String? {
            if (words.all { it in node.title.lowercase() }) return null
            val lines = node.body.lines().map { it.trim() }.filter { it.isNotEmpty() } + node.list
            val line = lines.firstOrNull { l -> words.any { it in l.lowercase() } } ?: return null
            val at = words.mapNotNull { w -> line.lowercase().indexOf(w).takeIf { it >= 0 } }.min()
            val start = (at - 40).coerceAtLeast(0)
            return (if (start > 0) "…" else "") + line.substring(start).take(140)
        }

        /** A note's title, or the first line of its text when it has none; and the rest of the text. */
        private fun noteTitle(note: NoteEntity, text: String): Pair<String, String> {
            if (note.title.isNotBlank()) return note.title.trim() to text.trim()
            val first = text.lineSequence().firstOrNull { it.isNotBlank() }?.trim().orEmpty()
            return first.take(120).ifBlank { "Untitled note" } to text.trim().removePrefix(first).trim()
        }

        /** A point's name and explanation, as turning a note into ideas splits them. */
        private fun pointName(text: String): Pair<String, String> {
            val bold = Regex("""^\*\*(.+?)\*\*(.*)$""").matchEntire(text)
            val runs = if (bold != null) listOf(bold.groupValues[1] to true, bold.groupValues[2] to false) else listOf(text to false)
            return WordOutline.split(runs.map { (t, b) -> t.replace("**", "") to b })
        }
    }
}
