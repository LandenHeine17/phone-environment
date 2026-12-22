package dev.landen.env.todo

import dev.landen.env.notifications.model.Promo
import dev.landen.env.notifications.model.Section
import java.time.Instant
import java.time.ZoneId
import java.time.ZonedDateTime

/** What the detector looks at: one message or one email, already redacted. Plain Kotlin. */
data class DetectInput(
    val packageName: String,
    val appLabel: String,
    val section: Section,
    /** Chat sender or email sender. */
    val sender: String?,
    /** Email subject, or the chat name. */
    val title: String?,
    /** The message text (or the email preview). */
    val text: String,
    val postTime: Long,
    val isConversation: Boolean,
    val isSelf: Boolean = false,
)

data class TodoSuggestion(
    val title: String,
    val dueAt: Long?,
    val hasTime: Boolean,
    val datePhrase: String?,
    /** For learning: app + the task word that triggered it, e.g. "com.groupme.android|bring". */
    val patternKey: String,
    val score: Double,
    /** Canvas due dates skip the suggestion step. */
    val autoAdd: Boolean,
)

/**
 * Rules-first to-do detector: a pure function, so it's unit tested against samples.
 * A suggestion needs a task word ("due", "submit", "bring", "can you"...) and usually a date,
 * weighted by Feed section: School and Clubs high, People medium, Noise never.
 * Detection rules are your call; this is a starting point.
 */
object TodoDetector {

    const val CANVAS = "com.instructure.candroid"

    /** Deadline words that are enough on their own in School and Clubs. */
    private val standalone = listOf(
        "due", "deadline", "submit", "submission", "turn in", "hand in", "rsvp", "sign up", "signup",
        "register", "fill out", "permission slip", "don't forget", "dont forget", "do not forget",
        "remember to", "required", "mandatory",
    )

    /** Strong task words that still need a date ("Exam 2 grade posted" isn't a to-do). */
    private val strong = listOf(
        "complete the", "assignment", "homework", "hw", "quiz", "exam", "midterm", "final", "lab report", "project",
        "reminder", "make sure", "payment", "pay", "apply", "application", "registration", "turned in",
    )

    /** Asks and errands: need a date (or a direct ask in School/Clubs). */
    private val weak = listOf(
        "bring", "can you", "could you", "would you", "will you", "can u", "could u", "need you to", "please",
        "pls", "plz", "pick up", "drop off", "send me", "send it", "email me", "call me", "text me", "meet",
        "meeting", "practice", "rehearsal", "show up", "be there", "come to", "buy", "get the", "grab", "need to",
        "have to", "gotta", "should", "schedule", "appointment",
    )

    /** Things that look like tasks but almost never are. */
    private val negative = Regex(
        "(?i)\\b(lol|lmao|haha|jk|unsubscribe|liked your|started following|is typing|sale|% off|deal|promo|newsletter|" +
            "your order|has shipped|delivered|tracking|verification|sign[- ]in|log[- ]?in|password|security alert)\\b",
    )

    private val wordCache = HashMap<String, Regex>()
    private fun wordRegex(w: String): Regex = wordCache.getOrPut(w) {
        Regex("(?i)(?<![\\p{L}\\p{N}])" + Regex.escape(w) + "(?![\\p{L}\\p{N}])")
    }

    private fun findWord(text: String, words: List<String>): String? = words.firstOrNull { wordRegex(it).containsMatchIn(text) }

    fun detect(input: DetectInput, zone: ZoneId = ZoneId.systemDefault()): TodoSuggestion? = runCatching { detectUnsafe(input, zone) }.getOrNull()

    private fun detectUnsafe(input: DetectInput, zone: ZoneId): TodoSuggestion? {
        if (input.isSelf) return null
        if (input.section == Section.Noise) return null
        val body = input.text.replace('\u2019', '\'').trim()
        val subject = input.title?.replace('\u2019', '\'')?.trim().orEmpty()
        val full = if (input.isConversation) body else listOf(subject, body).filter { it.isNotEmpty() }.joinToString("\n")
        if (full.length < 4) return null
        if (negative.containsMatchIn(full) && input.packageName != CANVAS) return null
        // Ads and promotions never become to-dos ("Redeem your points by Friday").
        if (!input.isConversation && Promo.looksLikeAd(full)) return null

        val standaloneWord = findWord(full, standalone)
        val strongWord = standaloneWord ?: findWord(full, strong)
        val weakWord = if (strongWord == null) findWord(full, weak) else null
        val word = strongWord ?: weakWord ?: return null

        val posted = ZonedDateTime.ofInstant(Instant.ofEpochMilli(input.postTime), zone)
        val date = DateParser.parse(full, posted)

        val sectionWeight = when (input.section) {
            Section.School, Section.Clubs -> 1.0
            Section.People -> 0.6
            Section.Updates -> 0.5
            Section.Noise -> 0.0
        }
        var score = sectionWeight * (if (strongWord != null) 0.7 else 0.4)
        if (date != null) score += 0.4 * sectionWeight + 0.1
        if (input.packageName == CANVAS) score += 0.3
        // Past-due by more than a day is old news.
        if (date != null && date.at.toInstant().toEpochMilli() < input.postTime - 24 * 3600_000L) return null

        val threshold = when (input.section) {
            Section.School, Section.Clubs -> 0.65
            Section.People -> 0.55
            else -> 0.6
        }
        // Without a date, only a deadline word in School/Clubs counts.
        if (date == null && (standaloneWord == null || input.section !in setOf(Section.School, Section.Clubs))) return null
        if (score < threshold) return null

        val autoAdd = input.packageName == CANVAS && date != null && standaloneWord != null
        return TodoSuggestion(
            title = titleFor(input, subject, body, word),
            dueAt = date?.at?.toInstant()?.toEpochMilli(),
            hasTime = date?.hasTime == true,
            datePhrase = date?.phrase,
            patternKey = "${input.packageName}|${word.lowercase()}",
            score = score,
            autoAdd = autoAdd,
        )
    }

    /** Email: the subject. Chat: "Sender: the sentence with the task word". Max ~90 characters. */
    fun titleFor(input: DetectInput, subject: String, body: String, word: String): String {
        val raw = when {
            !input.isConversation && subject.isNotEmpty() && subject != input.sender -> {
                val sentence = sentenceWith(body, word)
                if (sentence != null && !wordRegex(word).containsMatchIn(subject) && subject.length < 40) "$subject: $sentence" else subject
            }
            else -> {
                val sentence = sentenceWith(body, word) ?: body
                val who = input.sender?.takeIf { it.isNotBlank() }
                if (who != null && input.isConversation) "$who: $sentence" else sentence
            }
        }
        val oneLine = raw.replace(Regex("\\s+"), " ").trim().trimEnd('.')
        return if (oneLine.length <= 90) oneLine else oneLine.take(87).trimEnd() + "…"
    }

    private fun sentenceWith(text: String, word: String): String? {
        val parts = text.split(Regex("(?<=[.!?])\\s+|\\n+")).map { it.trim() }.filter { it.isNotEmpty() }
        return parts.firstOrNull { wordRegex(word).containsMatchIn(it) } ?: parts.firstOrNull()
    }
}

/** Stop suggesting patterns you keep dismissing. */
object TodoLearning {
    fun isMuted(accepted: Int, dismissed: Int): Boolean = dismissed >= 3 && dismissed > accepted * 2
}
