package dev.landen.env.status

import android.app.ActivityManager
import android.app.AlarmManager
import android.app.ApplicationExitInfo
import android.app.AppOpsManager
import android.app.NotificationManager
import android.app.UiModeManager
import android.content.Context
import android.content.pm.PackageManager
import android.content.pm.PermissionInfo
import android.content.res.Configuration
import android.os.Build
import android.os.SystemClock
import android.provider.Settings
import android.speech.SpeechRecognizer
import dev.landen.env.BuildConfig
import dev.landen.env.alarms.AlarmHealth
import dev.landen.env.core.AppContainer
import dev.landen.env.extras.KeepDark
import dev.landen.env.handle.FeedTile
import dev.landen.env.ideas.Tastes
import dev.landen.env.ideas.model.ModelStore
import dev.landen.env.immich.ImmichError
import dev.landen.env.looks.Backdrop
import dev.landen.env.modes.RuleType
import dev.landen.env.plane.RoomLayout
import dev.landen.env.rooms.AppUsage
import dev.landen.env.rooms.onPage
import dev.landen.env.settings.SetupFacts
import dev.landen.env.settings.SetupStep
import dev.landen.env.settings.SystemChecks
import dev.landen.env.status.StatusWords.ago
import dev.landen.env.status.StatusWords.list
import dev.landen.env.status.StatusWords.onOff
import dev.landen.env.status.StatusWords.span
import dev.landen.env.status.StatusWords.times
import dev.landen.env.status.StatusWords.yesNo
import dev.landen.env.voice.VoiceInput
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * What Share status shares: how Phone Env is doing on this phone, so Claude can look instead of asking.
 * Written for a Claude session to read, and short enough for Landen to read first.
 *
 * What goes in: switches, counts, times, error types. What never does: messages, notifications, names of people,
 * chats, apps, albums, calendars or modes you made, anything you typed or said, notes, to-dos, events,
 * places, addresses, accounts and keys. Nothing is sent from here; the page shows it and you share it.
 */
class StatusReport(private val context: Context, private val c: AppContainer, private val now: () -> Long = System::currentTimeMillis) {

    /** Asks Google quickly whether the connections still work, so the report isn't about yesterday. */
    suspend fun freshen() {
        val jobs = listOf(
            c.appScope.launch { runCatching { if (c.tasksSync.isOn) c.tasksSync.sync() } },
            c.appScope.launch {
                runCatching {
                    val before = c.gmail.state.value
                    if (!before.on) return@runCatching
                    c.gmail.refresh()
                    if (before.updatedAt == 0L) c.gmail.state.first { it.updatedAt > 0 || it.needsReconnect }
                }
            },
        )
        withTimeoutOrNull(CHECK_MS) { jobs.joinAll() }
    }

    suspend fun write(): String = withContext(Dispatchers.Default) {
        c.uses.begin(now())
        c.systemLook.refresh()
        val out = StringBuilder()
        out.appendLine("PHONE ENV STATUS")
        out.appendLine("Build ${BuildConfig.VERSION_NAME}, made ${utc(now())}")
        out.appendLine("For Claude: Phone Env (Landen's Android launcher) wrote this about itself and Landen shared it. It has no messages, names, notes, to-dos, events, places or accounts in it.")
        part(out, "Phone") { phone() }
        part(out, "Permissions") { permissions() }
        part(out, "Connections") { connections() }
        part(out, "On-phone AI") { ai() }
        part(out, "Alarms") { alarms() }
        part(out, "Dark and modes") { look() }
        part(out, "Wallpaper") { wallpaper() }
        part(out, "Switches") { switches() }
        part(out, "Listening") { listening() }
        part(out, "Suggestions in 30 days") { StatusWords.suggestions(c.database().ideas().countsSince(now() - 30 * DAY)) }
        part(out, "Taught") { taught() }
        part(out, "Used since ${ago(c.uses.since, now())} (build ${c.uses.sinceBuild})") { StatusWords.used(c.uses::get, now()) }
        part(out, "Made so far, in any build") { made() }
        part(out, "Problems") { problems() }
        out.toString().trim()
    }

    /** One part that can't be read never takes the rest down. Its error's text could hold anything, so only the type shows. */
    private suspend fun part(out: StringBuilder, title: String, lines: suspend () -> List<String>) {
        out.appendLine().appendLine(title)
        runCatching { lines() }.getOrElse { listOf("couldn't be read (${it.javaClass.simpleName})") }.forEach { out.append("- ").appendLine(it) }
    }

