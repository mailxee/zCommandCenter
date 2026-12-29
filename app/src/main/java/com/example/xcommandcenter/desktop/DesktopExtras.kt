package com.example.xcommandcenter.desktop

import android.net.Uri
import com.example.xcommandcenter.AppContainer
import com.example.xcommandcenter.data.repository.ImageRepository
import com.example.xcommandcenter.data.repository.RevisionRepository
import com.example.xcommandcenter.data.web.WebSnapshot
import com.example.xcommandcenter.domain.ItemRef
import com.example.xcommandcenter.domain.ItemType
import com.example.xcommandcenter.domain.Spaced
import kotlinx.coroutines.flow.first
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.time.LocalDate
import java.time.ZoneId

/**
 * Desktop access step (c) (§2.103): the images of people, ideas and notes, revising, and the map. The map is the
 * website's viewer (the same map code as the phone), served by the phone with the phone's own copy.
 */
internal class DesktopExtras(
    private val c: AppContainer,
    private val changedAt: () -> Long,
    private val asset: (String) -> ByteArray?,
    private val cache: File,
) {
    // Images.

    /** What item [ref] shows of its images: each one's id and file, and whether there is a folder to add to. */
    suspend fun images(ref: ItemRef): JSONObject? {
        if (ref.type !in IMAGE_OWNERS || ref.id == 0L) return null
        return JSONObject()
            .put("folder", c.imageRepository.hasFolder())
            .put("list", JSONArray().apply { c.imageRepository.observeFor(ref).first().forEach { put(JSONObject().put("id", it.id).put("name", it.fileName)) } })
    }

    /** Image [name] as JPEG, at most [size] pixels on its longest side; only a file an item names is ever served. */
    suspend fun image(name: String, size: Int): Response {
        if (!ImageRepository.OURS.matches(name) || name !in c.imageRepository.keptNames()) return Response.text(404, "No such image")
        val bytes = c.imageRepository.webJpeg(name, size.coerceIn(64, 2048)) ?: return Response.text(404, "The image isn't in the images folder")
        return Response(200, "image/jpeg", bytes, mapOf("Cache-Control" to "private, max-age=3600"))
    }

    /** Adds the picture in [bytes] to [ref], shrunk as on the phone. */
    suspend fun addImage(ref: ItemRef, bytes: ByteArray): JSONObject {
        if (ref.type !in IMAGE_OWNERS) throw DesktopApi.Invalid("Only people, ideas and notes have images")
        if (bytes.isEmpty()) throw DesktopApi.Invalid("No picture was sent")
        if (!c.imageRepository.hasFolder()) throw DesktopApi.Invalid("Choose the images folder on the phone first: Settings › Data › Images folder.")
        val file = File.createTempFile("desktop-", ".img", cache)
        try {
            file.writeBytes(bytes)
            val image = try {
                c.imageRepository.add(ref, Uri.fromFile(file))
            } catch (e: ImageRepository.ImageException) {
                throw DesktopApi.Invalid(e.message ?: "The picture couldn't be added")
            }
            return JSONObject().put("id", image.id).put("name", image.fileName)
        } finally {
            file.delete()
        }
    }

    /** Puts image [imageId] of [ref] in the recycle bin, as the phone's viewer does. */
    suspend fun removeImage(ref: ItemRef, imageId: Long): JSONObject {
        if (c.imageRepository.observeFor(ref).first().none { it.id == imageId }) throw DesktopApi.Invalid("No such image", 404)
        c.recycleBin.keepImage(imageId, ref)
        return JSONObject().put("ok", true)
    }

    // Revising (§2.86).

    /** Whether [ref] is a revision set of its own, for its page. */
    suspend fun revision(ref: ItemRef): JSONObject? {
        if (ref.type != ItemType.IDEA && ref.type != ItemType.NOTE || ref.id == 0L) return null
        val set = c.revisionRepository.observeSetFor(ref).first()
        return JSONObject().put("set", set?.id).put("below", set?.includeBelow ?: true)
            .put("countBelow", if (ref.type == ItemType.IDEA) c.revisionRepository.countFor(ref, true) else 1)
    }

    suspend fun setRevision(ref: ItemRef, b: JSONObject): JSONObject {
        if (ref.type != ItemType.IDEA && ref.type != ItemType.NOTE) throw DesktopApi.Invalid("Only ideas and notes are revised")
        val set = c.revisionRepository.observeSetFor(ref).first()
        if (b.optBoolean("on")) {
            if (set == null) c.revisionRepository.addSet(ref, b.optBoolean("below", true))
        } else if (set != null) c.revisionRepository.removeSet(set.id)
        return JSONObject().put("ok", true)
    }

    /** The Revise tab: today's review and every set. */
    suspend fun reviseHome(): JSONObject {
        val r = c.revisionRepository
        r.sync()
        val today = r.observeToday().first()
        return JSONObject()
            .put("today", JSONObject().put("due", today.due).put("new", today.new).put("reviewed", today.reviewedToday).put("streak", today.streak))
            .put("perDay", r.newPerDay.first())
            .put("sets", JSONArray().apply {
                r.observeSets().first().forEach { s ->
                    put(
                        JSONObject().put("id", s.set.id).put("type", s.set.type.name).put("itemId", s.set.itemId).put("title", s.title)
                            .put("kind", s.kind?.label).put("count", s.count).put("due", s.due).put("new", s.new)
                            .put("revised", s.revised.toDouble()).put("lastReviewed", s.lastReviewed),
                    )
                }
            })
    }

    /** Set [id] as a tree to read, with where each place stands (revised today, due). */
    suspend fun reviseSet(id: Long): JSONObject {
        val r = c.revisionRepository
        val tree = (if (id < 0) r.ideaTree(-id) else r.tree(id)) ?: throw DesktopApi.Invalid("That set is no longer there", 404)
        val cards = r.observeCards().first().associateBy { ItemRef(it.type, it.itemId) }
        val start = LocalDate.now().atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
        val end = start + DAY
        return JSONObject().put("root", tree.root).put("order", JSONArray(tree.order)).put("nodes", JSONObject().apply {
            tree.nodes.values.forEach { n ->
                val card = n.ref?.let { cards[it] }
                put(n.key, node(n).put("revised", (card?.lastReviewed ?: 0) >= start).put("due", card?.due != null && card.due <= end))
            }
        })
    }

    /** Today's review (or set [setId]'s): each card with what Recall shows after Show answer, and what each rating leads to. */
    suspend fun reviseQueue(setId: Long?): JSONObject {
        val r = c.revisionRepository
        val refs = r.queue(setId)
        val trees = r.setIds().mapNotNull { r.tree(it) }
        return JSONObject().put("cards", JSONArray().apply {
            refs.forEach { ref ->
                val tree = trees.firstOrNull { it.keyOf(ref) != null } ?: return@forEach
                val n = tree.node(tree.keyOf(ref)!!)
                val path = generateSequence(n.parent) { tree.node(it).parent }.map { tree.node(it).title }.toList().reversed()
                val card = r.card(ref)
                put(
                    node(n).put("path", JSONArray(path)).put("new", card?.due == null)
                        .put("children", JSONArray(n.children.map { tree.node(it).title }))
                        .put("preview", JSONObject().apply { Spaced.preview(card?.state ?: Spaced.State()).forEach { (k, v) -> put(k.name, v) } }),
                )
            }
        })
    }

    suspend fun rate(b: JSONObject): JSONObject {
        val ref = ItemRef(ItemType.entries.firstOrNull { it.name == b.optString("type") } ?: throw DesktopApi.Invalid("Bad type", 400), b.optLong("id"))
        val rating = Spaced.Rating.entries.firstOrNull { it.name == b.optString("rating") } ?: throw DesktopApi.Invalid("Bad rating", 400)
        c.revisionRepository.rate(ref, rating)
        return JSONObject().put("ok", true)
    }

    suspend fun setPerDay(b: JSONObject): JSONObject {
        val n = b.optInt("n")
        if (n !in PER_DAY) throw DesktopApi.Invalid("Choose one of ${PER_DAY.joinToString()}")
        c.revisionRepository.setNewPerDay(n)
        return JSONObject().put("ok", true)
    }

    private fun node(n: RevisionRepository.Node) = JSONObject()
        .put("key", n.key).put("type", n.ref?.type?.name).put("id", n.ref?.id).put("title", n.title).put("body", n.body)
        .put("list", JSONArray(n.list)).put("kind", n.kind?.label).put("parent", n.parent).put("children", JSONArray(n.children))

    // The map: the website's viewer, from assets/desktop/map/, reading the phone's copy (as it reads the Pi's).

    fun mapFile(name: String): Response {
        val file = name.ifEmpty { "index.html" }
        if (!MAP_FILE.matches(file)) return Response.text(404, "Not found")
        val bytes = asset("map/$file") ?: return Response.text(404, "Not found")
        val type = when (file.substringAfterLast('.')) {
            "html" -> "text/html; charset=utf-8"
            "mjs", "js" -> "text/javascript; charset=utf-8"
            "css" -> "text/css; charset=utf-8"
            "wasm" -> "application/wasm"
            else -> "application/octet-stream"
        }
        val headers = buildMap {
            put("Content-Security-Policy", MAP_CSP)
            // The program doesn't change between builds of the app; the browser may keep it.
            if (file != "index.html") put("Cache-Control", "private, max-age=86400")
        }
        return Response(200, type, bytes, headers)
    }

    suspend fun mapData(): Response = Response.json(WebSnapshot.encode(c.webCopy.snapshot()))

    fun mapStatus(): Response = Response.json(JSONObject().put("received", changedAt()).toString())

    companion object {
        val IMAGE_OWNERS = setOf(ItemType.PERSON, ItemType.IDEA, ItemType.NOTE)
        val PER_DAY = listOf(3, 5, 10, 20, 50)
        private const val DAY = 24 * 3600 * 1000L
        private val MAP_FILE = Regex("""^[a-z0-9.-]+\.(html|mjs|js|css|wasm)$""")

        /** The website's own policy for the viewer (zwaheed.com's _headers): WebAssembly, and the page's one import map, by hash. */
        const val MAP_CSP = "default-src 'self'; img-src 'self' data: blob:; style-src 'self' 'unsafe-inline'; " +
            "script-src 'self' 'wasm-unsafe-eval' 'sha256-wZge2qfTucAJfkmpmy1QzL+S2AMNbNlHurM7fhQcK0o='; object-src 'none'; base-uri 'self'; frame-ancestors 'none'"
    }
}
