package com.example.xcommandcenter.ui.common

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.xcommandcenter.data.entity.ItemIndexEntry
import com.example.xcommandcenter.data.entity.TreeNode
import com.example.xcommandcenter.data.entity.PlanEntity
import com.example.xcommandcenter.data.entity.LinkLabelEntity
import com.example.xcommandcenter.data.repository.LabelReading
import com.example.xcommandcenter.data.entity.TagEntity
import com.example.xcommandcenter.data.repository.LinkRepository
import com.example.xcommandcenter.data.repository.ReminderRepository
import com.example.xcommandcenter.data.repository.TagRepository
import com.example.xcommandcenter.domain.ItemRef
import com.example.xcommandcenter.domain.ItemType
import com.example.xcommandcenter.domain.Glossary
import com.example.xcommandcenter.domain.AppMode
import com.example.xcommandcenter.domain.TabModes
import kotlinx.coroutines.flow.combine
import com.example.xcommandcenter.ui.navigation.Routes
import com.example.xcommandcenter.ui.plan.BlockedCompletion
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/**
 * Shared behavior of every detail screen: which item is shown, its linked items, tags and
 * reminders, linking and tagging, and one-shot messages. An id of 0 means "new item, not saved yet"; links can be
 * added once it has been saved and has a real id. The check mark saves and closes the screen, back
 * to where it was opened from; the save button saves and stays.
 */
