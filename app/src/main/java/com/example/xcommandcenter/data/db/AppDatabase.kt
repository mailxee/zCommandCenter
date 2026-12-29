package com.example.xcommandcenter.data.db

import android.content.Context
import androidx.room.AutoMigration
import androidx.room.DeleteColumn
import androidx.room.migration.AutoMigrationSpec
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.TypeConverters
import androidx.sqlite.db.SupportSQLiteDatabase
import com.example.xcommandcenter.data.dao.BackupDao
import com.example.xcommandcenter.data.dao.DecisionDao
import com.example.xcommandcenter.data.entity.DecisionCriterionEntity
import com.example.xcommandcenter.data.entity.DecisionEntity
import com.example.xcommandcenter.data.entity.DecisionNoteEntity
import com.example.xcommandcenter.data.entity.DecisionOptionEntity
import com.example.xcommandcenter.data.entity.DecisionScoreEntity
import com.example.xcommandcenter.data.dao.ImageDao
import com.example.xcommandcenter.data.dao.LevelDao
import com.example.xcommandcenter.data.dao.BlockDao
import com.example.xcommandcenter.data.dao.BookDao
import com.example.xcommandcenter.data.dao.HabitDao
import com.example.xcommandcenter.data.dao.LinkDao
import com.example.xcommandcenter.data.dao.NoteDao
import com.example.xcommandcenter.data.dao.PersonDao
import com.example.xcommandcenter.data.dao.IdeaDao
import com.example.xcommandcenter.data.entity.IdeaEntity
import com.example.xcommandcenter.data.entity.ImageEntity
import com.example.xcommandcenter.data.entity.ItemLevelEntity
import com.example.xcommandcenter.data.entity.GlossaryEntity
import com.example.xcommandcenter.data.dao.GlossaryDao
import com.example.xcommandcenter.data.entity.LinkLabelEntity
import com.example.xcommandcenter.domain.LinkLabels
import com.example.xcommandcenter.data.dao.PlanDao
import com.example.xcommandcenter.data.dao.QuoteDao
import com.example.xcommandcenter.data.dao.ReminderDao
import com.example.xcommandcenter.data.dao.ScheduleDao
import com.example.xcommandcenter.data.dao.TagDao
import com.example.xcommandcenter.data.dao.TaskDao
import com.example.xcommandcenter.data.dao.ShareDao
import com.example.xcommandcenter.data.entity.BlockEntity
import com.example.xcommandcenter.data.entity.BinEntryEntity
import com.example.xcommandcenter.data.dao.BinDao
import com.example.xcommandcenter.data.dao.RevisionDao
import com.example.xcommandcenter.data.entity.RevisionCardEntity
import com.example.xcommandcenter.data.entity.RevisionSetEntity
import com.example.xcommandcenter.data.entity.BookEntity
import com.example.xcommandcenter.data.entity.ChapterEntity
import com.example.xcommandcenter.data.entity.ChecklistItemEntity
import com.example.xcommandcenter.data.entity.HabitEntity
import com.example.xcommandcenter.data.entity.HabitMarkEntity
import com.example.xcommandcenter.data.entity.ItemIndexEntry
import com.example.xcommandcenter.data.entity.ItemTagEntity
import com.example.xcommandcenter.data.entity.KeptFindingEntity
import com.example.xcommandcenter.data.entity.LinkEntity
import com.example.xcommandcenter.data.entity.NoteEntity
import com.example.xcommandcenter.data.entity.NoteListItemEntity
import com.example.xcommandcenter.data.entity.IdeaListItemEntity
import com.example.xcommandcenter.data.entity.PersonEntity
import com.example.xcommandcenter.data.entity.PersonItemEntity
import com.example.xcommandcenter.data.entity.PersonProfileEntity
import com.example.xcommandcenter.data.entity.PlanEntity
import com.example.xcommandcenter.data.entity.QuoteEntity
import com.example.xcommandcenter.data.entity.ReminderEntity
import com.example.xcommandcenter.data.entity.ScheduleEntity
import com.example.xcommandcenter.data.entity.TagEntity
import com.example.xcommandcenter.data.entity.TaskEntity

