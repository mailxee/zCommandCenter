package com.example.xcommandcenter.data.web

import com.example.xcommandcenter.data.entity.ChapterBook
import com.example.xcommandcenter.data.entity.ItemIndexEntry
import com.example.xcommandcenter.data.entity.LinkEntity
import com.example.xcommandcenter.data.entity.LinkLabelEntity
import com.example.xcommandcenter.data.entity.PlanParent
import com.example.xcommandcenter.data.entity.TreeNode
import com.example.xcommandcenter.data.repository.ItemDetail
import com.example.xcommandcenter.data.repository.LinkGraph
import com.example.xcommandcenter.domain.AppMode
import com.example.xcommandcenter.domain.GraphLayout
import com.example.xcommandcenter.domain.IdeaKind
import com.example.xcommandcenter.domain.ItemRef
import com.example.xcommandcenter.domain.ItemType
import com.example.xcommandcenter.domain.LinkRoute
import com.example.xcommandcenter.domain.MapFilter
import com.example.xcommandcenter.domain.MapPositions
import com.example.xcommandcenter.domain.MapStyle
import com.example.xcommandcenter.domain.MapStyles
import com.example.xcommandcenter.domain.MapViews
import com.example.xcommandcenter.domain.TabModes
import com.example.xcommandcenter.domain.ThinkAnalysis
import com.example.xcommandcenter.domain.ThinkRoute
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import kotlinx.serialization.json.put

/**
 * What the web app shows, as the phone sends it to the Pi (§2.94): the rows the map is built
 * from, each item's explanation and list, and the map's settings as stored. The web app builds
 * the map from these with the phone's own code ([graph], [prefs]), so it looks the same.
 * Pure: both the phone and the web app compile this file.
 */
object WebSnapshot {
    const val FORMAT = 1

    /** Its name inside the backup the phone sends. */
    const val ENTRY = "web.json"

    /** The settings the web app reads, by their keys in the app's settings store. */
    object Keys {
        const val MODE = "app_mode"
        const val TAB_MODES = "tab_modes"
        const val ROUTE = "link_route"
        const val THINK_ROUTE = "think_route"
        const val HIDDEN_TYPES = "map_hidden_types"
        const val HIDDEN_LINKS = "map_hidden_links"
        const val LINE_STYLES = "map_line_styles"
        const val LINE_WIDTHS = "map_line_widths"
        const val POSITIONS = "map_positions"
        const val LAYOUTS = "map_layouts"
        const val VIEWS = "map_views"
        const val DETAILED = "map_detailed"

        val texts = setOf(MODE, TAB_MODES, ROUTE, THINK_ROUTE)
        val sets = setOf(HIDDEN_TYPES, HIDDEN_LINKS, LINE_STYLES, LINE_WIDTHS, POSITIONS, LAYOUTS, VIEWS, DETAILED)
    }

    class Data(
        /** When the phone made it, in milliseconds since 1970. */
        val made: Long,
        val appVersion: String,
        /** Settings by key: a text or a set of texts. */
        val texts: Map<String, String>,
        val sets: Map<String, Set<String>>,
        val index: List<ItemIndexEntry>,
        val links: List<LinkEntity>,
        val ideas: List<ThinkAnalysis.Idea>,
        val chapterBooks: List<ChapterBook>,
        val planParents: List<PlanParent>,
        val plans: List<TreeNode>,
        val kept: List<String>,
        val labels: List<LinkLabelEntity>,
        val explanations: Map<ItemRef, String>,
        val details: Map<ItemRef, ItemDetail>,
        /**
         * Who this copy is for (§2.101): "ME" or "PUBLIC" for the website's copies, null for the
         * Pi's full copy. Only items at that level or wider are in it.
         */
        val level: String? = null,
        /** Each item's pictures by file name, in order, for copies that carry them (§2.101). */
        val images: Map<ItemRef, List<String>> = emptyMap(),
    )

    /** The map's settings, read from the snapshot as the phone reads them from its store. */
    class Prefs(
        val mode: AppMode,
        val tabModes: TabModes,
        val filter: MapFilter,
        val styles: Map<AppMode, Map<ItemRef?, MapStyle>>,
        val positions: Map<String, Map<ItemRef, GraphLayout.Point>>,
        val views: Map<String, MapViews.View>,
        val detailed: Set<String>,
    )

