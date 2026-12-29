package com.example.xcommandcenter.data.repository

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.xcommandcenter.XCommandCenterApp
import com.example.xcommandcenter.data.entity.DecisionCriterionEntity
import com.example.xcommandcenter.data.entity.DecisionEntity
import com.example.xcommandcenter.data.entity.DecisionOptionEntity
import com.example.xcommandcenter.domain.DecisionMatrix
import com.example.xcommandcenter.domain.DecisionStatus
import com.example.xcommandcenter.domain.ItemRef
import com.example.xcommandcenter.domain.ItemType
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Decisions (§2.105): their parts, revisiting, the bin, and the search index. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class DecisionRepositoryTest {
    private val c = (ApplicationProvider.getApplicationContext<Context>() as XCommandCenterApp).container
    private val repo = c.decisionRepository

    private fun parts() = DecisionParts(
        options = listOf(
            DecisionOptionEntity(decisionId = 0, position = 0, title = "Stay", pros = "Friends"),
            DecisionOptionEntity(decisionId = 0, position = 0, title = "Move", cons = "Cost"),
        ),
        criteria = listOf(DecisionCriterionEntity(decisionId = 0, position = 0, title = "Family", weight = 5)),
        scores = mapOf((0 to 0) to 2, (1 to 0) to 5),
    )

    @Test
    fun aDecisionKeepsItsPartsAndIsFoundLikeAnyItem() = runBlocking {
        val id = repo.save(DecisionEntity(question = "Move city?", context = "A job offer"), parts())
        val stored = repo.parts(id)
        assertEquals(listOf("Stay", "Move"), stored.options.map { it.title })
        assertEquals(listOf(0, 1), stored.options.map { it.position })
        assertEquals(5, stored.criteria.single().weight)
        assertEquals(mapOf((0 to 0) to 2, (1 to 0) to 5), stored.scores)
        assertEquals(listOf("Stay", "Move"), repo.observeOptionTitles().first()[id])
        val entry = c.linkRepository.search(ItemType.DECISION, "Move city").first().single()
        assertEquals("Move city?", entry.title)
        assertEquals("Open", entry.subtitle)
    }

    @Test
    fun revisitingStartsFromTheOldOneAndDecidingItSupersedesIt() = runBlocking {
        val old = repo.save(DecisionEntity(question = "Which phone?", status = DecisionStatus.DECIDED, chosen = 0, decidedAt = 1), parts())
        val new = repo.revisit(old)
        val revisit = repo.get(new)!!
        assertEquals(DecisionStatus.OPEN, revisit.status)
        assertEquals(old, revisit.revisits)
        assertEquals("Which phone?", revisit.question)
        assertEquals(listOf("Stay", "Move"), repo.parts(new).options.map { it.title })
        assertEquals(listOf(new), repo.observeRevisitsOf(old).first().map { it.id })
        // Only once the new one is decided does the old one give way.
        assertEquals(DecisionStatus.DECIDED, repo.get(old)!!.status)
        repo.save(revisit.copy(status = DecisionStatus.DECIDED, chosen = 1), repo.parts(new))
        assertEquals(DecisionStatus.SUPERSEDED, repo.get(old)!!.status)
    }

    @Test
    fun aDeletedDecisionComesBackFromTheBinWithItsParts() = runBlocking {
        val id = repo.save(DecisionEntity(question = "Bin me"), parts())
        repo.addNote(id, "A later thought")
        val idea = c.ideaRepository.save(com.example.xcommandcenter.data.entity.IdeaEntity(title = "Family first", createdAt = 0))
        c.linkRepository.link(ItemRef(ItemType.DECISION, id), ItemRef(ItemType.IDEA, idea))
        repo.delete(id)
        assertNull(repo.get(id))
        val entry = c.recycleBin.entries.first().first { it.type == ItemType.DECISION }
        assertEquals("Bin me", entry.title)
        c.recycleBin.restore(entry.id)
        assertEquals("Bin me", repo.get(id)!!.question)
        assertEquals(2, repo.parts(id).options.size)
        assertEquals(mapOf((0 to 0) to 2, (1 to 0) to 5), repo.parts(id).scores)
        assertEquals(listOf("A later thought"), repo.observeNotes(id).first().map { it.text })
        assertTrue(c.linkRepository.observeLinked(ItemRef(ItemType.DECISION, id)).first().any { it.type == ItemType.IDEA && it.id == idea })
    }

    @Test
    fun theMatrixTotalsWeightedScores() {
        // Family ×5 and cost ×1: Move scores 5 and 1, Stay 2 and 5.
        val totals = DecisionMatrix.totals(3, listOf(5, 1), mapOf((0 to 0) to 2, (0 to 1) to 5, (1 to 0) to 5, (1 to 1) to 1))
        assertEquals(15.0 / 30, totals[0]!!, 1e-9)
        assertEquals(26.0 / 30, totals[1]!!, 1e-9)
        assertNull(totals[2])
        assertEquals(1, DecisionMatrix.best(totals))
        assertNull(DecisionMatrix.best(listOf(0.5, 0.5)))
    }
}
