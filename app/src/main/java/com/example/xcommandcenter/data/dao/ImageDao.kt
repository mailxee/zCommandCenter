package com.example.xcommandcenter.data.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import com.example.xcommandcenter.data.entity.ImageEntity
import com.example.xcommandcenter.domain.ItemType
import kotlinx.coroutines.flow.Flow

/** How many images an item has, for its card. */
data class ImageCount(val ownerType: ItemType, val ownerId: Long, val total: Int)

@Dao
interface ImageDao {
    @Query("SELECT * FROM images WHERE ownerType = :type AND ownerId = :id ORDER BY position, id")
    fun observeFor(type: ItemType, id: Long): Flow<List<ImageEntity>>

    @Query("SELECT ownerType, ownerId, COUNT(*) AS total FROM images GROUP BY ownerType, ownerId")
    fun observeCounts(): Flow<List<ImageCount>>

    @Query("SELECT COALESCE(MAX(position) + 1, 0) FROM images WHERE ownerType = :type AND ownerId = :id")
    suspend fun nextPosition(type: ItemType, id: Long): Int

    @Insert
    suspend fun insert(image: ImageEntity): Long

    @Query("SELECT * FROM images WHERE id = :id")
    suspend fun get(id: Long): ImageEntity?

    @Query("SELECT fileName FROM images")
    suspend fun fileNames(): List<String>

    @Query("SELECT * FROM images")
    suspend fun getAll(): List<ImageEntity>

    @Query("DELETE FROM images WHERE id = :id")
    suspend fun delete(id: Long)
}
