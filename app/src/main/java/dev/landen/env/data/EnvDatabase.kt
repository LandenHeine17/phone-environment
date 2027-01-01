package dev.landen.env.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        RawNotificationEntity::class, FeedItemEntity::class, FeedMessageEntity::class,
        TodoEntity::class, TodoPatternEntity::class, ModeEntity::class, RuleEntity::class,
        CalendarIdeaEntity::class,
    ],
    version = 6,
    exportSchema = true,
)
abstract class EnvDatabase : RoomDatabase() {
    abstract fun raw(): RawDao
    abstract fun feed(): FeedDao
    abstract fun todos(): TodoDao
    abstract fun modes(): ModeDao
    abstract fun ideas(): IdeaDao

    companion object {
        const val NAME = "env.db"

        /**
         * Real migrations from M8 on: updating keeps your Feed, to-dos and modes.
         * Going back to an older build (downgrade) still wipes, because old code can't read new tables.
         * Never opened on Home's startup path; DbHolder opens it off the main thread and recovers if it fails.
         */
        fun build(context: Context, name: String? = NAME): EnvDatabase {
            val builder = if (name == null) {
                Room.inMemoryDatabaseBuilder(context.applicationContext, EnvDatabase::class.java)
            } else {
                Room.databaseBuilder(context.applicationContext, EnvDatabase::class.java, name)
            }
            return builder
                .addMigrations(*MIGRATIONS)
                .fallbackToDestructiveMigrationOnDowngrade(dropAllTables = true)
                .build()
        }

        /**
         * v1 (builds 1-5) to v2 (M6/M7): the old `todos` table was an unused sketch, so it's
         * replaced; to-do patterns, modes and mode rules are new. The Feed tables don't change.
         */
        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("DROP TABLE IF EXISTS `todos`")
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `todos` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `title` TEXT NOT NULL, " +
                        "`dueAt` INTEGER, `hasTime` INTEGER NOT NULL, `datePhrase` TEXT, `sourceFeedItemId` INTEGER, " +
                        "`sourcePackage` TEXT, `patternKey` TEXT, `origin` TEXT NOT NULL, `status` TEXT NOT NULL, " +
                        "`createdAt` INTEGER NOT NULL, `doneAt` INTEGER, `dedupeKey` TEXT NOT NULL)",
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_todos_status` ON `todos` (`status`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_todos_dueAt` ON `todos` (`dueAt`)")
                db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_todos_dedupeKey` ON `todos` (`dedupeKey`)")
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `todo_patterns` (`patternKey` TEXT NOT NULL, `accepted` INTEGER NOT NULL, " +
                        "`dismissed` INTEGER NOT NULL, PRIMARY KEY(`patternKey`))",
                )
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `modes` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `name` TEXT NOT NULL, " +
                        "`accent` INTEGER NOT NULL, `priority` INTEGER NOT NULL, `pinnedApps` TEXT, `hiddenApps` TEXT NOT NULL, " +
                        "`breakthrough` TEXT NOT NULL, `cards` TEXT NOT NULL, `isDefault` INTEGER NOT NULL, `sortOrder` INTEGER NOT NULL)",
                )
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `mode_rules` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `modeId` INTEGER NOT NULL, " +
                        "`type` TEXT NOT NULL, `enabled` INTEGER NOT NULL, `days` TEXT NOT NULL, `startMinute` INTEGER NOT NULL, " +
                        "`endMinute` INTEGER NOT NULL, `text` TEXT NOT NULL, `calendarId` INTEGER, `lat` REAL, `lon` REAL, " +
                        "`radiusMeters` INTEGER NOT NULL, FOREIGN KEY(`modeId`) REFERENCES `modes`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )",
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_mode_rules_modeId` ON `mode_rules` (`modeId`)")
            }
        }

        /** v2 to v3: Feed cards remember when they were cleared in Samsung's panel (so a re-post brings them back). */
        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `feed_items` ADD COLUMN `clearedElsewhere` INTEGER NOT NULL DEFAULT 0")
            }
        }

        /** v3 to v4: the calendar ideas table. Nothing else changes. */
        val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `calendar_ideas` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `createdAt` INTEGER NOT NULL, " +
                        "`kind` TEXT NOT NULL, `title` TEXT NOT NULL, `calendar` TEXT NOT NULL, `startAt` INTEGER, `endAt` INTEGER, " +
                        "`hasTime` INTEGER NOT NULL, `datePhrase` TEXT, `location` TEXT, `bring` TEXT, `going` TEXT NOT NULL, " +
                        "`repeats` INTEGER NOT NULL, `score` REAL NOT NULL, `status` TEXT NOT NULL, `reason` TEXT, `sourceKey` TEXT NOT NULL, " +
                        "`sourcePackage` TEXT NOT NULL, `sourceLabel` TEXT NOT NULL, `chatName` TEXT, `sender` TEXT, `feedItemId` INTEGER, " +
                        "`dedupeKey` TEXT NOT NULL, `eventId` INTEGER, `byModel` INTEGER NOT NULL, `fromShare` INTEGER NOT NULL, " +
                        "`suspicious` INTEGER NOT NULL, `autoAdded` INTEGER NOT NULL, `decidedAt` INTEGER)",
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_calendar_ideas_status` ON `calendar_ideas` (`status`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_calendar_ideas_startAt` ON `calendar_ideas` (`startAt`)")
                db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_calendar_ideas_dedupeKey` ON `calendar_ideas` (`dedupeKey`)")
            }
        }

        /** v4 to v5: to-dos remember their Google Tasks id and whether they changed since the last sync. */
        val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                // Only adds what's missing, so a half-finished upgrade can be finished safely.
                val have = HashSet<String>()
                db.query("PRAGMA table_info(`todos`)").use { c ->
                    val name = c.getColumnIndex("name")
                    while (c.moveToNext()) have += c.getString(name)
                }
                if ("remoteId" !in have) db.execSQL("ALTER TABLE `todos` ADD COLUMN `remoteId` TEXT")
                if ("remoteUpdated" !in have) db.execSQL("ALTER TABLE `todos` ADD COLUMN `remoteUpdated` INTEGER")
                if ("dirty" !in have) db.execSQL("ALTER TABLE `todos` ADD COLUMN `dirty` INTEGER NOT NULL DEFAULT 0")
                if ("deleted" !in have) db.execSQL("ALTER TABLE `todos` ADD COLUMN `deleted` INTEGER NOT NULL DEFAULT 0")
            }
        }

        /**
         * v5 to v6: one Review. Cards remember what kind of message they came from, and to-do suggestions
         * that were waiting on the To-do page become Review cards. Your own to-dos and what you taught stay as they are.
         */
        val MIGRATION_5_6 = object : Migration(5, 6) {
            override fun migrate(db: SupportSQLiteDatabase) {
                val have = HashSet<String>()
                db.query("PRAGMA table_info(`calendar_ideas`)").use { c ->
                    val name = c.getColumnIndex("name")
                    while (c.moveToNext()) have += c.getString(name)
                }
                for ((column, type) in listOf("sort" to "TEXT", "topic" to "TEXT", "messageAt" to "INTEGER", "place" to "TEXT")) {
                    if (column !in have) db.execSQL("ALTER TABLE `calendar_ideas` ADD COLUMN `$column` $type")
                }
                db.execSQL(
                    "INSERT OR IGNORE INTO `calendar_ideas` (`createdAt`, `kind`, `title`, `calendar`, `startAt`, `endAt`, `hasTime`, `datePhrase`, `location`, `bring`, " +
                        "`going`, `repeats`, `score`, `status`, `reason`, `sourceKey`, `sourcePackage`, `sourceLabel`, `chatName`, `sender`, `feedItemId`, `dedupeKey`, " +
                        "`eventId`, `byModel`, `fromShare`, `suspicious`, `autoAdded`, `decidedAt`) " +
                        "SELECT t.`createdAt`, 'task', t.`title`, 'Personal', t.`dueAt`, NULL, t.`hasTime`, t.`datePhrase`, NULL, NULL, " +
                        "'unknown', 0, 0.6, 'review', NULL, COALESCE(f.`threadKey`, COALESCE(t.`sourcePackage`, '-') || '|'), COALESCE(t.`sourcePackage`, '-'), " +
                        "COALESCE(f.`appLabel`, 'a notification'), CASE WHEN f.`isConversation` = 1 THEN f.`title` END, f.`sender`, t.`sourceFeedItemId`, 'todo|' || t.`dedupeKey`, " +
                        "NULL, 0, 0, 0, 0, NULL FROM `todos` t LEFT JOIN `feed_items` f ON f.`id` = t.`sourceFeedItemId` WHERE t.`status` = 'suggested' AND t.`deleted` = 0",
                )
                db.execSQL("DELETE FROM `todos` WHERE `status` = 'suggested'")
            }
        }

        val MIGRATIONS: Array<Migration> = arrayOf(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6)
    }
}
