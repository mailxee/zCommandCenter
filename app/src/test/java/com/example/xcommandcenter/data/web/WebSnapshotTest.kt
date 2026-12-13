package com.example.xcommandcenter.data.web

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.test.core.app.ApplicationProvider
import com.example.xcommandcenter.XCommandCenterApp
import com.example.xcommandcenter.data.entity.IdeaEntity
import com.example.xcommandcenter.data.prefs.settingsStore
import com.example.xcommandcenter.domain.AppMode
import com.example.xcommandcenter.domain.GraphLayout
import com.example.xcommandcenter.domain.IdeaKind
import com.example.xcommandcenter.domain.ItemRef
import com.example.xcommandcenter.domain.ItemType
import com.example.xcommandcenter.domain.LineStyle
import com.example.xcommandcenter.domain.MapStyle
import com.example.xcommandcenter.domain.MapViews
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.zip.ZipInputStream

/** The web app builds the same map from the snapshot as the phone from its database and settings (§2.94). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class WebSnapshotTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val c = (context as XCommandCenterApp).container

    @Before
    fun clear() = runBlocking<Unit> { context.settingsStore.edit { it.clear() } }

    @Test
    fun theSnapshotGivesThePhonesGraphAndMapSettings() = runBlocking {
        val vision = c.ideaRepository.save(IdeaEntity(title = "Live well", kind = IdeaKind.VISION, body = "Why it matters"))
        val idea = c.ideaRepository.save(IdeaEntity(title = "Walk daily", parentId = vision))
        val v = ItemRef(ItemType.IDEA, vision)
        val i = ItemRef(ItemType.IDEA, idea)
        c.linkRepository.addLabel("supports", "supported by")
        val label = c.linkRepository.labels.first().first { it.forward == "supports" }
        c.linkRepository.link(i, v, label.id)
        c.mapPrefsRepository.setMapStyle(AppMode.THINK, v, MapStyle.TREE)
        c.mapPrefsRepository.setStyle("plain", LineStyle.DOTTED)
        c.mapPrefsRepository.setTypeShown(ItemType.QUOTE, false)
        c.mapPrefsRepository.move("THINK:", MapStyle.MIND_MAP, i, GraphLayout.Point(2f, 3f))
        c.mapPrefsRepository.updateView("THINK:") { MapViews.View(folded = setOf(v)) }
        c.modeRepository.setMode(AppMode.THINK)

        val back = WebSnapshot.decode(WebSnapshot.encode(c.webCopy.snapshot()))
        val graph = WebSnapshot.graph(back)
        val phone = c.linkRepository.observeGraph().first()
        assertEquals(phone.entries, graph.entries)
        assertEquals(phone.stored, graph.stored)
        assertEquals(phone.links, graph.links)
        assertEquals(phone.labels, graph.labels)
        assertEquals(phone.ideas, graph.ideas)
        assertEquals(phone.thinkAnalysis, graph.thinkAnalysis)
        assertEquals(phone.analysis, graph.analysis)
        assertEquals(c.linkRepository.details.first(), back.details)
        assertEquals(c.linkRepository.explanations.first(), back.explanations)

        val prefs = WebSnapshot.prefs(back)
        val m = c.mapPrefsRepository
        assertEquals(AppMode.THINK, prefs.mode)
        assertEquals(c.modeRepository.tabModes.first(), prefs.tabModes)
        assertEquals(m.filter.first(), prefs.filter)
        assertEquals(m.styles.first(), prefs.styles)
        assertEquals(m.positions.first(), prefs.positions)
        assertEquals(m.views.first(), prefs.views)
        assertEquals(m.detailed.first(), prefs.detailed)
        assertTrue(prefs.filter.hiddenTypes.isNotEmpty())
    }

    /** What ShareProvider's /copy streams (Robolectric's resolver doesn't reach a provider's openFile). */
    @Test
    fun theCopyIsABackupWithTheSnapshot() {
        runBlocking { c.ideaRepository.save(IdeaEntity(title = "In the copy")) }
        val bytes = java.io.ByteArrayOutputStream().also { runBlocking { c.webCopy.write(it) } }.toByteArray()
        val names = mutableListOf<String>()
        var web = ""
        ZipInputStream(bytes.inputStream()).use { zip ->
            while (true) {
                val e = zip.nextEntry ?: break
                names += e.name
                val b = zip.readBytes()
                if (e.name == WebSnapshot.ENTRY) web = b.decodeToString()
            }
        }
        assertEquals(listOf("manifest.json", "database.sqlite", "settings.json", WebSnapshot.ENTRY), names)
        assertTrue(WebSnapshot.decode(web).index.any { it.title == "In the copy" })
        // A complete backup restores as before, the snapshot ignored.
        runBlocking { c.completeBackup.restore(bytes.inputStream()) }
    }
}
