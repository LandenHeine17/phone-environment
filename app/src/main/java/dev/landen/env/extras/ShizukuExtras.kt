package dev.landen.env.extras

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.provider.Settings
import android.util.Log
import androidx.core.content.edit
import dev.landen.env.looks.ModeLook
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import rikka.shizuku.Shizuku

/** Where the Shizuku extras stand, in the order you set them up. */
enum class ExtrasStatus {
    /** The Shizuku app isn't installed. */
    NoShizuku,
    /** Shizuku is installed but not running (it needs starting again after each reboot). */
    ShizukuStopped,
    /** Shizuku is running; Phone Env hasn't been allowed to use it yet. */
    NeedsShizukuOk,
    /** Allowed: one tap gives Phone Env the "secure settings" permission. */
    ReadyToGrant,
    /** Phone Env can change the settings itself. Shizuku isn't needed any more (even after a reboot). */
    On,
}

/**
 * Optional extras that change system settings Android keeps locked: grayscale for a mode, a quieter
 * status bar for a mode, and faster animations. Shizuku is used once, to give this app the
 * WRITE_SECURE_SETTINGS permission; after that the app writes the settings directly.
 *
 * Every change remembers the value it replaced and puts it back when the mode ends, in safe mode
 * and from "Undo all". It only ever undoes what it set itself. With the permission missing, every
 * call here does nothing, so Home never depends on any of this.
 */
class ShizukuExtras(context: Context, private val scope: CoroutineScope) {
    private val app = context.applicationContext
    private val prefs = app.getSharedPreferences("shizuku_extras", Context.MODE_PRIVATE)

    private val _status = MutableStateFlow(ExtrasStatus.NoShizuku)
    val status: StateFlow<ExtrasStatus> = _status.asStateFlow()

    private val _message = MutableStateFlow<String?>(null)
    /** The last thing that went wrong, in plain words, or null. */
    val message: StateFlow<String?> = _message.asStateFlow()

    private val _fastAnimations = MutableStateFlow(prefs.getBoolean("fast_animations", false))
    val fastAnimations: StateFlow<Boolean> = _fastAnimations.asStateFlow()

    private var listenersAdded = false

    private val permissionListener = Shizuku.OnRequestPermissionResultListener { code, result ->
        if (code == REQUEST_CODE) {
            refresh()
            if (result == PackageManager.PERMISSION_GRANTED) grant()
        }
    }
    private val binderListener = Shizuku.OnBinderReceivedListener { refresh() }
    private val deadListener = Shizuku.OnBinderDeadListener { refresh() }

    fun canWrite(): Boolean =
        app.checkSelfPermission(Manifest.permission.WRITE_SECURE_SETTINGS) == PackageManager.PERMISSION_GRANTED

    fun refresh() {
        addListeners()
        _status.value = when {
            canWrite() -> ExtrasStatus.On
            !shizukuInstalled() -> ExtrasStatus.NoShizuku
            !binderAlive() -> ExtrasStatus.ShizukuStopped
            !shizukuAllowed() -> ExtrasStatus.NeedsShizukuOk
            else -> ExtrasStatus.ReadyToGrant
        }
    }

    private fun addListeners() {
        if (listenersAdded) return
        listenersAdded = runCatching {
            Shizuku.addBinderReceivedListenerSticky(binderListener)
            Shizuku.addBinderDeadListener(deadListener)
            Shizuku.addRequestPermissionResultListener(permissionListener)
            true
        }.getOrDefault(false)
    }

    private fun shizukuInstalled(): Boolean = runCatching {
        app.packageManager.getPackageInfo(SHIZUKU_PACKAGE, 0); true
    }.getOrDefault(false)

    private fun binderAlive(): Boolean = runCatching { Shizuku.pingBinder() }.getOrDefault(false)

    private fun shizukuAllowed(): Boolean = runCatching {
        !Shizuku.isPreV11() && Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED
    }.getOrDefault(false)

    /** Step 3: Shizuku shows its own "Allow Phone Env?" prompt. */
    fun requestShizukuOk() {
        addListeners()
        runCatching { Shizuku.requestPermission(REQUEST_CODE) }
            .onFailure { _message.value = "Shizuku didn't answer. Open the Shizuku app, check it's running, and try again." }
    }

