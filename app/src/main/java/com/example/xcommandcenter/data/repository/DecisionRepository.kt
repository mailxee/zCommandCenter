package com.example.xcommandcenter.data.repository

import com.example.xcommandcenter.data.bin.RecycleBin
import com.example.xcommandcenter.data.bin.keeping
import com.example.xcommandcenter.data.dao.DecisionDao
import com.example.xcommandcenter.data.entity.DecisionCriterionEntity
import com.example.xcommandcenter.data.entity.DecisionEntity
import com.example.xcommandcenter.data.entity.DecisionNoteEntity
import com.example.xcommandcenter.data.entity.DecisionOptionEntity
import com.example.xcommandcenter.data.entity.DecisionScoreEntity
import com.example.xcommandcenter.domain.DecisionStatus
import com.example.xcommandcenter.domain.ItemRef
import com.example.xcommandcenter.domain.ItemType
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

/** A decision's options, criteria and scores, in order; scores by (option, criterion) position. */
data class DecisionParts(
    val options: List<DecisionOptionEntity> = emptyList(),
    val criteria: List<DecisionCriterionEntity> = emptyList(),
    val scores: Map<Pair<Int, Int>, Int> = emptyMap(),
)

class DecisionRepository(private val dao: DecisionDao, private val reminders: ReminderRepository, private val bin: RecycleBin? = null) {
    fun observeAll(): Flow<List<DecisionEntity>> = dao.observeAll()

    suspend fun get(id: Long): DecisionEntity? = dao.get(id)

    fun observe(id: Long): Flow<DecisionEntity?> = dao.observe(id)

    fun observeRevisitsOf(id: Long): Flow<List<DecisionEntity>> = dao.observeRevisitsOf(id)

    suspend fun parts(id: Long): DecisionParts = DecisionParts(
        dao.options(id),
        dao.criteria(id),
        dao.scores(id).associate { (it.option to it.criterion) to it.score },
    )

    /** Every decision's option titles by decision id, for the cards and the search. */
    fun observeOptionTitles(): Flow<Map<Long, List<String>>> =
        dao.observeAllOptions().map { all -> all.groupBy({ it.decisionId }, { it.title }) }

    fun observeNotes(id: Long): Flow<List<DecisionNoteEntity>> = dao.observeNotes(id)

    /**
     * Saves the decision with [parts] as its whole options, criteria and scores. When it is newly
     * decided, the decision it revisits is superseded.
     */
    suspend fun save(decision: DecisionEntity, parts: DecisionParts): Long {
        val before = if (decision.id == 0L) null else dao.get(decision.id)
        val id = if (before == null) {
            dao.insert(decision.copy(id = 0, sortOrder = dao.newSortOrder()))
        } else {
            decision.id.also { dao.update(decision.copy(sortOrder = before.sortOrder)) }
        }
        dao.replaceParts(
            id, parts.options, parts.criteria,
            parts.scores.map { (at, score) -> DecisionScoreEntity(id, at.first, at.second, score) },
        )
        if (decision.status == DecisionStatus.DECIDED && before?.status != DecisionStatus.DECIDED) decision.revisits?.let { dao.supersede(it) }
        return id
    }

    /** A new open decision that reconsiders [id], starting from its question, context, options and criteria. */
    suspend fun revisit(id: Long): Long {
        val old = dao.get(id) ?: return 0
        val parts = parts(id)
        val new = DecisionEntity(
            question = old.question,
            context = old.context,
            reversible = old.reversible,
            revisits = id,
            priority = old.priority,
        )
        return save(new, parts)
    }

    suspend fun addNote(id: Long, text: String, at: Long = System.currentTimeMillis()) {
        if (text.isNotBlank()) dao.insertNote(DecisionNoteEntity(decisionId = id, at = at, text = text.trim()))
    }

    suspend fun deleteNote(noteId: Long) = dao.deleteNote(noteId)

    suspend fun reorder(ids: List<Long>) = dao.reorder(ids)

    suspend fun delete(id: Long) {
        bin.keeping(ItemRef(ItemType.DECISION, id)) { dao.delete(id) }
        reminders.removeOrphans()
    }
}
