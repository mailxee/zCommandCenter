package com.example.xcommandcenter.data.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import com.example.xcommandcenter.data.entity.RevisionCardEntity
import com.example.xcommandcenter.data.entity.RevisionSetEntity
import com.example.xcommandcenter.domain.ItemType
import kotlinx.coroutines.flow.Flow

/** The Revise tab's sets and each item's spaced repetition (§2.86). */
@Dao
interface RevisionDao {
    @Query("SELECT * FROM revision_sets ORDER BY createdAt, id")
    fun observeSets(): Flow<List<RevisionSetEntity>>

    @Query("SELECT * FROM revision_sets ORDER BY createdAt, id")
    suspend fun sets(): List<RevisionSetEntity>

    @Query("SELECT * FROM revision_sets WHERE id = :id")
    suspend fun set(id: Long): RevisionSetEntity?

    @Insert suspend fun insertSet(set: RevisionSetEntity): Long

    @Query("DELETE FROM revision_sets WHERE id = :id")
    suspend fun deleteSet(id: Long)

    @Query("SELECT * FROM revision_cards")
    fun observeCards(): Flow<List<RevisionCardEntity>>

    @Query("SELECT * FROM revision_cards")
    suspend fun cards(): List<RevisionCardEntity>

    @Query("SELECT * FROM revision_cards WHERE type = :type AND itemId = :itemId")
    suspend fun card(type: ItemType, itemId: Long): RevisionCardEntity?

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertCards(cards: List<RevisionCardEntity>)

    @Update suspend fun update(card: RevisionCardEntity)

    @Query("DELETE FROM revision_cards WHERE id IN (:ids)")
    suspend fun deleteCards(ids: List<Long>)
}
