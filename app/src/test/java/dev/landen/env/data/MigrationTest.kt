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
            listOf("mode_rules", "modes", "todo_patterns", "todos").forEach { db.execSQL("DROP TABLE IF EXISTS `$it`") }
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
        assertEquals(5, migrated.openHelper.readableDatabase.version)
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
        assertEquals(5, migrated.openHelper.readableDatabase.version)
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
        assertEquals(5, migrated.openHelper.readableDatabase.version)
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
        assertEquals(5, migrated.openHelper.readableDatabase.version)
        migrated.close()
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
