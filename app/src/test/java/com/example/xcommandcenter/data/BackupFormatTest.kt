package com.example.xcommandcenter.data

import com.example.xcommandcenter.domain.TabMode
import com.example.xcommandcenter.domain.TabModes
import com.example.xcommandcenter.data.backup.BackupData
import com.example.xcommandcenter.data.backup.BackupFormat
import com.example.xcommandcenter.data.backup.DecisionBackup
import com.example.xcommandcenter.data.backup.BackupScheduleChoice
import com.example.xcommandcenter.data.backup.ImportException
import com.example.xcommandcenter.data.backup.Sheet
import com.example.xcommandcenter.data.entity.BlockEntity
import com.example.xcommandcenter.data.entity.BookEntity
import com.example.xcommandcenter.data.entity.ChapterEntity
import com.example.xcommandcenter.data.entity.ChecklistItemEntity
import com.example.xcommandcenter.data.entity.HabitEntity
import com.example.xcommandcenter.data.entity.HabitMarkEntity
import com.example.xcommandcenter.data.entity.ImageEntity
import com.example.xcommandcenter.data.entity.ItemTagEntity
import com.example.xcommandcenter.data.entity.LinkEntity
import com.example.xcommandcenter.data.entity.NoteEntity
import com.example.xcommandcenter.data.entity.NoteListItemEntity
import com.example.xcommandcenter.data.entity.PersonEntity
import com.example.xcommandcenter.data.entity.IdeaEntity
import com.example.xcommandcenter.data.entity.GlossaryEntity
import com.example.xcommandcenter.data.entity.LinkLabelEntity
import com.example.xcommandcenter.domain.IdeaKind
import com.example.xcommandcenter.data.entity.PersonItemEntity
import com.example.xcommandcenter.data.entity.PersonProfileEntity
import com.example.xcommandcenter.data.entity.PlanEntity
import com.example.xcommandcenter.data.entity.QuoteEntity
import com.example.xcommandcenter.data.entity.ReminderEntity
import com.example.xcommandcenter.data.entity.ScheduleEntity
import com.example.xcommandcenter.data.entity.TagEntity
import com.example.xcommandcenter.data.entity.TaskEntity
import com.example.xcommandcenter.domain.HabitCategory
import com.example.xcommandcenter.domain.ItemRef
import com.example.xcommandcenter.domain.ItemStyle
import com.example.xcommandcenter.domain.ItemStyles
import com.example.xcommandcenter.domain.ItemType
import com.example.xcommandcenter.domain.Priority
import com.example.xcommandcenter.domain.Recurrence
import com.example.xcommandcenter.domain.RecurrenceType
import com.example.xcommandcenter.domain.StyleColor
import com.example.xcommandcenter.domain.StyleFont
import com.example.xcommandcenter.domain.TabOrder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

class BackupFormatTest {
    private val zone = ZoneId.of("UTC")
    private val created = LocalDateTime.of(2026, 10, 20, 8, 30).atZone(zone).toInstant().toEpochMilli()

