package com.example.xcommandcenter.data.backup

import com.example.xcommandcenter.data.db.AppDatabase.Companion.FIRST_SCHEDULE
import com.example.xcommandcenter.data.entity.BlockEntity
import com.example.xcommandcenter.data.entity.BookEntity
import com.example.xcommandcenter.data.entity.ChapterEntity
import com.example.xcommandcenter.data.entity.DecisionCriterionEntity
import com.example.xcommandcenter.data.entity.DecisionEntity
import com.example.xcommandcenter.data.entity.DecisionNoteEntity
import com.example.xcommandcenter.data.entity.DecisionOptionEntity
import com.example.xcommandcenter.data.entity.DecisionScoreEntity
import com.example.xcommandcenter.domain.DecisionStatus
import com.example.xcommandcenter.domain.DecisionVerdict
import com.example.xcommandcenter.data.entity.ChecklistItemEntity
import com.example.xcommandcenter.data.entity.GlossaryEntity
import com.example.xcommandcenter.data.entity.HabitEntity
import com.example.xcommandcenter.data.entity.HabitMarkEntity
import com.example.xcommandcenter.data.entity.IdeaEntity
import com.example.xcommandcenter.data.entity.IdeaListItemEntity
import com.example.xcommandcenter.data.entity.ImageEntity
import com.example.xcommandcenter.data.entity.ItemLevelEntity
import com.example.xcommandcenter.data.entity.ItemTagEntity
import com.example.xcommandcenter.data.entity.LinkEntity
import com.example.xcommandcenter.data.entity.LinkLabelEntity
import com.example.xcommandcenter.data.entity.NoteEntity
import com.example.xcommandcenter.data.entity.NoteListItemEntity
import com.example.xcommandcenter.data.entity.PersonEntity
import com.example.xcommandcenter.data.entity.PersonItemEntity
import com.example.xcommandcenter.data.entity.PersonProfileEntity
import com.example.xcommandcenter.data.entity.PlanEntity
import com.example.xcommandcenter.data.entity.QuoteEntity
import com.example.xcommandcenter.data.entity.ReminderEntity
import com.example.xcommandcenter.data.entity.ScheduleEntity
import com.example.xcommandcenter.data.entity.TagEntity
import com.example.xcommandcenter.data.entity.TaskEntity
import com.example.xcommandcenter.domain.HabitCategory
import com.example.xcommandcenter.domain.IdeaKind
import com.example.xcommandcenter.domain.ItemRef
import com.example.xcommandcenter.domain.ItemStyle
import com.example.xcommandcenter.domain.ItemStyles
import com.example.xcommandcenter.domain.ItemType
import com.example.xcommandcenter.domain.PlanTree
import com.example.xcommandcenter.domain.PlanRole
import com.example.xcommandcenter.domain.Priority
import com.example.xcommandcenter.domain.Recurrence
import com.example.xcommandcenter.domain.RecurrenceType
import com.example.xcommandcenter.domain.StyleColor
import com.example.xcommandcenter.domain.StyleFont
import com.example.xcommandcenter.domain.TabMode
import com.example.xcommandcenter.domain.TabModes
import com.example.xcommandcenter.domain.TabOrder
import com.example.xcommandcenter.domain.Visibility
import com.example.xcommandcenter.domain.shortName
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** Everything the app stores, as it goes into or comes out of a workbook. */
data class BackupData(
    val tasks: List<TaskEntity> = emptyList(),
    val habits: List<HabitEntity> = emptyList(),
    val habitMarks: List<HabitMarkEntity> = emptyList(),
    val plans: List<PlanEntity> = emptyList(),
    val notes: List<NoteEntity> = emptyList(),
    val books: List<BookEntity> = emptyList(),
    val chapters: List<ChapterEntity> = emptyList(),
    val quotes: List<QuoteEntity> = emptyList(),
    val links: List<LinkEntity> = emptyList(),
    val tags: List<TagEntity> = emptyList(),
    val itemTags: List<ItemTagEntity> = emptyList(),
    val checklistItems: List<ChecklistItemEntity> = emptyList(),
    val noteListItems: List<NoteListItemEntity> = emptyList(),
    val reminders: List<ReminderEntity> = emptyList(),
    val blocks: List<BlockEntity> = emptyList(),
    val schedules: List<ScheduleEntity> = emptyList(),
    val people: List<PersonEntity> = emptyList(),
    val personProfiles: List<PersonProfileEntity> = emptyList(),
    val personItems: List<PersonItemEntity> = emptyList(),
    val ideas: List<IdeaEntity> = emptyList(),
    val linkLabels: List<LinkLabelEntity> = emptyList(),
    val glossary: List<GlossaryEntity> = emptyList(),
    val ideaListItems: List<IdeaListItemEntity> = emptyList(),
    /** Which image files go with which person, idea or note (§2.100); null when a workbook has no Images sheet, so the ones there are kept. */
    val images: List<ImageEntity>? = null,
    /** The website levels chosen on purpose (§2.101); null when a workbook has no Levels sheet, so the ones there are kept. */
    val levels: List<ItemLevelEntity>? = null,
    /** Decisions with their parts (§2.105); null when a workbook has no Decisions sheet, so the ones there are kept. */
    val decisions: DecisionBackup? = null,
) {
    val itemCount: Int get() = tasks.size + habits.size + plans.size + notes.size + books.size + quotes.size + blocks.size + people.size + ideas.size +
        (decisions?.decisions?.size ?: 0)
}

/** The Decisions tab's rows: decisions, their options, criteria, scores and notes. */
data class DecisionBackup(
    val decisions: List<DecisionEntity> = emptyList(),
    val options: List<DecisionOptionEntity> = emptyList(),
    val criteria: List<DecisionCriterionEntity> = emptyList(),
    val scores: List<DecisionScoreEntity> = emptyList(),
    val notes: List<DecisionNoteEntity> = emptyList(),
)

/** A problem that stops an import; [message] says where, in words the user can act on. */
class ImportException(message: String) : Exception(message)

/**
 * The workbook layout: one sheet per tab (in the user's tab order), then Checklists, Note lists, Idea lists,
 * Profiles and Person items (a person's two lists), Chapters,
 * Habit history, Links, Tags, Images, Levels (website levels chosen), Reminders, Settings (the tab order and each tab's item style) and
 * Schedules (the Schedule tab's schedules, which is on show, and automatic switching), so
 * that an import restores everything. Columns are found by header name, so
 * reordering columns in Excel is fine. Ids tie rows together; a blank id gets a new one.
 * Enums are written as their labels ("Medium", "Every N days") and read by label or name.
 */
object BackupFormat {
    const val CHAPTERS = "Chapters"
    const val HABIT_HISTORY = "Habit history"
    const val LINKS = "Links"
    const val TAGS = "Tags"
    const val IMAGES = "Images"
    const val LEVELS = "Levels"
    const val CHECKLISTS = "Checklists"
    const val NOTE_LISTS = "Note lists"
    const val IDEA_LISTS = "Idea lists"
    const val PROFILES = "Profiles"
    const val PERSON_ITEMS = "Person items"
    const val REMINDERS = "Reminders"
    const val LINK_LABELS = "Link labels"
    const val GLOSSARY = "Glossary"
    const val SETTINGS = "Settings"
    const val SCHEDULES = "Schedules"
    const val DECISION_OPTIONS = "Decision options"
    const val DECISION_CRITERIA = "Decision criteria"
    const val DECISION_SCORES = "Decision scores"
    const val DECISION_NOTES = "Decision notes"

    private val dateTime = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")
    /** For moments other apps may correlate with (a task completed, a habit marked), to the second. */
    private val dateTimeSeconds = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")
    private val clock = DateTimeFormatter.ofPattern("HH:mm")
    private val excelEpoch = LocalDate.of(1899, 12, 30)