    private fun phone(): List<String> {
        val me = context.packageManager.getPackageInfo(context.packageName, 0)
        val oneUi = runCatching { Build.VERSION::class.java.getDeclaredField("SEM_PLATFORM_INT").getInt(null) }.getOrNull()?.let { it - 90_000 }?.takeIf { it > 0 }
        return listOf(
            "${Build.MANUFACTURER} ${Build.MODEL}, Android ${Build.VERSION.RELEASE}" + (oneUi?.let { ", One UI ${it / 10_000}.${it / 100 % 100}" } ?: ""),
            "installed ${ago(me.firstInstallTime, now())}, updated ${ago(me.lastUpdateTime, now())}, phone on for ${span(SystemClock.elapsedRealtime())}",
            "default Home app: ${yesNo(SystemChecks.isDefaultHome(context))}",
            "safe mode: ${onOff(c.safeMode.isOn)}",
            "left under Finish setup: ${list(SetupFacts.read(context, c).missing.map { step(it) })}",
        )
    }

    private fun step(s: SetupStep) = when (s) {
        SetupStep.HomeApp -> "default Home app"
        SetupStep.Notifications -> "notification access"
        SetupStep.Battery -> "battery"
        SetupStep.Calendar -> "calendar"
        SetupStep.Weather -> "weather"
        SetupStep.Microphone -> "microphone"
        SetupStep.LaptopCommand -> "laptop command"
    }

    private fun permissions(): List<String> {
        val pm = context.packageManager
        val asked = pm.getPackageInfo(context.packageName, PackageManager.GET_PERMISSIONS).requestedPermissions.orEmpty()
            .filter { p -> runCatching { pm.getPermissionInfo(p, 0).protection == PermissionInfo.PROTECTION_DANGEROUS }.getOrDefault(false) }
        val (yes, no) = asked.partition { context.checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED }
        val nm = context.getSystemService(NotificationManager::class.java)
        val special = listOf(
            "over other apps" to c.edgeHandle.canDraw(),
            "install updates" to pm.canRequestPackageInstalls(),
            "usage access" to AppUsage.allowed(context),
            "no battery limits" to SystemChecks.isIgnoringBatteryOptimizations(context),
            "full-screen alarms" to nm.canUseFullScreenIntent(),
            "exact alarms" to context.getSystemService(AlarmManager::class.java).canScheduleExactAlarms(),
        )
        val h = c.health
        val access = SystemChecks.hasNotificationAccess(context)
        return listOf(
            "laptop command (WRITE_SECURE_SETTINGS) went through: ${yesNo(c.systemLook.allowed.value)}",
            "notification access: ${onOff(access)}" + if (access) ", ${if (h.isConnected) "connected" else "not connected"} ${ago(maxOf(h.lastConnected, h.lastDisconnected), now())}, last notification ${ago(h.lastPost, now())}" else "",
            "allowed: ${list(yes.map(StatusWords::permission) + special.filter { it.second }.map { it.first })}",
            "not allowed: ${list(no.map(StatusWords::permission) + special.filterNot { it.second }.map { it.first })}",
            "Allow restricted settings: ${restricted()}",
        )
    }

    /** Android has a switch for this, but doesn't promise to tell an app how it's set. */
    private fun restricted(): String = runCatching {
        when (context.getSystemService(AppOpsManager::class.java).unsafeCheckOpNoThrow("android:access_restricted_settings", android.os.Process.myUid(), context.packageName)) {
            AppOpsManager.MODE_ALLOWED -> "yes, or not needed"
            AppOpsManager.MODE_ERRORED, AppOpsManager.MODE_IGNORED -> "no"
            else -> "Android doesn't say"
        }
    }.getOrDefault("Android doesn't say")

