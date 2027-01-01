package dev.landen.env.todo

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZonedDateTime
import java.time.temporal.IsoFields
import java.time.temporal.TemporalAdjusters

/**
 * Finds a date/time phrase in a message and resolves it against when the message was posted.
 * Plain java.time, no Android, so it's unit tested.
 *
 * Phrase types (kept small on purpose):
 *  1. today / tonight           5. "Dec 18", "December 18th"
 *  2. tomorrow / tmrw / tmr     6. times: "11:59pm", "5 pm", "17:00", "noon", "midnight"
 *  3. weekdays: "Friday", "fri" 7. "end of day" / "EOD"
 *  4. "next Friday"             8. "12/18", "1/5", "12/18/2026"
 *                               9. "in 3 days"
 *
 * Rules: a weekday on that same day means today if the time is still ahead, otherwise next week.
 * A month/day more than 30 days in the past means next year ("1/5" in December). US month/day order.
 * Times in a DST gap or overlap resolve to the later valid time.
 */
object DateParser {

    data class Parsed(
        val at: ZonedDateTime,
        /** The words that were matched, e.g. "Friday at 11:59pm". Shown so you can correct it. */
        val phrase: String,
        val hasTime: Boolean,
    )

    /** Deadlines without a time are due at the end of that day. */
    val END_OF_DAY: LocalTime = LocalTime.of(23, 59)
    private val TONIGHT: LocalTime = LocalTime.of(21, 0)

    private val days = mapOf(
        "monday" to DayOfWeek.MONDAY, "mon" to DayOfWeek.MONDAY,
        "tuesday" to DayOfWeek.TUESDAY, "tues" to DayOfWeek.TUESDAY, "tue" to DayOfWeek.TUESDAY,
        "wednesday" to DayOfWeek.WEDNESDAY, "wed" to DayOfWeek.WEDNESDAY, "weds" to DayOfWeek.WEDNESDAY,
        "thursday" to DayOfWeek.THURSDAY, "thurs" to DayOfWeek.THURSDAY, "thur" to DayOfWeek.THURSDAY, "thu" to DayOfWeek.THURSDAY,
        "friday" to DayOfWeek.FRIDAY, "fri" to DayOfWeek.FRIDAY,
        "saturday" to DayOfWeek.SATURDAY, "sat" to DayOfWeek.SATURDAY,
        "sunday" to DayOfWeek.SUNDAY, "sun" to DayOfWeek.SUNDAY,
    )

    private val months = mapOf(
        "january" to 1, "jan" to 1, "february" to 2, "feb" to 2, "march" to 3, "mar" to 3,
        "april" to 4, "apr" to 4, "may" to 5, "june" to 6, "jun" to 6, "july" to 7, "jul" to 7,
        "august" to 8, "aug" to 8, "september" to 9, "sept" to 9, "sep" to 9, "october" to 10, "oct" to 10,
        "november" to 11, "nov" to 11, "december" to 12, "dec" to 12,
    )

    // Short weekday names only count as whole words, and "sun"/"sat"/"wed"/"mar"/"may" are common words,
    // so those need a little context (see dayRegex usage).
    private val dayRegex = Regex(
        "(?i)\\b(next\\s+|this\\s+|on\\s+)?(monday|tuesday|wednesday|thursday|friday|saturday|sunday|mon|tues|tue|weds|wed|thurs|thur|thu|fri|sat|sun)\\b\\.?",
    )
    private val ambiguousShortDays = setOf("sun", "sat", "wed")
    private val relDayRegex = Regex("(?i)\\b(today|tonight|tonite|tomorrow|tmrw|tmr|tomm?orow)\\b")
    private val eodRegex = Regex("(?i)\\b(end of (the )?day|eod|by midnight)\\b")
    private val inDaysRegex = Regex("(?i)\\bin\\s+(\\d{1,2}|one|two|three|four|five|six|seven)\\s+days?\\b")
    /** Only as a day: "on Christmas", "New Year's Eve at 9", never "Christmas shopping". */
    private val holidayRegex = Regex("(?i)\\b((?:christmas|xmas|new year[’']?s) eve|nye|new year[’']?s day|christmas day|valentine[’']?s day|(?<=\\b(?:on|by|before|this|until) )(?:christmas|xmas|halloween|new year[’']?s))\\b(?!\\s+(party|break|shopping|gifts?|presents?|cards?|lights?|music|movies?|sweaters?|list|tree|costumes?|eve)\\b)")
    private val dayOfMonthRegex = Regex("(?i)\\bthe (\\d{1,2})(?:st|nd|rd|th)\\b(?!\\s+(time|floor|one|grade|place|of|street|st|ave|person|day|week|year|anniversary|birthday|edition|chapter|round))")
    private val numericDateRegex = Regex("(?<![\\d/.:])(\\d{1,2})/(\\d{1,2})(?:/(\\d{2}|\\d{4}))?(?![\\d/])")
    private val monthDayRegex = Regex(
        "(?i)\\b(january|february|march|april|may|june|july|august|september|october|november|december|jan|feb|mar|apr|jun|jul|aug|sept|sep|oct|nov|dec)\\.?\\s+(\\d{1,2})(st|nd|rd|th)?\\b",
    )
    private val timeRegex = Regex(
        "(?i)(?<![\\w:])(\\d{1,2})(?::(\\d{2}))?\\s*(a\\.?m\\.?|p\\.?m\\.?)(?![\\w])|(?<![\\w:])([01]?\\d|2[0-3]):([0-5]\\d)(?![\\w:])|\\b(noon|midnight)\\b",
    )
    private val wordNumbers = mapOf("one" to 1, "two" to 2, "three" to 3, "four" to 4, "five" to 5, "six" to 6, "seven" to 7)

