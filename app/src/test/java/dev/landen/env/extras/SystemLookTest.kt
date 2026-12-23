package dev.landen.env.extras

import android.Manifest
import android.app.Application
import android.content.Context
import android.provider.Settings
import androidx.test.core.app.ApplicationProvider
import dev.landen.env.looks.ModeLook
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** Gray, quiet icons and fast animations: only with the laptop command, and always put back. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class SystemLookTest {
    private val app = ApplicationProvider.getApplicationContext<Application>()
    private val gray = ModeLook(grayscale = true)

    private fun allow() = shadowOf(app).grantPermissions(Manifest.permission.WRITE_SECURE_SETTINGS)
    private fun secure(name: String) = Settings.Secure.getString(app.contentResolver, name)
    private fun global(name: String) = Settings.Global.getString(app.contentResolver, name)
    private val on get() = secure("accessibility_display_daltonizer_enabled")

    @Test
    fun withoutTheCommandNothingChangesAndItSaysSo() {
        val look = SystemLook(app)
        assertFalse(look.allowed.value)
        look.apply(gray, safeMode = false)
        assertNull(on)
    }

    @Test
    fun runningTheCommandIsNoticedWithoutARestart() {
        val look = SystemLook(app)
        allow()
        look.refresh()
        assertTrue(look.allowed.value)
        assertEquals("adb shell pm grant ${app.packageName} android.permission.WRITE_SECURE_SETTINGS", look.command)
    }

    @Test
    fun grayGoesOnWithTheModeAndOffWhenItEnds() {
        allow()
        val look = SystemLook(app)
        look.apply(gray, safeMode = false)
        assertEquals("1", on)
        assertEquals("0", secure("accessibility_display_daltonizer"))
        look.apply(ModeLook(), safeMode = false)
        assertNull("it wasn't set before, so it isn't now", on)
        assertNull(secure("accessibility_display_daltonizer"))
    }

    @Test
    fun yourOwnColorCorrectionComesBack() {
        allow()
        Settings.Secure.putString(app.contentResolver, "accessibility_display_daltonizer_enabled", "1")
        Settings.Secure.putString(app.contentResolver, "accessibility_display_daltonizer", "12")
        val look = SystemLook(app)
        look.apply(gray, safeMode = false)
        look.apply(gray, safeMode = false) // asking twice must not forget what was there first
        look.apply(null, safeMode = false)
        assertEquals("1", on)
        assertEquals("12", secure("accessibility_display_daltonizer"))
    }

    @Test
    fun safeModePutsEverythingBack() {
        allow()
        Settings.Global.putString(app.contentResolver, "window_animation_scale", "1.0")
        val look = SystemLook(app)
        look.setFastAnimations(true)
        look.apply(gray.copy(quietStatusBar = true), safeMode = false)
        assertEquals("0.5", global("window_animation_scale"))
        assertTrue(secure("icon_blacklist")!!.contains("wifi"))
        look.apply(gray.copy(quietStatusBar = true), safeMode = true)
        assertNull(on)
        assertNull(secure("icon_blacklist"))
        assertEquals("1.0", global("window_animation_scale"))
        assertNull(global("transition_animation_scale"))
    }

    @Test
    fun aRestartWhileGrayStillPutsItBack() {
        allow()
        SystemLook(app).apply(gray, safeMode = false)
        SystemLook(app).apply(ModeLook(), safeMode = false)
        assertNull(on)
    }

    @Test
    fun settingsChangedByTheOldShizukuBuildAreStillPutBack() {
        allow()
        Settings.Secure.putString(app.contentResolver, "accessibility_display_daltonizer_enabled", "1")
        Settings.Global.putString(app.contentResolver, "window_animation_scale", "0.5")
        app.getSharedPreferences("shizuku_extras", Context.MODE_PRIVATE).edit()
            .putString("orig:secure:accessibility_display_daltonizer_enabled", "\u0000")
            .putString("orig:global:window_animation_scale", "1.0")
            .commit()
        SystemLook(app).apply(ModeLook(), safeMode = false)
        assertNull(on)
        assertEquals("1.0", global("window_animation_scale"))
    }
}
