package com.example.xcommandcenter.data.web

import com.example.xcommandcenter.domain.ItemRef
import com.example.xcommandcenter.domain.ItemType
import com.example.xcommandcenter.domain.Visibility
import com.example.xcommandcenter.domain.VisibilityRules

/**
 * Cuts the web app's snapshot down to what one website viewer may see (§2.101). Done on the phone,
 * by the main app, so nothing narrower than [Visibility.ME] ever leaves it, and the public copy
 * holds nothing that isn't public: the browser gets only what it may show, never more to hide.
 * Pure, so it is tested on the JVM.
 */
object WebFilter {
    /** Every item's level, from the levels chosen and the snapshot's trees and chapters. */
    fun levels(d: WebSnapshot.Data, chosen: Map<ItemRef, Visibility>): Map<ItemRef, Visibility> = VisibilityRules.resolve(
        items = d.index.map { ItemRef(it.type, it.id) },
        chosen = chosen,
        ideaParents = d.ideas.associate { it.id to it.parentId },
        planParents = d.plans.associate { it.id to it.parentId },
        chapterBooks = d.chapterBooks.associate { it.chapterId to it.id },
    )

    /**
     * The snapshot for viewers at [level] ([Visibility.ME] or [Visibility.PUBLIC]): the items at that
     * level or wider, the links whose two ends are both kept, the tree rows of kept items (a kept
     * idea's parent is always kept, since no child is wider than its parent), their explanations,
     * lists and [images] (file names by item). Settings stay, as they name items only by id.
     */
    fun cut(
        d: WebSnapshot.Data,
        levels: Map<ItemRef, Visibility>,
        level: Visibility,
        images: Map<ItemRef, List<String>> = emptyMap(),
    ): WebSnapshot.Data {
        require(level != Visibility.PHONE) { "Phone-only items are never sent" }
        fun shown(ref: ItemRef) = (levels[ref] ?: Visibility.PHONE) >= level
        fun shown(type: ItemType, id: Long) = shown(ItemRef(type, id))
        return WebSnapshot.Data(
            made = d.made,
            appVersion = d.appVersion,
            texts = d.texts,
            sets = d.sets,
            index = d.index.filter { shown(it.type, it.id) },
            links = d.links.filter { shown(it.aType, it.aId) && shown(it.bType, it.bId) },
            ideas = d.ideas.filter { shown(ItemType.IDEA, it.id) }.map { i ->
                if (i.parentId != null && !shown(ItemType.IDEA, i.parentId)) i.copy(parentId = null) else i
            },
            chapterBooks = d.chapterBooks.filter { shown(ItemType.CHAPTER, it.chapterId) },
            planParents = d.planParents.filter { shown(ItemType.PLAN, it.id) && shown(ItemType.PLAN, it.parentId) },
            plans = d.plans.filter { shown(ItemType.PLAN, it.id) }.map { p ->
                if (p.parentId != null && !shown(ItemType.PLAN, p.parentId)) p.copy(parentId = null) else p
            },
            // Tidy-links findings kept as they are name links by id only.
            kept = d.kept,
            labels = d.labels,
            explanations = d.explanations.filterKeys(::shown),
            details = d.details.filterKeys(::shown),
            level = level.name,
            images = images.filterKeys(::shown).filterValues { it.isNotEmpty() },
        )
    }
}
