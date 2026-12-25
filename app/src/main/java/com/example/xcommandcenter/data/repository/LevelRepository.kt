package com.example.xcommandcenter.data.repository

import com.example.xcommandcenter.data.dao.LevelDao
import com.example.xcommandcenter.data.dao.LinkDao
import com.example.xcommandcenter.data.entity.ItemLevelEntity
import com.example.xcommandcenter.domain.ItemRef
import com.example.xcommandcenter.domain.ItemType
import com.example.xcommandcenter.domain.Visibility
import com.example.xcommandcenter.domain.VisibilityRules
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

/**
 * Who may see each item on the website (§2.101): the levels chosen on purpose, and every item's
 * level worked out from them by [VisibilityRules].
 */
class LevelRepository(private val dao: LevelDao, private val links: LinkDao) {
    /** The levels chosen on purpose. */
    val chosen: Flow<Map<ItemRef, Visibility>> = dao.observeAll().map { rows -> rows.associate { ItemRef(it.itemType, it.itemId) to it.level } }

    /** Every item's level. */
    val levels: Flow<Map<ItemRef, Visibility>> = combine(
        chosen, links.observeIndex(), links.observeIdeas(), links.observePlanTree(), links.observeChapterBooks(),
    ) { chosen, index, ideas, plans, chapters ->
        VisibilityRules.resolve(
            items = index.map { ItemRef(it.type, it.id) },
            chosen = chosen,
            ideaParents = ideas.associate { it.id to it.parentId },
            planParents = plans.associate { it.id to it.parentId },
            chapterBooks = chapters.associate { it.chapterId to it.id },
        )
    }

    suspend fun chosenNow(): Map<ItemRef, Visibility> = dao.getAll().associate { ItemRef(it.itemType, it.itemId) to it.level }

    /**
     * Chooses [level] for [ref], or with null lets it follow its default or its parent again.
     * Never wider than its type allows ([VisibilityRules.cap]); a chapter always follows its book.
     */
    suspend fun set(ref: ItemRef, level: Visibility?) {
        require(VisibilityRules.choosable(ref.type)) { "A chapter follows its book" }
        if (level == null) dao.clear(ref.type, ref.id)
        else dao.set(ItemLevelEntity(ref.type, ref.id, Visibility.narrower(level, VisibilityRules.cap(ref.type))))
    }

    /**
     * Gives each of [refs] its present level as a level of its own, so a move in its tree, or the
     * delete of its parent (which moves it up), never makes it wider. Call before the change.
     */
    suspend fun pin(refs: Collection<ItemRef>) {
        if (refs.isEmpty()) return
        val now = levels.first()
        refs.forEach { ref ->
            if (!VisibilityRules.isTree(ref.type)) return@forEach
            now[ref]?.let { dao.set(ItemLevelEntity(ref.type, ref.id, it)) }
        }
    }

    /** [pin] for the ideas or plans directly under [ref], which move up when it is deleted. */
    suspend fun pinChildren(ref: ItemRef) {
        if (!VisibilityRules.isTree(ref.type)) return
        val children = when (ref.type) {
            ItemType.IDEA -> links.observeIdeas().first().filter { it.parentId == ref.id }.map { it.id }
            else -> links.observePlanTree().first().filter { it.parentId == ref.id }.map { it.id }
        }
        pin(children.map { ItemRef(ref.type, it) })
    }
}
