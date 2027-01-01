package dev.landen.env.status

import android.app.ActivityManager.RunningAppProcessInfo.IMPORTANCE_CACHED
import android.app.ApplicationExitInfo
import dev.landen.env.core.ProblemLog
import dev.landen.env.data.IdeaCount
import dev.landen.env.ideas.IdeaStatus
import dev.landen.env.ideas.Need
import dev.landen.env.ideas.Sort
import dev.landen.env.ideas.Taste
import dev.landen.env.ideas.Where
import dev.landen.env.ideas.Wish
import dev.landen.env.modes.StarterModes
import dev.landen.env.notifications.model.LearnAction
import dev.landen.env.notifications.model.LearnScope
import dev.landen.env.notifications.model.LearnedRule
import dev.landen.env.voice.SpeechEnd
import dev.landen.env.voice.SpeechLog
import dev.landen.env.voice.SpeechTry
import dev.landen.env.voice.VoiceInput

/**
 * How Share status says things. Every line is made here from counts, switches and fixed lists, never by
 * passing on text from somewhere else, so there's no way for a message or a name to end up in it.
 */
internal object StatusWords {
    private const val MIN = 60_000L
    private const val HOUR = 60 * MIN
    private const val DAY = 24 * HOUR

    fun span(ms: Long): String {
        val t = ms.coerceAtLeast(0)
        return when {
            t < MIN -> "${t / 1000} s"
            t < HOUR -> "${t / MIN} min"
            t < 2 * DAY -> "${t / HOUR} h"
            else -> "${t / DAY} days"
        }
    }

    fun ago(at: Long, now: Long): String = if (at <= 0) "never" else if (now - at < MIN) "just now" else span(now - at) + " ago"

    fun onOff(on: Boolean) = if (on) "on" else "off"
    fun yesNo(yes: Boolean) = if (yes) "yes" else "no"
    fun list(l: List<String>) = if (l.isEmpty()) "none" else l.joinToString(", ")

    /** The names Phone Env gave its modes are fine to share. Yours aren't. */
    fun mode(name: String): String = listOf(StarterModes.MAIN, StarterModes.MORNING, StarterModes.WIND_DOWN).firstOrNull { it == name } ?: "a mode you made"

    /** What a permission from Phone Env's own manifest lets it do. One without words here yet shows Android's name for it. */
    fun permission(name: String): String = when (val n = name.substringAfterLast('.')) {
        "POST_NOTIFICATIONS" -> "show notifications"
        "ACCESS_LOCAL_NETWORK", "NEARBY_WIFI_DEVICES" -> "reach your Immich on the local network"
        "ACCESS_COARSE_LOCATION" -> "rough location (weather)"
        "ACCESS_FINE_LOCATION" -> "exact location (only for modes by place or Wi-Fi)"
        "BLUETOOTH_CONNECT" -> "Bluetooth (only for modes by Bluetooth device)"
        "SEND_SMS" -> "send texts"
        "CALL_PHONE" -> "make calls"
        "RECORD_AUDIO" -> "microphone"
        "READ_CONTACTS" -> "contacts"
        "READ_CALENDAR" -> "read the calendar"
        "WRITE_CALENDAR" -> "add to the calendar"
        else -> n.lowercase().replace('_', ' ')
    }

    /** "0.4 s", for things too quick for [span]. */
    fun quick(ms: Long): String = if (ms < 10_000) String.format(java.util.Locale.US, "%.1f s", ms / 1000.0) else span(ms)

    /** Why Google sign-in or a sync didn't work, from the fixed sentences Phone Env shows for it. */
    fun google(error: String): String = when {
        "doesn't know this app" in error -> "Google doesn't know this app yet (its entry in your Google Cloud project is missing or doesn't match)"
        "refused" in error -> "Google refused it (is it turned on in your Google Cloud project?)"
        "connection" in error || "reach" in error -> "couldn't connect"
        "cancelled" in error -> "sign-in was cancelled"
        else -> "something else" + (Regex("\\b\\d{1,5}\\b").find(error)?.let { " (code ${it.value})" } ?: "")
    }

    fun ai(error: String): String = when {
        error == "no model" || error == "the model didn't start" -> "it didn't start"
        "not in the app's format" in error -> "it answered, but not in a way the app can read"
        ERROR_NAME.matches(error) -> error
        else -> "something else"
    }

