package com.example.xcommandcenter.data.repository

import androidx.room.withTransaction
import com.example.xcommandcenter.data.dao.PlanHomeDao
import com.example.xcommandcenter.data.db.AppDatabase
import com.example.xcommandcenter.data.entity.LinkEntity
import com.example.xcommandcenter.data.entity.PlanEntity
import com.example.xcommandcenter.domain.ItemRef
import com.example.xcommandcenter.domain.ItemType
import com.example.xcommandcenter.domain.PlanRole
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Every task and habit sits under exactly one plan (§2.106). Membership is still a link between the
 * plan and the item, so the map, link mode, the website and backups keep showing it, but it has no
 * label and an item has only one: putting it under another plan moves it.
 *
 * [ensure] puts that right whatever changed the data (an edit, a restore from the bin, a workbook,
 * the desktop pages): an item with no plan goes under the [PlanRole.REST] plan, or [PlanRole.RECURRING]
 * for a repeating task; an item under several keeps one (a plan of its own over a default one, then the
 * newest link); a label on a membership is taken off. The two default plans are made, or found by
 * their names, when missing. [start] runs it after every change.
 */
class PlanHomes(private val db: AppDatabase) {
    private val dao: PlanHomeDao = db.planHomeDao()
    private val mutex = Mutex()

    @OptIn(FlowPreview::class)
    fun start(scope: CoroutineScope) {
        scope.launch {
            dao.observeSignature().distinctUntilChanged().debounce(300).collect { runCatching { ensure() } }
        }
    }

    /** Puts [item] (a task or habit) under the plan [planId], out of any other. */
    suspend fun moveUnder(item: ItemRef, planId: Long) = mutex.withLock {
        db.withTransaction { moveUnderLocked(item, planId) }
    }

    private suspend fun moveUnderLocked(item: ItemRef, planId: Long) {
        require(item.type == ItemType.TASK || item.type == ItemType.HABIT) { "Only tasks and habits sit under a plan" }
        val current = membershipsOf(item)
        val plan = ItemRef(ItemType.PLAN, planId)
        dao.deleteLinks(current.filterNot { it.joins(plan) }.map { it.id })
        val kept = current.firstOrNull { it.joins(plan) }
        if (kept == null) dao.insertLink(LinkEntity.between(item, plan))
        else if (kept.labelId != null) dao.clearLabels(listOf(kept.id))
    }

    /** The plan [item] is under, if any. */
    suspend fun planOf(item: ItemRef): Long? = membershipsOf(item).maxByOrNull { it.createdAt }?.planId()

    /** Before [planId] is deleted: its tasks and habits move to its parent plan, or to a default one when it has none. */
    suspend fun rehomeChildrenOf(planId: Long, parentId: Long?) = mutex.withLock {
        db.withTransaction {
            val moving = dao.memberships().filter { it.planId() == planId }.map { it.item() }
            if (parentId != null) moving.forEach { moveUnderLocked(it, parentId) }
            else {
                val repeating = dao.tasks().filter { it.repeats }.map { it.id }.toSet()
                val defaults = defaultsLocked()
                moving.forEach { moveUnderLocked(it, defaults.forItem(it, it.type == ItemType.TASK && it.id in repeating)) }
            }
        }
    }

    /** The ids of the two default plans, making them if needed. */
    suspend fun defaults(): Defaults = mutex.withLock { db.withTransaction { defaultsLocked() } }

    /** Returns true if anything was changed. */
    suspend fun ensure(): Boolean = mutex.withLock {
        db.withTransaction {
            var changed = false
            val plans = dao.plans()
            val hadRecurring = plans.any { it.role == PlanRole.RECURRING } || plans.any { PlanRole.RECURRING.matches(it.title) }
            val before = plans.size
            val defaults = defaultsLocked()
            if (dao.plans().size != before) changed = true
            if (plans.any { it.role != null && it.completed }) { dao.reopenDefaults(); changed = true }
            val tasks = dao.tasks()
            val repeating = tasks.filter { it.repeats }.map { it.id }.toSet()
            val items = tasks.map { ItemRef(ItemType.TASK, it.id) } + dao.habits().map { ItemRef(ItemType.HABIT, it) }
            val byItem = dao.memberships().groupBy { it.item() }
            val defaultIds = setOf(defaults.rest, defaults.recurring)
            for (item in items) {
                val links = byItem[item].orEmpty()
                val repeats = item.type == ItemType.TASK && item.id in repeating
                if (links.isEmpty()) {
                    dao.insertLink(LinkEntity.between(item, ItemRef(ItemType.PLAN, defaults.forItem(item, repeats))))
                    changed = true
                    continue
                }
                var keep = links.maxWith(compareBy<LinkEntity>({ it.planId() !in defaultIds }, { it.createdAt }, { it.id }))
                val extra = links.filter { it.id != keep.id }
                if (extra.isNotEmpty()) { dao.deleteLinks(extra.map { it.id }); changed = true }
                if (keep.labelId != null) { dao.clearLabels(listOf(keep.id)); changed = true }
                // The first time there is a Recurring plan, the repeating tasks waiting in Rest of the tasks move to it.
                if (!hadRecurring && repeats && keep.planId() == defaults.rest) {
                    moveUnderLocked(item, defaults.recurring)
                    changed = true
                }
            }
            changed
        }
    }

    private suspend fun defaultsLocked(): Defaults {
        fun find(plans: List<PlanEntity>, role: PlanRole): PlanEntity? =
            plans.firstOrNull { it.role == role }
                ?: plans.filter { it.role == null && role.matches(it.title) }.minWithOrNull(compareBy({ it.parentId != null }, { it.id }))
        suspend fun get(role: PlanRole): Long {
            val plans = dao.plans()
            val found = find(plans, role)
            if (found != null) {
                if (found.role != role) dao.setRole(found.id, role)
                return found.id
            }
            return dao.insertPlan(PlanEntity(title = role.title, role = role, sortOrder = dao.newTopOrder()))
        }
        return Defaults(rest = get(PlanRole.REST), recurring = get(PlanRole.RECURRING))
    }

    private suspend fun membershipsOf(item: ItemRef): List<LinkEntity> = when (item.type) {
        ItemType.TASK -> dao.membershipsOfTask(item.id)
        ItemType.HABIT -> dao.membershipsOfHabit(item.id)
        else -> emptyList()
    }

    data class Defaults(val rest: Long, val recurring: Long) {
        fun forItem(item: ItemRef, repeats: Boolean): Long = if (item.type == ItemType.TASK && repeats) recurring else rest
    }

    companion object {
        /** A link between a plan and a task or habit: being under that plan. */
        fun isMembership(a: ItemRef, b: ItemRef): Boolean {
            val types = setOf(a.type, b.type)
            return ItemType.PLAN in types && (ItemType.TASK in types || ItemType.HABIT in types)
        }
    }
}

private fun LinkEntity.joins(ref: ItemRef) = (aType == ref.type && aId == ref.id) || (bType == ref.type && bId == ref.id)

private fun LinkEntity.planId(): Long = if (aType == ItemType.PLAN) aId else bId

private fun LinkEntity.item(): ItemRef = if (aType == ItemType.PLAN) ItemRef(bType, bId) else ItemRef(aType, aId)