    // --- export ---

    fun toSheets(
        data: BackupData,
        tabOrder: List<ItemType>,
        zone: ZoneId = ZoneId.systemDefault(),
        styles: ItemStyles = ItemStyles(),
        tabModes: TabModes = TabModes(),
        scheduleChoice: BackupScheduleChoice = BackupScheduleChoice(),
        hiddenTabs: Set<ItemType> = emptySet(),
    ): List<Sheet> {
        fun time(millis: Long?) = millis?.let { Instant.ofEpochMilli(it).atZone(zone).toLocalDateTime().format(dateTime) }.orEmpty()
        fun moment(millis: Long?) = millis?.let { Instant.ofEpochMilli(it).atZone(zone).toLocalDateTime().format(dateTimeSeconds) }.orEmpty()
        fun bool(b: Boolean) = if (b) "TRUE" else "FALSE"
        fun days(mask: Int) = Recurrence.daysFromMask(mask).sorted().joinToString(", ") { it.shortName() }
        val titles = titlesByRef(data)
        fun title(ref: ItemRef) = titles[ref].orEmpty()

        val tabSheets = mapOf(
            ItemType.TASK to Sheet(
                ItemType.TASK.tabLabel,
                listOf(listOf("ID", "Title", "Description", "Due date", "Priority", "Completed", "Repeat", "Weekdays", "Day of month", "Every N days", "Next created", "Created", "Order", "Every N months", "Every N weeks", "Completed at", "Changed at")) +
                    data.tasks.map {
                        listOf(
                            it.id.toString(), it.title, it.description, it.dueDate?.toString().orEmpty(),
                            it.priority.label, bool(it.completed), it.recurrenceType?.label.orEmpty(),
                            if (it.recurrenceType.usesWeekdays()) days(it.weekdays) else "",
                            if (it.recurrenceType.usesDayOfMonth()) it.dayOfMonth.toString() else "",
                            if (it.recurrenceType == RecurrenceType.EVERY_N_DAYS) it.intervalDays.toString() else "",
                            bool(it.nextCreated), time(it.createdAt), it.sortOrder.toString(),
                            if (it.recurrenceType == RecurrenceType.EVERY_N_MONTHS) it.intervalDays.toString() else "",
                            if (it.recurrenceType == RecurrenceType.EVERY_N_WEEKS) it.intervalDays.toString() else "",
                            moment(it.completedAt), moment(it.updatedAt),
                        )
                    },
            ),
            ItemType.HABIT to Sheet(
                ItemType.HABIT.tabLabel,
                listOf(listOf("ID", "Name", "Category", "Repeat", "Weekdays", "Day of month", "Every N days", "Start date", "Notes", "Created", "Order", "Priority", "Every N months", "Every N weeks", "Record time", "Target minutes")) +
                    data.habits.map {
                        listOf(
                            it.id.toString(), it.name, it.category.label, it.recurrenceType.label,
                            if (it.recurrenceType.usesWeekdays()) days(it.weekdays) else "",
                            if (it.recurrenceType.usesDayOfMonth()) it.dayOfMonth.toString() else "",
                            if (it.recurrenceType == RecurrenceType.EVERY_N_DAYS) it.intervalDays.toString() else "",
                            it.startDate.toString(), it.notes, time(it.createdAt), it.sortOrder.toString(),
                            it.priority.label,
                            if (it.recurrenceType == RecurrenceType.EVERY_N_MONTHS) it.intervalDays.toString() else "",
                            if (it.recurrenceType == RecurrenceType.EVERY_N_WEEKS) it.intervalDays.toString() else "",
                            bool(it.recordTime), it.targetMinutes?.toString().orEmpty(),
                        )
                    },
            ),
            ItemType.PLAN to Sheet(
                ItemType.PLAN.tabLabel,
                listOf(listOf("ID", "Title", "Description", "Parent ID", "Completed", "Created", "Order", "Priority", "Default for")) +
                    data.plans.map {
                        listOf(
                            it.id.toString(), it.title, it.description, it.parentId?.toString().orEmpty(), bool(it.completed), time(it.createdAt),
                            it.sortOrder.toString(), it.priority.label, it.role?.let(::roleText).orEmpty(),
                        )
                    },
            ),
            ItemType.NOTE to Sheet(
                ItemType.NOTE.tabLabel,
                listOf(listOf("ID", "Title", "Body", "Priority", "Created", "Order")) +
                    data.notes.map { listOf(it.id.toString(), it.title, it.body, it.priority.label, time(it.createdAt), it.sortOrder.toString()) },
            ),
            ItemType.BOOK to Sheet(
                ItemType.BOOK.tabLabel,
                listOf(listOf("ID", "Title", "Author", "Description", "Read count", "Internalized", "Created", "Order", "Priority")) +
                    data.books.map {
                        listOf(
                            it.id.toString(), it.title, it.author, it.description, it.readCount.toString(), bool(it.internalized),
                            time(it.createdAt), it.sortOrder.toString(), it.priority.label,
                        )
                    },
            ),
            ItemType.QUOTE to Sheet(
                ItemType.QUOTE.tabLabel,
                listOf(listOf("ID", "Text", "Source", "Author", "Created", "Order", "Priority")) +
                    data.quotes.map {
                        listOf(it.id.toString(), it.text, it.source, it.author, time(it.createdAt), it.sortOrder.toString(), it.priority.label)
                    },
            ),
            ItemType.PERSON to Sheet(
                ItemType.PERSON.tabLabel,
                listOf(listOf("ID", "Name", "Bio", "Created", "Order", "Priority")) +
                    data.people.map { listOf(it.id.toString(), it.name, it.bio, time(it.createdAt), it.sortOrder.toString(), it.priority.label) },
            ),
            // Only with decisions read from the app: a workbook made without them stays as before.
            ItemType.DECISION to data.decisions?.let { decisions -> Sheet(
                ItemType.DECISION.tabLabel,
                listOf(
                    listOf(
                        "ID", "Question", "Context", "Easy to undo", "Status", "Chosen option", "Why", "Expected", "Confidence", "Pre-mortem",
                        "Review on", "Decided at", "Outcome", "Verdict", "Lessons", "Reviewed at", "Revisits ID", "Created", "Order", "Priority",
                    ),
                ) + decisions.decisions.map {
                    listOf(
                        it.id.toString(), it.question, it.context, bool(it.reversible), it.status.label,
                        if (it.chosen >= 0) (it.chosen + 1).toString() else "", it.reasons, it.expected, it.confidence?.toString().orEmpty(),
                        it.premortem, it.reviewOn?.toString().orEmpty(), moment(it.decidedAt), it.outcome,
                        if (it.verdict == DecisionVerdict.NONE) "" else it.verdict.label, it.lessons, moment(it.reviewedAt),
                        it.revisits?.toString().orEmpty(), time(it.createdAt), it.sortOrder.toString(), it.priority.label,
                    )
                },
            ) },
            ItemType.IDEA to Sheet(
                ItemType.IDEA.tabLabel,
                listOf(listOf("ID", "Idea", "Kind", "Explanation", "Parent ID", "Created", "Order", "Priority", "Starred")) +
                    data.ideas.map {
                        listOf(
                            it.id.toString(), it.title, it.kind.label, it.body, it.parentId?.toString().orEmpty(), time(it.createdAt),
                            it.sortOrder.toString(), it.priority.label, time(it.starredAt),
                        )
                    },
            ),
            ItemType.BLOCK to Sheet(
                ItemType.BLOCK.tabLabel,
                listOf(listOf("ID", "Title", "Start", "End", "Notes", "Created", "Schedule ID", "Schedule")) +
                    data.blocks.map {
                        listOf(
                            it.id.toString(), it.title, clockText(it.startMinute), clockText(it.endMinute), it.notes, time(it.createdAt),
                            it.scheduleId.toString(), data.schedules.firstOrNull { s -> s.id == it.scheduleId }?.name.orEmpty(),
                        )
                    },
            ),
        )
        val chapters = Sheet(
            CHAPTERS,
            listOf(listOf("ID", "Book ID", "Book", "Position", "Title", "Read count", "Internalized", "Created")) +
                data.chapters.sortedWith(compareBy({ it.bookId }, { it.position })).map {
                    listOf(
                        it.id.toString(), it.bookId.toString(), title(ItemRef(ItemType.BOOK, it.bookId)), (it.position + 1).toString(),
                        it.title, it.readCount.toString(), bool(it.internalized), time(it.createdAt),
                    )
                },
        )
        val checklists = Sheet(
            CHECKLISTS,
            listOf(listOf("Task ID", "Task", "Position", "Item", "Done")) +
                data.checklistItems.sortedWith(compareBy({ it.taskId }, { it.position })).map {
                    listOf(it.taskId.toString(), title(ItemRef(ItemType.TASK, it.taskId)), (it.position + 1).toString(), it.text, bool(it.done))
                },
        )
        val noteLists = Sheet(
            NOTE_LISTS,
            listOf(listOf("Note ID", "Note", "Position", "Item")) +
                data.noteListItems.sortedWith(compareBy({ it.noteId }, { it.position })).map {
                    listOf(it.noteId.toString(), title(ItemRef(ItemType.NOTE, it.noteId)), (it.position + 1).toString(), it.text)
                },
        )
        val ideaLists = Sheet(
            IDEA_LISTS,
            listOf(listOf("Idea ID", "Idea", "Position", "Item")) +
                data.ideaListItems.sortedWith(compareBy({ it.ideaId }, { it.position })).map {
                    listOf(it.ideaId.toString(), title(ItemRef(ItemType.IDEA, it.ideaId)), (it.position + 1).toString(), it.text)
                },
        )
        val profiles = Sheet(
            PROFILES,
            listOf(listOf("Person ID", "Person", "Position", "Profile")) +
                data.personProfiles.sortedWith(compareBy({ it.personId }, { it.position })).map {
                    listOf(it.personId.toString(), title(ItemRef(ItemType.PERSON, it.personId)), (it.position + 1).toString(), it.url)
                },
        )
        val personItems = Sheet(
            PERSON_ITEMS,
            listOf(listOf("Person ID", "Person", "Position", "Item")) +
                data.personItems.sortedWith(compareBy({ it.personId }, { it.position })).map {
                    listOf(it.personId.toString(), title(ItemRef(ItemType.PERSON, it.personId)), (it.position + 1).toString(), it.text)
                },
        )
        val history = Sheet(
            HABIT_HISTORY,
            listOf(listOf("Habit ID", "Habit", "Date", "Marked at", "Minutes")) +
                data.habitMarks.sortedWith(compareBy({ it.habitId }, { it.date })).map {
                    listOf(it.habitId.toString(), title(ItemRef(ItemType.HABIT, it.habitId)), it.date.toString(), moment(it.markedAt), it.minutes?.toString().orEmpty())
                },
        )
        val links = Sheet(
            LINKS,
            listOf(listOf("Type A", "ID A", "Title A", "Type B", "ID B", "Title B", "Created", "Label ID", "Label reads from")) +
                data.links.map {
                    val a = ItemRef(it.aType, it.aId)
                    val b = ItemRef(it.bType, it.bId)
                    listOf(
                        a.type.singular, a.id.toString(), title(a), b.type.singular, b.id.toString(), title(b), time(it.createdAt),
                        it.labelId?.toString().orEmpty(), if (it.labelId == null) "" else if (it.labelFromA) "A" else "B",
                    )
                },
        )
        val glossary = Sheet(
            GLOSSARY,
            listOf(listOf("Term", "Definition")) + data.glossary.sortedBy { it.key }.map { listOf(it.key, it.definition) },
        )
        val linkLabels = Sheet(
            LINK_LABELS,
            listOf(listOf("ID", "One way", "Other way", "Key", "Order")) +
                data.linkLabels.map { listOf(it.id.toString(), it.forward, it.backward.orEmpty(), it.key.orEmpty(), it.sortOrder.toString()) },
        )
        val tagNames = data.tags.associate { it.id to it.name }
        val tags = Sheet(
            TAGS,
            listOf(listOf("Type", "ID", "Title", "Tag")) +
                data.itemTags.sortedWith(compareBy({ it.type }, { it.itemId })).map {
                    val ref = ItemRef(it.type, it.itemId)
                    listOf(ref.type.singular, ref.id.toString(), title(ref), tagNames[it.tagId].orEmpty())
                },
        )
        val images = Sheet(
            IMAGES,
            listOf(listOf("Type", "ID", "Title", "File", "Position")) +
                data.images.orEmpty().sortedWith(compareBy({ it.ownerType }, { it.ownerId }, { it.position })).map {
                    val ref = ItemRef(it.ownerType, it.ownerId)
                    listOf(ref.type.singular, ref.id.toString(), title(ref), it.fileName, it.position.toString())
                },
        )
        // Only the levels chosen on purpose; the rest follow their default or their parent (§2.101).
        val levels = Sheet(
            LEVELS,
            listOf(listOf("Type", "ID", "Title", "Level")) +
                data.levels.orEmpty().sortedWith(compareBy({ it.itemType }, { it.itemId })).map {
                    val ref = ItemRef(it.itemType, it.itemId)
                    listOf(ref.type.singular, ref.id.toString(), title(ref), it.level.label)
                },
        )
        val reminders = Sheet(
            REMINDERS,
            listOf(listOf("Type", "ID", "Title", "Reminder")) +
                data.reminders.sortedWith(compareBy({ it.itemType }, { it.itemId }, { it.time })).map {
                    // A habit's and a block's reminder is a time of day; anything else's a date and time.
                    val at = if (it.itemType.remindsDaily) it.timeOfDay.format(clock) else time(it.time)
                    listOf(it.itemType.singular, it.itemId.toString(), title(it.ref), at)
                },
        )
        val settings = Sheet(
            SETTINGS,
            listOf(listOf("Tab", "Position", "Color", "Bold", "Italic", "Underline", "Font", "Mode", "Hidden")) +
                tabOrder.mapIndexed { index, tab ->
                    val style = styles[tab]
                    listOf(
                        tab.tabLabel, (index + 1).toString(), style.color.label, bool(style.bold), bool(style.italic), bool(style.underline),
                        style.font.label, tabModes.of(tab).label, bool(tab in hiddenTabs),
                    )
                },
        )
        val schedules = Sheet(
            SCHEDULES,
            listOf(listOf("ID", "Name", "Order", "Days", "Selected", "Switch automatically")) +
                data.schedules.map {
                    listOf(
                        it.id.toString(), it.name, it.sortOrder.toString(), days(it.days), bool(it.id == scheduleChoice.selectedId),
                        bool(scheduleChoice.automatic),
                    )
                },
        )
        val decisionSheets = data.decisions?.let { d ->
            fun name(id: Long) = title(ItemRef(ItemType.DECISION, id))
            listOf(
                Sheet(
                    DECISION_OPTIONS,
                    listOf(listOf("Decision ID", "Decision", "Position", "Option", "For", "Against")) +
                        d.options.sortedWith(compareBy({ it.decisionId }, { it.position })).map {
                            listOf(it.decisionId.toString(), name(it.decisionId), (it.position + 1).toString(), it.title, it.pros, it.cons)
                        },
                ),
                Sheet(
                    DECISION_CRITERIA,
                    listOf(listOf("Decision ID", "Decision", "Position", "Criterion", "Weight")) +
                        d.criteria.sortedWith(compareBy({ it.decisionId }, { it.position })).map {
                            listOf(it.decisionId.toString(), name(it.decisionId), (it.position + 1).toString(), it.title, it.weight.toString())
                        },
                ),
                Sheet(
                    DECISION_SCORES,
                    listOf(listOf("Decision ID", "Decision", "Option", "Criterion", "Score")) +
                        d.scores.sortedWith(compareBy({ it.decisionId }, { it.option }, { it.criterion })).map {
                            listOf(it.decisionId.toString(), name(it.decisionId), (it.option + 1).toString(), (it.criterion + 1).toString(), it.score.toString())
                        },
                ),
                Sheet(
                    DECISION_NOTES,
                    listOf(listOf("Decision ID", "Decision", "At", "Note")) +
                        d.notes.sortedWith(compareBy({ it.decisionId }, { it.at })).map { listOf(it.decisionId.toString(), name(it.decisionId), moment(it.at), it.text) },
                ),
            )
        }.orEmpty()
        return tabOrder.mapNotNull { tabSheets[it] } + listOf(checklists, noteLists, ideaLists, profiles, personItems) + decisionSheets +
            listOf(chapters, history, links, linkLabels, tags, images, levels, reminders, settings, schedules, glossary)
    }

