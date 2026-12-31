package dev.landen.env.core

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import dev.landen.env.notifications.model.Denylist
import dev.landen.env.notifications.model.LearnedRule
import dev.landen.env.notifications.model.Running
import dev.landen.env.notifications.model.SectionRule
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * App settings. SharedPreferences (not DataStore) because the notification listener reads them
 * synchronously on every post. Small, a plain file, never the database.
 */
data class EnvSettings(
    val hidePreviews: Boolean = false,
    val takeoverEnabled: Boolean = false,
    val takeoverApps: Set<String> = emptySet(),
    /** Why takeover switched itself off (listener disconnected, crash), shown once on Home. */
    val takeoverOffReason: String? = null,
    val clearOriginalOnDismiss: Boolean = false,
    /** Apps whose rows stay collapsed: no preview, no reply, no action buttons (your Lock Party call). */
    val quietApps: Set<String> = emptySet(),
    /** Ads and promotions stay out of the Feed (off = they fold into Noise). Never to-dos either way. */
    val hidePromos: Boolean = true,
    val denylist: Set<String> = Denylist.DEFAULT,
    val userRules: List<SectionRule> = emptyList(),
    /** Empty = all visible calendars. */
    val calendarIds: Set<Long> = emptySet(),
    val weatherCity: String? = null,
    val weatherLat: Double? = null,
    val weatherLon: Double? = null,
    val useCelsius: Boolean = false,
    /** Set by hand if auto-detect by name doesn't find it. */
    val lockPartyPackage: String? = null,
    // --- M9 ---
    /** Small vibrations for swipes, saves and mode switches. */
    val haptics: Boolean = true,
    /** Tint buttons and highlights with the current mode's color. */
    val modeTint: Boolean = true,
    /** Edge handle that pulls the Feed down over any app. Needs "Display over other apps". */
    val feedHandle: Boolean = false,
    val feedHandleRight: Boolean = false,
    /** Where the handle sits, as a fraction of screen height from the top. */
    val feedHandleY: Float = 0.18f,
    /** Gmail personal inbox in the Feed (opt-in, needs a one-time Google sign-in). */
    val gmailOn: Boolean = false,
    val gmailEmail: String? = null,
    /** Show Private Space apps in search (they still need unlocking). */
    val showPrivateSpace: Boolean = true,
    /** Rules taught by long-pressing a Feed card, newest first. */
    val learnedRules: List<LearnedRule> = emptyList(),
    // --- Feed as your notification panel ---
    /**
     * Keep the Feed and Samsung's panel in step: handled in the panel (or the app) leaves the Feed,
     * and cleared or opened in the Feed leaves the panel.
     */
    val shadeSync: Boolean = true,
    /** Takeover for every app (still never calls, alarms, codes, system apps, Lock Party). Off unless you turn it on. */
    val takeoverAllApps: Boolean = false,
    /** Apps whose "still running" notification stays out of Samsung's bar ([dev.landen.env.notifications.PanelHider]). */
    val panelHidden: Set<String> = Running.HIDE_BY_DEFAULT,
    /** The Feed handle sits across the top of the screen (true) or on a side edge (false). */
    val feedHandleTop: Boolean = true,
    /** Where the top handle sits across the screen, 0 = left, 1 = right. */
    val feedHandleX: Float = 0.5f,
    // --- Calendar ideas ---
    /** Read messages for plans and questions for Review. */
    val ideasOn: Boolean = true,
    /** Apps switched off in Settings → Suggestions from messages: never reach the prefilter, so they cost nothing. */
    val ideasSkipApps: Set<String> = emptySet(),
    /** Chats switched off with a long-press on a Feed card ("Don't scan this chat"). */
    val ideasSkipChats: Set<String> = emptySet(),
    /** The calendar rules table, edited in Settings (blank = the defaults from your calendar-update skill). */
    val ideasRules: String = "",
    // --- M13 ---
    /** Add sure, trusted events on their own (off = watch-only: everything waits in Review). */
    val ideasAutoAdd: Boolean = false,
    /** Chats that always go to Review, even once trusted (long-press in Review). */
    val ideasAlwaysAsk: Set<String> = emptySet(),
    /** Use the imported on-phone model to read ideas (rules only when off or not imported). */
    val modelOn: Boolean = true,
    /** Where each room sits on the Home map, and which optional rooms are on it ([dev.landen.env.plane.RoomLayout]). Empty = the default. */
    val roomLayout: String = "",
    /** The Apps room's grid of apps and widgets (see AppGrid.encode). */
    val appGrid: String = "",
    /** Calendar ideas: put one line of the message in the event's notes (off: only "From GroupMe: Lunabotics"). */
    val ideasIncludeLine: Boolean = false,
    /** Calendar ideas: one quiet notification when a new Review card is for today (off by default). */
    val ideasTodayNote: Boolean = false,
    /** School terms for repeating plans ([dev.landen.env.ideas.Repeats]); empty = UNL's 2026-2027 dates. */
    val ideasTerms: String = "",
    // --- Voice launch ---
    /** Two quick wrist twists (screen on) open the voice launcher. */
    val voiceTwist: Boolean = true,
    /** 0 = low (twist harder), 1 = medium, 2 = high ([dev.landen.env.voice.TwistDetector.Sensitivity]). */
    val voiceTwistSensitivity: Int = 1,
    // --- Shake commands ---
    /** Two quick chops (screen on) open the command screen: to-dos, calls, texts. */
    val voiceShake: Boolean = true,
    /** 0 = low (shake harder), 1 = medium, 2 = high ([dev.landen.env.voice.ShakeDetector.Sensitivity]). */
    val voiceShakeSensitivity: Int = 1,
    /** How the calendar in Plans was last looked at: Day, Week, Month or List ([dev.landen.env.cards.CalendarView]). */
    val calendarView: String = "Week",
)

