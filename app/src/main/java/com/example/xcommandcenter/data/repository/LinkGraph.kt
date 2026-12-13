package com.example.xcommandcenter.data.repository

import com.example.xcommandcenter.data.entity.ChapterBook
import com.example.xcommandcenter.data.entity.ItemIndexEntry
import com.example.xcommandcenter.data.entity.LinkEntity
import com.example.xcommandcenter.data.entity.LinkLabelEntity
import com.example.xcommandcenter.data.entity.PlanParent
import com.example.xcommandcenter.data.entity.TreeNode
import com.example.xcommandcenter.domain.AppMode
import com.example.xcommandcenter.domain.IdeaKind
import com.example.xcommandcenter.domain.ItemRef
import com.example.xcommandcenter.domain.ItemType
import com.example.xcommandcenter.domain.LinkAnalysis
import com.example.xcommandcenter.domain.LinkLabels
import com.example.xcommandcenter.domain.LinkNetwork
import com.example.xcommandcenter.domain.LinkRoute
import com.example.xcommandcenter.domain.PlanTree
import com.example.xcommandcenter.domain.ThinkAnalysis
import com.example.xcommandcenter.domain.ThinkRoute

// Pure: no Android, so the web app compiles this file as it is (§2.94).

/**
 * Everything the map and Tidy links draw from: every item's label, the links (a chapter's shown as
 * its book's, see [LinkAnalysis]), and the analysis under the current route and kept findings.
 */