    private fun connections(): List<String> {
        val g = c.gmail.state.value
        val t = c.tasksSync.state.value
        val i = c.immich.state.value
        val trouble = when (i.trouble) {
            null -> if (i.problem != null) ", some photos couldn't be read" else ""
            ImmichError.Kind.NoAnswer -> ", last try: no answer"
            ImmichError.Kind.Certificate -> ", last try: certificate not trusted"
            ImmichError.Kind.NotImmich -> ", last try: something else answered"
            ImmichError.Kind.Moved -> ", last try: the address moved"
            ImmichError.Kind.TooOld -> ", last try: Immich is too old"
            ImmichError.Kind.Key -> ", last try: key not accepted"
            ImmichError.Kind.Permission -> ", last try: the key is missing a permission"
            ImmichError.Kind.AlbumGone -> ", last try: the album is gone"
            ImmichError.Kind.Server -> ", last try: Immich had a problem of its own"
        }
        return listOf(
            "Gmail: " + when {
                !g.on -> "not connected"
                g.needsReconnect -> "needs signing in again"
                else -> "connected, " + (g.error?.let { "last try: ${StatusWords.google(it)}" } ?: if (g.updatedAt > 0) "read ${ago(g.updatedAt, now())}" else "not read since the app started")
            },
            "Google Tasks: " + when {
                !t.on -> "not connected"
                t.needsReconnect -> "needs signing in again, last sync ${ago(t.syncedAt, now())}"
                else -> "connected, last sync ${ago(t.syncedAt, now())}" + (t.error?.let { ", last try: ${StatusWords.google(it)}" } ?: "")
            },
            "Calendar: " + if (c.calendar.hasPermission()) "readable, ${c.calendar.calendars().size} calendars on the phone, " + (if (c.settings.current.calendarIds.isEmpty()) "all" else "${c.settings.current.calendarIds.size}") + " shown" else "not allowed",
            "Immich: " + if (!i.connected) "not connected" else "connected, " + (if (i.albumId == null) "no album picked" else "${i.photos.size} photos in the album, ${i.home.size} picked for Home, ${i.lock.size} for the lock screen, last sync ${ago(i.syncedAt, now())}") +
                (if (i.soft) ", smaller copies only" else "") + trouble,
            "GitHub key for feedback: ${yesNo(c.github.login.value != null)}",
            c.feedback.run {
                val (sent, here) = entries.value.partition { it.sentAt != null }
                "feedback notes: ${here.size} not sent, ${sent.size} on GitHub waiting for a fix, $left left because theirs was fixed; issues last read ${ago(lookedAt, now())}"
            },
        )
    }

    private fun ai(): List<String> {
        val u = c.modelStore.usage()
        return when (c.modelStore.state.value) {
            ModelStore.State.None -> listOf("Gemma isn't imported")
            is ModelStore.State.Importing -> listOf("Gemma is being imported right now")
            is ModelStore.State.Problem -> listOf("Gemma's last import or check failed")
            is ModelStore.State.Ready -> listOf(
                "Gemma is imported, and ${if (c.settings.current.modelOn) "on" else "switched off"}",
                "last ran ${ago(u.lastBatchAt, now())}, ${u.runsToday} questions in ${u.secondsToday.toInt()} s today" + (u.lastError?.let { ", last problem: ${StatusWords.ai(it)}" } ?: ""),
            )
        }
    }

    private fun alarms(): List<String> {
        val b = c.alarms.reload()
        val next = b.next()?.second
        val planned = context.getSystemService(AlarmManager::class.java).nextAlarmClock?.triggerTime
        val on = b.alarms.filter { it.on }
        val t = b.tally
        return listOfNotNull(
            "${b.alarms.size} set, ${on.size} on" + if (on.isEmpty()) "" else ", challenges: ${list(on.flatMap { a -> a.challenges.map { it.kind.title.lowercase() } }.distinct())}",
            next?.let {
                "next one in ${span(it - now())}, " + when {
                    planned == null -> "but Android has nothing planned"
                    kotlin.math.abs(planned - it) < 60_000 -> "planned with Android"
                    planned < it -> "another app's alarm comes first"
                    else -> "but Android has it planned later"
                }
            },
            "in the way of ringing: ${AlarmHealth.check(context, b).joinToString(" ") { it.text }.ifEmpty { "nothing" }}",
            if (t.rang + t.missed == 0) "none rang since this was counted (build ${c.uses.sinceBuild})"
            else "rang ${times(t.rang)}, last ${ago(t.lastRang, now())} and ${span(t.lastLate)} late (most ever ${span(t.mostLate)}); turned off ${times(t.off)}, ${t.challenges} with a challenge; snoozed ${times(t.snoozed)}; missed ${times(t.missed)}",
        )
    }

