package dev.landen.env.todo

import java.time.Instant
import java.time.ZoneId
import java.time.ZonedDateTime

/** A due date Canvas announced: it goes straight on the list, no question asked. */
data class CanvasDue(val title: String, val dueAt: Long, val hasTime: Boolean, val datePhrase: String)

object TodoDetector {
    const val CANVAS = "com.instructure.candroid"
    private val due = Regex("(?i)\\b(due|deadline|submit|submission|turn in|hand in)\\b")

    /** "CSCE 156: Assignment 5 is due Dec 19 at 11:59 PM", or null. Grades and announcements aren't due. */
    fun canvas(course: String?, text: String, postTime: Long, zone: ZoneId = ZoneId.systemDefault()): CanvasDue? {
        val full = listOfNotNull(course?.trim(), text.trim()).filter { it.isNotEmpty() }.joinToString("\n")
        if (!due.containsMatchIn(full)) return null
        val date = DateParser.parse(full, ZonedDateTime.ofInstant(Instant.ofEpochMilli(postTime), zone)) ?: return null
        val at = date.at.toInstant().toEpochMilli()
        if (at < postTime - 24 * 3600_000L) return null
        val line = text.split(Regex("(?<=[.!?])\\s+|\\n+")).firstOrNull { due.containsMatchIn(it) } ?: text
        val name = course?.trim().orEmpty()
        val title = (if (name.isEmpty() || due.containsMatchIn(name)) name.ifEmpty { line } else "$name: $line").replace(Regex("\\s+"), " ").trim().trimEnd('.')
        return CanvasDue(if (title.length <= 90) title else title.take(87).trimEnd() + "…", at, date.hasTime, date.phrase)
    }
}

/**
 * What you taught the old Suggested list by dropping things (before December 31): the same app and the
 * same word three times. Still kept: a to-do it would have held back is held back now too.
 */
object TodoLearning {
    fun isMuted(accepted: Int, dismissed: Int): Boolean = dismissed >= 3 && dismissed > accepted * 2

    private val old = listOf(
        "due", "deadline", "submit", "submission", "turn in", "hand in", "rsvp", "sign up", "signup",
        "register", "fill out", "permission slip", "don't forget", "dont forget", "do not forget",
        "remember to", "required", "mandatory",
        "complete the", "assignment", "homework", "hw", "quiz", "exam", "midterm", "final", "lab report", "project",
        "reminder", "make sure", "payment", "pay", "apply", "application", "registration", "turned in",
        "bring", "can you", "could you", "would you", "will you", "can u", "could u", "need you to", "please",
        "pls", "plz", "pick up", "drop off", "send me", "send it", "email me", "call me", "text me", "meet",
        "meeting", "practice", "rehearsal", "show up", "be there", "come to", "buy", "get the", "grab", "need to",
        "have to", "gotta", "should", "schedule", "appointment",
    ).map { it to Regex("(?i)(?<![\\p{L}\\p{N}])" + Regex.escape(it) + "(?![\\p{L}\\p{N}])") }

    /** The key the old list would have counted this message under. */
    fun key(packageName: String, text: String): String? =
        old.firstOrNull { it.second.containsMatchIn(text.replace('’', '\'')) }?.let { "$packageName|${it.first}" }
}
