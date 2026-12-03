package com.example.xcommandcenter.domain

/**
 * How each map was left (§2.87), so it opens the same way: per view (a map's normal view, or its
 * detailed view, see [detailKey]) what is folded, where it was zoomed to, and in a detailed view
 * the boxes cut back to their title or with their list folded. A view not here was never opened.
 */
object MapViews {
    /** Where the map was looked at: the zoom, and the point of the picture at the screen's middle (dp). */
    data class Camera(val scale: Float, val x: Float, val y: Float)

    data class View(
        val folded: Set<ItemRef> = emptySet(),
        val camera: Camera? = null,
        /** Detailed view only: boxes showing just their title. */
        val titleOnly: Set<ItemRef> = emptySet(),
        /** Detailed view only: boxes with their list folded to a count. */
        val listHidden: Set<ItemRef> = emptySet(),
    )

    private const val PREFIX = "v:"
    private const val DETAIL = "+detail"

    /** The detailed view's own key beside a map's [view] key (see [MapPositions.viewKey]). */
    fun detailKey(view: String): String = view + DETAIL

    fun isDetail(view: String): Boolean = view.endsWith(DETAIL)

    private fun refs(set: Set<ItemRef>) = set.joinToString(",") { "${it.type.name}:${it.id}" }

    private fun parseRefs(text: String): Set<ItemRef> = text.split(',').mapNotNull { part ->
        val (type, id) = part.split(':').takeIf { it.size == 2 } ?: return@mapNotNull null
        val t = ItemType.entries.firstOrNull { it.name == type } ?: return@mapNotNull null
        id.toLongOrNull()?.let { ItemRef(t, it) }
    }.toSet()

    /** "v:view|f=…|c=scale,x,y|t=…|l=…", one entry per view. */
    fun encode(view: String, v: View): String = buildString {
        append(PREFIX).append(view)
        append("|f=").append(refs(v.folded))
        v.camera?.let { append("|c=").append(it.scale).append(',').append(it.x).append(',').append(it.y) }
        if (v.titleOnly.isNotEmpty()) append("|t=").append(refs(v.titleOnly))
        if (v.listHidden.isNotEmpty()) append("|l=").append(refs(v.listHidden))
    }

    fun parse(entries: Set<String>?): Map<String, View> = entries.orEmpty().mapNotNull { entry ->
        if (!entry.startsWith(PREFIX)) return@mapNotNull null
        val parts = entry.removePrefix(PREFIX).split('|')
        var v = View()
        parts.drop(1).forEach { p ->
            val value = p.substringAfter('=', "")
            when (p.substringBefore('=')) {
                "f" -> v = v.copy(folded = parseRefs(value))
                "t" -> v = v.copy(titleOnly = parseRefs(value))
                "l" -> v = v.copy(listHidden = parseRefs(value))
                "c" -> value.split(',').mapNotNull { it.toFloatOrNull()?.takeIf(Float::isFinite) }.takeIf { it.size == 3 }?.let { (s, x, y) ->
                    v = v.copy(camera = Camera(s, x, y))
                }
            }
        }
        parts[0] to v
    }.toMap()

    /** [entries] with [view]'s entry changed by [change] (given null if it had none). */
    fun update(entries: Set<String>?, view: String, change: (View?) -> View): Set<String> {
        val all = parse(entries)
        val next = change(all[view])
        return entries.orEmpty().filter { it.startsWith(PREFIX) && !it.startsWith("$PREFIX$view|") }.toSet() + encode(view, next)
    }

    /**
     * What a map folds the first time it opens: with an item in the middle, its own branch stays
     * open, and each item up the line above it shows, with its other branches folded; Everything
     * shows its top items, folded. [parents] is each item's parent; [children] the map's tree.
     */
    fun firstFolds(root: ItemRef?, roots: List<ItemRef>, parents: Map<ItemRef, ItemRef>, children: Map<ItemRef, List<ItemRef>>): Set<ItemRef> {
        if (root == null) return roots.filter { children[it].orEmpty().isNotEmpty() }.toSet()
        val line = generateSequence(parents[root]) { parents[it] }.takeWhile { it != root }.take(1000).toList()
        val keep = line.toSet() + root
        return line.flatMap { children[it].orEmpty() }.filter { it !in keep && children[it].orEmpty().isNotEmpty() }.toSet()
    }
}
