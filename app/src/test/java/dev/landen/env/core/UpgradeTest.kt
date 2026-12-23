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

    @Test
    fun looksAndNotesAreKept() {
        prefs("mode_looks").edit().putString("look_2", "Gradient|0.45|false|true|60").putString("look_5", "Tinted|0.30|false|false").commit()
        prefs("env_notes").edit().putString("notes", "milk\neggs").commit()
        val looks = ModeLooksStore(app).looks.value
        assertEquals(ModeLook(Backdrop.Gradient, 0.45f, grayscale = false, quietStatusBar = true, albumEvery = 60), looks[2])
        assertEquals("one saved before albums existed", ModeLook(Backdrop.Tinted, 0.3f), looks[5])
        assertEquals("milk\neggs", NotesStore(app).text.value)
    }

    private fun repository(looks: ModeLooksStore): ModeRepository {
        val db = open ?: EnvDatabase.build(app).also { open = it }
        val oneTime = prefs("env_one_time")
        // The same one-time step as in AppContainer.
        return ModeRepository({ db }, onReady = { modes ->
            if (!oneTime.getBoolean("winddown_gray", false)) {
                looks.grayWindDown(modes)
                oneTime.edit().putBoolean("winddown_gray", true).commit()
            }
        })
    }

    @Test
    fun windDownGoesGrayOnceAndNothingElseInItChanges() = runBlocking {
        // Modes as they are on the phone: Wind-down has its own pins, time and look.
        val before = repository(ModeLooksStore(app))
        val db = open!!
        prefs("env_one_time").edit().putBoolean("winddown_gray", true).commit()
        before.ensureSeeded()
        val seeded = before.modes().first { it.name == "Wind-down" }
        val mine = seeded.copy(pinnedApps = listOf("com.book/.Main#0"), accent = 0xFFFCAD70, breakthrough = setOf(Section.People), cards = listOf(HomeCard.Todo))
        before.saveMode(mine)
        prefs("mode_looks").edit().clear().putString("look_${mine.id}", "Gradient|0.60|false|true|15").commit()
        prefs("env_one_time").edit().clear().commit()
        val rules = db.modes().rules()

        // The update starts for the first time.
        val looks = ModeLooksStore(app)
        repository(looks).ensureSeeded()
        assertEquals(ModeLook(Backdrop.Gradient, 0.6f, grayscale = true, quietStatusBar = true), looks.get(mine.id))
        assertEquals("only Wind-down", listOf(mine.id), looks.looks.value.filterValues { it.grayscale }.keys.toList())
        assertEquals(mine, repository(looks).modes().first { it.id == mine.id })
        assertEquals("when it turns on is the same", rules, db.modes().rules())

        // Switched off by hand: the next start leaves it off.
        looks.set(mine.id, looks.get(mine.id).copy(grayscale = false))
        repository(looks).ensureSeeded()
        assertFalse(ModeLooksStore(app).get(mine.id).grayscale)
    }

    @Test
    fun aFreshInstallGetsAGrayWindDownToo() = runBlocking {
        val looks = ModeLooksStore(app)
        val repo = repository(looks)
        repo.ensureSeeded()
        val wind = repo.modes().first { it.name == "Wind-down" }
        assertTrue(looks.get(wind.id).grayscale)
    }
}
