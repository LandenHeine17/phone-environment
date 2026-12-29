package dev.landen.env.voice

import dev.landen.env.todo.DateParser
import java.time.ZonedDateTime

/** What you want done, before anyone in your contacts has been looked up. */
sealed interface Command {
    data class Todo(val task: String) : Command
    /** For your Notes page. [text] is null when you only said "take a note"; you get asked. */
    data class Note(val text: String?) : Command
    data class Call(val who: String) : Command
    /** [say] is null when you only said who ("text Abby"); you get asked what to say. */
    data class Text(val who: String, val say: String?) : Command
    /** [seconds] null when you didn't say how long; you get asked. */
    data class Timer(val seconds: Int?, val label: String?) : Command
    data class Alarm(val wish: SpokenAlarm.Wish) : Command
}

/**
 * Reads the plain ways of saying it: "add milk to my to-do list", "remind me to…", "call mom",
 * "text Abby I'm running late", "tell Abby…", "set a timer for 5 minutes", "make a note: …". Pure, tested. Anything looser is left to the
 * on-phone model ([CommandPrompt]).
 */
object CommandRules {

    /** [sure] false = a fair guess; the model gets a look first when there is one. */
    data class Reading(val command: Command, val sure: Boolean)

    private fun rx(p: String) = Regex("(?i)$p")

    private val LEAD = rx(
        "^(?:(?:hey|ok|okay|um+|uh+|so|please|just|yo|alright|now)\\b[,.]?\\s+|(?:can|could|would|will) you\\s+(?:please\\s+)?|go ahead and\\s+|" +
            "i(?:'d| would) like (?:you )?to\\s+|i want (?:you )?to\\s+|i need you to\\s+|let's\\s+|phone\\s?env\\s+)",
    )
    private val TAIL = rx("[,\\s]+(?:please|thanks|thank you|for me|real quick|right now)$")

    private const val LIST = "(?:(?:my|the|a)\\s+)?(?:(?:to[- ]?do|to[- ]do[- ]|task|tasks|grocery|shopping)[- ]?(?:list|lists|s)?|list|tasks)"
    private const val ITEM = "(?:a |an |another )?(?:new )?(?:to[- ]?do|task|reminder)(?: item)?"
    private const val DAY = "(?:today|tonight|tomorrow(?: (?:morning|afternoon|evening|night))?|(?:on |this |next )?(?:monday|tuesday|wednesday|thursday|friday|saturday|sunday)|in \\w+ days?)(?: at [\\d:]+ ?(?:[ap]\\.?m\\.?)?)?|at [\\d:]+ ?(?:[ap]\\.?m\\.?)?"

    /**
     * Anything you call a note goes to Notes; "remind me", "remember" and "don't forget" stay to-dos.
     * "add a note to my list" isn't one.
     */
    private const val SAYS = "(?:[:,]|\\bthat says\\b|\\bsaying\\b|\\bthat\\b|\\babout\\b|\\bto\\b|\\bof\\b)?"
    private val NOTE_ONLY = rx("^(?:(?:add|make|take|write|create|start|new|jot down)\\s+)?(?:a |an |another )?(?:new |quick )?(?:note|google keep note|keep note)(?: to self| down)?$")
    private val NOTES = listOf(
        rx("^(?:add|make|take|write|create|start|jot down)\\s+(?:a |another )?(?:new |quick )?(?:google )?(?:keep )?note(?: to self| (?:in|to|on) (?:my )?google keep| in keep)?(?!\\s+(?:to|on|in|onto)\\s+$LIST\\b)\\s*$SAYS\\s+(.+)$"),
        rx("^(?:new |quick )?note(?: to self| down)?\\s*$SAYS\\s+(.+)$"),
        rx("^(?:add|put|save|write|stick|throw)\\s+(.+?)\\s+(?:to|in|on|into)\\s+(?:my |the )?(?:notes|google keep|keep|google keep notes|keep notes)$"),
        rx("^(?:add|write|save)\\s+(?:to|in)\\s+(?:my |the )?(?:notes|google keep|keep|keep notes)[,:]?\\s+(?:that )?(.+)$"),
    )
    private val WRITE_DOWN = rx("^(?:write|jot) down[,:]?\\s+(?:that )?(.+)$")

