package dev.landen.env.ideas

import java.time.DayOfWeek

/**
 * Step 4: which calendar and what name, copied from your calendar-update skill so the phone files
 * things the same way Claude Code does. The words are editable in Settings → Suggestions from messages; the
 * five calendars and the never-write list are fixed in code, so no setting or message can make the
 * phone write anywhere else.
 */
data class CalendarRule(
    val calendar: String,
    /** Any of these (whole words, any case) sends it here. */
    val words: List<String>,
)

/** Something you don't go to: dropped. [weekdaysOnly] = only Monday to Friday (weekday FLL practice). */
data class SkipRule(val words: List<String>, val weekdaysOnly: Boolean)

data class CalendarRules(
    val rules: List<CalendarRule>,
    val skips: List<SkipRule>,
    /** Org names used for titles ("Lunabotics – Workday"). */
    val orgs: List<String>,
    /** Mentions of these are treated as already on your calendar (their invites land there): never added. */
    val alreadyThere: List<String>,
) {
    companion object {
        const val CLASSES = "Landen's Classes"
        const val CLUBS = "Clubs & Activities"
        const val PERSONAL = "Personal"
        const val TA = "TA Hours"
        const val ABBY = "Abby's Classes"

        /** The only calendars the phone ever writes to. */
        val ALLOWED = listOf(CLASSES, CLUBS, PERSONAL, TA, ABBY)

        /** Never written by the phone, whatever a rule or message says. */
        val NEVER_WRITE = listOf("Deadlines", "Family", "IP Group 14", "Holidays", "Holidays in United States", "PROTO")

        /** Always shown as Free (so they never block your time). */
        val FREE = setOf(TA, ABBY)

        /** Only ever added from Review, never on their own. */
        val REVIEW_ONLY = setOf(ABBY)

        const val ZONE = "America/Chicago"

        val DEFAULT = CalendarRules(
            rules = listOf(
                CalendarRule(CLASSES, listOf("exam", "final", "midterm", "office hours", "lecture", "recitation", "class meeting", "Raikes", "Honors", "UHON", "review session")),
                CalendarRule(CLUBS, listOf("Lunabotics", "Aerospace", "FLL", "Infinite Horizons", "robotics", "club", "workday", "work day", "team meeting", "general meeting")),
                CalendarRule(PERSONAL, listOf("Citygroup", "Salt", "Citylight", "church", "breakfast", "brunch", "lunch", "dinner", "movie", "party", "hang", "hangout", "game night", "Maddock")),
                CalendarRule(TA, listOf("TA hours", "TA shift", "TA schedule", "help hours", "lab hours")),
                CalendarRule(ABBY, listOf("Abby's class", "Abby class", "Abby's classes")),
            ),
            skips = listOf(
                SkipRule(listOf("Battlebots", "Battle bots"), weekdaysOnly = false),
                SkipRule(listOf("FLL practice"), weekdaysOnly = true),
            ),
            orgs = listOf("Lunabotics", "Aerospace Club", "FLL", "Infinite Horizons", "Citygroup", "Salt", "Citylight", "Raikes", "Honors"),
            alreadyThere = listOf("PROTO"),
        )

        private val courseCode = Regex("\\b([A-Z]{2,5})\\s?(\\d{3}[A-Z]?)\\b")
        private val notCourses = setOf("ROOM", "RM", "SUITE", "HALL", "APT", "UNIT", "PM", "AM", "US", "USA", "ID", "PIN", "CODE", "BUS", "RT", "HWY")

        fun courseIn(text: String): String? = courseCode.findAll(text)
            .firstOrNull { it.groupValues[1] !in notCourses }
            ?.let { "${it.groupValues[1]} ${it.groupValues[2]}" }

        /** Words that stay lowercase inside a title ("Breakfast with Maddock"). */
        private val smallWords = setOf("with", "from", "into", "onto", "over", "about", "after", "before")

        /** A word for a regex, matching a straight or curly apostrophe wherever it has one. */
        fun apostropheSafe(word: String): String =
            word.replace('’', '\'').split('\'').joinToString("['’]") { Regex.escape(it) }

        /** Same name with straight or curly apostrophes, any case. */
        fun sameName(a: String, b: String): Boolean = norm(a) == norm(b)
        private fun norm(s: String) = s.replace('’', '\'').trim().lowercase()

        /** The guard every write goes through. */
        fun canWrite(calendarName: String): Boolean =
            ALLOWED.any { sameName(it, calendarName) } && NEVER_WRITE.none { sameName(it, calendarName) }

        // --- Settings storage: one rule per line ---

        fun encode(r: CalendarRules): String = buildList {
            r.rules.forEach { add("rule|${it.calendar}|${it.words.joinToString(",")}") }
            r.skips.forEach { add("skip|${if (it.weekdaysOnly) "weekdays" else "always"}|${it.words.joinToString(",")}") }
            add("orgs|${r.orgs.joinToString(",")}")
            add("already|${r.alreadyThere.joinToString(",")}")
        }.joinToString("\n")

        /** Unknown calendars are ignored; a blank or broken value means the defaults. */
        fun decode(s: String?): CalendarRules {
            if (s.isNullOrBlank()) return DEFAULT
            val rules = ArrayList<CalendarRule>()
            val skips = ArrayList<SkipRule>()
            var orgs: List<String>? = null
            var already: List<String>? = null
            for (line in s.lines()) {
                val p = line.split('|')
                fun words(i: Int) = p.getOrNull(i).orEmpty().split(',').map { it.trim() }.filter { it.isNotEmpty() }
                when (p.firstOrNull()) {
                    "rule" -> {
                        val cal = ALLOWED.firstOrNull { sameName(it, p.getOrNull(1).orEmpty()) } ?: continue
                        rules += CalendarRule(cal, words(2))
                    }
                    "skip" -> skips += SkipRule(words(2), p.getOrNull(1) == "weekdays")
                    "orgs" -> orgs = words(1)
                    "already" -> already = words(1)
                }
            }
            if (rules.isEmpty()) return DEFAULT
            // A calendar missing from the saved table keeps its default words.
            val merged = ALLOWED.map { cal -> rules.firstOrNull { it.calendar == cal } ?: DEFAULT.rules.first { it.calendar == cal } }
            return CalendarRules(merged, skips, orgs ?: DEFAULT.orgs, already ?: DEFAULT.alreadyThere)
        }
    }

    private fun has(text: String, word: String): Boolean =
        Regex("(?i)(?<![\\p{L}\\p{N}])" + apostropheSafe(word) + "(?![\\p{L}\\p{N}])").containsMatchIn(text)

    /** The calendar for this text (first rule that matches, in table order), or Personal for chats with friends. */
    fun pickCalendar(text: String, fromPeople: Boolean): String? {
        fun matches(cal: String) = rules.firstOrNull { it.calendar == cal }?.words?.any { has(text, it) } == true
        if (matches(ABBY)) return ABBY
        if (matches(TA)) return TA
        // A course code ("MATH 314") is a class thing.
        if (courseIn(text) != null) return CLASSES
        rules.firstOrNull { r -> r.words.any { has(text, it) } }?.let { return it.calendar }
        return if (fromPeople) PERSONAL else null
    }

    fun orgIn(text: String): String? {
        courseIn(text)?.let { return it }
        return orgs.firstOrNull { has(text, it) }
    }

    /** On the skip list (things you don't attend)? [day] is the event's day, if known. */
    fun skipped(text: String, day: DayOfWeek?): Boolean = skips.any { s ->
        s.words.any { has(text, it) } && (!s.weekdaysOnly || (day != null && day.value <= 5))
    }

    fun mentionsAlreadyThere(text: String): Boolean = alreadyThere.any { has(text, it) }

    /**
     * Names the way the skill does: "MATH 314 – Exam 2", "Lunabotics – Workday", "FLL – Team Meeting".
     * En dash with spaces. Personal plans keep their own words ("Breakfast with Maddock").
     */
    fun title(org: String?, what: String, calendar: String?): String {
        val w = what.trim().trimEnd('.', '!', '?').replace(Regex("\\s+"), " ").take(60)
        val nice = w.split(' ').joinToString(" ") { word ->
            if (word.length > 3 && word.lowercase() !in smallWords && word.all { it.isLowerCase() || !it.isLetter() }) word.replaceFirstChar { it.uppercase() } else word
        }.replaceFirstChar { it.uppercase() }
        if (org == null || calendar == PERSONAL) return nice
        if (nice.contains(org, ignoreCase = true)) return nice
        return "$org – $nice"
    }
}
