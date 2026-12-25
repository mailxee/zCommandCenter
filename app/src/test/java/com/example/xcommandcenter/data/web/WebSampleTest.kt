package com.example.xcommandcenter.data.web

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.xcommandcenter.XCommandCenterApp
import com.example.xcommandcenter.data.entity.IdeaEntity
import com.example.xcommandcenter.data.entity.PlanEntity
import com.example.xcommandcenter.data.entity.TaskEntity
import com.example.xcommandcenter.domain.AppMode
import com.example.xcommandcenter.domain.IdeaKind
import com.example.xcommandcenter.domain.ItemRef
import com.example.xcommandcenter.domain.ItemType
import kotlinx.coroutines.runBlocking
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

/**
 * Writes a sample copy for trying the web app (§2.94) when ME_WEB_SAMPLE names a folder:
 * its web.json and the copy zip. Skipped otherwise.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class WebSampleTest {
    @Test
    fun writeSample() = runBlocking {
        val out = System.getenv("ME_WEB_SAMPLE")
        assumeTrue(out != null)
        val context = ApplicationProvider.getApplicationContext<Context>()
        val c = (context as XCommandCenterApp).container
        suspend fun idea(title: String, kind: IdeaKind = IdeaKind.IDEA, parent: Long? = null, body: String = "") =
            c.ideaRepository.save(IdeaEntity(title = title, kind = kind, parentId = parent, body = body))
        val vision = idea("Live a healthy, curious life", IdeaKind.VISION, body = "Health first, then learning, then craft.")
        val health = idea("Health is the base for everything", IdeaKind.BELIEF, vision)
        val move = idea("Move every day", IdeaKind.PRINCIPLE, health, "Small and daily beats big and rare.")
        idea("Walk after meals", parent = move)
        idea("Stretch in the morning", parent = move)
        val sleep = idea("Sleep well", IdeaKind.PRINCIPLE, health)
        idea("No screens after ten", parent = sleep)
        val learn = idea("Keep learning", IdeaKind.BELIEF, vision, "Read widely; write what you learn.")
        val q = idea("What should I study next?", IdeaKind.QUESTION, learn)
        idea("Electronics", parent = q)
        idea("History of science", parent = q)
        idea("Write a note for every book", parent = learn)
        val plan = c.planRepository.save(PlanEntity(title = "Get fit by summer"))
        val sub = c.planRepository.save(PlanEntity(title = "Running", parentId = plan))
        val t1 = c.taskRepository.save(TaskEntity(title = "Buy running shoes"), emptyList(), emptyList())
        val t2 = c.taskRepository.save(TaskEntity(title = "Find a 5 km route"), emptyList(), emptyList())
        c.linkRepository.link(ItemRef(ItemType.TASK, t1), ItemRef(ItemType.PLAN, sub))
        c.linkRepository.link(ItemRef(ItemType.TASK, t2), ItemRef(ItemType.PLAN, sub))
        c.linkRepository.link(ItemRef(ItemType.PLAN, plan), ItemRef(ItemType.IDEA, move))
        c.modeRepository.setMode(AppMode.THINK)
        val dir = File(out!!).apply { mkdirs() }
        File(dir, "web.json").writeText(WebSnapshot.encode(c.webCopy.snapshot()))
        File(dir, "copy.zip").outputStream().use { c.webCopy.write(it) }
        // The website's two copies (§2.101): the health branch public, the rest Me.
        c.levelRepository.set(ItemRef(ItemType.IDEA, vision), com.example.xcommandcenter.domain.Visibility.PUBLIC)
        c.levelRepository.set(ItemRef(ItemType.IDEA, learn), com.example.xcommandcenter.domain.Visibility.ME)
        for (level in listOf(com.example.xcommandcenter.domain.Visibility.ME, com.example.xcommandcenter.domain.Visibility.PUBLIC)) {
            File(dir, "site-${level.name.lowercase()}").mkdirs()
            File(dir, "site-${level.name.lowercase()}/web.json").outputStream().use { c.webCopy.writeSite(level, it) }
        }
    }
}