abstract class ItemDetailViewModel(
    private val savedStateHandle: SavedStateHandle,
    val type: ItemType,
    private val links: LinkRepository,
    private val tagRepository: TagRepository,
    private val cards: ItemCardSource,
    private val reminderRepository: ReminderRepository,
) : ViewModel() {

    private val _itemId = MutableStateFlow(savedStateHandle.get<Long>(Routes.ARG_ID) ?: 0L)
    val itemId: StateFlow<Long> = _itemId.asStateFlow()
    val ref: ItemRef get() = ItemRef(type, itemId.value)

    /** The linked items as cards, the way their own tabs show them. */
    val linkedCards: StateFlow<List<ItemCardData>> = _itemId
        .flatMapLatest { id ->
            if (id == 0L) flowOf(emptyList()) else ItemRef(type, id).let { self -> cards.cardsFor(self, links.observeLinked(self)) }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /**
     * For a task or habit: the plan it is under (§2.106), with the plans above it, top first. A new
     * item shows the plan chosen for it, which it is put under when first saved.
     */
    private val pendingPlanId = MutableStateFlow(
        Routes.parseRef(savedStateHandle.get<String>(Routes.ARG_LINK))?.takeIf { it.type == ItemType.PLAN }?.id,
    )

    val homePlan: StateFlow<List<ItemIndexEntry>> = combine(_itemId, pendingPlanId, ::Pair)
        .flatMapLatest { (id, pending) ->
            if (type != ItemType.TASK && type != ItemType.HABIT) return@flatMapLatest flowOf(emptyList())
            combine(
                if (id == 0L) flowOf(emptyList()) else links.observeLinked(ItemRef(type, id)),
                links.observeIndex(), links.tree(ItemType.PLAN),
            ) { linked, index, tree ->
                val planId = if (id == 0L) pending else linked.firstOrNull { it.type == ItemType.PLAN }?.id
                val titles = index.filter { it.type == ItemType.PLAN }.associateBy { it.id }
                val parents = tree.associate { it.id to it.parentId }
                generateSequence(planId) { parents[it] }.take(50).mapNotNull { titles[it] }.toList().reversed()
            }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /** Puts this task or habit under [planId] at once, or, when it is new, on its first save. */
    fun choosePlan(planId: Long) {
        if (itemId.value == 0L) pendingPlanId.value = planId
        else viewModelScope.launch { links.link(ref, ItemRef(ItemType.PLAN, planId)) }
    }

    /** Plans for the plan picker, as the link picker shows them. */
    fun searchPlans(query: String): Flow<List<ItemIndexEntry>> = links.search(ItemType.PLAN, query)

    /** Cards for the items linked to [owner], another item shown on this page (a book's chapter). */
    protected fun linkedCardsOf(owner: ItemRef): Flow<List<ItemCardData>> = cards.cardsFor(owner, links.observeLinked(owner))

    /** Set when ticking a linked plan was refused because of open subplans. */
    var linkedBlocked by mutableStateOf<BlockedCompletion?>(null)
        private set

    fun setLinkedTaskCompleted(id: Long, completed: Boolean) {
        viewModelScope.launch { cards.setTaskCompleted(id, completed) }
    }

    fun setLinkedPlanCompleted(plan: PlanEntity, completed: Boolean) {
        viewModelScope.launch {
            if (completed) {
                val open = cards.completePlan(plan.id)
                if (open > 0) linkedBlocked = BlockedCompletion(plan.id, plan.title, open)
            } else {
                cards.reopenPlan(plan.id)
            }
        }
    }

    fun completeLinkedWithSubplans() {
        val id = linkedBlocked?.planId ?: return
        linkedBlocked = null
        viewModelScope.launch { cards.completePlanWithSubplans(id) }
    }

    fun dismissLinkedBlocked() {
        linkedBlocked = null
    }

    /** Marks linked habits, asking for the time taken where one records it (§2.90). */
    val habitMarker = cards.habitMarker(viewModelScope)

    fun toggleLinkedHabitToday(id: Long) {
        habitMarker.toggleToday(id)
    }

    /** This item's tags; like links, they can be added once the item has been saved. */
    val tags: StateFlow<List<TagEntity>> = _itemId
        .flatMapLatest { id -> if (id == 0L) flowOf(emptyList()) else tagRepository.observeTags(ItemRef(type, id)) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /** Every tag in use, offered as suggestions when adding one. */
    val allTags: StateFlow<List<TagEntity>> = tagRepository.observeInUse()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    fun addTag(name: String) {
        if (itemId.value == 0L) return
        viewModelScope.launch { tagRepository.add(ref, name) }
    }

    fun removeTag(tagId: Long) {
        viewModelScope.launch { tagRepository.remove(ref, tagId) }
    }

    /**
     * The item's reminders, earliest first: epoch millis, or for a habit minutes of the day (see
     * `ReminderEntity.time`). Edited with the form and saved with it, as many as wanted.
     */
    var reminders by mutableStateOf<List<Long>>(emptyList())
        private set

    /** The reminders as last loaded or saved; null while loading. */
    private var cleanReminders by mutableStateOf<List<Long>?>(null)

    /** Which of [reminders] were carried over (see `ReminderCarry`), as loaded; shown with a label. */
    var carriedReminders by mutableStateOf<Set<Long>>(emptySet())
        private set

    init {
        val id = _itemId.value
        if (id == 0L) {
            cleanReminders = emptyList()
        } else {
            viewModelScope.launch {
                reminders = reminderRepository.times(ItemRef(type, id))
                carriedReminders = reminderRepository.carriedTimes(ItemRef(type, id))
                cleanReminders = reminders
            }
        }
    }

    fun addReminder(time: Long) {
        reminders = (reminders + time).distinct().sorted()
    }

    fun removeReminder(time: Long) {
        reminders = reminders - time
    }

    /** Moves every reminder by [minutes], for times of day that follow their item (a block moved to a new time). */
    protected fun shiftReminders(minutes: Int) {
        reminders = reminders.map { Math.floorMod(it + minutes, 24 * 60L) }.distinct().sorted()
    }

    /** Shown once in a snackbar, then cleared by the screen. */
    var message by mutableStateOf<String?>(null)
        protected set

    /** Set after a save or a delete (or when the item no longer exists); the screen then navigates back. */
    var closed by mutableStateOf(false)
        protected set

    /** Set once the item has been deleted from this screen. */
    var deleted by mutableStateOf(false)
        private set

    fun messageShown() {
        message = null
    }

    fun searchLinkTargets(tab: ItemType, query: String): Flow<List<ItemIndexEntry>> = links.search(tab, query)

    fun treeOf(tab: ItemType): Flow<List<TreeNode>> = links.tree(tab)

    fun chaptersOf(bookId: Long): Flow<List<ItemIndexEntry>> = links.chapters(bookId)

    fun link(target: ItemRef) {
        if (itemId.value == 0L) return
        viewModelScope.launch { links.link(ref, target) }
    }

    /** How the label picker names this page's item: "This task", or for an idea its kind. */
    open val selfName: String get() = "This ${type.singular.lowercase()}"

    /** The glossary's definitions, for the idea kinds and the label picker. */
    val terms: StateFlow<Glossary.Terms> = cards.terms
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), Glossary.Terms())

    /** The app's mode and each tab's, to mark linked items from the other mode with ⇄. */
    val modes: StateFlow<Pair<AppMode, TabModes>> = combine(links.mode, links.tabModes, ::Pair)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), AppMode.DO to TabModes())

    /** Every link label, for the label picker. */
    val labels: StateFlow<List<LinkLabelEntity>> = links.labels
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /** The label on each link of this item, by the linked item, read from this item's side. */
    val linkLabels: StateFlow<Map<ItemRef, LabelReading>> = _itemId
        .flatMapLatest { id -> if (id == 0L) flowOf(emptyMap()) else links.observeLabelsOf(ItemRef(type, id)) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyMap())

    /**
     * Links [target] with [choice]'s label (none for "relates to"), or changes the label of the
     * link already there.
     */
    fun link(target: ItemRef, choice: LabelChoice?) {
        if (itemId.value == 0L) return
        viewModelScope.launch {
            if (choice == null) links.link(ref, target, null)
            else if (choice.subject) links.link(ref, target, choice.labelId)
            else links.link(target, ref, choice.labelId)
        }
    }

    fun unlink(target: ItemRef) {
        viewModelScope.launch { links.unlink(ref, target) }
    }

    /**
     * After a save: stores the reminders (unless the screen's repository already did, [remindersSaved])
     * and, in link mode, links a new item to the root;
     * then [close] for the check mark, which also leaves the screen; the save button stays.
     */
    protected suspend fun onSaved(id: Long, close: Boolean, remindersSaved: Boolean = false) {
        if (!remindersSaved) reminderRepository.replace(ItemRef(type, id), reminders)
        if (_itemId.value == 0L) {
            links.joinNetwork(ItemRef(type, id))
            // Added from another item, such as a task from its plan: linked to it.
            val pending = pendingPlanId.value
            Routes.parseRef(savedStateHandle.get<String>(Routes.ARG_LINK))
                ?.takeUnless { pending != null && it.type == ItemType.PLAN }
                ?.let { links.link(ItemRef(type, id), it) }
            // A task or habit goes under the plan chosen for it (§2.106).
            if (pending != null) links.link(ItemRef(type, id), ItemRef(ItemType.PLAN, pending))
        }
        cleanReminders = reminders
        _itemId.value = id
        // A new item now exists; a restored screen must reopen it, not a blank form.
        savedStateHandle[Routes.ARG_ID] = id
        markClean()
        if (close) closed = true else message = "Saved"
    }

    /**
     * The screen's editable fields as one comparable value (data classes and strings), so a change
     * can be told from what was loaded or saved. What is saved at once (tags, links, read counts) is
     * not part of it; the reminders are compared separately.
     */
    protected abstract fun formState(): Any

    /** The form as last loaded or saved; null until the screen has called [markClean]. */
    private var cleanForm by mutableStateOf<Any?>(null)

    /** Records the current form as saved: at the end of each screen's init, after loading, and after a save. */
    protected fun markClean() {
        cleanForm = formState()
    }

    /** True when the form differs from what was last loaded or saved; leaving then asks first. */
    val hasUnsavedChanges: Boolean
        get() = cleanForm.let { it != null && it != formState() } || cleanReminders.let { it != null && it != reminders }

    protected fun onMissing() {
        closed = true
    }

    /** Runs [block] against the saved item and closes the screen afterwards. */
    protected fun deleteThen(block: suspend (Long) -> Unit) {
        val id = itemId.value
        viewModelScope.launch {
            if (id != 0L) block(id)
            deleted = id != 0L
            closed = true
        }
    }
}
