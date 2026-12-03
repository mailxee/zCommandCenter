package com.example.xcommandcenter.domain

import org.junit.Assert.assertEquals
import org.junit.Test

/** Which items "Collapse all" and "Collapse all below" fold (§2.84). */
class FoldAllTest {
    // 1 ─ 2 ─ 3 ─ 4, 1 ─ 5, 6 alone, 7 under a parent that isn't there.
    private val tree = listOf(1L to null, 2L to 1L, 3L to 2L, 4L to 3L, 5L to 1L, 6L to null, 7L to 99L)

    @Test
    fun everyParentOrOnlyThoseBelowAnItem() {
        assertEquals(setOf(1L, 2L, 3L), FoldAll.parents(tree))
        assertEquals(setOf(2L, 3L), FoldAll.parents(tree, below = 2))
        assertEquals(emptySet<Long>(), FoldAll.parents(tree, below = 5))
    }

    @Test
    fun planWithTasksIsAParent() {
        assertEquals(setOf(1L, 2L, 3L, 6L), FoldAll.parents(tree, alsoParents = setOf(6, 42)))
        assertEquals(setOf(3L), FoldAll.parents(tree, alsoParents = setOf(6), below = 3))
    }
}
