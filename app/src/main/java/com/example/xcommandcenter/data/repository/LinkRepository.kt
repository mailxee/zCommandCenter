package com.example.xcommandcenter.data.repository

import com.example.xcommandcenter.data.dao.LinkDao
import com.example.xcommandcenter.data.entity.ItemIndexEntry
import com.example.xcommandcenter.data.entity.KeptFindingEntity
import com.example.xcommandcenter.data.entity.LinkEntity
import com.example.xcommandcenter.data.entity.PlanParent
import com.example.xcommandcenter.data.entity.TreeNode
import com.example.xcommandcenter.data.entity.LinkLabelEntity
import com.example.xcommandcenter.domain.LinkLabels
import com.example.xcommandcenter.domain.AppMode
import com.example.xcommandcenter.domain.IdeaKind
import com.example.xcommandcenter.domain.ThinkAnalysis
import com.example.xcommandcenter.domain.PlanTree
import com.example.xcommandcenter.domain.ThinkRoute
import com.example.xcommandcenter.domain.TabModes
import kotlinx.coroutines.flow.map
import com.example.xcommandcenter.domain.ItemRef
import com.example.xcommandcenter.domain.ItemType
import com.example.xcommandcenter.domain.LinkAnalysis
import com.example.xcommandcenter.domain.LinkRoute
import com.example.xcommandcenter.domain.LinkNetwork
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn

/** A link's label as read from one end: [subject] when the label points away from that end. */
data class LabelReading(val label: LinkLabelEntity, val subject: Boolean) {
    val wording: String get() = label.wording(subject)
}

