package dev.landen.env.voice

import android.content.Context
import androidx.core.content.edit
import dev.landen.env.BuildConfig

/** How one "say something" ended. */
data class SpeechEnd(
    val how: How,
    /** Android's error number, 0 for none, [NO_ANSWER] when the recognizer said nothing at all. */
    val error: Int = 0,
    /** The recognizer on the phone, or the regular one. */
    val onDevice: Boolean = true,
) {
    enum class How(val words: String) {
        Heard("heard"),
        /** The recognizer finished with nothing, so the words it had shown along the way were used. */
        Kept("heard, saved from what it had so far"),
        Nothing("nothing heard"),
        Problem("a problem"),
    }

    companion object {
        const val NO_ANSWER = -1
        /** You stopped it, or left. */
        const val STOPPED = -2
    }
}

/** One recognizer's turn at listening. */
data class SpeechTry(
    val kind: VoiceInput.Kind,
    /** Its app, or "on-phone". */
    val who: String,
    val error: Int,
    /** From asking to "ready", -1 when it never was. */
    val readyMs: Long,
    val tookMs: Long,
    /** It heard something loud enough to be a voice; null when it doesn't say. */
    val loud: Boolean?,
    /** How many times it showed words along the way. */
    val shown: Int,
    /** There were words to use in the end. */
    val heard: Boolean,
)

private fun perBuild(context: Context, name: String) = context.applicationContext.getSharedPreferences(name, Context.MODE_PRIVATE).also {
    if (it.getInt("build", 0) != BuildConfig.VERSION_CODE) it.edit { clear(); putInt("build", BuildConfig.VERSION_CODE) }
}

/** What the on-phone recognizer is good for on this phone, so a mic doesn't find out again every time. A new build starts over. */
class PhoneEar(context: Context) {
    private val prefs = perBuild(context, "phone_ear")

    /** It has made words before. */
    val works: Boolean get() = prefs.getBoolean("works", false)
    /** Times in a row it came back without a word. */
    val misses: Int get() = prefs.getInt("misses", 0)
    /** It missed you, and the regular one then heard the same sentence. */
    val proven: Boolean get() = prefs.getBoolean("proven", false)
    /** The regular recognizer goes first. */
    val skip: Boolean get() = proven || misses >= if (works) 4 else 2

    fun heard() = prefs.edit { putBoolean("works", true); putInt("misses", 0); putBoolean("proven", false) }
    fun missed() = prefs.edit { putInt("misses", misses + 1) }
    fun otherHeard() = prefs.edit { putBoolean("proven", true) }
}

/**
 * Whether the mic in Feedback listens here or opens Android's voice box. Listening here doesn't work on
 * every phone, and then one tap should still be enough. A new build gets a fresh chance.
 */
class MicWay(context: Context) {
    private val prefs = perBuild(context, "mic_way")
    private var missed: Int
        get() = prefs.getInt("missed", 0)
        set(v) = prefs.edit { putInt("missed", v) }

    /** It has missed you twice in a row here, and the voice box did hear you: go straight there. */
    val box: Boolean get() = missed >= ENOUGH && prefs.getBoolean("box", false)

    fun heardHere() = prefs.edit { putBoolean("works", true); putInt("missed", 0); putBoolean("box", false) }

    /** Nothing came of listening here. True when the voice box should open by itself now. */
    fun missedHere(): Boolean {
        missed++
        return !prefs.getBoolean("works", false) || missed >= ENOUGH
    }

    fun heardByBox() { if (missed > 0) prefs.edit { putBoolean("box", true) } }

    private companion object { const val ENOUGH = 2 }
}

/** Counts how listening ends, for Share status. Never what was said. */
class SpeechLog(context: Context) {
    data class Entry(val counts: Map<SpeechEnd.How, Int>, val last: SpeechEnd, val at: Long)

    private val prefs = context.applicationContext.getSharedPreferences("speech_log", Context.MODE_PRIVATE)

    @Synchronized
    fun add(kind: VoiceInput.Kind, end: SpeechEnd, now: Long = System.currentTimeMillis()) {
        val counts = get(kind)?.counts.orEmpty()
        val next = SpeechEnd.How.entries.joinToString(",") { "${(counts[it] ?: 0) + if (it == end.how) 1 else 0}" }
        prefs.edit { putString(kind.name, "$next|${end.how.name},${end.error},${end.onDevice},$now") }
    }

    /** The last few turns of any mic, newest first: what to go by when it doesn't work. */
    @Synchronized
    fun add(t: SpeechTry) = prefs.edit {
        val line = listOf(t.kind.name, t.error, t.readyMs, t.tookMs, t.loud ?: "-", t.shown, t.heard, t.who.replace('\n', ' ')).joinToString(",")
        putString(TRIES, (listOf(line) + prefs.getString(TRIES, null).orEmpty().lines().filter { it.isNotEmpty() }).take(MOST).joinToString("\n"))
    }

    fun tries(): List<SpeechTry> = prefs.getString(TRIES, null).orEmpty().lines().mapNotNull { l ->
        runCatching {
            val p = l.split(',', limit = 8)
            SpeechTry(VoiceInput.Kind.valueOf(p[0]), p[7], p[1].toInt(), p[2].toLong(), p[3].toLong(), p[4].toBooleanStrictOrNull(), p[5].toInt(), p[6].toBooleanStrict())
        }.getOrNull()
    }

    private companion object {
        const val TRIES = "tries"
        const val MOST = 6
    }

    fun get(kind: VoiceInput.Kind): Entry? = runCatching {
        val (counts, last) = (prefs.getString(kind.name, null) ?: return null).split('|')
        val l = last.split(',')
        Entry(
            SpeechEnd.How.entries.zip(counts.split(',').map { it.toInt() }).toMap(),
            SpeechEnd(SpeechEnd.How.valueOf(l[0]), l[1].toInt(), l[2].toBooleanStrict()), l[3].toLong(),
        )
    }.getOrNull()
}
