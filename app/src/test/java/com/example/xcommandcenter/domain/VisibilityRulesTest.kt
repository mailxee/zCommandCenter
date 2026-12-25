package com.example.xcommandcenter.domain

import com.example.xcommandcenter.domain.Visibility.ME
import com.example.xcommandcenter.domain.Visibility.PHONE
import com.example.xcommandcenter.domain.Visibility.PUBLIC
import org.junit.Assert.assertEquals
import org.junit.Test

/** The website levels' rules (§2.101), as agreed with Zeeshan on 25 Dec 2026. */
class VisibilityRulesTest {
    private fun idea(id: Long) = ItemRef(ItemType.IDEA, id)
    private fun plan(id: Long) = ItemRef(ItemType.PLAN, id)

    private fun resolve(
        items: List<ItemRef>,
        chosen: Map<ItemRef, Visibility> = emptyMap(),
        ideas: Map<Long, Long?> = emptyMap(),
        plans: Map<Long, Long?> = emptyMap(),
        chapters: Map<Long, Long> = emptyMap(),
    ) = VisibilityRules.resolve(items, chosen, ideas, plans, chapters)

    @Test
    fun eachTabStartsAtItsDefault() {
        val items = listOf(
            ItemRef(ItemType.TASK, 1), ItemRef(ItemType.HABIT, 1), plan(1), ItemRef(ItemType.BLOCK, 1), ItemRef(ItemType.NOTE, 1),
            ItemRef(ItemType.PERSON, 1), ItemRef(ItemType.BOOK, 1), ItemRef(ItemType.QUOTE, 1), idea(1),
        )
        val r = resolve(items, ideas = mapOf(1L to null), plans = mapOf(1L to null))
        assertEquals(listOf(ME, ME, ME, ME, ME, PUBLIC, PUBLIC, PUBLIC, ME), items.map { r[it] })
    }

    @Test
    fun doItemsAreNeverPublic() {
        val task = ItemRef(ItemType.TASK, 1)
        val habit = ItemRef(ItemType.HABIT, 1)
        val r = resolve(listOf(task, habit, plan(1)), chosen = mapOf(task to PUBLIC, habit to PUBLIC, plan(1) to PUBLIC), plans = mapOf(1L to null))
        assertEquals(ME, r[task])
        assertEquals(ME, r[habit])
        assertEquals(ME, r[plan(1)])
    }

    @Test
    fun aChildFollowsItsParentAndIsNeverWider() {
        val ideas = mapOf(1L to null, 2L to 1L, 3L to 2L)
        val all = listOf(idea(1), idea(2), idea(3))
        // Followed: the top one widened widens all below it.
        assertEquals(listOf(PUBLIC, PUBLIC, PUBLIC), resolve(all, mapOf(idea(1) to PUBLIC), ideas).let { r -> all.map { r[it] } })
        // Narrowed at the top: everything under it is narrowed, even a child marked Public.
        assertEquals(listOf(PHONE, PHONE, PHONE), resolve(all, mapOf(idea(1) to PHONE, idea(3) to PUBLIC), ideas).let { r -> all.map { r[it] } })
        // A child narrower than its parent keeps its own level, and so do those under it.
        assertEquals(listOf(PUBLIC, ME, ME), resolve(all, mapOf(idea(1) to PUBLIC, idea(2) to ME), ideas).let { r -> all.map { r[it] } })
    }

    @Test
    fun aChapterIsItsBooksLevel() {
        val book = ItemRef(ItemType.BOOK, 4)
        val chapter = ItemRef(ItemType.CHAPTER, 9)
        val r = resolve(listOf(book, chapter), mapOf(book to PHONE, chapter to PUBLIC), chapters = mapOf(9L to 4L))
        assertEquals(PHONE, r[chapter])
    }

    @Test
    fun aLoopInATreeIsTreatedAsTopLevel() {
        val r = resolve(listOf(idea(1), idea(2)), mapOf(idea(1) to PUBLIC), ideas = mapOf(1L to 2L, 2L to 1L))
        assertEquals(setOf(idea(1), idea(2)), r.keys)
    }
}
