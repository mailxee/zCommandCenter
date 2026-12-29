package com.example.xcommandcenter.data.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import com.example.xcommandcenter.data.entity.DecisionCriterionEntity
import com.example.xcommandcenter.data.entity.DecisionEntity
import com.example.xcommandcenter.data.entity.DecisionNoteEntity
import com.example.xcommandcenter.data.entity.DecisionOptionEntity
import com.example.xcommandcenter.data.entity.DecisionScoreEntity
import com.example.xcommandcenter.domain.ItemType
import kotlinx.coroutines.flow.Flow

@Dao
interface DecisionDao : ItemCleanup {
    @Query("SELECT * FROM decisions ORDER BY sortOrder, createdAt DESC")
    fun observeAll(): Flow<List<DecisionEntity>>

    @Query("SELECT * FROM decisions WHERE id = :id")
    suspend fun get(id: Long): DecisionEntity?

    @Query("SELECT * FROM decisions WHERE id = :id")
    fun observe(id: Long): Flow<DecisionEntity?>

    /** The decisions that revisit [id]. */
    @Query("SELECT * FROM decisions WHERE revisits = :id ORDER BY createdAt")
    fun observeRevisitsOf(id: Long): Flow<List<DecisionEntity>>

    @Query("SELECT COALESCE(MIN(sortOrder) - 1, 0) FROM decisions")
    suspend fun newSortOrder(): Int

    @Query("UPDATE decisions SET sortOrder = :sortOrder WHERE id = :id")
    suspend fun setSortOrder(id: Long, sortOrder: Int)

    @Transaction
    suspend fun reorder(ids: List<Long>) {
        ids.forEachIndexed { index, id -> setSortOrder(id, index) }
    }

    @Insert
    suspend fun insert(decision: DecisionEntity): Long

    @Update
    suspend fun update(decision: DecisionEntity)

    @Query("UPDATE decisions SET status = 'SUPERSEDED' WHERE id = :id AND status IN ('DECIDED', 'REVIEWED')")
    suspend fun supersede(id: Long)

    @Query("DELETE FROM decisions WHERE id = :id")
    suspend fun deleteRow(id: Long)

    @Query("SELECT * FROM decision_options WHERE decisionId = :id ORDER BY position")
    suspend fun options(id: Long): List<DecisionOptionEntity>

    @Query("SELECT * FROM decision_criteria WHERE decisionId = :id ORDER BY position")
    suspend fun criteria(id: Long): List<DecisionCriterionEntity>

    @Query("SELECT * FROM decision_scores WHERE decisionId = :id")
    suspend fun scores(id: Long): List<DecisionScoreEntity>

    @Query("SELECT * FROM decision_notes WHERE decisionId = :id ORDER BY at")
    fun observeNotes(id: Long): Flow<List<DecisionNoteEntity>>

    /** Every decision's options, for the cards and the search. */
    @Query("SELECT * FROM decision_options ORDER BY decisionId, position")
    fun observeAllOptions(): Flow<List<DecisionOptionEntity>>

    @Insert
    suspend fun insertOptions(rows: List<DecisionOptionEntity>)

    @Insert
    suspend fun insertCriteria(rows: List<DecisionCriterionEntity>)

    @Insert
    suspend fun insertScores(rows: List<DecisionScoreEntity>)

    @Insert
    suspend fun insertNote(note: DecisionNoteEntity): Long

    @Query("DELETE FROM decision_notes WHERE id = :id")
    suspend fun deleteNote(id: Long)

    @Query("DELETE FROM decision_options WHERE decisionId = :id")
    suspend fun deleteOptions(id: Long)

    @Query("DELETE FROM decision_criteria WHERE decisionId = :id")
    suspend fun deleteCriteria(id: Long)

    @Query("DELETE FROM decision_scores WHERE decisionId = :id")
    suspend fun deleteScores(id: Long)

    /** Makes these the decision's whole options, criteria and scores (by position). */
    @Transaction
    suspend fun replaceParts(id: Long, options: List<DecisionOptionEntity>, criteria: List<DecisionCriterionEntity>, scores: List<DecisionScoreEntity>) {
        deleteOptions(id)
        deleteCriteria(id)
        deleteScores(id)
        insertOptions(options.mapIndexed { i, o -> o.copy(id = 0, decisionId = id, position = i) })
        insertCriteria(criteria.mapIndexed { i, c -> c.copy(id = 0, decisionId = id, position = i) })
        insertScores(scores.map { it.copy(decisionId = id) })
    }

    /** Its parts and notes go with it through ON DELETE CASCADE. A decision that revisited it keeps the id, for if it comes back from the bin. */
    @Transaction
    suspend fun delete(id: Long) {
        deleteRefs(ItemType.DECISION, id)
        deleteRow(id)
    }
}