    private data class DatePart(val date: LocalDate, val phrase: String, val sameDayWeekday: Boolean, val start: Int, val defaultTime: LocalTime? = null)
    private data class TimePart(val time: LocalTime, val phrase: String, val start: Int)

    fun parse(text: String, posted: ZonedDateTime): Parsed? = runCatching { parseUnsafe(withoutOffsets(text), posted) }.getOrNull()

    /** "(GMT-07:00)", "UTC+1" and the end of "2026-12-27T15:00:00-07:00" say which time zone, not what time. */
    private val offsets = Regex("(?i)\\b(?:GMT|UTC)\\s?[+\\-\u2212\u2013]\\s?\\d{1,2}(?::?\\d{2})?\\b|(?<=\\d:\\d\\d:\\d\\d|T\\d\\d:\\d\\d|\\.\\d{3})[+\\-\u2212]\\d\\d:?\\d\\d\\b|\\([+\\-\u2212]\\d{1,2}:\\d\\d\\)")
    fun withoutOffsets(text: String): String = offsets.replace(text, " ")

    private fun parseUnsafe(text: String, posted: ZonedDateTime): Parsed? {
        val base = posted.toLocalDate()
        val date = findDate(text, posted)
        val time = findTime(text)
        val eod = eodRegex.find(text)

        if (date == null && time == null && eod == null) return null

        if (date == null) {
            // A time (or "end of day") with no day: today if it's still ahead, otherwise tomorrow.
            val t = time?.time ?: END_OF_DAY
            val phrase = time?.phrase ?: eod!!.value
            var at = zoned(base, t, posted)
            if (!at.isAfter(posted)) at = zoned(base.plusDays(1), t, posted)
            return Parsed(at, phrase, hasTime = time != null)
        }

        val t = time?.time ?: date.defaultTime ?: END_OF_DAY
        var d = date.date
        if (date.sameDayWeekday) {
            // "Friday" said on a Friday: today if the time is still ahead, otherwise next week.
            if (!zoned(d, t, posted).isAfter(posted)) d = d.plusWeeks(1)
        }
        val phrase = listOfNotNull(date, time)
            .sortedBy { if (it is DatePart) it.start else (it as TimePart).start }
            .joinToString(" ") { if (it is DatePart) it.phrase else (it as TimePart).phrase }
        return Parsed(zoned(d, t, posted), phrase, hasTime = time != null || date.defaultTime != null)
    }

