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
        buildMapState(graph, root, styles[mode].orEmpty(), mode, tabModes, filter, view, saved, explanations).let { s ->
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