    private val data = BackupData(
        tasks = listOf(
            TaskEntity(1, "Water plants", "Balcony", LocalDate.of(2026, 10, 31), Priority.LOW, false, created,
                RecurrenceType.WEEKLY, Recurrence.maskFromDays(setOf(DayOfWeek.SATURDAY)), 1, 2, false, sortOrder = 3),
            TaskEntity(2, "File taxes", priority = Priority.CRITICAL, completed = true, createdAt = created, completedAt = created + 90_061_000, updatedAt = created + 90_062_000),
            TaskEntity(3, "Service the car", dueDate = LocalDate.of(2026, 11, 15), createdAt = created,
                recurrenceType = RecurrenceType.EVERY_N_MONTHS, dayOfMonth = 15, intervalDays = 6),
            TaskEntity(4, "Clean filters", dueDate = LocalDate.of(2026, 11, 2), createdAt = created,
                recurrenceType = RecurrenceType.EVERY_N_WEEKS, weekdays = Recurrence.maskFromDays(setOf(DayOfWeek.MONDAY)), intervalDays = 3),
        ),
        habits = listOf(HabitEntity(1, "Read", HabitCategory.NEGATIVE, RecurrenceType.EVERY_N_DAYS, 0, 1, 3, LocalDate.of(2026, 9, 1), "", created, priority = Priority.LOW, recordTime = true, targetMinutes = 30)),
        habitMarks = listOf(HabitMarkEntity(1, LocalDate.of(2026, 10, 1)), HabitMarkEntity(1, LocalDate.of(2026, 10, 2), markedAt = created + 5_000, minutes = 25)),
        plans = listOf(
            PlanEntity(2, "Child", parentId = 1, completed = true, createdAt = created, priority = Priority.HIGH),
            PlanEntity(1, "Parent", completed = true, createdAt = created, role = com.example.xcommandcenter.domain.PlanRole.REST),
        ),
        notes = listOf(NoteEntity(1, "", "Body only", created, sortOrder = -2, priority = Priority.HIGH)),
        books = listOf(BookEntity(1, "Atomic Habits", "James Clear", "", created, readCount = 2, internalized = true, priority = Priority.HIGH)),
        chapters = listOf(ChapterEntity(5, 1, 0, "The surprising power", 2, true, created)),
        quotes = listOf(QuoteEntity(1, "Done is better than perfect.", createdAt = created, priority = Priority.LOW)),
        links = listOf(
            LinkEntity.between(ItemRef(ItemType.TASK, 1), ItemRef(ItemType.PLAN, 2)).copy(createdAt = created),
            LinkEntity.labelled(ItemRef(ItemType.QUOTE, 1), ItemRef(ItemType.IDEA, 5), labelId = 3).copy(createdAt = created),
        ),
        linkLabels = listOf(
            LinkLabelEntity(3, "SUPPORTS", "supports", "supported by", 0),
            LinkLabelEntity(8, null, "echoes", null, 1),
        ),
        glossary = listOf(GlossaryEntity("KIND:BELIEF", "Held true, tested by experience."), GlossaryEntity("LABEL:8", "Says it again")),
        tags = listOf(TagEntity(7, "Home")),
        itemTags = listOf(ItemTagEntity(ItemType.TASK, 1, 7), ItemTagEntity(ItemType.CHAPTER, 5, 7)),
        checklistItems = listOf(
            ChecklistItemEntity(taskId = 1, position = 0, text = "Basil", done = true),
            ChecklistItemEntity(taskId = 1, position = 1, text = "Tomatoes"),
        ),
        noteListItems = listOf(
            NoteListItemEntity(noteId = 1, position = 0, text = "First"),
            NoteListItemEntity(noteId = 1, position = 1, text = "Second"),
        ),
        // In the order the sheet lists them: by type, item and time.
        reminders = listOf(
            ReminderEntity(itemType = ItemType.TASK, itemId = 1, time = created + 3_600_000),
            ReminderEntity(itemType = ItemType.TASK, itemId = 1, time = created + 7_200_000),
            ReminderEntity(itemType = ItemType.HABIT, itemId = 1, time = 7 * 60 + 30L),
            ReminderEntity(itemType = ItemType.NOTE, itemId = 1, time = created + 86_400_000),
            ReminderEntity(itemType = ItemType.BLOCK, itemId = 2, time = 21 * 60 + 55L),
        ),
        blocks = listOf(
            BlockEntity(1, "Deep work", 8 * 60, 10 * 60, "Phone on silent", created),
            BlockEntity(2, "Wind down", 22 * 60, 24 * 60, createdAt = created),
            BlockEntity(3, "Long run", 7 * 60, 9 * 60, createdAt = created, scheduleId = 4),
        ),
        schedules = listOf(
            ScheduleEntity(1, "Workday", 0, Recurrence.maskFromDays(DayOfWeek.entries.take(5).toSet())),
            ScheduleEntity(4, "Weekend", 1, Recurrence.maskFromDays(setOf(DayOfWeek.SATURDAY, DayOfWeek.SUNDAY))),
        ),
        people = listOf(PersonEntity(3, "Seneca", "Wrote letters on how to live.", created, sortOrder = 1, priority = Priority.HIGH)),
        personProfiles = listOf(
            PersonProfileEntity(personId = 3, position = 0, url = "x.com/seneca"),
            PersonProfileEntity(personId = 3, position = 1, url = "en.wikipedia.org/wiki/Seneca_the_Younger"),
        ),
        personItems = listOf(PersonItemEntity(personId = 3, position = 0, text = "Time is the one thing truly ours.")),
        ideas = listOf(
            IdeaEntity(6, "Fewer commitments", "Say no by default.", IdeaKind.PRINCIPLE, parentId = 5, createdAt = created, sortOrder = 1),
            IdeaEntity(5, "Attention is scarce", kind = IdeaKind.BELIEF, createdAt = created, priority = Priority.HIGH),
        ),
    )