    private fun titlesByRef(data: BackupData): Map<ItemRef, String> = buildMap {
        data.tasks.forEach { put(ItemRef(ItemType.TASK, it.id), it.title) }
        data.habits.forEach { put(ItemRef(ItemType.HABIT, it.id), it.name) }
        data.plans.forEach { put(ItemRef(ItemType.PLAN, it.id), it.title) }
        data.notes.forEach { put(ItemRef(ItemType.NOTE, it.id), it.title.ifBlank { it.body.take(40) }) }
        data.books.forEach { put(ItemRef(ItemType.BOOK, it.id), it.title) }
        data.chapters.forEach { put(ItemRef(ItemType.CHAPTER, it.id), it.title) }
        data.quotes.forEach { put(ItemRef(ItemType.QUOTE, it.id), it.text.take(40)) }
        data.blocks.forEach { put(ItemRef(ItemType.BLOCK, it.id), it.title) }
        data.people.forEach { put(ItemRef(ItemType.PERSON, it.id), it.name) }
        data.ideas.forEach { put(ItemRef(ItemType.IDEA, it.id), it.title) }
        data.decisions?.decisions?.forEach { put(ItemRef(ItemType.DECISION, it.id), it.question) }
    }

    /** A minute of the day as "HH:mm"; the end of the day, 1440, as "24:00". */
    private fun clockText(minute: Int): String = "%02d:%02d".format(minute / 60, minute % 60)

