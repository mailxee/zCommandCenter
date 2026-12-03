package com.example.xcommandcenter.ui.links

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.xcommandcenter.data.entity.ItemIndexEntry
import com.example.xcommandcenter.data.entity.LinkEntity
import com.example.xcommandcenter.data.prefs.MapPrefsRepository
import com.example.xcommandcenter.data.repository.ItemDetail
import com.example.xcommandcenter.data.repository.LinkGraph
import com.example.xcommandcenter.data.repository.LinkRepository
import com.example.xcommandcenter.domain.GraphLayout
import com.example.xcommandcenter.domain.ItemRef
import com.example.xcommandcenter.domain.LinkAnalysis
import com.example.xcommandcenter.domain.LinkRoute
import com.example.xcommandcenter.domain.AppMode
import com.example.xcommandcenter.domain.IdeaKind
import com.example.xcommandcenter.domain.ItemType
import com.example.xcommandcenter.domain.LineStyle
import com.example.xcommandcenter.domain.LineWidth
import com.example.xcommandcenter.domain.LinkLabels
import com.example.xcommandcenter.domain.MapFilter
import com.example.xcommandcenter.domain.MapPositions
import com.example.xcommandcenter.domain.MapViews
import com.example.xcommandcenter.domain.MapStyle
import com.example.xcommandcenter.domain.TabModes
import com.example.xcommandcenter.ui.navigation.Routes
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** How a line on the map is drawn. */
enum class EdgeStyle { ROUTE, OFF_ROUTE, SUGGEST_REMOVE, SHARED, CONTRADICTS, UNDER }

/** An item on the map; [otherMode] when it belongs only to the mode not shown (an end point there), [kind] for an idea. */
data class MapNode(val entry: ItemIndexEntry, val otherMode: Boolean = false, val kind: IdeaKind? = null) {
    val ref: ItemRef get() = entry.ref
}

/**
 * A line on the map. [label] is the link's label read forward, from [subject] (null for a plain
 * link); [directed] when it reads differently from the other end, so the line shows an arrow.
 */
data class MapEdge(
    val link: LinkAnalysis.Link,
    val style: EdgeStyle,
    val finding: LinkAnalysis.Finding?,
    val label: String? = null,
    val subject: ItemRef? = null,
    val directed: Boolean = false,
    /** The kind of link, as [MapFilter] names it, and how that kind is drawn. */
    val kind: String = MapFilter.PLAIN,
    val lineStyle: LineStyle = LineStyle.SOLID,
    val lineWidth: LineWidth = LineWidth.NORMAL,
)

/** A kind of link in the Show panel: [count] lines of it in the network, whether hidden or not. */
data class LinkKindInfo(
    val key: String, val name: String, val style: LineStyle, val shown: Boolean, val count: Int,
    val contradicts: Boolean = false, val width: LineWidth = LineWidth.NORMAL,
)

/**
 * What the map draws: the items and the lines between them, and what the screen needs to lay them
 * out (§2.69, §2.70): the map's [tree], its layout ([top]) and the layouts [chosen] for branches,
 * each item's [layers] row for By route, and how far items were dragged ([offsets], see
 * [MapPositions]). The screen places the boxes once it knows their sizes.
 */
