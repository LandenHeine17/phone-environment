package dev.landen.env.backup

import dev.landen.env.alarms.Alarm
import dev.landen.env.alarms.SavedCode
import dev.landen.env.feedback.FeedbackEntry
import dev.landen.env.feedback.FeedbackFormat
import dev.landen.env.ideas.Taste
import dev.landen.env.looks.ModeLook
import dev.landen.env.looks.ModeLookCodec
import dev.landen.env.looks.ScreenPictures
import dev.landen.env.modes.HomeCard
import dev.landen.env.modes.Mode
import dev.landen.env.modes.Rule
import dev.landen.env.modes.RuleType
import dev.landen.env.notifications.model.LearnAction
import dev.landen.env.notifications.model.LearnScope
import dev.landen.env.notifications.model.LearnedRule
import dev.landen.env.notifications.model.Section
import dev.landen.env.rooms.Note
import org.json.JSONArray
import org.json.JSONObject

/** A to-do you typed yourself (the only kind that goes in a backup). */
data class BackupTodo(
    val title: String,
    val dueAt: Long?,
    val hasTime: Boolean,
    val done: Boolean,
    val createdAt: Long,
    val doneAt: Long?,
)

data class Backup(
    val modes: List<Mode>,
    val rules: List<Rule>,
    val todos: List<BackupTodo>,
    /** Your feedback notes (added in version 2; empty when restoring a version 1 file). */
    val feedback: List<FeedbackEntry> = emptyList(),
    /** What the Feed learned from your long-presses (version 3; keywords, sender and app only, never notification text). */
    val learned: List<LearnedRule> = emptyList(),
    /** Where your rooms sit on the Home map (version 4; null in older files). */
    val roomLayout: String? = null,
    /** The one page of notes from before Dec 23 (versions 4 to 7). */
    val notesPage: String? = null,
    /** The Apps room's grid (version 5; null in older files). Widgets only come back on the same install. */
    val appGrid: String? = null,
    /** How each mode looks, by the mode's id in this file (version 6; empty in older files). Photos stay on the phone. */
    val looks: Map<Long, ModeLook> = emptyMap(),
    /** Home's background, one for every mode (version 7; null in older files). Photos stay on the phone. */
    val background: ModeLook? = null,
    /** Your notes, without the ones you deleted (version 8; empty in older files). */
    val notes: List<Note> = emptyList(),
    /** Which other screens show a picture (version 8; null in older files). Photos stay on the phone. */
    val screens: ScreenPictures? = null,
    /** Apps whose "still running" notification stays out of Samsung's bar (version 8; null in older files). */
    val panelHidden: Set<String>? = null,
    /** Your alarms and the codes they scan (version 9; empty in older files). A sound of your own stays on the phone. */
    val alarms: List<Alarm> = emptyList(),
    val codes: List<SavedCode> = emptyList(),
    /** What you explained by holding a Review card: your own words (version 10; empty in older files). */
    val tastes: List<Taste> = emptyList(),
)

/**
 * The backup file: modes, their rules, to-dos you typed yourself, your feedback notes and what the Feed learned
 * (keywords, a sender's name and the app; no notification text), and what you explained in Review in your own words.
 * Nothing else from notifications goes in it (no Feed, no suggestions, nothing added from a notification), because the file
 * is something you can move off the phone.
 */
object BackupFormat {
    const val VERSION = 10