    // --- import ---

    /**
     * Parses a workbook written by [toSheets] (or edited in a spreadsheet app). The seven tab
     * sheets from before the Schedule tab must be present; the others, Schedule included, are optional. Rows that refer to missing items (a link
     * to a deleted task, a tag on an unknown id) are skipped and counted in [ImportResult.skipped].
     */
    fun fromSheets(given: List<Sheet>, zone: ZoneId = ZoneId.systemDefault(), now: Long = System.currentTimeMillis()): ImportResult {
        // An older workbook's goals come in as visions.
        val sheets = LegacyGoals.toVisions(given)
        val byName = sheets.associateBy { it.name.trim().lowercase() }
        fun sheet(name: String, required: Boolean): Table? {
            val s = byName[name.lowercase()] ?: return if (required) throw ImportException("The workbook has no \"$name\" sheet. Nothing was imported.") else null
            return Table(s, zone)
        }
        var skipped = 0

        val taskSheet = sheet(ItemType.TASK.tabLabel, true)!!
        val tasks = taskSheet.items("Title") { r ->
            val type = r.enum("Repeat", RecurrenceType.entries) { it.label }
            TaskEntity(
                id = r.id(), title = r.required("Title"), description = r.text("Description"), dueDate = r.date("Due date"),
                priority = r.enum("Priority", Priority.entries) { it.label } ?: Priority.MEDIUM,
                completed = r.bool("Completed"), createdAt = r.dateTime("Created") ?: now,
                completedAt = if (r.bool("Completed")) r.dateTime("Completed at") else null,
                recurrenceType = type, weekdays = r.weekdays("Weekdays"), dayOfMonth = r.int("Day of month", 1, 1..31),
                intervalDays = r.interval(type), nextCreated = r.bool("Next created"), sortOrder = r.order(),
                updatedAt = r.dateTime("Changed at"),
            ).also { if (type != null && it.dueDate == null) r.fail("A repeating task needs a due date") }
        }.withIds("Tasks") { t, id -> t.copy(id = id) }

        val habitSheet = sheet(ItemType.HABIT.tabLabel, true)!!
        val habits = habitSheet.items("Name") { r ->
            val type = r.enum("Repeat", RecurrenceType.entries) { it.label } ?: RecurrenceType.DAILY
            HabitEntity(
                id = r.id(), name = r.required("Name"),
                category = r.enum("Category", HabitCategory.entries) { it.label } ?: HabitCategory.POSITIVE,
                recurrenceType = type, weekdays = r.weekdays("Weekdays"), dayOfMonth = r.int("Day of month", 1, 1..31),
                intervalDays = r.interval(type),
                startDate = r.date("Start date") ?: LocalDate.now(zone), notes = r.text("Notes"), createdAt = r.dateTime("Created") ?: now,
                sortOrder = r.order(), priority = r.priority(),
                recordTime = r.bool("Record time"), targetMinutes = r.long("Target minutes")?.toInt()?.takeIf { it > 0 },
            ).also { if (it.recurrenceType.usesWeekdays() && it.weekdays == 0) r.fail("A weekly habit needs at least one weekday") }
        }.withIds("Habits") { h, id -> h.copy(id = id) }

        val rawPlans = sheet(ItemType.PLAN.tabLabel, true)!!.items("Title") { r ->
            PlanEntity(
                id = r.id(), title = r.required("Title"), description = r.text("Description"), parentId = r.long("Parent ID"),
                completed = r.bool("Completed"), createdAt = r.dateTime("Created") ?: now, sortOrder = r.order(), priority = r.priority(),
                role = r.enum("Default for", PlanRole.entries, ::roleText),
            )
        }.withIds(ItemType.PLAN.tabLabel) { p, id -> p.copy(id = id) }
        val plans = consistentPlans(rawPlans)

        val notes = sheet(ItemType.NOTE.tabLabel, true)!!.items("Title", "Body") { r ->
            NoteEntity(
                id = r.id(), title = r.text("Title"), body = r.text("Body"), createdAt = r.dateTime("Created") ?: now, sortOrder = r.order(),
                priority = r.priority(),
            )
        }.withIds("Notes") { n, id -> n.copy(id = id) }

        val books = sheet(ItemType.BOOK.tabLabel, true)!!.items("Title") { r ->
            BookEntity(
                id = r.id(), title = r.required("Title"), author = r.text("Author"), description = r.text("Description"),
                createdAt = r.dateTime("Created") ?: now, sortOrder = r.order(),
                readCount = r.int("Read count", 0, 0..1_000_000), internalized = r.bool("Internalized"), priority = r.priority(),
            )
        }.withIds("Books") { b, id -> b.copy(id = id) }

        val quotes = sheet(ItemType.QUOTE.tabLabel, true)!!.items("Text") { r ->
            QuoteEntity(
                id = r.id(), text = r.required("Text"), source = r.text("Source"), author = r.text("Author"),
                createdAt = r.dateTime("Created") ?: now, sortOrder = r.order(), priority = r.priority(),
            )
        }.withIds("Quotes") { q, id -> q.copy(id = id) }

        // Workbooks from before several schedules have none: everything goes into the first.
        val scheduleSheet = sheet(SCHEDULES, false)
        val schedules = scheduleSheet?.items("Name") { r ->
            ScheduleEntity(id = r.id(), name = r.required("Name"), sortOrder = r.order(), days = r.weekdays("Days"))
        }.orEmpty().withIds(SCHEDULES) { s, id -> s.copy(id = id) }
            .ifEmpty { listOf(ScheduleEntity(id = 1, name = FIRST_SCHEDULE)) }
        val scheduleChoice = scheduleSheet?.rows("Name")?.let { rows ->
            BackupScheduleChoice(
                selectedId = rows.zip(schedules).firstOrNull { (r, _) -> r.bool("Selected") }?.second?.id,
                automatic = rows.any { it.bool("Switch automatically") },
            )
        }
        val scheduleIds = schedules.map { it.id }.toSet()

        val blocks = sheet(ItemType.BLOCK.tabLabel, false)?.items("Title") { r ->
            val start = r.minuteOfDay("Start") ?: r.fail("Start is required")
            val end = r.minuteOfDay("End") ?: r.fail("End is required")
            if (end <= start) r.fail("End must be after Start")
            BlockEntity(
                id = r.id(), title = r.required("Title"), startMinute = start, endMinute = end, notes = r.text("Notes"), createdAt = r.dateTime("Created") ?: now,
                scheduleId = r.long("Schedule ID")?.takeIf { it in scheduleIds } ?: schedules.first().id,
            )
        }.orEmpty().withIds(ItemType.BLOCK.tabLabel) { b, id -> b.copy(id = id) }

        val bookIds = books.map { it.id }.toSet()
        val chapterRows = sheet(CHAPTERS, false)?.items("Title") { r ->
            val bookId = r.long("Book ID") ?: r.fail("Book ID is required")
            if (bookId !in bookIds) return@items null.also { skipped++ }
            ChapterEntity(
                id = r.id(), bookId = bookId, position = r.int("Position", 1, 1..100_000) - 1, title = r.required("Title"),
                readCount = r.int("Read count", 0, 0..1_000_000), internalized = r.bool("Internalized"), createdAt = r.dateTime("Created") ?: now,
            )
        }.orEmpty().withIds(CHAPTERS) { c, id -> c.copy(id = id) }
        // Positions are renumbered 0..n-1 per book, in the order given, as the app expects.
        val chapters = chapterRows.groupBy { it.bookId }.values.flatMap { group ->
            group.sortedBy { it.position }.mapIndexed { i, c -> c.copy(position = i) }
        }

        val taskIds = tasks.map { it.id }.toSet()
        // Positions are renumbered 0..n-1 per task, in the order given.
        val checklistItems = sheet(CHECKLISTS, false)?.rows("Item").orEmpty().mapNotNull { r ->
            val taskId = r.long("Task ID") ?: r.fail("Task ID is required")
            if (taskId !in taskIds) return@mapNotNull null.also { skipped++ }
            ChecklistItemEntity(taskId = taskId, position = r.int("Position", 1, 1..100_000) - 1, text = r.required("Item"), done = r.bool("Done"))
        }.groupBy { it.taskId }.values.flatMap { group ->
            group.sortedBy { it.position }.mapIndexed { i, item -> item.copy(position = i) }
        }

        val noteIds = notes.map { it.id }.toSet()
        // Positions are renumbered 0..n-1 per note, in the order given.
        val noteListItems = sheet(NOTE_LISTS, false)?.rows("Item").orEmpty().mapNotNull { r ->
            val noteId = r.long("Note ID") ?: r.fail("Note ID is required")
            if (noteId !in noteIds) return@mapNotNull null.also { skipped++ }
            NoteListItemEntity(noteId = noteId, position = r.int("Position", 1, 1..100_000) - 1, text = r.required("Item"))
        }.groupBy { it.noteId }.values.flatMap { group ->
            group.sortedBy { it.position }.mapIndexed { i, item -> item.copy(position = i) }
        }

        // People came after the first workbooks, so their sheets are optional.
        val people = sheet(ItemType.PERSON.tabLabel, false)?.items("Name") { r ->
            PersonEntity(
                id = r.id(), name = r.required("Name"), bio = r.text("Bio"), createdAt = r.dateTime("Created") ?: now, sortOrder = r.order(),
                priority = r.priority(),
            )
        }.orEmpty().withIds(ItemType.PERSON.tabLabel) { p, id -> p.copy(id = id) }
        val personIds = people.map { it.id }.toSet()
        // Positions are renumbered 0..n-1 per person, in the order given.
        val personProfiles = sheet(PROFILES, false)?.rows("Profile").orEmpty().mapNotNull { r ->
            val personId = r.long("Person ID") ?: r.fail("Person ID is required")
            if (personId !in personIds) return@mapNotNull null.also { skipped++ }
            PersonProfileEntity(personId = personId, position = r.int("Position", 1, 1..100_000) - 1, url = r.required("Profile"))
        }.groupBy { it.personId }.values.flatMap { group ->
            group.sortedBy { it.position }.mapIndexed { i, item -> item.copy(position = i) }
        }
        val personItems = sheet(PERSON_ITEMS, false)?.rows("Item").orEmpty().mapNotNull { r ->
            val personId = r.long("Person ID") ?: r.fail("Person ID is required")
            if (personId !in personIds) return@mapNotNull null.also { skipped++ }
            PersonItemEntity(personId = personId, position = r.int("Position", 1, 1..100_000) - 1, text = r.required("Item"))
        }.groupBy { it.personId }.values.flatMap { group ->
            group.sortedBy { it.position }.mapIndexed { i, item -> item.copy(position = i) }
        }

        // Ideas came later still; parents go first, and a missing parent or a loop makes an idea top level.
        val ideas = sheet(ItemType.IDEA.tabLabel, false)?.items("Idea") { r ->
            IdeaEntity(
                id = r.id(), title = r.required("Idea"), body = r.text("Explanation"),
                kind = r.enum("Kind", IdeaKind.entries) { it.label } ?: IdeaKind.IDEA, parentId = r.long("Parent ID"),
                createdAt = r.dateTime("Created") ?: now, sortOrder = r.order(), priority = r.priority(),
                starredAt = r.dateTime("Starred"),
            )
        }.orEmpty().withIds(ItemType.IDEA.tabLabel) { i, id -> i.copy(id = id) }.let { all ->
            parentsFirst(all, { it.id }, { it.parentId }) { it.copy(parentId = null) }
        }

        val ideaIds = ideas.map { it.id }.toSet()
        // Positions are renumbered 0..n-1 per idea, in the order given.
        val ideaListItems = sheet(IDEA_LISTS, false)?.rows("Item").orEmpty().mapNotNull { r ->
            val ideaId = r.long("Idea ID") ?: r.fail("Idea ID is required")
            if (ideaId !in ideaIds) return@mapNotNull null.also { skipped++ }
            IdeaListItemEntity(ideaId = ideaId, position = r.int("Position", 1, 1..100_000) - 1, text = r.required("Item"))
        }.groupBy { it.ideaId }.values.flatMap { group ->
            group.sortedBy { it.position }.mapIndexed { i, item -> item.copy(position = i) }
        }

        // Decisions came last: without their sheet, the app keeps the ones it has.
        val decisions = sheet(ItemType.DECISION.tabLabel, false)?.let { table ->
            val rows = table.items("Question") { r ->
                DecisionEntity(
                    id = r.id(), question = r.required("Question"), context = r.text("Context"),
                    reversible = r.text("Easy to undo").isEmpty() || r.bool("Easy to undo"),
                    status = r.enum("Status", DecisionStatus.entries) { it.label } ?: DecisionStatus.OPEN,
                    chosen = r.int("Chosen option", 0, 0..10_000) - 1,
                    reasons = r.text("Why"), expected = r.text("Expected"),
                    confidence = r.long("Confidence")?.toInt()?.coerceIn(0, 100), premortem = r.text("Pre-mortem"),
                    reviewOn = r.date("Review on"), decidedAt = r.dateTime("Decided at"), outcome = r.text("Outcome"),
                    verdict = r.enum("Verdict", DecisionVerdict.entries) { it.label } ?: DecisionVerdict.NONE,
                    lessons = r.text("Lessons"), reviewedAt = r.dateTime("Reviewed at"), revisits = r.long("Revisits ID"),
                    createdAt = r.dateTime("Created") ?: now, sortOrder = r.order(), priority = r.priority(),
                )
            }.withIds(ItemType.DECISION.tabLabel) { d, id -> d.copy(id = id) }
            val ids = rows.map { it.id }.toSet()
            fun owner(r: Row): Long? = (r.long("Decision ID") ?: r.fail("Decision ID is required")).takeIf { it in ids }.also { if (it == null) skipped++ }
            val options = sheet(DECISION_OPTIONS, false)?.rows("Option").orEmpty().mapNotNull { r ->
                DecisionOptionEntity(
                    decisionId = owner(r) ?: return@mapNotNull null, position = r.int("Position", 1, 1..100_000) - 1,
                    title = r.required("Option"), pros = r.text("For"), cons = r.text("Against"),
                )
            }.groupBy { it.decisionId }.values.flatMap { g -> g.sortedBy { it.position }.mapIndexed { i, o -> o.copy(position = i) } }
            val criteria = sheet(DECISION_CRITERIA, false)?.rows("Criterion").orEmpty().mapNotNull { r ->
                DecisionCriterionEntity(
                    decisionId = owner(r) ?: return@mapNotNull null, position = r.int("Position", 1, 1..100_000) - 1,
                    title = r.required("Criterion"), weight = r.int("Weight", 3, 1..5),
                )
            }.groupBy { it.decisionId }.values.flatMap { g -> g.sortedBy { it.position }.mapIndexed { i, c -> c.copy(position = i) } }
            val scores = sheet(DECISION_SCORES, false)?.rows("Score").orEmpty().mapNotNull { r ->
                DecisionScoreEntity(
                    decisionId = owner(r) ?: return@mapNotNull null, option = r.int("Option", 1, 1..100_000) - 1,
                    criterion = r.int("Criterion", 1, 1..100_000) - 1, score = r.int("Score", 3, 1..5),
                )
            }.distinctBy { Triple(it.decisionId, it.option, it.criterion) }
            val notes = sheet(DECISION_NOTES, false)?.rows("Note").orEmpty().mapNotNull { r ->
                DecisionNoteEntity(decisionId = owner(r) ?: return@mapNotNull null, at = r.dateTime("At") ?: now, text = r.required("Note"))
            }
            DecisionBackup(rows, options, criteria, scores, notes)
        }

        val habitIds = habits.map { it.id }.toSet()
        val marks = sheet(HABIT_HISTORY, false)?.rows("Date").orEmpty().mapNotNull { r ->
            val habitId = r.long("Habit ID") ?: r.fail("Habit ID is required")
            val date = r.date("Date") ?: r.fail("Date is required")
            if (habitId in habitIds) HabitMarkEntity(habitId, date, r.dateTime("Marked at"), r.long("Minutes")?.toInt()?.takeIf { it > 0 }) else null.also { skipped++ }
        }.distinctBy { it.habitId to it.date }

        val existing: Set<ItemRef> = buildSet {
            tasks.forEach { add(ItemRef(ItemType.TASK, it.id)) }
            habits.forEach { add(ItemRef(ItemType.HABIT, it.id)) }
            plans.forEach { add(ItemRef(ItemType.PLAN, it.id)) }
            notes.forEach { add(ItemRef(ItemType.NOTE, it.id)) }
            books.forEach { add(ItemRef(ItemType.BOOK, it.id)) }
            chapters.forEach { add(ItemRef(ItemType.CHAPTER, it.id)) }
            quotes.forEach { add(ItemRef(ItemType.QUOTE, it.id)) }
            blocks.forEach { add(ItemRef(ItemType.BLOCK, it.id)) }
            people.forEach { add(ItemRef(ItemType.PERSON, it.id)) }
            ideas.forEach { add(ItemRef(ItemType.IDEA, it.id)) }
            decisions?.decisions?.forEach { add(ItemRef(ItemType.DECISION, it.id)) }
        }

        // Labels came later: without their sheet, links come in plain and the app keeps its labels.
        val linkLabels = sheet(LINK_LABELS, false)?.items("One way") { r ->
            LinkLabelEntity(
                id = r.id(), forward = r.required("One way"), backward = r.text("Other way").ifBlank { null },
                key = r.text("Key").ifBlank { null }, sortOrder = r.order(),
            )
        }.orEmpty().withIds(LINK_LABELS) { l, id -> l.copy(id = id) }.distinctBy { it.key ?: "#${it.id}" }
        val labelIds = linkLabels.map { it.id }.toSet()
        // Only rewritten definitions are kept; a term no longer known (a deleted label) is harmless.
        val glossary = sheet(GLOSSARY, false)?.rows("Term", "Definition").orEmpty().mapNotNull { r ->
            val definition = r.text("Definition").ifBlank { return@mapNotNull null }
            GlossaryEntity(r.required("Term"), definition)
        }.distinctBy { it.key }

        val links = sheet(LINKS, false)?.rows("ID A", "ID B").orEmpty().mapNotNull { r ->
            val a = ItemRef(r.itemType("Type A"), r.long("ID A") ?: r.fail("ID A is required"))
            val b = ItemRef(r.itemType("Type B"), r.long("ID B") ?: r.fail("ID B is required"))
            if (a == b || a !in existing || b !in existing) return@mapNotNull null.also { skipped++ }
            val link = LinkEntity.between(a, b).copy(createdAt = r.dateTime("Created") ?: now)
            val labelId = r.long("Label ID")?.takeIf { it in labelIds } ?: return@mapNotNull link
            // "Label reads from" names A or B as given in this row, which may not be the stored order.
            val subject = if (r.text("Label reads from").trim().equals("B", ignoreCase = true)) b else a
            link.copy(labelId = labelId, labelFromA = link.isA(subject))
        }.distinctBy { listOf(it.aType, it.aId, it.bType, it.bId) }

        // Tag names are unique ignoring case; the first spelling seen wins.
        val tagIds = linkedMapOf<String, TagEntity>()
        val itemTags = sheet(TAGS, false)?.rows("Tag").orEmpty().mapNotNull { r ->
            val ref = ItemRef(r.itemType("Type"), r.long("ID") ?: r.fail("ID is required"))
            val name = r.text("Tag").removePrefix("#").trim().take(30)
            if (name.isEmpty() || ref !in existing) return@mapNotNull null.also { skipped++ }
            val tag = tagIds.getOrPut(name.lowercase()) { TagEntity(id = tagIds.size + 1L, name = name) }
            ItemTagEntity(ref.type, ref.id, tag.id)
        }.distinct()

        // Only the names: the files stay in the images folder (§2.100).
        val images = sheet(IMAGES, false)?.rows("File")?.mapNotNull { r ->
            val ref = ItemRef(r.itemType("Type"), r.long("ID") ?: r.fail("ID is required"))
            val file = r.text("File").trim()
            if (file.isEmpty() || ref !in existing) return@mapNotNull null.also { skipped++ }
            ImageEntity(ownerType = ref.type, ownerId = ref.id, fileName = file, position = r.int("Position", 0, 0..Int.MAX_VALUE))
        }?.distinctBy { Triple(it.ownerType, it.ownerId, it.fileName) }

        val levels = sheet(LEVELS, false)?.rows("Level")?.mapNotNull { r ->
            val ref = ItemRef(r.itemType("Type"), r.long("ID") ?: r.fail("ID is required"))
            val level = r.enum("Level", Visibility.entries) { it.label }
            if (level == null || ref !in existing) return@mapNotNull null.also { skipped++ }
            ItemLevelEntity(ref.type, ref.id, level)
        }?.distinctBy { ItemRef(it.itemType, it.itemId) }

        val reminderSheet = sheet(REMINDERS, false)
        val reminders = if (reminderSheet != null) {
            reminderSheet.rows("Reminder").mapNotNull { r ->
                val ref = ItemRef(r.itemType("Type"), r.long("ID") ?: r.fail("ID is required"))
                if (ref !in existing) return@mapNotNull null.also { skipped++ }
                val time = if (ref.type.remindsDaily) {
                    r.time("Reminder")?.let { it.hour * 60L + it.minute }
                } else {
                    r.dateTime("Reminder")
                } ?: r.fail("Reminder is required")
                ReminderEntity(itemType = ref.type, itemId = ref.id, time = time)
            }.distinctBy { Triple(it.itemType, it.itemId, it.time) }
        } else {
            // Workbooks from before the Reminders sheet kept one reminder in each task's and habit's row.
            // Their rows line up with the items, as every row with a title or name became one.
            val taskReminders = taskSheet.rows("Title").zip(tasks).mapNotNull { (r, task) ->
                r.dateTime("Reminder")?.let { ReminderEntity(itemType = ItemType.TASK, itemId = task.id, time = it) }
            }
            val habitReminders = habitSheet.rows("Name").zip(habits).mapNotNull { (r, habit) ->
                r.time("Reminder")?.let { ReminderEntity(itemType = ItemType.HABIT, itemId = habit.id, time = it.hour * 60L + it.minute) }
            }
            taskReminders + habitReminders
        }

        var modesRead: Map<ItemType, TabMode> = emptyMap()
        var hiddenRead: Set<ItemType>? = null
        val settings = sheet(SETTINGS, false)?.let { table ->
            val rows = table.rows("Tab").map { r ->
                val tab = r.itemType("Tab").takeIf { it.isTab } ?: r.fail("Tab \"${r.text("Tab")}\" isn't one of the tabs")
                val default = ItemStyle.default(tab)
                val style = ItemStyle(
                    color = r.enum("Color", StyleColor.entries) { it.label } ?: default.color,
                    bold = if (r.text("Bold").isEmpty()) default.bold else r.bool("Bold"),
                    italic = if (r.text("Italic").isEmpty()) default.italic else r.bool("Italic"),
                    underline = if (r.text("Underline").isEmpty()) default.underline else r.bool("Underline"),
                    font = r.enum("Font", StyleFont.entries) { it.label } ?: default.font,
                )
                // An older workbook has no Hidden column: then nothing about hiding is restored.
                if (r.text("Hidden").isNotEmpty()) {
                    hiddenRead = hiddenRead.orEmpty() + (if (r.bool("Hidden")) setOf(tab) else emptySet())
                }
                Triple(tab, r.int("Position", Int.MAX_VALUE, 1..Int.MAX_VALUE), style) to r.enum("Mode", TabMode.entries) { it.label }
            }.let { pairs ->
                modesRead = pairs.mapNotNull { (row, mode) -> mode?.let { row.first to it } }.toMap()
                pairs.map { it.first }
            }
            rows.groupingBy { it.first }.eachCount().filterValues { it > 1 }.keys.firstOrNull()?.let {
                throw ImportException("The \"$SETTINGS\" sheet lists ${it.tabLabel} more than once. Nothing was imported.")
            }
            // Tabs left out keep the default order after the listed ones, and their default style.
            val listed = rows.sortedBy { it.second }.map { it.first }
            BackupSettings(
                tabOrder = listed + TabOrder.default.filterNot { it in listed },
                styles = ItemType.tabs.associateWith { tab -> rows.firstOrNull { it.first == tab }?.third ?: ItemStyle.default(tab) },
                tabModes = modesRead.takeIf { it.isNotEmpty() }?.let(::TabModes),
                hiddenTabs = hiddenRead?.takeIf { hidden -> ItemType.tabs.any { it !in hidden } },
            )
        }

        return ImportResult(
            BackupData(
                tasks, habits, marks, plans, notes, books, chapters, quotes, links, tagIds.values.toList(), itemTags, checklistItems,
                noteListItems, reminders, blocks, schedules, people, personProfiles, personItems, ideas, linkLabels, glossary, ideaListItems,
                images, levels, decisions,
            ),
            skipped,
            settings,
            scheduleChoice,
        )
    }