data class MapState(
    val mode: AppMode,
    /** The map's own layout: its item's, or Everything's, or the mode's default. */
    val top: MapStyle,
    /** Layouts chosen for items in the map (the top item's included). */
    val chosen: Map<ItemRef, MapStyle> = emptyMap(),
    val root: ItemIndexEntry?,
    val nodes: List<MapNode>,
    val edges: List<MapEdge>,
    val route: LinkRoute,
    /** Open Tidy links findings within what is shown. */
    val findings: List<LinkAnalysis.Finding>,
    val stored: Map<Long, LinkEntity>,
    val filter: MapFilter = MapFilter(),
    /** The tabs with items in the network, hidden or not, for the Show panel. */
    val typesPresent: List<ItemType> = emptyList(),
    val linkKinds: List<LinkKindInfo> = emptyList(),
    /** How many items the Show panel's choices leave out. */
    val hiddenCount: Int = 0,
    /** Names this view's dragged positions (see [MapPositions]); [moved] when any item was dragged. */
    val viewKey: String = "",
    val moved: Boolean = false,
    /** The tree through the items shown before folding: Under first, then links (see [GraphLayout.tree]). */
    val tree: GraphLayout.Tree = GraphLayout.Tree(emptyList(), emptyMap(), emptyMap()),
    /** By route's row for each item. */
    val layers: Map<ItemRef, Int> = emptyMap(),
    val offsets: Map<ItemRef, GraphLayout.Point> = emptyMap(),
    /** Items folded in this view, and the items their folding hides. */
    val folded: Set<ItemRef> = emptySet(),
    val foldHidden: Set<ItemRef> = emptySet(),
    /** Each item's explanation on one line, shown in its box when zoomed in. */
    val explanations: Map<ItemRef, String> = emptyMap(),
    /** Every idea's (Think) or plan's (Do) parent, shown or not, for moving items under others. */
    val under: Map<ItemRef, ItemRef> = emptyMap(),
    /** The map's normal view's key; [viewKey] is the detailed view's while [detailed] (§2.87). */
    val baseKey: String = "",
    /** The detailed view: every box shows all its text, its list too, at any zoom. */
    val detailed: Boolean = false,
    /** Each item's whole explanation and list, in the detailed view. */
    val details: Map<ItemRef, ItemDetail> = emptyMap(),
    /** In the detailed view, boxes cut back to their title, and boxes with their list folded. */
    val titleOnly: Set<ItemRef> = emptySet(),
    val listHidden: Set<ItemRef> = emptySet(),
    /** Set the first time this view opens: what it folds then, to be kept. */
    val firstFolds: Set<ItemRef>? = null,
) {
    /** The tab whose items can be put under one another on this map: ideas in Think, plans in Do. */
    val parentType: ItemType get() = if (mode == AppMode.THINK) ItemType.IDEA else ItemType.PLAN

    /** Whether [child] can go under [parent]: same tab, not already there, and not under itself or below it. */
    fun canPutUnder(child: ItemRef, parent: ItemRef): Boolean {
        if (child.type != parentType || parent.type != parentType || child == parent || under[child] == parent) return false
        var at: ItemRef? = parent
        while (at != null) {
            if (at == child) return false
            at = under[at]
        }
        return true
    }

    /** Whether [a] and [b] are linked (not counting Under). */
    fun linked(a: ItemRef, b: ItemRef): Boolean = stored.values.any { l ->
        val x = ItemRef(l.aType, l.aId)
        val y = ItemRef(l.bType, l.bId)
        (x == a && y == b) || (x == b && y == a)
    }

    val byRef: Map<ItemRef, MapNode> = nodes.associateBy { it.ref }

    /** How many findings suggest a change, for the Tidy links button. */
    val suggestions: Int get() = findings.count { it.suggests }

    fun title(ref: ItemRef): String = byRef[ref]?.entry?.title ?: "an item"

    /** What shows under [ref] in the tree: nothing when it is folded. */
    fun shownChildren(ref: ItemRef): List<ItemRef> =
        if (ref in folded) emptyList() else tree.children[ref].orEmpty().filter { it in byRef }

    /** The layout [ref]'s branch follows: its own, or the nearest one chosen above, or the map's. */
    fun styleOf(ref: ItemRef): MapStyle = chosen[ref] ?: inheritedStyle(ref)

    /** Every item in the tree, folded away or not. */
    val inTree: Set<ItemRef> get() = tree.roots.toSet() + tree.parent.keys

    /** The layout [ref]'s branch follows when none is chosen for it: the nearest one chosen above, or the map's. */
    fun inheritedStyle(ref: ItemRef): MapStyle {
        var at = tree.parent[ref]
        while (at != null) {
            chosen[at]?.let { return it }
            at = tree.parent[at]
        }
        return top
    }

    /** How many items are below [ref] in the tree, folded or not; 0 when none (nothing to fold). */
    fun belowCount(ref: ItemRef): Int = below.getOrPut(ref) { tree.descendants(ref).size }

    private val below = HashMap<ItemRef, Int>()
}

