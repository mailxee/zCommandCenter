package com.example.xcommandcenter.ui.navigation

import com.example.xcommandcenter.domain.ItemRef
import com.example.xcommandcenter.domain.ItemType

/** Every item of every type opens through one route, `item/{type}/{id}`; id 0 creates a new one. */
object Routes {
    const val HOME = "home"
    const val SETTINGS = "settings"
    const val GLOSSARY = "glossary"
    const val BIN = "bin"

    /** Revising (§2.86): set [ARG_SET] (0 for every set's review) in mode [ARG_MODE] (READ, RECALL or BOOK). */
    const val ARG_SET = "set"
    const val ARG_MODE = "mode"
    /** A starred idea to read on its own instead of a set (§2.97); 0 for none. */
    const val ARG_IDEA = "idea"
    /** The place to start reading at, by its key in the tree (a search result, §2.98); empty for the top. */
    const val ARG_AT = "at"
    const val REVISE = "revise?$ARG_SET={$ARG_SET}&$ARG_MODE={$ARG_MODE}&$ARG_IDEA={$ARG_IDEA}&$ARG_AT={$ARG_AT}"

    fun revise(setId: Long, mode: String, at: String = ""): String = "revise?$ARG_SET=$setId&$ARG_MODE=$mode&$ARG_AT=${android.net.Uri.encode(at)}"

    fun readIdea(ideaId: Long): String = "revise?$ARG_IDEA=$ideaId"

    /** The map of links and Tidy links; [ARG_ROOT] is an item as "TYPE:id", empty for every network. */
    const val ARG_ROOT = "root"
    /** A Tidy links finding to select on the map, by its key. */
    const val ARG_FOCUS = "focus"
    const val MAP = "map?$ARG_ROOT={$ARG_ROOT}&$ARG_FOCUS={$ARG_FOCUS}"
    const val TIDY = "tidy?$ARG_ROOT={$ARG_ROOT}"

    fun map(root: ItemRef?, focus: String? = null): String =
        "map?$ARG_ROOT=${root?.let(::encodeRef).orEmpty()}&$ARG_FOCUS=${focus.orEmpty()}"

    fun tidy(root: ItemRef?): String = "tidy?$ARG_ROOT=${root?.let(::encodeRef).orEmpty()}"

    fun encodeRef(ref: ItemRef): String = "${ref.type.name}:${ref.id}"

    fun parseRef(text: String?): ItemRef? {
        val (type, id) = text?.split(':')?.takeIf { it.size == 2 } ?: return null
        return ItemType.entries.firstOrNull { it.name == type }?.let { t -> id.toLongOrNull()?.let { ItemRef(t, it) } }
    }

    const val ARG_TYPE = "type"
    const val ARG_ID = "id"
    /** Optional parent for a new plan or idea, or the book of a chapter; 0 means none. */
    const val ARG_PARENT = "parent"
    /** Optional start, in minutes of the day, for a new schedule block; -1 means none. */
    const val ARG_START = "start"

    /** Optional item ("TYPE:id") a new item is linked to once saved, such as the plan a new task is added from; empty for none. */
    const val ARG_LINK = "link"

    const val ITEM = "item/{$ARG_TYPE}/{$ARG_ID}?$ARG_PARENT={$ARG_PARENT}&$ARG_START={$ARG_START}&$ARG_LINK={$ARG_LINK}"

    fun item(ref: ItemRef): String = "item/${ref.type.name}/${ref.id}"

    fun newItem(type: ItemType, parentId: Long? = null, link: ItemRef? = null): String =
        "item/${type.name}/0" + listOfNotNull(parentId?.let { "$ARG_PARENT=$it" }, link?.let { "$ARG_LINK=${encodeRef(it)}" })
            .joinToString("&").let { if (it.isEmpty()) "" else "?$it" }

    /** A new schedule block starting at [minute] of the day. */
    fun newBlock(minute: Int): String = "item/${ItemType.BLOCK.name}/0?$ARG_START=$minute"
}