    /**
     * Parents first (the table's foreign key needs them inserted before their children); a
     * missing parent or a cycle makes the plan top-level. A completed plan with an open
     * plan below it is reopened, so the app's completion rule holds.
     */
    private fun consistentPlans(plans: List<PlanEntity>): List<PlanEntity> {
        val ids = plans.map { it.id }.toSet()
        val withParents = plans.map { if (it.parentId != null && it.parentId !in ids) it.copy(parentId = null) else it }
        val ordered = PlanTree.flatten(withParents, { it.id }, { it.parentId }).map { it.node }
        val reached = ordered.map { it.id }.toSet()
        val all = ordered + withParents.filter { it.id !in reached }.map { it.copy(parentId = null) }
        val open = all.filterNot { it.completed }.map { it.id }.toSet()
        return all.map { p ->
            if (p.completed && (PlanTree.subtreeIds(p.id, all, { it.id }, { it.parentId }) - p.id).any { it in open }) p.copy(completed = false) else p
        }
    }

    /** Parents before children; nodes whose parent is missing or in a loop become roots through [detach]. */
    private fun <T> parentsFirst(nodes: List<T>, id: (T) -> Long, parentId: (T) -> Long?, detach: (T) -> T): List<T> {
        val ids = nodes.map(id).toSet()
        val withParents = nodes.map { n -> if (parentId(n)?.let { it in ids } == false) detach(n) else n }
        val ordered = PlanTree.flatten(withParents, id, parentId).map { it.node }
        val reached = ordered.map(id).toSet()
        return ordered + withParents.filter { id(it) !in reached }.map(detach)
    }