    @Test
    fun `completion and mark times are kept to the second, and are empty in a workbook from before them`() {
        val sheets = BackupFormat.toSheets(data, TabOrder.default, zone)
        val tasks = sheets.first { it.name == "Tasks" }
        assertEquals("2026-10-21 09:31:01", tasks.rows[2][tasks.rows[0].indexOf("Completed at")])
        val history = sheets.first { it.name == "Habit history" }
        assertEquals(listOf("", "2026-10-20 08:30:05"), history.rows.drop(1).map { it[3] })

        // Drops the new columns, as a workbook exported before them has none.
        fun Sheet.without(column: String): Sheet {
            val i = rows[0].indexOf(column)
            return copy(rows = rows.map { it.filterIndexed { j, _ -> j != i } })
        }
        val old = sheets.map {
            when (it.name) {
                "Tasks" -> it.without("Completed at")
                "Habit history" -> it.without("Marked at")
                else -> it
            }
        }
        val back = BackupFormat.fromSheets(old, zone).data
        assertEquals(listOf(null, null, null, null), back.tasks.map { it.completedAt })
        assertEquals(listOf(null, null), back.habitMarks.map { it.markedAt })
    }

    @Test
    fun `an open task's completion time is ignored on import`() {
        val reopened = data.copy(tasks = data.tasks.map { if (it.id == 2L) it.copy(completed = false) else it })
        val back = BackupFormat.fromSheets(BackupFormat.toSheets(reopened, TabOrder.default, zone), zone).data
        assertEquals(null, back.tasks.first { it.id == 2L }.completedAt)
    }

    @Test
    fun `export then import gives the same data`() {
        val back = BackupFormat.fromSheets(BackupFormat.toSheets(data, TabOrder.default, zone), zone).data
        assertEquals(data.tasks, back.tasks)
        assertEquals(data.habits, back.habits)
        assertEquals(data.habitMarks, back.habitMarks)
        // Parents come first on import, so the foreign key is satisfied.
        assertEquals(listOf(1L, 2L), back.plans.map { it.id })
        assertEquals(data.plans.sortedBy { it.id }, back.plans)
        assertEquals(data.notes, back.notes)
        assertEquals(data.books, back.books)
        assertEquals(data.chapters, back.chapters)
        assertEquals(data.quotes, back.quotes)
        assertEquals(data.links.map { it.copy(id = 0) }, back.links)
        assertEquals(listOf("Home"), back.tags.map { it.name })
        assertEquals(setOf(ItemRef(ItemType.TASK, 1), ItemRef(ItemType.CHAPTER, 5)), back.itemTags.map { ItemRef(it.type, it.itemId) }.toSet())
        assertEquals(data.checklistItems, back.checklistItems)
        assertEquals(data.noteListItems, back.noteListItems)
        assertEquals(data.reminders, back.reminders)
        assertEquals(data.blocks, back.blocks)
        assertEquals(data.schedules, back.schedules)
        assertEquals(data.people, back.people)
        assertEquals(data.personProfiles, back.personProfiles)
        assertEquals(data.personItems, back.personItems)
        // Parents first, as with plans.
        assertEquals(data.ideas.reversed(), back.ideas)
        assertEquals(data.linkLabels, back.linkLabels)
        assertEquals(data.glossary, back.glossary)
        assertEquals(false, back.links[1].labelFromA)
    }

