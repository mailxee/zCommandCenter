package com.example.xcommandcenter.ui.task

import android.content.Context
import android.os.Looper
import androidx.lifecycle.SavedStateHandle
import androidx.test.core.app.ApplicationProvider
import com.example.xcommandcenter.XCommandCenterApp
import com.example.xcommandcenter.data.entity.PlanEntity
import com.example.xcommandcenter.domain.ItemRef
import com.example.xcommandcenter.domain.ItemType
import com.example.xcommandcenter.ui.navigation.Routes
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** A task added from a plan is linked to it once saved. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class TaskFromPlanTest {
    private val c = (ApplicationProvider.getApplicationContext<Context>() as XCommandCenterApp).container

    private fun settle(until: () -> Boolean) {
        repeat(300) {
            if (!until()) {
                shadowOf(Looper.getMainLooper()).idle()
                Thread.sleep(10)
            }
        }
        assertTrue(until())
    }

    @Test
    fun theRouteCarriesTheItemToLinkTo() {
        assertEquals("item/TASK/0?link=PLAN:4", Routes.newItem(ItemType.TASK, link = ItemRef(ItemType.PLAN, 4)))
        assertEquals("item/PLAN/0?parent=3", Routes.newItem(ItemType.PLAN, 3))
        assertEquals("item/PLAN/0?parent=3&link=IDEA:2", Routes.newItem(ItemType.PLAN, 3, ItemRef(ItemType.IDEA, 2)))
        assertEquals("item/NOTE/0", Routes.newItem(ItemType.NOTE))
    }

    @Test
    fun aNewTaskFromAPlanIsLinkedToIt() = runBlocking {
        val plan = ItemRef(ItemType.PLAN, c.planRepository.save(PlanEntity(title = "Move house")))
        val vm = TaskDetailViewModel(
            SavedStateHandle(mapOf(Routes.ARG_ID to 0L, Routes.ARG_LINK to Routes.encodeRef(plan))),
            c.taskRepository, c.linkRepository, c.tagRepository, c.itemCardSource, c.reminderRepository,
        )
        vm.update { it.copy(title = "Book the van") }
        vm.save(close = false)
        settle { vm.itemId.value != 0L }
        val task = ItemRef(ItemType.TASK, vm.itemId.value)
        settle { runBlocking { c.linkRepository.observeLinked(task).first().any { it.type == ItemType.PLAN && it.id == plan.id } } }
    }
}
