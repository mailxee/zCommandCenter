package com.example.xcommandcenter.ui.revise

import android.content.Context
import android.os.Looper
import androidx.lifecycle.SavedStateHandle
import androidx.test.core.app.ApplicationProvider
import com.example.xcommandcenter.XCommandCenterApp
import com.example.xcommandcenter.data.entity.IdeaEntity
import com.example.xcommandcenter.data.entity.PersonEntity
import com.example.xcommandcenter.domain.ItemRef
import com.example.xcommandcenter.domain.ItemType
import com.example.xcommandcenter.domain.Spaced
import com.example.xcommandcenter.ui.navigation.Routes
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** Moving about a set while reading it, side trips and back, and a review (§2.86). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class RevisionViewModelTest {
    private val c = (ApplicationProvider.getApplicationContext<Context>() as XCommandCenterApp).container
    private fun idea(title: String, parent: Long? = null, order: Int = 0) = runBlocking { c.ideaRepository.save(IdeaEntity(title = title, parentId = parent, sortOrder = order)) }
    private fun key(id: Long) = "IDEA:$id"

    private fun settle(until: () -> Boolean) {
        repeat(300) {
            if (!until()) {
                shadowOf(Looper.getMainLooper()).idle()
                Thread.sleep(10)
            }
        }
        assertTrue(until())
    }

    private fun model(setId: Long, mode: String) =
        RevisionViewModel(SavedStateHandle(mapOf(Routes.ARG_SET to setId, Routes.ARG_MODE to mode)), c.revisionRepository, c.linkRepository, c.itemCardSource, c.ideaRepository)
            .also { vm -> settle { !vm.loading } }

    @Test
    fun theStarIsForTheIdeaShownOrInBookTheSetsIdea() {
        val root = idea("Root")
        val a = idea("A", root, 0)
        val setId = runBlocking { c.revisionRepository.addSet(ItemRef(ItemType.IDEA, root)) }
        val vm = model(setId, "READ")
        val job = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.Unconfined).launch { vm.starred.collect {} }
        vm.down()
        assertEquals(a, vm.starTarget)
        vm.toggleStar(a)
        settle { runBlocking { c.ideaRepository.get(a)!!.starredAt != null } && a in vm.starred.value }
        vm.toggleStar(a)
        settle { runBlocking { c.ideaRepository.get(a)!!.starredAt == null } }
        vm.changeMode(RevisionViewModel.Mode.BOOK)
        assertEquals(root, vm.starTarget)
        job.cancel()
    }

    @Test
    fun readingGoesUpDownAndAcross() {
        val root = idea("Root")
        val a = idea("A", root, 0)
        val a1 = idea("A1", a, 0)
        val b = idea("B", root, 1)
        runBlocking { c.ideaRepository.reorder(listOf(a, b)) } // new ideas go first; A then B
        val setId = runBlocking { c.revisionRepository.addSet(ItemRef(ItemType.IDEA, root)) }
        val vm = model(setId, "READ")
        assertEquals(key(root), vm.key)
        assertFalse(vm.canUp())
        vm.down()
        assertEquals(key(a), vm.key)
        vm.next()
        assertEquals(key(b), vm.key)
        assertFalse(vm.canNext())
        vm.prev()
        vm.down()
        assertEquals(key(a1), vm.key)
        vm.up()
        assertEquals(key(a), vm.key)
        // Next in reading order goes down first, then across.
        vm.forward()
        assertEquals(key(a1), vm.key)
        vm.forward()
        assertEquals(key(b), vm.key)
        assertFalse(vm.canForward())
    }

    @Test
    fun aLinkedIdeaInTheSetJumpsThereWithAWayBackAndAPersonOpensOver() {
        val root = idea("Root")
        val a = idea("A", root, 0)
        val b = idea("B", root, 1)
        runBlocking { c.ideaRepository.reorder(listOf(a, b)) }
        val person = runBlocking { c.personRepository.save(PersonEntity(name = "Ada"), com.example.xcommandcenter.data.repository.PersonLists()) }
        runBlocking {
            c.linkRepository.link(ItemRef(ItemType.IDEA, a), ItemRef(ItemType.IDEA, b))
            c.linkRepository.link(ItemRef(ItemType.IDEA, a), ItemRef(ItemType.PERSON, person))
        }
        val setId = runBlocking { c.revisionRepository.addSet(ItemRef(ItemType.IDEA, root)) }
        val vm = model(setId, "READ")
        vm.down()
        val job = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.Default).launch { vm.linked.collect {} }
        settle { vm.linked.value.size == 2 }
        val toB = vm.linked.value.first { it.entry.type == ItemType.IDEA }.entry
        vm.open(toB)
        assertEquals(key(b), vm.key)
        assertEquals(1, vm.back.size)
        vm.goBack()
        assertEquals(key(a), vm.key)
        assertTrue(vm.back.isEmpty())

        settle { vm.linked.value.size == 2 }
        vm.open(vm.linked.value.first { it.entry.type == ItemType.PERSON }.entry)
        settle { vm.trail.isNotEmpty() }
        assertEquals("Ada", vm.trail.last().entry.title)
        assertEquals(key(a), vm.key)
        vm.closeTrip()
        assertTrue(vm.trail.isEmpty())
        job.cancel()
    }

    @Test
    fun recallRatesEachAndBringsAForgottenOneBackAtTheEnd() {
        val root = idea("Root")
        idea("A", root, 0)
        val setId = runBlocking { c.revisionRepository.addSet(ItemRef(ItemType.IDEA, root)) }
        val vm = model(setId, "RECALL")
        settle { vm.queue.size == 2 }
        assertFalse(vm.revealed)
        vm.reveal()
        vm.rate(Spaced.Rating.AGAIN)
        settle { vm.position == 1 }
        assertEquals(3, vm.queue.size)
        assertFalse(vm.revealed)
        vm.rate(Spaced.Rating.GOOD)
        settle { vm.position == 2 }
        vm.rate(Spaced.Rating.GOOD)
        settle { vm.position == 3 }
        assertEquals(Spaced.Rating.GOOD, vm.ratings[ItemRef(ItemType.IDEA, root)])
    }
}
