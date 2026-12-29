package com.example.xcommandcenter.domain

import org.junit.Assert.assertEquals
import org.junit.Test

class TabOrderTest {
    @Test
    fun `missing value gives the default order`() {
        assertEquals(TabOrder.default, TabOrder.parse(null))
    }

    @Test
    fun `default order starts with Schedule`() {
        assertEquals(
            listOf(ItemType.BLOCK, ItemType.PLAN, ItemType.TASK, ItemType.HABIT, ItemType.IDEA, ItemType.DECISION, ItemType.NOTE, ItemType.BOOK,
                ItemType.QUOTE, ItemType.PERSON),
            TabOrder.default,
        )
    }

    @Test
    fun `stored order round trips`() {
        val order = TabOrder.default.reversed()
        assertEquals(order, TabOrder.parse(TabOrder.serialize(order)))
    }

    @Test
    fun `unknown names are dropped and missing tabs go after the tab before them`() {
        val parsed = TabOrder.parse("QUOTE,BOGUS,GOAL,TASK,CHAPTER")
        // QUOTE then TASK as stored; each missing tab goes after the one before it in the default order, or at the end.
        assertEquals(
            listOf(ItemType.QUOTE, ItemType.PERSON, ItemType.TASK, ItemType.HABIT, ItemType.IDEA, ItemType.DECISION, ItemType.NOTE, ItemType.BOOK, ItemType.BLOCK, ItemType.PLAN),
            parsed,
        )
    }

    @Test
    fun `an order stored before Decisions gets it after Ideas`() {
        val parsed = TabOrder.parse("BLOCK,PLAN,TASK,HABIT,NOTE,IDEA,QUOTE,BOOK,PERSON")
        assertEquals(listOf(ItemType.BLOCK, ItemType.PLAN, ItemType.TASK, ItemType.HABIT, ItemType.NOTE, ItemType.IDEA, ItemType.DECISION, ItemType.QUOTE, ItemType.BOOK, ItemType.PERSON), parsed)
    }

    @Test
    fun `move shifts one tab`() {
        val moved = TabOrder.move(TabOrder.default, from = 0, to = 2)
        assertEquals(listOf(ItemType.PLAN, ItemType.TASK, ItemType.BLOCK), moved.take(3))
    }

    @Test
    fun `hidden tabs round trip and the last shown tab stays`() {
        // A "GOAL" stored before goals went is dropped like any unknown name.
        assertEquals(setOf(ItemType.QUOTE, ItemType.PLAN), TabOrder.parseHidden("QUOTE,PLAN,GOAL"))
        assertEquals(setOf(ItemType.PLAN), TabOrder.withHidden(emptySet(), ItemType.PLAN, hide = true))
        assertEquals(emptySet<ItemType>(), TabOrder.withHidden(setOf(ItemType.PLAN), ItemType.PLAN, hide = false))
        val allButTasks = ItemType.tabs.toSet() - ItemType.TASK
        assertEquals(allButTasks, TabOrder.withHidden(allButTasks, ItemType.TASK, hide = true))
    }
}
