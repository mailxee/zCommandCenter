package com.example.xcommandcenter.data.entity

import androidx.room.DatabaseView
import com.example.xcommandcenter.domain.ItemRef
import com.example.xcommandcenter.domain.ItemType

/**
 * One row per item across every table, with a display title. Linked-item lists and the link
 * picker query this view, so they need no per-type code, and Room re-emits their Flows whenever
 * an underlying table changes (renaming a book updates every list it is linked from).
 *
 * The type literals must match [ItemType] names. The query is a constant so the migration that
 * makes the view again (version 16) uses the very same text, which Room checks.
 */
const val ITEM_INDEX_QUERY = """
        SELECT 'TASK' AS type, id, title, NULL AS subtitle FROM tasks
        UNION ALL SELECT 'HABIT', id, name, NULL FROM habits
        UNION ALL SELECT 'PLAN', id, title, NULL FROM plans
        UNION ALL SELECT 'NOTE', id,
            CASE WHEN TRIM(title) <> '' THEN title ELSE REPLACE(SUBSTR(body, 1, 80), CHAR(10), ' ') END,
            NULL FROM notes
        UNION ALL SELECT 'BOOK', id, title, NULLIF(author, '') FROM books
        UNION ALL SELECT 'CHAPTER', c.id, c.title, b.title FROM chapters c JOIN books b ON b.id = c.bookId
        UNION ALL SELECT 'QUOTE', id, text, NULLIF(author, '') FROM quotes
        UNION ALL SELECT 'BLOCK', b.id, b.title, s.name FROM blocks b LEFT JOIN schedules s ON s.id = b.scheduleId
        UNION ALL SELECT 'PERSON', id, name, NULL FROM people
        UNION ALL SELECT 'IDEA', id, title,
            CASE kind WHEN 'VISION' THEN 'Vision' WHEN 'BELIEF' THEN 'Belief' WHEN 'PRINCIPLE' THEN 'Principle'
                WHEN 'QUESTION' THEN 'Question' ELSE 'Idea' END
            FROM ideas
        UNION ALL SELECT 'DECISION', id, question,
            CASE status WHEN 'OPEN' THEN 'Open' WHEN 'DECIDED' THEN 'Decided' WHEN 'REVIEWED' THEN 'Reviewed' ELSE 'Superseded' END
            FROM decisions
    """

/** The view as version 16 made it, before decisions, for that migration (later ones make it again from Room's own text). */
const val ITEM_INDEX_QUERY_16 = """
        SELECT 'TASK' AS type, id, title, NULL AS subtitle FROM tasks
        UNION ALL SELECT 'HABIT', id, name, NULL FROM habits
        UNION ALL SELECT 'PLAN', id, title, NULL FROM plans
        UNION ALL SELECT 'NOTE', id,
            CASE WHEN TRIM(title) <> '' THEN title ELSE REPLACE(SUBSTR(body, 1, 80), CHAR(10), ' ') END,
            NULL FROM notes
        UNION ALL SELECT 'BOOK', id, title, NULLIF(author, '') FROM books
        UNION ALL SELECT 'CHAPTER', c.id, c.title, b.title FROM chapters c JOIN books b ON b.id = c.bookId
        UNION ALL SELECT 'QUOTE', id, text, NULLIF(author, '') FROM quotes
        UNION ALL SELECT 'BLOCK', b.id, b.title, s.name FROM blocks b LEFT JOIN schedules s ON s.id = b.scheduleId
        UNION ALL SELECT 'PERSON', id, name, NULL FROM people
        UNION ALL SELECT 'IDEA', id, title,
            CASE kind WHEN 'VISION' THEN 'Vision' WHEN 'BELIEF' THEN 'Belief' WHEN 'PRINCIPLE' THEN 'Principle'
                WHEN 'QUESTION' THEN 'Question' ELSE 'Idea' END
            FROM ideas
    """

/** See [ITEM_INDEX_QUERY]. */
@DatabaseView(viewName = "item_index", value = ITEM_INDEX_QUERY)
data class ItemIndexEntry(
    val type: ItemType,
    val id: Long,
    val title: String,
    /** Author for books and quotes, parent book title for chapters, schedule name for blocks, kind for ideas. */
    val subtitle: String?,
) {
    val ref: ItemRef get() = ItemRef(type, id)
}

/** A chapter's book, for showing a linked chapter as its book on cards. */
data class ChapterBook(val chapterId: Long, val id: Long, val title: String, val subtitle: String?) {
    val entry: ItemIndexEntry get() = ItemIndexEntry(ItemType.BOOK, id, title, subtitle)
}

/** A linked item together with the item it is linked from; feeds the tab lists. */
data class OwnedLink(
    val ownerType: ItemType,
    val ownerId: Long,
    val type: ItemType,
    val id: Long,
    val title: String,
    val subtitle: String?,
) {
    val owner: ItemRef get() = ItemRef(ownerType, ownerId)
    val entry: ItemIndexEntry get() = ItemIndexEntry(type, id, title, subtitle)
}

/** An item's text, such as its explanation for the map. */
data class ItemText(val type: ItemType, val id: Long, val text: String) {
    val ref: ItemRef get() = ItemRef(type, id)
}

/** An idea or plan's place in its tree, for the link picker's outline. */
data class TreeNode(val id: Long, val parentId: Long?, val sortOrder: Int)

/** A plan and the plan it is under, for the map. */
data class PlanParent(val id: Long, val parentId: Long)
