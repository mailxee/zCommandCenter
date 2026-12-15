package com.example.xcommandcenter.data.repository

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.xcommandcenter.XCommandCenterApp
import com.example.xcommandcenter.data.entity.BookEntity
import com.example.xcommandcenter.data.entity.HabitEntity
import com.example.xcommandcenter.data.entity.IdeaEntity
import com.example.xcommandcenter.data.entity.PlanEntity
import com.example.xcommandcenter.data.entity.TaskEntity
import com.example.xcommandcenter.ui.common.ListLines
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** New items show first everywhere; an idea can be deleted with the ideas below it, and comes back with them. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class NewestFirstTest {
    private val c = (ApplicationProvider.getApplicationContext<Context>() as XCommandCenterApp).container

    @Test
    fun aNewItemGoesFirstInEveryTab() = runBlocking {
        val t1 = c.taskRepository.save(TaskEntity(title = "Older task"), emptyList(), emptyList())
        val t2 = c.taskRepository.save(TaskEntity(title = "Newer task"), emptyList(), emptyList())
        assertEquals(t2, c.taskRepository.observeAll().first().minBy { it.sortOrder }.id)
        assertEquals(true, c.taskRepository.get(t2)!!.sortOrder < c.taskRepository.get(t1)!!.sortOrder)

        c.habitRepository.save(HabitEntity(name = "Older habit"))
        val h2 = c.habitRepository.save(HabitEntity(name = "Newer habit"))
        assertEquals(h2, c.habitRepository.observeAll().first().first().id)

        c.bookRepository.save(BookEntity(title = "Older book"))
        val b2 = c.bookRepository.save(BookEntity(title = "Newer book"))
        assertEquals(b2, c.bookRepository.observeAllWithProgress().first().first().book.id)

        val p = c.planRepository.save(PlanEntity(title = "Plan"))
        c.planRepository.save(PlanEntity(title = "Older step", parentId = p))
        val p2 = c.planRepository.save(PlanEntity(title = "Newer step", parentId = p))
        assertEquals(p2, c.planRepository.observeAll().first().filter { it.parentId == p }.minBy { it.sortOrder }.id)

        val i = c.ideaRepository.save(IdeaEntity(title = "Idea"))
        c.ideaRepository.save(IdeaEntity(title = "Older point", parentId = i))
        val i2 = c.ideaRepository.save(IdeaEntity(title = "Newer point", parentId = i))
        assertEquals(i2, c.ideaRepository.observeAll().first().first { it.parentId == i }.id)
    }

    @Test
    fun aNewListLineGoesFirst() {
        val lines = ListLines()
        val list = lines.add(lines.add(emptyList(), "older"), "newer")
        assertEquals(listOf("newer", "older"), list.map { it.text })
    }

    @Test
    fun anIdeaGoesWithTheIdeasBelowItAndComesBackWithThem() = runBlocking {
        c.recycleBin.empty()
        val root = c.ideaRepository.save(IdeaEntity(title = "Root"))
        val a = c.ideaRepository.save(IdeaEntity(title = "A", parentId = root))
        val a1 = c.ideaRepository.save(IdeaEntity(title = "A1", parentId = a))
        val b = c.ideaRepository.save(IdeaEntity(title = "B", parentId = root))
        val other = c.ideaRepository.save(IdeaEntity(title = "Other"))

        assertEquals(4, c.ideaRepository.deleteWithBelow(root))
        listOf(root, a, a1, b).forEach { assertNull(c.ideaRepository.get(it)) }
        assertEquals("Other", c.ideaRepository.get(other)!!.title)
        val entry = c.recycleBin.entries.first().single()
        assertEquals("Root", entry.title)
        assertEquals(4, entry.count)

        c.recycleBin.restore(entry.id)
        assertEquals(root, c.ideaRepository.get(a)!!.parentId)
        assertEquals(a, c.ideaRepository.get(a1)!!.parentId)
        assertEquals(root, c.ideaRepository.get(b)!!.parentId)
        assertNull(c.ideaRepository.get(root)!!.parentId)
    }
}
