package com.example.xcommandcenter.data.entity

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import com.example.xcommandcenter.domain.ItemType
import com.example.xcommandcenter.domain.Spaced

/**
 * A revision set on the Revise tab (§2.86): an idea, with the ideas under it when [includeBelow],
 * or a note.
 */
@Entity(tableName = "revision_sets")
data class RevisionSetEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val type: ItemType,
    val itemId: Long,
    val includeBelow: Boolean = true,
    val createdAt: Long = System.currentTimeMillis(),
)

/**
 * One item's spaced repetition, whatever sets it is in. [due] is null until it is first shown
 * (new ideas are brought in a few a day); [introducedAt] is when that was.
 */
@Entity(tableName = "revision_cards", indices = [Index(value = ["type", "itemId"], unique = true)])
data class RevisionCardEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val type: ItemType,
    val itemId: Long,
    val due: Long? = null,
    val introducedAt: Long? = null,
    val intervalDays: Int = 0,
    val ease: Double = Spaced.START_EASE,
    val reps: Int = 0,
    val lapses: Int = 0,
    val lastReviewed: Long? = null,
    val lastRating: String? = null,
    val reviews: Int = 0,
) {
    val state: Spaced.State get() = Spaced.State(intervalDays, ease, reps, lapses)
}
