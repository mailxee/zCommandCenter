package com.example.xcommandcenter.data.repository

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.xcommandcenter.XCommandCenterApp
import com.example.xcommandcenter.data.backup.BackupData
import com.example.xcommandcenter.data.backup.BackupFormat
import com.example.xcommandcenter.data.entity.IdeaEntity
import com.example.xcommandcenter.domain.TabOrder
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.ZoneId

/** Starred ideas (§2.97): a bookmark, latest first, kept through edits and backups, read on their own. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class StarTest {
    private val c = (ApplicationProvider.getApplicationContext<Context>() as XCommandCenterApp).container

    @Test
    fun starredIdeasComeLatestFirstAndStayStarredThroughAnEdit() = runBlocking {
        val a = c.ideaRepository.save(IdeaEntity(title = "A"))
        val b = c.ideaRepository.save(IdeaEntity(title = "B"))
        c.ideaRepository.save(IdeaEntity(title = "Under B", parentId = b))
        c.ideaRepository.setStarred(a, true)
        Thread.sleep(5)
        c.ideaRepository.setStarred(b, true)
        assertEquals(listOf("B", "A"), c.ideaRepository.observeStarred().first().map { it.title })

        // The idea's page holds a copy from before the star; saving it keeps the star.
        c.ideaRepository.save(IdeaEntity(id = a, title = "A renamed"))
        assertNotNull(c.ideaRepository.get(a)!!.starredAt)

        c.ideaRepository.setStarred(a, false)
        assertNull(c.ideaRepository.get(a)!!.starredAt)
        assertEquals(listOf("B"), c.ideaRepository.observeStarred().first().map { it.title })

        // Read on its own: without the idea under it, and not a revision set.
        val tree = c.revisionRepository.ideaTree(b)!!
        assertEquals(listOf("B"), tree.order.map { tree.node(it).title })
        assertEquals(emptyList<Long>(), c.revisionRepository.setIds())
    }

    @Test
    fun theStarIsInTheBackup() {
        val zone = ZoneId.of("UTC")
        val data = BackupData(ideas = listOf(IdeaEntity(id = 1, title = "Kept", createdAt = 0, starredAt = 1_800_000_000_000), IdeaEntity(id = 2, title = "Plain", createdAt = 0)))
        val back = BackupFormat.fromSheets(BackupFormat.toSheets(data, TabOrder.default, zone), zone).data
        assertEquals(listOf(1_800_000_000_000, null), back.ideas.sortedBy { it.id }.map { it.starredAt })
    }
}
