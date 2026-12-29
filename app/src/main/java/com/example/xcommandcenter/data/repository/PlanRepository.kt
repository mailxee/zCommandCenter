package com.example.xcommandcenter.data.repository

import com.example.xcommandcenter.domain.ItemType
import com.example.xcommandcenter.domain.ItemRef
import com.example.xcommandcenter.data.bin.keeping
import com.example.xcommandcenter.data.bin.RecycleBin
import com.example.xcommandcenter.data.dao.PlanDao
import com.example.xcommandcenter.data.entity.PlanEntity
import com.example.xcommandcenter.domain.PlanTree
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first

class PlanRepository(
    private val dao: PlanDao,
    private val reminders: ReminderRepository,
    private val bin: RecycleBin? = null,
    /** Keeps a moved plan, or the plans under a deleted one, from becoming wider on the website (§2.101). */
    private val levels: LevelRepository? = null,
    /** Moves a deleted plan's tasks and habits to its parent (§2.106); null in tests. */
    private val homes: PlanHomes? = null,
) {
    fun observeAll(): Flow<List<PlanEntity>> = dao.observeAll()

    suspend fun get(id: Long): PlanEntity? = dao.get(id)

    /** Rejects a parent that would put the plan inside its own subtree. */
    suspend fun save(plan: PlanEntity): Long {
        val parentId = plan.parentId
        if (plan.id != 0L && parentId != null) {
            val all = dao.observeAll().first()
            val forbidden = PlanTree.subtreeIds(plan.id, all, { it.id }, { it.parentId })
            require(parentId !in forbidden) { "A plan cannot be moved under itself or its descendants" }
        }
        if (plan.id != 0L && dao.get(plan.id)?.parentId != parentId) levels?.pin(listOf(ItemRef(ItemType.PLAN, plan.id)))
        return dao.saveDetails(plan)
    }

    /** Stores the order of one set of siblings. */
    suspend fun reorder(ids: List<Long>) = dao.reorder(ids)

    /** Returns the number of open subplans; the plan is completed only when that is 0. */
    /** A default plan (§2.106) is never completed: -1, and nothing changes. */
    suspend fun complete(id: Long): Int {
        if (dao.get(id)?.role != null) return -1
        return dao.complete(id).also { reminders.dropCarriedOfCompleted() }
    }

    /** Completes the plan and everything below it; nothing, when that includes a default plan (§2.106). */
    suspend fun completeWithSubplans(id: Long) {
        val all = dao.getAll()
        val below = PlanTree.subtreeIds(id, all, { it.id }, { it.parentId })
        if (all.any { it.id in below && it.role != null }) return
        dao.completeWithSubplans(id)
        reminders.dropCarriedOfCompleted()
    }

    /** Also reopens completed ancestors, since a completed plan can't have open subplans. */
    suspend fun reopen(id: Long) = dao.reopen(id)

    /**
     * Also removes the reminders of what was deleted. Its tasks and habits move to its parent plan, or
     * to a default plan at the top level (§2.106). A default plan isn't deleted: false.
     */
    suspend fun delete(id: Long): Boolean {
        val plan = dao.get(id) ?: return false
        if (plan.role != null) return false
        homes?.rehomeChildrenOf(id, plan.parentId)
        levels?.pinChildren(ItemRef(ItemType.PLAN, id))
        bin.keeping(ItemRef(ItemType.PLAN, id)) { dao.delete(id) }
        reminders.removeOrphans()
        return true
    }

    companion object {
        const val DEFAULT_PLAN = "Tasks without a plan go here, so this plan can't be deleted or completed."
    }
}