data class LinkGraph(
    /** Every link label by id, for the map's line labels. */
    val labels: Map<Long, LinkLabelEntity>,
    val entries: Map<ItemRef, ItemIndexEntry>,
    /** Links by id as stored, to undo a removal. */
    val stored: Map<Long, LinkEntity>,
    /** Links with chapters folded into their books. */
    val links: List<LinkAnalysis.Link>,
    val bookOfChapter: Map<Long, Long>,
    val route: LinkRoute,
    /** Do mode's findings. */
    val analysis: LinkAnalysis.Result,
    /** Every idea's parent and kind. */
    val ideas: List<ThinkAnalysis.Idea> = emptyList(),
    val thinkRoute: ThinkRoute = ThinkRoute(),
    /** Think mode's findings (see [ThinkAnalysis]). */
    val thinkAnalysis: LinkAnalysis.Result = LinkAnalysis.Result(emptyList(), emptyList()),
    /** Each plan under another, as (plan, parent). */
    val planParents: List<PlanParent> = emptyList(),
    /** Every plan in the Plans tab's order among siblings, for the order of plans on the map. */
    val plans: List<TreeNode> = emptyList(),
) {
    /**
     * Each idea's (Think) or plan's (Do) place in its tab's outline, read top to bottom: the map
     * places them in this order, so its branches run as the tab lists them (§2.78).
     */
    fun outline(mode: AppMode): Map<ItemRef, Int> {
        val rows = if (mode == AppMode.THINK) {
            PlanTree.flatten(ideas, { it.id }, { it.parentId }).map { ItemRef(ItemType.IDEA, it.node.id) }
        } else {
            PlanTree.flatten(plans, { it.id }, { it.parentId }).map { ItemRef(ItemType.PLAN, it.node.id) }
        }
        return rows.withIndex().associate { (i, ref) -> ref to i }
    }

    /** Each idea under its parent, as pairs (child, parent): the mind map's tree. */
    val under: List<Pair<ItemRef, ItemRef>> =
        ideas.mapNotNull { idea -> idea.parentId?.let { ItemRef(ItemType.IDEA, idea.id) to ItemRef(ItemType.IDEA, it) } }

    /** Each plan under its parent, as pairs (child, parent): Do mode's tree on the map. */
    val plansUnder: List<Pair<ItemRef, ItemRef>> = planParents.map { ItemRef(ItemType.PLAN, it.id) to ItemRef(ItemType.PLAN, it.parentId) }

    /** What is under what on [mode]'s map: ideas in Think, plans in Do. */
    fun under(mode: AppMode): List<Pair<ItemRef, ItemRef>> = if (mode == AppMode.THINK) under else plansUnder

    val kindOf: Map<Long, IdeaKind> = ideas.associate { it.id to it.kind }

    /** Findings for [mode]. */
    fun analysis(mode: AppMode): LinkAnalysis.Result = if (mode == AppMode.THINK) thinkAnalysis else analysis

    /**
     * The items in [root]'s network as the map shows them (chapters within their books), or every
     * linked item. In Think mode a network runs through ideas, along links and from each idea to the
     * one it is under; with no root, it is every idea and what they link to.
     */
    fun nodes(root: ItemRef?, mode: AppMode = AppMode.DO): Set<ItemRef> {
        val all = when {
            mode == AppMode.THINK && root == null -> {
                val ideaRefs = ideas.map { ItemRef(ItemType.IDEA, it.id) }.toSet()
                ideaRefs + links.filter { it.a in ideaRefs || it.b in ideaRefs }.flatMap { listOf(it.a, it.b) }
            }
            mode == AppMode.THINK -> LinkNetwork.of(root!!, links.map { it.a to it.b } + under, bookOfChapter, mode)
            root == null -> (links.map { it.a to it.b } + plansUnder).flatMap { listOf(it.first, it.second) }.toSet()
            // On Do mode's map a plan's network also runs to the plan it is under and the ones under it.
            else -> LinkNetwork.of(root, links.map { it.a to it.b } + plansUnder, bookOfChapter)
        }
        return all.map { if (it.type == ItemType.CHAPTER) bookOfChapter[it.id]?.let { b -> ItemRef(ItemType.BOOK, b) } ?: it else it }
            .filter { it in entries }.toSet()
    }

    companion object {
        /**
         * Builds the graph from what the database holds; the phone does this as its data changes,
         * and the web app (§2.94) from the copy the phone sends.
         */
        fun assemble(
            index: List<ItemIndexEntry>, stored: List<LinkEntity>, ideas: List<ThinkAnalysis.Idea>, chapterBooks: List<ChapterBook>,
            planParents: List<PlanParent>, plans: List<TreeNode>, route: LinkRoute, thinkRoute: ThinkRoute, kept: List<String>,
            labels: List<LinkLabelEntity>,
        ): LinkGraph {
            val bookOf = chapterBooks.associate { it.chapterId to it.id }
            fun node(ref: ItemRef) = if (ref.type == ItemType.CHAPTER) bookOf[ref.id]?.let { ItemRef(ItemType.BOOK, it) } ?: ref else ref
            val labelById = labels.associateBy { it.id }
            val links = stored.map {
                val label = it.labelId?.let(labelById::get)
                LinkAnalysis.Link(
                    it.id, ItemRef(it.aType, it.aId), ItemRef(it.bType, it.bId), it.createdAt,
                    labelled = label != null, contradiction = label?.key == LinkLabels.CONTRADICTS,
                )
            }
            val folded = links.map { it.copy(a = node(it.a), b = node(it.b)) }.filter { it.a != it.b }
            val doAnalysis = LinkAnalysis.analyze(links, bookOf, route, kept.toSet())
            return LinkGraph(
                ideas = ideas,
                plans = plans,
                thinkRoute = thinkRoute,
                thinkAnalysis = ThinkAnalysis.analyze(
                    folded, ideas,
                    quotes = index.filter { it.type == ItemType.QUOTE }.map { it.id }.toSet(),
                    authors = index.filter { it.type == ItemType.QUOTE && !it.subtitle.isNullOrBlank() }.associate { it.id to it.subtitle!! },
                    people = index.filter { it.type == ItemType.PERSON }.associate { it.id to it.title },
                    kept = kept.toSet(),
                ),
                labels = labelById,
                entries = index.associateBy { it.ref },
                stored = stored.associateBy { it.id },
                links = folded,
                bookOfChapter = bookOf,
                route = route,
                analysis = doAnalysis,
                planParents = planParents,
            )
        }
    }
}

/** What the map's panel shows of an item besides its title: its explanation and its list. */
data class ItemDetail(val explanation: String, val list: List<String>) {
    val isEmpty: Boolean get() = explanation.isBlank() && list.isEmpty()
}
