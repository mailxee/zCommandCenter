package com.example.xcommandcenter.data.entity

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import com.example.xcommandcenter.domain.ItemType

/**
 * An image kept with a person, an idea or a note (§2.100). The picture is a JPEG file named
 * [fileName] in the images folder the user chose; the database only says whose it is and where it
 * comes among the item's images. No foreign key: like links and tags it can belong to any table.
 */
@Entity(tableName = "images", indices = [Index(value = ["ownerType", "ownerId"])])
data class ImageEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val ownerType: ItemType,
    val ownerId: Long,
    val fileName: String,
    /** Its place among the owner's images, lowest first. */
    val position: Int = 0,
    val createdAt: Long = System.currentTimeMillis(),
)