    /** These name your list, so they win over everything but a note. */
    private val TODO_LIST = listOf(
        rx("^(?:add|put|stick|throw|write)\\s+(.+?)\\s+(?:to|on|in|onto|down on)\\s+$LIST$"),
        rx("^(?:add|put)\\s+(.+?)\\s+(?:my\\s+)?to[- ]?do[- ]list$"),
        rx("^(?:add|put)\\s+(?:to|on)\\s+$LIST[,:]?\\s+(?:that i (?:need|have) to |to )?(.+)$"),
    )
    private val TODO_SURE = listOf(
        rx("^(?:add|make|create|set|new)\\s+$ITEM\\s*(?:to|for|called|that says|saying|:|,)?\\s+(.+)$"),
        rx("^(?:new )?(?:to[- ]do|todo|task)[:,]?\\s+(.+)$"),
        rx("^(?:remind me|don't let me forget|do not let me forget|don't forget|do not forget|remember|i can't forget)[,:]?\\s+(?:that i (?:need|have) to |to |about |that )?(.+)$"),
    )
    /** The day comes first or last: it goes at the end of the to-do ("Call the bank tomorrow at 5"). */
    private val DAY_THEN_TASK = rx("^(?:remind me|(?:add|make|create|set)\\s+$ITEM)\\s+(?:for |on )?($DAY)\\s+(?:to |about |that )(.+)$")
    private val LIST_THEN_DAY = rx("^(?:add|put|stick|throw)\\s+(.+?)\\s+(?:to|on)\\s+$LIST\\s+(?:for |by |on )?($DAY)$")

    private val TODO_LIKELY = listOf(
        rx("^add\\s+(.+)$"),
        rx("^((?:buy|get|grab|pick up|drop off|finish|email|clean|wash|fix|print|order|pay|submit|turn in|study|do|make|schedule|book|return|charge|water|take|bring|check|start|practice|update|write|read|go to|work on|look up|look into|sign up|register|renew|cancel|move|pack|mail|ship|replace|install|wrap)\\s+.+)$"),
        rx("^i(?:'ve)?\\s*(?:gotta|got to|need to|have to|should|must|ought to|really need to|still need to|still have to)\\s+(.+)$"),
    )

    private val CALL = listOf(
        rx("^(?:call|phone|dial|ring|ring up|call up)\\s+(.+)$"),
        rx("^give\\s+(.+?)\\s+a\\s+(?:call|ring|buzz|phone call)$"),
        rx("^(?:make|place|start)\\s+a\\s+(?:phone\\s+)?call\\s+to\\s+(.+)$"),
        rx("^get\\s+(.+?)\\s+on\\s+the\\s+(?:phone|line)$"),
    )

    private const val SAYING = "(?:saying|that says|and say|and tell (?:her|him|them)|to say|which says|telling (?:her|him|them))(?: that)?"
    private val TEXT_SPLIT = listOf(
        rx("^(?:text|message|sms)\\s+(.+?)\\s+$SAYING\\s+(.+)$"),
        rx("^(?:send|shoot|write)\\s+(?:a\\s+)?(?:quick\\s+)?(?:text|message|text message)\\s+to\\s+(.+?)\\s+$SAYING\\s+(.+)$"),
        rx("^(?:send|shoot|write)\\s+(.+?)\\s+a\\s+(?:quick\\s+)?(?:text|message|text message)\\s+$SAYING\\s+(.+)$"),
        rx("^let\\s+(.+?)\\s+know\\s+(?:that\\s+|about\\s+)?(.+)$"),
    )
    /** Name and message run together; the name is worked out from your contacts. */
    private val TEXT_RUN = listOf(
        rx("^(?:text|message|sms)\\s+(.+)$"),
        rx("^(?:send|shoot|write)\\s+(?:a\\s+)?(?:quick\\s+)?(?:text|message|text message)\\s+to\\s+(.+)$"),
    )
    private val TEXT_TO = rx("^(?:send|shoot|write)\\s+(.+?)\\s+a\\s+(?:quick\\s+)?(?:text|message|text message)(?:\\s+(.+))?$")
    private val TELL = rx("^(tell|ask)\\s+(.+)$")

    private val NOT_PEOPLE = setOf("me", "us", "myself", "it", "that", "this", "everyone", "everybody", "people", "someone", "somebody", "them", "him", "her")
    private val DATE_FIRST = rx("^(?:$DAY)\\s+(?:about|to|and|that|when)\\b.*")

    private val SEND = rx("^send\\s+(.+)$")
    private val JUST_ITEM = rx("^(?:$ITEM|$LIST|something|that|this|it)$")
    private val ASKS = rx("^(?:what|when|where|who|why|how|which|is|are|do|does|did|can|could|will|would|should|tell|show|play|open|turn)\\b.*")