    /** Keeps given ids (rejecting duplicates) and gives rows with a blank id new ones above the largest. */
    private fun <T> List<Pair<Long?, T>>.withIds(sheet: String, assign: (T, Long) -> T): List<T> {
        val given = mapNotNull { it.first }
        given.groupingBy { it }.eachCount().filterValues { it > 1 }.keys.firstOrNull()?.let {
            throw ImportException("The \"$sheet\" sheet has ID $it more than once. Nothing was imported.")
        }
        var next = (given.maxOrNull() ?: 0L) + 1
        return map { (given, item) -> assign(item, given ?: next++) }
    }

    private class Table(private val sheet: Sheet, private val zone: ZoneId) {
        private val columns: Map<String, Int> =
            sheet.rows.firstOrNull().orEmpty().mapIndexed { i, h -> h.trim().lowercase() to i }.toMap()

        /** The data rows, skipping fully blank ones. Each of [requiredColumns] must have a header. */
        fun rows(vararg requiredColumns: String): List<Row> {
            requiredColumns.forEach {
                if (it.lowercase() !in columns) throw ImportException("The \"${sheet.name}\" sheet has no \"$it\" column. Nothing was imported.")
            }
            return sheet.rows.drop(1).mapIndexedNotNull { i, cells ->
                if (cells.all { it.isBlank() }) null else Row(sheet.name, i + 2, cells, columns, zone)
            }
        }

