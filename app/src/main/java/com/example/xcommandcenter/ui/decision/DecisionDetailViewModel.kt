package com.example.xcommandcenter.ui.decision

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import com.example.xcommandcenter.data.entity.DecisionCriterionEntity
import com.example.xcommandcenter.data.entity.DecisionEntity
import com.example.xcommandcenter.data.entity.DecisionNoteEntity
import com.example.xcommandcenter.data.entity.DecisionOptionEntity
import com.example.xcommandcenter.data.repository.DecisionParts
import com.example.xcommandcenter.data.repository.DecisionRepository
import com.example.xcommandcenter.data.repository.LinkRepository
import com.example.xcommandcenter.data.repository.ReminderRepository
import com.example.xcommandcenter.data.repository.TagRepository
import com.example.xcommandcenter.domain.DecisionMatrix
import com.example.xcommandcenter.domain.DecisionStatus
import com.example.xcommandcenter.domain.DecisionVerdict
import com.example.xcommandcenter.domain.ItemType
import com.example.xcommandcenter.ui.common.ItemCardSource
import com.example.xcommandcenter.ui.common.ItemDetailViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

/** An option as edited: [key] stays the same while it is moved or retitled, so its scores follow it. */
data class OptionLine(val key: Long, val title: String, val pros: String = "", val cons: String = "")

data class CriterionLine(val key: Long, val title: String, val weight: Int = 3)

