package com.example.xcommandcenter.data.dao

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Upsert
import com.example.xcommandcenter.data.entity.ItemLevelEntity
import com.example.xcommandcenter.domain.ItemType
import kotlinx.coroutines.flow.Flow

/** The levels chosen on purpose (§2.101). */
@Dao
interface LevelDao {
    @Query("SELECT * FROM item_levels")
    fun observeAll(): Flow<List<ItemLevelEntity>>

    @Query("SELECT * FROM item_levels")
    suspend fun getAll(): List<ItemLevelEntity>

    @Upsert
    suspend fun set(level: ItemLevelEntity)

    @Query("DELETE FROM item_levels WHERE itemType = :type AND itemId = :id")
    suspend fun clear(type: ItemType, id: Long)
}
