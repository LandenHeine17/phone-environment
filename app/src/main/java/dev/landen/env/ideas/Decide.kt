package dev.landen.env.ideas

import dev.landen.env.notifications.model.Section
import dev.landen.env.todo.DateParser
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.ZonedDateTime

/** A calendar event already on the phone (any calendar, your main one included). */
data class ExistingEvent(
    val id: Long,
    val title: String,
    val begin: Long,
    val end: Long,
    val allDay: Boolean,
    val calendar: String?,
    val location: String?,
)

/** When it is, resolved by DateParser from the copied phrase. */
data class Resolved(val start: Long, val end: Long?, val hasTime: Boolean)

object Resolve {
    /** The model (or rules) copied [whenPhrase]; DateParser decides the time. Null = couldn't read it. */
    fun resolve(ext: Extraction, postTime: Long, kind: IdeaKind, zone: ZoneId): Resolved? {
        val phrase = ext.whenPhrase?.takeIf { it.isNotBlank() } ?: return null
        val posted = ZonedDateTime.ofInstant(Instant.ofEpochMilli(ext.saidAt ?: postTime), zone)
        val p = DateParser.parse(phrase, posted) ?: return null
        val start = p.at.toInstant().toEpochMilli()
        if (kind == IdeaKind.Task || !p.hasTime) return Resolved(start, null, p.hasTime)
        val endAt = ext.endPhrase?.let { DateParser.parse(it, p.at) }?.let { e ->
            p.at.toLocalDate().atTime(e.at.toLocalTime()).atZone(zone).toInstant().toEpochMilli()
        }?.takeIf { it > start && it - start <= 12 * HOUR }
        return Resolved(start, endAt ?: start + HOUR, true)
    }

    const val HOUR = 60 * 60_000L
}

object Dedupe {
    sealed interface Result {
        data object New : Result
        /** Same event; [newLocation] set when the message has a different place (offer "Update it"). */
        data class Same(val event: ExistingEvent, val newLocation: String?) : Result
        data class Clash(val event: ExistingEvent) : Result
    }

    private val stop = setOf("the", "and", "for", "with", "from", "this", "that", "our", "your", "plans", "event")

    fun keyWords(s: String): Set<String> =
        s.lowercase().split(Regex("[^\\p{L}\\p{N}]+")).filter { it.length >= 3 && it !in stop }.toSet()

    fun sameEvent(title: String, org: String?, start: Long, hasTime: Boolean, e: ExistingEvent): Boolean {
        val near = if (hasTime && !e.allDay) kotlin.math.abs(e.begin - start) <= 30 * 60_000L
        else dayOf(e) == IdeaTime.day(start, hasTime)
        if (!near) return false
        if (title.equals(e.title, ignoreCase = true)) return true
        if (org != null && e.title.contains(org, ignoreCase = true) && keyWords(title).intersect(keyWords(e.title)).isNotEmpty()) return true
        return keyWords(title).intersect(keyWords(e.title)).size >= 2
    }

    /** All-day events start at midnight UTC (Android's rule), everything else is on the phone's clock. */
    private fun dayOf(e: ExistingEvent): LocalDate =
        Instant.ofEpochMilli(e.begin).atZone(if (e.allDay) ZoneOffset.UTC else IdeaTime.phone()).toLocalDate()

    fun check(title: String, org: String?, r: Resolved, location: String?, existing: List<ExistingEvent>): Result {
        existing.firstOrNull { sameEvent(title, org, r.start, r.hasTime, it) }?.let { e ->
            val changed = location?.takeIf { l -> l.isNotBlank() && !l.equals(e.location ?: "", ignoreCase = true) && !(e.location ?: "").contains(l, ignoreCase = true) }
            return Result.Same(e, changed)
        }
        if (r.hasTime && r.end != null) {
            existing.firstOrNull { e ->
                !e.allDay && e.end > e.begin && e.begin < r.end && r.start < e.end &&
                    CalendarRules.FREE.none { CalendarRules.sameName(it, e.calendar ?: "") } &&
                    !CalendarRules.sameName("Deadlines", e.calendar ?: "")
            }?.let { return Result.Clash(it) }
        }
        return Result.New
    }
}

/** What to do with one candidate. */
data class Decision(val status: String, val reason: String?, val autoAdded: Boolean = false)

object Decide {
    const val AUTO_SCORE = 0.85
    const val KEEP_SCORE = 0.5

    /**
     * @param autoAddOn the Settings switch (off for the first week: everything goes to Review).
     * @param trusted the source has earned it (an official org or school email, or your answers in Review).
     */
    fun decide(
        input: IdeaInput,
        ext: Extraction,
        calendar: String,
        resolved: Resolved?,
        dedupe: Dedupe.Result,
        rules: CalendarRules,
        score: Double,
        autoAddOn: Boolean,
        trusted: Boolean,
        now: Long,
    ): Decision? {
        if (ext.kind == IdeaKind.None) return null
        val text = Prefilter.combined(input) + " " + ext.what + " " + (ext.org ?: "")
        if (rules.mentionsAlreadyThere(text)) return Decision(IdeaStatus.ALREADY, "PROTO meetings already land on your calendar as invites")
        val day = resolved?.let { IdeaTime.day(it.start, it.hasTime).dayOfWeek }
        if (rules.skipped(text, day)) return Decision(IdeaStatus.SKIPPED, "On your skip list")
        if (resolved != null && (resolved.end ?: resolved.start) < now) return null
        if (dedupe is Dedupe.Result.Same) {
            return if (dedupe.newLocation != null) Decision(IdeaStatus.REVIEW, "New place: ${dedupe.newLocation}")
            else Decision(IdeaStatus.ALREADY, "Already on ${dedupe.event.calendar ?: "your calendar"}")
        }
        if (score < KEEP_SCORE) return Decision(IdeaStatus.SKIPPED, "Not sure it's a plan")
        val suspicious = InjectionGuard.isSuspicious(Prefilter.combined(input))

        val askBecause = when {
            suspicious -> "The message reads like instructions, so it waits for you"
            input.fromShare -> "Shared to Phone Env"
            resolved == null -> ""
            ext.repeats -> "It repeats"
            calendar in CalendarRules.REVIEW_ONLY -> "Abby's classes only come from Review"
            ext.kind == IdeaKind.Event && !resolved.hasTime -> "No time given"
            ext.guessedTime -> "No AM or PM given, so the time is my guess"
            dedupe is Dedupe.Result.Clash -> "Clashes with ${dedupe.event.title}"
            ext.kind == IdeaKind.Event && ext.going == Going.Invited -> ""
            // Adding on its own is off, and to-dos always wait for you: nothing to explain.
            !autoAddOn || ext.kind == IdeaKind.Task -> ""
            score < AUTO_SCORE -> "Not sure enough to add on its own"
            !trusted -> "This chat hasn't earned auto-add yet"
            ext.kind == IdeaKind.Event && ext.going != Going.Yes && !official(input) -> "Not sure you're going"
            else -> null
        }
        return if (askBecause != null) Decision(IdeaStatus.REVIEW, askBecause.ifEmpty { null })
        else Decision(if (ext.kind == IdeaKind.Task) IdeaStatus.TASK else IdeaStatus.ADDED, null, autoAdded = true)
    }

    /** An email or update from school or a club (not a chat). */
    fun official(input: IdeaInput): Boolean = !input.isConversation && input.section in setOf(Section.School, Section.Clubs)
}
