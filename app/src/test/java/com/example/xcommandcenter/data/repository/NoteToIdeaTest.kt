package com.example.xcommandcenter.data.repository

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.xcommandcenter.XCommandCenterApp
import com.example.xcommandcenter.data.entity.IdeaEntity
import com.example.xcommandcenter.data.entity.NoteEntity
import com.example.xcommandcenter.data.entity.NoteListItemEntity
import com.example.xcommandcenter.domain.IdeaKind
import com.example.xcommandcenter.domain.ItemRef
import com.example.xcommandcenter.domain.ItemType
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** A note turned into an idea, its lists becoming ideas under it or staying a list (§2.82). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class NoteToIdeaTest {
    private val c = (ApplicationProvider.getApplicationContext<Context>() as XCommandCenterApp).container

    private fun note(body: String, vararg items: String): Long = runBlocking {
        c.noteRepository.save(
            NoteEntity(title = "Messy Jobs", body = body),
            items.map { NoteListItemEntity(noteId = 0, position = 0, text = it) },
        )
    }

    private fun under(parent: Long, all: List<IdeaEntity>) = all.filter { it.parentId == parent }.sortedBy { it.sortOrder }

    @Test
    fun listsBecomeIdeasUnderTheNote() = runBlocking {
        val noteId = note(
            "Notes on the book.\n- **Autonomy threshold**: where AI works alone\n  - Adaptive cruise control\n- Satiation",
            "Jevons effect: cheaper output, more demand", "Baumol",
        )
        c.tagRepository.add(ItemRef(ItemType.NOTE, noteId), "books")
        val made = c.ideaRepository.fromNote(noteId, IdeaKind.VISION, listAsIdeas = true, textListsAsIdeas = true)!!
        assertEquals(5, made.under)

        val all = c.ideaRepository.observeAll().first()
        val idea = all.single { it.id == made.id }
        assertEquals("Messy Jobs", idea.title)
        assertEquals(IdeaKind.VISION, idea.kind)
        assertEquals("Notes on the book.", idea.body)
        assertEquals(emptyList<Any>(), c.ideaRepository.listItems(made.id))
        val tops = under(made.id, all)
        assertEquals(listOf("Autonomy threshold", "Satiation", "Jevons effect", "Baumol"), tops.map { it.title })
        assertEquals("where AI works alone", tops[0].body)
        assertEquals("cheaper output, more demand", tops[2].body)
        assertEquals(listOf("Adaptive cruise control"), under(tops[0].id, all).map { it.title })
        assertEquals(IdeaKind.IDEA, tops[0].kind)
        // The note is gone; its tag went to the idea.
        assertNull(c.noteRepository.get(noteId))
        assertEquals(listOf("books"), c.tagRepository.observeTags(ItemRef(ItemType.IDEA, made.id)).first().map { it.name })
    }

    @Test
    fun withoutTheOptionsTheListStaysAList() = runBlocking {
        val noteId = note("Notes.\n- a point in the text", "Item one", "Item two")
        val made = c.ideaRepository.fromNote(noteId, IdeaKind.IDEA)!!
        assertEquals(0, made.under)
        val idea = c.ideaRepository.get(made.id)!!
        assertEquals("Notes.\n- a point in the text", idea.body)
        assertEquals(listOf("Item one", "Item two"), c.ideaRepository.listItems(made.id).map { it.text })
    }
}
