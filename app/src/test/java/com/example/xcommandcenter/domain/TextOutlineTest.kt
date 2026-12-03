package com.example.xcommandcenter.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Lists typed into text (§2.82): bullets, numbers and letters, nested by indent or by "1.2". */
class TextOutlineTest {
    @Test
    fun pointsNestAndTheRestStays() {
        val r = TextOutline.split(
            """
            Some thoughts on the book.

            - Cheap cognition: AI makes intelligence abundant
              - Satiation
              - Jevons effect
                that wraps onto a second line

            * Messy jobs
            In between, plain text.
            1. First
            2) Second
               a) A letter under it
            """.trimIndent(),
        )
        assertEquals(
            listOf(
                TextOutline.Point("Cheap cognition: AI makes intelligence abundant", 0, null),
                TextOutline.Point("Satiation", 1, 0),
                TextOutline.Point("Jevons effect that wraps onto a second line", 1, 0),
                TextOutline.Point("Messy jobs", 0, null),
                TextOutline.Point("First", 0, null),
                TextOutline.Point("Second", 0, null),
                TextOutline.Point("A letter under it", 1, 5),
            ),
            r.points,
        )
        assertEquals("Some thoughts on the book.\n\nIn between, plain text.", r.rest)
    }

    @Test
    fun dottedNumbersNestAndPlainNumbersAreNotPoints() {
        val r = TextOutline.split("1. Part one\n1.1 Tier one\n1.1.1 Detail\n2. Part two\n2026 was a good year.\n- [x] Done item")
        assertEquals(listOf(0, 1, 2, 0, 0), r.points.map { it.depth })
        assertEquals(listOf(null, 0, 1, null, null), r.points.map { it.parent })
        assertEquals("Done item", r.points.last().text)
        assertEquals("2026 was a good year.", r.rest)
        assertTrue(TextOutline.hasPoints("text\n• a point"))
        assertFalse(TextOutline.hasPoints("No lists here.\n2026 was good."))
    }
}
