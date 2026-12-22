package dev.landen.env.ideas

import dev.landen.env.notifications.model.Section

/**
 * M12 calendar ideas: turning messages into calendar events and tasks. Everything in this package
 * except [CalendarWriter] and [IdeasRepository] is plain Kotlin, so it's unit tested with samples.
 *
 * One-way pipeline, and most messages stop at step 1:
 *   1. [Prefilter]  cheap rules inside the listener: no date/time phrase or event word = stop.
 *   2. [RuleExtractor] (and from M13 the on-phone model) pulls out the facts, never the time.
 *   3. DateParser turns the copied date phrase into a real time.
 *   4. [CalendarRules] picks the calendar and the name.
 *   5. [Dedupe] against Android's calendar, then [Decide]: ask in Review, add, or drop.
 */

/** One message (or email, or shared text) that might hold a plan. Already redacted. */
data class IdeaInput(
    val packageName: String,
    val appLabel: String,
    val section: Section,
    /** Who wrote it (chat sender or email sender). */
    val sender: String?,
    /** Email subject, or the chat's name. */
    val title: String?,
    val text: String,
    val postTime: Long,
    val isConversation: Boolean,
    val isGroup: Boolean = false,
    val isSelf: Boolean = false,
    val hadCode: Boolean = false,
    /** The Feed row's thread key (for "Don't scan this chat"), null for shared text. */
    val threadKey: String? = null,
    val feedItemId: Long? = null,
    /** Came from "Share to Phone Env": may only ever create Review cards. */
    val fromShare: Boolean = false,
) {
    /** One key per chat/email sender, for learning and "Never from this chat". */
    val sourceKey: String get() = threadKey ?: "$packageName|${(title ?: sender ?: "").lowercase()}"
}

enum class IdeaKind { Event, Task, None;
    companion object { fun parse(s: String?): IdeaKind = entries.firstOrNull { it.name.equals(s, true) } ?: None }
}

/** How sure we are you're going. */
enum class Going { Yes, Invited, Unknown;
    companion object { fun parse(s: String?): Going = entries.firstOrNull { it.name.equals(s, true) } ?: Unknown }
}

/**
 * The facts, as the rules or the model pulled them out. [whenPhrase] is the words copied from the
 * message ("Sat 10am"); DateParser decides the real time, so a model slip can't invent one.
 */
data class Extraction(
    val kind: IdeaKind,
    /** What it is, a few words: "Workday", "Team Meeting", "Bring robot parts list". */
    val what: String,
    /** The org or course if known: "Lunabotics", "FLL", "MATH 314". */
    val org: String? = null,
    val whenPhrase: String? = null,
    /** End time words if given ("till 12", "10-12"). */
    val endPhrase: String? = null,
    val where: String? = null,
    val going: Going = Going.Unknown,
    val repeats: Boolean = false,
    val bring: String? = null,
    /** 0..1 */
    val confidence: Double = 0.5,
    /** True when the model (not only the rules) read it. */
    val byModel: Boolean = false,
)

object IdeaStatus {
    /** Waiting in Review for your answer. */
    const val REVIEW = "review"
    /** Written to your calendar (by you, or automatically from M14). */
    const val ADDED = "added"
    /** Sent to To-do / Google Tasks. */
    const val TASK = "task"
    /** Under the score bar or on the skip list: kept a week in "Skipped". */
    const val SKIPPED = "skipped"
    /** Already on your calendar (or a PROTO meeting, whose invites land there anyway). */
    const val ALREADY = "already"
    const val NOT_GOING = "notgoing"
    /** Its time passed while waiting. */
    const val EXPIRED = "expired"
}

/** What happened when an event was written. */
sealed interface WriteResult {
    data class Added(val eventId: Long) : WriteResult
    data class Failed(val why: String) : WriteResult
}

/** Android's calendar, behind an interface so the pipeline is tested without a phone. */
interface CalendarAccess {
    fun canWrite(): Boolean
    /** Events from [from] to [to] on every calendar on the phone. */
    fun around(from: Long, to: Long): List<ExistingEvent>
    /** [repeat]: a weekly series (repeating plans approved in Review), or null for one event. */
    fun add(calendar: String, title: String, start: Long, end: Long?, allDay: Boolean, location: String?, description: String?, repeat: RepeatRule? = null): WriteResult
    fun updateLocation(eventId: Long, calendarName: String?, location: String): Boolean
    fun delete(eventId: Long): Boolean
}

/** The one line of a message that may go in an event's notes (only with "Include the message line" on). */
object MessageLine {
    const val MAX = 120

    /** The first non-empty line, trimmed to [MAX] characters, or null. Codes were already swapped out. */
    fun of(text: String?): String? {
        val line = text?.lines()?.map { it.trim() }?.firstOrNull { it.isNotEmpty() } ?: return null
        return if (line.length <= MAX) line else line.take(MAX - 1).trimEnd() + "\u2026"
    }
}