    @Test
    fun `the Images sheet names each item's image files, and an older workbook has none`() {
        val note = data.notes.first()
        val images = listOf(
            ImageEntity(id = 7, ownerType = ItemType.NOTE, ownerId = note.id, fileName = "note-${note.id}-00aa11.jpg", position = 1, createdAt = 0),
            ImageEntity(ownerType = ItemType.NOTE, ownerId = 999, fileName = "note-999-00bb22.jpg", createdAt = 0),
        )
        val sheets = BackupFormat.toSheets(data.copy(images = images), TabOrder.default, zone)
        val back = BackupFormat.fromSheets(sheets, zone)
        // The image of a note that isn't in the workbook is left out.
        assertEquals(listOf(Triple(ItemType.NOTE, note.id, "note-${note.id}-00aa11.jpg")), back.data.images!!.map { Triple(it.ownerType, it.ownerId, it.fileName) })
        assertEquals(1, back.data.images.single().position)
        assertNull(BackupFormat.fromSheets(sheets.filterNot { it.name == "Images" }, zone).data.images)
    }

    @Test
    fun `the Levels sheet keeps the website levels chosen, and an older workbook has none`() {
        val note = data.notes.first()
        val task = data.tasks.first()
        val levels = listOf(
            com.example.xcommandcenter.data.entity.ItemLevelEntity(ItemType.NOTE, note.id, com.example.xcommandcenter.domain.Visibility.PUBLIC),
            com.example.xcommandcenter.data.entity.ItemLevelEntity(ItemType.TASK, task.id, com.example.xcommandcenter.domain.Visibility.PHONE),
            com.example.xcommandcenter.data.entity.ItemLevelEntity(ItemType.NOTE, 999, com.example.xcommandcenter.domain.Visibility.ME),
        )
        val sheets = BackupFormat.toSheets(data.copy(levels = levels), TabOrder.default, zone)
        val sheet = sheets.single { it.name == "Levels" }
        // Written by label, so the workbook reads as the app does.
        assertTrue(sheet.rows.drop(1).any { it.last() == "Phone only" })
        val back = BackupFormat.fromSheets(sheets, zone)
        // The level of a note that isn't in the workbook is left out.
        assertEquals(levels.take(2).toSet(), back.data.levels!!.toSet())
        assertEquals(1, back.skipped)
        assertNull(BackupFormat.fromSheets(sheets.filterNot { it.name == "Levels" }, zone).data.levels)
    }