    /** @param tail also drop a closing "please" or "thanks" (kept for texts, where it may be the message). */
    fun tidy(heard: String, tail: Boolean = true): String {
        var s = heard.replace('’', '\'').replace(Regex("\\s+"), " ").trim().trimEnd('.', '!', ',', ' ')
        while (true) {
            val next = s.replace(LEAD, "").let { if (tail) it.replace(TAIL, "") else it }.trim()
            if (next == s || next.isEmpty()) return s
            s = next
        }
    }

    /**
     * @param isPerson how well some words match one of your contacts, 0..1.
     */
    fun read(heard: String, now: ZonedDateTime, isPerson: (String) -> Float): Reading? {
        val s = tidy(heard)
        if (s.isEmpty()) return null

        // Before the to-dos: "add a timer for 5 minutes" starts like one.
        SpokenTimer.read(s)?.let { t -> return Reading(Command.Timer(t.seconds, t.label), sure = true) }
        SpokenAlarm.read(s, now)?.let { return Reading(Command.Alarm(it), sure = true) }

        DAY_THEN_TASK.find(s)?.let { m -> return todo("${m.groupValues[2]} ${m.groupValues[1]}", true) }
        LIST_THEN_DAY.find(s)?.let { m -> return todo("${m.groupValues[1]} ${m.groupValues[2]}", true) }
        if (NOTE_ONLY.matches(s)) return Reading(Command.Note(null), sure = true)
        for (r in NOTES) r.find(s)?.let { m -> return note(m.groupValues[1]) }
        for (r in TODO_LIST) r.find(s)?.let { m -> return todo(m.groupValues[1], true) }
        WRITE_DOWN.find(s)?.let { m -> return note(m.groupValues[1]) }
        for (r in TODO_SURE) r.find(s)?.let { m -> return todo(m.groupValues[1], true) }

        for (r in CALL) r.find(s)?.let { m -> return call(m.groupValues[1].trim(), now, isPerson) }

        val t = tidy(heard, tail = false)
        for (r in TEXT_SPLIT) r.find(t)?.let { m ->
            val who = m.groupValues[1].trim()
            if (isAPerson(who)) return text(who, m.groupValues[2], now, isPerson, retell = r === TEXT_SPLIT.last())
        }
        TEXT_TO.find(t)?.let { m ->
            val who = m.groupValues[1].trim()
            if (isAPerson(who)) return text(who, m.groupValues[2].takeIf { it.isNotBlank() }, now, isPerson)
        }
        for (r in TEXT_RUN) r.find(t)?.let { m ->
            val (who, say) = splitName(m.groupValues[1], isPerson)
            if (isAPerson(who)) return text(who, say, now, isPerson)
        }
        TELL.find(t)?.let { m ->
            val (who, say) = splitName(m.groupValues[2], isPerson)
            // "tell"/"ask" only means a text when it's someone you know.
            if (isAPerson(who) && isPerson(who) >= PeopleMatcher.GOOD) {
                val asking = m.groupValues[1].equals("ask", ignoreCase = true)
                val words = say?.let { if (asking) question(it) else it }
                val r = text(who, words, now, isPerson, retell = true)
                // "ask her what she thinks" didn't turn into a question to her: worth the model's look.
                return if (asking && words != null && THIRD.containsMatchIn(words)) r.copy(sure = false) else r
            }
        }
        for (r in TODO_LIKELY) r.find(s)?.let { m -> return todo(m.groupValues[1], false) }
        SEND.find(t)?.let { m ->
            val (who, say) = splitName(m.groupValues[1], isPerson)
            if (say != null && isPerson(who) >= PeopleMatcher.GOOD) return text(who, say, now, isPerson).copy(sure = false)
        }
        // "lab report due Thursday": a day and no question is most likely something to do.
        if (s.contains(' ') && !ASKS.matches(s) && DateParser.parse(s, now) != null) return todo(s, false)
        return null
    }

    private val THIRD = rx("\\b(she|he|they|she's|he's|they're|her|him|them)\\b")

    private fun isAPerson(who: String) = who.isNotBlank() && who.lowercase() !in NOT_PEOPLE

    private fun todo(raw: String, sure: Boolean): Reading? {
        val t = raw.trim().trimEnd('.', ',').removePrefix("to ").trim()
        return if (t.isEmpty() || JUST_ITEM.matches(t)) null else Reading(Command.Todo(capital(t).take(200)), sure)
    }

    private fun note(raw: String): Reading = Reading(Command.Note(noteText(raw)), sure = true)

