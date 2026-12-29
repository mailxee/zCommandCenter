package com.example.xcommandcenter.ui.common

import com.example.xcommandcenter.data.entity.ScheduleEntity
import com.example.xcommandcenter.data.entity.PersonEntity
import com.example.xcommandcenter.data.repository.PersonLists
import com.example.xcommandcenter.data.repository.PersonRepository
import com.example.xcommandcenter.data.repository.IdeaRepository
import com.example.xcommandcenter.data.repository.GlossaryRepository
import com.example.xcommandcenter.domain.Glossary
import com.example.xcommandcenter.data.entity.BlockEntity
import com.example.xcommandcenter.data.entity.BookWithProgress
import com.example.xcommandcenter.data.entity.ItemIndexEntry
import com.example.xcommandcenter.data.entity.NoteEntity
import com.example.xcommandcenter.data.entity.PlanEntity
import com.example.xcommandcenter.data.entity.QuoteEntity
import com.example.xcommandcenter.data.entity.TagEntity
import com.example.xcommandcenter.data.repository.BlockRepository
import com.example.xcommandcenter.data.repository.BookRepository
import com.example.xcommandcenter.data.repository.HabitRepository
import com.example.xcommandcenter.data.repository.LinkRepository
import com.example.xcommandcenter.data.repository.NoteRepository
import com.example.xcommandcenter.data.repository.PlanRepository
import com.example.xcommandcenter.data.repository.QuoteRepository
import com.example.xcommandcenter.data.repository.ReminderRepository
import com.example.xcommandcenter.data.repository.ScheduleRepository
import com.example.xcommandcenter.data.repository.TagRepository
import com.example.xcommandcenter.data.repository.TaskRepository
import com.example.xcommandcenter.domain.ItemRef
import com.example.xcommandcenter.domain.ItemType
import com.example.xcommandcenter.domain.today
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import java.time.LocalDate

/** The control a card carries in its own tab, so the same card can offer it elsewhere. */
sealed interface CardControl {
    data class Task(val completed: Boolean) : CardControl

    data class Plan(val plan: PlanEntity) : CardControl

    /** Only for a habit scheduled today. */
    data class Habit(val positive: Boolean, val markedToday: Boolean) : CardControl
}

/** Everything an item's card shows. */
data class ItemCardData(
    val entry: ItemIndexEntry,
    val text: CardText,
    val tags: List<TagEntity> = emptyList(),
    val links: List<ItemIndexEntry> = emptyList(),
    val control: CardControl? = null,
    val reminder: String? = null,
) {
    val ref: ItemRef get() = entry.ref
}

/**
 * Card data for every item, built as the tabs build it, for showing linked items as cards on
 * detail pages; plus the actions behind the cards' controls. Chapters are not included: they have
 * no tab card, and [chapterCardText] makes one from the link entry.
 */
