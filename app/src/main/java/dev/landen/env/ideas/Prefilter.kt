package dev.landen.env.ideas

import dev.landen.env.notifications.model.Promo
import dev.landen.env.notifications.model.Section
import dev.landen.env.todo.DateParser
import java.time.Instant
import java.time.ZoneId
import java.time.ZonedDateTime

/**
 * Step 1, inside the listener: plain Kotlin that costs a regex. About 95% of notifications stop here.
 * Apps and chats you switched off never get this far.
 */
object Prefilter {
    const val CANVAS = "com.instructure.candroid"

    enum class Verdict { Keep, NoSignal, Off, Skip }

    private val eventWords = listOf(
        "meeting", "meet up", "meetup", "practice", "workday", "work day", "rehearsal", "game", "dinner", "lunch",
        "breakfast", "brunch", "rsvp", "are you coming", "you coming", "who's in", "whos in", "who is in", "invite",
        "invited", "party", "exam", "final", "midterm", "office hours", "service", "study session", "hangout", "hang out",
        "movie", "concert", "interview", "appointment", "shift", "event", "gathering", "retreat", "competition",
        "tournament", "scrimmage", "kickoff", "kick off", "social", "small group", "bible study", "worship",
        "can you make it", "see you", "show up", "come to", "join us", "sign up", "signup",
    )
    private val wordRegex = Regex(
        "(?i)(?<![\\p{L}])(" + eventWords.joinToString("|") { it.split('\'').joinToString("['’]?") { part -> Regex.escape(part) } } + ")(?![\\p{L}])",
    )

    fun hasEventWord(text: String): Boolean = wordRegex.containsMatchIn(text)

    /**
     * @param skipApps apps switched off in Settings → Calendar ideas.
     * @param skipChats chats switched off with a long-press ("Don't scan this chat").
     * @param lockParty Lock Party's own package: its notifications are never touched. Apps it blocks are read normally.
     */
    fun check(
        input: IdeaInput,
        skipApps: Set<String>,
        skipChats: Set<String>,
        lockParty: String?,
        zone: ZoneId = ZoneId.of(CalendarRules.ZONE),
    ): Verdict {
        if (input.packageName in skipApps) return Verdict.Off
        if (input.threadKey != null && input.threadKey in skipChats) return Verdict.Off
        if (input.sourceKey in skipChats) return Verdict.Off
        if (input.isSelf || input.hadCode) return Verdict.Skip
        if (input.section == Section.Noise && !input.fromShare) return Verdict.Skip
        if (input.packageName == lockParty) return Verdict.Skip
        // Your Canvas sync app owns class deadlines.
        if (input.packageName == CANVAS) return Verdict.Skip
        val text = combined(input)
        if (text.length < 6) return Verdict.NoSignal
        // Ads and promotions are never plans ("Double points this Saturday!"). Chats are never ads.
        if (!input.isConversation && !input.fromShare && Promo.looksLikeAd(text)) return Verdict.Skip
        if (hasEventWord(text)) return Verdict.Keep
        val posted = ZonedDateTime.ofInstant(Instant.ofEpochMilli(input.postTime), zone)
        return if (DateParser.parse(text, posted) != null) Verdict.Keep else Verdict.NoSignal
    }

    fun combined(input: IdeaInput): String =
        if (input.isConversation) input.text else listOfNotNull(input.title, input.text).filter { it.isNotBlank() }.joinToString("\n")
}