    /** Your words as a note. Long ones are fine. */
    fun noteText(raw: String): String? = raw.trim().trimStart(':', ',', ' ').ifEmpty { null }?.let { capital(it).take(5_000) }

    private fun call(rest: String, now: ZonedDateTime, isPerson: (String) -> Float): Reading {
        if (number(rest) != null) return Reading(Command.Call(rest), true)
        val who = cleanWho(rest)
        val known = isPerson(who) >= PeopleMatcher.GOOD
        // "call the dentist tomorrow" is something to do later, not a call to make now.
        if (!known) {
            val dated = DateParser.parse(rest, now) != null
            val reason = Regex("(?i)\\s(about|to|regarding|and)\\s").find(rest)
            if (dated) return Reading(Command.Todo(capital("call $rest")), true)
            if (reason != null) {
                val first = cleanWho(rest.substring(0, reason.range.first))
                // "call mom about Christmas": calling her is still the thing to do.
                if (isPerson(first) >= PeopleMatcher.GOOD) return Reading(Command.Call(first), true)
                return Reading(Command.Todo(capital("call $rest")), false)
            }
        }
        return Reading(Command.Call(who), known)
    }

    private fun text(who: String, say: String?, now: ZonedDateTime, isPerson: (String) -> Float, retell: Boolean = false): Reading {
        val name = cleanWho(who)
        val known = isPerson(name) >= PeopleMatcher.GOOD
        // "text Abby tomorrow about dinner" is for later.
        if (say != null && !retell && DATE_FIRST.matches(say)) return Reading(Command.Todo(capital("text $who $say")), true)
        val words = say?.trim()?.removePrefix("that ")?.trim()?.ifEmpty { null }
        return Reading(Command.Text(name, words?.let { message(if (retell) toYou(it) else it) }), known)
    }

    /** Splits "Abby Smith I'm outside" into who and what, using your contacts. */
    internal fun splitName(rest: String, isPerson: (String) -> Float): Pair<String, String?> {
        val words = rest.trim().split(' ').filter { it.isNotEmpty() }
        if (words.isEmpty()) return "" to null
        val best = (minOf(4, words.size) downTo 1)
            .filter { n -> n == words.size || !words[n - 1].endsWith("'s", ignoreCase = true) }
            .map { n -> n to isPerson(words.take(n).joinToString(" ").trimEnd(',', ':')) }
            .filter { it.second >= PeopleMatcher.GOOD }
            // The longest exact name wins ("Abby Smith" over "Abby"); a close call goes to the better match.
            .maxByOrNull { it.second + it.first * 0.001f }
        val n = best?.first ?: if (words.size > 1 && (words[0].equals("my", ignoreCase = true) || words[0].endsWith("'s", ignoreCase = true))) 2 else 1
        val say = words.drop(n).joinToString(" ").trim().trimStart(',', ':', ' ')
        val clean = say.replace(rx("^$SAYING\\s+"), "").replace(rx("^that\\s+"), "").trim()
        return words.take(n).joinToString(" ").trimEnd(',', ':') to clean.ifEmpty { null }
    }

    private val WHO_TAIL = rx("[,\\s]+(?:back|now|on (?:speaker|speakerphone|the phone)|again|(?:on|at) (?:(?:her|his|their|the|my) )?(?:cell|cell phone|cellphone|mobile|phone|home|house|work|office)|(?:cell|mobile|home|work|office)(?: phone| number)?)$")

    fun cleanWho(who: String): String {
        var s = who.trim().trimEnd('.', ',', '?', '!')
        while (true) {
            val next = s.replace(WHO_TAIL, "").trim()
            if (next == s || next.isEmpty()) return s
            s = next
        }
    }

    /** "on her cell", "at work": which of their numbers you asked for. */
    fun wantedNumber(heard: String): PhoneNumber.Kind? = when {
        rx("\\b(cell|cellphone|mobile)\\b").containsMatchIn(heard) -> PhoneNumber.Kind.Mobile
        rx("\\b(at|on|on (?:her|his|their|the)|at (?:her|his|their|the)|'s) (home|house)\\b|\\bhome (phone|number)\\b").containsMatchIn(heard) -> PhoneNumber.Kind.Home
        rx("\\b(at|on|on (?:her|his|their|the)|at (?:her|his|their|the)) (work|office)\\b|\\bwork (phone|number)\\b").containsMatchIn(heard) -> PhoneNumber.Kind.Work
        else -> null
    }

