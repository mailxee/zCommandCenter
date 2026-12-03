package com.example.xcommandcenter.domain

/** Which items "Collapse all" or "Expand all" folds (§2.84). */
object FoldAll {
    /**
     * The parents in a tree given as (id, parent id) pairs: items with an item under them, or among
     * [alsoParents] (a plan with tasks under it). With [below], only that item and those under it.
     */
    fun parents(tree: List<Pair<Long, Long?>>, alsoParents: Set<Long> = emptySet(), below: Long? = null): Set<Long> {
        val ids = tree.map { it.first }.toSet()
        val children = tree.filter { it.second != null && it.second in ids }.groupBy({ it.second!! }, { it.first })
        val parents = children.keys + alsoParents.filter { it in ids }
        if (below == null) return parents
        val within = mutableSetOf<Long>()
        val stack = ArrayDeque(listOf(below))
        while (stack.isNotEmpty()) {
            val id = stack.removeLast()
            if (within.add(id)) stack.addAll(children[id].orEmpty())
        }
        return parents intersect within
    }
}
