package dev.landen.env.voice

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.ZonedDateTime

/**
 * "Wake me up at 7", "set an alarm for 6:30 tomorrow", "alarm at 8 on weekdays called class", "wake me up
 * in 20 minutes": when, which days and what for. Pure, tested.
 */
object SpokenAlarm {
    /** [day] is set for a one-time alarm on a day you named. [days] empty = once. */
    data class Wish(val hour: Int, val minute: Int, val days: Set<Int> = emptySet(), val day: Long? = null, val label: String = "")

    private val WAKE = Regex("(?i)^(?:please )?wake me(?: up)?\\b\\s*(.*)$")
    private val ALARM = Regex("(?i)^(?:(?:set|add|make|create|put on|start|give me|turn on)\\s+)?(?:(?:up|an?|another|my|the)\\s+)*(?:new\\s+)?(.*?)\\s*\\balarms?\\b\\s*(.*)$")
    private val NOT_ONE = Regex("(?i)\\b(?:clock|system|smoke|fire|car|list|buy|fix|check|turn off|cancel|delete|stop|remind)\\b")

    private const val HOURS = "one|two|three|four|five|six|seven|eight|nine|ten|eleven|twelve"
    private val WORDS = HOURS.split('|').withIndex().associate { it.value to it.index + 1 }
    private val MINUTES = mapOf("thirty" to 30, "fifteen" to 15, "forty five" to 45, "forty-five" to 45, "ten" to 10, "twenty" to 20, "oh five" to 5)
    private val TIME = Regex("(?i)\\b(?:(?:at|for|by|to)\\s+)?(\\d{1,2}|$HOURS)(?::(\\d{2})|\\s+(\\d{2})(?!\\s*(?:min|hour|sec))|\\s+(${MINUTES.keys.joinToString("|")}))?\\s*(o'?clock)?\\s*([ap]\\.?\\s?m\\b\\.?)?(?!\\d|\\s*(?:min|hour|sec|day|week|time))")
    private val COMPACT = Regex("(?i)\\b(\\d{1,2})(\\d{2})\\s*([ap]\\.?\\s?m\\b\\.?)")
    private val NOON = Regex("(?i)\\b(?:(?:at|for)\\s+)?(noon|midnight)\\b")
    private val HALF = Regex("(?i)\\b(?:(?:at|for)\\s+)?half past (\\d{1,2}|$HOURS)\\b")
    private val IN = Regex("(?i)^\\s*(?:for\\s+)?(?:in|from)\\s+(.+?)(?:\\s+from now)?$")
    private val MORNING = Regex("(?i)\\b(?:in the |this |every |tomorrow )?morning\\b")
    private val EVENING = Regex("(?i)\\b(?:(?:in the |this |every |tomorrow )?(?:evening|afternoon|night)|tonight)\\b")
    private val CALLED = Regex("(?i)\\b(?:called|named|labeled|saying|that says)\\s+(.+)$")
    private val LEFT_OVER = Regex("(?i)\\b(?:at|for|on|by|to|the|my|a|an|and|every|each|up|please|morning|o'?clock)\\b|[,.:]")
    private val DAY_NAMES = DayOfWeek.entries.associateBy { it.name.lowercase() }

    /** Null when it isn't about setting an alarm, or has no time in it. */
    fun read(heard: String, now: ZonedDateTime): Wish? {
        val s = heard.trim().trimEnd('.', '?', '!').replace('’', '\'')
        val wake = WAKE.find(s)
        val rest = when {
            wake != null -> wake.groupValues[1]
            NOT_ONE.containsMatchIn(s) -> return null
            else -> ALARM.find(s)?.let { "${it.groupValues[1]} ${it.groupValues[2]}".trim() } ?: return null
        }
        if (rest.isBlank()) return null
        IN.find(rest)?.let { m ->
            val seconds = SpokenTimer.duration(m.groupValues[1]) ?: return@let
            if (seconds < 60) return null
            // To the next whole minute, so "in 20 minutes" is never 19.
            val at = now.plusSeconds(seconds + 59L)
            return Wish(at.hour, at.minute, day = at.toLocalDate().toEpochDay())
        }
        var left = rest
        fun take(r: Regex): MatchResult? = r.find(left)?.also { left = left.removeRange(it.range).replace(Regex("\\s+"), " ") }
        val label = take(CALLED)?.groupValues?.get(1)?.trim()

        // Days first, so "Monday at 7" and "7 on Monday" read the same.
        val (days, day) = days(::take, now.toLocalDate(), now.hour)
        val morning = take(MORNING) != null
        val evening = take(EVENING) != null
        val (h, m, half) = time(::take) ?: return null
        if (h !in 0..23 || m !in 0..59) return null
        val hour = when {
            half == 'a' -> h % 12
            half == 'p' -> h % 12 + 12
            h > 12 || h == 0 -> h
            morning -> h % 12
            evening -> h % 12 + 12
            // "Wake me at 7" is the morning. A bare "alarm for 7" is whichever 7 comes first, but on named days it's the morning too.
            wake != null || days.isNotEmpty() || day != null -> if (h == 12) 12 else h
            else -> sooner(h, m, now)
        }
        val name = label ?: left.replace(LEFT_OVER, " ").replace(Regex("\\s+"), " ").trim()
        return Wish(hour, m, days, day, name.take(60).replaceFirstChar { it.uppercase() })
    }