        /** Like [rows], building one item per row (null skips it) paired with the row's ID, if any. */
        fun <T : Any> items(vararg requiredColumns: String, build: (Row) -> T?): List<Pair<Long?, T>> =
            rows(*requiredColumns).mapNotNull { row -> build(row)?.let { row.long("ID") to it } }
    }

    private class Row(
        private val sheet: String,
        private val number: Int,
        private val cells: List<String>,
        private val columns: Map<String, Int>,
        private val zone: ZoneId,
    ) {
        fun fail(problem: String): Nothing = throw ImportException("\"$sheet\" row $number: $problem. Nothing was imported.")

        fun text(column: String): String = columns[column.lowercase()]?.let { cells.getOrNull(it) }?.trim().orEmpty()

        fun required(column: String): String = text(column).ifEmpty { fail("$column is required") }

        /** Placeholder for entity constructors; the real id is set by withIds. */
        fun id(): Long = 0L

        fun long(column: String): Long? {
            val t = text(column).ifEmpty { return null }
            return t.toLongOrNull() ?: t.toDoubleOrNull()?.takeIf { it % 1.0 == 0.0 }?.toLong() ?: fail("$column \"$t\" isn't a whole number")
        }

        fun int(column: String, default: Int, range: IntRange): Int {
            val v = long(column) ?: return default
            if (v !in range.first..range.last) fail("$column must be between ${range.first} and ${range.last}")
            return v.toInt()
        }

        /** N for the schedule, from the column for its unit: "Every N weeks", "Every N months", else "Every N days". */
        fun interval(type: RecurrenceType?): Int = when (type) {
            RecurrenceType.EVERY_N_WEEKS -> int("Every N weeks", 2, 1..104)
            RecurrenceType.EVERY_N_MONTHS -> int("Every N months", 2, 1..120)
            else -> int("Every N days", 2, 1..365)
        }

        /** The optional "Priority" column; Medium when blank. */
        fun priority(): Priority = enum("Priority", Priority.entries) { it.label } ?: Priority.MEDIUM

        /** The optional "Order" column: the item's place in its tab's list. */
        fun order(): Int = int("Order", 0, -1_000_000..1_000_000)

        fun bool(column: String): Boolean = when (text(column).lowercase()) {
            "", "false", "no", "0", "n" -> false
            "true", "yes", "1", "y", "x", "✓" -> true
            else -> fail("$column \"${text(column)}\" should be TRUE or FALSE")
        }

        fun <E : Enum<E>> enum(column: String, values: List<E>, label: (E) -> String): E? {
            val t = text(column).ifEmpty { return null }
            return values.firstOrNull { it.name.equals(t.replace(' ', '_'), true) || label(it).equals(t, true) }
                ?: fail("$column \"$t\" isn't one of: ${values.joinToString(", ") { label(it) }}")
        }

        fun itemType(column: String): ItemType {
            val t = required(column)
            return ItemType.entries.firstOrNull { it.name.equals(t, true) || it.singular.equals(t, true) || it.tabLabel.equals(t, true) }
                ?: fail("$column \"$t\" isn't one of: ${ItemType.entries.joinToString(", ") { it.singular }}")
        }

        fun weekdays(column: String): Int {
            val t = text(column).ifEmpty { return 0 }
            val days = t.split(',', ';', ' ', '/').filter { it.isNotBlank() }.map { part ->
                val p = part.trim()
                DayOfWeek.entries.firstOrNull { it.shortName().equals(p, true) || it.name.equals(p, true) } ?: fail("$column: \"$p\" isn't a weekday")
            }
            return Recurrence.maskFromDays(days.toSet())
        }

        /** ISO date, or an Excel date serial number (what a date cell edited in Excel becomes). */
        fun date(column: String): LocalDate? {
            val t = text(column).ifEmpty { return null }
            runCatching { return LocalDate.parse(t.take(10)) }
            t.toDoubleOrNull()?.let { return excelEpoch.plusDays(it.toLong()) }
            fail("$column \"$t\" isn't a date like 2026-10-25")
        }

        /** "HH:mm", or an Excel time (a fraction of a day). */
        fun time(column: String): LocalTime? {
            val t = text(column).ifEmpty { return null }
            runCatching { return LocalTime.parse(t, clock) }
            runCatching { return LocalTime.parse(t) }
            t.toDoubleOrNull()?.takeIf { it in 0.0..<1.0 }?.let { return LocalTime.ofSecondOfDay(Math.round(it * 86_400) % 86_400) }
            fail("$column \"$t\" isn't a time like 08:30")
        }

        /** A time of day as minutes (0..1440): like [time], plus "24:00" for the end of the day. */
        fun minuteOfDay(column: String): Int? {
            if (text(column) == "24:00") return 24 * 60
            return time(column)?.let { it.hour * 60 + it.minute }
        }

        /** "yyyy-MM-dd HH:mm", ISO with T, a plain date, or an Excel serial number; local time zone. */
        fun dateTime(column: String): Long? {
            val t = text(column).ifEmpty { return null }
            val local = runCatching { LocalDateTime.parse(t, dateTime) }.getOrNull()
                ?: runCatching { LocalDateTime.parse(t, dateTimeSeconds) }.getOrNull()
                ?: runCatching { LocalDateTime.parse(t) }.getOrNull()
                ?: runCatching { LocalDate.parse(t).atStartOfDay() }.getOrNull()
                ?: t.toDoubleOrNull()?.let { serial ->
                    excelEpoch.atStartOfDay().plusSeconds(Math.round(serial * 86_400))
                }
                ?: fail("$column \"$t\" isn't a date and time like 2026-10-25 09:00")
            return local.atZone(zone).toInstant().toEpochMilli()
        }
    }
}