    private suspend fun look(): List<String> {
        val dark = context.applicationContext.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
        val setting = when (runCatching { Settings.Secure.getInt(context.contentResolver, "ui_night_mode", -1) }.getOrDefault(-1)) {
            UiModeManager.MODE_NIGHT_YES -> "dark"
            UiModeManager.MODE_NIGHT_NO -> "light"
            UiModeManager.MODE_NIGHT_AUTO, UiModeManager.MODE_NIGHT_CUSTOM -> "on a schedule"
            else -> "unknown"
        }
        val last = c.keepDark.last.value?.let { l ->
            val fixed = when (l.fixed) { true -> "Phone Env put it back to dark"; false -> "Phone Env tried, but it stayed light"; null -> "nothing was tried" }
            "${ago(l.at, now())}, ${span(l.sinceMode)} into ${StatusWords.mode(l.mode)}. ${KeepDark.cause(l.setting)} $fixed"
        }
        val a = c.modes.active.value
        val modes = c.modeRepository.modes()
        val rules = c.modeRepository.rules()
        val looks = c.looks.looks.value
        return listOf(
            "the phone is ${if (dark) "dark" else "light"} now, its own setting says $setting, Keep the phone dark is ${onOff(c.keepDark.on.value)}",
            "last went light: ${last ?: "not seen"}",
            "mode now: ${StatusWords.mode(a.mode.name)}, ${if (a.manual) "picked by hand" else "by itself"}",
            "${modes.size} modes, ${modes.count { StatusWords.mode(it.name) != it.name }} of your own, ${modes.count { looks[it.id]?.grayscale == true }} turn the screen gray",
            "mode rules: " + list(RuleType.entries.mapNotNull { type -> rules.count { it.type == type }.takeIf { it > 0 }?.let { "$it ${type.name.lowercase()}" } }),
        )
    }

    private fun wallpaper(): List<String> {
        val l = c.lockScreen.state.value
        fun kind(b: Backdrop) = when (b) { Backdrop.Photo -> "one photo"; Backdrop.Album -> "an album"; Backdrop.Immich -> "Immich"; else -> "the phone's own" }
        return listOf(
            "Home: ${kind(c.looks.background.backdrop)}",
            "lock screen: " + (l.source?.let { "${kind(it)}, last changed ${ago(l.changedAt, now())}" + if (l.problem != null) ", and the last try failed" else "" } ?: "left to the phone"),
        )
    }

    private fun switches(): List<String> {
        val s = c.settings.current
        val strength = listOf("Firm", "Normal", "Light")
        return listOf(
            "rooms on the map: ${list(RoomLayout.decode(s.roomLayout).rooms.map { it.title })}",
            "pull-down strip: ${onOff(s.feedHandle)}" + if (FeedTile.isAdded(context)) ", and the tile is added" else "",
            "twist to open apps: ${onOff(s.voiceTwist)} (${strength.getOrNull(s.voiceTwistSensitivity)}), watching now: ${yesNo(c.twist.listening.value)}",
            "shake for commands: ${onOff(s.voiceShake)} (${strength.getOrNull(s.voiceShakeSensitivity)}), watching now: ${yesNo(c.twist.shakeListening.value)}, kept running: ${yesNo(c.twist.keptAlive.value)}",
            "suggestions from messages: ${onOff(s.ideasOn)}, adding sure ones by itself: ${onOff(s.ideasAutoAdd)}, ${s.ideasSkipApps.size} apps and ${s.ideasSkipChats.size} chats not read",
            "Feed: ads hidden ${onOff(s.hidePromos)}, previews hidden ${onOff(s.hidePreviews)}, in step with Samsung's panel ${onOff(s.shadeSync)}, taking over the panel ${onOff(s.takeoverEnabled)}, ${s.quietApps.size} quiet apps",
            "running notifications kept out of Samsung's bar right now: ${c.panelHider.hiding}, for ${s.panelHidden.size} apps",
            "faster animations: ${onOff(c.systemLook.fastAnimations.value)}",
            "weather: " + when { s.weatherLat != null -> "a city you typed"; c.weather.hasLocationPermission() -> "where you are"; else -> "not set up" },
        )
    }