    fun encode(b: Backup, now: Long): String {
        val o = JSONObject()
        o.put("app", "phone-env")
        o.put("version", VERSION)
        o.put("exportedAt", now)
        o.put("modes", JSONArray().apply {
            b.modes.forEach { m ->
                put(JSONObject().apply {
                    put("id", m.id)
                    put("name", m.name)
                    put("accent", m.accent)
                    put("priority", m.priority)
                    put("pinnedApps", m.pinnedApps?.let { JSONArray(it) } ?: JSONObject.NULL)
                    put("hiddenApps", JSONArray(m.hiddenApps.toList()))
                    put("breakthrough", JSONArray(m.breakthrough.map { it.name }))
                    put("cards", JSONArray(m.cards.map { it.name }))
                    put("isDefault", m.isDefault)
                    put("sortOrder", m.sortOrder)
                    b.looks[m.id]?.let { put("look", ModeLookCodec.encode(it)) }
                })
            }
        })
        o.put("rules", JSONArray().apply {
            b.rules.forEach { r ->
                put(JSONObject().apply {
                    put("modeId", r.modeId)
                    put("type", r.type.name)
                    put("enabled", r.enabled)
                    put("days", JSONArray(r.days.sorted()))
                    put("startMinute", r.startMinute)
                    put("endMinute", r.endMinute)
                    put("text", r.text ?: JSONObject.NULL)
                    put("calendarId", r.calendarId ?: JSONObject.NULL)
                    put("lat", r.lat ?: JSONObject.NULL)
                    put("lon", r.lon ?: JSONObject.NULL)
                    put("radiusMeters", r.radiusMeters)
                })
            }
        })
        o.put("todos", JSONArray().apply {
            b.todos.forEach { t ->
                put(JSONObject().apply {
                    put("title", t.title)
                    put("dueAt", t.dueAt ?: JSONObject.NULL)
                    put("hasTime", t.hasTime)
                    put("done", t.done)
                    put("createdAt", t.createdAt)
                    put("doneAt", t.doneAt ?: JSONObject.NULL)
                })
            }
        })
        o.put("feedback", JSONArray().apply { b.feedback.forEach { put(FeedbackFormat.toJson(it)) } })
        o.put("learned", JSONArray().apply {
            b.learned.forEach { r ->
                put(JSONObject().apply {
                    put("id", r.id)
                    put("packageName", r.packageName)
                    put("appLabel", r.appLabel)
                    put("scope", r.scope.name)
                    put("sender", r.sender ?: JSONObject.NULL)
                    put("keywords", JSONArray(r.keywords))
                    put("action", r.action.name)
                    put("createdAt", r.createdAt)
                    if (r.notMessages) put("notMessages", true)
                })
            }
        })
        b.roomLayout?.let { o.put("roomLayout", it) }
        if (b.notes.isNotEmpty()) o.put("noteList", JSONArray().apply { b.notes.forEach { put(it.toJson()) } })
        b.screens?.let { o.put("screens", it.encode()) }
        b.appGrid?.takeIf { it.isNotBlank() }?.let { o.put("appGrid", it) }
        b.background?.let { o.put("background", ModeLookCodec.encode(it)) }
        b.panelHidden?.let { o.put("panelHidden", JSONArray(it.sorted())) }
        if (b.alarms.isNotEmpty()) o.put("alarms", JSONArray().apply { b.alarms.forEach { put(it.toJson()) } })
        if (b.tastes.isNotEmpty()) o.put("tastes", JSONArray().apply { b.tastes.forEach { put(it.toJson()) } })
        if (b.codes.isNotEmpty()) o.put("alarmCodes", JSONArray().apply { b.codes.forEach { put(it.toJson()) } })
        return o.toString(2)
    }

