package dev.landen.env.ideas

import dev.landen.env.data.CalendarIdeaEntity
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/** How Review asks: one question per card, worded the way you'd say it. Plain Kotlin, tested. */
object ReviewText {
    fun whenText(start: Long?, hasTime: Boolean, now: Long, zone: ZoneId = ZoneId.of(CalendarRules.ZONE), is24h: Boolean = false): String? {
        start ?: return null
        val at = Instant.ofEpochMilli(start).atZone(zone)
        val today = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
        val d = at.toLocalDate()
        val day = when {
            d == today -> "today"
            d == today.plusDays(1) -> "tomorrow"
            d.isBefore(today.plusDays(7)) && d.isAfter(today) -> at.format(DateTimeFormatter.ofPattern("EEE", Locale.US))
            else -> at.format(DateTimeFormatter.ofPattern("EEE MMM d", Locale.US))
        }
        if (!hasTime) return day
        val time = at.format(DateTimeFormatter.ofPattern(if (is24h) "HH:mm" else "h:mm a", Locale.US)).replace(":00 ", " ")
        return "$day at $time"
    }

    fun question(i: CalendarIdeaEntity, now: Long, zone: ZoneId = ZoneId.of(CalendarRules.ZONE), is24h: Boolean = false, terms: List<Term> = Repeats.DEFAULT_TERMS): String {
        val w = whenText(i.startAt, i.hasTime, now, zone, is24h)
        val reason = i.reason.orEmpty()
        return when {
            i.kind == IdeasRepository.KIND_TASK -> "Add \u201c${i.title}\u201d as a task${w?.let { " due $it" } ?: ""}?"
            reason.startsWith("New place") -> "${i.title} has a new place: ${i.location}. Update it?"
            w == null -> "Should I add ${i.title}? I couldn't read the date."
            i.repeats && i.hasTime && i.startAt != null -> Repeats.rule(i.startAt, terms, zone)?.let { r ->
                val first = whenText(r.firstStart, true, now, zone, is24h)
                "Should I add ${i.title} every week, starting $first? ${r.describe(zone)}."
            } ?: "Should I add ${i.title}, $w? It repeats, but no school term is saved after it, so it goes in once."
            i.repeats -> "Should I add ${i.title}, repeating, starting $w?"
            !i.hasTime -> "Should I add ${i.title} on $w? No time was given."
            reason.startsWith("Clashes with ") -> "Should I add ${i.title}, $w? It clashes with ${reason.removePrefix("Clashes with ")}."
            i.going == "invited" -> "Are you going to ${i.title}, $w?"
            else -> "Should I add ${i.title}, $w?"
        }
    }

    /** Cards for an event in the next 24 hours sit on top; then by date; no date last. */
    fun order(ideas: List<CalendarIdeaEntity>, now: Long): List<CalendarIdeaEntity> =
        ideas.sortedWith(compareBy<CalendarIdeaEntity>({ if (it.startAt != null && it.startAt - now in 0..24 * 3_600_000L) 0 else 1 }, { it.startAt ?: Long.MAX_VALUE }, { -it.createdAt }))

    fun isToday(start: Long?, now: Long, zone: ZoneId = ZoneId.of(CalendarRules.ZONE)): Boolean =
        start != null && Instant.ofEpochMilli(start).atZone(zone).toLocalDate() == LocalDate.ofInstant(Instant.ofEpochMilli(now), zone)
}