/** What an import produced, and how many rows were skipped because they pointed at missing items. */
/** [settings] is null for a workbook without a Settings sheet; the current settings then stay. */
/** [scheduleChoice] is null for a workbook without a Schedules sheet. */
data class ImportResult(
    val data: BackupData,
    val skipped: Int,
    val settings: BackupSettings? = null,
    val scheduleChoice: BackupScheduleChoice? = null,
)

/** The schedule picked on the Schedule tab and whether automatic switching is on, as the Schedules sheet keeps them. */
data class BackupScheduleChoice(val selectedId: Long? = null, val automatic: Boolean = false)

/** The Settings sheet: the tab order and every tab's item style. */
/** [tabModes] is null for a workbook from before the Do/Think modes. */
data class BackupSettings(
    val tabOrder: List<ItemType>,
    val styles: Map<ItemType, ItemStyle>,
    val tabModes: TabModes? = null,
    /** Null for a workbook made before tabs could be hidden. */
    val hiddenTabs: Set<ItemType>? = null,
)

private fun RecurrenceType?.usesDayOfMonth() = this == RecurrenceType.MONTHLY || this == RecurrenceType.EVERY_N_MONTHS

private fun RecurrenceType?.usesWeekdays() = this == RecurrenceType.WEEKLY || this == RecurrenceType.EVERY_N_WEEKS

/** The Plans sheet's "Default for" column (§2.106); a workbook without it gets its default plans found by name. */
private fun roleText(role: PlanRole): String = when (role) {
    PlanRole.REST -> "Tasks without a plan"
    PlanRole.RECURRING -> "Repeating tasks"
}