    @Test
    fun `decisions come back with their options, criteria, scores and notes, and an older workbook has none`() {
        val decided = com.example.xcommandcenter.data.entity.DecisionEntity(
            id = 4, question = "Move city?", context = "A job offer", reversible = false,
            status = com.example.xcommandcenter.domain.DecisionStatus.DECIDED, chosen = 1, reasons = "Closer to family",
            expected = "Happier", confidence = 70, premortem = "Lonely at first", reviewOn = LocalDate.of(2027, 6, 1),
            decidedAt = 1_700_000_000_000, verdict = com.example.xcommandcenter.domain.DecisionVerdict.NONE, createdAt = 1_689_999_960_000,
            priority = Priority.HIGH,
        )
        val later = com.example.xcommandcenter.data.entity.DecisionEntity(id = 5, question = "Move city again?", revisits = 4, createdAt = 1_689_999_960_000)
        val decisions = DecisionBackup(
            decisions = listOf(decided, later),
            options = listOf(
                com.example.xcommandcenter.data.entity.DecisionOptionEntity(decisionId = 4, position = 0, title = "Stay", pros = "Friends", cons = "Rent"),
                com.example.xcommandcenter.data.entity.DecisionOptionEntity(decisionId = 4, position = 1, title = "Move"),
                com.example.xcommandcenter.data.entity.DecisionOptionEntity(decisionId = 99, position = 0, title = "Orphan"),
            ),
            criteria = listOf(com.example.xcommandcenter.data.entity.DecisionCriterionEntity(decisionId = 4, position = 0, title = "Family", weight = 5)),
            scores = listOf(
                com.example.xcommandcenter.data.entity.DecisionScoreEntity(4, 0, 0, 2),
                com.example.xcommandcenter.data.entity.DecisionScoreEntity(4, 1, 0, 5),
            ),
            notes = listOf(com.example.xcommandcenter.data.entity.DecisionNoteEntity(decisionId = 4, at = 1_710_000_000_000, text = "Settled in")),
        )
        val sheets = BackupFormat.toSheets(data.copy(decisions = decisions), TabOrder.default, zone)
        val back = BackupFormat.fromSheets(sheets, zone).data.decisions!!
        assertEquals(listOf(decided, later), back.decisions)
        // The orphan option is left out; ids are new ones.
        assertEquals(decisions.options.take(2), back.options.map { it.copy(id = 0) })
        assertEquals(decisions.criteria, back.criteria.map { it.copy(id = 0) })
        assertEquals(decisions.scores, back.scores)
        assertEquals(decisions.notes, back.notes.map { it.copy(id = 0) })
        assertTrue(sheets.any { it.name == "Decision scores" })
        assertNull(BackupFormat.fromSheets(sheets.filterNot { it.name.startsWith("Decision") }, zone).data.decisions)
    }

    @Test
    fun `a workbook without the Link labels sheet brings plain links`() {
        val sheets = BackupFormat.toSheets(data, TabOrder.default, zone).filterNot { it.name == "Link labels" }
        val back = BackupFormat.fromSheets(sheets, zone).data
        assertTrue(back.linkLabels.isEmpty())
        assertTrue(back.links.all { it.labelId == null })
    }

    @Test
    fun `an idea whose parent is missing becomes top level`() {
        val sheets = BackupFormat.toSheets(data.copy(ideas = data.ideas.take(1)), TabOrder.default, zone)
        val back = BackupFormat.fromSheets(sheets, zone).data
        assertEquals(listOf<Long?>(null), back.ideas.map { it.parentId })
    }

    @Test
    fun `a workbook without the Ideas sheet imports with no ideas`() {
        val sheets = BackupFormat.toSheets(data, TabOrder.default, zone).filterNot { it.name == "Ideas" }
        assertTrue(BackupFormat.fromSheets(sheets, zone).data.ideas.isEmpty())
    }

    @Test
    fun `a workbook without the People sheets imports with no people`() {
        val sheets = BackupFormat.toSheets(data, TabOrder.default, zone).filterNot { it.name in setOf("People", "Profiles", "Person items") }
        val back = BackupFormat.fromSheets(sheets, zone).data
        assertTrue(back.people.isEmpty())
        assertTrue(back.personProfiles.isEmpty())
    }

    @Test
    fun `the schedule on show and automatic switching come back`() {
        val choice = BackupScheduleChoice(selectedId = 4, automatic = true)
        val result = BackupFormat.fromSheets(BackupFormat.toSheets(data, TabOrder.default, zone, scheduleChoice = choice), zone)
        assertEquals(choice, result.scheduleChoice)
    }

    @Test
    fun `a workbook without a Schedules sheet puts every block in one schedule`() {
        val sheets = BackupFormat.toSheets(data, TabOrder.default, zone).filterNot { it.name == "Schedules" }
        val result = BackupFormat.fromSheets(sheets, zone)
        assertEquals(listOf(ScheduleEntity(1, "My schedule")), result.data.schedules)
        assertTrue(result.data.blocks.all { it.scheduleId == 1L })
        assertNull(result.scheduleChoice)
    }

