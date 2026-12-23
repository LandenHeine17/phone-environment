package dev.landen.env.extras

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.provider.Settings
import android.util.Log
import androidx.core.content.edit
import dev.landen.env.looks.ModeLook
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * The three things a mode or you can change about the whole phone: a gray screen, a quieter status
 * bar and faster animations. Android only lets an app change them after one command from a computer
 * ([command]). Updates keep that permission; only uninstalling loses it.
 *
 * Every change remembers the value it replaced and puts it back when the mode ends, when you switch
 * it off and in safe mode. It only ever undoes what it set itself. Without the permission every call
 * here does nothing, so Home never depends on any of this.
 */
class SystemLook(context: Context) {
    private val app = context.applicationContext
    // The name is from when Shizuku did this. It stays, so settings changed by an older build are still put back.
    private val prefs = app.getSharedPreferences("shizuku_extras", Context.MODE_PRIVATE)

    private val _allowed = MutableStateFlow(hasPermission())
    /** True once the command has been run for this app. */
    val allowed: StateFlow<Boolean> = _allowed.asStateFlow()

    private val _fastAnimations = MutableStateFlow(prefs.getBoolean(FAST, false))
    val fastAnimations: StateFlow<Boolean> = _fastAnimations.asStateFlow()

    /** The one command, for this very app (the .dev build has its own name). */
    val command: String = "adb shell pm grant ${app.packageName} ${Manifest.permission.WRITE_SECURE_SETTINGS}"

    /** Looks again, after you ran the command. */
    fun refresh() {
        _allowed.value = hasPermission()
    }

    private fun hasPermission(): Boolean =
        app.checkSelfPermission(Manifest.permission.WRITE_SECURE_SETTINGS) == PackageManager.PERMISSION_GRANTED

    fun setFastAnimations(on: Boolean) {
        prefs.edit { putBoolean(FAST, on) }
        _fastAnimations.value = on
    }

    /** Puts the phone the way this look wants it. Safe mode, or a look that asks for nothing, puts everything back. */
    @Synchronized
    fun apply(look: ModeLook?, safeMode: Boolean) {
        if (!hasPermission()) return
        // Color correction set to "no color": the mode is chosen before it's switched on, and back in the other order.
        if (!safeMode && look?.grayscale == true) {
            change(SECURE, "accessibility_display_daltonizer", "0")
            change(SECURE, "accessibility_display_daltonizer_enabled", "1")
        } else {
            putBack(SECURE, "accessibility_display_daltonizer_enabled")
            putBack(SECURE, "accessibility_display_daltonizer")
        }
        if (!safeMode && look?.quietStatusBar == true) change(SECURE, "icon_blacklist", QUIET_ICONS) else putBack(SECURE, "icon_blacklist")
        val fast = !safeMode && _fastAnimations.value
        ANIMATIONS.forEach { if (fast) change(GLOBAL, it, "0.5") else putBack(GLOBAL, it) }
    }

    /** Remembers what was there (once), then writes [value]. */
    private fun change(table: String, name: String, value: String) = safely(name) {
        val key = "$ORIGINAL$table:$name"
        // Saved to disk before the change, so a crash in between can't lose the old value.
        if (!prefs.contains(key)) prefs.edit(commit = true) { putString(key, read(table, name) ?: UNSET) }
        if (read(table, name) != value) write(table, name, value)
    }

    /** If this app changed the setting, the remembered value goes back. */
    private fun putBack(table: String, name: String) = safely(name) {
        val key = "$ORIGINAL$table:$name"
        val original = prefs.getString(key, null) ?: return@safely
        write(table, name, original.takeUnless { it == UNSET || it == OLD_UNSET })
        prefs.edit { remove(key) }
    }

    private fun safely(name: String, block: () -> Unit) {
        runCatching(block).onFailure { Log.w(TAG, "couldn't change $name: ${it.javaClass.simpleName}") }
    }

    private fun read(table: String, name: String): String? =
        if (table == GLOBAL) Settings.Global.getString(app.contentResolver, name) else Settings.Secure.getString(app.contentResolver, name)

    private fun write(table: String, name: String, value: String?) {
        if (table == GLOBAL) Settings.Global.putString(app.contentResolver, name, value) else Settings.Secure.putString(app.contentResolver, name, value)
    }

    private companion object {
        const val TAG = "EnvSystemLook"
        const val FAST = "fast_animations"
        const val ORIGINAL = "orig:"
        const val UNSET = "(unset)"
        /** How builds up to 0.1.56 wrote it. */
        const val OLD_UNSET = "\u0000"
        const val SECURE = "secure"
        const val GLOBAL = "global"
        val ANIMATIONS = listOf("animator_duration_scale", "transition_animation_scale", "window_animation_scale")
        /** Status bar icons hidden in a "quiet" mode. Clock and battery stay. */
        const val QUIET_ICONS =
            "rotate,headset,alarm_clock,volume,zen,bluetooth,nfc,location,cast,hotspot,managed_profile,vpn,data_saver,mobile,wifi,airplane,ethernet,speakerphone,mute"
    }
}
