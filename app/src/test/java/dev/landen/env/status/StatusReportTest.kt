package dev.landen.env.status

import android.app.Application
import android.content.Context
import android.app.ActivityManager.RunningAppProcessInfo
import android.app.ApplicationExitInfo
import android.content.Intent
import androidx.test.core.app.ApplicationProvider
import dev.landen.env.alarms.Alarm
import dev.landen.env.alarms.AlarmStore
import dev.landen.env.alarms.Challenge
import dev.landen.env.core.AppContainer
import dev.landen.env.core.ProblemLog
import dev.landen.env.data.CalendarIdeaEntity
import dev.landen.env.data.EnvDatabase
import dev.landen.env.data.FeedItemEntity
import dev.landen.env.data.FeedMessageEntity
import dev.landen.env.data.IdeaCount
import dev.landen.env.data.TodoEntity
import dev.landen.env.ideas.Sort
import dev.landen.env.ideas.Taste
import dev.landen.env.ideas.Tastes
import dev.landen.env.ideas.Where
import dev.landen.env.ideas.Wish
import dev.landen.env.modes.StarterModes
import dev.landen.env.notifications.model.LearnAction
import dev.landen.env.notifications.model.LearnScope
import dev.landen.env.notifications.model.LearnedRule
import dev.landen.env.settings.statusIntent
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
 * What Share status says, and above all what it doesn't. "Zebra" is put in every place Phone Env keeps
 * something of yours (made up, all of it), and none of it may come out.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class StatusReportTest {
    private val app = ApplicationProvider.getApplicationContext<Application>()
    private val now = System.currentTimeMillis()
    private fun prefs(name: String) = app.getSharedPreferences(name, Context.MODE_PRIVATE).edit()
    private var container: AppContainer? = null

    @Before fun fresh() = AlarmStore.forget()

    @After
    fun tearDown() {
        container?.let { c -> runBlocking { runCatching { c.database().close() } } }
        app.deleteDatabase(EnvDatabase.NAME)
        AlarmStore.forget()
    }

    private fun report(c: AppContainer) = runBlocking { StatusReport(app, c).write() }
    private fun has(text: String, part: String) = assertTrue("'$part' isn't in:\n$text", part in text)

    private fun idea(n: Int, status: String, sort: Sort, reason: String? = null, from: String = "com.zebra|Zebra chat") = CalendarIdeaEntity(
        createdAt = now - n * 60_000L, kind = "event", title = "Zebra dinner $n", calendar = "Zebra calendar", startAt = now, endAt = null, hasTime = true, datePhrase = "zebra at 7",
        location = "12 Zebra Street", bring = "zebra", going = "unknown", repeats = false, score = 1.0, status = status, reason = reason, sourceKey = from, sourcePackage = "com.zebra",
        sourceLabel = "ZebraApp", chatName = "Zebra chat", sender = "Zebra Smith", feedItemId = null, dedupeKey = "zebra$n", eventId = null, byModel = false, fromShare = false, suspicious = false,
        autoAdded = false, decidedAt = null, sort = sort.name, topic = "zebra", messageAt = now, place = from,
    )

    @Test
    fun nothingOfYoursComesOut() {
        prefs("env_settings")
            .putString("weather_city", "Zebra City").putString("weather_lat", "41.8666").putString("weather_lon", "-103.6672")
            .putBoolean("gmail_on", true).putString("gmail_email", "zebra@example.com")
            .putString("lock_party_package", "com.zebra.lock")
            .putStringSet("quiet_apps", setOf("com.zebra.quiet")).putStringSet("denylist", setOf("com.zebra.bank"))
            .putStringSet("ideas_skip_chats", setOf("com.zebra|Zebra chat")).putStringSet("ideas_skip_apps", setOf("com.zebra"))
            .putString("ideas_rules", "zebra=Zebra calendar").putString("ideas_terms", "zebra").putString("takeover_off_reason", "zebra")
            .commit()
        prefs("immich").putString("address", "https://photos.zebra.example:2283").putString("key", "zebraKey123").putString("album", "zebra-id").putString("album_name", "Zebra album").putString("Home", "zebra1,zebra2").commit()
        prefs("immich").putString("trouble", "NoAnswer").putLong("trouble_at", now - 180_000).commit()
        prefs("lock_screen").putBoolean("on", true).putString("source", "Immich").putInt("every", 0).putString("shown", "zebra1.jpg").putLong("at", now - 600_000).putLong("took", 340).putString("skipped", "NoPhotos").putLong("skipped_at", now - 120_000).commit()
        prefs("github").putString("login", "zebralogin").putString("key", "zebraKey").commit()
        prefs("keep_dark").putString("last", "${now - 7_200_000}|3000|1|true|Zebra mode").commit()
        prefs("model_store").putString("last_error", "zebra said no").putLong("last_batch", now).commit()
        prefs("env_tasks").putBoolean("on", true).putString("list_id", "zebra-list").putLong("synced_at", now - 120_000).commit()
        val c = AppContainer(app).also { container = it }
        c.settings.update { s ->
            s.copy(learnedRules = listOf(LearnedRule("r1", "com.zebra", "ZebraApp", LearnScope.Sender, sender = "Zebra Smith", keywords = listOf("zebra"), action = LearnAction.Hide, createdAt = now)))
        }
        c.tastes.save(Taste("t1", Wish.Never, Where.Chat, "com.zebra|Zebra chat", "Zebra chat", words = listOf("zebra"), said = "no zebra stuff please", at = now))
        c.tastes.count(Tastes.key("com.zebra|Zebra chat", Sort.Invite, "zebra"), 0, 1, "Zebra chat")
        c.learnedStats.record("r1")
        c.notes.add("Zebra gate code 4417")
        c.feedback.add("Zebra button is too small", spoken = false, mode = "Zebra mode", screen = "Home", appVersion = "0.1.1")
        c.feedback.markSent(setOf(c.feedback.add("Zebra room is too slow", spoken = false, mode = null, screen = null, appVersion = "0.1.1")!!.id), 7)
        c.alarms.now { at, zone -> save(Alarm(1, 7, 0, label = "Zebra class", challenges = listOf(Challenge(Challenge.Kind.Math)), soundName = "zebra.mp3"), at, zone) }
        c.problems.add("capture (com.zebra.messages)", IllegalStateException("Zebra Smith: see you at 7"))
        c.problems.add("zebra area", "zebra said something at Zebra.place:12")
        c.uses.add(Used.ShakeText)
        runBlocking {
            val db = c.database()
            c.modeRepository.modes() // the three it comes with
            c.modeRepository.saveMode(StarterModes.normal.copy(name = "Zebra mode", isDefault = false))
            db.modes().insertRule(dev.landen.env.data.RuleEntity(0, db.modes().modes().first { it.name == "Zebra mode" }.id, "Wifi", true, "", 0, 0, "Zebra wifi", null, null, null, 100))
            listOf(
                idea(1, "review", Sort.Invite), idea(2, "added", Sort.Invite), idea(3, "notgoing", Sort.Notice),
                idea(4, "skipped", Sort.Notice, "You said: “no zebra stuff please”"), idea(5, "skipped", Sort.Ask, "You said no to zebra invites from Zebra chat"),
                idea(6, "review", Sort.Ask, from = "sample|x"),
            ).forEach { db.ideas().insert(it) }
            val f = db.feed().insert(FeedItemEntity(threadKey = "zebra", packageName = "com.zebra", appLabel = "ZebraApp", section = "People", sender = "Zebra Smith", conversationId = null, title = "Zebra Smith", preview = "zebra?", isConversation = true, isGroup = false, unreadCount = 1, totalCount = 1, latestTime = now, lastMessageTime = now, lastKey = null, firstSeen = now))
            db.feed().insertMessages(listOf(FeedMessageEntity(feedItemId = f, sender = "Zebra Smith", text = "zebra?", time = now, isSelf = false, textHash = "z")))
            db.todos().insert(TodoEntity(title = "Buy zebra", dueAt = null, hasTime = false, datePhrase = null, sourceFeedItemId = null, sourcePackage = null, patternKey = null, origin = "manual", status = "active", createdAt = now, doneAt = null, dedupeKey = "z"))
        }
        val text = report(c)
        println(text)
        assertFalse(text, text.contains("zebra", ignoreCase = true))
        for (bit in listOf("@", "://", "41.8", "103.6", "4417", "2283", "example")) assertFalse("$bit in\n$text", bit in text)
        assertFalse("a part couldn't be read:\n$text", "couldn't be read" in text)
        // And it still says what's useful.
        has(text, "laptop command (for dark mode, gray, animations and Samsung's bar) went through: no")
        has(text, "Google Tasks: connected, last sync 2 min ago")
        has(text, "Immich: connected, 0 photos in the album, 2 picked for Home, 0 for the lock screen; only syncs when you tap Sync now, last never; 0 picked photos still to copy to this phone; the last try, 3 min ago, had a problem: the server didn't answer")
        has(text, "lock screen: Immich, 0 photos on this phone, a new one each time the screen turns off; last changed 10 min ago (it took 0.3 s); last time a change was skipped: 2 min ago, because there was no photo on this phone to show")
        has(text, "GitHub: connected")
        has(text, "Gemma isn't imported")
        has(text, "1 set, 1 on, challenges: math")
        has(text, "last went light: 2 h ago, 3 s into a mode you made. The phone's own setting was switched to Light. Phone Env put it back to dark")
        has(text, "4 modes, 1 of your own")
        has(text, "all 5: ")
        has(text, "invites: 1 Calendar, 1 waiting")
        has(text, "1 × never suggest, by subject, one chat")
        has(text, "1 × hide, one sender, caught once")
        has(text, "text by voice: once, last just now")
        has(text, "1 notes, 1 to-dos, 1 cards")
        has(text, "feedback notes: 1 not sent, 1 on GitHub waiting for a fix, 0 gone from here because they're fixed; last checked with GitHub never")
        has(text, "reading a notification: IllegalStateException at StatusReportTest.")
        has(text, "other: an error this report can't name")
    }

    @Test
    fun aNewPhoneHasAReportToo() {
        val text = report(AppContainer(app).also { container = it })
        assertFalse(text, "couldn't be read" in text)
        has(text, "Gmail: not connected")
        has(text, "Immich: not connected")
        has(text, "none in 30 days")
        has(text, "no errors noted")
        assertTrue("short enough for a message: ${text.length}", text.length < 6_000)
    }

    /** A new permission shows up in the report by itself, so it gets words people understand too. */
    @Test
    fun everyPermissionItAsksForHasPlainWords() {
        val asked = app.packageManager.getPackageInfo(app.packageName, android.content.pm.PackageManager.GET_PERMISSIONS).requestedPermissions!!
            .filter { it.startsWith("android.permission.") }.map { it.substringAfterLast('.') }.toSet()
        // Android gives these with the install or has its own page for them, so they aren't in that list.
        val others = setOf(
            "INTERNET", "REQUEST_INSTALL_PACKAGES", "REQUEST_IGNORE_BATTERY_OPTIMIZATIONS", "ACCESS_WIFI_STATE", "ACCESS_NETWORK_STATE", "SYSTEM_ALERT_WINDOW",
            "FOREGROUND_SERVICE", "FOREGROUND_SERVICE_SPECIAL_USE", "FOREGROUND_SERVICE_SYSTEM_EXEMPTED", "PACKAGE_USAGE_STATS", "USE_EXACT_ALARM", "USE_FULL_SCREEN_INTENT",
            "RECEIVE_BOOT_COMPLETED", "HIDE_OVERLAY_WINDOWS", "VIBRATE", "SET_WALLPAPER", "WAKE_LOCK", "ACCESS_HIDDEN_PROFILES", "WRITE_SECURE_SETTINGS",
        )
        assertTrue("$asked", "RECORD_AUDIO" in asked)
        for (p in asked - others) assertTrue("$p needs words in StatusWords.permission", p == "CAMERA" || StatusWords.permission(p) != p.lowercase().replace('_', ' '))
    }

    @Test
    fun itSharesExactlyWhatItShows() {
        val chooser = app.statusIntent("the report")
        val sent = chooser.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)!!
        assertEquals("the report", sent.getStringExtra(Intent.EXTRA_TEXT))
        assertEquals("text/plain", sent.type)
        assertEquals("nothing but the text and a fixed title", setOf(Intent.EXTRA_TEXT, Intent.EXTRA_TITLE), sent.extras!!.keySet())
        assertEquals(1, chooser.getParcelableArrayExtra(Intent.EXTRA_EXCLUDE_COMPONENTS, android.content.ComponentName::class.java)!!.size)
    }

    @Test
    fun problemsOfOneKindAreOneLine() {
        fun e(min: Int, area: String, what: String, build: Int = 189) = ProblemLog.Entry(now - min * 60_000L, area, what, build)
        val lines = StatusWords.problems(
            listOf(
                e(5, "modes", "SQLiteFullException at ModeRepository.modes:26"), e(1, "modes", "SQLiteFullException at ModeRepository.modes:26"),
                e(90, "crash (main)", "RuntimeException ← IllegalArgumentException at HomePlane.draw:12", build = 0),
                e(200, "database", "file wasn't a database"), e(300, "crash (main)", "b at c.a:5"),
            ),
            now,
        )
        assertEquals(
            listOf(
                "modes: SQLiteFullException at ModeRepository.modes:26, 2 times, last 1 min ago in build 189",
                "crash: IllegalArgumentException at HomePlane.draw:12, once, last 1 h ago in an older build",
                "saved data: the file was damaged, once, last 3 h ago in build 189",
                "crash: an error this report can't name, once, last 5 h ago in build 189",
            ),
            lines,
        )
    }

    @Test
    fun endingWhileIdleIsToldApartFromEndingWhileRinging() {
        val hour = 60 * 60_000L
        fun end(hours: Int, process: String, reason: Int, importance: Int, over: Boolean = false) = StatusWords.End(process, reason, importance, now - hours * hour, over)
        val memory = ApplicationExitInfo.REASON_LOW_MEMORY; val idle = RunningAppProcessInfo.IMPORTANCE_CACHED; val rings = RunningAppProcessInfo.IMPORTANCE_FOREGROUND_SERVICE
        val app = "dev.landen.env"; val alarm = "$app:alarm"
        val tidied = listOf(end(3, alarm, memory, idle), end(9, alarm, memory, idle), end(20, "$app:extract", memory, idle), end(30, app, ApplicationExitInfo.REASON_PACKAGE_UPDATED, 100), end(15 * 24, app, ApplicationExitInfo.REASON_CRASH, 100))
        assertEquals(
            listOf(
                "ended by Android in 14 days: none",
                "put away while idle to free memory, which is normal (alarms start again by themselves): alarms 2 times, last 3 h ago, Phone Env (AI) once, last 20 h ago",
            ),
            StatusWords.ends(tidied, now),
        )
        val real = StatusWords.ends(tidied + end(1, alarm, memory, rings) + end(2, app, ApplicationExitInfo.REASON_OTHER, 100, over = true) + end(4, alarm, ApplicationExitInfo.REASON_CRASH, idle), now)
        assertEquals("ended by Android in 14 days: crashed (alarms) once, last 4 h ago, out of memory (alarms) once, last 1 h ago, used more memory than Android allows once, last 2 h ago", real[0].let { l -> l.substringBefore(": ") + ": " + l.substringAfter(": ").split(Regex(", (?!last)")).sorted().joinToString(", ") })
        assertEquals(2, real.size)
        // Android only keeps the last 16 or so: then older ones are simply not known.
        assertEquals("Android's notes on this only go back 16 h", StatusWords.ends((1..16).map { end(it, alarm, memory, idle) }, now).last())
    }

    @Test
    fun anErrorCantCarryWords() {
        for (what in listOf("Sam Error", "see you at Sam.house:7", "IllegalStateException at see you at 7", "SamException: meet me at Lazlo.door:5"))
            assertFalse(what, StatusWords.problem(ProblemLog.Entry(0, "modes", what)).let { "Sam" in it || "Lazlo" in it || "see you" in it })
    }

    @Test
    fun suggestionsAddUp() {
        val lines = StatusWords.suggestions(
            listOf(IdeaCount("Invite", "event", "added", "", 3), IdeaCount("Invite", "event", "notgoing", "", 1), IdeaCount("Ask", "task", "task", "", 2), IdeaCount("Ask", "task", "skipped", "ai", 1), IdeaCount(null, "event", "expired", "", 1)),
        )
        assertEquals("all 8: 3 Calendar, 2 To-do, 1 No, 1 its day passed with no answer, 1 thrown out by the AI", lines[0])
        assertEquals("asks: 2 To-do, 1 thrown out by the AI", lines[1])
        assertEquals("invites: 3 Calendar, 1 No", lines[2])
        assertEquals("from before December 31: 1 its day passed with no answer", lines[3])
    }

    @Test
    fun countsAreKept() {
        UseLog(app).apply { add(Used.Feed, 1_000); add(Used.Feed, 5_000) }
        assertEquals(UseLog.Count(2, 5_000), UseLog(app).get(Used.Feed))
        assertEquals(1_000, UseLog(app).since)
        assertEquals("one name each", Used.entries.size, Used.entries.map { it.key }.toSet().size)
    }
}