    // --- Problems ---

    private val ERROR_NAME = Regex("[A-Za-z_$][A-Za-z0-9_$]{0,80}(Exception|Error|Unavailable)")
    private val PLACE = Regex("[A-Za-z_$][A-Za-z0-9_$]{0,80}\\.[A-Za-z_$<][A-Za-z0-9_$<>-]{0,80}:-?\\d{1,6}")
    /** What's in the log, and what it's called here. */
    private val AREAS = listOf(
        "crash" to "crash", "to-do check" to "finding to-dos", "suggestion check" to "finding suggestions", "capture" to "reading a notification",
        "database (after reset)" to "saved data (after starting over)", "database" to "saved data", "modes" to "modes",
    )

    /**
     * One error: which part, its type and the line of Phone Env's code. The log's own text is taken apart
     * and only those pieces are kept, so the app a notification came from stays out too.
     */
    fun problem(p: ProblemLog.Entry): String {
        val area = AREAS.firstOrNull { (a, _) -> p.area == a || p.area.startsWith("$a (") }?.second ?: "other"
        val (error, place) = (p.what.substringAfter(" ← ").substringBefore(" at ")) to p.what.substringAfter(" at ", "")
        val what = when {
            p.what == "file wasn't a database" -> "the file was damaged"
            ERROR_NAME.matches(error) -> error + if (PLACE.matches(place)) " at $place" else ""
            else -> "an error this report can't name"
        }
        return "$area: $what"
    }

    /** The same problem again and again is one line. Newest first. */
    fun problems(all: List<ProblemLog.Entry>, now: Long, most: Int = 12): List<String> {
        val groups = all.groupBy { problem(it) }.entries.sortedByDescending { e -> e.value.maxOf { it.time } }
        return groups.take(most).map { (what, times) ->
            val last = times.maxBy { it.time }
            "$what, ${times(times.size)}, last ${ago(last.time, now)}" + if (last.build > 0) " in build ${last.build}" else " in an older build"
        } + if (groups.size > most) listOf("and ${groups.size - most} other kinds") else emptyList()
    }

    /** One time a process of Phone Env ended, from Android's own notes. [overLimit]: it used more memory than Android 17 lets one app have. */
    class End(val process: String?, val reason: Int, val importance: Int, val at: Long, val overLimit: Boolean = false) {
        /** Nothing was going on in it. */
        val idle get() = importance >= IMPORTANCE_CACHED
        val alarms get() = process?.substringAfter(':', "") == "alarm"
    }

    /**
     * Android ends a process that has nothing to do whenever it wants the memory, and starts it again when
     * it's needed. That's ordinary, so it's kept apart from one that ended in the middle of something.
     */
    fun ends(all: List<End>, now: Long): List<String> {
        val recent = all.filter { now - it.at < 14 * DAY }
        val told = recent.mapNotNull { e -> ended(e)?.let { e to it } }
        val (tidied, real) = told.partition { (e, what) -> e.idle && what == OUT_OF_MEMORY }
        fun lines(l: List<Pair<End, String>>) = list(l.groupBy { it.second }.map { (what, t) -> "$what ${times(t.size)}, last ${ago(t.maxOf { it.first.at }, now)}" })
        return listOfNotNull(
            "ended by Android in 14 days: ${lines(real.map { (e, what) -> e to what + part(e) })}",
            "put away while idle to free memory, which is normal (alarms start again by themselves): ${lines(tidied.map { (e, _) -> e to if (e.alarms) "alarms" else "Phone Env${part(e)}" })}",
            // Android only keeps the last few, so older ones are gone.
            if (all.size >= KEPT && recent.size == all.size) "Android's notes on this only go back ${span(now - recent.minOf { it.at })}" else null,
        )
    }

    private fun part(e: End) = when (e.process?.substringAfter(':', "")) { "alarm" -> " (alarms)"; "extract" -> " (AI)"; else -> "" }

    private const val OUT_OF_MEMORY = "out of memory"
    private const val KEPT = 16
    /** ApplicationExitInfo.REASON_MEMORY_LIMITER, newer than the Android this is built with. Before that it's "other". */
    private const val MEMORY_LIMITER = 17

