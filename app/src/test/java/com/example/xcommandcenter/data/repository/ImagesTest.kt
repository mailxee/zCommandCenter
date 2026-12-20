package com.example.xcommandcenter.data.repository

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.xcommandcenter.XCommandCenterApp
import com.example.xcommandcenter.data.bin.RecycleBin
import com.example.xcommandcenter.data.entity.IdeaEntity
import com.example.xcommandcenter.data.entity.ImageEntity
import com.example.xcommandcenter.domain.IdeaKind
import com.example.xcommandcenter.domain.ItemRef
import com.example.xcommandcenter.domain.ItemType
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Images kept with people, ideas and notes, and the recycle bin keeping them (§2.100). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ImagesTest {
    private val c = (ApplicationProvider.getApplicationContext<Context>() as XCommandCenterApp).container
    private val bin = c.recycleBin

    @Before
    fun emptyBin() = runBlocking { bin.empty() }

    private fun idea(title: String) = runBlocking { c.ideaRepository.save(IdeaEntity(title = title, body = "", createdAt = 0)) }

    private fun image(owner: ItemRef, name: String, position: Int = 0) = runBlocking {
        c.imageRepository.insertRow(ImageEntity(ownerType = owner.type, ownerId = owner.id, fileName = name, position = position))
    }

    private fun names(owner: ItemRef) = runBlocking { c.imageRepository.observeFor(owner).first().map { it.fileName } }

    @Test
    fun ourNamesAreRecognisedAndOtherFilesAreNot() {
        val ours = ImageRepository.OURS
        assertTrue(ours.matches("idea-12-a3f9c1.jpg"))
        assertTrue(ours.matches("person-3-00ff00 (1).jpg"))
        assertFalse(ours.matches("holiday.jpg"))
        assertFalse(ours.matches("idea-12-a3f9c1.png"))
        assertFalse(ours.matches("Idea-12-a3f9c1.jpg"))
    }

    @Test
    fun cardsCountEachItemsImages() = runBlocking {
        val a = ItemRef(ItemType.IDEA, idea("Counted"))
        image(a, "idea-${a.id}-000001.jpg")
        image(a, "idea-${a.id}-000002.jpg", 1)
        assertEquals(2, c.imageRepository.counts.first()[a])
        assertEquals(listOf("idea-${a.id}-000001.jpg", "idea-${a.id}-000002.jpg"), names(a))
    }

    @Test
    fun deletingAnItemTakesItsImagesToTheBinAndRestoringBringsThemBack() = runBlocking {
        val ref = ItemRef(ItemType.IDEA, idea("With pictures"))
        val name = "idea-${ref.id}-abcdef.jpg"
        image(ref, name)
        c.ideaRepository.delete(ref.id)
        assertEquals(emptyList<String>(), names(ref))
        // The file is kept while the bin can bring it back.
        assertTrue(name in bin.imageFiles())

        bin.restore(bin.entries.first().single().id)
        assertEquals(listOf(name), names(ref))
        assertFalse(name in bin.imageFiles())
    }

    @Test
    fun oneImageGoesToTheBinOnItsOwnAndComesBack() = runBlocking {
        val ref = ItemRef(ItemType.IDEA, idea("Gallery"))
        val keep = "idea-${ref.id}-111111.jpg"
        val drop = "idea-${ref.id}-222222.jpg"
        image(ref, keep)
        val id = image(ref, drop, 1)

        bin.keepImage(id, ref)
        assertEquals(listOf(keep), names(ref))
        val entry = bin.entries.first().single()
        assertEquals("Image of Gallery", entry.title)
        assertEquals(setOf(drop), bin.imageFiles())

        bin.restore(entry.id)
        assertEquals(listOf(keep, drop), names(ref))
    }

    @Test
    fun anImageWhoseItemIsGoneCantComeBackOnItsOwn() = runBlocking {
        val ref = ItemRef(ItemType.IDEA, idea("Short lived"))
        val id = image(ref, "idea-${ref.id}-333333.jpg")
        bin.keepImage(id, ref)
        val entry = bin.entries.first().single()
        c.ideaRepository.delete(ref.id)
        bin.deleteForever(bin.entries.first().first { it.type == ItemType.IDEA && it.id != entry.id }.id)
        try {
            bin.restore(entry.id)
            fail("restored an image of a deleted idea")
        } catch (e: RecycleBin.RestoreException) {
            assertEquals("Its idea is no longer there.", e.message)
        }
    }

    @Test
    fun imagesFollowANoteMadeIntoAnIdeaAndBack() = runBlocking {
        val ideaId = idea("Shape shifter")
        val name = "idea-$ideaId-444444.jpg"
        image(ItemRef(ItemType.IDEA, ideaId), name)
        val noteId = c.ideaRepository.toNote(ideaId)!!
        assertEquals(listOf(name), names(ItemRef(ItemType.NOTE, noteId)))
        val back = c.ideaRepository.fromNote(noteId, IdeaKind.IDEA)!!
        assertEquals(listOf(name), names(ItemRef(ItemType.IDEA, back.id)))
        assertEquals(emptyList<String>(), names(ItemRef(ItemType.NOTE, noteId)))
    }
}
