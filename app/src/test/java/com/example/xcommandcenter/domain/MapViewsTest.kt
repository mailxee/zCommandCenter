package com.example.xcommandcenter.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** How each map was left, kept in the settings, and what a map folds the first time (§2.87). */
class MapViewsTest {
    private fun i(id: Long) = ItemRef(ItemType.IDEA, id)

    @Test
    fun aViewIsKeptAndReadBack() {
        val v = MapViews.View(folded = setOf(i(1), i(2)), camera = MapViews.Camera(1.25f, 10.5f, -3f), titleOnly = setOf(i(3)), listHidden = setOf(ItemRef(ItemType.NOTE, 4)))
        val entries = MapViews.update(null, "o:THINK/IDEA:9", { old -> assertNull(old); v })
        assertEquals(v, MapViews.parse(entries)["o:THINK/IDEA:9"])
        // Another view's entry, and a change to the first, keep each other.
        val more = MapViews.update(entries, MapViews.detailKey("o:THINK/IDEA:9")) { MapViews.View(folded = setOf(i(5))) }
        val changed = MapViews.update(more, "o:THINK/IDEA:9") { it!!.copy(folded = emptySet()) }
        val all = MapViews.parse(changed)
        assertEquals(v.copy(folded = emptySet()), all["o:THINK/IDEA:9"])
        assertEquals(setOf(i(5)), all["o:THINK/IDEA:9+detail"]!!.folded)
        assertEquals(2, changed.size)
    }

    @Test
    fun firstTheSideBranchesAboveTheMiddleFold() {
        // G has P and Q; P has M (the middle) and S; M has C; S, Q and C each have something under them.
        val g = i(1); val p = i(2); val q = i(3); val m = i(4); val s = i(5); val c = i(6)
        val parents = mapOf(p to g, q to g, m to p, s to p, c to m, i(7) to s, i(8) to q, i(9) to c)
        // The map's tree from M: P under M, then S and G under P, Q under G.
        val children = mapOf(m to listOf(c, p), c to listOf(i(9)), p to listOf(s, g), s to listOf(i(7)), g to listOf(q), q to listOf(i(8)))
        assertEquals(setOf(s, q), MapViews.firstFolds(m, listOf(m), parents, children))
        // Everything: its top items fold.
        assertEquals(setOf(g), MapViews.firstFolds(null, listOf(g, i(10)), parents, mapOf(g to listOf(p))))
    }
}
