package com.example.xcommandcenter.data

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.xcommandcenter.XCommandCenterApp
import com.example.xcommandcenter.data.entity.TaskEntity
import com.example.xcommandcenter.domain.ItemRef
import com.example.xcommandcenter.domain.ItemType
import com.example.xcommandcenter.domain.TaskArchive
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Changing or ticking a task records when, and takes the Archived tag off it (§2.92). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class TaskArchiveTagTest {
    private val c = (ApplicationProvider.getApplicationContext<Context>() as XCommandCenterApp).container

    private fun archived(id: Long) = runBlocking { c.tagRepository.observeTags(ItemRef(ItemType.TASK, id)).first().any { it.name == TaskArchive.TAG } }

    @Test
    fun touchingATaskUnarchivesIt() = runBlocking {
        val id = c.taskRepository.save(TaskEntity(title = "Old"), emptyList(), emptyList())
        assertNotNull(c.taskRepository.get(id)?.updatedAt)
        val ref = ItemRef(ItemType.TASK, id)

        c.tagRepository.add(ref, TaskArchive.TAG)
        assertTrue(archived(id))
        c.taskRepository.save(c.taskRepository.get(id)!!.copy(title = "Old, edited"), emptyList(), emptyList())
        assertTrue(!archived(id))

        c.tagRepository.add(ref, TaskArchive.TAG)
        val before = c.taskRepository.get(id)!!.updatedAt!!
        Thread.sleep(5)
        c.taskRepository.setCompleted(id, true)
        assertTrue(!archived(id))
        assertTrue(c.taskRepository.get(id)!!.updatedAt!! > before)
        // The tag goes once nothing carries it.
        assertNull(c.tagRepository.find(TaskArchive.TAG))
        assertEquals("Old, edited", c.taskRepository.get(id)?.title)
    }
}