    private fun listening(): List<String> {
        val onPhone = runCatching { SpeechRecognizer.isOnDeviceRecognitionAvailable(context) }.getOrDefault(false)
        val regular = runCatching { SpeechRecognizer.isRecognitionAvailable(context) }.getOrDefault(false)
        val whose = runCatching { Settings.Secure.getString(context.contentResolver, "voice_recognition_service") }.getOrNull().orEmpty()
        val maker = when { "google" in whose -> " (Google's)"; "samsung" in whose || "com.sec" in whose -> " (Samsung's)"; else -> "" }
        return listOf("recognizers: on the phone ${yesNo(onPhone)}, regular ${yesNo(regular)}$maker") +
            listOf("feedback notes" to VoiceInput.Kind.Dictation, "commands" to VoiceInput.Kind.Command, "app launcher" to VoiceInput.Kind.AppName)
                .map { (what, kind) -> "$what: " + StatusWords.speech(c.speechLog.get(kind), now()) } +
            listOf(
                "the mic in Feedback: " + if (c.micWay.box) "opens Android's voice box right away, because listening here missed you and the box didn't"
                else "listens with the voice box's own recognizer first, then the on-phone one, then opens Android's voice box",
                "the on-phone recognizer: " + c.phoneEar.run { StatusWords.onPhone(works, misses, proven, skip) },
            ) +
            c.speechLog.tries().mapIndexed { i, t -> (if (i == 0) "latest try, " else "before that, ") + StatusWords.turn(t) }
    }

    private fun taught(): List<String> {
        val hits = c.learnedStats.hits.value
        val rules = c.settings.current.learnedRules
        return listOf(
            "Feed rules: ${list(StatusWords.rules(rules))}, caught ${times(rules.sumOf { hits[it.id]?.count ?: 0 })}",
            "explained by holding a Review card: ${list(StatusWords.tastes(c.tastes.tastes))}",
            "kinds of suggestion quieted by No: ${Tastes.quieted(c.tastes.tally).size}",
        )
    }

    private suspend fun made(): List<String> {
        val db = c.database()
        return listOf("${c.notes.notes.value.onPage().size} notes, ${db.todos().countListed()} to-dos, ${c.feedback.entries.value.size} feedback notes, ${db.feed().countVisible()} cards in the Feed")
    }

    private fun problems(): List<String> {
        val am = context.getSystemService(ActivityManager::class.java)
        val ends = runCatching { am.getHistoricalProcessExitReasons(context.packageName, 0, 40) }.getOrDefault(emptyList())
            .filter { now() - it.timestamp < 14 * DAY }
            .groupBy { e -> ended(e.reason)?.let { it + process(e.processName) } }
            .mapNotNull { (what, l) -> what?.let { "$it ${times(l.size)}, last ${ago(l.maxOf { e -> e.timestamp }, now())}" } }
        return listOf("ended by Android in 14 days: ${list(ends)}", "database was reset: ${yesNo(c.dbHolder.wasReset.value)}") +
            StatusWords.problems(c.problems.entries.value, now()).ifEmpty { listOf("no errors noted") }
    }

    private fun process(name: String?) = when (name?.substringAfter(':', "")) { "alarm" -> " (alarms)"; "extract" -> " (AI)"; else -> "" }

    /** Null for the ordinary ways a process ends (an update, a permission change, Android tidying up). */
    private fun ended(reason: Int): String? = when (reason) {
        ApplicationExitInfo.REASON_CRASH, ApplicationExitInfo.REASON_CRASH_NATIVE -> "crashed"
        ApplicationExitInfo.REASON_ANR -> "froze"
        ApplicationExitInfo.REASON_LOW_MEMORY -> "out of memory"
        ApplicationExitInfo.REASON_EXCESSIVE_RESOURCE_USAGE -> "used too much"
        ApplicationExitInfo.REASON_USER_REQUESTED -> "stopped by hand"
        ApplicationExitInfo.REASON_FREEZER -> "stopped while frozen"
        ApplicationExitInfo.REASON_INITIALIZATION_FAILURE -> "couldn't start"
        else -> null
    }

    private fun utc(at: Long) = DateTimeFormatter.ofPattern("MMM d yyyy, HH:mm 'UTC'", Locale.US).format(Instant.ofEpochMilli(at).atOffset(ZoneOffset.UTC))

    private companion object {
        const val DAY = 24 * 60 * 60_000L
        const val CHECK_MS = 6_000L
    }
}
