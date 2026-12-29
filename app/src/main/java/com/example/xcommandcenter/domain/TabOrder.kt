package com.example.xcommandcenter.domain

/** Parsing and editing of the user's tab order, kept independent of how it is stored. */
object TabOrder {
    /**
     * Until the user reorders: the day's plan first, then what it serves and what fills it; then the
     * thinking side, ideas first, so Think mode opens on them.
     */
    val default: List<ItemType> = listOf(
        ItemType.BLOCK, ItemType.PLAN, ItemType.TASK, ItemType.HABIT, ItemType.IDEA, ItemType.DECISION, ItemType.NOTE, ItemType.BOOK,
        ItemType.QUOTE, ItemType.PERSON,
    )

    /**
     * Unknown names are dropped. A tab missing from [stored] (one newer than the stored order, such
     * as Decisions) goes after the tab before it in the default order, or at the end when that one
     * is missing too; so tabs left out of a backup's Settings sheet follow the listed ones.
     */
    fun parse(stored: String?): List<ItemType> {
        val known = stored.orEmpty().split(',')
            .mapNotNull { name -> ItemType.tabs.firstOrNull { it.name == name } }
            .distinct()
        if (known.isEmpty()) return default
        val order = known.toMutableList()
        default.forEachIndexed { i, tab ->
            if (tab in order) return@forEachIndexed
            val before = default.take(i).lastOrNull { it in order }
            if (before == null) order.add(tab) else order.add(order.indexOf(before) + 1, tab)
        }
        return order
    }

    fun serialize(order: List<ItemType>): String = order.joinToString(",") { it.name }

    /** Hidden tabs, stored as "GOAL,PLAN"; unknown names are dropped. */
    fun parseHidden(stored: String?): Set<ItemType> =
        stored.orEmpty().split(',').mapNotNull { name -> ItemType.tabs.firstOrNull { it.name == name } }.toSet()

    /**
     * [hidden] with [tab] hidden or shown again; the last tab still shown can't be hidden, so the
     * main screen always has one.
     */
    fun withHidden(hidden: Set<ItemType>, tab: ItemType, hide: Boolean): Set<ItemType> = when {
        !hide -> hidden - tab
        ItemType.tabs.all { it == tab || it in hidden } -> hidden
        else -> hidden + tab
    }

    fun move(order: List<ItemType>, from: Int, to: Int): List<ItemType> {
        if (from !in order.indices || to !in order.indices) return order
        return order.toMutableList().apply { add(to, removeAt(from)) }
    }
}