@Database(
    entities = [
        TaskEntity::class,
        ChecklistItemEntity::class,
        HabitEntity::class,
        HabitMarkEntity::class,
        PlanEntity::class,
        NoteEntity::class,
        NoteListItemEntity::class,
        BookEntity::class,
        ChapterEntity::class,
        QuoteEntity::class,
        LinkEntity::class,
        TagEntity::class,
        ItemTagEntity::class,
        ReminderEntity::class,
        BlockEntity::class,
        ScheduleEntity::class,
        PersonEntity::class,
        PersonProfileEntity::class,
        PersonItemEntity::class,
        KeptFindingEntity::class,
        IdeaEntity::class,
        LinkLabelEntity::class,
        GlossaryEntity::class,
        IdeaListItemEntity::class,
        BinEntryEntity::class,
        RevisionSetEntity::class,
        RevisionCardEntity::class,
        ImageEntity::class,
        ItemLevelEntity::class,
        DecisionEntity::class,
        DecisionOptionEntity::class,
        DecisionCriterionEntity::class,
        DecisionScoreEntity::class,
        DecisionNoteEntity::class,
    ],
    views = [ItemIndexEntry::class],
    // Reset to 1 when Projects became Plans; databases from before that are not migrated (the app is reinstalled).
    // 2: habit reminders, note priority and lists, book read count and internalized.
    // 3: priority on goals, habits, plans, books and quotes.
    // 4: the reminders table, any number per item; a task's and a habit's one reminder are copied into it.
    // 5: the old single-reminder columns are dropped (two steps, so step 4 can still read them).
    // 6: the Schedule tab's blocks.
    // 7: several schedules; existing blocks go into the first.
    // 8: the People tab: people with their profiles and items.
    // 9: reminders can be carried over (a flag on each).
    // 10: Tidy links findings kept as they are.
    // 11: the Ideas tab.
    // 12: link labels, with the starting set.
    // 13: definitions rewritten in the glossary.
    // 14: ideas have lists, like notes.
    // 15: when a task was completed and when a habit mark was made, for apps that read the shared data.
    // 16: no goals: any left become visions in Ideas (a manual migration, see GoalsToVisions).
    // 17: the recycle bin.
    // 18: the Revise tab's sets and spaced repetition.
    // 19: time taken on habits, with a target; when a task was last changed, for archiving.
    // 20: starred ideas.
    // 21: images with people, ideas and notes.
    // 22: who may see each item on the website (only levels chosen on purpose are stored).
    // 23: the Decisions tab.
    // 24: the two default plans (every task and habit under one plan).
    version = AppDatabase.VERSION,
    autoMigrations = [
        AutoMigration(from = 1, to = 2),
        AutoMigration(from = 2, to = 3),
        AutoMigration(from = 3, to = 4, spec = AppDatabase.CopyReminders::class),
        AutoMigration(from = 4, to = 5, spec = AppDatabase.DropSingleReminders::class),
        AutoMigration(from = 5, to = 6),
        AutoMigration(from = 6, to = 7, spec = AppDatabase.AddSchedules::class),
        AutoMigration(from = 7, to = 8),
        AutoMigration(from = 8, to = 9),
        AutoMigration(from = 9, to = 10),
        AutoMigration(from = 10, to = 11),
        AutoMigration(from = 11, to = 12, spec = AppDatabase.AddLinkLabels::class),
        AutoMigration(from = 12, to = 13),
        AutoMigration(from = 13, to = 14),
        AutoMigration(from = 14, to = 15),
        AutoMigration(from = 16, to = 17),
        AutoMigration(from = 17, to = 18),
        AutoMigration(from = 18, to = 19),
        AutoMigration(from = 19, to = 20),
        AutoMigration(from = 20, to = 21),
        AutoMigration(from = 21, to = 22),
        AutoMigration(from = 22, to = 23),
        AutoMigration(from = 23, to = 24),
    ],
)
@TypeConverters(Converters::class)
abstract class AppDatabase : RoomDatabase() {
    abstract fun taskDao(): TaskDao
    abstract fun habitDao(): HabitDao
    abstract fun planDao(): PlanDao
    abstract fun noteDao(): NoteDao
    abstract fun bookDao(): BookDao
    abstract fun quoteDao(): QuoteDao
    abstract fun linkDao(): LinkDao
    abstract fun tagDao(): TagDao
    abstract fun backupDao(): BackupDao
    abstract fun reminderDao(): ReminderDao
    abstract fun blockDao(): BlockDao
    abstract fun scheduleDao(): ScheduleDao
    abstract fun personDao(): PersonDao
    abstract fun ideaDao(): IdeaDao
    abstract fun glossaryDao(): GlossaryDao
    abstract fun shareDao(): ShareDao
    abstract fun binDao(): BinDao
    abstract fun revisionDao(): RevisionDao
    abstract fun imageDao(): ImageDao
    abstract fun levelDao(): LevelDao
    abstract fun decisionDao(): DecisionDao
    abstract fun planHomeDao(): com.example.xcommandcenter.data.dao.PlanHomeDao

