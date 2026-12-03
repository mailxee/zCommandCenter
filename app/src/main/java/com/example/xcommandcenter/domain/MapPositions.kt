package com.example.xcommandcenter.domain

/**
 * How far items were dragged on the map, for viewing only: nothing about the items or their links
 * changes. Each item keeps an offset in dp from where its layout puts it, and everything below it
 * in the map's tree moves with it, so a dragged branch keeps its shape (§2.70). Each arrangement
 * belongs to one view (mode and the item whose network is shown), so moving items in one map
 * leaves the others as laid out.
 *
 * Views of the earlier format (absolute places per layout) are dropped on the next change.
 */
object MapPositions {
    private const val PREFIX = "o:"

    fun viewKey(mode: AppMode, root: ItemRef?): String =
        "$PREFIX${mode.name}/" + (root?.let { "${it.type.name}:${it.id}" } ?: "all")

    /** "view|TYPE:id|x|y" entries, as stored in the settings. */
    fun encode(view: String, ref: ItemRef, point: GraphLayout.Point): String = "$view|${ref.type.name}:${ref.id}|${point.x}|${point.y}"

    /** Every view's offsets from the stored entries; malformed and old-format entries are skipped. */
    fun parse(entries: Set<String>?): Map<String, Map<ItemRef, GraphLayout.Point>> {
        val out = HashMap<String, HashMap<ItemRef, GraphLayout.Point>>()
        entries.orEmpty().forEach { entry ->
            if (!entry.startsWith(PREFIX)) return@forEach
            val parts = entry.split('|')
            if (parts.size != 4) return@forEach
            val (type, id) = parts[1].split(':').takeIf { it.size == 2 } ?: return@forEach
            val itemType = ItemType.entries.firstOrNull { it.name == type } ?: return@forEach
            val ref = ItemRef(itemType, id.toLongOrNull() ?: return@forEach)
            val x = parts[2].toFloatOrNull()?.takeIf { it.isFinite() } ?: return@forEach
            val y = parts[3].toFloatOrNull()?.takeIf { it.isFinite() } ?: return@forEach
            out.getOrPut(parts[0]) { HashMap() }[ref] = GraphLayout.Point(x, y)
        }
        return out
    }

    /** [entries] with [ref]'s offset in [view] set to [point] (any earlier one there replaced). */
    fun move(entries: Set<String>?, view: String, ref: ItemRef, point: GraphLayout.Point): Set<String> {
        val prefix = "$view|${ref.type.name}:${ref.id}|"
        return entries.orEmpty().filter { it.startsWith(PREFIX) && !it.startsWith(prefix) }.toSet() + encode(view, ref, point)
    }

    /** [entries] without the offsets of [refs] in [view]: those items go back to the layout's places. */
    fun forget(entries: Set<String>?, view: String, refs: Collection<ItemRef>): Set<String> {
        val prefixes = refs.map { "$view|${it.type.name}:${it.id}|" }
        return entries.orEmpty().filter { e -> e.startsWith(PREFIX) && prefixes.none { e.startsWith(it) } }.toSet()
    }

    /**
     * Where an item dragged under [style] is kept (§2.88): each layout keeps its own places, so
     * trying another layout and coming back finds them again.
     */
    fun styledKey(view: String, style: MapStyle): String = "$view@${style.name}"

    /**
     * Each of [refs]' offset in [view] for the layout its branch has now ([styleOf]); one kept from
     * before layouts kept their own counts for whichever layout it has.
     */
    fun resolve(all: Map<String, Map<ItemRef, GraphLayout.Point>>, view: String, refs: Collection<ItemRef>, styleOf: (ItemRef) -> MapStyle): Map<ItemRef, GraphLayout.Point> {
        val legacy = all[view].orEmpty()
        return refs.mapNotNull { r -> (all[styledKey(view, styleOf(r))]?.get(r) ?: legacy[r])?.let { r to it } }.toMap()
    }

    /** [entries] with [ref] at [point] in [view] under [style]; an offset from before layouts kept their own goes. */
    fun moveStyled(entries: Set<String>?, view: String, style: MapStyle, ref: ItemRef, point: GraphLayout.Point): Set<String> =
        move(forget(entries, view, listOf(ref)), styledKey(view, style), ref, point)

    /** [entries] with [view]'s offsets from before layouts kept their own kept under each item's layout now. */
    fun pin(entries: Set<String>?, view: String, styleOf: (ItemRef) -> MapStyle?): Set<String> {
        var out = entries.orEmpty()
        parse(entries)[view].orEmpty().forEach { (ref, point) ->
            out = styleOf(ref)?.let { moveStyled(out, view, it, ref, point) } ?: out
        }
        return out
    }

    /** [entries] without [refs]' offsets in [view] for the layouts they have now ([styleOf]): back to its places. */
    fun forgetStyled(entries: Set<String>?, view: String, refs: Collection<ItemRef>, styleOf: (ItemRef) -> MapStyle): Set<String> {
        var out = forget(entries, view, refs)
        refs.groupBy(styleOf).forEach { (style, group) -> out = forget(out, styledKey(view, style), group) }
        return out
    }

    /** [entries] without any offset in [view]: its map goes back to the layout's own places. */
    fun reset(entries: Set<String>?, view: String): Set<String> =
        entries.orEmpty().filter { it.startsWith(PREFIX) && !it.startsWith("$view|") && !it.startsWith("$view@") }.toSet()
}
