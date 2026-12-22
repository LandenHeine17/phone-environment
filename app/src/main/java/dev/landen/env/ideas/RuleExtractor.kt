package dev.landen.env.ideas

import dev.landen.env.notifications.model.Section
import dev.landen.env.todo.DateParser
import java.time.Instant
import java.time.ZoneId
import java.time.ZonedDateTime

/**
 * Step 2 without a model: pulls the facts out with rules. Good at dates (DateParser), weaker at
 * "are you coming Sat?" and who it's for, so it stays the fallback and the prefilter after M13.
 */
object RuleExtractor {

    private val eventNouns = listOf(
        "team meeting", "general meeting", "club meeting", "meeting", "workday", "work day", "practice", "rehearsal",
        "game night", "game", "dinner", "lunch", "breakfast", "brunch", "party", "exam", "final exam", "final", "midterm",
        "office hours", "review session", "study session", "service", "hangout", "movie", "concert", "interview",
        "appointment", "shift", "TA hours", "competition", "tournament", "scrimmage", "kickoff", "retreat", "social",
        "small group", "bible study", "worship", "gathering", "town hall", "banquet", "workshop", "info session", "event", "class",
    )
    private val nounRegex = Regex(
        "(?i)(?<![\\p{L}])(" + eventNouns.sortedByDescending { it.length }.joinToString("|") { Regex.escape(it) } + ")(?![\\p{L}])",
    )

    private val taskVerbs = Regex(
        "(?i)\\b(bring|send|submit|sign up|signup|register|pay|rsvp by|fill out|turn in|hand in|email|drop off|pick up|buy|order|reply by|due)\\b",
    )
    private val invitedRegex = Regex(
        "(?i)(are you (coming|going|in|free|down)|you coming|can you (come|make it)|who'?s (in|coming|going)|who is (in|coming)|" +
            "anyone (want|wanna|coming)|wanna (come|go|get|grab|join|hang)|want to (come|join|grab|go)|join us|you down|rsvp|invite[sd]?\\b|let me know if you)",
    )
    private val goingRegex = Regex(
        "(?i)(see you (there|then|at)|you'?re (on|signed up|registered|confirmed|scheduled)|your (shift|appointment|interview|reservation) (is|has been)|" +
            "confirmed|is scheduled for|you have been scheduled)",
    )
    private val repeatRegex = Regex(
        "(?i)\\b(every (other )?(monday|tuesday|wednesday|thursday|friday|saturday|sunday|week|day|morning|night|mon|tue|tues|wed|thu|thur|thurs|fri|sat|sun)s?|weekly|each week|mondays|tuesdays|wednesdays|thursdays|fridays|saturdays|sundays)\\b",
    )
    private val whereRegex = Regex(
        "\\b(?:[Aa]t|[Ii]n|@)\\s+(?:the\\s+)?((?:[Rr]oom\\s+\\d+[A-Za-z]?)|(?:[A-Z][\\w'’&-]*(?:\\s+(?:[A-Z][\\w'’&-]*|\\d+[A-Za-z]?))*))",
    )
    private val withRegex = Regex("\\b((?i:breakfast|brunch|lunch|dinner|coffee|movie|hangout))\\s+with\\s+([A-Z][\\w'’-]+)")
    private val bringRegex = Regex("(?i)\\bbring\\s+(?:your\\s+|a\\s+|an\\s+|the\\s+)?([^.!?\\n]{2,60})")
    private val endRegex = Regex("(?i)(?:-|–|to|till|until)\\s*(\\d{1,2}(?::\\d{2})?\\s*(?:am|pm)?)\\b")
    private val questionTail = Regex("[?]\\s*$")
    private val timeWords = setOf(
        "noon", "midnight", "tonight", "today", "tomorrow", "monday", "tuesday", "wednesday", "thursday", "friday", "saturday", "sunday",
        "mon", "tue", "tues", "wed", "thu", "thur", "thurs", "fri", "sat", "sun", "january", "february", "march", "april", "may", "june",
        "july", "august", "september", "october", "november", "december", "jan", "feb", "mar", "apr", "jun", "jul", "aug", "sep", "sept",
        "oct", "nov", "dec", "the", "least", "all", "once", "first", "last", "this", "next",
    )

