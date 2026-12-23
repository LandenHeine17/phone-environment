package dev.landen.env.voice

/**
 * "Add a timer for 5 minutes", "10 minute pasta timer", "set a timer for an hour and a half": how
 * long, and what for. Pure, tested.
 */
object SpokenTimer {
    /** [seconds] null = you didn't say how long. */
    data class Timer(val seconds: Int?, val label: String?)

    const val MAX_SECONDS = 24 * 3600

    private val WHOLE = Regex(
        "(?i)^(?:(add|set|start|make|create|put on|put|begin|give me|run|get|do)\\s+)?(?:up\\s+)?(?:(?:a|an|another|my|the)\\s+)?(?:new\\s+)?(.*?)\\s*\\btimers?\\b\\s*(.*)$",
    )
    private val LINK = Regex("(?i)^(?:for|of|to|at|with|:|,)\\s+")
    private val THEN_LABEL = Regex("(?i)\\s+(?:called|named|labeled|for|to|on)\\s+(?:(?:the|my)\\s+)?")
    private val LABEL_FIRST = Regex("(?i)^(?:called|named|labeled|for)\\s+(?:(?:the|my)\\s+)?(.+?)\\s+(?:for|at|to)\\s+(.+)$")

    /** Null when it isn't about setting a timer ("buy a kitchen timer", "add a timer to my list"). */
    fun read(heard: String): Timer? {
        val m = WHOLE.find(heard.trim().trimEnd('.', '?', '!')) ?: return null
        val asked = m.groupValues[1].isNotEmpty()
        val before = m.groupValues[2].trim()
        val after = m.groupValues[3].trim()

        val seconds = duration(before) ?: duration("a $before")
        // "10 minute pasta timer": the length, then what it's for.
        val lead = if (seconds == null) splitLead(before) else null
        val label = when {
            before.isEmpty() || seconds != null -> null
            lead != null -> lead.second
            asked && before.count { it == ' ' } <= 2 -> before
            else -> return null
        }
        val known = seconds ?: lead?.first
        if (after.isEmpty()) return if (known != null || asked || before.isEmpty()) Timer(known, label?.let(::tidyLabel)) else null
        if (known != null) return Timer(known, tidyLabel(label ?: THEN_LABEL.replaceFirst(" $after", "")))

        LABEL_FIRST.find(after)?.let { f -> duration(f.groupValues[2])?.let { return Timer(it, tidyLabel(f.groupValues[1])) } }
        val rest = after.replace(LINK, "")
        (duration(rest) ?: bareMinutes(rest))?.let { return Timer(it, label?.let(::tidyLabel)) }
        for (cut in THEN_LABEL.findAll(rest)) {
            val s = duration(rest.substring(0, cut.range.first)) ?: continue
            return Timer(s, tidyLabel(rest.substring(cut.range.last + 1)))
        }
        return null
    }

    private fun splitLead(s: String): Pair<Int, String>? {
        val words = s.split(' ')
        for (n in words.size - 1 downTo 1) duration(words.take(n).joinToString(" "))?.let { return it to words.drop(n).joinToString(" ") }
        return null
    }

    private fun tidyLabel(s: String): String? = s.trim().trim(',', ':').trim().takeIf { it.isNotEmpty() && !it.equals("me", ignoreCase = true) }?.replaceFirstChar { it.uppercase() }?.take(60)

    private val ONES = listOf(
        "zero", "one", "two", "three", "four", "five", "six", "seven", "eight", "nine", "ten", "eleven", "twelve", "thirteen", "fourteen",
        "fifteen", "sixteen", "seventeen", "eighteen", "nineteen",
    ).withIndex().associate { it.value to it.index }
    private val TENS = mapOf("twenty" to 20, "thirty" to 30, "forty" to 40, "fifty" to 50, "sixty" to 60, "seventy" to 70, "eighty" to 80, "ninety" to 90)

    private fun number(w: String): Double? = w.toDoubleOrNull() ?: ONES[w]?.toDouble() ?: TENS[w]?.toDouble()

    private fun unit(w: String): Int? = when (w) {
        "hour", "hours", "hr", "hrs" -> 3600
        "minute", "minutes", "min", "mins" -> 60
        "second", "seconds", "sec", "secs" -> 1
        else -> null
    }

    /** "5" on its own means minutes. */
    private fun bareMinutes(s: String): Int? {
        val words = s.lowercase().replace('-', ' ').split(' ').filter { it.isNotEmpty() }
        val n = when {
            words.size == 1 -> number(words[0])
            // "twenty five"
            words.size == 2 && words[0] in TENS && (ONES[words[1]] ?: 10) < 10 -> TENS.getValue(words[0]) + ONES.getValue(words[1]).toDouble()
            else -> null
        } ?: return null
        return (n * 60).toInt().takeIf { it in 1..MAX_SECONDS }
    }

    /** "an hour and a half" → 5400. Null unless every word is part of a length of time. */
    fun duration(s: String): Int? {
        val words = s.lowercase().replace('-', ' ').replace(",", " ").split(' ').filter { it.isNotEmpty() && it != "and" }
        if (words.isEmpty()) return null
        var total = 0.0
        var value: Double? = null
        var one = false
        var last: Int? = null
        words.forEachIndexed { i, w ->
            val n = number(w)
            val u = unit(w)
            when {
                n != null -> value = (value ?: 0.0) + n
                w == "a" || w == "an" -> one = true
                w == "half" -> {
                    val next = words.drop(i + 1).firstOrNull { it != "a" && it != "an" }?.let(::unit)
                    when {
                        next != null -> value = (value ?: 0.0) + 0.5
                        last != null -> { total += 0.5 * last!!; one = false }
                        else -> return null
                    }
                }
                u != null -> {
                    val v = value ?: if (one) 1.0 else return null
                    total += v * u
                    last = u
                    value = null
                    one = false
                }
                else -> return null
            }
        }
        // "one hour thirty": the rest is in the next smaller unit.
        value?.let { v -> total += v * when (last) { 3600 -> 60; 60 -> 1; else -> return null } }
        return total.toInt().takeIf { last != null && it in 1..MAX_SECONDS }
    }

    /** "5 minutes", "1 hour 30 minutes". */
    fun say(seconds: Int): String {
        fun part(n: Int, name: String) = if (n == 0) null else "$n $name${if (n == 1) "" else "s"}"
        return listOfNotNull(part(seconds / 3600, "hour"), part(seconds % 3600 / 60, "minute"), part(seconds % 60, "second")).joinToString(" ")
    }
}
