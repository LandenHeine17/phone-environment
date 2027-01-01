package dev.landen.env.status

import android.content.Context
import androidx.core.content.edit
import dev.landen.env.BuildConfig
import dev.landen.env.plane.Room

/** The parts of Phone Env that are counted for Share status. [key] is what's saved, so it never changes. */
enum class Used(val key: String, val words: String) {
    Search("search", "Search"),
    Feed("feed", "Feed"),
    Plans("plans", "Plans"),
    Notes("notes", "Notes"),
    Alarms("alarms", "Alarms"),
    Apps("apps", "Apps room"),
    Review("review", "Review"),
    Feedback("feedback", "Feedback"),
    Weather("weather", "weather opened up"),
    Music("music", "music opened up"),
    PulledDown("pulled", "Feed pulled down over another app"),
    Reply("reply", "reply from the Feed"),
    Taught("taught", "holding a Feed card to teach it"),
    Twist("twist", "app launcher opened by twisting"),
    SideKey("side_key", "app launcher opened by the side key or its icon"),
    AppOpened("voice_app", "app opened by voice"),
    AppMissed("voice_missed", "app launcher gave up listening"),
    Shake("shake", "commands opened by shaking"),
    ShakeTodo("shake_todo", "to-do by voice"),
    ShakeNote("shake_note", "note by voice"),
    ShakeTimer("shake_timer", "timer by voice"),
    ShakeAlarm("shake_alarm", "alarm by voice"),
    ShakeCall("shake_call", "call by voice"),
    ShakeText("shake_text", "text by voice"),
    ShakeMissed("shake_missed", "commands gave up listening"),
    SpeechProblem("speech_problem", "the phone's speech recognizer had a problem"),
    ModePicked("mode", "mode picked by hand"),
    Keep("keep", "note handed to Google Keep"),
    SharedIn("shared_in", "something shared to Phone Env"),
    FeedbackSent("feedback_sent", "feedback sent"),
    Backup("backup", "backup saved"),
    Status("status", "Share status");

    companion object {
        /** Home isn't counted: everything goes through it. */
        fun of(room: Room): Used? = when (room) {
            Room.Home -> null
            Room.Search -> Search
            Room.Feed -> Feed
            Room.Todo -> Plans
            Room.Notes -> Notes
            Room.Alarms -> Alarms
            Room.Apps -> Apps
            Room.Review -> Review
            Room.Feedback -> Feedback
        }
    }
}

/**
 * How often each part of Phone Env gets used and when it last was. Counts only: not what you typed, said,
 * opened or answered. It stays on the phone until you share a status yourself.
 */
class UseLog(context: Context) {
    data class Count(val times: Int, val last: Long)

    private val prefs = context.applicationContext.getSharedPreferences("use_log", Context.MODE_PRIVATE)

    /** When counting started, and in which build. */
    val since: Long get() = prefs.getLong("since", 0)
    val sinceBuild: Int get() = prefs.getInt("since_build", 0)

    @Synchronized
    fun begin(now: Long = System.currentTimeMillis()) {
        if (since == 0L) prefs.edit { putLong("since", now); putInt("since_build", BuildConfig.VERSION_CODE) }
    }

    @Synchronized
    fun add(what: Used, now: Long = System.currentTimeMillis()) {
        begin(now)
        prefs.edit { putString("n:${what.key}", "${(get(what)?.times ?: 0) + 1},$now") }
    }

    fun get(what: Used): Count? = runCatching {
        prefs.getString("n:${what.key}", null)?.split(',')?.let { Count(it[0].toInt(), it[1].toLong()) }
    }.getOrNull()
}
