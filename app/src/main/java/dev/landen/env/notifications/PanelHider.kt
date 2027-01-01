package dev.landen.env.notifications

import android.content.Context
import android.service.notification.StatusBarNotification
import android.util.Log
import androidx.core.content.edit
import dev.landen.env.core.SafeModeStore
import dev.landen.env.core.SettingsStore
import dev.landen.env.notifications.model.Pipeline
import dev.landen.env.notifications.model.RunningNote
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch

/**
 * Keeps "still running" notifications (Tailscale, Wispr Flow, whatever you mark) out of Samsung's bar.
 *
 * Android doesn't let an app remove these, but it may snooze them: they leave the bar, the app that
 * posted them keeps running, and they come back by themselves when the time is up, which is when they
 * get snoozed again. So nothing can stay lost: turn the switch off and it's back in a moment, and if
 * Phone Env is gone altogether it's back within [HIDE_FOR].
 *
 * While one is snoozed Android doesn't say when it changes or goes away, so [watch] asks while the
 * Feed is on screen. Only keys are saved, never text.
 */
class PanelHider(
    context: Context,
    private val settings: SettingsStore,
    private val safeMode: SafeModeStore,
    private val live: LiveNotifications,
    private val pipeline: Pipeline,
    private val extract: (StatusBarNotification) -> Pipeline.Prepared?,
    private val listener: () -> Bar?,
    /** One at a time, together with saving, so the two never see half of each other's work. */
    private val scope: CoroutineScope,
    private val now: () -> Long = System::currentTimeMillis,
) {
    /** The four things asked of Android. The listener is the real one; tests have their own. */
    interface Bar {
        fun snooze(key: String, millis: Long)
        fun showing(): List<StatusBarNotification>
        fun snoozed(): List<StatusBarNotification>

        /** It would make a sound when it comes back. */
        fun isLoud(key: String): Boolean
    }

    private val prefs = context.getSharedPreferences("panel_hidden", Context.MODE_PRIVATE)
    private val lock = Any()
    private var keys: Set<String> = prefs.getStringSet("keys", emptySet())!!.toSet()
    private val loud = HashSet<String>()

    /** When each one was last known to be there. */
    private val seen = HashMap<String, Long>()
    private var following = false

    /** How many it keeps out of the bar right now. */
    val hiding: Int get() = synchronized(lock) { keys.size }

    fun isHidden(key: String): Boolean = synchronized(lock) { key in keys }

    private fun save(next: Set<String>) {
        if (next == keys) return
        keys = next
        prefs.edit { putStringSet("keys", next) }
    }

    private fun wanted(note: RunningNote?): Boolean =
        note != null && note.stuck == null && note.packageName in settings.current.panelHidden && !safeMode.isOn

    /** A running notification was posted, or came back from its snooze. */
    fun onPosted(note: RunningNote) = synchronized(lock) {
        val bar = listener() ?: return@synchronized
        if (wanted(note)) hide(bar, note.key) else save(keys - note.key)
    }

    /** It left Samsung's bar for real (not because of us). */
    fun onGone(key: String) = synchronized(lock) {
        seen.remove(key)
        loud.remove(key)
        save(keys - key)
    }

    private fun hide(bar: Bar, key: String) {
        // Noted first: Android reports the snooze back as a removal, possibly before the next line runs.
        save(keys + key)
        seen[key] = now()
        val noisy = bar.isLoud(key) || key in loud
        if (noisy) loud += key
        runCatching { bar.snooze(key, if (noisy) HIDE_LOUD_FOR else HIDE_FOR) }.onFailure {
            Log.w(TAG, "couldn't snooze: ${it.javaClass.simpleName}")
            save(keys - key)
        }
    }

    private fun bringBack(bar: Bar, key: String) {
        save(keys - key)
        loud.remove(key)
        // Android has no "bring it back now" for apps; snoozing it again for a blink does that.
        runCatching { bar.snooze(key, 1L) }
    }

    /** After a switch, a rule or safe mode changed: hide what should be hidden, bring back the rest. */
    fun sync() = synchronized(lock) {
        val bar = listener() ?: return@synchronized
        if (safeMode.isOn) {
            keys.forEach { bringBack(bar, it) }
            return@synchronized
        }
        for ((key, entry) in live.all()) {
            val note = entry.prepared?.let { runCatching { pipeline.running(it) }.getOrNull() }
            if (key in keys) { if (!wanted(note)) bringBack(bar, key) } else if (wanted(note)) hide(bar, key)
        }
    }

    /** The listener (re)connected: pick up the ones that are snoozed right now, and follow the switches from here on. */
    fun onConnected() {
        synchronized(lock) {
            val bar = listener() ?: return
            val snoozed = runCatching { bar.snoozed() }.getOrDefault(emptyList()).filter { it.key in keys }
            val showing = runCatching { bar.showing() }.getOrDefault(emptyList()).map { it.key }
            for (sbn in snoozed) keep(sbn)
            save(keys.filter { k -> k in showing || snoozed.any { it.key == k } }.toSet())
        }
        sync()
        if (following) return
        following = true
        scope.launch {
            combine(settings.state, safeMode.on) { s, safe -> Triple(s.panelHidden, s.learnedRules, safe) }
                .distinctUntilChanged().collect { sync() }
        }
    }

    private fun keep(sbn: StatusBarNotification) {
        val prepared = runCatching { extract(sbn) }.getOrNull() ?: return
        live.put(sbn, null, prepared)
        seen[sbn.key] = now()
    }

    /** Runs while the Feed is on screen. */
    suspend fun watch() {
        while (true) {
            if (synchronized(lock) { keys.isNotEmpty() }) {
                val asked = runCatching { askIfStillThere() }.getOrDefault(false)
                delay(if (asked) COMES_BACK_IN else 0L)
                runCatching { refresh() }
            }
            delay(EVERY)
        }
    }

    /** Hidden ones that changed (the next turn, the next song), and ones whose app has stopped. */
    fun refresh() = synchronized(lock) {
        val bar = listener() ?: return@synchronized
        if (keys.isEmpty()) return@synchronized
        val snoozed = bar.snoozed().associateBy { it.key }
        val showing = bar.showing().map { it.key }.toSet()
        for (key in keys) {
            val sbn = snoozed[key]
            when {
                sbn != null -> if (live.get(key)?.sbn?.postTime != sbn.postTime) keep(sbn)
                key !in showing -> {
                    live.remove(key)
                    onGone(key)
                }
            }
        }
    }

    /**
     * Android keeps a snoozed notification on its list even after the app took it back. Letting it out
     * for a moment tells the two apart: only one that's still running comes back (and is hidden again).
     * Never for ones that would make a sound, and not more than every [CHECK_AFTER].
     */
    fun askIfStillThere(): Boolean = synchronized(lock) {
        val bar = listener() ?: return@synchronized false
        val old = keys.filter { it !in loud && now() - (seen[it] ?: 0L) >= CHECK_AFTER }
        for (key in old) {
            seen[key] = now()
            runCatching { bar.snooze(key, 1L) }
        }
        old.isNotEmpty()
    }

    companion object {
        private const val TAG = "EnvPanel"
        const val HIDE_FOR = 60 * 60_000L

        /** One that makes a sound would make it each time it comes back, so those stay away longer. */
        const val HIDE_LOUD_FOR = 6 * 60 * 60_000L
        const val CHECK_AFTER = 5 * 60_000L
        private const val COMES_BACK_IN = 2_000L
        private const val EVERY = 3_000L
    }
}