    /** Moves each task's and habit's single reminder into the new reminders table. */
    class CopyReminders : AutoMigrationSpec {
        override fun onPostMigrate(db: SupportSQLiteDatabase) {
            db.execSQL("INSERT INTO reminders (itemType, itemId, time) SELECT 'TASK', id, reminderAt FROM tasks WHERE reminderAt IS NOT NULL")
            db.execSQL("INSERT INTO reminders (itemType, itemId, time) SELECT 'HABIT', id, reminderMinutes FROM habits WHERE reminderMinutes IS NOT NULL")
        }
    }

    /** The labels links start with. */
    class AddLinkLabels : AutoMigrationSpec {
        override fun onPostMigrate(db: SupportSQLiteDatabase) = insertDefaultLabels(db)
    }

    /** The first schedule, which every existing block now belongs to. */
    class AddSchedules : AutoMigrationSpec {
        override fun onPostMigrate(db: SupportSQLiteDatabase) = insertFirstSchedule(db)
    }

    @DeleteColumn(tableName = "tasks", columnName = "reminderAt")
    @DeleteColumn(tableName = "habits", columnName = "reminderMinutes")
    class DropSingleReminders : AutoMigrationSpec

    companion object {
        /** The schema version; also reported to apps that read the shared data (see `ShareProvider`). */
        const val VERSION = 24

        /** The upgrades Room can't write itself; the rest are the auto-migrations above. */
        val MIGRATIONS = arrayOf(GoalsToVisions.MIGRATION_15_16)

        /** There is always a schedule; blocks default to this one. */
        fun insertFirstSchedule(db: SupportSQLiteDatabase) {
            db.execSQL("INSERT OR IGNORE INTO schedules (id, name, sortOrder, days) VALUES (1, '$FIRST_SCHEDULE', 0, 0)")
        }

        const val FIRST_SCHEDULE = "My schedule"

        /** The starting labels (see [LinkLabels.defaults]); ones already there are left alone. */
        fun insertDefaultLabels(db: SupportSQLiteDatabase) {
            LinkLabels.defaults.forEachIndexed { i, label ->
                db.execSQL(
                    "INSERT OR IGNORE INTO link_labels (`key`, forward, backward, sortOrder) VALUES (?, ?, ?, ?)",
                    arrayOf<Any?>(label.key, label.forward, label.backward, i),
                )
            }
        }

        fun create(context: Context): AppDatabase =
            Room.databaseBuilder(context, AppDatabase::class.java, "xcommandcenter.db")
                .addMigrations(*MIGRATIONS)
                .addCallback(
                    object : Callback() {
                        // Runs once, inside the transaction that creates the schema, so the
                        // seed is all-or-nothing and never re-inserted on later launches.
                        override fun onCreate(db: SupportSQLiteDatabase) {
                            insertFirstSchedule(db)
                            insertDefaultLabels(db)
                            SeedData.insert(db)
                        }
                    },
                )
                .build()
    }
}