sealed interface MapSelection {
    data class Node(val ref: ItemRef) : MapSelection

    data class Edge(val linkId: Long) : MapSelection
}

/**
 * A box dropped on another on the map (§2.70): [item] can be put under [target] when
 * [canPutUnder], linked to it unless already [linked], or just moved [by] dp.
 */
data class MapDrop(val item: ItemRef, val target: ItemRef, val by: GraphLayout.Point, val canPutUnder: Boolean, val linked: Boolean) {
    enum class Choice { UNDER, LINK, MOVE, CANCEL }
}

/** Something just changed on the map, with a way back. */
data class MapUndo(val message: String, val undo: (suspend () -> Unit)?)

/**
 * The map of links: one item's network, or every linked item, each branch laid out by its own
 * layout (§2.70). Selecting an item or a line shows what can be done with it.
 */
class MapViewModel(savedState: SavedStateHandle, private val links: LinkRepository, private val prefs: MapPrefsRepository) : ViewModel() {
    private val startRoot = Routes.parseRef(savedState.get<String>(Routes.ARG_ROOT))
    private val focus = savedState.get<String>(Routes.ARG_FOCUS)?.takeIf { it.isNotBlank() }

    /** The item whose network is shown; null shows everything. */
    val root = MutableStateFlow(startRoot)

    /** The last root shown, so "Everything" can switch back. */
    var lastRoot = MutableStateFlow(startRoot)
        private set

    val selection = MutableStateFlow<MapSelection?>(null)

    /** While set, the next item tapped is linked to this one. */
    val linkingFrom = MutableStateFlow<ItemRef?>(null)

    /** While set, the next item tapped becomes this item's parent. */
    val placingUnder = MutableStateFlow<ItemRef?>(null)

    /** A box just dropped on another, waiting for a choice. */
    val drop = MutableStateFlow<MapDrop?>(null)

    val undo = MutableStateFlow<MapUndo?>(null)

    private var focused = false

    /** The map shown: its normal view's key, and whether it is in its detailed view (§2.87). */
    private val where = combine(root, links.mode, prefs.detailed) { root, mode, detailed ->
        val base = MapPositions.viewKey(mode, root)
        base to (base in detailed)
    }.distinctUntilChanged()

    /** Whole explanations and lists, read only while a detailed view is shown. */
    private val details = where.map { it.second }.distinctUntilChanged().flatMapLatest { on -> if (on) links.details else flowOf(emptyMap()) }

    /** The views whose first folds this map has kept. */
    private val firstKept: MutableSet<String> = java.util.Collections.synchronizedSet(HashSet())

    /** Views without where they were looked at, which changes as the map moves and needs no new picture. */
    private val kept = prefs.views.map { all -> all.mapValues { it.value.copy(camera = null) } }.distinctUntilChanged()

    val state: StateFlow<MapState?> = combine(
        combine(links.observeGraph(), links.explanations, details, ::Triple), root, prefs.styles, combine(links.mode, links.tabModes, where, ::Triple),
        combine(prefs.filter, prefs.positions, kept, ::Triple),
    ) { (graph, explanations, details), root, styles, (mode, tabModes, where), (filter, positions, kept) ->
        val (base, detailed) = where
        val view = if (detailed) MapViews.detailKey(base) else base
        // A detailed view opened for the first time starts with what its normal view folds.
        val fromBase = if (detailed && view !in kept) kept[base]?.folded else null
        val saved = kept[view] ?: fromBase?.let { MapViews.View(folded = it) }
        build(graph, root, styles[mode].orEmpty(), mode, tabModes, filter, view, saved, explanations).let { s ->
            // Each item where it was dragged to under the layout its branch has now (§2.88).
            val offsets = MapPositions.resolve(positions, view, s.inTree, s::styleOf)
            s.copy(
                baseKey = base, detailed = detailed, details = details, firstFolds = fromBase ?: s.firstFolds,
                offsets = offsets, moved = offsets.isNotEmpty(),
            )
        }
    }.onEach { s ->
        // A view opened for the first time keeps the folds it opened with, so it opens so again.
        // Once per view while this map is open: if what is kept is cleared meanwhile, it isn't put back.
        s.firstFolds?.takeIf { firstKept.add(s.viewKey) }?.let { first -> prefs.updateView(s.viewKey) { it ?: MapViews.View(folded = first) } }
    }.flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /** Where [view] was last looked at, if it was. */
    suspend fun cameraOf(view: String): MapViews.Camera? = prefs.views.first()[view]?.camera

