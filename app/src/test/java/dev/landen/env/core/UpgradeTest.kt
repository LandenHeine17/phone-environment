package dev.landen.env.core

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import dev.landen.env.data.EnvDatabase
import dev.landen.env.looks.Backdrop
import dev.landen.env.looks.ModeLook
import dev.landen.env.looks.ModeLooksStore
import dev.landen.env.modes.HomeCard
import dev.landen.env.modes.Mode
import dev.landen.env.modes.ModeRepository
import dev.landen.env.modes.Rule
import dev.landen.env.modes.RuleType
import dev.landen.env.modes.StartupSteps
import dev.landen.env.modes.toEntity
import dev.landen.env.notifications.model.Denylist
import dev.landen.env.notifications.model.Section
import dev.landen.env.rooms.NotesStore
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Updating from v0.1.56. The files are written the way that version wrote them (keys and values
 * typed out here, not through today's code), then read by today's code.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class UpgradeTest {
    private val app = ApplicationProvider.getApplicationContext<Application>()
    private fun prefs(name: String) = app.getSharedPreferences(name, Context.MODE_PRIVATE)
    private var open: EnvDatabase? = null

    @After
    fun tearDown() {
        open?.close()
        app.deleteDatabase(EnvDatabase.NAME)
    }

    @Test
    fun everySettingIsKept() {
        prefs("env_settings").edit()
            .putBoolean("hide_previews", true)
            .putBoolean("takeover_enabled", true)
            .putStringSet("takeover_apps", setOf("com.a"))
            .putStringSet("quiet_apps", setOf("com.quiet"))
            .putBoolean("hide_promos", false)
            .putStringSet("denylist", Denylist.DEFAULT + "com.bank")
            .putStringSet("calendar_ids", setOf("3", "9"))
            .putString("weather_city", "Lincoln")
            .putString("weather_lat", "40.8")
            .putString("weather_lon", "-96.7")
            .putBoolean("use_celsius", true)
            .putBoolean("haptics", false)
            .putBoolean("feed_handle", true)
            .putBoolean("feed_handle_top", true)
            .putFloat("feed_handle_x", 0.7f)
            .putBoolean("gmail_on", true)
            .putBoolean("shade_sync", false)
            .putStringSet("ideas_skip_apps", setOf("com.skip"))
            .putBoolean("ideas_auto_add", true)
            .putBoolean("model_on", false)
            .putInt("voice_twist_sensitivity", 0)
            .putBoolean("voice_shake", true)
            .putInt("voice_shake_sensitivity", 2)
            .commit()
        val s = SettingsStore(app).current
        assertTrue(s.hidePreviews)
        assertTrue(s.takeoverEnabled)
        assertEquals(setOf("com.a"), s.takeoverApps)
        assertEquals(setOf("com.quiet"), s.quietApps)
        assertFalse(s.hidePromos)
        assertTrue("com.bank" in s.denylist)
        assertEquals(setOf(3L, 9L), s.calendarIds)
        assertEquals("Lincoln", s.weatherCity)
        assertEquals(40.8, s.weatherLat!!, 0.0001)
        assertTrue(s.useCelsius)
        assertFalse(s.haptics)
        assertTrue(s.feedHandle)
        assertEquals(0.7f, s.feedHandleX)
        assertTrue(s.gmailOn)
        assertFalse(s.shadeSync)
        assertEquals(setOf("com.skip"), s.ideasSkipApps)
        assertTrue(s.ideasAutoAdd)
        assertFalse(s.modelOn)
        assertEquals(0, s.voiceTwistSensitivity)
        assertEquals(2, s.voiceShakeSensitivity)
    }

    /** What the Feed learned, as v0.1.82 wrote it. */
    @Test
    fun everythingTheFeedLearnedIsKept() {
        val lines = listOf(
            "v1\tr1\tcom.snapchat.android\tSnapchat\tSender\tUpdating messages...\t\tHide\t11",
            "v1\tr2\tcom.snapchat.android\tSnapchat\tKind\tAlex\tupdated location\tQuiet\t12",
            "v1\tr3\tcom.duolingo\tDuolingo\tApp\t\t\tImportant\t13",
        )
        prefs("env_settings").edit().putString("learned_rules", lines.joinToString("\n")).putBoolean("takeover_enabled", true).commit()
        val store = SettingsStore(app)
        val rules = store.current.learnedRules
        assertEquals(listOf("r1", "r2", "r3"), rules.map { it.id })
        assertEquals("Updating messages...", rules[0].sender)
        assertEquals(listOf("updated", "location"), rules[1].keywords)
        // Any other setting saved afterwards writes them back exactly as they were.
        store.update { it.copy(haptics = false) }
        assertEquals(lines, prefs("env_settings").getString("learned_rules", "")!!.lines())
        assertTrue(store.current.takeoverEnabled)
        assertEquals("only the two that just say they're on", setOf("com.tailscale.ipn", "com.wispr.flowapp"), store.current.panelHidden)
        // Switching both off stays off.
        store.update { it.copy(panelHidden = emptySet()) }
        assertEquals(emptySet<String>(), SettingsStore(app).current.panelHidden)
    }

    @Test
    fun looksAndNotesAreKept() {
        prefs("mode_looks").edit().putString("look_2", "Gradient|0.45|false|true|60").putString("look_5", "Tinted|0.30|false|false").commit()
        prefs("env_notes").edit().putString("notes", "milk\neggs").commit()
        val looks = ModeLooksStore(app).looks.value
        assertEquals(ModeLook(Backdrop.Gradient, 0.45f, grayscale = false, quietStatusBar = true, albumEvery = 60), looks[2])
        assertEquals("one saved before albums existed", ModeLook(Backdrop.Tinted, 0.3f), looks[5])
        assertEquals("milk\neggs", NotesStore(app).notes.value.single().text)
    }

    // --- Modes: one background, three modes, a gray Wind-down ---

    private val steps get() = StartupSteps(prefs("env_one_time"), ModeLooksStore(app))
    private fun db() = open ?: EnvDatabase.build(app).also { open = it }
    private fun allSections() = Section.entries.toSet()

    /** The modes and rules v0.1.56 (and the update after it) made, with their ids. */
    private suspend fun oldModes(mine: Mode? = null): Map<String, Long> {
        val dao = db().modes()
        val people = setOf(Section.People, Section.Clubs, Section.School)
        val old = listOfNotNull(
            Mode(0, "Free", 0xFF8AB4F8, 0, listOf("com.pin/.Main#0"), emptySet(), allSections(), HomeCard.DEFAULT_ORDER, true, 0),
            Mode(0, "Class", 0xFF81C995, 40, null, emptySet(), allSections(), listOf(HomeCard.Now), false, 1),
            Mode(0, "Build", 0xFFFDD663, 30, null, emptySet(), people, listOf(HomeCard.Now), false, 2),
            Mode(0, "Work", 0xFFF28B82, 30, null, emptySet(), people, listOf(HomeCard.Now), false, 3),
            Mode(0, "Wind-down", 0xFFC58AF9, 20, listOf("com.book/.Main#0"), emptySet(), setOf(Section.People), listOf(HomeCard.Todo), false, 4),
            mine,
        )
        val ids = old.associate { it.name to dao.insertMode(it.toEntity()) }
        dao.insertRule(Rule(0, ids.getValue("Class"), RuleType.Calendar, text = "CSCE, lecture").toEntity())
        dao.insertRule(Rule(0, ids.getValue("Wind-down"), RuleType.Time, startMinute = 22 * 60, endMinute = 6 * 60).toEntity())
        mine?.let { dao.insertRule(Rule(0, ids.getValue(it.name), RuleType.Wifi, text = "Gym").toEntity()) }
        return ids
    }

    @Test
    fun notesComesBackOnTheMapOnce() = runBlocking {
        oldModes()
        var shown = 0
        repeat(2) { StartupSteps(prefs("env_one_time"), ModeLooksStore(app), showNotes = { shown++ }).run(db()) }
        assertEquals(1, shown)
    }

    @Test
    fun onlyNormalMorningAndWindDownAreLeft() = runBlocking {
        val ids = oldModes()
        steps.run(db())
        val repo = ModeRepository({ db() })
        val modes = repo.modes()
        assertEquals(setOf("Normal", "Morning", "Wind-down"), modes.map { it.name }.toSet())
        val normal = modes.first { it.name == "Normal" }
        assertTrue(normal.isDefault)
        assertEquals("Free with a new name, pins and all", ids["Free"], normal.id)
        assertEquals(listOf("com.pin/.Main#0"), normal.pinnedApps)
        val wind = modes.first { it.name == "Wind-down" }
        assertEquals(ids["Wind-down"], wind.id)
        assertEquals(listOf("com.book/.Main#0"), wind.pinnedApps)
        val morning = modes.first { it.name == "Morning" }
        assertEquals(listOf(HomeCard.Weather, HomeCard.Today, HomeCard.Todo, HomeCard.Music), morning.cards)
        assertEquals("everything comes through", allSections(), morning.breakthrough)
        val rules = repo.rules()
        assertEquals("the old rules went with their modes, Wind-down kept its own times", setOf(wind.id to 22 * 60, morning.id to 6 * 60), rules.map { it.modeId to it.startMinute }.toSet())
        assertEquals(10 * 60, rules.first { it.modeId == morning.id }.endMinute)
    }

    @Test
    fun aModeYouMadeStaysAndRunningItTwiceChangesNothing() = runBlocking {
        val gym = Mode(0, "Climbing", 0xFF78D9EC, 35, listOf("com.climb/.Main#0"), emptySet(), allSections(), listOf(HomeCard.Music), false, 5)
        val ids = oldModes(gym)
        steps.run(db())
        val once = db().modes().modes() to db().modes().rules()
        assertTrue(once.first.any { it.id == ids["Climbing"] && it.name == "Climbing" })
        assertTrue(once.second.any { it.modeId == ids["Climbing"] })
        steps.run(db())
        assertEquals(once, db().modes().modes() to db().modes().rules())
        // Even if Android lost the note that it had been done.
        prefs("env_one_time").edit().clear().commit()
        steps.run(db())
        assertEquals(once, db().modes().modes() to db().modes().rules())
        // A mode called Class that you make later is yours.
        db().modes().insertMode(gym.copy(name = "Class").toEntity())
        steps.run(db())
        assertTrue(db().modes().modes().any { it.name == "Class" })
    }

    @Test
    fun windDownGoesGrayOnceWhateverElseItLooksLike() = runBlocking {
        val ids = oldModes()
        val wind = ids.getValue("Wind-down")
        prefs("mode_looks").edit().putString("look_$wind", "Gradient|0.60|false|true|15").commit()
        steps.run(db())
        assertEquals(ModeLook(Backdrop.Gradient, 0.6f, grayscale = true, quietStatusBar = true), ModeLooksStore(app).get(wind))
        assertEquals("only Wind-down", listOf(wind), ModeLooksStore(app).looks.value.filterValues { it.grayscale }.keys.toList())
        // Switched off by hand: the next start leaves it off.
        ModeLooksStore(app).apply { set(wind, get(wind).copy(grayscale = false)) }
        steps.run(db())
        assertFalse(ModeLooksStore(app).get(wind).grayscale)
    }

    @Test
    fun theBackgroundYouHadBecomesEveryModes() = runBlocking {
        val ids = oldModes()
        val build = ids.getValue("Build")
        prefs("mode_looks").edit()
            .putString("look_${ids["Free"]}", "Tinted|0.30|false|false|15")
            .putString("look_$build", "Album|0.25|false|false|5")
            .putString("album_$build", "content://photos/tree/Trips")
            .commit()
        steps.run(db())
        val looks = ModeLooksStore(app)
        assertEquals("the album was on a mode that's gone now", ModeLook(Backdrop.Album, 0.25f, albumEvery = 5), looks.background)
        assertEquals("content://photos/tree/Trips", looks.albumFolder(ModeLooksStore.BACKGROUND).toString())
    }

    @Test
    fun aPhotoOnTheMainModeWinsAndItsFileComesAlong() = runBlocking {
        val ids = oldModes()
        val free = ids.getValue("Free")
        prefs("mode_looks").edit().putString("look_$free", "Photo|0.40|false|false|15").putString("look_${ids["Class"]}", "Gradient|0.10|false|false|15").commit()
        ModeLooksStore(app).photoFile(free).apply { parentFile!!.mkdirs(); writeText("beach") }
        steps.run(db())
        val looks = ModeLooksStore(app)
        assertEquals(ModeLook(Backdrop.Photo, 0.4f), looks.background)
        assertEquals("beach", looks.photoFile(ModeLooksStore.BACKGROUND).readText())
    }

    @Test
    fun morningShowsMusicUnlessYouChangedItsCards() = runBlocking {
        // v0.1.82: the three modes are there and Morning has no music.
        prefs("env_one_time").edit().putBoolean("winddown_gray", true).putBoolean("one_background", true).putBoolean("three_modes", true).commit()
        val asItCame = listOf(HomeCard.Weather, HomeCard.Today, HomeCard.Todo)
        val dao = db().modes()
        val id = dao.insertMode(Mode(0, "Morning", 0xFFFCAD70, 20, null, emptySet(), allSections(), asItCame, false, 1).toEntity())
        val gym = dao.insertMode(Mode(0, "Climbing", 0xFF78D9EC, 35, null, emptySet(), allSections(), asItCame, false, 5).toEntity())
        steps.run(db())
        val repo = ModeRepository({ db() })
        assertEquals(asItCame + HomeCard.Music, repo.modes().first { it.id == id }.cards)
        assertEquals("your own mode is yours", asItCame, repo.modes().first { it.id == gym }.cards)
        // Taken away again: it stays away.
        dao.updateMode(repo.modes().first { it.id == id }.copy(cards = listOf(HomeCard.Today)).toEntity())
        steps.run(db())
        assertEquals(listOf(HomeCard.Today), repo.modes().first { it.id == id }.cards)
    }

    @Test
    fun aFreshInstallStartsWithTheThree() = runBlocking {
        val looks = ModeLooksStore(app)
        val repo = ModeRepository({ db() }, onReady = StartupSteps(prefs("env_one_time"), looks)::run)
        assertEquals(listOf("Morning", "Normal", "Wind-down"), repo.modes().map { it.name }.sorted())
        assertEquals(2, repo.rules().size)
        assertTrue(looks.get(repo.modes().first { it.name == "Wind-down" }.id).grayscale)
    }
}