class LinkRepository(
    private val dao: LinkDao,
    private val route: Flow<LinkRoute> = flowOf(LinkRoute()),
    /** The app's mode, which decides what link mode's network runs through. */
    val mode: Flow<AppMode> = flowOf(AppMode.DO),
    /** Which mode shows each tab, to mark items from the other mode. */
    val tabModes: Flow<TabModes> = flowOf(TabModes()),
    private val thinkRoute: Flow<ThinkRoute> = flowOf(ThinkRoute()),
    /** Keeps a moved idea or plan from becoming wider on the website (§2.101); null in tests. */
    private val levels: LevelRepository? = null,
    /** Keeps each task and habit under one plan (§2.106); null in tests, where such links stay plain links. */
    private val homes: PlanHomes? = null,
) {

    /**
     * Link mode, kept in memory for as long as the app runs: once a card is pressed and held, it is
     * the root and the root's [network] is all the app shows.
     */
    private val rootRef = MutableStateFlow<ItemRef?>(null)

    /** The root while link mode is on; null in normal mode, and once the root is deleted. */
    val linkRoot: Flow<ItemIndexEntry?> =
        rootRef.flatMapLatest { ref -> if (ref == null) flowOf(null) else dao.observeEntry(ref.type, ref.id) }

    /** Every item linked to the root, directly or through other items (see [LinkNetwork]); null in normal mode. */
    val network: Flow<Set<ItemRef>?> = linkRoot.flatMapLatest { root ->
        if (root == null) {
            flowOf(null)
        } else {
            combine(dao.observeAll(), dao.observeChapterBooks(), mode, dao.observeIdeas()) { links, chapterBooks, mode, ideas ->
                // In Think mode an idea's network also runs to the idea it is under and the ones under it.
                val under = if (mode == AppMode.THINK) {
                    ideas.mapNotNull { i -> i.parentId?.let { ItemRef(ItemType.IDEA, i.id) to ItemRef(ItemType.IDEA, it) } }
                } else {
                    emptyList()
                }
                LinkNetwork.of(
                    root.ref,
                    links.map { ItemRef(it.aType, it.aId) to ItemRef(it.bType, it.bId) } + under,
                    chapterBooks.associate { it.chapterId to it.id },
                    mode,
                )
            }
        }
    }

    /** Turns link mode on with [ref] as the root, or moves the root to [ref] when already on. */
    fun showNetwork(ref: ItemRef) {
        rootRef.value = ref
    }

    /** Back to normal mode. */
    fun exitLinkMode() {
        rootRef.value = null
    }

    /** In link mode, links a new item to the root, so it joins the network rather than disappearing on save. */
    suspend fun joinNetwork(ref: ItemRef) {
        val root = linkRoot.first() ?: return
        if (ref !in network.first().orEmpty()) link(ref, root.ref)
    }

    fun observeLinked(ref: ItemRef): Flow<List<ItemIndexEntry>> = dao.observeLinked(ref.type, ref.id)

    /** Every item, as the index of titles has it (desktop access's search, §2.103). */
    fun observeIndex(): Flow<List<ItemIndexEntry>> = dao.observeIndex()

    /**
     * For every item that has links, the items it is linked to, as cards list them: a linked
     * chapter is shown as its book, and a book also lists what its chapters are linked to. Each
     * item appears once, and never the item itself.
     */
    fun observeLinksByOwner(): Flow<Map<ItemRef, List<ItemIndexEntry>>> =
        combine(dao.observeAllOwned(), dao.observeChapterLinksByBook(), dao.observeChapterBooks()) { rows, chapterRows, chapterBooks ->
            val bookOf = chapterBooks.associate { it.chapterId to it.entry }
            (rows + chapterRows)
                .map { row -> if (row.type == ItemType.CHAPTER) bookOf[row.id]?.let { row.owner to it } ?: (row.owner to row.entry) else row.owner to row.entry }
                .filter { (owner, entry) -> owner != entry.ref }
                .groupBy({ it.first }, { it.second })
                .mapValues { (_, entries) -> entries.distinctBy { it.ref }.sortedBy { it.title.lowercase() } }
        }

    suspend fun link(a: ItemRef, b: ItemRef) {
        if (a == b) return
        if (moveUnder(a, b)) return
        dao.insert(LinkEntity.between(a, b))
    }

    /** Linking a task or habit with a plan puts it under that plan, out of any other, with no label (§2.106). */
    private suspend fun moveUnder(a: ItemRef, b: ItemRef): Boolean {
        val homes = homes ?: return false
        if (!PlanHomes.isMembership(a, b)) return false
        if (a.type == ItemType.PLAN) homes.moveUnder(b, a.id) else homes.moveUnder(a, b.id)
        return true
    }

    /** Links [subject] to [obj] with [labelId] reading from [subject]; an existing link gets the label. */
    suspend fun link(subject: ItemRef, obj: ItemRef, labelId: Long?) {
        if (subject == obj) return
        if (moveUnder(subject, obj)) return
        val link = LinkEntity.labelled(subject, obj, labelId)
        dao.insert(link)
        dao.setLabel(link.aType, link.aId, link.bType, link.bId, link.labelId, link.labelFromA)
    }

    /** Sets the label of the link between [subject] and [obj], reading from [subject]; null makes it plain. */
    suspend fun setLabel(subject: ItemRef, obj: ItemRef, labelId: Long?) {
        if (homes != null && PlanHomes.isMembership(subject, obj)) return
        val link = LinkEntity.labelled(subject, obj, labelId)
        dao.setLabel(link.aType, link.aId, link.bType, link.bId, link.labelId, link.labelFromA)
    }

    val labels: Flow<List<LinkLabelEntity>> = dao.observeLabels()

    /** Each item's explanation on one line, for the map's boxes when zoomed in. */
    val explanations: Flow<Map<ItemRef, String>> = dao.observeExplanations().map { rows ->
        rows.associate { it.ref to it.text.replace(Regex("\\s+"), " ") }
    }

    /** Every item's whole explanation and list, for the map's detailed view (§2.87). */
    val details: Flow<Map<ItemRef, ItemDetail>> = combine(dao.observeFullExplanations(), dao.observeAllListLines()) { texts, lines ->
        val lists = lines.groupBy({ it.ref }, { it.text })
        val text = texts.associate { it.ref to it.text }
        (text.keys + lists.keys).associateWith { ItemDetail(text[it].orEmpty(), lists[it].orEmpty()) }
    }

    fun observeDetail(ref: ItemRef): Flow<ItemDetail> =
        combine(dao.observeExplanation(ref.type.name, ref.id), dao.observeList(ref.type.name, ref.id)) { text, list ->
            ItemDetail(text.orEmpty().trim(), list.filter { it.isNotBlank() })
        }

    /** How many links carry each label, by label id. */
    val labelUses: Flow<Map<Long, Int>> = dao.observeLabelUses().map { uses -> uses.associate { it.id to it.uses } }

    suspend fun addLabel(forward: String, backward: String?) {
        dao.insertLabel(LinkLabelEntity(forward = forward.trim(), backward = backward?.trim()?.ifBlank { null }, sortOrder = dao.newLabelOrder()))
    }

    suspend fun renameLabel(id: Long, forward: String, backward: String?) = dao.renameLabel(id, forward.trim(), backward?.trim()?.ifBlank { null })

    suspend fun deleteLabel(id: Long) = dao.deleteLabel(id)

    /**
     * The label on each of [ref]'s links, by the item at the other end, read from [ref]'s side.
     * Plain links are left out.
     */
    fun observeLabelsOf(ref: ItemRef): Flow<Map<ItemRef, LabelReading>> =
        combine(dao.observeLinksOf(ref.type, ref.id), labels) { links, labels ->
            val byId = labels.associateBy { it.id }
            links.mapNotNull { link ->
                val label = link.labelId?.let(byId::get) ?: return@mapNotNull null
                val selfIsA = link.isA(ref)
                val other = if (selfIsA) ItemRef(link.bType, link.bId) else ItemRef(link.aType, link.aId)
                other to LabelReading(label, LinkLabels.isSubject(selfIsA, link.labelFromA))
            }.toMap()
        }

    /** See [LinkGraph]; worked out off the main thread. */
    fun observeGraph(): Flow<LinkGraph> =
        combine(
            combine(dao.observeIndex(), dao.observeAll(), dao.observeIdeas(), ::Triple),
            combine(dao.observeChapterBooks(), dao.observePlanParents(), dao.observePlanTree(), ::Triple),
            combine(route, thinkRoute, ::Pair),
            dao.observeKept(),
            labels,
        ) { (index, stored, ideas), (chapterBooks, planParents, plans), (route, thinkRoute), kept, labels ->
            LinkGraph.assemble(index, stored, ideas, chapterBooks, planParents, plans, route, thinkRoute, kept, labels)
        }.flowOn(Dispatchers.Default)

    suspend fun removeLink(id: Long) = dao.deleteById(id)

    /** Puts an idea or a plan under [parent] (same tab), or at the top level with null. */
    suspend fun setParent(ref: ItemRef, parent: ItemRef?) {
        require(parent == null || parent.type == ref.type) { "Only an idea under an idea, or a plan under a plan" }
        levels?.pin(listOf(ref))
        when (ref.type) {
            ItemType.IDEA -> dao.setIdeaParent(ref.id, parent?.id)
            ItemType.PLAN -> dao.setPlanParent(ref.id, parent?.id)
            else -> error("${ref.type} has no parent")
        }
    }

    /** Puts back a link removed with [removeLink]. */
    suspend fun restore(link: LinkEntity) {
        dao.insert(link.copy(id = 0))
    }

    /** "Keep as is" on a Tidy links finding, and its undo. */
    suspend fun keep(key: String) = dao.keep(KeptFindingEntity(key))

    suspend fun unkeep(key: String) = dao.unkeep(key)

    suspend fun unlink(a: ItemRef, b: ItemRef) {
        val link = LinkEntity.between(a, b)
        dao.delete(link.aType, link.aId, link.bType, link.bId)
    }

    /** Picker search within one tab (books only; their chapters come from [chapters]). In link mode, only the network. */
    fun search(tab: ItemType, query: String): Flow<List<ItemIndexEntry>> = inNetwork(dao.search(listOf(tab.name), query.trim()))

    /** A book's chapters in order, for the picker's second step. In link mode, only the network. */
    fun chapters(bookId: Long): Flow<List<ItemIndexEntry>> = inNetwork(dao.observeChapters(bookId))

    /** Where each idea or plan sits in its tree; other tabs have no tree. */
    fun tree(tab: ItemType): Flow<List<TreeNode>> = when (tab) {
        ItemType.IDEA -> dao.observeIdeaTree()
        ItemType.PLAN -> dao.observePlanTree()
        else -> flowOf(emptyList())
    }

    private fun inNetwork(entries: Flow<List<ItemIndexEntry>>): Flow<List<ItemIndexEntry>> =
        combine(entries, network) { found, network -> if (network == null) found else found.filter { it.ref in network } }
}
