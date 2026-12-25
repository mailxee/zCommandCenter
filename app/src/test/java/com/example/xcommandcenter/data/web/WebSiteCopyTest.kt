package com.example.xcommandcenter.data.web

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.xcommandcenter.XCommandCenterApp
import com.example.xcommandcenter.data.entity.IdeaEntity
import com.example.xcommandcenter.data.entity.PersonEntity
import com.example.xcommandcenter.data.entity.TaskEntity
import com.example.xcommandcenter.domain.IdeaKind
import com.example.xcommandcenter.domain.ItemRef
import com.example.xcommandcenter.domain.ItemType
import com.example.xcommandcenter.domain.Visibility
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The website's two copies hold only what their viewers may see (§2.101). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class WebSiteCopyTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val c = (context as XCommandCenterApp).container

    private fun refs(d: WebSnapshot.Data) = d.index.map { it.ref }.toSet()

    @Test
    fun eachCopyHoldsOnlyItsLevelAndLinksBetweenShownItems() = runBlocking {
        val vision = c.ideaRepository.save(IdeaEntity(title = "Live well", kind = IdeaKind.VISION))
        val shown = c.ideaRepository.save(IdeaEntity(title = "Walk daily", parentId = vision))
        val secret = c.ideaRepository.save(IdeaEntity(title = "Private plan", parentId = vision))
        val person = c.personRepository.save(PersonEntity(name = "Marcus Aurelius"), com.example.xcommandcenter.data.repository.PersonLists())
        val task = c.taskRepository.save(TaskEntity(title = "Buy shoes"), emptyList(), emptyList())
        val v = ItemRef(ItemType.IDEA, vision)
        val s = ItemRef(ItemType.IDEA, shown)
        val x = ItemRef(ItemType.IDEA, secret)
        val p = ItemRef(ItemType.PERSON, person)
        val t = ItemRef(ItemType.TASK, task)
        c.linkRepository.link(s, p)
        c.linkRepository.link(x, p)
        c.linkRepository.link(t, s)
        c.levelRepository.set(v, Visibility.PUBLIC)
        c.levelRepository.set(x, Visibility.PHONE)

        val me = c.webCopy.forSite(Visibility.ME)
        assertEquals("ME", me.level)
        assertTrue(refs(me).containsAll(listOf(v, s, p, t)))
        assertFalse(x in refs(me))
        assertFalse(me.links.any { it.aId == secret && it.aType == ItemType.IDEA || it.bId == secret && it.bType == ItemType.IDEA })

        val public = c.webCopy.forSite(Visibility.PUBLIC)
        assertTrue(refs(public).containsAll(listOf(v, s, p)))
        assertFalse(x in refs(public))
        assertFalse(t in refs(public))
        assertTrue(public.index.none { it.type == ItemType.TASK })
        // Among these items, only the shown idea's link to the person is in the public copy.
        val ours = setOf(v, s, x, p, t)
        assertEquals(1, public.links.count { ItemRef(it.aType, it.aId) in ours && ItemRef(it.bType, it.bId) in ours })
        assertTrue(public.ideas.none { it.id == secret })

        // The copy survives being sent.
        val back = WebSnapshot.decode(WebSnapshot.encode(public))
        assertEquals("PUBLIC", back.level)
        assertEquals(refs(public), refs(back))
    }

    @Test
    fun movingOrDeletingAParentNeverMakesAnIdeaWider() = runBlocking {
        val open = c.ideaRepository.save(IdeaEntity(title = "Open"))
        val closed = c.ideaRepository.save(IdeaEntity(title = "Closed"))
        val under = c.ideaRepository.save(IdeaEntity(title = "Under closed", parentId = closed))
        val alsoUnder = c.ideaRepository.save(IdeaEntity(title = "Also under closed", parentId = closed))
        c.levelRepository.set(ItemRef(ItemType.IDEA, open), Visibility.PUBLIC)
        c.levelRepository.set(ItemRef(ItemType.IDEA, closed), Visibility.PHONE)

        c.ideaRepository.moveUnder(under, open)
        assertEquals(Visibility.PHONE, c.levelRepository.levels.first()[ItemRef(ItemType.IDEA, under)])

        c.ideaRepository.delete(closed)
        assertEquals(Visibility.PHONE, c.levelRepository.levels.first()[ItemRef(ItemType.IDEA, alsoUnder)])
    }
}
