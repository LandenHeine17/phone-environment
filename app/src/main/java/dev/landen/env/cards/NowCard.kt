package dev.landen.env.cards

import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset

/** One calendar event instance, plain Kotlin so the Now-card logic is unit tested. */
data class CalendarEvent(
    val id: Long,
    val title: String,
    val begin: Long,
    val end: Long,
    val allDay: Boolean,
    val calendarId: Long,
    val calendarName: String?,
    val location: String?,
    /** Its color in the calendar (0xAARRGGBB), if it has one. */
    val color: Int? = null,
)

/** What the Now card shows. Priorities are a starting point (your call). */
data class NowCard(
    /** "Now", "Next", "Tomorrow" ... */
    val label: String,
    val title: String,
    /** "ends in 25 min", "in 10 min", "at 3:30 PM" */
    val detail: String,
    val location: String?,
    /** Nearest deadline (zero-length or "due" events), e.g. from your Canvas sync calendar. */
    val deadline: String?,
    /** All-day events today. */
    val today: List<String>,
    /** The event the title is about, so a tap can open it. Null when the card is about the whole day. */
    val event: CalendarEvent? = null,
)

object NowCardLogic {

    private val dueWord = Regex("(?i)\\b(due|deadline|submit)\\b")

    fun isDeadline(e: CalendarEvent): Boolean =
        !e.allDay && (e.end - e.begin <= 60_000L || dueWord.containsMatchIn(e.title))

    /** All-day events are stored as UTC midnights; turn them into local dates. */
    fun allDayDate(e: CalendarEvent): LocalDate = Instant.ofEpochMilli(e.begin).atZone(ZoneOffset.UTC).toLocalDate()

    fun pick(
        events: List<CalendarEvent>,
        now: Long,
        zone: ZoneId,
        timeFormatter: (Long) -> String,
    ): NowCard? {
        val today = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
        val allDayToday = events.filter { it.allDay && allDayDate(it) == today }.map { it.title }
        val timed = events.filter { !it.allDay && !isDeadline(it) && it.end > now }.sortedBy { it.begin }
        val deadlines = events.filter { isDeadline(it) && it.begin >= now }.sortedBy { it.begin }

        val deadline = deadlines.firstOrNull { it.begin - now <= Duration.ofDays(3).toMillis() }?.let { d ->
            "${d.title} · ${relative(d.begin, now, zone, timeFormatter)}"
        }

        val current = timed.firstOrNull { it.begin <= now }
        val next = timed.firstOrNull { it.begin > now && it.begin - now <= Duration.ofHours(24).toMillis() }
        return when {
            current != null -> NowCard("Now", current.title, "ends ${countdown(current.end, now, timeFormatter)}", current.location, deadline, allDayToday, current)
            next != null -> NowCard(
                label = if (sameDay(next.begin, now, zone)) "Next" else "Tomorrow",
                title = next.title,
                detail = countdown(next.begin, now, timeFormatter),
                location = next.location,
                deadline = deadline,
                today = allDayToday,
                event = next,
            )
            deadline != null || allDayToday.isNotEmpty() -> NowCard("Today", allDayToday.firstOrNull() ?: "Nothing else scheduled", "", null, deadline, allDayToday.drop(1))
            else -> null
        }
    }

    /** "in 10 min" when within the hour, otherwise "at 3:30 PM". */
    fun countdown(at: Long, now: Long, timeFormatter: (Long) -> String): String {
        val mins = Math.ceil((at - now) / 60_000.0).toLong()
        return when {
            mins <= 0 -> "now"
            mins < 60 -> "in $mins min"
            else -> "at ${timeFormatter(at)}"
        }
    }

    private fun relative(at: Long, now: Long, zone: ZoneId, timeFormatter: (Long) -> String): String {
        val mins = (at - now) / 60_000
        if (mins < 60) return "in ${mins.coerceAtLeast(0)} min"
        val atDate = Instant.ofEpochMilli(at).atZone(zone).toLocalDate()
        val today = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
        val day = when (atDate) {
            today -> "today"
            today.plusDays(1) -> "tomorrow"
            else -> atDate.dayOfWeek.name.lowercase().replaceFirstChar { it.uppercase() }
        }
        return "$day ${timeFormatter(at)}"
    }

    private fun sameDay(a: Long, b: Long, zone: ZoneId): Boolean =
        Instant.ofEpochMilli(a).atZone(zone).toLocalDate() == Instant.ofEpochMilli(b).atZone(zone).toLocalDate()
}