    fun graph(d: Data): LinkGraph = LinkGraph.assemble(
        d.index, d.links, d.ideas, d.chapterBooks, d.planParents, d.plans,
        LinkRoute.parse(d.texts[Keys.ROUTE]), ThinkRoute.parse(d.texts[Keys.THINK_ROUTE]), d.kept, d.labels,
    )

    fun prefs(d: Data): Prefs = Prefs(
        mode = AppMode.entries.firstOrNull { it.name == d.texts[Keys.MODE] } ?: AppMode.DO,
        tabModes = TabModes.parse(d.texts[Keys.TAB_MODES]),
        filter = MapFilter(
            hiddenTypes = MapFilter.parseTypes(d.sets[Keys.HIDDEN_TYPES]),
            hiddenLinks = d.sets[Keys.HIDDEN_LINKS].orEmpty(),
            styles = MapFilter.parseStyles(d.sets[Keys.LINE_STYLES]),
            widths = MapFilter.parseWidths(d.sets[Keys.LINE_WIDTHS]),
        ),
        styles = MapStyles.parse(d.sets[Keys.LAYOUTS]),
        positions = MapPositions.parse(d.sets[Keys.POSITIONS]),
        views = MapViews.parse(d.sets[Keys.VIEWS]),
        detailed = d.sets[Keys.DETAILED].orEmpty(),
    )

    private fun ref(ref: ItemRef) = buildJsonArray { add(JsonPrimitive(ref.type.name)); add(JsonPrimitive(ref.id)) }

    private fun type(e: JsonElement): ItemType = ItemType.valueOf(e.jsonPrimitive.content)

    private fun text(e: JsonElement): String? = e.jsonPrimitive.contentOrNull

    private fun id(e: JsonElement): Long? = if (e is JsonNull) null else e.jsonPrimitive.long

    fun encode(d: Data): String = buildJsonObject {
        put("format", FORMAT)
        put("made", d.made)
        put("app", d.appVersion)
        put("texts", JsonObject(d.texts.mapValues { JsonPrimitive(it.value) }))
        put("sets", JsonObject(d.sets.mapValues { (_, v) -> JsonArray(v.sorted().map(::JsonPrimitive)) }))
        put("index", JsonArray(d.index.map { buildJsonArray { add(JsonPrimitive(it.type.name)); add(JsonPrimitive(it.id)); add(JsonPrimitive(it.title)); add(JsonPrimitive(it.subtitle)) } }))
        put("links", JsonArray(d.links.map {
            buildJsonArray {
                add(JsonPrimitive(it.id)); add(JsonPrimitive(it.aType.name)); add(JsonPrimitive(it.aId)); add(JsonPrimitive(it.bType.name)); add(JsonPrimitive(it.bId))
                add(JsonPrimitive(it.createdAt)); add(JsonPrimitive(it.labelId)); add(JsonPrimitive(it.labelFromA))
            }
        }))
        put("ideas", JsonArray(d.ideas.map { buildJsonArray { add(JsonPrimitive(it.id)); add(JsonPrimitive(it.parentId)); add(JsonPrimitive(it.kind.name)) } }))
        put("chapterBooks", JsonArray(d.chapterBooks.map { buildJsonArray { add(JsonPrimitive(it.chapterId)); add(JsonPrimitive(it.id)); add(JsonPrimitive(it.title)); add(JsonPrimitive(it.subtitle)) } }))
        put("planParents", JsonArray(d.planParents.map { buildJsonArray { add(JsonPrimitive(it.id)); add(JsonPrimitive(it.parentId)) } }))
        put("plans", JsonArray(d.plans.map { buildJsonArray { add(JsonPrimitive(it.id)); add(JsonPrimitive(it.parentId)); add(JsonPrimitive(it.sortOrder)) } }))
        put("kept", JsonArray(d.kept.map(::JsonPrimitive)))
        put("labels", JsonArray(d.labels.map {
            buildJsonArray { add(JsonPrimitive(it.id)); add(JsonPrimitive(it.key)); add(JsonPrimitive(it.forward)); add(JsonPrimitive(it.backward)); add(JsonPrimitive(it.sortOrder)) }
        }))
        put("explanations", JsonArray(d.explanations.map { (r, t) -> buildJsonArray { add(ref(r)); add(JsonPrimitive(t)) } }))
        put("details", JsonArray(d.details.map { (r, t) -> buildJsonArray { add(ref(r)); add(JsonPrimitive(t.explanation)); add(JsonArray(t.list.map(::JsonPrimitive))) } }))
        d.level?.let { put("level", it) }
        if (d.images.isNotEmpty()) put("images", JsonArray(d.images.map { (r, files) -> buildJsonArray { add(ref(r)); add(JsonArray(files.map(::JsonPrimitive))) } }))
    }.toString()

