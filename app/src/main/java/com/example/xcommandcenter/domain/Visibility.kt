package com.example.xcommandcenter.domain

/**
 * Who may see an item on the website (§2.101): only on the phone, the owner signed in on
 * zwaheed.com ("Me"), or anyone ("Public"). Ordered narrowest first, so the narrower of two is the
 * smaller.
 */
enum class Visibility(val label: String, val description: String) {
    PHONE("Phone only", "Never leaves the phone."),
    ME("Me", "On your website, after you sign in."),
    PUBLIC("Public", "On your website, for anyone."),
    ;

    companion object {
        fun parse(text: String?): Visibility? = entries.firstOrNull { it.name == text }

        fun narrower(a: Visibility, b: Visibility): Visibility = if (a <= b) a else b
    }
}

/**
 * The rules for each item's level (§2.101), decided with Zeeshan on 25 Dec 2026.
 *
 * - Plans, tasks, habits and schedule blocks are at most [Visibility.ME]: never public.
 * - Notes start at Me; people, books and quotes start Public; a chapter is always its book's.
 * - Ideas and plans are trees: an item with no level of its own takes its parent's, a top-level
 *   one starts at Me, and nothing is ever wider than its parent. So narrowing a parent narrows
 *   everything under it, widening it widens what has no level of its own, and a child given a
 *   narrower level of its own keeps it.
 * - Links are shown only between two items that are both shown (see [WebFilter]).
 *
 * Only levels chosen on purpose are stored; everything else comes from these rules, so items made
 * before levels existed, and new ones, follow them with nothing written.
 */
object VisibilityRules {
    /** The widest level an item of [type] may have. */
    fun cap(type: ItemType): Visibility = when (type) {
        ItemType.TASK, ItemType.HABIT, ItemType.PLAN, ItemType.BLOCK -> Visibility.ME
        // Decisions stay on the phone until the website shows them (§2.105).
        ItemType.DECISION -> Visibility.PHONE
        else -> Visibility.PUBLIC
    }

    /** The level of an item of [type] that has none of its own and no parent to follow. */
    fun default(type: ItemType): Visibility = when (type) {
        ItemType.PERSON, ItemType.BOOK, ItemType.QUOTE, ItemType.CHAPTER -> Visibility.PUBLIC
        ItemType.DECISION -> Visibility.PHONE
        else -> Visibility.ME
    }

    /** Whether [type] is a tree whose items follow their parent. */
    fun isTree(type: ItemType) = type == ItemType.IDEA || type == ItemType.PLAN

    /** Whether an item of [type] can have a level of its own (a chapter always follows its book). */
    fun choosable(type: ItemType) = type != ItemType.CHAPTER

    /**
     * Each item's level, worked out from the levels chosen ([chosen]), the two trees ([ideaParents],
     * [planParents]: each item's parent or null) and each chapter's book ([chapterBooks]). Items in
     * [items] with nothing chosen get their default or their parent's; a loop in a tree (which the
     * app prevents) is broken by treating the item as top level.
     */
    fun resolve(
        items: Collection<ItemRef>,
        chosen: Map<ItemRef, Visibility>,
        ideaParents: Map<Long, Long?>,
        planParents: Map<Long, Long?>,
        chapterBooks: Map<Long, Long>,
    ): Map<ItemRef, Visibility> {
        val result = HashMap<ItemRef, Visibility>()
        fun of(ref: ItemRef, seen: MutableSet<ItemRef>): Visibility {
            result[ref]?.let { return it }
            val level = when (ref.type) {
                ItemType.CHAPTER -> chapterBooks[ref.id]?.let { of(ItemRef(ItemType.BOOK, it), seen) } ?: default(ItemType.CHAPTER)
                ItemType.IDEA, ItemType.PLAN -> {
                    val parents = if (ref.type == ItemType.IDEA) ideaParents else planParents
                    val parent = parents[ref.id]?.let { ItemRef(ref.type, it) }?.takeIf { seen.add(it) }
                    val parentLevel = parent?.let { of(it, seen) }
                    val own = chosen[ref] ?: parentLevel ?: default(ref.type)
                    parentLevel?.let { Visibility.narrower(own, it) } ?: own
                }
                else -> chosen[ref] ?: default(ref.type)
            }
            return Visibility.narrower(level, cap(ref.type)).also { result[ref] = it }
        }
        items.forEach { of(it, mutableSetOf(it)) }
        return result
    }
}
