package com.example.xcommandcenter

import com.example.xcommandcenter.share.HandoffGate
import com.example.xcommandcenter.data.repository.PersonRepository
import com.example.xcommandcenter.data.repository.ImageRepository
import com.example.xcommandcenter.data.repository.IdeaRepository
import com.example.xcommandcenter.data.prefs.ModeRepository
import com.example.xcommandcenter.data.prefs.MapPrefsRepository
import com.example.xcommandcenter.data.repository.GlossaryRepository
import android.content.Context
import com.example.xcommandcenter.data.prefs.RevisionPrefsRepository
import com.example.xcommandcenter.data.repository.RevisionRepository
import com.example.xcommandcenter.data.bin.RecycleBin
import com.example.xcommandcenter.data.prefs.BinPrefsRepository
import com.example.xcommandcenter.data.backup.BackupRepository
import com.example.xcommandcenter.data.backup.AutoBackupRepository
import com.example.xcommandcenter.data.backup.CompleteBackup
import com.example.xcommandcenter.domain.ItemType
import com.example.xcommandcenter.domain.ItemRef
import com.example.xcommandcenter.domain.TaskArchive
import com.example.xcommandcenter.data.prefs.ArchivePrefsRepository
import com.example.xcommandcenter.data.db.AppDatabase
import com.example.xcommandcenter.data.prefs.CollapsedPlansRepository
import com.example.xcommandcenter.data.prefs.ItemStyleRepository
import com.example.xcommandcenter.data.prefs.ReminderPrefsRepository
import com.example.xcommandcenter.data.prefs.RoutePrefsRepository
import com.example.xcommandcenter.data.prefs.ScheduleChoiceRepository
import com.example.xcommandcenter.data.prefs.TabOrderRepository
import com.example.xcommandcenter.data.prefs.TaskSortRepository
import com.example.xcommandcenter.data.prefs.ShareAccessRepository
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
import com.example.xcommandcenter.reminder.ReminderScheduler
import com.example.xcommandcenter.ui.common.ItemCardSource
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

/** Hand-written dependency container: one instance per process, owned by [XCommandCenterApp]. */
class AppContainer(context: Context) {
    val applicationScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    private val database = AppDatabase.create(context)

    val reminderScheduler = ReminderScheduler(context)
    val tabOrderRepository = TabOrderRepository(context)
    val taskSortRepository = TaskSortRepository(context)
    val itemStyleRepository = ItemStyleRepository(context)
    val collapsedPlansRepository = CollapsedPlansRepository(context)
    val collapsedIdeasRepository = CollapsedPlansRepository(context, CollapsedPlansRepository.IDEAS_KEY)
    val routePrefsRepository = RoutePrefsRepository(context)
    val modeRepository = ModeRepository(context)
    val mapPrefsRepository = MapPrefsRepository(context)
    /** Who may see each item on the website (§2.101). */
    val levelRepository = com.example.xcommandcenter.data.repository.LevelRepository(database.levelDao(), database.linkDao())
    /** Keeps every task and habit under one plan (§2.106). */
    val planHomes = com.example.xcommandcenter.data.repository.PlanHomes(database)
    val linkRepository = LinkRepository(
        database.linkDao(), routePrefsRepository.route, modeRepository.mode, modeRepository.tabModes,
        routePrefsRepository.thinkRoute, levelRepository, planHomes,
    )
    val tagRepository = TagRepository(database.tagDao())
    val reminderPrefsRepository = ReminderPrefsRepository(context)
    val reminderRepository: ReminderRepository = ReminderRepository(
        database.reminderDao(),
        database.habitDao(),
        reminderScheduler,
        activeSchedule = { scheduleRepository.activeId() },
        carryDays = { reminderPrefsRepository.carryDaysNow() },
    )
    val binPrefsRepository = BinPrefsRepository(context)
    val recycleBin: RecycleBin = RecycleBin(database, database.binDao(), binPrefsRepository, { reminderRepository }) { imageRepository.sweep() }
    val imageRepository: ImageRepository by lazy { ImageRepository(context, database.imageDao()) { recycleBin.imageFiles() } }
    private val scheduleChoiceRepository = ScheduleChoiceRepository(context)
    val scheduleRepository: ScheduleRepository = ScheduleRepository(database.scheduleDao(), scheduleChoiceRepository) { reminderRepository }
    val archivePrefsRepository = ArchivePrefsRepository(context)
    val taskRepository = TaskRepository(database.taskDao(), reminderRepository, bin = recycleBin) { id ->
        tagRepository.removeByName(ItemRef(ItemType.TASK, id), TaskArchive.TAG)
    }
    val habitRepository = HabitRepository(database.habitDao(), reminderRepository, bin = recycleBin)
    val planRepository = PlanRepository(database.planDao(), reminderRepository, bin = recycleBin, levels = levelRepository, homes = planHomes)
    val noteRepository = NoteRepository(database.noteDao(), reminderRepository, bin = recycleBin)
    val bookRepository = BookRepository(database.bookDao(), reminderRepository, bin = recycleBin)
    val quoteRepository = QuoteRepository(database.quoteDao(), reminderRepository, bin = recycleBin)
    val blockRepository = BlockRepository(database.blockDao(), reminderRepository, bin = recycleBin)
    val personRepository = PersonRepository(database.personDao(), reminderRepository, bin = recycleBin)
    val ideaRepository = IdeaRepository(database.ideaDao(), noteRepository, reminderRepository, database, bin = recycleBin, levels = levelRepository)
    val decisionRepository = com.example.xcommandcenter.data.repository.DecisionRepository(database.decisionDao(), reminderRepository, bin = recycleBin)
    val revisionPrefsRepository = RevisionPrefsRepository(context)
    val revisionRepository = RevisionRepository(database.revisionDao(), database.ideaDao(), database.noteDao(), revisionPrefsRepository)
    val glossaryRepository = GlossaryRepository(database.glossaryDao())
    val itemCardSource = ItemCardSource(
        taskRepository, habitRepository, planRepository, noteRepository, bookRepository, quoteRepository,
        blockRepository, personRepository, ideaRepository, glossaryRepository, scheduleRepository, linkRepository, tagRepository, reminderRepository,
        imageRepository.counts, decisionRepository,
    )
    val backupRepository = BackupRepository(
        context, database.backupDao(), reminderRepository, tabOrderRepository, itemStyleRepository, scheduleChoiceRepository, modeRepository,
    )
    val completeBackup = CompleteBackup(context, database, reminderRepository) { imageRepository }
    val webCopy = com.example.xcommandcenter.data.web.WebCopy(context, database.linkDao(), linkRepository, completeBackup, levelRepository, imageRepository)
    val autoBackupRepository = AutoBackupRepository(context, backupRepository, completeBackup)
    val shareAccessRepository = ShareAccessRepository(context)
    /** Desktop access (§2.103): who is paired, and the server. */
    val desktopAccess by lazy { com.example.xcommandcenter.desktop.DesktopAccess(context) }
    val desktopServer by lazy { com.example.xcommandcenter.desktop.DesktopServer(context, this, database, applicationScope) }

    val changeNotice = com.example.xcommandcenter.share.ChangeNotice(context, database, shareAccessRepository, applicationScope)
    val handoffGate = HandoffGate(context.packageManager, context.packageName, shareAccessRepository)
    /** Read by `ShareProvider` for apps the user allowed. */
    val shareDao = database.shareDao()
}