    /** A spoken phone number ("402 555 0134", "911"), or null. */
    fun number(s: String): String? {
        val t = s.trim().trimEnd('.')
        if (!Regex("[+\\d][\\d\\s().-]*").matches(t)) return null
        val d = PeopleMatcher.digits(t)
        return d.takeIf { it.length in 7..15 || it in SHORT_NUMBERS }
    }
    private val SHORT_NUMBERS = setOf("911", "988", "211", "311", "411", "511", "611", "711", "811")

    // --- The words of a text ---

    /** "tell Abby I'll pick her up" → "I'll pick you up". Only the simple case: about you and one her/him/them. */
    internal fun toYou(say: String): String {
        val t = say.trim()
        if (!rx("^(?:i|i'm|i'll|i've|i'd|we|we're|we'll|we've)\\b.*").matches(t)) return t
        if (rx("\\b(she|he|they|she's|he's|they're)\\b").containsMatchIn(t)) return t
        val hits = rx("\\b(her|him|them|their|his)\\b").findAll(t).toList()
        if (hits.size != 1) return t
        val m = hits.single()
        val after = t.substring(m.range.last + 1).trim().substringBefore(' ').lowercase()
        val you = when (m.value.lowercase()) {
            "their", "his" -> "your"
            "her" -> if (after.isEmpty() || after in AFTER_YOU) "you" else "your"
            else -> "you"
        }
        return t.replaceRange(m.range, you)
    }
    private val AFTER_YOU = setOf(
        "up", "out", "at", "to", "in", "on", "from", "later", "soon", "tomorrow", "tonight", "today", "when", "after", "before", "so", "and", "a", "an", "the",
        "back", "there", "for", "with", "by", "if", "because", "this", "some", "now", "around", "about", "off", "here", "again", "outside", "next", "that", "my",
        "monday", "tuesday", "wednesday", "thursday", "friday", "saturday", "sunday",
    )

    private const val THEY = "(?:she|he|they)"

    /**
     * "ask Abby…" turned into what you'd write to her: "if she wants dinner" → "do you want dinner?",
     * "when she's coming home" → "when are you coming home?", "to pick me up" → "can you pick me up?".
     * Anything less simple stays as you said it.
     */
    internal fun question(say: String): String {
        val t = say.trim().trimEnd('?', '.')
        rx("^to\\s+(.+)$").find(t)?.let { return "can you ${it.groupValues[1]}?" }
        rx("^(if|whether|what|what time|when|where|why|how|who|how much|how many|which \\w+)\\s+$THEY('s|'re|'ll|'d)?\\s*(.*)$").find(t)?.let { m ->
            val wh = m.groupValues[1].lowercase().takeIf { it != "if" && it != "whether" }?.plus(" ").orEmpty()
            val short = m.groupValues[2].lowercase()
            val rest = m.groupValues[3].trim()
            val verb = rest.substringBefore(' ').lowercase()
            val after = rest.substringAfter(' ', "").trim()
            val q = when {
                short == "'s" || short == "'re" -> "are you $rest"
                short == "'ll" -> "will you $rest"
                short == "'d" -> "would you $rest"
                verb in setOf("is", "are") -> "are you $after"
                verb in setOf("was", "were") -> "were you $after"
                verb in setOf("can", "could", "will", "would", "should", "did") -> "$verb you $after"
                verb == "has" || verb == "have" -> "do you have $after"
                verb == "does" || verb == "do" -> "do you do $after"
                verb == "goes" || verb == "go" -> "do you go $after"
                verb in PLAIN_VERBS -> "do you $verb $after"
                verb.removeSuffix("s") in PLAIN_VERBS -> "do you ${verb.removeSuffix("s")} $after"
                else -> null
            }
            if (q != null) return "$wh$q".replace(Regex("\\s+"), " ").trim() + "?"
        }
        val w = rx("^(what|when|where|who|why|how|which)\\b.*").matches(t)
        return if (w) "$t?" else t
    }
    private val PLAIN_VERBS = setOf("want", "need", "like", "think", "know", "feel", "get", "leave", "work", "plan", "mind", "remember", "see", "eat", "live", "prefer")

    private val QUESTION = rx("^(?:are|is|do|does|did|can|could|will|would|should|what|what's|when|when's|where|where's|who|who's|why|how|how's|have you|has)\\b.*")

    /** First letter up, and a question mark when it reads like a question. */
    fun message(say: String): String {
        val t = say.trim().trimEnd(',', ' ')
        if (t.isEmpty()) return t
        val end = if (QUESTION.matches(t) && t.last() !in "?!.") "?" else ""
        return (capital(t) + end).take(600)
    }

    private fun capital(s: String) = s.trim().replaceFirstChar { it.uppercase() }
}
