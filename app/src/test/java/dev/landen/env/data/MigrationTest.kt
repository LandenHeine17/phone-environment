package dev.landen.env.data

import android.app.Application
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.test.core.app.ApplicationProvider
import dev.landen.env.core.DevFlags
import dev.landen.env.core.ProblemLog
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Updating from builds 1-5 (database v1) must keep the Feed and never crash. This builds a real
 * v1 file (Room's own tables, with the v2-only tables swapped back to the v1 sketch), then opens it
 * with today's database so Room runs MIGRATION_1_2 and checks the result against the schema it
 * generated. Any mismatch throws here instead of on the phone.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class MigrationTest {
    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        context.deleteDatabase(TEST_DB)
        context.deleteDatabase(EnvDatabase.NAME)
    }

    @After
    fun tearDown() {
        context.deleteDatabase(TEST_DB)
        context.deleteDatabase(EnvDatabase.NAME)
    }

    @Test
    fun v1ToV2KeepsTheFeedAndValidates() {
        // 1. A database with one Feed capture in it.
        val fresh = EnvDatabase.build(context, TEST_DB)
        runBlocking { fresh.raw().insert(sampleRaw()) }
        fresh.close()

        // 2. Turn it back into a v1 file.
        val path = context.getDatabasePath(TEST_DB).path
        SQLiteDatabase.openDatabase(path, null, SQLiteDatabase.OPEN_READWRITE).use { db ->
            listOf("mode_rules", "modes", "todo_patterns", "todos", "calendar_ideas").forEach { db.execSQL("DROP TABLE IF EXISTS `$it`") }
            feedItemsAsV2(db)
            db.execSQL(
                "CREATE TABLE IF NOT EXISTS `todos` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `title` TEXT NOT NULL, " +
                    "`dueAt` INTEGER, `datePhrase` TEXT, `sourceFeedItemId` INTEGER, `status` TEXT NOT NULL, `createdAt` INTEGER NOT NULL)",
            )
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_todos_status` ON `todos` (`status`)")
            db.execSQL("UPDATE room_master_table SET identity_hash = 'v1-for-test'")
            db.version = 1
        }

        // 3. Open with today's code: migrates, then Room validates every table.
        val migrated = EnvDatabase.build(context, TEST_DB)
        migrated.openHelper.writableDatabase
        runBlocking {
            assertEquals("Feed data survives the update", 1, migrated.raw().count())
            // New tables work.
            val modeId = migrated.modes().insertMode(
                ModeEntity(name = "Class", accent = 0xFFF28B82, priority = 40, pinnedApps = null, hiddenApps = "",
                    breakthrough = "People,School", cards = "Now,Todo", isDefault = false, sortOrder = 1),
            )
            migrated.modes().insertRule(
                RuleEntity(modeId = modeId, type = "Calendar", enabled = true, days = "", startMinute = 0, endMinute = 0,
                    text = "CSCE", calendarId = null, lat = null, lon = null, radiusMeters = 200),
            )
            val todoId = migrated.todos().insert(
                TodoEntity(title = "HW3", dueAt = 1L, hasTime = true, datePhrase = null, sourceFeedItemId = null, sourcePackage = null,
                    patternKey = null, origin = "manual", status = "active", createdAt = 1L, doneAt = null, dedupeKey = "k"),
            )
            assertTrue(todoId > 0)
            assertEquals(1, migrated.modes().rules().size)
            // Deleting a mode takes its rules with it.
            dev.landen.env.modes.ModeRepository(db = { migrated }).deleteMode(modeId)
            assertEquals(0, migrated.modes().rules().size)
            assertEquals(0, migrated.modes().count())
        }
        assertEquals(6, migrated.openHelper.readableDatabase.version)
        migrated.close()
    }

    @Test
    fun v2ToV3KeepsFeedCards() {
        val fresh = EnvDatabase.build(context, TEST_DB)
        fresh.openHelper.writableDatabase
        fresh.close()

        val path = context.getDatabasePath(TEST_DB).path
        SQLiteDatabase.openDatabase(path, null, SQLiteDatabase.OPEN_READWRITE).use { db ->
            feedItemsAsV2(db)
            db.execSQL("DROP TABLE IF EXISTS `calendar_ideas`")
            db.execSQL(
                "INSERT INTO feed_items (threadKey, packageName, appLabel, section, sender, conversationId, title, preview, " +
                    "isConversation, isGroup, unreadCount, totalCount, latestTime, lastMessageTime, lastKey, isDismissed, dismissedAt, " +
                    "originalCleared, passThrough, isSample, firstSeen) VALUES ('t', 'com.example', 'Example', 'People', NULL, NULL, " +
                    "'Sam', 'hi', 1, 0, 1, 1, 5, 5, 'k', 0, NULL, 0, 0, 0, 1)",
            )
            db.execSQL("UPDATE room_master_table SET identity_hash = 'v2-for-test'")
            db.version = 2
        }

        val migrated = EnvDatabase.build(context, TEST_DB)
        migrated.openHelper.writableDatabase
        runBlocking {
            val row = migrated.feed().byThread("t")!!
            assertEquals("Sam", row.title)
            assertFalse(row.clearedElsewhere)
            assertEquals(1, migrated.feed().dismissHandled(row.id, 9))
            assertTrue(migrated.feed().get(row.id)!!.clearedElsewhere)
        }
        assertEquals(6, migrated.openHelper.readableDatabase.version)
        migrated.close()
    }

    @Test
    fun v3ToV4AddsCalendarIdeasAndKeepsTheFeed() {
        val fresh = EnvDatabase.build(context, TEST_DB)
        runBlocking { fresh.raw().insert(sampleRaw()) }
        fresh.close()

        val path = context.getDatabasePath(TEST_DB).path
        SQLiteDatabase.openDatabase(path, null, SQLiteDatabase.OPEN_READWRITE).use { db ->
            db.execSQL("DROP TABLE IF EXISTS `calendar_ideas`")
            db.execSQL("UPDATE room_master_table SET identity_hash = 'v3-for-test'")
            db.version = 3
        }

        val migrated = EnvDatabase.build(context, TEST_DB)
        migrated.openHelper.writableDatabase
        runBlocking {
            assertEquals(1, migrated.raw().count())
            val id = migrated.ideas().insert(
                CalendarIdeaEntity(
                    createdAt = 1L, kind = "event", title = "FLL – Team Meeting", calendar = "Clubs & Activities",
                    startAt = 10L, endAt = 20L, hasTime = true, datePhrase = "Sun 2pm", location = null, bring = null,
                    going = "unknown", repeats = false, score = 0.8, status = "review", reason = "Watch-only for now",
                    sourceKey = "k", sourcePackage = "com.example", sourceLabel = "Example", chatName = null, sender = null,
                    feedItemId = null, dedupeKey = "d", eventId = null, byModel = false, fromShare = false,
                    suspicious = false, autoAdded = false, decidedAt = null,
                ),
            )
            assertTrue(id > 0)
            assertEquals("FLL – Team Meeting", migrated.ideas().get(id)!!.title)
        }
        assertEquals(6, migrated.openHelper.readableDatabase.version)
        migrated.close()
    }

    @Test
    fun v4ToV5KeepsToDosAndAddsSyncColumns() {
        val fresh = EnvDatabase.build(context, TEST_DB)
        fresh.openHelper.writableDatabase
        fresh.close()

        val path = context.getDatabasePath(TEST_DB).path
        SQLiteDatabase.openDatabase(path, null, SQLiteDatabase.OPEN_READWRITE).use { db ->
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
                "INSERT INTO todos (title, dueAt, hasTime, datePhrase, sourceFeedItemId, sourcePackage, patternKey, origin, status, createdAt, doneAt, dedupeKey) " +
                    "VALUES ('Buy batteries', NULL, 0, NULL, NULL, NULL, NULL, 'manual', 'active', 1, NULL, 'k1')",
            )
            ideasAsV5(db)
            db.execSQL("UPDATE room_master_table SET identity_hash = 'v4-for-test'")
            db.version = 4
        }

        val migrated = EnvDatabase.build(context, TEST_DB)
        migrated.openHelper.writableDatabase
        runBlocking {
            val t = migrated.todos().byDedupeKey("k1")!!
            assertEquals("Buy batteries", t.title)
            assertEquals(null, t.remoteId)
            assertFalse(t.dirty)
            assertEquals(1, migrated.todos().toPush().size) // never synced, so it goes up on the first sync
        }
        assertEquals(6, migrated.openHelper.readableDatabase.version)
        migrated.close()
    }

    /** The update that made one Review: nothing that was waiting, listed or learned gets lost. */
    @Test
    fun v5ToV6MovesSuggestedToDosToReviewAndKeepsTheRest() {
        val fresh = EnvDatabase.build(context, TEST_DB)
        fresh.openHelper.writableDatabase
        fresh.close()

        val path = context.getDatabasePath(TEST_DB).path
        SQLiteDatabase.openDatabase(path, null, SQLiteDatabase.OPEN_READWRITE).use { db ->
            ideasAsV5(db)
            db.execSQL(
                "INSERT INTO feed_items (id, threadKey, packageName, appLabel, section, sender, conversationId, title, preview, isConversation, isGroup, unreadCount, " +
                    "totalCount, latestTime, lastMessageTime, lastKey, isDismissed, dismissedAt, originalCleared, passThrough, isSample, firstSeen, clearedElsewhere) VALUES " +
                    "(7, 'gm|c:luna', 'com.groupme.android', 'GroupMe', 'Clubs', 'Sam', NULL, 'Lunabotics', 'bring the drill', 1, 1, 0, 1, 5, 5, 'k', 0, NULL, 0, 0, 0, 1, 0)",
            )
            fun todo(title: String, status: String, origin: String, feed: String, key: String) = db.execSQL(
                "INSERT INTO todos (title, dueAt, hasTime, datePhrase, sourceFeedItemId, sourcePackage, patternKey, origin, status, createdAt, doneAt, dedupeKey, dirty, deleted) " +
                    "VALUES ('$title', 99, 0, NULL, $feed, 'com.groupme.android', NULL, '$origin', '$status', 3, NULL, '$key', 0, 0)",
            )
            todo("Bring the drill", "suggested", "suggested", "7", "a")
            todo("An old one", "suggested", "suggested", "NULL", "b")
            todo("On my list", "active", "suggested", "7", "c")
            todo("Said no", "dismissed", "suggested", "7", "d")
            db.execSQL("INSERT INTO todo_patterns (patternKey, accepted, dismissed) VALUES ('com.groupme.android|bring', 0, 3)")
            db.execSQL(
                "INSERT INTO calendar_ideas (createdAt, kind, title, calendar, startAt, hasTime, going, repeats, score, status, reason, sourceKey, sourcePackage, sourceLabel, " +
                    "dedupeKey, byModel, fromShare, suspicious, autoAdded) VALUES (2, 'event', 'Workday', 'Clubs & Activities', 50, 1, 'unknown', 0, 0.8, 'review', 'No date I could read', " +
                    "'gm|c:luna', 'com.groupme.android', 'GroupMe', 'workday|1', 0, 0, 0, 0)",
            )
            db.execSQL("UPDATE room_master_table SET identity_hash = 'v5-for-test'")
            db.version = 5
        }

        val migrated = EnvDatabase.build(context, TEST_DB)
        migrated.openHelper.writableDatabase
        runBlocking {
            val cards = migrated.ideas().waiting()
            assertEquals(setOf("Workday", "Bring the drill", "An old one"), cards.map { it.title }.toSet())
            val drill = cards.first { it.title == "Bring the drill" }
            assertEquals("task", drill.kind)
            assertEquals("Lunabotics", drill.chatName)
            assertEquals("gm|c:luna", drill.sourceKey)
            assertEquals("GroupMe", drill.sourceLabel)
            assertEquals(7L, drill.feedItemId)
            assertEquals(99L, drill.startAt)
            assertEquals("all of them get read the new way once", 3, migrated.ideas().oldReadings().size)
            assertEquals(setOf("On my list", "Said no"), migrated.todos().all().map { it.title }.toSet())
            assertEquals(3, migrated.todos().pattern("com.groupme.android|bring")!!.dismissed)
        }
        assertEquals(6, migrated.openHelper.readableDatabase.version)
        migrated.close()
    }

    /** calendar_ideas as builds up to v0.1.179 made it. */
    private fun ideasAsV5(db: SQLiteDatabase) {
        db.execSQL("DROP TABLE IF EXISTS `calendar_ideas`")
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

    /** feed_items as builds up to v0.1.16 made it (before clearedElsewhere). */
    private fun feedItemsAsV2(db: SQLiteDatabase) {
        db.execSQL("DROP TABLE IF EXISTS `feed_items`")
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `feed_items` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `threadKey` TEXT NOT NULL, " +
                "`packageName` TEXT NOT NULL, `appLabel` TEXT NOT NULL, `section` TEXT NOT NULL, `sender` TEXT, `conversationId` TEXT, " +
                "`title` TEXT NOT NULL, `preview` TEXT NOT NULL, `isConversation` INTEGER NOT NULL, `isGroup` INTEGER NOT NULL, " +
                "`unreadCount` INTEGER NOT NULL, `totalCount` INTEGER NOT NULL, `latestTime` INTEGER NOT NULL, `lastMessageTime` INTEGER NOT NULL, " +
                "`lastKey` TEXT, `isDismissed` INTEGER NOT NULL, `dismissedAt` INTEGER, `originalCleared` INTEGER NOT NULL, " +
                "`passThrough` INTEGER NOT NULL, `isSample` INTEGER NOT NULL, `firstSeen` INTEGER NOT NULL)",
        )
        db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_feed_items_threadKey` ON `feed_items` (`threadKey`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_feed_items_latestTime` ON `feed_items` (`latestTime`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_feed_items_lastKey` ON `feed_items` (`lastKey`)")
    }

    @Test
    fun aCorruptFileIsResetInsteadOfCrashing() {
        val file = context.getDatabasePath(EnvDatabase.NAME)
        file.parentFile?.mkdirs()
        file.writeText("this is not a database ".repeat(200))

        val holder = DbHolder(context, ProblemLog(context), DevFlags(context))
        val db = runBlocking { holder.get() }
        runBlocking { assertEquals(0, db.raw().count()) }
        assertTrue("the reset is reported so Home can say so", holder.wasReset.value)
        assertFalse(holder.unavailable.value)
        holder.acknowledgeReset()
        assertFalse(holder.wasReset.value)
        db.close()
    }

    @Test
    fun theDeveloperSwitchMakesItUnavailableAndBack() {
        val flags = DevFlags(context)
        val holder = DbHolder(context, ProblemLog(context), flags)
        flags.simulateDbFailure = true
        val failed = runCatching { runBlocking { holder.get() } }.exceptionOrNull()
        assertTrue(failed is DbUnavailable)
        assertTrue(holder.unavailable.value)
        flags.simulateDbFailure = false
        holder.clearUnavailable()
        assertFalse(holder.unavailable.value)
        val db = runBlocking { holder.get() }
        db.close()
    }

    private fun sampleRaw() = RawNotificationEntity(
        key = "k", packageName = "com.example", appLabel = "Example", postTime = 1L, receivedAt = 1L, title = "t",
        json = "{}", hadCode = false, codeRedactedBySystem = false, handler = null, handlerError = null,
        source = "sample", skippedFromFeed = false,
    )

    private companion object {
        const val TEST_DB = "migration-test.db"
    }
}
