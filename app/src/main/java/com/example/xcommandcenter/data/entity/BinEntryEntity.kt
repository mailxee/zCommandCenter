package com.example.xcommandcenter.data.entity

import androidx.room.Entity
import androidx.room.PrimaryKey
import com.example.xcommandcenter.domain.ItemType

/**
 * Something deleted, kept in the recycle bin until restored, deleted for good or too old (§2.83):
 * what it was, when, how many items it held, and the rows the delete removed, as JSON.
 */
@Entity(tableName = "bin")
data class BinEntryEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    /** The deleted item's type and id (the first, when several were deleted together). */
    val type: ItemType,
    val itemId: Long,
    val title: String,
    val deletedAt: Long,
    /** How many items it holds: 1, or more with what went with it (ideas under an idea, a book's chapters). */
    val count: Int,
    val payload: String,
)
