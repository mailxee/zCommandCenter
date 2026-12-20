package com.example.xcommandcenter.data.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import com.example.xcommandcenter.data.entity.BinEntryEntity
import kotlinx.coroutines.flow.Flow

/** The recycle bin's entries (§2.83); [com.example.xcommandcenter.data.bin.RecycleBin] fills and empties it. */
@Dao
interface BinDao {
    @Insert suspend fun insert(entry: BinEntryEntity): Long

    @Query("SELECT * FROM bin ORDER BY deletedAt DESC, id DESC")
    fun observeAll(): Flow<List<BinEntryEntity>>

    @Query("SELECT * FROM bin WHERE id = :id")
    suspend fun get(id: Long): BinEntryEntity?

    @Query("DELETE FROM bin WHERE id = :id")
    suspend fun delete(id: Long)

    @Query("DELETE FROM bin WHERE deletedAt < :before")
    suspend fun deleteOlderThan(before: Long): Int

    @Query("DELETE FROM bin")
    suspend fun deleteAll()

    @Query("SELECT payload FROM bin")
    suspend fun payloads(): List<String>
}