    private fun time(take: (Regex) -> MatchResult?): Triple<Int, Int, Char?>? {
        take(NOON)?.let { return Triple(if (it.groupValues[1].equals("noon", true)) 12 else 0, 0, if (it.groupValues[1].equals("noon", true)) 'p' else 'a') }
        take(HALF)?.let { return Triple(hour(it.groupValues[1]) ?: return null, 30, null) }
        take(COMPACT)?.let { return Triple(it.groupValues[1].toInt(), it.groupValues[2].toInt(), it.groupValues[3].first().lowercaseChar()) }
        val t = take(TIME) ?: return null
        val g = t.groupValues
        val minute = g[2].ifEmpty { g[3] }.toIntOrNull() ?: MINUTES[g[4].lowercase()] ?: 0
        return Triple(hour(g[1]) ?: return null, minute, g[6].firstOrNull()?.lowercaseChar())
    }

    private fun hour(s: String): Int? = s.toIntOrNull() ?: WORDS[s.lowercase()]

    private fun sooner(h: Int, m: Int, now: ZonedDateTime): Int {
        fun wait(hour: Int) = ((hour * 60 + m) - (now.hour * 60 + now.minute) + 1439) % 1440
        return listOf(h % 12, h % 12 + 12).minBy(::wait)
    }

    private val EVERY_DAY = Regex("(?i)\\b(?:every ?day|daily|every morning|every night)\\b")
    private val WEEKDAYS = Regex("(?i)\\b(?:on |every |each )?(?:weekdays?|week days?|school days?)\\b")
    private val WEEKENDS = Regex("(?i)\\b(?:on |every |each )?(?:the )?weekends?\\b")
    private val TOMORROW = Regex("(?i)\\btomorrow\\b")
    private val TODAY = Regex("(?i)\\b(?:today|tonight)\\b")
    private const val NAMES = "(?:mon|tues|wednes|thurs|fri|satur|sun)day"
    private val NAMED = Regex("(?i)\\b(?:(every|each)\\s+)?(?:(?:on|this|next|and)\\s+)?((?:mon|tues|wednes|thurs|fri|satur|sun)day)(s)?(?:(?:\\s*,\\s*|\\s+)(?:and\\s+)?$NAMES(?:s)?)*\\b")
    private val ONE_NAME = Regex("(?i)$NAMES")

    private fun days(take: (Regex) -> MatchResult?, today: LocalDate, hourNow: Int): Pair<Set<Int>, Long?> {
        if (take(EVERY_DAY) != null) return (1..7).toSet() to null
        if (take(WEEKDAYS) != null) return (1..5).toSet() to null
        if (take(WEEKENDS) != null) return setOf(6, 7) to null
        take(NAMED)?.let { m ->
            val names = ONE_NAME.findAll(m.value).mapNotNull { DAY_NAMES[it.value.lowercase()]?.value }.toSet()
            val weekly = names.size > 1 || m.groupValues[1].isNotEmpty() || m.groupValues[3].isNotEmpty()
            if (weekly) return names to null
            val d = names.single()
            return emptySet<Int>() to today.plusDays(((d - today.dayOfWeek.value + 7) % 7).toLong()).toEpochDay()
        }
        // Up past midnight, "tomorrow at 7" is the 7 that's coming.
        if (take(TOMORROW) != null) return emptySet<Int>() to if (hourNow < 4) null else today.plusDays(1).toEpochDay()
        take(TODAY)
        return emptySet<Int>() to null
    }
}