    /** Throws IllegalArgumentException with a plain-language message when the file isn't usable. */
    fun decode(text: String): Backup {
        val o = runCatching { JSONObject(text) }.getOrElse { throw IllegalArgumentException("That file isn't a Phone Env backup.") }
        if (o.optString("app") != "phone-env") throw IllegalArgumentException("That file isn't a Phone Env backup.")
        val version = o.optInt("version", 0)
        if (version < 1 || version > VERSION) throw IllegalArgumentException("That backup is from a newer version of Phone Env. Update first.")

        val modes = o.optJSONArray("modes").objects().mapNotNull { m ->
            val name = m.optString("name").trim().take(30)
            if (name.isEmpty()) return@mapNotNull null
            Mode(
                id = m.optLong("id"),
                name = name,
                accent = m.optLong("accent", 0xFF8AB4F8),
                priority = m.optInt("priority").coerceIn(0, 100),
                pinnedApps = if (m.isNull("pinnedApps")) null else m.optJSONArray("pinnedApps").strings(),
                hiddenApps = m.optJSONArray("hiddenApps").strings().toSet(),
                breakthrough = m.optJSONArray("breakthrough").strings().mapNotNull { Section.parse(it) }.toSet(),
                cards = m.optJSONArray("cards").strings().mapNotNull { n -> HomeCard.entries.firstOrNull { it.name == n } }.distinct(),
                isDefault = m.optBoolean("isDefault"),
                sortOrder = m.optInt("sortOrder"),
            )
        }
        if (modes.isEmpty()) throw IllegalArgumentException("That backup has no modes in it.")
        val modeIds = modes.map { it.id }.toSet()
        val looks = o.optJSONArray("modes").objects()
            .mapNotNull { m -> ModeLookCodec.decode(m.optString("look").take(100))?.let { m.optLong("id") to it } }
            .filter { it.first in modeIds }.toMap()

        val rules = o.optJSONArray("rules").objects().mapNotNull { r ->
            val type = RuleType.entries.firstOrNull { it.name == r.optString("type") } ?: return@mapNotNull null
            val modeId = r.optLong("modeId")
            if (modeId !in modeIds) return@mapNotNull null
            Rule(
                id = 0,
                modeId = modeId,
                type = type,
                enabled = r.optBoolean("enabled", true),
                days = r.optJSONArray("days").ints().filter { it in 1..7 }.toSet(),
                startMinute = r.optInt("startMinute").coerceIn(0, 1439),
                endMinute = r.optInt("endMinute").coerceIn(0, 1440),
                text = if (r.isNull("text")) null else r.optString("text").take(300),
                calendarId = if (r.isNull("calendarId") || !r.has("calendarId")) null else r.optLong("calendarId"),
                lat = if (r.isNull("lat") || !r.has("lat")) null else r.optDouble("lat"),
                lon = if (r.isNull("lon") || !r.has("lon")) null else r.optDouble("lon"),
                radiusMeters = r.optInt("radiusMeters", 200).coerceIn(50, 5000),
            )
        }

        val todos = o.optJSONArray("todos").objects().mapNotNull { t ->
            val title = t.optString("title").trim().take(200)
            if (title.isEmpty()) return@mapNotNull null
            BackupTodo(
                title = title,
                dueAt = if (t.isNull("dueAt") || !t.has("dueAt")) null else t.optLong("dueAt"),
                hasTime = t.optBoolean("hasTime"),
                done = t.optBoolean("done"),
                createdAt = t.optLong("createdAt"),
                doneAt = if (t.isNull("doneAt") || !t.has("doneAt")) null else t.optLong("doneAt"),
            )
        }
        val feedback = o.optJSONArray("feedback").objects().mapNotNull { FeedbackFormat.fromJson(it) }
        val learned = o.optJSONArray("learned").objects().mapNotNull { r ->
            val scope = LearnScope.parse(r.optString("scope")) ?: return@mapNotNull null
            val action = LearnAction.parse(r.optString("action")) ?: return@mapNotNull null
            val pkg = r.optString("packageName").trim().takeIf { it.isNotEmpty() } ?: return@mapNotNull null
            val keywords = r.optJSONArray("keywords").strings().map { it.trim().lowercase().take(40) }.filter { it.isNotEmpty() }.take(8)
            val sender = if (r.isNull("sender") || !r.has("sender")) null else r.optString("sender").trim().take(100).ifEmpty { null }
            if (scope == LearnScope.Kind && keywords.isEmpty()) return@mapNotNull null
            if (scope == LearnScope.Sender && sender == null) return@mapNotNull null
            LearnedRule(
                id = r.optString("id").ifBlank { "r${pkg.hashCode()}${r.optLong("createdAt")}" },
                packageName = pkg,
                appLabel = r.optString("appLabel").trim().take(60).ifEmpty { pkg.substringAfterLast('.') },
                scope = scope,
                sender = sender,
                keywords = keywords,
                action = action,
                createdAt = r.optLong("createdAt"),
                notMessages = r.optBoolean("notMessages"),
            )
        }
        val roomLayout = if (o.has("roomLayout") && !o.isNull("roomLayout")) {
            dev.landen.env.plane.RoomLayout.decode(o.optString("roomLayout").take(500)).encode()
        } else null
        val notesPage = if (o.has("notes") && !o.isNull("notes")) o.optString("notes").take(50_000).ifBlank { null } else null
        val appGrid = if (o.has("appGrid") && !o.isNull("appGrid")) {
            dev.landen.env.rooms.AppGrid.decode(o.optString("appGrid").take(40_000)).encode().ifBlank { null }
        } else null
        val background = if (o.isNull("background")) null else ModeLookCodec.decode(o.optString("background"))
        val notes = o.optJSONArray("noteList").objects().mapNotNull { Note.fromJson(it) }
        val screens = if (o.isNull("screens")) null else ScreenPictures.decode(o.optString("screens"))
        val panelHidden = if (o.has("panelHidden")) o.optJSONArray("panelHidden").strings().map { it.take(200) }.toSet() else null
        val alarms = o.optJSONArray("alarms").objects().mapNotNull { Alarm.fromJson(it) }.take(100)
        val codes = o.optJSONArray("alarmCodes").objects().mapNotNull { SavedCode.fromJson(it) }.take(100)
        val tastes = o.optJSONArray("tastes").objects().mapNotNull { Taste.fromJson(it) }.take(100)
        return Backup(modes, rules, todos, feedback, learned, roomLayout, notesPage, appGrid, looks, background, notes = notes, screens = screens, panelHidden = panelHidden, alarms = alarms, codes = codes, tastes = tastes)
    }

    private fun JSONArray?.objects(): List<JSONObject> =
        if (this == null) emptyList() else (0 until length()).mapNotNull { optJSONObject(it) }

    private fun JSONArray?.strings(): List<String> =
        if (this == null) emptyList() else (0 until length()).mapNotNull { optString(it).takeIf { s -> s.isNotBlank() } }

    private fun JSONArray?.ints(): List<Int> =
        if (this == null) emptyList() else (0 until length()).map { optInt(it) }
}