    /** Reads what [encode] wrote; throws [IllegalArgumentException] for anything else or a newer format. */
    fun decode(json: String): Data {
        val o = runCatching { Json.parseToJsonElement(json).jsonObject }.getOrElse { throw IllegalArgumentException("Not a snapshot", it) }
        val format = o["format"]?.jsonPrimitive?.int ?: throw IllegalArgumentException("Not a snapshot")
        require(format <= FORMAT) { "Made by a newer app" }
        fun rows(name: String) = o[name]?.jsonArray.orEmpty().map { it.jsonArray }
        fun refOf(e: JsonElement) = e.jsonArray.let { ItemRef(type(it[0]), it[1].jsonPrimitive.long) }
        return Data(
            made = o.getValue("made").jsonPrimitive.long,
            appVersion = o["app"]?.jsonPrimitive?.content.orEmpty(),
            texts = o["texts"]?.jsonObject.orEmpty().mapValues { it.value.jsonPrimitive.content },
            sets = o["sets"]?.jsonObject.orEmpty().mapValues { (_, v) -> v.jsonArray.map { it.jsonPrimitive.content }.toSet() },
            index = rows("index").map { ItemIndexEntry(type(it[0]), it[1].jsonPrimitive.long, it[2].jsonPrimitive.content, text(it[3])) },
            links = rows("links").map {
                LinkEntity(
                    id = it[0].jsonPrimitive.long, aType = type(it[1]), aId = it[2].jsonPrimitive.long, bType = type(it[3]), bId = it[4].jsonPrimitive.long,
                    createdAt = it[5].jsonPrimitive.long, labelId = id(it[6]), labelFromA = it[7].jsonPrimitive.booleanOrNull ?: true,
                )
            },
            ideas = rows("ideas").map { ThinkAnalysis.Idea(it[0].jsonPrimitive.long, id(it[1]), IdeaKind.valueOf(it[2].jsonPrimitive.content)) },
            chapterBooks = rows("chapterBooks").map { ChapterBook(it[0].jsonPrimitive.long, it[1].jsonPrimitive.long, it[2].jsonPrimitive.content, text(it[3])) },
            planParents = rows("planParents").map { PlanParent(it[0].jsonPrimitive.long, it[1].jsonPrimitive.long) },
            plans = rows("plans").map { TreeNode(it[0].jsonPrimitive.long, id(it[1]), it[2].jsonPrimitive.int) },
            kept = o["kept"]?.jsonArray.orEmpty().map { it.jsonPrimitive.content },
            labels = rows("labels").map { LinkLabelEntity(it[0].jsonPrimitive.long, text(it[1]), it[2].jsonPrimitive.content, text(it[3]), it[4].jsonPrimitive.int) },
            explanations = rows("explanations").associate { refOf(it[0]) to it[1].jsonPrimitive.content },
            details = rows("details").associate { refOf(it[0]) to ItemDetail(it[1].jsonPrimitive.content, it[2].jsonArray.map { l -> l.jsonPrimitive.content }) },
            level = o["level"]?.jsonPrimitive?.contentOrNull,
            images = rows("images").associate { refOf(it[0]) to it[1].jsonArray.map { f -> f.jsonPrimitive.content } },
        )
    }
}