    private fun findDate(text: String, posted: ZonedDateTime): DatePart? {
        val base = posted.toLocalDate()
        relDayRegex.find(text)?.let { m ->
            val word = m.groupValues[1].lowercase()
            return when (word) {
                "today" -> DatePart(base, m.value, false, m.range.first)
                "tonight", "tonite" -> DatePart(base, m.value, false, m.range.first, defaultTime = TONIGHT)
                else -> DatePart(base.plusDays(1), m.value, false, m.range.first)
            }
        }
        inDaysRegex.find(text)?.let { m ->
            val n = m.groupValues[1].toIntOrNull() ?: wordNumbers[m.groupValues[1].lowercase()] ?: return@let
            if (n in 1..60) return DatePart(base.plusDays(n.toLong()), m.value, false, m.range.first)
        }
        monthDayRegex.find(text)?.let { m ->
            val month = months[m.groupValues[1].lowercase()] ?: return@let
            val day = m.groupValues[2].toInt()
            // "may 5" is fine, but "mar" and "may" alone are words; the number after them makes it a date.
            resolveMonthDay(month, day, null, base)?.let { return DatePart(it, m.value.trim(), false, m.range.first) }
        }
        numericDateRegex.findAll(text).forEach { m ->
            val month = m.groupValues[1].toInt()
            val day = m.groupValues[2].toInt()
            val year = m.groupValues[3].takeIf { it.isNotEmpty() }?.toInt()?.let { if (it < 100) 2000 + it else it }
            resolveMonthDay(month, day, year, base)?.let { return DatePart(it, m.value, false, m.range.first) }
        }
        holidayRegex.find(text)?.let { m ->
            val w = m.groupValues[1].lowercase().replace("’", "").replace("'", "")
            val (month, day) = when {
                w.startsWith("christmas eve") || w == "xmas eve" -> 12 to 24
                w.startsWith("christmas") || w == "xmas" -> 12 to 25
                w.endsWith("eve") || w == "nye" -> 12 to 31
                w.startsWith("new") -> 1 to 1
                w == "halloween" -> 10 to 31
                else -> 2 to 14
            }
            val d = LocalDate.of(base.year, month, day).let { if (it.isBefore(base)) it.plusYears(1) else it }
            return DatePart(d, m.groupValues[1], false, m.groups[1]!!.range.first)
        }
        dayOfMonthRegex.find(text)?.let { m ->
            // "the 21st": the next one there is.
            val day = m.groupValues[1].toInt()
            generateSequence(base.withDayOfMonth(1)) { it.plusMonths(1) }.take(4).mapNotNull { runCatching { it.withDayOfMonth(day) }.getOrNull() }.firstOrNull { !it.isBefore(base) }
                ?.let { return DatePart(it, m.value, false, m.range.first) }
        }
        dayRegex.findAll(text).forEach { m ->
            val prefix = m.groupValues[1].lowercase().trim()
            val word = m.groupValues[2].lowercase()
            val dow = days[word] ?: return@forEach
            // "sun", "sat" and "wed" alone are too often other words; need "on"/"next"/"this" or a capital.
            // or to end the message or stand right before a time ("game sat", "sat 7pm", but not "we sat").
            if (word in ambiguousShortDays && prefix.isEmpty() && !m.groupValues[2][0].isUpperCase()) {
                val after = text.substring(m.range.last + 1)
                val before = text.substring(0, m.range.first).trimEnd().substringAfterLast(' ').lowercase()
                if (!Regex("^\\s*(@|\\d|night|morning|afternoon|evening|[?!.,]?\\s*$)").containsMatchIn(after) ||
                    before in setOf("the", "i", "we", "he", "she", "they", "it", "you", "just", "who", "and", "of", "a", "got")
                ) return@forEach
            }
            var d = base.with(TemporalAdjusters.nextOrSame(dow))
            val sameDay = d == base
            if (prefix == "next") {
                // "next Friday" = the Friday of next week.
                if (d.get(IsoFields.WEEK_OF_WEEK_BASED_YEAR) == base.get(IsoFields.WEEK_OF_WEEK_BASED_YEAR) &&
                    d.get(IsoFields.WEEK_BASED_YEAR) == base.get(IsoFields.WEEK_BASED_YEAR)
                ) d = d.plusWeeks(1)
                return DatePart(d, m.value.trim(), false, m.range.first)
            }
            return DatePart(d, m.value.trim(), sameDay, m.range.first)
        }
        return null
    }

    private fun resolveMonthDay(month: Int, day: Int, year: Int?, base: LocalDate): LocalDate? {
        if (month !in 1..12 || day !in 1..31) return null
        val y = year ?: base.year
        val d = runCatching { LocalDate.of(y, month, day) }.getOrNull() ?: return null
        if (year == null && d.isBefore(base.minusDays(30))) {
            return runCatching { LocalDate.of(y + 1, month, day) }.getOrNull()
        }
        return d
    }

    private fun findTime(text: String): TimePart? {
        val m = timeRegex.find(text) ?: return null
        val v = m.groupValues
        val time = when {
            v[6].isNotEmpty() -> if (v[6].equals("noon", true)) LocalTime.NOON else LocalTime.of(23, 59)
            v[3].isNotEmpty() -> {
                var h = v[1].toInt()
                val min = v[2].ifEmpty { "0" }.toInt()
                if (h !in 1..12 || min > 59) return null
                val pm = v[3].lowercase().startsWith("p")
                if (pm && h != 12) h += 12
                if (!pm && h == 12) h = 0
                LocalTime.of(h, min)
            }
            else -> LocalTime.of(v[4].toInt(), v[5].toInt())
        }
        return TimePart(time, m.value.trim(), m.range.first)
    }

    /** Gaps move forward (the later valid time); overlaps take the later offset. */
    private fun zoned(date: LocalDate, time: LocalTime, posted: ZonedDateTime): ZonedDateTime =
        ZonedDateTime.of(LocalDateTime.of(date, time), posted.zone).withLaterOffsetAtOverlap()
}