    @Test
    fun `a block ending at midnight is written as 24 00`() {
        val schedule = BackupFormat.toSheets(data, TabOrder.default, zone).first { it.name == "Schedule" }
        assertEquals(listOf("2", "Wind down", "22:00", "24:00"), schedule.rows[2].take(4))
    }

    @Test
    fun `a workbook without a Schedule sheet imports with no blocks`() {
        val sheets = BackupFormat.toSheets(data.copy(reminders = emptyList()), TabOrder.default, zone).filterNot { it.name == "Schedule" }
        assertTrue(BackupFormat.fromSheets(sheets, zone).data.blocks.isEmpty())
    }

    @Test
    fun `a block must end after it starts`() {
        val sheets = BackupFormat.toSheets(data, TabOrder.default, zone).map { sheet ->
            if (sheet.name == "Schedule") sheet.copy(rows = listOf(sheet.rows.first(), listOf("", "Backwards", "10:00", "09:00"))) else sheet
        }
        val error = runCatching { BackupFormat.fromSheets(sheets, zone) }.exceptionOrNull()
        assertTrue(error is ImportException && error.message!!.contains("End must be after Start"))
    }

    @Test
    fun `settings come back with the tab order and item styles`() {
        val order = listOf(ItemType.NOTE, ItemType.TASK) + TabOrder.default.filterNot { it == ItemType.NOTE || it == ItemType.TASK }
        val styles = ItemStyles(mapOf(ItemType.NOTE to ItemStyle(color = StyleColor.BLUE, bold = true, font = StyleFont.SERIF)))
        val settings = BackupFormat.fromSheets(BackupFormat.toSheets(data, order, zone, styles), zone).settings!!
        assertEquals(order, settings.tabOrder)
        assertEquals(ItemStyle(color = StyleColor.BLUE, bold = true, font = StyleFont.SERIF), settings.styles[ItemType.NOTE])
        // Quotes keep their default italics.
        assertEquals(ItemStyle.default(ItemType.QUOTE), settings.styles[ItemType.QUOTE])
    }

    @Test
    fun `each tab's mode comes back with the settings`() {
        val modes = TabModes().with(ItemType.NOTE, TabMode.THINK)
        val settings = BackupFormat.fromSheets(BackupFormat.toSheets(data, TabOrder.default, zone, tabModes = modes), zone).settings!!
        assertEquals(modes.encode(), settings.tabModes!!.encode())
    }

    @Test
    fun `a workbook without a Settings sheet leaves the settings alone`() {
        val sheets = BackupFormat.toSheets(data, TabOrder.default, zone).filterNot { it.name == "Settings" }
        assertNull(BackupFormat.fromSheets(sheets, zone).settings)
    }

    @Test
    fun `tabs left out of the Settings sheet follow the listed ones`() {
        val sheets = BackupFormat.toSheets(data, TabOrder.default, zone).map { sheet ->
            if (sheet.name == "Settings") sheet.copy(rows = listOf(sheet.rows.first(), listOf("Quotes", "1", "Red"))) else sheet
        }
        val settings = BackupFormat.fromSheets(sheets, zone).settings!!
        assertEquals(listOf(ItemType.QUOTE) + TabOrder.default.filterNot { it == ItemType.QUOTE }, settings.tabOrder)
        assertEquals(ItemStyle(color = StyleColor.RED, italic = true), settings.styles[ItemType.QUOTE])
    }