    /** Null for the ordinary ways a process ends (an update, a permission change, Android tidying up). */
    private fun ended(e: End): String? = when (e.reason) {
        ApplicationExitInfo.REASON_CRASH, ApplicationExitInfo.REASON_CRASH_NATIVE -> "crashed"
        ApplicationExitInfo.REASON_ANR -> "froze"
        ApplicationExitInfo.REASON_LOW_MEMORY -> OUT_OF_MEMORY
        ApplicationExitInfo.REASON_EXCESSIVE_RESOURCE_USAGE -> "used too much"
        ApplicationExitInfo.REASON_USER_REQUESTED -> "stopped by hand"
        ApplicationExitInfo.REASON_FREEZER -> "stopped while frozen"
        ApplicationExitInfo.REASON_INITIALIZATION_FAILURE -> "couldn't start"
        MEMORY_LIMITER -> OVER
        else -> if (e.overLimit) OVER else null
    }

    private const val OVER = "used more memory than Android allows"

    fun times(n: Int) = if (n == 1) "once" else "$n times"

    // --- Suggestions ---

    private val sorts = mapOf(Sort.Ask to "asks", Sort.GroupAsk to "asks to a group", Sort.Deadline to "due dates", Sort.Invite to "invites", Sort.Notice to "announcements")

    private fun answer(c: IdeaCount): String? = when (c.status) {
        IdeaStatus.REVIEW -> "waiting"
        IdeaStatus.CHECKING -> "waiting for the AI"
        IdeaStatus.TASK -> "To-do"
        IdeaStatus.ADDED -> "Calendar"
        IdeaStatus.NOT_GOING -> "No"
        IdeaStatus.ALREADY -> "already there"
        IdeaStatus.EXPIRED -> "its day passed with no answer"
        IdeaStatus.SKIPPED -> when (c.why) {
            "no" -> "quieted by an earlier No"
            "explained" -> "quieted by something explained"
            "ai" -> "thrown out by the AI"
            "read_again" -> "dropped by the December 31 update"
            "not_read" -> "chat not read anymore"
            else -> "skipped by the app or settled in the chat"
        }
        else -> null
    }

    /** "invites: 3 Calendar, 1 No", one line for each kind of message. */
    fun suggestions(counts: List<IdeaCount>): List<String> {
        fun tally(l: List<IdeaCount>) = l.groupBy { answer(it) ?: "other" }.mapValues { e -> e.value.sumOf { it.n } }.entries
            .sortedWith(compareByDescending<Map.Entry<String, Int>> { it.value }.thenBy { it.key }).joinToString(", ") { "${it.value} ${it.key}" }
        if (counts.isEmpty()) return listOf("none in 30 days")
        val bySort = counts.groupBy { c -> Sort.parse(c.sort) }
        return listOf("all ${counts.sumOf { it.n }}: ${tally(counts)}") +
            Sort.entries.mapNotNull { s -> bySort[s]?.let { "${sorts[s]}: ${tally(it)}" } } +
            listOfNotNull(bySort[null]?.let { "from before December 31: ${tally(it)}" })
    }

    /** What was explained by holding a card: what it does and where it counts, without the words or the name. */
    fun tastes(all: List<Taste>): List<String> = all.groupBy { t ->
        val wish = when (t.wish) {
            Wish.Never -> "never suggest"
            Wish.OnlyIf -> "only suggest if"
            Wish.OnlyAbout -> "only suggest certain things"
            Wish.Always -> "always ask"
            Wish.AsTodo -> "offer as a to-do"
            Wish.AsPlan -> "offer for the calendar"
        }
        val need = when (t.need) { null -> null; Need.ToYou -> "asked directly"; Need.HasDay -> "there's a day"; Need.HasTime -> "there's a time" }
        val where = when (t.where) { Where.Chat -> "one chat"; Where.Sender -> "one person"; Where.App -> "one app"; Where.Everywhere -> "everywhere" }
        listOfNotNull(wish, need, "by subject".takeIf { t.words.isNotEmpty() }, "by day or time".takeIf { t.times != null }, where).joinToString(", ")
    }.entries.sortedByDescending { it.value.size }.map { "${it.value.size} × ${it.key}" }