    fun extract(input: IdeaInput, rules: CalendarRules, zone: ZoneId = ZoneId.of(CalendarRules.ZONE)): Extraction {
        val text = Prefilter.combined(input).replace('’', '\'')
        val posted = ZonedDateTime.ofInstant(Instant.ofEpochMilli(input.postTime), zone)
        val date = DateParser.parse(text, posted)
        val noun = nounRegex.find(text)?.value
        val task = taskVerbs.find(text)
        val invited = invitedRegex.containsMatchIn(text)
        val confirmed = goingRegex.containsMatchIn(text)

        // "Bring a snack" at a time-and-place plan is a detail of the event; "bring X by Friday" is a task.
        val bringOnly = task?.value?.lowercase() == "bring"
        val kind = when {
            noun != null -> IdeaKind.Event
            task != null && date != null && !(bringOnly && date.hasTime) -> IdeaKind.Task
            date?.hasTime == true -> IdeaKind.Event
            else -> IdeaKind.None
        }
        val org = rules.orgIn(text) ?: input.title?.let { t -> rules.orgIn(t) }
        val withMatch = withRegex.find(text)
        val what = when (kind) {
            IdeaKind.Task -> taskTitle(text, task?.value)
            else -> withMatch?.let { "${it.groupValues[1].replaceFirstChar { c -> c.uppercase() }} with ${it.groupValues[2]}" }
                ?: noun?.let { cleanNoun(it) }
                ?: org
                ?: input.title?.takeIf { input.isGroup }?.let { "Plans in $it" }
                ?: "Plans"
        }
        val where = whereRegex.findAll(text)
            .map { m -> m.groupValues[1].trim().split(Regex("\\s+")).takeWhile { it.lowercase().trim(',', '.') !in timeWords }.joinToString(" ").trimEnd(',', '.') }
            .firstOrNull { w -> w.isNotEmpty() && !w.first().isDigit() && w.length <= 40 }
        val end = date?.let { endRegex.find(text.substring(minOf(text.length, text.indexOf(it.phrase).coerceAtLeast(0))))?.groupValues?.get(1) }

        var confidence = 0.35
        if (date != null) confidence += 0.2
        if (date?.hasTime == true) confidence += 0.15
        if (noun != null) confidence += 0.1
        if (org != null) confidence += 0.1
        if (!input.isConversation && input.section in setOf(Section.School, Section.Clubs)) confidence += 0.05
        if (questionTail.containsMatchIn(text) && !invited) confidence -= 0.1

        return Extraction(
            kind = kind,
            what = what,
            org = org,
            whenPhrase = date?.phrase,
            endPhrase = end,
            where = where,
            going = when {
                confirmed -> Going.Yes
                invited -> Going.Invited
                else -> Going.Unknown
            },
            repeats = repeatRegex.containsMatchIn(text),
            bring = bringRegex.find(text)?.groupValues?.get(1)?.trim()?.trimEnd(',', ';'),
            confidence = confidence.coerceIn(0.0, 0.95),
            byModel = false,
        )
    }

    private fun cleanNoun(n: String): String = when (n.lowercase()) {
        "work day" -> "Workday"
        "final" -> "Final Exam"
        else -> n
    }

    private fun taskTitle(text: String, verb: String?): String {
        val sentence = text.split(Regex("(?<=[.!?])\\s+|\\n+")).firstOrNull { verb != null && it.contains(verb, ignoreCase = true) } ?: text
        val fromVerb = if (verb != null) sentence.substring(sentence.indexOf(verb, ignoreCase = true).coerceAtLeast(0)) else sentence
        return fromVerb.replace(Regex("\\s+"), " ").trim().trimEnd('.', '!', '?').take(70).replaceFirstChar { it.uppercase() }
    }
}