    @Test
    fun `a workbook without a Reminders sheet takes the old Reminder columns`() {
        val sheets = BackupFormat.toSheets(data, TabOrder.default, zone).filterNot { it.name == "Reminders" }.map { sheet ->
            when (sheet.name) {
                "Tasks" -> sheet.copy(rows = sheet.rows.mapIndexed { i, row -> row + if (i == 0) "Reminder" else if (i == 1) "2026-10-20 09:30" else "" })
                "Habits" -> sheet.copy(rows = sheet.rows.mapIndexed { i, row -> row + if (i == 0) "Reminder" else "07:30" })
                else -> sheet
            }
        }
        val reminders = BackupFormat.fromSheets(sheets, zone).data.reminders
        assertEquals(
            listOf(
                ReminderEntity(itemType = ItemType.TASK, itemId = 1, time = created + 3_600_000),
                ReminderEntity(itemType = ItemType.HABIT, itemId = 1, time = 7 * 60 + 30L),
            ),
            reminders,
        )
    }

    @Test
    fun `checklist items of a missing task are skipped`() {
        val sheets = BackupFormat.toSheets(data, TabOrder.default, zone).map { sheet ->
            if (sheet.name == "Checklists") sheet.copy(rows = sheet.rows + listOf(listOf("99", "", "1", "Orphan"))) else sheet
        }
        val result = BackupFormat.fromSheets(sheets, zone)
        assertEquals(1, result.skipped)
        assertEquals(2, result.data.checklistItems.size)
    }

    @Test
    fun `sheets follow the tab order, then the extra sheets`() {
        val order = TabOrder.default.reversed()
        val names = BackupFormat.toSheets(data, order, zone).map { it.name }
        // Decisions have a sheet only when the data came from the app with them (see the decisions test).
        assertEquals(order.filter { it != ItemType.DECISION }.map { it.tabLabel } + listOf("Checklists", "Note lists", "Idea lists", "Profiles", "Person items", "Chapters", "Habit history", "Links", "Link labels", "Tags", "Images", "Levels", "Reminders", "Settings", "Schedules", "Glossary"), names)
    }

    @Test
    fun `rows typed in Excel import with labels, blank ids and Excel date numbers`() {
        val sheets = BackupFormat.toSheets(BackupData(), TabOrder.default, zone).map { sheet ->
            when (sheet.name) {
                "Tasks" -> sheet.copy(rows = sheet.rows + listOf(listOf("", "New task", "", "46320", "high", "yes", "Every N days", "", "", "3")))
                "Plans" -> sheet.copy(rows = sheet.rows + listOf(listOf("4", "Plan"), listOf("", "Another plan"), listOf("", "", "", "")))
                else -> sheet
            }
        }
        val back = BackupFormat.fromSheets(sheets, zone, now = created).data
        val task = back.tasks.single()
        assertEquals(1L, task.id)
        assertEquals(LocalDate.of(2026, 10, 25), task.dueDate)
        assertEquals(Priority.HIGH, task.priority)
        assertTrue(task.completed)
        assertEquals(RecurrenceType.EVERY_N_DAYS, task.recurrenceType)
        assertEquals(3, task.intervalDays)
        assertEquals(created, task.createdAt)
        // A blank id gets the next one after the largest given id; fully blank rows are ignored.
        assertEquals(listOf(4L, 5L), back.plans.map { it.id })
    }

    @Test
    fun `references to missing items are skipped and counted`() {
        val sheets = BackupFormat.toSheets(data, TabOrder.default, zone).map { sheet ->
            when (sheet.name) {
                "Links" -> sheet.copy(rows = sheet.rows + listOf(listOf("Task", "1", "", "Habit", "99")))
                "Tags" -> sheet.copy(rows = sheet.rows + listOf(listOf("Note", "42", "", "work")))
                else -> sheet
            }
        }
        val result = BackupFormat.fromSheets(sheets, zone)
        assertEquals(2, result.skipped)
        assertEquals(data.links.size, result.data.links.size)
    }

    @Test
    fun `a completed plan with an open child is reopened`() {
        val sheets = BackupFormat.toSheets(data.copy(plans = listOf(PlanEntity(1, "Parent", completed = true), PlanEntity(2, "Child", parentId = 1))), TabOrder.default, zone)
        val plans = BackupFormat.fromSheets(sheets, zone).data.plans
        assertFalse(plans.first { it.id == 1L }.completed)
        assertNull(plans.first { it.id == 1L }.parentId)
    }