    fun rules(all: List<LearnedRule>): List<String> = all.groupBy { r ->
        val what = when (r.action) { LearnAction.Hide -> "hide"; LearnAction.Quiet -> "quiet"; LearnAction.Important -> "important"; LearnAction.Persistent -> "persistent" }
        val where = when (r.scope) {
            LearnScope.Kind -> "ones like it"; LearnScope.Sender -> "one sender"; LearnScope.App -> "a whole app"
            LearnScope.Status -> "an app's status notes"; LearnScope.Ongoing -> "an app's running notification"
        }
        "$what, $where"
    }.entries.sortedByDescending { it.value.size }.map { "${it.value.size} × ${it.key}" }

    // --- Listening ---

    /** "heard 3 times, nothing heard once, last 2 h ago: nothing heard by the on-phone recognizer (error 7: it listened but made no words of it)" */
    fun speech(e: SpeechLog.Entry?, now: Long): String {
        if (e == null) return "not since this was counted"
        val error = when (e.last.error) { 0 -> ""; SpeechEnd.NO_ANSWER -> " (it never answered)"; else -> " (${speechError(e.last.error)})" }
        return e.counts.filter { it.value > 0 }.map { "${it.key.words} ${times(it.value)}" }.joinToString(", ") +
            ", last ${ago(e.at, now)}: ${e.last.how.words}, ${if (e.last.onDevice) "the on-phone recognizer" else "the regular recognizer"}$error"
    }

    /** Android's error numbers in plain words. */
    fun speechError(n: Int): String = "error $n: " + when (n) {
        1 -> "the connection timed out"
        2 -> "no connection"
        3 -> "it couldn't record sound"
        4 -> "its server had a problem"
        5 -> "it refused the request"
        6 -> "it heard no speech"
        7 -> "it listened but made no words of it"
        8 -> "it was busy"
        9 -> "it may not use the microphone"
        10 -> "too many requests"
        11 -> "its service stopped"
        12 -> "it doesn't know the language"
        13 -> "the language isn't downloaded"
        else -> "Android doesn't say more"
    }

    fun recognizer(who: String): String = when {
        who == VoiceInput.ON_PHONE -> "the on-phone recognizer"
        "google" in who -> "Google's recognizer ($who)"
        "samsung" in who || "com.sec" in who -> "Samsung's recognizer ($who)"
        else -> "a recognizer ($who)"
    }

    /** What the on-phone recognizer has shown it can do, and what the mics do about it. */
    fun onPhone(works: Boolean, misses: Int, proven: Boolean, skip: Boolean): String = when {
        proven -> "it made no words where the regular one did, so the regular one goes first"
        skip -> "no words ${times(misses)} in a row, so the regular one goes first"
        works -> "has made words of what you say"
        misses > 0 -> "no words yet, tried ${times(misses)}"
        else -> "hasn't made any words on this build yet"
    }

    /** "command: the on-phone recognizer, error 7: ... after 3.1 s, ready after 0.2 s, a voice heard, words shown 0 times" */
    fun turn(t: SpeechTry): String {
        fun s(ms: Long) = String.format(java.util.Locale.US, "%.1f s", ms / 1000.0)
        val mic = when (t.kind) { VoiceInput.Kind.Dictation -> "feedback note"; VoiceInput.Kind.Command -> "command"; VoiceInput.Kind.AppName -> "app launcher" }
        val end = when {
            t.heard -> "got words" + if (t.error != 0) " before the end" else ""
            t.error == SpeechEnd.STOPPED -> "closed by you"
            t.error == SpeechEnd.NO_ANSWER -> "never finished"
            t.error == 0 -> "an empty answer"
            else -> speechError(t.error)
        }
        val loud = when (t.loud) { true -> "a voice came in"; false -> "no voice came in"; null -> "it doesn't say how loud" }
        return "$mic, ${recognizer(t.who)}: $end, after ${s(t.tookMs)}, ${if (t.readyMs < 0) "never ready" else "ready after ${s(t.readyMs)}"}, $loud, words shown ${times(t.shown)}"
    }

    // --- Use ---

    fun used(get: (Used) -> UseLog.Count?, now: Long): List<String> {
        val some = Used.entries.mapNotNull { u -> get(u)?.let { u to it } }.sortedByDescending { it.second.times }
        val none = Used.entries.filter { get(it) == null }
        return some.map { (u, c) -> "${u.words}: ${times(c.times)}, last ${ago(c.last, now)}" } + "not used since then: ${list(none.map { it.words })}"
    }
}
