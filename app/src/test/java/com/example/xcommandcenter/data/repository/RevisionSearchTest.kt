package com.example.xcommandcenter.data.repository

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.xcommandcenter.XCommandCenterApp
import com.example.xcommandcenter.data.entity.IdeaEntity
import com.example.xcommandcenter.domain.ItemRef
import com.example.xcommandcenter.domain.ItemType
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The Revise tab's search (§2.98): every set and starred idea, every word, each place once. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class RevisionSearchTest {
    private val c = (ApplicationProvider.getApplicationContext<Context>() as XCommandCenterApp).container
    private fun idea(title: String, body: String = "", parent: Long? = null) =
        runBlocking { c.ideaRepository.save(IdeaEntity(title = title, body = body, parentId = parent)) }

    @Test
    fun searchesSetsAndStarredIdeas() = runBlocking {
        val root = idea("Garden")
        val tomato = idea("Tomatoes", "Water them every morning", root)
        val inSetAndStarred = idea("Morning routine", parent = root)
        c.ideaRepository.reorder(listOf(tomato, inSetAndStarred))
        val starredOnly = idea("Morning pages")
        idea("Morning walk") // neither in a set nor starred
        c.revisionRepository.addSet(ItemRef(ItemType.IDEA, root))
        val setId = c.revisionRepository.setIds().single()
        val starred = listOf(inSetAndStarred, starredOnly)

        val hits = c.revisionRepository.search("morning", starred)
        assertEquals(listOf("Tomatoes", "Morning routine", "Morning pages"), hits.map { it.title })
        assertEquals(listOf(setId, setId, null), hits.map { it.setId })
        assertEquals(starredOnly, hits.last().ideaId)
        assertEquals("Water them every morning", hits.first().snippet)
        assertEquals(listOf("Garden"), hits.first().path)

        // Every word must be there, anywhere in the text.
        assertEquals(listOf(tomato), c.revisionRepository.search("water MORNING", starred).map { it.key.substringAfter(':').toLong() })
        assertEquals(emptyList<Any>(), c.revisionRepository.search("   ", starred))
    }
}
