package dev.landen.env.alarms

import org.json.JSONArray
import org.json.JSONObject
import java.security.MessageDigest

/** Something you have to do before an alarm stops. */
data class Challenge(
    val kind: Kind,
    /** 0 easy, 1 medium, 2 hard. */
    val level: Int = 1,
    /** Problems, shakes or push-ups. */
    val count: Int = kind.usual,
    /** Scan: which saved code. */
    val code: Int = 0,
) {
    enum class Kind(val title: String, val usual: Int, val most: Int) {
        Math("Math", 3, 20),
        Shake("Shake", 40, 200),
        Scan("Scan a code", 1, 1),
        PushUps("Push-ups", 10, 50);

        val needsCamera: Boolean get() = this == Scan || this == PushUps
    }

    fun toJson(): JSONObject = JSONObject().put("kind", kind.name).put("level", level).put("count", count).put("code", code)

    companion object {
        /** What you get when one can't be done (no camera, no permission, a sore wrist): math always works. */
        val INSTEAD = Challenge(Kind.Math, level = 1, count = 10)

        fun fromJson(o: JSONObject): Challenge? {
            val kind = Kind.entries.firstOrNull { it.name == o.optString("kind") } ?: return null
            return Challenge(kind, o.optInt("level", 1).coerceIn(0, 2), o.optInt("count", kind.usual).coerceIn(1, kind.most), o.optInt("code"))
        }
    }
}

/** A barcode or QR code you scanned beforehand. Only a fingerprint of what's in it is kept, since a QR code can hold anything (a Wi-Fi password). */
data class SavedCode(val id: Int, val name: String, val print: String) {
    fun toJson(): JSONObject = JSONObject().put("id", id).put("name", name).put("print", print)

    companion object {
        fun fromJson(o: JSONObject): SavedCode? {
            val id = o.optInt("id")
            val print = o.optString("print")
            return if (id <= 0 || print.length != 64) null else SavedCode(id, o.optString("name").take(40).ifBlank { "Code" }, print)
        }

        /** The same product code can be read as 12 digits or as 13 with a zero in front, so leading zeros don't count. */
        fun print(raw: String): String {
            val t = raw.trim().let { r -> if (r.isNotEmpty() && r.all(Char::isDigit)) r.trimStart('0') else r }
            return MessageDigest.getInstance("SHA-256").digest(t.toByteArray()).joinToString("") { "%02x".format(it) }
        }
    }
}

data class Alarm(
    val id: Int,
    val hour: Int,
    val minute: Int,
    /** 1 = Monday … 7 = Sunday. Empty = once. */
    val days: Set<Int> = emptySet(),
    val label: String = "",
    val on: Boolean = true,
    /** Once: the day it rings (days since 1970). */
    val onceDay: Long = 0,
    /** Repeating: this day is skipped. */
    val skipDay: Long = 0,
    /** One of [Sounds.BUILT_IN], or [Sounds.OWN] plus the name of a copied file. */
    val sound: String = Sounds.DEFAULT,
    /** What to call a copied sound. */
    val soundName: String = "",
    /** Percent of the loudest the phone's alarm volume goes. */
    val volume: Int = 80,
    /** Seconds until it's at that volume. 0 = right away. */
    val ramp: Int = 30,
    val vibrate: Boolean = true,
    /** Minutes. 0 = no snooze. */
    val snooze: Int = 5,
    /** 0 = as often as you like. */
    val snoozes: Int = 3,
    val challenges: List<Challenge> = emptyList(),
) {
    val repeats: Boolean get() = days.isNotEmpty()

    fun toJson(): JSONObject = JSONObject()
        .put("id", id).put("hour", hour).put("minute", minute).put("days", JSONArray(days.sorted())).put("label", label).put("on", on)
        .put("onceDay", onceDay).put("skipDay", skipDay).put("sound", sound).put("soundName", soundName).put("volume", volume).put("ramp", ramp)
        .put("vibrate", vibrate).put("snooze", snooze).put("snoozes", snoozes)
        .put("challenges", JSONArray().apply { challenges.forEach { put(it.toJson()) } })

    companion object {
        const val LABEL_MAX = 60

        fun fromJson(o: JSONObject): Alarm? {
            val id = o.optInt("id")
            val hour = o.optInt("hour", -1)
            val minute = o.optInt("minute", -1)
            if (id <= 0 || hour !in 0..23 || minute !in 0..59) return null
            return Alarm(
                id = id, hour = hour, minute = minute,
                days = o.optJSONArray("days").ints().filter { it in 1..7 }.toSet(),
                label = o.optString("label").take(LABEL_MAX),
                on = o.optBoolean("on", true),
                onceDay = o.optLong("onceDay"), skipDay = o.optLong("skipDay"),
                sound = o.optString("sound").ifBlank { Sounds.DEFAULT }, soundName = o.optString("soundName").take(80),
                volume = o.optInt("volume", 80).coerceIn(10, 100),
                ramp = o.optInt("ramp", 30).coerceIn(0, 120),
                vibrate = o.optBoolean("vibrate", true),
                snooze = o.optInt("snooze", 5).coerceIn(0, 60), snoozes = o.optInt("snoozes", 3).coerceIn(0, 20),
                challenges = o.optJSONArray("challenges").objects().mapNotNull { Challenge.fromJson(it) }.take(5),
            )
        }
    }
}

internal fun JSONArray?.objects(): List<JSONObject> = if (this == null) emptyList() else (0 until length()).mapNotNull { optJSONObject(it) }
internal fun JSONArray?.ints(): List<Int> = if (this == null) emptyList() else (0 until length()).map { optInt(it) }
