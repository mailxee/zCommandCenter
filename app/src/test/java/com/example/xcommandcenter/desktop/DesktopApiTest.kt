package com.example.xcommandcenter.desktop

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.xcommandcenter.XCommandCenterApp
import com.example.xcommandcenter.data.entity.PlanEntity
import com.example.xcommandcenter.domain.ItemRef
import com.example.xcommandcenter.domain.ItemType
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Desktop access's API (§2.103): pairing, and editing through the app's own repositories. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class DesktopApiTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val c = (context as XCommandCenterApp).container
    private val api = DesktopApi(c, c.desktopAccess, { 1L }) { name -> runCatching { context.assets.open("desktop/$name").use { it.readBytes() } }.getOrNull() }
    private var cookie = ""

    private fun call(method: String, path: String, body: String? = null, xme: Boolean = true, query: Map<String, String> = emptyMap()): Response {
        val headers = buildMap {
            put("cookie", cookie)
            put("user-agent", "Mozilla/5.0 (Windows NT 10.0) Chrome/131 Safari/537.36")
            if (xme) put("x-me", "1")
        }
        return api.handle(Request(method, path, query, headers, body?.toByteArray() ?: ByteArray(0), null))
    }

    private fun json(r: Response) = JSONObject(r.body.decodeToString())

    @Before
    fun pair() {
        val code = c.desktopAccess.code.value
        val r = call("POST", "/api/pair", """{"code":"$code"}""")
        assertEquals(200, r.status)
        cookie = r.headers.getValue("Set-Cookie").substringBefore(';')
    }

    @Test
    fun aBrowserMustPairAndSendTheHeader() {
        val paired = cookie
        cookie = ""
        assertEquals(401, call("GET", "/api/state").status)
        cookie = "me_desktop=wrong"
        assertEquals(401, call("GET", "/api/state").status)
        assertEquals(401, call("POST", "/api/pair", """{"code":"000000"}""").status)
        cookie = paired
        assertEquals(200, call("GET", "/api/state").status)
        // A change without the header is refused, as a request from another site would be.
        assertEquals(403, call("PUT", "/api/item/TASK/0", """{"fields":{"title":"x"}}""", xme = false).status)
        val browsers = runBlocking { c.desktopAccess.browsers.first() }
        assertTrue(browsers.any { it.name == "Chrome on Windows" })
    }

    @Test
    fun wrongCodesDrawANewOne() {
        val code = c.desktopAccess.code.value
        repeat(DesktopAccess.MAX_TRIES) { call("POST", "/api/pair", """{"code":"x"}""") }
        assertNotEquals(code, c.desktopAccess.code.value)
    }

    @Test
    fun thePagesAreServedWithoutPairing() {
        cookie = ""
        val page = call("GET", "/")
        assertEquals(200, page.status)
        assertTrue(page.body.decodeToString().contains("app.js"))
        assertTrue(page.headers.getValue("Content-Security-Policy").contains("default-src 'self'"))
        assertEquals(200, call("GET", "/app.js").status)
        assertEquals(404, call("GET", "/secret").status)
    }

    @Test
    fun aTaskIsAddedEditedTickedAndDeleted() {
        val made = call("PUT", "/api/item/TASK/0", """{"fields":{"title":"  Buy milk ","description":"2 litres","priority":"HIGH","dueDate":"2026-12-31","checklist":[{"text":"shop","done":false},{"text":" ","done":false}]}}""")
        assertEquals(200, made.status)
        val id = json(made).getLong("id")
        val item = json(call("GET", "/api/item/TASK/$id")).getJSONObject("fields")
        assertEquals("Buy milk", item.getString("title"))
        assertEquals("2026-12-31", item.getString("dueDate"))
        assertEquals(1, item.getJSONArray("checklist").length())

        val listed = json(call("GET", "/api/list/TASK")).getJSONArray("items").objects().single { it.getLong("id") == id }
        assertEquals("HIGH", listed.getString("priority"))
        assertEquals(false, listed.getJSONObject("check").getBoolean("checked"))

        assertEquals(200, call("POST", "/api/item/TASK/$id/check", """{"checked":true}""").status)
        assertEquals(true, runBlocking { c.taskRepository.get(id)!!.completed })

        assertEquals(422, call("PUT", "/api/item/TASK/$id", """{"fields":{"title":""}}""").status)
        val repeating = call("PUT", "/api/item/TASK/$id", """{"fields":{"title":"Buy milk","recurrenceType":"DAILY"}}""")
        assertEquals("A repeating task needs a due date", json(repeating).getString("error"))

        assertEquals(200, call("DELETE", "/api/item/TASK/$id").status)
        assertNull(runBlocking { c.taskRepository.get(id) })
        assertTrue(runBlocking { c.recycleBin.entries.first().any { it.type == ItemType.TASK && it.itemId == id } })
    }

    @Test
    fun aTaskAddedFromAPlanIsLinkedAndListedUnderIt() {
        val plan = runBlocking { c.planRepository.save(PlanEntity(title = "Garden")) }
        val id = json(call("PUT", "/api/item/TASK/0", """{"fields":{"title":"Dig"},"linkTo":"PLAN:$plan"}""")).getLong("id")
        val list = json(call("GET", "/api/list/PLAN"))
        val row = list.getJSONArray("items").objects().single { it.getLong("id") == plan }
        assertEquals(listOf(id), row.getJSONArray("tasks").longs())
        assertEquals("Dig", list.getJSONObject("tasks").getJSONObject(id.toString()).getString("title"))
    }

    @Test
    fun aPlanWithOpenSubplansIsCompletedOnlyWithThem() {
        val parent = runBlocking { c.planRepository.save(PlanEntity(title = "Move")) }
        val child = runBlocking { c.planRepository.save(PlanEntity(title = "Pack", parentId = parent)) }
        assertEquals(1, json(call("POST", "/api/item/PLAN/$parent/check", """{"checked":true}""")).getInt("open"))
        assertEquals(false, runBlocking { c.planRepository.get(parent)!!.completed })
        call("POST", "/api/item/PLAN/$parent/check", """{"checked":true,"all":true}""")
        assertEquals(true, runBlocking { c.planRepository.get(child)!!.completed })
        // A plan can't go under its own subplan.
        assertEquals(422, call("PUT", "/api/item/PLAN/$parent", """{"fields":{"title":"Move","parentId":$child,"completed":true}}""").status)
    }

    @Test
    fun tagsLinksAndAnIdeasPlace() {
        val top = json(call("PUT", "/api/item/IDEA/0", """{"fields":{"title":"Health","kind":"VISION"}}""")).getLong("id")
        val under = json(call("PUT", "/api/item/IDEA/0", """{"fields":{"title":"Sleep","parentId":$top,"starred":true,"list":["8 hours"]}}""")).getLong("id")
        val idea = runBlocking { c.ideaRepository.get(under)!! }
        assertEquals(top, idea.parentId)
        assertNotNull(idea.starredAt)
        assertEquals(listOf("8 hours"), runBlocking { c.ideaRepository.listItems(under).map { it.text } })

        call("POST", "/api/item/IDEA/$under/tags", """{"name":"#rest"}""")
        val note = json(call("PUT", "/api/item/NOTE/0", """{"fields":{"body":"Read about sleep"}}""")).getLong("id")
        call("POST", "/api/item/IDEA/$under/links", """{"type":"NOTE","id":$note}""")
        val item = json(call("GET", "/api/item/IDEA/$under"))
        assertEquals("rest", item.getJSONArray("tags").getJSONObject(0).getString("name"))
        assertEquals(note, item.getJSONArray("links").getJSONObject(0).getLong("id"))
        val found = json(call("GET", "/api/search", query = mapOf("q" to "slee"))).getJSONArray("items").objects()
        assertTrue(found.any { it.getString("type") == "IDEA" && it.getLong("id") == under })

        val tagId = item.getJSONArray("tags").getJSONObject(0).getLong("id")
        call("DELETE", "/api/item/IDEA/$under/tags/$tagId")
        call("DELETE", "/api/item/IDEA/$under/links/NOTE/$note")
        val after = json(call("GET", "/api/item/IDEA/$under"))
        assertEquals(0, after.getJSONArray("tags").length())
        assertEquals(0, after.getJSONArray("links").length())
        assertTrue(runBlocking { c.linkRepository.observeLinked(ItemRef(ItemType.IDEA, under)).first().isEmpty() })
    }

    @Test
    fun blocksBooksAndPeople() {
        assertEquals("The end must be after the start", json(call("PUT", "/api/item/BLOCK/0", """{"fields":{"title":"Walk","startMinute":600,"endMinute":540}}""")).getString("error"))
        val block = json(call("PUT", "/api/item/BLOCK/0", """{"fields":{"title":"Walk","startMinute":420,"endMinute":0}}""")).getLong("id")
        assertEquals(24 * 60, runBlocking { c.blockRepository.get(block)!!.endMinute })

        val book = json(call("PUT", "/api/item/BOOK/0", """{"fields":{"title":"Deep Work","author":"Cal Newport"}}""")).getLong("id")
        val chapter = json(call("POST", "/api/item/BOOK/$book/chapters", """{"title":"Rule 1"}""")).getLong("id")
        call("POST", "/api/chapter/$chapter/read", """{"delta":1}""")
        call("POST", "/api/chapter/$chapter/rename", """{"title":"Work deeply"}""")
        val chapters = json(call("GET", "/api/item/BOOK/$book")).getJSONArray("chapters").objects()
        assertEquals("Work deeply", chapters.single().getString("title"))
        assertEquals(1, chapters.single().getInt("readCount"))

        val person = json(call("PUT", "/api/item/PERSON/0", """{"fields":{"name":"Ada","profiles":["https://example.org/ada"],"items":["Notes on the engine"]}}""")).getLong("id")
        val lists = runBlocking { c.personRepository.lists(person) }
        assertEquals(listOf("https://example.org/ada"), lists.profiles)
        assertEquals(listOf("Notes on the engine"), lists.items)
    }

    @Test
    fun theStateListsTheTabsAndTheirFields() {
        val state = json(call("GET", "/api/state"))
        val tabs = state.getJSONArray("tabs").objects().map { it.getString("type") }
        assertTrue("TASK" in tabs && "IDEA" in tabs)
        val taskFields = state.getJSONObject("schema").getJSONArray("TASK").objects().map { it.getString("key") }
        assertTrue("checklist" in taskFields && "recurrenceType" in taskFields)
    }

    private fun JSONArray.objects() = (0 until length()).map { getJSONObject(it) }
    private fun JSONArray.longs() = (0 until length()).map { getLong(it) }
}