class SettingsStore(context: Context) {

    private val prefs: SharedPreferences = context.getSharedPreferences("env_settings", Context.MODE_PRIVATE)
    private val _state = MutableStateFlow(read())
    val state: StateFlow<EnvSettings> = _state.asStateFlow()

    val current: EnvSettings get() = _state.value

    private fun read(): EnvSettings = EnvSettings(
        hidePreviews = prefs.getBoolean("hide_previews", false),
        takeoverEnabled = prefs.getBoolean("takeover_enabled", false),
        takeoverApps = prefs.getStringSet("takeover_apps", emptySet())!!.toSet(),
        takeoverOffReason = prefs.getString("takeover_off_reason", null),
        clearOriginalOnDismiss = prefs.getBoolean("clear_original_on_dismiss", false),
        quietApps = prefs.getStringSet("quiet_apps", emptySet())!!.toSet(),
        hidePromos = prefs.getBoolean("hide_promos", true),
        denylist = prefs.getStringSet("denylist", null)?.toSet() ?: Denylist.DEFAULT,
        userRules = prefs.getString("user_rules", "")!!.lines().mapNotNull { SectionRule.decode(it) },
        calendarIds = prefs.getStringSet("calendar_ids", emptySet())!!.mapNotNull { it.toLongOrNull() }.toSet(),
        weatherCity = prefs.getString("weather_city", null),
        weatherLat = prefs.getString("weather_lat", null)?.toDoubleOrNull(),
        weatherLon = prefs.getString("weather_lon", null)?.toDoubleOrNull(),
        useCelsius = prefs.getBoolean("use_celsius", false),
        lockPartyPackage = prefs.getString("lock_party_package", null),
        haptics = prefs.getBoolean("haptics", true),
        modeTint = prefs.getBoolean("mode_tint", true),
        feedHandle = prefs.getBoolean("feed_handle", false),
        feedHandleRight = prefs.getBoolean("feed_handle_right", false),
        feedHandleY = prefs.getFloat("feed_handle_y", 0.18f).coerceIn(0.05f, 0.9f),
        gmailOn = prefs.getBoolean("gmail_on", false),
        gmailEmail = prefs.getString("gmail_email", null),
        showPrivateSpace = prefs.getBoolean("show_private_space", true),
        learnedRules = LearnedRule.decodeAll(prefs.getString("learned_rules", "")!!),
        shadeSync = prefs.getBoolean("shade_sync", true),
        takeoverAllApps = prefs.getBoolean("takeover_all_apps", false),
        panelHidden = prefs.getStringSet("panel_hidden_apps", null)?.toSet() ?: Running.HIDE_BY_DEFAULT,
        feedHandleTop = prefs.getBoolean("feed_handle_top", true),
        feedHandleX = prefs.getFloat("feed_handle_x", 0.5f).coerceIn(0f, 1f),
        ideasOn = prefs.getBoolean("ideas_on", true),
        ideasSkipApps = prefs.getStringSet("ideas_skip_apps", emptySet())!!.toSet(),
        ideasSkipChats = prefs.getStringSet("ideas_skip_chats", emptySet())!!.toSet(),
        ideasRules = prefs.getString("ideas_rules", "")!!,
        modelOn = prefs.getBoolean("model_on", true),
        roomLayout = prefs.getString("room_layout", "")!!,
        appGrid = prefs.getString("app_grid", "")!!,
        ideasIncludeLine = prefs.getBoolean("ideas_include_line", false),
        ideasTodayNote = prefs.getBoolean("ideas_today_note", false),
        ideasTerms = prefs.getString("ideas_terms", "")!!,
        ideasAutoAdd = prefs.getBoolean("ideas_auto_add", false),
        ideasAlwaysAsk = prefs.getStringSet("ideas_always_ask", emptySet())!!.toSet(),
        voiceTwist = prefs.getBoolean("voice_twist", true),
        voiceTwistSensitivity = prefs.getInt("voice_twist_sensitivity", 1).coerceIn(0, 2),
        voiceShake = prefs.getBoolean("voice_shake", true),
        voiceShakeSensitivity = prefs.getInt("voice_shake_sensitivity", 1).coerceIn(0, 2),
        calendarView = prefs.getString("calendar_view", "Week")!!,
    )

