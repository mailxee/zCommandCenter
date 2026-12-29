package com.example.xcommandcenter.desktop

import com.example.xcommandcenter.AppContainer
import com.example.xcommandcenter.data.entity.BlockEntity
import com.example.xcommandcenter.data.entity.BookEntity
import com.example.xcommandcenter.data.entity.ChecklistItemEntity
import com.example.xcommandcenter.data.entity.HabitEntity
import com.example.xcommandcenter.data.entity.IdeaEntity
import com.example.xcommandcenter.data.entity.IdeaListItemEntity
import com.example.xcommandcenter.data.entity.NoteEntity
import com.example.xcommandcenter.data.entity.NoteListItemEntity
import com.example.xcommandcenter.data.entity.PersonEntity
import com.example.xcommandcenter.data.entity.PlanEntity
import com.example.xcommandcenter.data.entity.QuoteEntity
import com.example.xcommandcenter.data.entity.TaskEntity
import com.example.xcommandcenter.data.repository.PersonLists
import com.example.xcommandcenter.domain.HabitCategory
import com.example.xcommandcenter.domain.IdeaKind
import com.example.xcommandcenter.domain.ItemRef
import com.example.xcommandcenter.domain.ItemType
import com.example.xcommandcenter.domain.Priority
import com.example.xcommandcenter.domain.RecurrenceType
import com.example.xcommandcenter.ui.common.CardControl
import com.example.xcommandcenter.ui.common.recurrenceError
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate

/**
 * Desktop access's web pages and JSON API (§2.103), served by [HttpServer]. Everything goes
 * through the app's own repositories, so an edit from the desktop follows the same rules as one on
 * the phone (the recycle bin, a repeating task's next occurrence, a plan's open subplans), and the
 * phone's screens update at once. The browser asks [VERSION] every few seconds and reloads what it
 * shows when the number changes.
 *
 * Every API call but pairing needs the cookie a paired browser holds; a call that changes
 * anything also needs the `X-ME` header, which another site's page can't send (a check against
 * cross-site requests, on top of the cookie's SameSite=Strict).
 */