/**
 * A decision's page (§2.105). While open everything can be edited; deciding keeps what was thought
 * then as it was, and afterwards only the review date, the review, notes, links, tags and reminders
 * change. Changing one's mind is Revisit: a new decision that starts from this one.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class DecisionDetailViewModel(
    savedStateHandle: SavedStateHandle,
    private val repository: DecisionRepository,
    links: LinkRepository,
    tags: TagRepository,
    cards: ItemCardSource,
    reminders: ReminderRepository,
) : ItemDetailViewModel(savedStateHandle, ItemType.DECISION, links, tags, cards, reminders) {

    var decision by mutableStateOf(DecisionEntity())
        private set
    var options by mutableStateOf<List<OptionLine>>(emptyList())
        private set
    var criteria by mutableStateOf<List<CriterionLine>>(emptyList())
        private set

    /** Scores by (option key, criterion key), 1 to 5. */
    var scores by mutableStateOf<Map<Pair<Long, Long>, Int>>(emptyMap())
        private set

    /** Shown while open once asked for, or whenever there are criteria. */
    var weighing by mutableStateOf(false)
        private set

    private var nextKey = 1L
    private fun key() = nextKey++

    val frozen: Boolean get() = decision.status.frozen

    val notes: StateFlow<List<DecisionNoteEntity>> = itemId
        .flatMapLatest { id -> if (id == 0L) flowOf(emptyList()) else repository.observeNotes(id) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /** The decision this one revisits. */
    var revisits by mutableStateOf<DecisionEntity?>(null)
        private set

    /** Later decisions that revisit this one. */
    val revisitedBy: StateFlow<List<DecisionEntity>> = itemId
        .flatMapLatest { id -> if (id == 0L) flowOf(emptyList()) else repository.observeRevisitsOf(id) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /** Set once Revisit has made the new decision; the screen opens it. */
    var revisited by mutableStateOf<Long?>(null)
        private set

    init {
        val id = itemId.value
        if (id != 0L) viewModelScope.launch {
            decision = repository.get(id) ?: return@launch onMissing()
            load(repository.parts(id))
            revisits = decision.revisits?.let { repository.get(it) }
            markClean()
        } else {
            options = listOf(OptionLine(key(), ""), OptionLine(key(), ""))
        }
        markClean()
    }

    private fun load(parts: DecisionParts) {
        val optionKeys = parts.options.map { key() }
        val criterionKeys = parts.criteria.map { key() }
        options = parts.options.mapIndexed { i, o -> OptionLine(optionKeys[i], o.title, o.pros, o.cons) }
        criteria = parts.criteria.mapIndexed { i, c -> CriterionLine(criterionKeys[i], c.title, c.weight) }
        scores = parts.scores.mapNotNull { (at, score) ->
            val o = optionKeys.getOrNull(at.first) ?: return@mapNotNull null
            val c = criterionKeys.getOrNull(at.second) ?: return@mapNotNull null
            (o to c) to score
        }.toMap()
        weighing = criteria.isNotEmpty()
    }

    override fun formState(): Any = listOf(decision, options, criteria, scores)

    fun update(transform: (DecisionEntity) -> DecisionEntity) {
        decision = transform(decision)
    }

    // Options.

    fun addOption() {
        if (frozen) return
        options = options + OptionLine(key(), "")
    }

    fun updateOption(key: Long, transform: (OptionLine) -> OptionLine) {
        if (frozen) return
        options = options.map { if (it.key == key) transform(it) else it }
    }

    fun removeOption(key: Long) {
        if (frozen) return
        val at = options.indexOfFirst { it.key == key }
        if (at < 0) return
        options = options.filterNot { it.key == key }
        scores = scores.filterKeys { it.first != key }
        decision = decision.copy(
            chosen = when {
                decision.chosen == at -> -1
                decision.chosen > at -> decision.chosen - 1
                else -> decision.chosen
            },
        )
    }

    fun choose(key: Long) {
        if (frozen) return
        val at = options.indexOfFirst { it.key == key }
        decision = decision.copy(chosen = if (decision.chosen == at) -1 else at)
    }

    // Criteria and scores.

    fun startWeighing() {
        weighing = true
        if (criteria.isEmpty()) addCriterion()
    }

    fun addCriterion() {
        if (frozen) return
        criteria = criteria + CriterionLine(key(), "")
    }

    fun updateCriterion(key: Long, transform: (CriterionLine) -> CriterionLine) {
        if (frozen) return
        criteria = criteria.map { if (it.key == key) transform(it).let { c -> c.copy(weight = c.weight.coerceIn(1, 5)) } else it }
    }

    fun removeCriterion(key: Long) {
        if (frozen) return
        criteria = criteria.filterNot { it.key == key }
        scores = scores.filterKeys { it.second != key }
        if (criteria.isEmpty()) weighing = false
    }

    /** Sets option [option]'s score on criterion [criterion]; the same score again clears it. */
    fun score(option: Long, criterion: Long, score: Int) {
        if (frozen) return
        val at = option to criterion
        scores = if (scores[at] == score) scores - at else scores + (at to score.coerceIn(DecisionMatrix.MIN, DecisionMatrix.MAX))
    }

    /** Each option's total, 0 to 1, in option order. */
    val totals: List<Double?>
        get() = DecisionMatrix.totals(
            options.size,
            criteria.map { it.weight },
            scores.mapNotNull { (at, s) ->
                val o = options.indexOfFirst { it.key == at.first }
                val c = criteria.indexOfFirst { it.key == at.second }
                if (o < 0 || c < 0) null else (o to c) to s
            }.toMap(),
        )

    // Saving, deciding and reviewing.

    private fun parts(): DecisionParts {
        val kept = options.filter { it.title.isNotBlank() }
        val keptCriteria = criteria.filter { it.title.isNotBlank() }
        return DecisionParts(
            options = kept.map { DecisionOptionEntity(decisionId = 0, position = 0, title = it.title.trim(), pros = it.pros.trim(), cons = it.cons.trim()) },
            criteria = keptCriteria.map { DecisionCriterionEntity(decisionId = 0, position = 0, title = it.title.trim(), weight = it.weight) },
            scores = scores.mapNotNull { (at, s) ->
                val o = kept.indexOfFirst { it.key == at.first }
                val c = keptCriteria.indexOfFirst { it.key == at.second }
                if (o < 0 || c < 0) null else (o to c) to s
            }.toMap(),
        )
    }

    /** The chosen option's position once blank options are left out. */
    private fun chosenKept(): Int {
        val chosen = options.getOrNull(decision.chosen) ?: return -1
        return options.filter { it.title.isNotBlank() }.indexOfFirst { it.key == chosen.key }
    }

    fun save(close: Boolean) {
        if (decision.question.isBlank()) {
            message = "Say what is being decided"
            return
        }
        store(decision, close)
    }

    private fun store(toSave: DecisionEntity, close: Boolean, after: String? = null) {
        val parts = if (decision.status.frozen) null else parts()
        val clean = toSave.copy(
            id = itemId.value,
            question = toSave.question.trim(),
            context = toSave.context.trim(),
            reasons = toSave.reasons.trim(),
            expected = toSave.expected.trim(),
            premortem = toSave.premortem.trim(),
            outcome = toSave.outcome.trim(),
            lessons = toSave.lessons.trim(),
            chosen = if (parts == null) toSave.chosen else chosenKept(),
        )
        viewModelScope.launch {
            val id = if (parts == null) {
                // Frozen before this save: only the review, its date and the like changed; the parts stay as stored.
                repository.save(clean, repository.parts(clean.id))
            } else {
                repository.save(clean, parts)
            }
            decision = clean
            if (parts != null) load(repository.parts(id))
            onSaved(id, close)
            if (after != null) message = after
        }
    }

    /** Why deciding can't happen yet, or null. */
    val cannotDecide: String?
        get() = when {
            decision.question.isBlank() -> "Say what is being decided first."
            options.count { it.title.isNotBlank() } < 1 -> "Add the options first."
            options.getOrNull(decision.chosen)?.title.isNullOrBlank() -> "Choose an option first: tap Choose on it."
            else -> null
        }

    /**
     * Decides: what was written is kept from now on. A review date gets a reminder at 9:00 that day,
     * and the decision this one revisits is superseded.
     */
    fun decide() {
        if (frozen || cannotDecide != null) return
        decision.reviewOn?.let { addReminder(at9(it)) }
        val decided = decision.copy(status = DecisionStatus.DECIDED, decidedAt = System.currentTimeMillis())
        store(decided, close = false, after = "Decided. It's kept as it is now; add notes or review it later.")
    }

    /** A new review date while decided; its reminder moves with it. */
    fun setReviewOn(date: LocalDate?) {
        val old = decision.reviewOn
        if (frozen && old != null) removeReminder(at9(old))
        decision = decision.copy(reviewOn = date)
        if (frozen && date != null && decision.status == DecisionStatus.DECIDED) addReminder(at9(date))
    }

    fun setVerdict(verdict: DecisionVerdict) {
        decision = decision.copy(verdict = if (decision.verdict == verdict) DecisionVerdict.NONE else verdict)
    }

    fun markReviewed() {
        if (decision.status != DecisionStatus.DECIDED) return
        if (decision.outcome.isBlank()) {
            message = "Write what happened first"
            return
        }
        decision.reviewOn?.let { removeReminder(at9(it)) }
        store(decision.copy(status = DecisionStatus.REVIEWED, reviewedAt = System.currentTimeMillis()), close = false, after = "Reviewed")
    }

    fun revisit() {
        val id = itemId.value
        if (id == 0L || !frozen) return
        viewModelScope.launch { revisited = repository.revisit(id) }
    }

    fun revisitOpened() {
        revisited = null
    }

    fun addNote(text: String) {
        val id = itemId.value
        if (id == 0L || text.isBlank()) return
        viewModelScope.launch { repository.addNote(id, text) }
    }

    fun deleteNote(noteId: Long) {
        viewModelScope.launch { repository.deleteNote(noteId) }
    }

    fun delete() = deleteThen { repository.delete(it) }

    private fun at9(date: LocalDate): Long = date.atTime(LocalTime.of(9, 0)).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
}
