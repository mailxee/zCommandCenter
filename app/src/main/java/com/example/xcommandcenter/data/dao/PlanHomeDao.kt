package com.example.xcommandcenter.data.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.example.xcommandcenter.data.entity.LinkEntity
import com.example.xcommandcenter.data.entity.PlanEntity
import com.example.xcommandcenter.domain.PlanRole
import kotlinx.coroutines.flow.Flow

/** What [com.example.xcommandcenter.data.repository.PlanHomes] reads and writes (§2.106). */
@Dao
interface PlanHomeDao {
    @Query("SELECT * FROM plans")
    suspend fun plans(): List<PlanEntity>

    @Insert
    suspend fun insertPlan(plan: PlanEntity): Long

    @Query("SELECT COALESCE(MAX(sortOrder) + 1, 0) FROM plans WHERE parentId IS NULL")
    suspend fun newTopOrder(): Int

    @Query("UPDATE plans SET role = :role, completed = 0 WHERE id = :id")
    suspend fun setRole(id: Long, role: PlanRole)

    @Query("UPDATE plans SET completed = 0 WHERE role IS NOT NULL AND completed = 1")
    suspend fun reopenDefaults()

    @Query("SELECT id, recurrenceType IS NOT NULL AS repeats FROM tasks")
    suspend fun tasks(): List<TaskRepeats>

    @Query("SELECT id FROM habits")
    suspend fun habits(): List<Long>

    /** Every link between a plan and a task or habit. Link ends sort by type name: HABIT < PLAN < TASK. */
    @Query("SELECT * FROM links WHERE (aType = 'PLAN' AND bType = 'TASK') OR (aType = 'HABIT' AND bType = 'PLAN')")
    suspend fun memberships(): List<LinkEntity>

    @Query("SELECT * FROM links WHERE (aType = 'PLAN' AND bType = 'TASK' AND bId = :id) OR (aType = 'TASK' AND aId = :id AND bType = 'PLAN')")
    suspend fun membershipsOfTask(id: Long): List<LinkEntity>

    @Query("SELECT * FROM links WHERE aType = 'HABIT' AND aId = :id AND bType = 'PLAN'")
    suspend fun membershipsOfHabit(id: Long): List<LinkEntity>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertLink(link: LinkEntity): Long

    @Query("DELETE FROM links WHERE id IN (:ids)")
    suspend fun deleteLinks(ids: Collection<Long>)

    @Query("UPDATE links SET labelId = NULL, labelFromA = 1 WHERE id IN (:ids)")
    suspend fun clearLabels(ids: Collection<Long>)

    /** Changes whenever anything that decides where tasks and habits sit may have changed. */
    @Query(
        "SELECT (SELECT COUNT(*) FROM tasks) || '/' || (SELECT COUNT(*) FROM habits) || '/' || " +
            "(SELECT COUNT(*) || ':' || COALESCE(MAX(id), 0) FROM plans) || '/' || " +
            "(SELECT COUNT(*) || ':' || COALESCE(MAX(id), 0) || ':' || COUNT(labelId) FROM links) || '/' || " +
            "(SELECT COUNT(*) FROM plans WHERE role IS NOT NULL AND completed = 0)",
    )
    fun observeSignature(): Flow<String>
}

data class TaskRepeats(val id: Long, val repeats: Boolean)
