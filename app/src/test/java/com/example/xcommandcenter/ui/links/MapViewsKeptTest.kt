package com.example.xcommandcenter.ui.links

import android.content.Context
import android.os.Looper
import androidx.lifecycle.SavedStateHandle
import androidx.test.core.app.ApplicationProvider
import com.example.xcommandcenter.XCommandCenterApp
import com.example.xcommandcenter.data.entity.IdeaEntity
import com.example.xcommandcenter.data.entity.IdeaListItemEntity
import com.example.xcommandcenter.domain.AppMode
import com.example.xcommandcenter.domain.GraphLayout
import com.example.xcommandcenter.domain.ItemRef
import com.example.xcommandcenter.domain.ItemType
import com.example.xcommandcenter.ui.navigation.Routes
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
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

/** A map opens with its side branches folded, then as it was left; its detailed view keeps its own (§2.87). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class MapViewsKeptTest {
    private val c = (ApplicationProvider.getApplicationContext<Context>() as XCommandCenterApp).container
    private fun i(id: Long) = ItemRef(ItemType.IDEA, id)

    /** A map of [root], and its state once [until] holds. */
    private class Open(val vm: MapViewModel, val job: kotlinx.coroutines.Job) {
        @Volatile var s: MapState? = null
    }

    private fun open(root: ItemRef): Open {
        val vm = MapViewModel(SavedStateHandle(mapOf(Routes.ARG_ROOT to Routes.encodeRef(root))), c.linkRepository, c.mapPrefsRepository)
        lateinit var o: Open
        val job = CoroutineScope(Dispatchers.Default).launch { vm.state.collect { o.s = it } }
        o = Open(vm, job)
        return o
    }

    private fun Open.until(check: (MapState) -> Boolean): MapState {
        repeat(1500) {
            if (s?.let(check) != true) {
                shadowOf(Looper.getMainLooper()).idle()
                Thread.sleep(10)
            }
        }
        assertTrue(s?.let(check) == true)
        return s!!
    }

    @Test
    fun foldsAreKeptPerViewAndTheDetailedViewHasItsOwn() {
        val (top, mid, side, under, kid) = runBlocking {
            c.modeRepository.setMode(AppMode.THINK)
            val top = c.ideaRepository.save(IdeaEntity(title = "Top"))
            val mid = c.ideaRepository.save(
                IdeaEntity(title = "Middle", parentId = top, sortOrder = 0),
                listOf("first point", "second point").mapIndexed { n, t -> IdeaListItemEntity(ideaId = 0, position = n, text = t) },
            )
            val side = c.ideaRepository.save(IdeaEntity(title = "Side", parentId = top, sortOrder = 1))
            val under = c.ideaRepository.save(IdeaEntity(title = "Under side", parentId = side))
            val kid = c.ideaRepository.save(IdeaEntity(title = "Kid", parentId = mid))
            listOf(top, mid, side, under, kid)
        }

        // First time: the middle's own branch open, the side branch above it folded.
        var o = open(i(mid))
        var s = o.until { it.folded == setOf(i(side)) }
        assertTrue(i(kid) in s.byRef && i(side) in s.byRef && i(under) !in s.byRef)
        o.vm.toggleFold(i(side)) // open the side branch
        o.until { it.folded.isEmpty() && i(under) in it.byRef }
        o.job.cancel()

        // Opened again: as it was left.
        o = open(i(mid))
        o.until { it.firstFolds == null && it.folded.isEmpty() }

        // The detailed view: starts from what the normal view folds, shows lists, and keeps its own.
        o.vm.setDetailed(true)
        s = o.until { it.detailed && it.details[i(mid)]?.list?.size == 2 }
        assertTrue(s.folded.isEmpty())
        o.vm.toggleFold(i(side))
        o.vm.toggleList(i(mid))
        o.vm.moveNode(i(kid), GraphLayout.Point(30f, 0f))
        s = o.until { it.folded == setOf(i(side)) && i(mid) in it.listHidden && it.moved }

        // Back to the normal view: nothing folded, nothing moved there.
        o.vm.setDetailed(false)
        s = o.until { !it.detailed && it.folded.isEmpty() }
        assertFalse(s.moved)
        o.job.cancel()

        // Reopened, the map comes back in the view it was left in: here the normal one.
        o = open(i(mid))
        o.until { !it.detailed && it.folded.isEmpty() }
        o.vm.setDetailed(true)
        o.until { it.detailed && it.folded == setOf(i(side)) && i(mid) in it.listHidden }
        o.vm.setDetailed(false)
        o.until { !it.detailed }
        o.job.cancel()
    }
}
