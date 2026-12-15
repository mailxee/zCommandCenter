package com.example.xcommandcenter.data.repository

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.xcommandcenter.XCommandCenterApp
import com.example.xcommandcenter.data.entity.IdeaEntity
import com.example.xcommandcenter.data.entity.NoteEntity
import com.example.xcommandcenter.data.entity.NoteListItemEntity
import com.example.xcommandcenter.domain.ItemRef
import com.example.xcommandcenter.domain.ItemType
import com.example.xcommandcenter.domain.Spaced
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Revision sets, today's review and a set read as a tree (§2.86). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class RevisionRepositoryTest {
    private val c = (ApplicationProvider.getApplicationContext<Context>() as XCommandCenterApp).container
    private val rev = c.revisionRepository
    private fun idea(title: String, parent: Long? = null, order: Int = 0) = runBlocking { c.ideaRepository.save(IdeaEntity(title = title, body = "about $title", parentId = parent, sortOrder = order)) }
    private fun ref(id: Long) = ItemRef(ItemType.IDEA, id)

    @Test
    fun anIdeaWithWhatIsUnderItComesUpAFewNewADay() = runBlocking {
        val root = idea("Messy Jobs")
        val kids = (0 until 6).map { idea("Point $it", root, it) }
        c.ideaRepository.reorder(kids) // new ideas go first; these read in the order made
        val setId = rev.addSet(ref(root))
        val summary = rev.observeSets().first().single { it.set.id == setId }
        assertEquals("Messy Jobs", summary.title)
        assertEquals(7, summary.count)
        assertEquals(5, summary.new)
        assertEquals(0, summary.due)

        // New ones in reading order, five a day.
        val queue = rev.queue(setId)
        assertEquals(listOf(root) + kids.take(4), queue.map { it.id })
        rev.rate(ref(root), Spaced.Rating.GOOD)
        rev.rate(ref(kids[0]), Spaced.Rating.AGAIN)
        // Forgotten: due again today, first; four new left for today.
        assertEquals(listOf(kids[0], kids[1], kids[2], kids[3]), rev.queue(setId).map { it.id })
        val card = rev.card(ref(root))!!
        assertEquals(1, card.intervalDays)
        assertTrue(card.due!! > System.currentTimeMillis() + 23 * 3_600_000)
        assertEquals(2, rev.observeToday().first().reviewedToday)

        // An idea put under it later joins the set; one moved out leaves it.
        val late = idea("Late", kids[5])
        rev.sync()
        assertTrue(rev.card(ref(late)) != null)
        c.ideaRepository.save(c.ideaRepository.get(kids[5])!!.copy(parentId = null))
        rev.sync()
        assertNull(rev.card(ref(late)))
        assertEquals(6, rev.observeSets().first().single { it.set.id == setId }.count)

        rev.removeSet(setId)
        assertNull(rev.card(ref(root)))
    }

    @Test
    fun aDeletedIdeaKeepsItsProgressForTheBin() = runBlocking {
        val root = idea("Keep me")
        val setId = rev.addSet(ref(root), includeBelow = false)
        rev.rate(ref(root), Spaced.Rating.EASY)
        c.ideaRepository.delete(root)
        rev.sync()
        assertTrue(rev.observeSets().first().none { it.set.id == setId })
        c.recycleBin.restore(c.recycleBin.entries.first().first { it.itemId == root }.id)
        assertEquals(4, rev.card(ref(root))!!.intervalDays)
        assertTrue(rev.observeSets().first().any { it.set.id == setId })
    }

    @Test
    fun aNotesListsReadAsPointsUnderIt() = runBlocking {
        val noteId = c.noteRepository.save(
            NoteEntity(title = "Stoic practices", body = "Daily habits.\n- **Morning review**: plan the day\n  - Ask what could go wrong\n- Evening notes"),
            listOf(NoteListItemEntity(noteId = 0, position = 0, text = "Voluntary discomfort: a cold shower")),
        )
        val setId = rev.addSet(ItemRef(ItemType.NOTE, noteId))
        val tree = rev.tree(setId)!!
        val root = tree.node(tree.root)
        assertEquals("Stoic practices", root.title)
        assertEquals("Daily habits.", root.body)
        assertEquals(listOf("Morning review", "Evening notes", "Voluntary discomfort"), root.children.map { tree.node(it).title })
        val morning = tree.node(root.children[0])
        assertEquals("plan the day", morning.body)
        assertEquals(listOf("Ask what could go wrong"), morning.children.map { tree.node(it).title })
        assertEquals(5, tree.order.size)
        // A note is one card, however many points it has.
        assertEquals(1, rev.observeSets().first().single { it.set.id == setId }.count)
    }
}
