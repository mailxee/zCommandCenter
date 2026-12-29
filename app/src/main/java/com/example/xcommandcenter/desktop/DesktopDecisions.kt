package com.example.xcommandcenter.desktop

import com.example.xcommandcenter.AppContainer
import com.example.xcommandcenter.data.entity.DecisionCriterionEntity
import com.example.xcommandcenter.data.entity.DecisionEntity
import com.example.xcommandcenter.data.entity.DecisionOptionEntity
import com.example.xcommandcenter.data.repository.DecisionParts
import com.example.xcommandcenter.domain.DecisionMatrix
import com.example.xcommandcenter.domain.DecisionStatus
import com.example.xcommandcenter.domain.DecisionVerdict
import com.example.xcommandcenter.domain.ItemRef
import com.example.xcommandcenter.domain.ItemType
import com.example.xcommandcenter.domain.Priority
import com.example.xcommandcenter.ui.common.decisionReviewDue
import kotlinx.coroutines.flow.first
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

/**
 * Decisions on the desktop pages (§2.107), as on the phone's page (§2.105): open, everything can be
 * edited; once decided, only the review date, the review, notes and priority, and the rest is kept as
 * it was. Deciding, marking reviewed and revisiting are actions of their own, as the phone's buttons are.
 */
internal class DesktopDecisions(private val c: AppContainer) {
    private val repo get() = c.decisionRepository

    /** What the list adds to each decision's card: its status and whether its review is due. */
    suspend fun listExtras(): Map<Long, JSONObject> {
        val today = LocalDate.now()
        return repo.observeAll().first().associate { d ->
            d.id to JSONObject().put("status", d.status.name).put("reviewDue", decisionReviewDue(d, today))
                .put("order", d.sortOrder).put("created", d.createdAt)
        }
    }

    fun schema(): JSONObject = JSONObject()
        .put("prompts", JSONArray(DecisionMatrix.prompts))
        .put("verdicts", JSONArray().apply { DecisionVerdict.entries.forEach { put(JSONObject().put("value", it.name).put("label", it.label)) } })
        .put("min", DecisionMatrix.MIN).put("max", DecisionMatrix.MAX)

    suspend fun fields(id: Long): JSONObject? {
        val d = if (id == 0L) DecisionEntity() else repo.get(id) ?: return null
        val parts = if (id == 0L) DecisionParts(
            listOf(DecisionOptionEntity(decisionId = 0, position = 0, title = ""), DecisionOptionEntity(decisionId = 0, position = 1, title = "")),
            emptyList(), emptyMap(),
        ) else repo.parts(id)
        val all = repo.observeAll().first()
        return JSONObject()
            .put("question", d.question).put("context", d.context).put("reversible", d.reversible).put("priority", d.priority.name)
            .put("status", d.status.name).put("chosen", d.chosen)
            .put("reasons", d.reasons).put("expected", d.expected).put("confidence", d.confidence).put("premortem", d.premortem)
            .put("reviewOn", d.reviewOn?.toString()).put("decidedAt", d.decidedAt).put("outcome", d.outcome)
            .put("verdict", d.verdict.name).put("lessons", d.lessons).put("reviewedAt", d.reviewedAt)
            .put("options", JSONArray().apply { parts.options.forEach { put(JSONObject().put("title", it.title).put("pros", it.pros).put("cons", it.cons)) } })
            .put("criteria", JSONArray().apply { parts.criteria.forEach { put(JSONObject().put("title", it.title).put("weight", it.weight)) } })
            .put("scores", JSONObject().apply { parts.scores.forEach { (at, s) -> put("${at.first}:${at.second}", s) } })
            .put("revisits", d.revisits?.let { r -> all.firstOrNull { it.id == r }?.let { history(it) } })
            .put("revisitedBy", JSONArray().apply { all.filter { it.revisits == id && id != 0L }.forEach { put(history(it)) } })
            .put("notes", JSONArray().apply {
                if (id != 0L) repo.observeNotes(id).first().forEach { put(JSONObject().put("id", it.id).put("at", it.at).put("text", it.text)) }
            })
    }

    private fun history(d: DecisionEntity) = JSONObject().put("id", d.id).put("question", d.question).put("status", d.status.name)