    /** Step 4: asks Shizuku to run "pm grant" for this app's secure-settings permission. */
    fun grant() {
        scope.launch(Dispatchers.IO) {
            val cmd = "pm grant ${app.packageName} ${Manifest.permission.WRITE_SECURE_SETTINGS}"
            val ok = runCatching {
                // newProcess is hidden in the Shizuku API; it's the documented way to run one shell command.
                val m = Shizuku::class.java.getDeclaredMethod(
                    "newProcess", Array<String>::class.java, Array<String>::class.java, String::class.java,
                )
                m.isAccessible = true
                val process = m.invoke(null, arrayOf("sh", "-c", cmd), null, null) as Process
                process.waitFor() == 0
            }.onFailure { Log.w(TAG, "grant failed: ${it.javaClass.simpleName}") }.getOrDefault(false)
            withContext(Dispatchers.Main) {
                refresh()
                _message.value = if (ok && canWrite()) null
                else "That didn't work. You can also run this once from a computer: adb shell $cmd"
            }
        }
    }

    fun setFastAnimations(on: Boolean) {
        prefs.edit { putBoolean("fast_animations", on) }
        _fastAnimations.value = on
    }

    /**
     * Puts the system settings where this mode's look wants them. Called whenever the mode, its look
     * or safe mode changes. Safe mode, or a look without extras, puts everything back.
     */
    @Synchronized
    fun applyFor(look: ModeLook?, safeMode: Boolean) {
        if (!canWrite()) return
        val gray = !safeMode && look?.grayscale == true
        val quiet = !safeMode && look?.quietStatusBar == true
        val fast = !safeMode && _fastAnimations.value
        put(SECURE, "accessibility_display_daltonizer_enabled", if (gray) "1" else null)
        put(SECURE, "accessibility_display_daltonizer", if (gray) "0" else null)
        put(SECURE, "icon_blacklist", if (quiet) QUIET_ICONS else null)
        ANIMATION_KEYS.forEach { put(GLOBAL, it, if (fast) "0.5" else null) }
    }

    /** Puts back every setting this app changed. */
    @Synchronized
    fun undoAll() {
        if (!canWrite()) return
        prefs.all.keys.filter { it.startsWith(ORIGINAL) }.forEach { key ->
            val (table, name) = key.removePrefix(ORIGINAL).split(':', limit = 2).let { it[0] to it.getOrElse(1) { "" } }
            put(table, name, null)
        }
    }

    /** True while this app has changed at least one system setting. */
    fun anythingChanged(): Boolean = prefs.all.keys.any { it.startsWith(ORIGINAL) }

    /**
     * value != null: remember what was there (once) and write [value].
     * value == null: if this app changed the setting, put the remembered value back.
     */
    private fun put(table: String, name: String, value: String?) {
        val key = "$ORIGINAL$table:$name"
        runCatching {
            if (value != null) {
                if (!prefs.contains(key)) prefs.edit { putString(key, read(table, name) ?: NULL) }
                if (read(table, name) != value) write(table, name, value)
            } else if (prefs.contains(key)) {
                val original = prefs.getString(key, NULL)
                write(table, name, original.takeUnless { it == NULL })
                prefs.edit { remove(key) }
            }
        }.onFailure {
            Log.w(TAG, "couldn't change $name: ${it.javaClass.simpleName}")
            _message.value = "Android wouldn't let Phone Env change a setting. Try Undo all, then set it up again."
        }
    }

    private fun read(table: String, name: String): String? = when (table) {
        GLOBAL -> Settings.Global.getString(app.contentResolver, name)
        else -> Settings.Secure.getString(app.contentResolver, name)
    }

    private fun write(table: String, name: String, value: String?) {
        when (table) {
            GLOBAL -> Settings.Global.putString(app.contentResolver, name, value)
            else -> Settings.Secure.putString(app.contentResolver, name, value)
        }
    }

    companion object {
        const val SHIZUKU_PACKAGE = "moe.shizuku.privileged.api"
        private const val TAG = "EnvExtras"
        private const val REQUEST_CODE = 4107
        private const val ORIGINAL = "orig:"
        private const val NULL = "\u0000"
        private const val SECURE = "secure"
        private const val GLOBAL = "global"
        private val ANIMATION_KEYS = listOf("animator_duration_scale", "transition_animation_scale", "window_animation_scale")
        /** Status bar icons hidden in a "quiet" mode. Clock and battery stay. */
        private const val QUIET_ICONS =
            "rotate,headset,alarm_clock,volume,zen,bluetooth,nfc,location,cast,hotspot,managed_profile,vpn,data_saver,mobile,wifi,airplane,ethernet,speakerphone,mute"
    }
}
