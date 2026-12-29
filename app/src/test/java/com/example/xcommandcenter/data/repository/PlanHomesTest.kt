package com.example.xcommandcenter.data.repository

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.xcommandcenter.XCommandCenterApp
import com.example.xcommandcenter.data.db.AppDatabase
import com.example.xcommandcenter.data.entity.HabitEntity
import com.example.xcommandcenter.data.entity.LinkEntity
import com.example.xcommandcenter.data.entity.LinkLabelEntity
import com.example.xcommandcenter.data.entity.PlanEntity
import com.example.xcommandcenter.data.entity.TaskEntity
import com.example.xcommandcenter.domain.ItemRef
import com.example.xcommandcenter.domain.ItemType
import com.example.xcommandcenter.domain.PlanRole
import com.example.xcommandcenter.domain.RecurrenceType
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Every task and habit under one plan, and the two default plans (§2.106). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class PlanHomesTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).allowMainThreadQueries().build()
    private val homes = PlanHomes(db)
    private val links = LinkRepository(db.linkDao(), homes = homes)

    @After
    fun close() = db.close()

    private fun task(id: Long) = ItemRef(ItemType.TASK, id)
    private fun plan(id: Long) = ItemRef(ItemType.PLAN, id)
    private suspend fun planOf(ref: ItemRef) = homes.planOf(ref)
    private suspend fun plansOf(ref: ItemRef) =
        db.linkDao().observeLinked(ref.type, ref.id).first().filter { it.type == ItemType.PLAN }.map { it.id }

    @Test
    fun theRestPlanIsFoundByNameAndRepeatingTasksMoveToANewRecurringPlan() = runBlocking {
        val rest = db.planDao().insert(PlanEntity(title = "Rest of the tasks"))
        val mine = db.planDao().insert(PlanEntity(title = "Become a writer"))
        val bill = db.taskDao().insert(TaskEntity(title = "Utility bills", recurrenceType = RecurrenceType.MONTHLY))
        val oneOff = db.taskDao().insert(TaskEntity(title = "Scan the file"))
        val writing = db.taskDao().insert(TaskEntity(title = "Write on substack", recurrenceType = RecurrenceType.WEEKLY, weekdays = 1))
        db.linkDao().insert(LinkEntity.between(plan(rest), task(bill)))
        db.linkDao().insert(LinkEntity.between(plan(rest), task(oneOff)))
        db.linkDao().insert(LinkEntity.between(plan(mine), task(writing)))

        assertTrue(homes.ensure())
        val defaults = homes.defaults()
        assertEquals(rest, defaults.rest)
        assertEquals(PlanRole.REST, db.planDao().get(rest)!!.role)
        val recurring = db.planDao().get(defaults.recurring)!!
        assertEquals("Recurring tasks", recurring.title)
        assertNull(recurring.parentId)
        assertEquals(defaults.recurring, planOf(task(bill)))
        assertEquals(rest, planOf(task(oneOff)))
        // A repeating task under a plan of its own stays there.
        assertEquals(mine, planOf(task(writing)))
        assertFalse(homes.ensure())

        // After that first time, a repeating task in Rest of the tasks stays where it is put.
        links.link(task(bill), plan(rest))
        homes.ensure()
        assertEquals(rest, planOf(task(bill)))
    }

    @Test
    fun anItemWithNoPlanGoesToADefaultOneAndAnItemUnderSeveralKeepsOne() = runBlocking {
        val a = db.planDao().insert(PlanEntity(title = "Health"))
        val b = db.planDao().insert(PlanEntity(title = "Money"))
        val loose = db.taskDao().insert(TaskEntity(title = "Call Ali"))
        val repeating = db.taskDao().insert(TaskEntity(title = "Pay rent", recurrenceType = RecurrenceType.MONTHLY))
        val habit = db.habitDao().insert(HabitEntity(name = "Walk"))
        val twice = db.taskDao().insert(TaskEntity(title = "Budget"))
        val label = db.linkDao().insertLabel(LinkLabelEntity(forward = "supports", sortOrder = 0))
        db.linkDao().insert(LinkEntity.between(plan(a), task(twice)).copy(createdAt = 1))
        db.linkDao().insert(LinkEntity.labelled(task(twice), plan(b), label).copy(createdAt = 2))

        homes.ensure()
        val defaults = homes.defaults()
        assertEquals(listOf(defaults.rest), plansOf(task(loose)))
        assertEquals(listOf(defaults.recurring), plansOf(task(repeating)))
        assertEquals(listOf(defaults.rest), plansOf(ItemRef(ItemType.HABIT, habit)))
        // The newest of its own plans wins, and being under a plan carries no label.
        assertEquals(listOf(b), plansOf(task(twice)))
        assertTrue(db.linkDao().observeAll().first().filter { PlanHomes.isMembership(ItemRef(it.aType, it.aId), ItemRef(it.bType, it.bId)) }.all { it.labelId == null })
    }

    @Test
    fun linkingToAPlanMovesTheTaskAndTheDefaultPlansStayOpen() = runBlocking {
        val a = db.planDao().insert(PlanEntity(title = "Health"))
        val b = db.planDao().insert(PlanEntity(title = "Money"))
        val t = db.taskDao().insert(TaskEntity(title = "Budget"))
        links.link(task(t), plan(a))
        links.link(plan(b), task(t))
        assertEquals(listOf(b), plansOf(task(t)))
        // Other links are untouched.
        links.link(task(t), ItemRef(ItemType.HABIT, db.habitDao().insert(HabitEntity(name = "Walk"))))
        assertEquals(listOf(b), plansOf(task(t)))

        homes.ensure()
        val rest = homes.defaults().rest
        db.planDao().setCompleted(listOf(rest), true)
        homes.ensure()
        assertFalse(db.planDao().get(rest)!!.completed)
    }

    @Test
    fun deletingAPlanMovesItsTasksUpAndADefaultPlanIsKept() = runBlocking {
        val c = (context as XCommandCenterApp).container
        val parent = c.planRepository.save(PlanEntity(title = "Learn joy"))
        val child = c.planRepository.save(PlanEntity(title = "Become a writer", parentId = parent))
        val top = c.planRepository.save(PlanEntity(title = "Travel plans"))
        val t1 = c.taskRepository.save(TaskEntity(title = "Python book"), emptyList(), emptyList())
        val t2 = c.taskRepository.save(TaskEntity(title = "Long drive"), emptyList(), emptyList())
        c.linkRepository.link(ItemRef(ItemType.TASK, t1), plan(child))
        c.linkRepository.link(ItemRef(ItemType.TASK, t2), plan(top))

        assertTrue(c.planRepository.delete(child))
        assertEquals(parent, c.planHomes.planOf(ItemRef(ItemType.TASK, t1)))
        assertTrue(c.planRepository.delete(top))
        val defaults = c.planHomes.defaults()
        assertEquals(defaults.rest, c.planHomes.planOf(ItemRef(ItemType.TASK, t2)))

        assertFalse(c.planRepository.delete(defaults.rest))
        assertNotNull(c.planRepository.get(defaults.rest))
        assertEquals(-1, c.planRepository.complete(defaults.recurring))
        assertFalse(c.planRepository.get(defaults.recurring)!!.completed)
    }
}
