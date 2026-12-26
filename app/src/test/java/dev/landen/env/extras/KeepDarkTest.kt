package dev.landen.env.extras

import android.app.Application
import android.app.UiModeManager
import android.content.res.Configuration
import android.provider.Settings
import androidx.test.core.app.ApplicationProvider
import dev.landen.env.settings.wentLightText
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.ZoneId

/** Dark again after anything turns the phone light: only with the laptop command, and never in a loop. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class KeepDarkTest {
    private val app = ApplicationProvider.getApplicationContext<Application>()
    private var allowed = true
    private var time = 1_800_000_000_000L
    private var setting: Int
        get() = Settings.Secure.getInt(app.contentResolver, "ui_night_mode", -1)
        set(v) { Settings.Secure.putInt(app.contentResolver, "ui_night_mode", v) }

    private fun TestScope.keepDark() = KeepDark(app, this, { allowed }, { "Morning" }, { time })

    /** What the phone tells apps when it changes. */
    private fun phone(dark: Boolean) {
        val c = app.resources.configuration
        c.uiMode = (c.uiMode and Configuration.UI_MODE_NIGHT_MASK.inv()) or if (dark) Configuration.UI_MODE_NIGHT_YES else Configuration.UI_MODE_NIGHT_NO
    }

    @Before
    fun itStartsDark() { phone(dark = true); setting = UiModeManager.MODE_NIGHT_YES }

    private fun goesLight(k: KeepDark, to: Int = UiModeManager.MODE_NIGHT_NO) { setting = to; phone(dark = false); k.changed(false) }
    private fun goesDark(k: KeepDark) { phone(dark = true); k.changed(true) }

    @Test
    fun lightGoesBackToDark() = runTest {
        val k = keepDark()
        k.modeChanged()
        time += 2_000
        goesLight(k)
        advanceUntilIdle()
        assertEquals(UiModeManager.MODE_NIGHT_YES, setting)
        assertEquals("car mode is over again", Configuration.UI_MODE_TYPE_NORMAL, app.getSystemService(UiModeManager::class.java).currentModeType)
        val seen = k.last.value!!
        assertEquals("Morning", seen.mode)
        assertEquals(2_000, seen.sinceMode)
        assertEquals("what it said before this app changed it", UiModeManager.MODE_NIGHT_NO, seen.setting)
        assertEquals("nothing here really turns the screen dark, and it says so", false, seen.fixed)
        assertEquals("it's still there after a restart", seen, keepDark().last.value)
    }

    @Test
    fun aDarkPhoneIsLeftAlone() = runTest {
        setting = UiModeManager.MODE_NIGHT_CUSTOM
        val k = keepDark()
        k.modeChanged()
        advanceUntilIdle()
        assertEquals(UiModeManager.MODE_NIGHT_CUSTOM, setting)
        assertNull(k.last.value)
    }

    @Test
    fun withoutTheCommandItOnlyTakesANote() = runTest {
        allowed = false
        val k = keepDark()
        goesLight(k)
        advanceUntilIdle()
        assertEquals(UiModeManager.MODE_NIGHT_NO, setting)
        assertNull("nothing was tried", k.last.value!!.fixed)
        allowed = true
        k.modeChanged()
        advanceUntilIdle()
        assertEquals("the command was run, so now it can", UiModeManager.MODE_NIGHT_YES, setting)
    }

    @Test
    fun switchedOffMeansOff() = runTest {
        val k = keepDark()
        k.set(false)
        goesLight(k)
        advanceUntilIdle()
        assertEquals(UiModeManager.MODE_NIGHT_NO, setting)
        assertFalse("and it stays off", keepDark().on.value)
    }

    @Test
    fun yourScheduleComesBackWhenYouSwitchItOff() = runTest {
        val k = keepDark()
        goesLight(k, UiModeManager.MODE_NIGHT_CUSTOM)
        advanceUntilIdle()
        assertEquals(UiModeManager.MODE_NIGHT_YES, setting)
        k.set(false)
        advanceUntilIdle()
        assertEquals(UiModeManager.MODE_NIGHT_CUSTOM, setting)
    }

    @Test
    fun switchingOffNeverMakesThePhoneLight() = runTest {
        val k = keepDark()
        goesLight(k)
        advanceUntilIdle()
        k.set(false)
        advanceUntilIdle()
        assertEquals(UiModeManager.MODE_NIGHT_YES, setting)
    }

    @Test
    fun itGivesUpAfterThreeTriesUntilTheNextMode() = runTest {
        val k = keepDark()
        repeat(3) {
            goesLight(k)
            advanceUntilIdle()
            assertEquals(UiModeManager.MODE_NIGHT_YES, setting)
            goesDark(k)
            time += 5_000
        }
        goesLight(k)
        advanceUntilIdle()
        assertEquals("something insists on light", UiModeManager.MODE_NIGHT_NO, setting)
        k.modeChanged()
        advanceUntilIdle()
        assertEquals(UiModeManager.MODE_NIGHT_YES, setting)
    }

    @Test
    fun threeTimesOnDifferentDaysIsNotALoop() {
        val tries = KeepDark.Tries()
        repeat(10) { assertTrue(tries.another(time + it * 3_600_000L)) }
        assertTrue("the clock was set back", tries.another(time - 86_400_000L))
    }

    @Test
    fun itSaysWhatHappened() {
        val zone = ZoneId.of("America/Chicago")
        val l = WentLight(1_798_262_160_000L, "Morning", 2_300, UiModeManager.MODE_NIGHT_NO, fixed = true)
        assertEquals(
            "Last went light Dec 25, 11:16 PM, 2 seconds after Morning came on. The phone's own setting was switched to Light. Phone Env put it back to dark.",
            wentLightText(l, zone),
        )
        assertTrue(wentLightText(l.copy(sinceMode = 900_000), zone).contains(", with Morning on."))
        assertEquals(l, WentLight.decode(l.encode()))
        assertNull(WentLight.decode("junk"))
    }
}
