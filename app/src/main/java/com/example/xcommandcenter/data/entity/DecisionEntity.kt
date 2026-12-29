package com.example.xcommandcenter.data.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import com.example.xcommandcenter.domain.DecisionStatus
import com.example.xcommandcenter.domain.DecisionVerdict
import com.example.xcommandcenter.domain.Priority
import java.time.LocalDate

/**
 * A decision (§2.105): the question and what was known, the options weighed, what was chosen and
 * why, and later how it turned out. Once decided, what was thought then is kept as it was; a
 * change of mind is a new decision that [revisits] this one.
 */
@Entity(tableName = "decisions")
data class DecisionEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    /** What is being decided. */
    val question: String = "",
    /** Why now, the constraints, what is known and not known. */
    val context: String = "",
    /** A two-way door: easy to undo, so it needs less weighing. */
    @ColumnInfo(defaultValue = "1") val reversible: Boolean = true,
    @ColumnInfo(defaultValue = "OPEN") val status: DecisionStatus = DecisionStatus.OPEN,
    /** The chosen option's position, or -1. */
    @ColumnInfo(defaultValue = "-1") val chosen: Int = -1,
    /** Why that option. */
    val reasons: String = "",
    /** What is expected to happen. */
    val expected: String = "",
    /** How sure, 0 to 100, or null when not said. */
    val confidence: Int? = null,
    /** "It is a year later and this failed: why?" */
    val premortem: String = "",
    /** When to look back at it. */
    val reviewOn: LocalDate? = null,
    val decidedAt: Long? = null,
    /** What happened, at the review. */
    val outcome: String = "",
    @ColumnInfo(defaultValue = "NONE") val verdict: DecisionVerdict = DecisionVerdict.NONE,
    val lessons: String = "",
    val reviewedAt: Long? = null,
    /** The earlier decision this one reconsiders. */
    val revisits: Long? = null,
    val createdAt: Long = System.currentTimeMillis(),
    @ColumnInfo(defaultValue = "0") val sortOrder: Int = 0,
    @ColumnInfo(defaultValue = "MEDIUM") val priority: Priority = Priority.MEDIUM,
)

/** One of a decision's options, with its pros and cons. [position] orders them from 0. */
@Entity(
    tableName = "decision_options",
    foreignKeys = [ForeignKey(entity = DecisionEntity::class, parentColumns = ["id"], childColumns = ["decisionId"], onDelete = ForeignKey.CASCADE)],
    indices = [Index("decisionId")],
)
data class DecisionOptionEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val decisionId: Long,
    val position: Int,
    val title: String,
    val pros: String = "",
    val cons: String = "",
)

/** What the options are weighed on, with its weight from 1 to 5. [position] orders them from 0. */
@Entity(
    tableName = "decision_criteria",
    foreignKeys = [ForeignKey(entity = DecisionEntity::class, parentColumns = ["id"], childColumns = ["decisionId"], onDelete = ForeignKey.CASCADE)],
    indices = [Index("decisionId")],
)
data class DecisionCriterionEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val decisionId: Long,
    val position: Int,
    val title: String,
    val weight: Int = 3,
)

/** How well option [option] does on criterion [criterion] (positions), from 1 to 5. */
@Entity(
    tableName = "decision_scores",
    primaryKeys = ["decisionId", "option", "criterion"],
    foreignKeys = [ForeignKey(entity = DecisionEntity::class, parentColumns = ["id"], childColumns = ["decisionId"], onDelete = ForeignKey.CASCADE)],
)
data class DecisionScoreEntity(
    val decisionId: Long,
    val option: Int,
    val criterion: Int,
    val score: Int,
)

/** A dated note added to a decision after it was made, which leaves what was thought then alone. */
@Entity(
    tableName = "decision_notes",
    foreignKeys = [ForeignKey(entity = DecisionEntity::class, parentColumns = ["id"], childColumns = ["decisionId"], onDelete = ForeignKey.CASCADE)],
    indices = [Index("decisionId")],
)
data class DecisionNoteEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val decisionId: Long,
    val at: Long,
    val text: String,
)
