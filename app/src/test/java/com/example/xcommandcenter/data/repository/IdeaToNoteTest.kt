package com.example.xcommandcenter.data.repository

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.xcommandcenter.XCommandCenterApp
import com.example.xcommandcenter.data.entity.IdeaEntity
import com.example.xcommandcenter.data.entity.IdeaListItemEntity
import com.example.xcommandcenter.domain.IdeaKind
import com.example.xcommandcenter.domain.ItemRef
import com.example.xcommandcenter.domain.ItemType
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** An idea and the ideas under it made into one note, as an indented list or the note's list (§2.85). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class IdeaToNoteTest {
    private val c = (ApplicationProvider.getApplicationContext<Context>() as XCommandCenterApp).container
    private var root = 0L
    private val ids = mutableListOf<Long>()

    @Before
    fun tree() = runBlocking {
        c.recycleBin.empty()
        root = c.ideaRepository.save(
            IdeaEntity(title = "Messy Jobs", body = "A book.", kind = IdeaKind.VISION, createdAt = 0),
            listOf(IdeaListItemEntity(ideaId = 0, position = 0, text = "its own point")),
        )
        // Made last-first, as a new idea goes first among its siblings.
        val satiation = c.ideaRepository.save(IdeaEntity(title = "Satiation: demand", parentId = root))
        val autonomy = c.ideaRepository.save(IdeaEntity(title = "Autonomy threshold", body = "where AI\nworks alone", parentId = root))
        val cruise = c.ideaRepository.save(IdeaEntity(title = "Adaptive cruise control", parentId = autonomy))
        ids += listOf(root, autonomy, cruise, satiation)
        c.tagRepository.add(ItemRef(ItemType.IDEA, root), "books")
    }

    @Test
    fun theIdeasUnderItBecomeAnIndentedListAndComeBackTheSame() = runBlocking {
        val before = c.recycleBin.lastKept.value
        val noteId = c.ideaRepository.toNote(root)!!
        val note = c.noteRepository.get(noteId)!!
        assertEquals("Messy Jobs", note.title)
        assertEquals("A book.\n\n- Autonomy threshold: where AI works alone\n  - Adaptive cruise control\n- **Satiation: demand**", note.body)
        assertEquals(listOf("its own point"), c.noteRepository.listItems(noteId).map { it.text })
        assertEquals(listOf("books"), c.tagRepository.observeTags(ItemRef(ItemType.NOTE, noteId)).first().map { it.name })
        ids.forEach { assertNull(c.ideaRepository.get(it)) }
        // In the bin as one entry, with no Undo offered on Home.
        val entry = c.recycleBin.entries.first().single()
        assertEquals(4, entry.count)
        assertEquals(before, c.recycleBin.lastKept.value)

        // Back into ideas: the same names, explanations and nesting.
        val made = c.ideaRepository.fromNote(noteId, IdeaKind.VISION, listAsIdeas = false, textListsAsIdeas = true)!!
        val all = c.ideaRepository.observeAll().first()
        fun under(id: Long) = all.filter { it.parentId == id }.sortedBy { it.sortOrder }
        assertEquals("A book.", all.single { it.id == made.id }.body)
        assertEquals(listOf("Autonomy threshold", "Satiation: demand"), under(made.id).map { it.title })
        assertEquals("where AI works alone", under(made.id)[0].body)
        assertEquals(listOf("Adaptive cruise control"), under(under(made.id)[0].id).map { it.title })
        assertEquals(listOf("its own point"), c.ideaRepository.listItems(made.id).map { it.text })
    }

    @Test
    fun orTheNotesListAndTheBinPutsTheIdeasBack() = runBlocking {
        val noteId = c.ideaRepository.toNote(root, asList = true)!!
        assertEquals("A book.", c.noteRepository.get(noteId)!!.body)
        assertEquals(
            listOf("its own point", "Autonomy threshold: where AI works alone", "– Adaptive cruise control", "**Satiation: demand**"),
            c.noteRepository.listItems(noteId).map { it.text },
        )
        val entry = c.recycleBin.entries.first().single()
        c.recycleBin.restore(entry.id)
        assertEquals(root, c.ideaRepository.get(ids[1])!!.parentId)
        assertEquals(ids[1], c.ideaRepository.get(ids[2])!!.parentId)
        assertNotEquals(null, c.ideaRepository.get(root))
    }
}
