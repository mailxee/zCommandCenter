package com.example.xcommandcenter.data.bin

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.xcommandcenter.XCommandCenterApp
import com.example.xcommandcenter.data.entity.BookEntity
import com.example.xcommandcenter.data.entity.IdeaEntity
import com.example.xcommandcenter.data.entity.IdeaListItemEntity
import com.example.xcommandcenter.data.entity.TaskEntity
import com.example.xcommandcenter.domain.ItemRef
import com.example.xcommandcenter.domain.ItemType
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Deleting goes to the recycle bin, and what is there comes back as it was (§2.83). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class RecycleBinTest {
    private val c = (ApplicationProvider.getApplicationContext<Context>() as XCommandCenterApp).container
    private val bin = c.recycleBin

    @Before
    fun emptyBin() = runBlocking { bin.empty() }

    private fun idea(title: String, parent: Long? = null, order: Int = 0) = runBlocking {
        c.ideaRepository.save(IdeaEntity(title = title, body = "about $title", parentId = parent, sortOrder = order, createdAt = 0))
    }

    private fun linked(ref: ItemRef) = runBlocking { c.linkRepository.observeLinked(ref).first().map { ItemRef(it.type, it.id) }.toSet() }

    @Test
    fun anIdeaComesBackWithItsLinksTagsListAndChildren() = runBlocking {
        val parent = idea("Parent")
        val id = idea("Middle", parent)
        c.ideaRepository.save(c.ideaRepository.get(id)!!, listOf(IdeaListItemEntity(ideaId = id, position = 0, text = "a point")))
        val child = idea("Child", id)
        val other = idea("Other")
        val ref = ItemRef(ItemType.IDEA, id)
        c.linkRepository.link(ref, ItemRef(ItemType.IDEA, other))
        c.tagRepository.add(ref, "bin-test")
        c.reminderRepository.replace(ref, listOf(System.currentTimeMillis() + 86_400_000))

        c.ideaRepository.delete(id)
        assertNull(c.ideaRepository.get(id))
        // The child moved up to the parent, as before the bin.
        assertEquals(parent, c.ideaRepository.get(child)!!.parentId)
        val entry = bin.entries.first().single()
        assertEquals("Middle", entry.title)
        assertEquals(ItemType.IDEA, entry.type)
        assertEquals(entry, bin.lastKept.value)

        bin.restore(entry.id)
        val back = c.ideaRepository.get(id)!!
        assertEquals("Middle", back.title)
        assertEquals("about Middle", back.body)
        assertEquals(parent, back.parentId)
        assertEquals(id, c.ideaRepository.get(child)!!.parentId)
        assertEquals(listOf("a point"), c.ideaRepository.listItems(id).map { it.text })
        assertTrue(ItemRef(ItemType.IDEA, other) in linked(ref))
        assertEquals(listOf("bin-test"), c.tagRepository.observeTags(ref).first().map { it.name })
        assertEquals(1, c.reminderRepository.times(ref).size)
        assertEquals(emptyList<Any>(), bin.entries.first())
    }

    @Test
    fun linksToItemsGoneMeanwhileAreLeftOutAndAMovedChildStaysPut() = runBlocking {
        val id = idea("Hub")
        val child = idea("Spoke", id)
        val gone = idea("Gone")
        val elsewhere = idea("Elsewhere")
        val ref = ItemRef(ItemType.IDEA, id)
        c.linkRepository.link(ref, ItemRef(ItemType.IDEA, gone))
        c.ideaRepository.delete(id)
        val hubEntry = bin.entries.first().single()
        c.ideaRepository.delete(gone)
        // The child was moved somewhere else meanwhile: it stays there.
        c.ideaRepository.save(c.ideaRepository.get(child)!!.copy(parentId = elsewhere))

        bin.restore(hubEntry.id)
        assertEquals("Hub", c.ideaRepository.get(id)!!.title)
        assertEquals(emptySet<ItemRef>(), linked(ref))
        assertEquals(elsewhere, c.ideaRepository.get(child)!!.parentId)
    }

    @Test
    fun aBookComesBackWithItsChaptersAndAChapterInItsPlace() = runBlocking {
        val book = c.bookRepository.save(BookEntity(title = "Bin book", author = ""))
        val one = c.bookRepository.addChapter(book, "One")
        val two = c.bookRepository.addChapter(book, "Two")
        val three = c.bookRepository.addChapter(book, "Three")
        c.linkRepository.link(ItemRef(ItemType.CHAPTER, two), ItemRef(ItemType.BOOK, book))

        c.bookRepository.deleteChapter(two)
        assertEquals(listOf("One", "Three"), c.bookRepository.observeChapters(book).first().map { it.title })
        bin.restore(bin.entries.first().single().id)
        assertEquals(listOf("One", "Two", "Three"), c.bookRepository.observeChapters(book).first().map { it.title })
        assertEquals(listOf(0, 1, 2), c.bookRepository.observeChapters(book).first().map { it.position })

        c.bookRepository.delete(book)
        val entry = bin.entries.first().single()
        assertEquals(4, entry.count)
        bin.restore(entry.id)
        assertEquals("Bin book", c.bookRepository.get(book)!!.title)
        assertEquals(listOf(one, two, three), c.bookRepository.observeChapters(book).first().map { it.id })
        assertTrue(ItemRef(ItemType.BOOK, book) in linked(ItemRef(ItemType.CHAPTER, two)))
    }

    @Test
    fun aChapterWhoseBookIsGoneCantComeBack() = runBlocking {
        val book = c.bookRepository.save(BookEntity(title = "Short-lived", author = ""))
        val chapter = c.bookRepository.addChapter(book, "Lonely")
        c.bookRepository.deleteChapter(chapter)
        val entry = bin.entries.first().single()
        c.bookRepository.delete(book)
        bin.deleteForever(bin.entries.first().single { it.type == ItemType.BOOK }.id)
        try {
            bin.restore(entry.id)
            fail()
        } catch (e: RecycleBin.RestoreException) {
            assertEquals("Its book is no longer there.", e.message)
        }
        assertEquals(listOf(entry), bin.entries.first())
    }

    @Test
    fun completedTasksGoTogetherAndOldEntriesArePurged() = runBlocking {
        val ids = (1..3).map { c.taskRepository.save(TaskEntity(title = "Done $it", completed = true), emptyList(), emptyList()) }
        c.taskRepository.deleteCompleted(ids.toSet())
        val entry = bin.entries.first().single()
        assertEquals(3, entry.count)
        assertEquals("3 completed tasks", entry.title)
        assertEquals(0, bin.purge(now = entry.deletedAt + 29L * 86_400_000))
        assertEquals(1, bin.purge(now = entry.deletedAt + 31L * 86_400_000))
        assertEquals(emptyList<Any>(), bin.entries.first())
        ids.forEach { assertNull(c.taskRepository.get(it)) }
    }
}