class ItemCardSource(
    private val tasks: TaskRepository,
    private val habits: HabitRepository,
    private val plans: PlanRepository,
    private val notes: NoteRepository,
    private val books: BookRepository,
    private val quotes: QuoteRepository,
    private val blocks: BlockRepository,
    private val people: PersonRepository,
    private val ideas: IdeaRepository,
    /** Not card data, but every detail page shows definitions (an idea's kind, a link's label), so they come from here too. */
    glossary: GlossaryRepository,
    private val schedules: ScheduleRepository,
    private val links: LinkRepository,
    private val tags: TagRepository,
    private val reminders: ReminderRepository,
    /** How many images each item has (§2.100). */
    private val imageCounts: Flow<Map<ItemRef, Int>> = kotlinx.coroutines.flow.flowOf(emptyMap()),
    private val decisions: com.example.xcommandcenter.data.repository.DecisionRepository? = null,
) {
    val terms: Flow<Glossary.Terms> = glossary.terms

    private val baseTexts: Flow<Map<ItemRef, Pair<CardText, CardControl?>>> = combine(
        combine(tasks.observeAll(), tasks.observeChecklistCounts(), ::Pair),
        combine(habits.observeAll(), habits.observeAllMarks(), plans.observeAll(), ::Triple),
        combine(
            notes.observeAll(), notes.observeListCounts(), books.observeAllWithProgress(), quotes.observeAll(),
            combine(blocks.observeAll(), schedules.schedules, people.observeAll(), people.observeLists(), ::BlocksAndPeople),
        ) { a, b, c, d, e ->
            NoteBookQuote(a, b, c, d, e.blocks, e.schedules.takeIf { it.size > 1 }?.associate { it.id to it.name }.orEmpty(), e.people, e.personLists)
        },
        today,
    ) { (taskList, checklists), (habitList, marks, planList), (noteList, listCounts, bookList, quoteList, blockList, scheduleNames, personList, personLists), today ->
        buildMap {
            taskList.forEach { put(ItemRef(ItemType.TASK, it.id), taskCardText(it, checklists[it.id]) to CardControl.Task(it.completed)) }
            habitList.forEach { habit ->
                val summary = habitSummary(habit, marks[habit.id].orEmpty(), today)
                val control = if (summary.scheduledToday) CardControl.Habit(summary.positive, summary.markedToday) else null
                put(ItemRef(ItemType.HABIT, habit.id), habitCardText(summary) to control)
            }
            planList.forEach { put(ItemRef(ItemType.PLAN, it.id), planCardText(it) to CardControl.Plan(it)) }
            noteList.forEach { put(ItemRef(ItemType.NOTE, it.id), noteCardText(it, listCounts[it.id] ?: 0) to null) }
            bookList.forEach { put(ItemRef(ItemType.BOOK, it.book.id), bookCardText(it) to null) }
            quoteList.forEach { put(ItemRef(ItemType.QUOTE, it.id), quoteCardText(it) to null) }
            blockList.forEach { put(ItemRef(ItemType.BLOCK, it.id), blockCardText(it, scheduleNames[it.scheduleId]) to null) }
            personList.forEach { put(ItemRef(ItemType.PERSON, it.id), personCardText(it, personLists[it.id]) to null) }
        }
    }

    /** Every item's card text and control, for desktop access's lists (§2.103). */
    val allTexts: Flow<Map<ItemRef, Pair<CardText, CardControl?>>> get() = texts

    private val decisionTexts: Flow<Map<ItemRef, Pair<CardText, CardControl?>>> =
        if (decisions == null) kotlinx.coroutines.flow.flowOf(emptyMap())
        else combine(decisions.observeAll(), decisions.observeOptionTitles(), today) { list, options, today ->
            list.associate { ItemRef(ItemType.DECISION, it.id) to (decisionCardText(it, options[it.id], today) to null) }
        }

    private val texts: Flow<Map<ItemRef, Pair<CardText, CardControl?>>> =
        combine(baseTexts, ideas.observeAll(), ideas.observeListCounts(), imageCounts, decisionTexts) { base, ideaList, ideaLists, images, decided ->
            val byId = ideaList.associateBy { it.id }
            val all = base + decided + ideaList.associate { ItemRef(ItemType.IDEA, it.id) to (ideaCardText(it, byId[it.parentId], listCount = ideaLists[it.id] ?: 0) to null) }
            if (images.isEmpty()) all else all.mapValues { (ref, v) -> v.first.withImages(images[ref]) to v.second }
        }

    private data class NoteBookQuote(
        val notes: List<NoteEntity>,
        val listCounts: Map<Long, Int>,
        val books: List<BookWithProgress>,
        val quotes: List<QuoteEntity>,
        val blocks: List<BlockEntity>,
        /** Schedule names by id, only when there are several to tell apart. */
        val scheduleNames: Map<Long, String>,
        val people: List<PersonEntity>,
        val personLists: Map<Long, PersonLists>,
    )

    private data class BlocksAndPeople(
        val blocks: List<BlockEntity>,
        val schedules: List<ScheduleEntity>,
        val people: List<PersonEntity>,
        val personLists: Map<Long, PersonLists>,
    )

    /** Each item's reminder line (see [reminderLine]); a habit's names its next reminder, so it needs the habit and its marks. */
    val reminderLines: Flow<Map<ItemRef, String>> =
        combine(reminders.observeAll(), habits.observeAll(), habits.observeAllMarks()) { byItem, habitList, marks ->
            val habitsById = habitList.associateBy { it.id }
            byItem.mapNotNull { (ref, times) ->
                val habit = if (ref.type == ItemType.HABIT) habitsById[ref.id] else null
                reminderLine(ref.type, times, habit = habit, marks = habit?.let { marks[it.id] }.orEmpty())?.let { ref to it }
            }.toMap()
        }

    /** Text, control, tags, links and reminder lines per item; the entry is filled in by [cardsFor]. */
    private val parts = combine(texts, tags.observeTagsByItem(), links.observeLinksByOwner(), reminderLines, ::CardParts)

    private data class CardParts(
        val texts: Map<ItemRef, Pair<CardText, CardControl?>>,
        val tagsByItem: Map<ItemRef, List<TagEntity>>,
        val linksByOwner: Map<ItemRef, List<ItemIndexEntry>>,
        val reminderLines: Map<ItemRef, String>,
    )

    /**
     * Cards for [entries] (the items linked to [self]), in the same order. Each card's link lines
     * leave out [self], whose page the cards are shown on.
     */
    fun cardsFor(self: ItemRef, entries: Flow<List<ItemIndexEntry>>): Flow<List<ItemCardData>> =
        combine(entries, parts) { list, (texts, tagsByItem, linksByOwner, reminderLines) ->
            list.map { entry ->
                val (text, control) = texts[entry.ref] ?: (chapterCardText(entry) to null)
                ItemCardData(
                    entry = entry,
                    text = text,
                    tags = tagsByItem[entry.ref].orEmpty(),
                    links = linksByOwner[entry.ref].orEmpty().filter { it.ref != self },
                    control = control,
                    reminder = reminderLines[entry.ref],
                )
            }
        }

    suspend fun setTaskCompleted(id: Long, completed: Boolean) {
        tasks.setCompleted(id, completed)
    }

    /** Returns the number of open subplans; the plan is completed only when that is 0. */
    suspend fun completePlan(id: Long): Int = plans.complete(id)

    suspend fun completePlanWithSubplans(id: Long) = plans.completeWithSubplans(id)

    suspend fun reopenPlan(id: Long) = plans.reopen(id)

    suspend fun toggleHabitToday(id: Long) = habits.toggleMark(id, LocalDate.now())

    /** A [HabitMarker] for a page, asking for the time taken where a habit records it. */
    fun habitMarker(scope: kotlinx.coroutines.CoroutineScope) = HabitMarker(habits, scope)
}