    /** Saves the fields the decision's state allows; returns its id. */
    suspend fun save(id: Long, f: JSONObject): Long {
        val stored = if (id == 0L) DecisionEntity() else repo.get(id) ?: throw DesktopApi.Invalid("It is no longer there.", 404)
        val priority = runCatching { Priority.valueOf(f.optString("priority", stored.priority.name)) }.getOrDefault(stored.priority)
        val reviewOn = date(f, "reviewOn")
        if (stored.status.frozen) {
            // What was decided stays as it was; the review, its date, notes and priority still change.
            val updated = stored.copy(
                priority = priority,
                reviewOn = if (stored.status == DecisionStatus.DECIDED) reviewOn else stored.reviewOn,
                outcome = f.optString("outcome", stored.outcome).trim(),
                verdict = runCatching { DecisionVerdict.valueOf(f.optString("verdict")) }.getOrDefault(stored.verdict),
                lessons = f.optString("lessons", stored.lessons).trim(),
            )
            if (stored.status == DecisionStatus.DECIDED && updated.reviewOn != stored.reviewOn) moveReminder(id, stored.reviewOn, updated.reviewOn)
            return repo.save(updated, repo.parts(id))
        }
        val question = f.optString("question").trim().ifEmpty { throw DesktopApi.Invalid("Say what is being decided") }
        val options = f.optJSONArray("options") ?: JSONArray()
        val criteria = f.optJSONArray("criteria") ?: JSONArray()
        val scores = f.optJSONObject("scores") ?: JSONObject()
        // Blank options and criteria are left out, and the choice and the scores follow what is kept.
        val keptOptions = (0 until options.length()).filter { options.getJSONObject(it).optString("title").isNotBlank() }
        val keptCriteria = (0 until criteria.length()).filter { criteria.getJSONObject(it).optString("title").isNotBlank() }
        val parts = DecisionParts(
            options = keptOptions.map { i ->
                val o = options.getJSONObject(i)
                DecisionOptionEntity(decisionId = 0, position = 0, title = o.optString("title").trim(), pros = o.optString("pros").trim(), cons = o.optString("cons").trim())
            },
            criteria = keptCriteria.map { i ->
                val o = criteria.getJSONObject(i)
                DecisionCriterionEntity(decisionId = 0, position = 0, title = o.optString("title").trim(), weight = o.optInt("weight", 3).coerceIn(DecisionMatrix.MIN, DecisionMatrix.MAX))
            },
            scores = keptOptions.withIndex().flatMap { (oi, o) ->
                keptCriteria.withIndex().mapNotNull { (ci, cr) ->
                    scores.optInt("$o:$cr", 0).takeIf { it in DecisionMatrix.MIN..DecisionMatrix.MAX }?.let { (oi to ci) to it }
                }
            }.toMap(),
        )
        val confidence = if (f.isNull("confidence")) null else f.optInt("confidence").coerceIn(0, 100)
        val updated = stored.copy(
            question = question, context = f.optString("context").trim(), reversible = f.optBoolean("reversible", true), priority = priority,
            chosen = keptOptions.indexOf(f.optInt("chosen", -1)),
            reasons = f.optString("reasons").trim(), expected = f.optString("expected").trim(), confidence = confidence,
            premortem = f.optString("premortem").trim(), reviewOn = reviewOn,
        )
        return repo.save(updated, parts)
    }

    /** decide, reviewed, revisit, notes (POST) and notes/{id} (DELETE). */
    suspend fun action(id: Long, rest: List<String>, method: String, body: JSONObject): JSONObject {
        val d = repo.get(id) ?: throw DesktopApi.Invalid("It is no longer there.", 404)
        val ref = ItemRef(ItemType.DECISION, id)
        return when {
            rest == listOf("decide") && method == "POST" -> {
                if (d.status.frozen) throw DesktopApi.Invalid("It is already decided.")
                val options = repo.parts(id).options
                when {
                    options.isEmpty() -> throw DesktopApi.Invalid("Add the options first.")
                    options.getOrNull(d.chosen) == null -> throw DesktopApi.Invalid("Choose an option first.")
                }
                // As on the phone: a review date gets a reminder at 9:00 that day.
                d.reviewOn?.let { c.reminderRepository.replace(ref, (c.reminderRepository.times(ref) + at9(it)).distinct()) }
                repo.save(d.copy(status = DecisionStatus.DECIDED, decidedAt = System.currentTimeMillis()), repo.parts(id))
                JSONObject().put("ok", true)
            }
            rest == listOf("reviewed") && method == "POST" -> {
                if (d.status != DecisionStatus.DECIDED) throw DesktopApi.Invalid("Only a decided decision can be reviewed.")
                if (d.outcome.isBlank()) throw DesktopApi.Invalid("Write what happened first, and save.")
                d.reviewOn?.let { moveReminder(id, it, null) }
                repo.save(d.copy(status = DecisionStatus.REVIEWED, reviewedAt = System.currentTimeMillis()), repo.parts(id))
                JSONObject().put("ok", true)
            }
            rest == listOf("revisit") && method == "POST" -> {
                if (!d.status.frozen) throw DesktopApi.Invalid("Only a decided decision can be revisited.")
                JSONObject().put("id", repo.revisit(id))
            }
            rest == listOf("notes") && method == "POST" -> {
                val text = body.optString("text").trim().ifEmpty { throw DesktopApi.Invalid("Write the note first") }
                repo.addNote(id, text)
                JSONObject().put("ok", true)
            }
            rest.size == 2 && rest[0] == "notes" && method == "DELETE" -> {
                repo.deleteNote(rest[1].toLongOrNull() ?: throw DesktopApi.Invalid("Bad note", 400))
                JSONObject().put("ok", true)
            }
            else -> throw DesktopApi.Invalid("Not found", 404)
        }
    }

    private suspend fun moveReminder(id: Long, old: LocalDate?, new: LocalDate?) {
        val ref = ItemRef(ItemType.DECISION, id)
        val times = c.reminderRepository.times(ref).filterNot { old != null && it == at9(old) }
        c.reminderRepository.replace(ref, if (new != null) (times + at9(new)).distinct() else times)
    }

    private fun date(f: JSONObject, key: String): LocalDate? =
        if (f.isNull(key)) null else f.optString(key).takeIf { it.isNotBlank() }?.let {
            runCatching { LocalDate.parse(it) }.getOrElse { _ -> throw DesktopApi.Invalid("Not a date: $it") }
        }

    private fun at9(date: LocalDate): Long = date.atTime(LocalTime.of(9, 0)).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
}
