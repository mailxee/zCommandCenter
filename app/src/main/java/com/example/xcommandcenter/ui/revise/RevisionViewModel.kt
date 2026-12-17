package com.example.xcommandcenter.ui.revise

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.xcommandcenter.data.entity.ItemIndexEntry
import com.example.xcommandcenter.data.entity.RevisionCardEntity
import com.example.xcommandcenter.data.repository.IdeaRepository
import com.example.xcommandcenter.data.repository.LinkRepository
import com.example.xcommandcenter.data.repository.RevisionRepository
import com.example.xcommandcenter.data.repository.RevisionRepository.Tree
import com.example.xcommandcenter.domain.ItemRef
import com.example.xcommandcenter.domain.ItemType
import com.example.xcommandcenter.domain.Spaced
import com.example.xcommandcenter.ui.common.ItemCardData
import com.example.xcommandcenter.ui.common.ItemCardSource
import com.example.xcommandcenter.ui.navigation.Routes
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/**
 * Revising a set, or every set's review (§2.86): reading it idea by idea, recalling what is due and
 * rating it, or reading it all as one page; with side trips to linked items and back.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class RevisionViewModel(
    handle: SavedStateHandle,
    private val repo: RevisionRepository,
    private val links: LinkRepository,
    private val cards: ItemCardSource,
    private val ideas: IdeaRepository,
) : ViewModel() {
    enum class Mode(val label: String) { READ("Read"), RECALL("Recall"), BOOK("Book") }

    /** Which way the last move went, for the card's slide. */
    enum class Move { NONE, UP, DOWN, PREV, NEXT }

    /** 0 for the review of every set. */
    val setId: Long = handle.get<Long>(Routes.ARG_SET) ?: 0L

    /** A starred idea read on its own (§2.97), not a set; 0 when reading sets. */
    val ideaId: Long = handle.get<Long>(Routes.ARG_IDEA) ?: 0L

    var mode by mutableStateOf(handle.get<String>(Routes.ARG_MODE)?.let { m -> Mode.entries.firstOrNull { it.name == m } } ?: Mode.READ)
        private set
    var loading by mutableStateOf(true)
        private set
    var trees by mutableStateOf<List<Tree>>(emptyList())
        private set

    // Where reading is.
    var tree by mutableStateOf<Tree?>(null)
        private set
    var key by mutableStateOf<String?>(null)
        private set
    var move by mutableStateOf(Move.NONE)
        private set

    /** Where to start reading (a search result's place, §2.98); empty for the top. */
    private val startAt: String = handle.get<String>(Routes.ARG_AT).orEmpty()

    /**
     * The places read before this one, for the back key and the back arrow (§2.98): every move in
     * Read adds the place left. Empty, back leaves the screen.
     */
    val history = mutableStateListOf<Pair<Tree, String>>()

    // Searching what is shown and below it (§2.98).
    var searching by mutableStateOf(false)
        private set
    var query by mutableStateOf("")
        private set

    /** Where the search looks: the place shown when it was opened (Read), or the whole set (Book). */
    var searchFrom by mutableStateOf<String?>(null)
        private set

    val results: List<RevisionRepository.Hit>
        get() = tree?.let { t -> searchFrom?.let { RevisionRepository.search(t, it, RevisionRepository.words(query)) } }.orEmpty()

    /** A place for Book to scroll to, once. */
    var scrollTo by mutableStateOf<String?>(null)

    /** Where to come back to after jumping to an idea from a side trip. */
    val back = mutableStateListOf<Pair<Tree, String>>()

    // Recall.
    var queue by mutableStateOf<List<ItemRef>>(emptyList())
        private set
    var position by mutableIntStateOf(0)
        private set
    var revealed by mutableStateOf(false)
        private set
    var card by mutableStateOf<RevisionCardEntity?>(null)
        private set
    val ratings = mutableStateMapOf<ItemRef, Spaced.Rating>()

    /** The side trip: linked items opened one from another, the last on top. */
    val trail = mutableStateListOf<ItemCardData>()

    /** Book mode's folded sections. */
    val folded = mutableStateListOf<String>()

    val cardsByRef: StateFlow<Map<ItemRef, RevisionCardEntity>> = repo.observeCards()
        .map { list -> list.associateBy { ItemRef(it.type, it.itemId) } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyMap())

    /** The items linked to the idea or note shown, as their cards show them. */
    val linked: StateFlow<List<ItemCardData>> = snapshotFlow { current?.ref }
        .flatMapLatest { ref -> if (ref == null) flowOf(emptyList()) else cards.cardsFor(ref, links.observeLinked(ref)) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /** The ids of the starred ideas, for the star in the title bar (§2.97). */
    val starred: StateFlow<Set<Long>> = ideas.observeStarred()
        .map { list -> list.map { it.id }.toSet() }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptySet())

    /**
     * The idea the title bar's star is for: the one shown, or in Book the set's own idea; null
     * when that is a note or one of its points, which can't be starred.
     */
    val starTarget: Long? get() {
        val node = if (mode == Mode.BOOK) tree?.let { it.node(it.root) } else current
        return node?.ref?.takeIf { it.type == ItemType.IDEA }?.id
    }

    fun toggleStar(ideaId: Long) {
        val now = ideaId !in starred.value
        viewModelScope.launch { ideas.setStarred(ideaId, now) }
    }

    val current: RevisionRepository.Node? get() = key?.let { k -> tree?.nodes?.get(k) }

    val title: String get() = if (setId == 0L && mode == Mode.RECALL) "Today's review" else trees.firstOrNull()?.let { it.node(it.root).title }.orEmpty()

    init {
        viewModelScope.launch {
            trees = if (ideaId != 0L) {
                listOfNotNull(repo.ideaTree(ideaId))
            } else {
                val ids = if (setId == 0L) repo.setIds() else listOf(setId)
                ids.mapNotNull { repo.tree(it) }
            }
            trees.firstOrNull()?.let { tree = it; key = it.root.let { r -> startAt.takeIf { s -> s in it.nodes } ?: r } }
            if (mode == Mode.RECALL) loadQueue()
            loading = false
        }
    }

    private suspend fun loadQueue() {
        queue = repo.queue(setId.takeIf { it != 0L })
        ratings.clear()
        show(0)
    }

    private suspend fun show(i: Int) {
        position = i
        revealed = false
        move = Move.NEXT
        val ref = queue.getOrNull(i) ?: return
        trees.firstOrNull { it.keyOf(ref) != null }?.let { t -> tree = t; key = t.keyOf(ref) }
        card = repo.card(ref)
    }

    fun changeMode(m: Mode) {
        if (m == mode) return
        mode = m
        trail.clear()
        history.clear()
        closeSearch()
        if (m == Mode.RECALL) viewModelScope.launch { loadQueue() }
        else if (tree == null) trees.firstOrNull()?.let { tree = it; key = it.root }
    }

    fun reveal() {
        revealed = true
    }

    /** Rates the idea shown and moves on; one forgotten comes back at the end of this review. */
    fun rate(rating: Spaced.Rating) {
        val ref = queue.getOrNull(position) ?: return
        viewModelScope.launch {
            repo.rate(ref, rating)
            ratings[ref] = rating
            if (rating == Spaced.Rating.AGAIN) queue = queue + ref
            show(position + 1)
        }
    }

    fun reviewAgain() {
        viewModelScope.launch { loadQueue() }
    }

    // Moving about the tree.

    private fun go(to: String?, how: Move, keepBack: Boolean = false) {
        if (to == null || tree?.nodes?.containsKey(to) != true) return
        if (!keepBack) {
            back.clear()
            remember()
        }
        move = how
        key = to
    }

    private fun siblings(): List<String> {
        val t = tree ?: return emptyList()
        val k = key ?: return emptyList()
        return t.node(k).parent?.let { t.node(it).children } ?: listOf(k)
    }

    fun canUp() = current?.parent != null
    fun canDown() = current?.children?.isNotEmpty() == true
    fun canPrev() = siblings().indexOf(key) > 0
    fun canNext() = siblings().let { it.indexOf(key) in 0 until it.lastIndex }
    fun canForward() = tree?.order?.let { it.indexOf(key) in 0 until it.lastIndex } == true

    fun up() = go(current?.parent, Move.UP)
    fun down() = go(current?.children?.firstOrNull(), Move.DOWN)
    fun prev() = siblings().let { s -> go(s.getOrNull(s.indexOf(key) - 1), Move.PREV) }
    fun next() = siblings().let { s -> go(s.getOrNull(s.indexOf(key) + 1), Move.NEXT) }
    fun forward() = tree?.order?.let { o -> go(o.getOrNull(o.indexOf(key) + 1), Move.NEXT) }

    /** To [to] in the tree shown: down if it comes later in reading order, else up. */
    fun jump(to: String) {
        val order = tree?.order ?: return
        go(to, if (order.indexOf(to) > order.indexOf(key)) Move.DOWN else Move.UP)
    }

    /** Back to where a linked idea was opened from; the history steps back past the places since. */
    fun goBack() {
        val (t, k) = back.removeLastOrNull() ?: return
        val i = history.indexOfLast { it.first === t && it.second == k }
        if (i >= 0) repeat(history.size - i) { history.removeAt(history.lastIndex) }
        tree = t
        move = Move.UP
        key = k
    }

    /** Whether back returns to a place read before; if not, it leaves. Recall and Book only leave. */
    val canStepBack: Boolean get() = mode == Mode.READ && history.isNotEmpty()

    /** Back to the place read before this one (§2.98). */
    fun stepBack() {
        val (t, k) = history.removeLastOrNull() ?: return
        back.lastOrNull()?.let { (bt, bk) -> if (bt === t && bk == k) back.removeAt(back.lastIndex) }
        tree = t
        move = Move.UP
        key = k
    }

    /** Adds the place shown to the history, before moving away from it. */
    private fun remember() {
        val t = tree ?: return
        val k = key ?: return
        if (mode == Mode.READ && history.lastOrNull()?.let { it.first === t && it.second == k } != true) history.add(t to k)
    }

    fun openSearch() {
        searchFrom = if (mode == Mode.BOOK) tree?.root else key
        query = ""
        searching = true
    }

    fun search(text: String) {
        query = text
    }

    fun closeSearch() {
        searching = false
        query = ""
    }

    /** Goes to a place found: in Read it is shown (back returns), in Book the page scrolls to it. */
    fun pick(hit: RevisionRepository.Hit) {
        closeSearch()
        if (mode == Mode.BOOK) {
            val t = tree ?: return
            generateSequence(t.nodes[hit.key]?.parent) { t.node(it).parent }.forEach { folded.remove(it) }
            scrollTo = hit.key
        } else {
            jump(hit.key)
        }
    }

    // Side trips.

    /**
     * Opens a linked item: an idea or note in a set being read goes to its place (with a way back);
     * anything else opens as a summary over the reading.
     */
    fun open(entry: ItemIndexEntry) {
        val inTree = trees.firstOrNull { it.keyOf(entry.ref) != null }
        if (inTree != null && mode != Mode.RECALL) {
            val from = tree
            val at = key
            if (from != null && at != null) back.add(from to at)
            remember()
            trail.clear()
            tree = inTree
            go(inTree.keyOf(entry.ref), Move.DOWN, keepBack = true)
            return
        }
        viewModelScope.launch {
            cards.cardsFor(entry.ref, flowOf(listOf(entry))).first().firstOrNull()?.let { trail.add(it) }
        }
    }

    fun tripBack() {
        trail.removeLastOrNull()
    }

    fun closeTrip() = trail.clear()

    fun toggleFold(k: String) {
        if (!folded.remove(k)) folded.add(k)
    }

    fun foldAll() {
        val t = tree ?: return
        if (folded.isNotEmpty()) folded.clear() else folded.addAll(t.order.filter { it != t.root && t.node(it).children.isNotEmpty() })
    }

    /** The labels under each rating button for the idea shown. */
    fun preview(): Map<Spaced.Rating, String> = Spaced.preview(card?.state ?: Spaced.State())
}
