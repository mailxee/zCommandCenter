package com.example.xcommandcenter.data.entity

import androidx.room.Entity
import com.example.xcommandcenter.domain.ItemType
import com.example.xcommandcenter.domain.Visibility

/**
 * A level chosen on purpose for one item: who may see it on the website (§2.101). Items without a
 * row follow `VisibilityRules` (their default, or their parent's), so only choices are stored.
 * No foreign key: like links and tags it can belong to any table.
 */
@Entity(tableName = "item_levels", primaryKeys = ["itemType", "itemId"])
data class ItemLevelEntity(
    val itemType: ItemType,
    val itemId: Long,
    val level: Visibility,
)
