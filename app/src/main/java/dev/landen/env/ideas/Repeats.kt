package dev.landen.env.ideas

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter

/**
 * A school term: when classes start, the last day of classes, and the days off. Repeating plans
 * ("every Thursday at 7") follow it, the same way your calendar-update rules do: weekly until the
 * last day of classes, skipping break days. Kept in Settings → Calendar ideas, so next year's dates
 * are a quick edit.
 */
data class Term(val name: String, val start: LocalDate, val lastDay: LocalDate, val breaks: List<ClosedRange<LocalDate>>) {
    fun isBreak(d: LocalDate): Boolean = breaks.any { d in it }
}

/** A weekly series, ready for Android's calendar. Times are epoch ms. */
data class RepeatRule(
    /** The first time it happens (on or after the plan's date, and not before the term starts). */
    val firstStart: Long,
    /** The end of the last day of classes, in UTC. */
    val until: Long,
    /** Starts of the weeks it skips (break days). */
    val skipped: List<Long>,
    val termName: String,
) {
    /** RFC 5545 RRULE, as Android's calendar takes it. */
    fun rrule(): String = "FREQ=WEEKLY;UNTIL=${utc(until)}"

    /** RFC 5545 EXDATE list (UTC times), or null when nothing is skipped. */
    fun exdate(): String? = skipped.takeIf { it.isNotEmpty() }?.joinToString(",") { utc(it) }

    /** How Review and the event describe it: "Weekly until Sat May 1, skipping 1 break day". */
    fun describe(zone: ZoneId = ZoneId.of(CalendarRules.ZONE)): String {
        val last = Instant.ofEpochMilli(until).atZone(zone).toLocalDate()
        val end = DateTimeFormatter.ofPattern("EEE MMM d", java.util.Locale.US).format(last)
        val skip = when (skipped.size) { 0 -> ""; 1 -> ", skipping 1 break day"; else -> ", skipping ${skipped.size} break days" }
        return "Weekly until $end$skip"
    }

    companion object {
        private val UTC_FORMAT = DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss'Z'").withZone(ZoneOffset.UTC)
        fun utc(ms: Long): String = UTC_FORMAT.format(Instant.ofEpochMilli(ms))
    }
}

object Repeats {
    /**
     * UNL's dates, from the registrar's 2026–2027 academic calendar. Thanksgiving starts Wednesday
     * Nov 25, since you drive home that morning.
     */
    val DEFAULT_TERMS: List<Term> = listOf(
        Term(
            "Fall 2026", LocalDate.of(2026, 8, 24), LocalDate.of(2026, 12, 12),
            listOf(LocalDate.of(2026, 9, 7)..LocalDate.of(2026, 9, 7), LocalDate.of(2026, 10, 19)..LocalDate.of(2026, 10, 20), LocalDate.of(2026, 11, 25)..LocalDate.of(2026, 11, 29)),
        ),
        Term(
            "Spring 2027", LocalDate.of(2027, 1, 11), LocalDate.of(2027, 5, 1),
            listOf(LocalDate.of(2027, 1, 18)..LocalDate.of(2027, 1, 18), LocalDate.of(2027, 3, 14)..LocalDate.of(2027, 3, 21)),
        ),
    )

    /**
     * The weekly series for a plan that repeats, starting at [start] (a time, in Lincoln). Uses the
     * term that's on, or the next one when the plan falls between terms (winter break). Null when
     * no saved term is still ahead, so it's added once instead.
     */
    fun rule(start: Long, terms: List<Term>, zone: ZoneId = ZoneId.of(CalendarRules.ZONE)): RepeatRule? {
        val at = Instant.ofEpochMilli(start).atZone(zone)
        val term = terms.sortedBy { it.start }.firstOrNull { !it.lastDay.isBefore(at.toLocalDate()) } ?: return null
        var first: ZonedDateTime = at
        while (first.toLocalDate().isBefore(term.start) || term.isBreak(first.toLocalDate())) first = first.plusWeeks(1)
        if (first.toLocalDate().isAfter(term.lastDay)) return null
        val until = term.lastDay.plusDays(1).atStartOfDay(zone).minusSeconds(1).toInstant().toEpochMilli()
        val skipped = ArrayList<Long>()
        var d = first.plusWeeks(1)
        while (!d.toLocalDate().isAfter(term.lastDay)) {
            if (term.isBreak(d.toLocalDate())) skipped += d.toInstant().toEpochMilli()
            d = d.plusWeeks(1)
        }
        return RepeatRule(first.toInstant().toEpochMilli(), until, skipped, term.name)
    }

    // --- Saved as text in Settings: one term per line, "Spring 2027 | 2027-01-11 | 2027-05-01 | 2027-01-18, 2027-03-14..2027-03-21" ---

    fun encode(terms: List<Term>): String = terms.joinToString("\n") { t ->
        val breaks = t.breaks.joinToString(", ") { r -> if (r.start == r.endInclusive) "${r.start}" else "${r.start}..${r.endInclusive}" }
        "${t.name} | ${t.start} | ${t.lastDay} | $breaks"
    }

    /** Reads saved terms. Broken lines are skipped; nothing usable gives the defaults. */
    fun decode(s: String?): List<Term> {
        if (s.isNullOrBlank()) return DEFAULT_TERMS
        val out = s.lines().mapNotNull { line ->
            val p = line.split('|').map { it.trim() }
            if (p.size < 3 || p[0].isEmpty()) return@mapNotNull null
            val start = runCatching { LocalDate.parse(p[1]) }.getOrNull() ?: return@mapNotNull null
            val last = runCatching { LocalDate.parse(p[2]) }.getOrNull() ?: return@mapNotNull null
            if (last.isBefore(start) || last.isAfter(start.plusYears(1))) return@mapNotNull null
            val breaks = p.getOrNull(3).orEmpty().split(',').mapNotNull { b ->
                val parts = b.trim().split("..").map { it.trim() }
                val a = parts.getOrNull(0)?.let { runCatching { LocalDate.parse(it) }.getOrNull() } ?: return@mapNotNull null
                val z = parts.getOrNull(1)?.let { runCatching { LocalDate.parse(it) }.getOrNull() } ?: a
                if (z.isBefore(a)) null else a..z
            }
            Term(p[0].take(40), start, last, breaks)
        }
        return out.ifEmpty { DEFAULT_TERMS }
    }
}