    @Test(expected = ImportException::class)
    fun `a missing tab sheet stops the import`() {
        BackupFormat.fromSheets(BackupFormat.toSheets(data, TabOrder.default, zone).filterNot { it.name == "Quotes" }, zone)
    }

    @Test
    fun `a bad value names the sheet and row`() {
        val sheets = BackupFormat.toSheets(data, TabOrder.default, zone).map { sheet ->
            if (sheet.name == "Tasks") sheet.copy(rows = sheet.rows + listOf(listOf("9", "Bad", "", "", "Urgent"))) else sheet
        }
        val error = runCatching { BackupFormat.fromSheets(sheets, zone) }.exceptionOrNull()
        assertTrue(error is ImportException)
        assertTrue(error!!.message!!, error.message!!.startsWith("\"Tasks\" row 6: Priority \"Urgent\""))
    }

    @Test(expected = ImportException::class)
    fun `duplicate ids stop the import`() {
        val sheets = listOf(Sheet("Plans", listOf(listOf("ID", "Title"), listOf("1", "A"), listOf("1", "B"))))
        BackupFormat.fromSheets(BackupFormat.toSheets(BackupData(), TabOrder.default, zone).filterNot { it.name == "Plans" } + sheets, zone)
    }

    @Test
    fun hiddenTabsRoundTripAndOlderWorkbooksLeaveThemAlone() {
        val sheets = BackupFormat.toSheets(data, TabOrder.default, zone, hiddenTabs = setOf(ItemType.QUOTE))
        assertEquals(setOf(ItemType.QUOTE), BackupFormat.fromSheets(sheets, zone).settings?.hiddenTabs)
        // A workbook from before the Hidden column says nothing about hiding.
        val older = sheets.map { sheet -> if (sheet.name == "Settings") sheet.copy(rows = sheet.rows.map { it.dropLast(1) }) else sheet }
        assertEquals(null, BackupFormat.fromSheets(older, zone).settings?.hiddenTabs)
    }

    @Test
    fun anOlderWorkbooksGoalsComeInAsVisions() {
        val sheets = BackupFormat.toSheets(data, TabOrder.default, zone).map { sheet ->
            when (sheet.name) {
                "Links" -> sheet.copy(rows = sheet.rows + listOf(listOf("Goal", "8", "Writer", "Task", "1", "Water plants", "", "", ""), listOf("Habit", "1", "", "Goal", "99")))
                "Tags" -> sheet.copy(rows = sheet.rows + listOf(listOf("Goal", "8", "Writer", "career")))
                "Settings" -> sheet.copy(rows = sheet.rows + listOf(listOf("Goals", "11", "Purple", "", "", "", "", "Do", "No")))
                else -> sheet
            }
        } + Sheet("Goals", listOf(listOf("ID", "Title", "Strategy", "Created", "Order", "Priority"), listOf("8", "Writer", "Substack", "", "0", "High")))
        val back = BackupFormat.fromSheets(sheets, zone).data
        val vision = back.ideas.single { it.title == "Writer" }
        assertEquals(IdeaKind.VISION, vision.kind)
        assertEquals("Substack", vision.body)
        assertEquals(Priority.HIGH, vision.priority)
        assertEquals(null, vision.parentId)
        // After the ideas already there.
        assertTrue(vision.id > data.ideas.maxOf { it.id })
        val ref = ItemRef(ItemType.IDEA, vision.id)
        assertTrue(back.links.any { setOf(ItemRef(it.aType, it.aId), ItemRef(it.bType, it.bId)) == setOf(ref, ItemRef(ItemType.TASK, 1)) })
        assertEquals(data.links.size + 1, back.links.size)
        assertTrue(back.itemTags.any { it.type == ItemType.IDEA && it.itemId == vision.id })
    }
}