    fun update(block: (EnvSettings) -> EnvSettings) {
        synchronized(this) {
            val next = block(read())
            write(next, sync = false)
            _state.value = next
        }
    }

    /** For the crash handler: must hit the disk before the process dies. */
    fun turnOffTakeoverNow(reason: String) {
        synchronized(this) {
            if (!prefs.getBoolean("takeover_enabled", false)) return
            prefs.edit(commit = true) {
                putBoolean("takeover_enabled", false)
                putString("takeover_off_reason", reason)
            }
            _state.value = read()
        }
    }

    private fun write(s: EnvSettings, sync: Boolean) {
        prefs.edit(commit = sync) {
            putBoolean("hide_previews", s.hidePreviews)
            putBoolean("takeover_enabled", s.takeoverEnabled)
            putStringSet("takeover_apps", s.takeoverApps)
            putString("takeover_off_reason", s.takeoverOffReason)
            putBoolean("clear_original_on_dismiss", s.clearOriginalOnDismiss)
            putStringSet("quiet_apps", s.quietApps)
            putBoolean("hide_promos", s.hidePromos)
            putStringSet("denylist", s.denylist)
            putString("user_rules", s.userRules.joinToString("\n") { it.encode() })
            putStringSet("calendar_ids", s.calendarIds.map { it.toString() }.toSet())
            putString("weather_city", s.weatherCity)
            putString("weather_lat", s.weatherLat?.toString())
            putString("weather_lon", s.weatherLon?.toString())
            putBoolean("use_celsius", s.useCelsius)
            putString("lock_party_package", s.lockPartyPackage)
            putBoolean("haptics", s.haptics)
            putBoolean("mode_tint", s.modeTint)
            putBoolean("feed_handle", s.feedHandle)
            putBoolean("feed_handle_right", s.feedHandleRight)
            putFloat("feed_handle_y", s.feedHandleY)
            putBoolean("gmail_on", s.gmailOn)
            putString("gmail_email", s.gmailEmail)
            putBoolean("show_private_space", s.showPrivateSpace)
            putString("learned_rules", LearnedRule.encodeAll(s.learnedRules))
            putBoolean("shade_sync", s.shadeSync)
            putBoolean("takeover_all_apps", s.takeoverAllApps)
            putStringSet("panel_hidden_apps", s.panelHidden)
            putBoolean("feed_handle_top", s.feedHandleTop)
            putFloat("feed_handle_x", s.feedHandleX)
            putBoolean("ideas_on", s.ideasOn)
            putStringSet("ideas_skip_apps", s.ideasSkipApps)
            putStringSet("ideas_skip_chats", s.ideasSkipChats)
            putString("ideas_rules", s.ideasRules)
            putBoolean("model_on", s.modelOn)
            putString("room_layout", s.roomLayout)
            putString("app_grid", s.appGrid)
            putBoolean("ideas_include_line", s.ideasIncludeLine)
            putBoolean("ideas_today_note", s.ideasTodayNote)
            putString("ideas_terms", s.ideasTerms)
            putBoolean("ideas_auto_add", s.ideasAutoAdd)
            putStringSet("ideas_always_ask", s.ideasAlwaysAsk)
            putBoolean("voice_twist", s.voiceTwist)
            putInt("voice_twist_sensitivity", s.voiceTwistSensitivity)
            putBoolean("voice_shake", s.voiceShake)
            putInt("voice_shake_sensitivity", s.voiceShakeSensitivity)
            putString("calendar_view", s.calendarView)
        }
    }
}

/**
 * Listener health, written by the listener service, read by Home on every resume.
 */
class ListenerHealth(context: Context) {
    private val prefs = context.getSharedPreferences("listener_health", Context.MODE_PRIVATE)

    var lastConnected: Long
        get() = prefs.getLong("connected", 0L)
        set(v) = prefs.edit { putLong("connected", v) }

    var lastDisconnected: Long
        get() = prefs.getLong("disconnected", 0L)
        set(v) = prefs.edit { putLong("disconnected", v) }

    var lastPost: Long
        get() = prefs.getLong("last_post", 0L)
        set(v) = prefs.edit { putLong("last_post", v) }

    /** True once access has ever been granted, so "access is off" means it was turned off. */
    var everGranted: Boolean
        get() = prefs.getBoolean("ever_granted", false)
        set(v) = prefs.edit { putBoolean("ever_granted", v) }

    val isConnected: Boolean get() = lastConnected > 0 && lastConnected >= lastDisconnected

    /** Disconnected for 5+ minutes (the red-banner rule). */
    fun disconnectedLong(now: Long): Boolean =
        lastDisconnected > lastConnected && now - lastDisconnected >= 5 * 60_000L
}