class DesktopApi(
    private val c: AppContainer,
    private val access: DesktopAccess,
    private val version: () -> Long,
    private val asset: (String) -> ByteArray?,
    /** When the data last changed, for the map's "received" time. */
    changedAt: () -> Long = { 0L },
    cache: java.io.File = java.io.File(System.getProperty("java.io.tmpdir") ?: "."),
) {
    private val more = DesktopExtras(c, changedAt, asset, cache)
    private val decisions = DesktopDecisions(c)

    class Invalid(message: String, val status: Int = 422) : Exception(message)

    fun handle(r: Request): Response = runBlocking {
        try {
            route(r)
        } catch (e: Invalid) {
            Response.json(JSONObject().put("error", e.message).toString(), e.status)
        } catch (e: IllegalArgumentException) {
            Response.json(JSONObject().put("error", e.message ?: "That can't be done").toString(), 422)
        }
    }

    private suspend fun route(r: Request): Response {
        val path = r.path
        if (path == "/map") return Response(302, "text/plain", ByteArray(0), mapOf("Location" to "/map/"))
        if (path.startsWith("/map/")) {
            val rest = path.removePrefix("/map/")
            if (!rest.startsWith("api/")) return more.mapFile(rest)
            if (!access.check(r.cookies[COOKIE])) return Response.text(401, "Pair this browser first: open the desktop page.")
            return when (rest) {
                "api/web.json" -> more.mapData()
                "api/status" -> more.mapStatus()
                else -> Response.text(404, "Not found")
            }
        }
        if (!path.startsWith("/api/")) return static(path)
        if (path == "/api/pair" && r.method == "POST") return pair(r)
        if (!access.check(r.cookies[COOKIE])) return Response.json("""{"error":"pair"}""", 401)
        if (r.method != "GET" && r.headers["x-me"] != "1") return Response.json("""{"error":"Missing X-ME header"}""", 403)
        val parts = path.removePrefix("/api/").split('/').filter { it.isNotEmpty() }
        return when {
            parts == listOf("version") -> ok(JSONObject().put("version", version()))
            parts == listOf("state") -> ok(state())
            parts == listOf("search") -> ok(search(r.query["q"].orEmpty()))
            parts.size == 2 && parts[0] == "image" && r.method == "GET" -> more.image(parts[1], r.query["size"]?.toIntOrNull() ?: 400)
            parts == listOf("revise") -> ok(more.reviseHome())
            parts.size == 3 && parts[0] == "revise" && parts[1] == "set" -> ok(more.reviseSet(parts[2].toLongOrNull() ?: throw Invalid("Bad id", 400)))
            parts == listOf("revise", "queue") -> ok(more.reviseQueue(r.query["set"]?.toLongOrNull()?.takeIf { it > 0 }))
            parts == listOf("revise", "rate") && r.method == "POST" -> ok(more.rate(body(r)))
            parts == listOf("revise", "perday") && r.method == "POST" -> ok(more.setPerDay(body(r)))
            parts.size == 2 && parts[0] == "list" -> ok(list(type(parts[1])))
            parts.size == 3 && parts[0] == "item" -> {
                val ref = ItemRef(type(parts[1]), parts[2].toLongOrNull() ?: throw Invalid("Bad id", 400))
                when (r.method) {
                    "GET" -> ok(item(ref))
                    "PUT" -> ok(save(ref, body(r)))
                    "DELETE" -> ok(delete(ref))
                    else -> throw Invalid("Not allowed", 405)
                }
            }
            parts.size >= 4 && parts[0] == "item" -> {
                val ref = ItemRef(type(parts[1]), parts[2].toLongOrNull() ?: throw Invalid("Bad id", 400))
                itemAction(ref, parts.drop(3), r)
            }
            parts.size == 3 && parts[0] == "move" && r.method == "POST" ->
                ok(move(type(parts[1]), parts[2].toLongOrNull() ?: throw Invalid("Bad id", 400), body(r)))
            parts.size == 2 && parts[0] == "schedule" && r.method == "POST" -> ok(schedule(parts[1], body(r)))
            parts.size >= 3 && parts[0] == "chapter" -> chapterAction(parts[1].toLongOrNull() ?: throw Invalid("Bad id", 400), parts[2], r)
            else -> throw Invalid("Not found", 404)
        }
    }

    // Pages.

    private fun static(path: String): Response {
        val name = when (path) {
            "/", "/index.html" -> "index.html"
            "/app.js" -> "app.js"
            "/app.css" -> "app.css"
            else -> return Response.text(404, "Not found")
        }
        val bytes = asset(name) ?: return Response.text(404, "Not found")
        val type = when {
            name.endsWith(".js") -> "text/javascript; charset=utf-8"
            name.endsWith(".css") -> "text/css; charset=utf-8"
            else -> "text/html; charset=utf-8"
        }
        return Response(200, type, bytes, mapOf("Content-Security-Policy" to CSP))
    }

    private suspend fun pair(r: Request): Response {
        val b = body(r)
        val token = access.pair(b.optString("code"), browserName(r.headers["user-agent"].orEmpty()))
            ?: return Response.json("""{"error":"That code isn't the one on the phone. Check Settings › Desktop access."}""", 401)
        val cookie = "$COOKIE=$token; Path=/; Secure; HttpOnly; SameSite=Strict; Max-Age=${400L * 24 * 3600}"
        return Response.json("""{"ok":true}""", headers = mapOf("Set-Cookie" to cookie))
    }

    // Reading.

    private suspend fun state(): JSONObject {
        val hidden = c.tabOrderRepository.hidden.first()
        val tabs = c.tabOrderRepository.order.first().filter { it !in hidden }
        return JSONObject()
            .put("version", version())
            .put("tabs", JSONArray().apply { tabs.forEach { put(JSONObject().put("type", it.name).put("label", it.tabLabel).put("singular", it.singular)) } })
            .put("schema", schema())
            .put("decision", decisions.schema())
            .put("today", LocalDate.now().toString())
    }

    private suspend fun list(type: ItemType): JSONObject {
        val texts = c.itemCardSource.allTexts.first()
        val tags = c.tagRepository.observeTagsByItem().first()
        val items = JSONArray()
        fun card(ref: ItemRef, order: Int, created: Long, extra: JSONObject.() -> Unit = {}) {
            val (text, control) = texts[ref] ?: return
            val o = JSONObject()
                .put("id", ref.id)
                .put("title", text.title)
                .put("lines", JSONArray(text.lines))
                .put("meta", JSONArray(text.meta))
                .put("done", text.done)
                .put("priority", text.priority?.name)
                .put("order", order)
                .put("created", created)
                .put("tags", JSONArray(tags[ref].orEmpty().map { it.name }))
            when (control) {
                is CardControl.Task -> o.put("check", JSONObject().put("checked", control.completed))
                is CardControl.Plan -> o.put("check", JSONObject().put("checked", control.plan.completed))
                is CardControl.Habit -> o.put("check", JSONObject().put("checked", control.markedToday).put("negative", !control.positive))
                null -> {}
            }
            o.extra()
            items.put(o)
        }
        when (type) {
            ItemType.TASK -> c.taskRepository.observeAll().first().forEach { t ->
                card(ItemRef(type, t.id), t.sortOrder, t.createdAt) { put("due", t.dueDate?.toString()); put("completed", t.completed) }
            }
            ItemType.HABIT -> c.habitRepository.observeAll().first().forEach { card(ItemRef(type, it.id), it.sortOrder, it.createdAt) }
            ItemType.PLAN -> {
                val linked = c.linkRepository.observeLinksByOwner().first()
                c.planRepository.observeAll().first().forEach { p ->
                    val ref = ItemRef(type, p.id)
                    card(ref, p.sortOrder, p.createdAt) {
                        put("parentId", p.parentId)
                        put("completed", p.completed)
                        put("tasks", JSONArray(linked[ref].orEmpty().filter { it.type == ItemType.TASK }.map { it.id }))
                        put("habits", JSONArray(linked[ref].orEmpty().filter { it.type == ItemType.HABIT }.map { it.id }))
                    }
                }
            }
            ItemType.NOTE -> c.noteRepository.observeAll().first().forEach { card(ItemRef(type, it.id), it.sortOrder, it.createdAt) }
            ItemType.BOOK -> c.bookRepository.observeAllWithProgress().first().forEach { card(ItemRef(type, it.book.id), it.book.sortOrder, it.book.createdAt) }
            ItemType.QUOTE -> c.quoteRepository.observeAll().first().forEach { card(ItemRef(type, it.id), it.sortOrder, it.createdAt) }
            ItemType.BLOCK -> {
                val schedules = c.scheduleRepository.schedules.first().associate { it.id to it.name }
                c.blockRepository.observeAll().first().forEach { b ->
                    card(ItemRef(type, b.id), b.startMinute, b.createdAt) {
                        put("scheduleId", b.scheduleId); put("schedule", schedules[b.scheduleId]); put("start", b.startMinute); put("end", b.endMinute)
                    }
                }
            }
            ItemType.PERSON -> c.personRepository.observeAll().first().forEach { card(ItemRef(type, it.id), it.sortOrder, it.createdAt) }
            ItemType.IDEA -> c.ideaRepository.observeAll().first().forEach { i ->
                card(ItemRef(type, i.id), i.sortOrder, i.createdAt) { put("parentId", i.parentId); put("kind", i.kind.name); put("starred", i.starredAt != null) }
            }
            ItemType.CHAPTER -> throw Invalid("Chapters are listed with their book", 404)
            ItemType.DECISION -> decisions.listExtras().forEach { (id, more) ->
                card(ItemRef(type, id), more.getInt("order"), more.getLong("created")) { put("status", more.getString("status")); put("reviewDue", more.getBoolean("reviewDue")) }
            }
        }
        val extra = JSONObject().put("items", items)
        if (type == ItemType.BLOCK) {
            val active = c.scheduleRepository.active.first()?.id
            extra.put("automatic", c.scheduleRepository.choice.first().automatic)
            extra.put("schedules", JSONArray().apply {
                c.scheduleRepository.schedules.first().forEach { put(JSONObject().put("id", it.id).put("name", it.name).put("active", it.id == active).put("days", it.days)) }
            })
        }
        if (type == ItemType.PLAN) {
            // The tasks and habits shown under the plans, by id.
            extra.put("tasks", JSONObject().apply {
                c.taskRepository.observeAll().first().forEach { t ->
                    val text = texts[ItemRef(ItemType.TASK, t.id)]?.first ?: return@forEach
                    put(t.id.toString(), JSONObject().put("id", t.id).put("title", text.title).put("meta", JSONArray(text.meta)).put("completed", t.completed))
                }
            })
            extra.put("habits", JSONObject().apply {
                c.habitRepository.observeAll().first().forEach { h ->
                    val (text, control) = texts[ItemRef(ItemType.HABIT, h.id)] ?: return@forEach
                    val o = JSONObject().put("id", h.id).put("title", text.title).put("meta", JSONArray(text.meta))
                    if (control is CardControl.Habit) o.put("check", JSONObject().put("checked", control.markedToday).put("negative", !control.positive))
                    put(h.id.toString(), o)
                }
            })
        }
        return extra
    }

    private suspend fun search(q: String): JSONObject {
        val words = q.lowercase().split(' ').filter { it.isNotBlank() }
        val hits = c.linkRepository.observeIndex().first()
            .filter { e -> words.all { w -> e.title.lowercase().contains(w) || e.subtitle.orEmpty().lowercase().contains(w) } }
            .take(60)
        return JSONObject().put("items", JSONArray().apply { hits.forEach { put(entry(it.ref, it.title, it.subtitle)) } })
    }

    private fun entry(ref: ItemRef, title: String, subtitle: String?) =
        JSONObject().put("type", ref.type.name).put("typeLabel", ref.type.singular).put("id", ref.id).put("title", title).put("subtitle", subtitle)

    private suspend fun item(ref: ItemRef): JSONObject {
        val fields = fields(ref) ?: throw Invalid("It is no longer there.", 404)
        val labels = c.linkRepository.observeLabelsOf(ref).first()
        val links = c.linkRepository.observeLinked(ref).first()
        return JSONObject()
            .put("type", ref.type.name)
            .put("id", ref.id)
            .put("fields", fields)
            .put("tags", JSONArray().apply { c.tagRepository.observeTags(ref).first().forEach { put(JSONObject().put("id", it.id).put("name", it.name)) } })
            .put("links", JSONArray().apply {
                links.forEach { e -> put(entry(e.ref, e.title, e.subtitle).put("label", labels[e.ref]?.wording)) }
            })
            .apply { if (ref.type == ItemType.BOOK && ref.id != 0L) put("chapters", chapters(ref.id)) }
            .put("images", more.images(ref))
            .put("revision", more.revision(ref))
    }

    private suspend fun chapters(bookId: Long) = JSONArray().apply {
        c.bookRepository.observeChapters(bookId).first().forEach {
            put(JSONObject().put("id", it.id).put("title", it.title).put("readCount", it.readCount).put("internalized", it.internalized))
        }
    }

    /** The item's editable fields, as [schema] names them; for id 0, a new item's. Null when it is gone. */
    private suspend fun fields(ref: ItemRef): JSONObject? {
        val id = ref.id
        val o = JSONObject()
        when (ref.type) {
            ItemType.DECISION -> return decisions.fields(id)
            ItemType.TASK -> {
                val t = if (id == 0L) TaskEntity(title = "") else c.taskRepository.get(id) ?: return null
                o.put("title", t.title).put("description", t.description).put("dueDate", t.dueDate?.toString()).put("priority", t.priority.name)
                    .put("completed", t.completed).put("recurrenceType", t.recurrenceType?.name ?: "")
                    .put("weekdays", t.weekdays).put("dayOfMonth", t.dayOfMonth).put("intervalDays", t.intervalDays)
                    .put("checklist", JSONArray().apply { if (id != 0L) c.taskRepository.checklist(id).forEach { put(JSONObject().put("text", it.text).put("done", it.done)) } })
            }
            ItemType.HABIT -> {
                val h = if (id == 0L) HabitEntity(name = "") else c.habitRepository.get(id) ?: return null
                o.put("name", h.name).put("notes", h.notes).put("category", h.category.name).put("priority", h.priority.name)
                    .put("recurrenceType", h.recurrenceType.name).put("weekdays", h.weekdays).put("dayOfMonth", h.dayOfMonth)
                    .put("intervalDays", h.intervalDays).put("startDate", h.startDate.toString()).put("recordTime", h.recordTime).put("targetMinutes", h.targetMinutes)
            }
            ItemType.PLAN -> {
                val p = if (id == 0L) PlanEntity(title = "") else c.planRepository.get(id) ?: return null
                o.put("title", p.title).put("description", p.description).put("priority", p.priority.name).put("parentId", p.parentId).put("completed", p.completed)
            }
            ItemType.NOTE -> {
                val n = if (id == 0L) NoteEntity() else c.noteRepository.get(id) ?: return null
                o.put("title", n.title).put("body", n.body).put("priority", n.priority.name)
                    .put("list", JSONArray(if (id == 0L) emptyList() else c.noteRepository.listItems(id).map { it.text }))
            }
            ItemType.BOOK -> {
                val b = if (id == 0L) BookEntity(title = "") else c.bookRepository.get(id) ?: return null
                o.put("title", b.title).put("author", b.author).put("description", b.description).put("priority", b.priority.name)
                    .put("readCount", b.readCount).put("internalized", b.internalized)
            }
            ItemType.QUOTE -> {
                val q = if (id == 0L) QuoteEntity(text = "") else c.quoteRepository.get(id) ?: return null
                o.put("text", q.text).put("author", q.author).put("source", q.source).put("priority", q.priority.name)
            }
            ItemType.BLOCK -> {
                val b = if (id == 0L) BlockEntity(title = "", startMinute = 9 * 60, endMinute = 10 * 60, scheduleId = c.scheduleRepository.activeId() ?: 1)
                else c.blockRepository.get(id) ?: return null
                o.put("title", b.title).put("startMinute", b.startMinute).put("endMinute", b.endMinute).put("notes", b.notes).put("scheduleId", b.scheduleId.toString())
            }
            ItemType.PERSON -> {
                val p = if (id == 0L) PersonEntity() else c.personRepository.get(id) ?: return null
                val lists = if (id == 0L) PersonLists() else c.personRepository.lists(id)
                o.put("name", p.name).put("bio", p.bio).put("priority", p.priority.name)
                    .put("profiles", JSONArray(lists.profiles)).put("items", JSONArray(lists.items))
            }
            ItemType.IDEA -> {
                val i = if (id == 0L) IdeaEntity(title = "") else c.ideaRepository.get(id) ?: return null
                o.put("title", i.title).put("body", i.body).put("kind", i.kind.name).put("parentId", i.parentId).put("priority", i.priority.name)
                    .put("starred", i.starredAt != null)
                    .put("list", JSONArray(if (id == 0L) emptyList() else c.ideaRepository.listItems(id).map { it.text }))
            }
            ItemType.CHAPTER -> {
                val ch = c.bookRepository.observeChapter(id).first() ?: return null
                o.put("title", ch.title).put("bookId", ch.bookId).put("readCount", ch.readCount).put("internalized", ch.internalized)
            }
        }
        return o
    }

    // Writing.

    /** Saves [body]'s `fields` as item [ref] (id 0: a new one); returns its id, and a warning when something was held back. */
    private suspend fun save(ref: ItemRef, body: JSONObject): JSONObject {
        val f = body.optJSONObject("fields") ?: throw Invalid("Nothing to save", 400)
        val id = ref.id
        var warning: String? = null
        val saved: Long = when (ref.type) {
            ItemType.DECISION -> decisions.save(id, f)
            ItemType.TASK -> {
                val stored = if (id == 0L) TaskEntity(title = "") else c.taskRepository.get(id) ?: gone()
                val title = f.text("title").ifBlank { throw Invalid("A title is required") }
                val recurrence = f.optString("recurrenceType").takeIf { it.isNotEmpty() }?.let { enumOf<RecurrenceType>(it) }
                val due = f.date("dueDate")
                if (recurrence != null && due == null) throw Invalid("A repeating task needs a due date")
                recurrenceError(recurrence, f.optInt("weekdays"), f.optString("dayOfMonth"), f.optString("intervalDays"))?.let { throw Invalid(it) }
                val task = stored.copy(
                    title = title, description = f.text("description"), dueDate = due, priority = f.priority(),
                    completed = f.optBoolean("completed"), recurrenceType = recurrence, weekdays = f.optInt("weekdays"),
                    dayOfMonth = f.optInt("dayOfMonth", 1), intervalDays = f.optInt("intervalDays", 2),
                )
                val checklist = f.optJSONArray("checklist").objects().mapNotNull { o ->
                    o.optString("text").trim().takeIf { it.isNotEmpty() }?.let { ChecklistItemEntity(taskId = id, position = 0, text = it, done = o.optBoolean("done")) }
                }
                c.taskRepository.save(task, checklist, if (id == 0L) emptyList() else c.reminderRepository.times(ref))
            }
            ItemType.HABIT -> {
                val stored = if (id == 0L) HabitEntity(name = "") else c.habitRepository.get(id) ?: gone()
                val name = f.text("name").ifBlank { throw Invalid("A name is required") }
                val recurrence = enumOf<RecurrenceType>(f.optString("recurrenceType", "DAILY"))
                recurrenceError(recurrence, f.optInt("weekdays"), f.optString("dayOfMonth"), f.optString("intervalDays"))?.let { throw Invalid(it) }
                c.habitRepository.save(
                    stored.copy(
                        name = name, notes = f.text("notes"), category = enumOf<HabitCategory>(f.optString("category", "POSITIVE")), priority = f.priority(),
                        recurrenceType = recurrence, weekdays = f.optInt("weekdays"), dayOfMonth = f.optInt("dayOfMonth", 1), intervalDays = f.optInt("intervalDays", 2),
                        startDate = f.date("startDate") ?: stored.startDate, recordTime = f.optBoolean("recordTime"),
                        targetMinutes = if (f.isNull("targetMinutes")) null else f.optInt("targetMinutes").takeIf { it > 0 },
                    ),
                )
            }
            ItemType.PLAN -> {
                val stored = if (id == 0L) PlanEntity(title = "") else c.planRepository.get(id) ?: gone()
                val title = f.text("title").ifBlank { throw Invalid("A title is required") }
                val parent = f.id("parentId")
                val saved = c.planRepository.save(stored.copy(title = title, description = f.text("description"), priority = f.priority(), parentId = parent))
                val completed = f.optBoolean("completed")
                if (completed != stored.completed) {
                    if (completed) {
                        val open = c.planRepository.complete(saved)
                        if (open > 0) warning = "It has $open open ${if (open == 1) "subplan" else "subplans"}, so it wasn't completed."
                        if (open < 0) warning = com.example.xcommandcenter.data.repository.PlanRepository.DEFAULT_PLAN
                    } else c.planRepository.reopen(saved)
                }
                saved
            }
            ItemType.NOTE -> {
                val stored = if (id == 0L) NoteEntity() else c.noteRepository.get(id) ?: gone()
                val title = f.text("title")
                val text = f.text("body")
                val list = f.optJSONArray("list").strings()
                if (title.isEmpty() && text.isEmpty() && list.isEmpty()) throw Invalid("Write something first")
                c.noteRepository.save(stored.copy(title = title, body = text, priority = f.priority()), list.map { NoteListItemEntity(noteId = id, position = 0, text = it) })
            }
            ItemType.BOOK -> {
                val stored = if (id == 0L) BookEntity(title = "") else c.bookRepository.get(id) ?: gone()
                val title = f.text("title").ifBlank { throw Invalid("A title is required") }
                c.bookRepository.save(
                    stored.copy(
                        title = title, author = f.text("author"), description = f.text("description"), priority = f.priority(),
                        readCount = f.optInt("readCount", stored.readCount).coerceAtLeast(0), internalized = f.optBoolean("internalized"),
                    ),
                )
            }
            ItemType.QUOTE -> {
                val stored = if (id == 0L) QuoteEntity(text = "") else c.quoteRepository.get(id) ?: gone()
                val text = f.text("text").ifBlank { throw Invalid("The quote text is required") }
                c.quoteRepository.save(stored.copy(text = text, author = f.text("author"), source = f.text("source"), priority = f.priority()))
            }
            ItemType.BLOCK -> {
                val stored = if (id == 0L) BlockEntity(title = "", startMinute = 0, endMinute = 60) else c.blockRepository.get(id) ?: gone()
                val title = f.text("title").ifBlank { throw Invalid("A title is required") }
                val start = f.optInt("startMinute", -1)
                // Midnight as an end is the end of the day.
                val end = f.optInt("endMinute", -1).let { if (it == 0) DAY else it }
                if (start !in 0 until DAY || end !in 1..DAY) throw Invalid("Give a start and an end time")
                if (end <= start) throw Invalid("The end must be after the start")
                val schedule = f.optString("scheduleId").toLongOrNull()?.takeIf { s -> c.scheduleRepository.schedules.first().any { it.id == s } }
                    ?: stored.scheduleId.takeIf { id != 0L } ?: c.scheduleRepository.activeId() ?: 1
                c.blockRepository.save(stored.copy(title = title, startMinute = start, endMinute = end, notes = f.text("notes"), scheduleId = schedule))
            }
            ItemType.PERSON -> {
                val stored = if (id == 0L) PersonEntity() else c.personRepository.get(id) ?: gone()
                val name = f.text("name").ifBlank { throw Invalid("The name is required") }
                c.personRepository.save(stored.copy(name = name, bio = f.text("bio"), priority = f.priority()), PersonLists(f.optJSONArray("profiles").strings(), f.optJSONArray("items").strings()))
            }
            ItemType.IDEA -> {
                val stored = if (id == 0L) IdeaEntity(title = "") else c.ideaRepository.get(id) ?: gone()
                val title = f.text("title").ifBlank { throw Invalid("Write the idea first") }
                val saved = c.ideaRepository.save(
                    stored.copy(title = title, body = f.text("body"), kind = enumOf<IdeaKind>(f.optString("kind", "IDEA")), parentId = f.id("parentId"), priority = f.priority()),
                    f.optJSONArray("list").strings().map { IdeaListItemEntity(ideaId = id, position = 0, text = it) },
                )
                val starred = f.optBoolean("starred")
                if (starred != (stored.starredAt != null)) c.ideaRepository.setStarred(saved, starred)
                saved
            }
            ItemType.CHAPTER -> {
                val ch = c.bookRepository.observeChapter(id).first() ?: gone()
                c.bookRepository.renameChapter(ch, f.text("title").ifBlank { throw Invalid("A title is required") })
                id
            }
        }
        if (id == 0L) {
            // Added from another item, as a task from its plan.
            body.optString("linkTo").takeIf { it.isNotEmpty() }?.let(com.example.xcommandcenter.ui.navigation.Routes::parseRef)?.let { c.linkRepository.link(ItemRef(ref.type, saved), it) }
        }
        return JSONObject().put("id", saved).put("warning", warning)
    }

    private suspend fun delete(ref: ItemRef): JSONObject {
        when (ref.type) {
            ItemType.TASK -> c.taskRepository.delete(ref.id)
            ItemType.HABIT -> c.habitRepository.delete(ref.id)
            ItemType.PLAN -> if (!c.planRepository.delete(ref.id)) throw Invalid(com.example.xcommandcenter.data.repository.PlanRepository.DEFAULT_PLAN)
            ItemType.NOTE -> c.noteRepository.delete(ref.id)
            ItemType.BOOK -> c.bookRepository.delete(ref.id)
            ItemType.QUOTE -> c.quoteRepository.delete(ref.id)
            ItemType.BLOCK -> c.blockRepository.delete(ref.id)
            ItemType.PERSON -> c.personRepository.delete(ref.id)
            ItemType.IDEA -> c.ideaRepository.delete(ref.id)
            ItemType.DECISION -> c.decisionRepository.delete(ref.id)
            ItemType.CHAPTER -> c.bookRepository.deleteChapter(ref.id)
        }
        return JSONObject().put("ok", true)
    }

    private suspend fun itemAction(ref: ItemRef, rest: List<String>, r: Request): Response {
        val action = rest[0]
        return when {
            action == "check" && r.method == "POST" -> ok(check(ref, body(r)))
            action == "tags" && r.method == "POST" -> {
                val name = body(r).optString("name").removePrefix("#").trim().take(30).ifEmpty { throw Invalid("Name the tag") }
                c.tagRepository.add(ref, name)
                ok(JSONObject().put("ok", true))
            }
            action == "tags" && r.method == "DELETE" && rest.size == 2 -> {
                c.tagRepository.remove(ref, rest[1].toLongOrNull() ?: throw Invalid("Bad tag", 400))
                ok(JSONObject().put("ok", true))
            }
            action == "links" && r.method == "POST" -> {
                val b = body(r)
                val other = ItemRef(type(b.optString("type")), b.optLong("id"))
                if (other == ref) throw Invalid("An item can't be linked to itself")
                c.linkRepository.link(ref, other)
                ok(JSONObject().put("ok", true))
            }
            action == "links" && r.method == "DELETE" && rest.size == 3 -> {
                c.linkRepository.unlink(ref, ItemRef(type(rest[1]), rest[2].toLongOrNull() ?: throw Invalid("Bad id", 400)))
                ok(JSONObject().put("ok", true))
            }
            action == "images" && r.method == "POST" && rest.size == 1 -> ok(more.addImage(ref, r.body))
            action == "images" && r.method == "DELETE" && rest.size == 2 -> ok(more.removeImage(ref, rest[1].toLongOrNull() ?: throw Invalid("Bad image", 400)))
            action == "revision" && r.method == "POST" -> ok(more.setRevision(ref, body(r)))
            ref.type == ItemType.DECISION && action in setOf("decide", "reviewed", "revisit", "notes") ->
                ok(decisions.action(ref.id, rest, r.method, if (r.method == "POST") body(r) else JSONObject()))
            action == "chapters" && r.method == "POST" && ref.type == ItemType.BOOK -> {
                val title = body(r).optString("title").trim().ifEmpty { throw Invalid("Name the chapter") }
                ok(JSONObject().put("id", c.bookRepository.addChapter(ref.id, title)))
            }
            else -> throw Invalid("Not found", 404)
        }
    }

    /** Ticks a task, plan or habit (today) as its card's box does. A plan with open subplans is completed with them only when [body] says `all`. */
    private suspend fun check(ref: ItemRef, body: JSONObject): JSONObject {
        val on = body.optBoolean("checked")
        when (ref.type) {
            ItemType.TASK -> c.itemCardSource.setTaskCompleted(ref.id, on)
            ItemType.PLAN -> if (!on) c.itemCardSource.reopenPlan(ref.id) else if (body.optBoolean("all")) c.itemCardSource.completePlanWithSubplans(ref.id) else {
                val open = c.itemCardSource.completePlan(ref.id)
                if (open > 0) return JSONObject().put("open", open)
            }
            ItemType.HABIT -> c.itemCardSource.toggleHabitToday(ref.id)
            else -> throw Invalid("That can't be ticked")
        }
        return JSONObject().put("ok", true)
    }

    /**
     * Puts idea or plan [id] under `parentId` (none: the top level), just before its sibling `before` (none: last),
     * as dragging does on the phone. A move into its own subtree is refused by the repository.
     */
    private suspend fun move(type: ItemType, id: Long, b: JSONObject): JSONObject {
        val parent = b.id("parentId")
        val before = b.id("before")
        fun place(siblings: List<Long>): List<Long> {
            val rest = siblings.filter { it != id }
            val at = before?.let { rest.indexOf(it) }?.takeIf { it >= 0 } ?: rest.size
            return rest.take(at) + id + rest.drop(at)
        }
        when (type) {
            ItemType.IDEA -> {
                val idea = c.ideaRepository.get(id) ?: gone()
                if (idea.parentId != parent) c.ideaRepository.save(idea.copy(parentId = parent))
                c.ideaRepository.reorder(place(c.ideaRepository.observeAll().first().filter { it.parentId == parent }.map { it.id }))
            }
            ItemType.PLAN -> {
                val plan = c.planRepository.get(id) ?: gone()
                if (plan.parentId != parent) c.planRepository.save(plan.copy(parentId = parent))
                c.planRepository.reorder(place(c.planRepository.observeAll().first().filter { it.parentId == parent }.map { it.id }))
            }
            else -> throw Invalid("Only ideas and plans are moved this way")
        }
        return JSONObject().put("ok", true)
    }

    /** The Schedule tab's schedules: which is on show, automatic switching by weekday, and adding, renaming, copying and deleting. */
    private suspend fun schedule(action: String, b: JSONObject): JSONObject {
        val s = c.scheduleRepository
        val id = b.optLong("id")
        val known = s.schedules.first()
        fun exists() { if (known.none { it.id == id }) gone() }
        fun name() = b.optString("name").trim().take(40).ifEmpty { throw Invalid("Name the schedule") }
        when (action) {
            "select" -> { exists(); s.select(id) }
            "automatic" -> s.setAutomatic(b.optBoolean("on"))
            "days" -> { exists(); s.setDays(id, b.optInt("days") and 0x7F) }
            "create" -> s.create(name())
            "rename" -> { exists(); s.rename(id, name()) }
            "duplicate" -> { exists(); s.duplicate(id, name()) }
            "delete" -> { exists(); if (known.size <= 1) throw Invalid("The last schedule can't be deleted"); s.delete(id) }
            else -> throw Invalid("Not found", 404)
        }
        return JSONObject().put("ok", true)
    }

    private suspend fun chapterAction(id: Long, action: String, r: Request): Response {
        val ch = c.bookRepository.observeChapter(id).first() ?: gone()
        val b = if (r.method == "GET") JSONObject() else body(r)
        when {
            action == "rename" -> c.bookRepository.renameChapter(ch, b.optString("title").trim().ifEmpty { throw Invalid("Name the chapter") })
            action == "move" -> c.bookRepository.moveChapter(id, b.optInt("offset"))
            action == "read" -> if (b.optInt("delta") == 0) c.bookRepository.clearReadCount(id) else c.bookRepository.addReadCount(id, b.optInt("delta"))
            action == "internalized" -> c.bookRepository.setInternalized(id, b.optBoolean("internalized"))
            action == "delete" -> c.bookRepository.deleteChapter(id)
            else -> throw Invalid("Not found", 404)
        }
        return ok(JSONObject().put("ok", true))
    }

    // The fields of each kind of item, for the browser's forms.

    private suspend fun schema(): JSONObject {
        fun field(key: String, label: String, kind: String, vararg more: Pair<String, Any?>) =
            JSONObject().put("key", key).put("label", label).put("kind", kind).apply { more.forEach { (k, v) -> put(k, v) } }
        fun options(vararg pairs: Pair<String, String>) = JSONArray().apply { pairs.forEach { (v, l) -> put(JSONObject().put("value", v).put("label", l)) } }
        val priority = field("priority", "Priority", "enum", "options" to options(*Priority.entries.map { it.name to it.label }.toTypedArray()))
        val recurrence = RecurrenceType.entries.map { it.name to it.label }
        fun repeatFields(none: Boolean) = listOf(
            field("recurrenceType", "Repeats", "enum", "options" to options(*((if (none) listOf("" to "Doesn't repeat") else emptyList()) + recurrence).toTypedArray())),
            field("weekdays", "On", "weekdays", "showIf" to JSONObject().put("recurrenceType", JSONArray(listOf("WEEKLY", "EVERY_N_WEEKS")))),
            field("dayOfMonth", "Day of month", "int", "showIf" to JSONObject().put("recurrenceType", JSONArray(listOf("MONTHLY", "EVERY_N_MONTHS")))),
            field("intervalDays", "Every N", "int", "showIf" to JSONObject().put("recurrenceType", JSONArray(listOf("EVERY_N_DAYS", "EVERY_N_WEEKS", "EVERY_N_MONTHS")))),
        )
        val schedules = c.scheduleRepository.schedules.first()
        val byType = mapOf(
            ItemType.TASK to listOf(
                field("title", "Title", "text", "required" to true), field("description", "Description", "multiline"),
                field("dueDate", "Due date", "date"), priority, field("completed", "Completed", "bool"),
            ) + repeatFields(true) + field("checklist", "Checklist", "checklist"),
            ItemType.HABIT to listOf(
                field("name", "Name", "text", "required" to true), field("notes", "Notes", "multiline"),
                field("category", "Kind", "enum", "options" to options(*HabitCategory.entries.map { it.name to it.label }.toTypedArray())), priority,
            ) + repeatFields(false) + listOf(
                field("startDate", "Starts", "date"), field("recordTime", "Record time taken", "bool"),
                field("targetMinutes", "Target minutes", "int", "showIf" to JSONObject().put("recordTime", JSONArray(listOf(true)))),
            ),
            ItemType.PLAN to listOf(
                field("title", "Title", "text", "required" to true), field("description", "Description", "multiline"), priority,
                field("parentId", "Parent plan", "parent"), field("completed", "Completed", "bool"),
            ),
            ItemType.NOTE to listOf(field("title", "Title", "text"), field("body", "Note", "multiline"), priority, field("list", "List", "lines")),
            ItemType.BOOK to listOf(
                field("title", "Title", "text", "required" to true), field("author", "Author", "text"), field("description", "Description", "multiline"),
                priority, field("readCount", "Times read", "int"), field("internalized", "Book done", "bool"),
            ),
            ItemType.QUOTE to listOf(field("text", "Quote", "multiline", "required" to true), field("author", "Author", "text"), field("source", "Source", "text"), priority),
            ItemType.BLOCK to listOf(
                field("title", "Title", "text", "required" to true), field("startMinute", "Starts", "time"), field("endMinute", "Ends", "time"),
                field("notes", "Notes", "multiline"),
                field("scheduleId", "Schedule", "enum", "options" to options(*schedules.map { it.id.toString() to it.name }.toTypedArray())),
            ),
            ItemType.PERSON to listOf(
                field("name", "Name", "text", "required" to true), field("bio", "About", "multiline"), priority,
                field("profiles", "Profiles (links)", "lines"), field("items", "Items (ideas, videos, posts)", "lines"),
            ),
            ItemType.IDEA to listOf(
                field("title", "Idea", "text", "required" to true), field("body", "Explanation", "multiline"),
                field("kind", "Kind", "enum", "options" to options(*IdeaKind.entries.map { it.name to it.label }.toTypedArray())),
                field("parentId", "Under", "parent"), priority, field("starred", "Starred", "bool"), field("list", "List", "lines"),
            ),
        )
        return JSONObject().apply { byType.forEach { (t, fs) -> put(t.name, JSONArray(fs)) } }
    }

    // Helpers.

    private fun ok(o: JSONObject) = Response.json(o.toString())

    private fun body(r: Request): JSONObject = runCatching { JSONObject(r.text.ifBlank { "{}" }) }.getOrElse { throw Invalid("Bad JSON", 400) }

    private fun type(name: String): ItemType = ItemType.entries.firstOrNull { it.name == name.uppercase() } ?: throw Invalid("No such tab", 404)

    private fun gone(): Nothing = throw Invalid("It is no longer there.", 404)

    private fun JSONObject.text(key: String) = optString(key).trim()

    private fun JSONObject.date(key: String): LocalDate? =
        if (isNull(key)) null else optString(key).takeIf { it.isNotBlank() }?.let { runCatching { LocalDate.parse(it) }.getOrElse { throw Invalid("Not a date: $it") } }

    private fun JSONObject.id(key: String): Long? = if (isNull(key)) null else optLong(key).takeIf { it > 0 }

    private fun JSONObject.priority(): Priority = enumOf(optString("priority", "MEDIUM"))

    private inline fun <reified E : Enum<E>> enumOf(name: String): E =
        enumValues<E>().firstOrNull { it.name == name } ?: throw Invalid("Not a choice: $name")

    private fun JSONArray?.strings(): List<String> =
        if (this == null) emptyList() else (0 until length()).map { optString(it).trim() }.filter { it.isNotEmpty() }

    private fun JSONArray?.objects(): List<JSONObject> =
        if (this == null) emptyList() else (0 until length()).mapNotNull { optJSONObject(it) }

    companion object {
        const val COOKIE = "me_desktop"
        private const val DAY = 24 * 60
        private const val CSP = "default-src 'self'; img-src 'self' data:; style-src 'self'; script-src 'self'; frame-ancestors 'none'; base-uri 'none'; form-action 'self'"

        /** "Chrome on Windows": enough to tell paired browsers apart in Settings. */
        fun browserName(agent: String): String {
            val browser = when {
                "Edg/" in agent -> "Edge"
                "OPR/" in agent -> "Opera"
                "Firefox/" in agent -> "Firefox"
                "Chrome/" in agent -> "Chrome"
                "Safari/" in agent -> "Safari"
                else -> "A browser"
            }
            val system = when {
                "Windows" in agent -> "Windows"
                "Mac OS X" in agent || "Macintosh" in agent -> "Mac"
                "CrOS" in agent -> "ChromeOS"
                "Linux" in agent -> "Linux"
                else -> null
            }
            return if (system == null) browser else "$browser on $system"
        }
    }
}