    fun saveCamera(view: String, camera: MapViews.Camera) = prefs.saveCamera(view, camera)

    /** The selected item's explanation and list, for its panel. */
    val detail: StateFlow<Pair<ItemRef, ItemDetail>?> = selection.flatMapLatest { sel ->
        if (sel is MapSelection.Node) links.observeDetail(sel.ref).map { sel.ref to it } else flowOf(null)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    init {
        // Opened from "Show on map": select the finding's link, or its end point.
        if (focus != null) {
            viewModelScope.launch {
                state.collect { s ->
                    if (s == null || focused) return@collect
                    focused = true
                    val f = s.findings.firstOrNull { it.key == focus }
                    // What a finding is about is never folded away: the items above it open.
                    val about = f?.items.orEmpty().filter { it in s.foldHidden }
                    if (about.isNotEmpty()) {
                        val above = about.flatMap { r -> generateSequence(s.tree.parent[r]) { s.tree.parent[it] }.toList() }.toSet()
                        changeFolds(s) { it - above }
                    }
                    selection.value = f?.link?.let { MapSelection.Edge(it.id) } ?: f?.endPoint?.let { MapSelection.Node(it) }
                }
            }
        }
    }

    private fun build(
        graph: LinkGraph, root: ItemRef?, styles: Map<ItemRef?, MapStyle>, mode: AppMode, tabModes: TabModes, filter: MapFilter,
        view: String, saved: MapViews.View?, explanations: Map<ItemRef, String>,
    ): MapState {
        val think = mode == AppMode.THINK
        val shown = graph.nodes(root, mode)
        // By route: Do's layers, or in Think the kinds' layers, then sources, then Do's items.
        fun layer(ref: ItemRef): Int = if (!think) graph.route.layer(ref.type) else when {
            ref.type == ItemType.IDEA -> graph.thinkRoute.layer(graph.kindOf[ref.id] ?: IdeaKind.IDEA)
            tabModes.isOtherMode(ref.type, mode) -> graph.thinkRoute.depth + 1
            else -> graph.thinkRoute.depth
        }
        // In Think mode only links that touch an idea are drawn: two end points (a plan and its habit)
        // aren't part of the thinking, and following them would put the habit a ring out from the plan.
        val inside = graph.links.filter { it.a in shown && it.b in shown && (!think || it.a.type == ItemType.IDEA || it.b.type == ItemType.IDEA) }
        // One line per pair of items (a book and its chapter may both be linked to a task).
        val findings = graph.analysis(mode).findings.filter { f -> f.items.any { it in shown } }
        val byLink = findings.filter { it.link != null }.associateBy { it.link!!.id }
        val shared = findings.filter { it.kind == LinkAnalysis.Kind.SHARED_END_POINT }
            .flatMap { f -> f.sharedBy.map { setOf(it, f.endPoint!!) } }.toSet()
        // In Think mode each idea also hangs from the one it is under: the mind map's tree.
        // Each idea (Think) or plan (Do) also hangs from the one it is under: the tree's own lines.
        val allUnder = graph.under(mode).filter { (child, parent) -> child in shown && parent in shown }
        val underEdges = allUnder.map { (child, parent) ->
            MapEdge(LinkAnalysis.Link(-child.id, child, parent), EdgeStyle.UNDER, null, kind = MapFilter.UNDER, lineStyle = filter.styleOf(MapFilter.UNDER), lineWidth = filter.widthOf(MapFilter.UNDER))
        }
        val linkEdges = inside.groupBy { setOf(it.a, it.b) }
            .map { (pair, group) ->
                val link = group.firstOrNull { it.id in byLink } ?: group.first()
                val finding = byLink[link.id]
                val stored = graph.stored[link.id]
                val label = stored?.labelId?.let(graph.labels::get)
                val style = when {
                    link.contradiction -> EdgeStyle.CONTRADICTS
                    think -> EdgeStyle.ROUTE
                    finding?.remove?.id == link.id -> EdgeStyle.SUGGEST_REMOVE
                    graph.route.kind(link.a.type, link.b.type) != LinkRoute.Kind.ON_ROUTE -> EdgeStyle.OFF_ROUTE
                    pair in shared -> EdgeStyle.SHARED
                    else -> EdgeStyle.ROUTE
                }
                val kind = label?.let { MapFilter.label(it.id) } ?: MapFilter.PLAIN
                MapEdge(
                    link, style, finding,
                    label = label?.forward,
                    subject = if (stored?.labelFromA != false) link.a else link.b,
                    directed = label != null && !label.symmetric,
                    kind = kind,
                    lineStyle = filter.styleOf(kind, label?.key),
                    lineWidth = filter.widthOf(kind),
                )
            }
        val allEdges = underEdges + linkEdges
        // The Show panel's choices: what's left of the network once hidden tabs and kinds of link go.
        val (visible, edges) = filter.apply(shown, allEdges, root, { it.link.a to it.link.b }, { it.kind })
        // Ideas (Think) or plans (Do) in their tab's order, first; everything else by layer and title.
        val outline = graph.outline(mode)
        val sorted = visible.mapNotNull { graph.entries[it] }
            .sortedWith(compareBy({ if (it.ref in outline) -1 else layer(it.ref) }, { outline[it.ref] ?: Int.MAX_VALUE }, { it.title.lowercase() }))
        val counts = allEdges.groupingBy { it.kind }.eachCount()
        val linkKinds = buildList {
            counts[MapFilter.UNDER]?.let { add(LinkKindInfo(MapFilter.UNDER, "Under", filter.styleOf(MapFilter.UNDER), filter.shows(MapFilter.UNDER), it, width = filter.widthOf(MapFilter.UNDER))) }
            counts[MapFilter.PLAIN]?.let { add(LinkKindInfo(MapFilter.PLAIN, "No label", filter.styleOf(MapFilter.PLAIN), filter.shows(MapFilter.PLAIN), it, width = filter.widthOf(MapFilter.PLAIN))) }
            graph.labels.values.sortedWith(compareBy({ it.sortOrder }, { it.id })).forEach { label ->
                val key = MapFilter.label(label.id)
                counts[key]?.let {
                    val name = label.forward + (label.backward?.let { b -> " / $b" } ?: "")
                    add(LinkKindInfo(key, name, filter.styleOf(key, label.key), filter.shows(key), it, contradicts = label.key == LinkLabels.CONTRADICTS, width = filter.widthOf(key)))
                }
            }
        }
        // The tree: from the item in the middle, or with none from the top-level ideas (Think) or
        // the first item of each network by route (Do). An idea hangs from the one it is under.
        val refs = sorted.map { it.ref }
        val pairs = edges.map { it.link.a to it.link.b }
        val parents = edges.filter { it.style == EdgeStyle.UNDER }.associate { it.link.a to it.link.b }
        val roots = when {
            root != null -> listOf(root)
            think -> refs.filter { it.type == ItemType.IDEA && it !in parents }
            else -> emptyList()
        }
        val tree = GraphLayout.tree(roots, refs, pairs, firm = parents.toList().sortedBy { outline[it.first] ?: Int.MAX_VALUE })
        // Opened before, a view folds what it was left folding; the first time, its side branches (§2.87).
        val firstFolds = if (saved == null) MapViews.firstFolds(root, tree.roots, parents, tree.children) else null
        val folded = saved?.folded ?: firstFolds.orEmpty()
        // Folding hides what is below an item in the tree, with the lines to it.
        val fold = folded.filter { it in visible && tree.children[it].orEmpty().isNotEmpty() }.toSet()
        val foldHidden = fold.flatMap { tree.descendants(it) }.toSet()
        val nodes = sorted.filter { it.ref !in foldHidden }
        val shownEdges = edges.filter { it.link.a !in foldHidden && it.link.b !in foldHidden }
        return MapState(
            mode = mode,
            top = styles[root] ?: MapStyle.default(mode),
            chosen = styles.entries.mapNotNull { (ref, st) -> ref?.takeIf { it in visible }?.let { it to st } }.toMap(),
            root = root?.let { graph.entries[it] },
            nodes = nodes.map { n ->
                MapNode(n, otherMode = tabModes.isOtherMode(n.type, mode), kind = if (n.type == ItemType.IDEA) graph.kindOf[n.id] else null)
            },
            edges = shownEdges,
            route = graph.route,
            findings = findings.filter { f -> f.items.any { it in visible && it !in foldHidden } },
            stored = graph.stored,
            filter = filter,
            typesPresent = shown.map { it.type }.distinct().sortedBy { ItemType.tabs.indexOf(it).let { i -> if (i < 0) Int.MAX_VALUE else i } },
            linkKinds = linkKinds,
            hiddenCount = (shown - visible).size,
            viewKey = view,

            tree = tree,
            layers = refs.associateWith(::layer),
            folded = fold.filter { it !in foldHidden }.toSet(),
            foldHidden = foldHidden,
            explanations = explanations,
            under = graph.under(mode).toMap(),
            titleOnly = saved?.titleOnly.orEmpty(),
            listHidden = saved?.listHidden.orEmpty(),
            firstFolds = firstFolds,
        )
    }

    /** Every link label, for labelling a line from its panel. */
    val labels: StateFlow<List<com.example.xcommandcenter.data.entity.LinkLabelEntity>> =
        links.labels.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /** Labels the line between [a] and [b]: [labelId] reading from [a] when [fromA], or plain when null. */
    fun setLabel(a: ItemRef, b: ItemRef, labelId: Long?, fromA: Boolean) {
        viewModelScope.launch { if (fromA) links.setLabel(a, b, labelId) else links.setLabel(b, a, labelId) }
    }

    fun setTypeShown(type: ItemType, shown: Boolean) {
        viewModelScope.launch { prefs.setTypeShown(type, shown) }
    }

    fun setLinkShown(kind: String, shown: Boolean) {
        viewModelScope.launch { prefs.setLinkShown(kind, shown) }
    }

    fun setLineStyle(kind: String, style: LineStyle) {
        viewModelScope.launch { prefs.setStyle(kind, style) }
    }

    fun setLineWidth(kind: String, width: LineWidth) {
        viewModelScope.launch { prefs.setWidth(kind, width) }
    }

    /** Moves [ref], with everything below it, [by] dp further in the view shown; for viewing only. */
    fun moveNode(ref: ItemRef, by: GraphLayout.Point) {
        val s = state.value ?: return
        val was = s.offsets[ref] ?: GraphLayout.Point(0f, 0f)
        viewModelScope.launch { prefs.move(s.viewKey, s.styleOf(ref), ref, GraphLayout.Point(was.x + by.x, was.y + by.y)) }
    }

    /**
     * Lays out [ref]'s branch by [style] (null: as the item above it), or the whole map when [ref] is
     * the map's item or null for Everything. Each layout keeps its own dragged places (§2.88), so the
     * branch shows the new layout's, and going back to the old one finds its places again.
     */
    fun setStyle(ref: ItemRef?, style: MapStyle?) {
        val s = state.value ?: return
        viewModelScope.launch {
            // Places kept before layouts kept their own stay with the layout they were made in, in both views.
            val before = s.inTree.associateWith(s::styleOf)
            prefs.pin(listOf(s.baseKey, MapViews.detailKey(s.baseKey)), before::get)
            prefs.setMapStyle(s.mode, ref, style)
        }
    }

    /** [s]'s view, kept or (the first time) as it opened. */
    private fun keptOr(s: MapState, v: MapViews.View?) = v ?: MapViews.View(folded = s.firstFolds ?: s.folded)

    /** Changes what [s]'s view folds, from what is kept. */
    private fun changeFolds(s: MapState, change: (Set<ItemRef>) -> Set<ItemRef>) {
        viewModelScope.launch { prefs.updateView(s.viewKey) { v -> keptOr(s, v).let { it.copy(folded = change(it.folded)) } } }
    }

    /** Folds or unfolds what is below [ref] in the tree, in the view shown. */
    fun toggleFold(ref: ItemRef) {
        val s = state.value ?: return
        changeFolds(s) { set -> if (ref in set) set - ref else set + ref }
        // A selected item that the fold hides is no longer selected.
        val sel = selection.value
        if (sel is MapSelection.Node && sel.ref != ref && state.value?.tree?.descendants(ref)?.contains(sel.ref) == true) selection.value = null
    }

    /**
     * Folds or unfolds every branch in the view shown (§2.84). With [below], only under that item:
     * folding keeps the item open with each branch under it folded; unfolding opens it all.
     */
    fun foldAll(fold: Boolean, below: ItemRef? = null) {
        val s = state.value ?: return
        val tree = s.tree
        val within = if (below == null) tree.children.keys else tree.descendants(below) + (if (fold) emptySet() else setOf(below))
        val branches = within.filter { it != s.root?.ref && tree.children[it].orEmpty().isNotEmpty() }.toSet()
        changeFolds(s) { set -> if (fold) set + branches else set - branches }
        val sel = selection.value
        if (fold && sel is MapSelection.Node && branches.any { tree.descendants(it).contains(sel.ref) }) selection.value = null
    }

    /** Into or out of the map's detailed view (§2.87). */
    fun setDetailed(on: Boolean) {
        val s = state.value ?: return
        viewModelScope.launch { prefs.setDetailed(s.baseKey, on) }
    }

    /** In the detailed view, [ref]'s box shows just its title, or all its text again. */
    fun toggleTitleOnly(ref: ItemRef) {
        val s = state.value?.takeIf { it.detailed } ?: return
        viewModelScope.launch { prefs.updateView(s.viewKey) { keptOr(s, it).let { v -> v.copy(titleOnly = if (ref in v.titleOnly) v.titleOnly - ref else v.titleOnly + ref) } } }
    }

    /** In the detailed view, [ref]'s list folds to a count, or opens again. */
    fun toggleList(ref: ItemRef) {
        val s = state.value?.takeIf { it.detailed } ?: return
        viewModelScope.launch { prefs.updateView(s.viewKey) { keptOr(s, it).let { v -> v.copy(listHidden = if (ref in v.listHidden) v.listHidden - ref else v.listHidden + ref) } } }
    }

    /** Back to the layout's own places in the view shown. */
    fun resetPositions() {
        val s = state.value ?: return
        // Only the layouts shown: places kept for others stay theirs.
        viewModelScope.launch { prefs.resetPositions(s.viewKey, s.inTree, s::styleOf) }
    }

    fun showAll() {
        viewModelScope.launch { prefs.showAll() }
    }

    fun showEverything() {
        root.value = null
        selection.value = null
    }

    fun showNetwork(ref: ItemRef) {
        root.value = ref
        lastRoot.value = ref
        selection.value = MapSelection.Node(ref)
    }

    fun select(value: MapSelection?) {
        selection.value = value
    }

    fun startLinking(from: ItemRef) {
        linkingFrom.value = from
        placingUnder.value = null
        selection.value = null
    }

    fun cancelLinking() {
        linkingFrom.value = null
        placingUnder.value = null
    }

    /** "Move under…": the next item tapped becomes [child]'s parent. */
    fun startPlacingUnder(child: ItemRef) {
        placingUnder.value = child
        linkingFrom.value = null
        selection.value = null
    }

    /** Selects an item; while linking or moving under, the item tapped is the other end. */
    fun tapNode(ref: ItemRef) {
        val from = linkingFrom.value
        val child = placingUnder.value
        when {
            from != null -> {
                linkingFrom.value = null
                linkItems(from, ref)
            }
            child != null -> {
                placingUnder.value = null
                if (child == ref) return
                if (state.value?.canPutUnder(child, ref) == true) putUnder(child, ref) else {
                    val s = state.value
                    undo.value = MapUndo("${s?.title(child)} can't go under ${s?.title(ref)}", null)
                }
            }
            else -> selection.value = if (selection.value == MapSelection.Node(ref)) null else MapSelection.Node(ref)
        }
    }

    /** Links [a] and [b], with Undo. */
    fun linkItems(a: ItemRef, b: ItemRef) {
        if (a == b) return
        viewModelScope.launch {
            links.link(a, b)
            val s = state.value
            undo.value = MapUndo("Linked ${s?.title(a)} and ${s?.title(b)}") { links.unlink(a, b) }
        }
    }

    /** Puts [child] under [parent], with Undo back to where it was. */
    fun putUnder(child: ItemRef, parent: ItemRef?) {
        val s = state.value ?: return
        if (parent != null && !s.canPutUnder(child, parent)) return
        val was = s.under[child]
        if (was == parent) return
        viewModelScope.launch {
            links.setParent(child, parent)
            val message = if (parent == null) "${s.title(child)} is now at the top level" else "${s.title(child)} is now under ${s.title(parent)}"
            undo.value = MapUndo(message) { links.setParent(child, was) }
        }
    }

    /** [item] was dropped on [target], having been dragged [by] dp: offers what can be done. */
    fun dropOn(item: ItemRef, target: ItemRef, by: GraphLayout.Point) {
        val s = state.value ?: return
        drop.value = MapDrop(item, target, by, canPutUnder = s.canPutUnder(item, target), linked = s.linked(item, target))
    }

    fun dropped(choice: MapDrop.Choice) {
        val d = drop.value ?: return
        drop.value = null
        when (choice) {
            MapDrop.Choice.UNDER -> putUnder(d.item, d.target)
            MapDrop.Choice.LINK -> linkItems(d.item, d.target)
            MapDrop.Choice.MOVE -> moveNode(d.item, d.by)
            MapDrop.Choice.CANCEL -> Unit
        }
    }

    fun removeLink(id: Long) {
        val stored = state.value?.stored?.get(id) ?: return
        selection.value = null
        viewModelScope.launch {
            links.removeLink(id)
            undo.value = MapUndo("Link removed") { links.restore(stored) }
        }
    }

    /** A Skips a layer finding's fix: the new link first, then the direct one goes. */
    fun apply(finding: LinkAnalysis.Finding) {
        val add = finding.add ?: return
        val remove = finding.remove?.let { state.value?.stored?.get(it.id) }
        selection.value = null
        viewModelScope.launch {
            links.link(add.first, add.second)
            remove?.let { links.removeLink(it.id) }
            undo.value = MapUndo("Link moved") {
                remove?.let { links.restore(it) }
                links.unlink(add.first, add.second)
            }
        }
    }

    fun keep(finding: LinkAnalysis.Finding) {
        selection.value = null
        viewModelScope.launch {
            links.keep(finding.key)
            undo.value = MapUndo("Kept as is") { links.unkeep(finding.key) }
        }
    }

    fun undoShown() {
        undo.value = null
    }

    fun runUndo(action: MapUndo) {
        viewModelScope.launch { action.undo?.invoke() }
    }
}
