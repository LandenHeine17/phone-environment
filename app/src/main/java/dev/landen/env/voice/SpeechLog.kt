package dev.landen.env.voice

import android.content.Context
import androidx.core.content.edit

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

    companion object { const val NO_ANSWER = -1 }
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

    fun get(kind: VoiceInput.Kind): Entry? = runCatching {
        val (counts, last) = (prefs.getString(kind.name, null) ?: return null).split('|')
        val l = last.split(',')
        Entry(
            SpeechEnd.How.entries.zip(counts.split(',').map { it.toInt() }).toMap(),
            SpeechEnd(SpeechEnd.How.valueOf(l[0]), l[1].toInt(), l[2].toBooleanStrict()), l[3].toLong(),
        )
    }.getOrNull()
}
