package dev.landen.env.ideas

import org.json.JSONArray
import org.json.JSONObject

/** What learning needs to know about one card. Plain facts; [text] is only looked at, never kept. */
data class CardFacts(
    /** The chat, or everything from one sender for email. */
    val place: String,
    val placeName: String,
    val sender: String?,
    val app: String,
    val appLabel: String,
    val sort: Sort,
    val topic: String,
    val kind: IdeaKind,
    val title: String,
    val text: String,
    val isGroup: Boolean,
    val hasDay: Boolean,
    val hasTime: Boolean,
) {
    /** Aimed at you, not at a room. */
    val toYou: Boolean get() = Regex("(?i)\\blanden\\b").containsMatchIn(text) || (!isGroup && (sort == Sort.Ask || sort == Sort.Invite))
}

/** Which cards something you explained is about. */
enum class Where { Chat, Sender, App, Everywhere }

/** What you want for them. */
enum class Wish {
    Never,
    /** Only when [Need] holds. */
    OnlyIf,
    /** Only what's about these words. */
    OnlyAbout,
    Always,
    /** "Put these on my to-do list, not my calendar." */
    AsTodo,
    AsPlan,
    /** Your words as they are, for the on-phone AI to read with each new card. The rules can't use these. */
    Note,
}

enum class Need(val words: String) { ToYou("they ask you directly"), HasDay("there's a day"), HasTime("there's a time") }

/** One thing you explained by holding a card. */
data class Taste(
    val id: String,
    val wish: Wish,
    val where: Where,
    /** The chat's key, the sender's name or the app's package; null for everywhere. */
    val place: String?,
    val placeName: String?,
    /** Any of these (and close relatives: "practice" also means rehearsal). Empty = whatever it's about. */
    val words: List<String> = emptyList(),
    /** Only these kinds of message. Empty = any. */
    val sorts: Set<Sort> = emptySet(),
    val need: Need? = null,
    /** What you typed. */
    val said: String,
    val at: Long,
    /** A part of it only the on-phone AI can follow ("on weekends"). */
    val missed: String? = null,
) {
    fun toJson(): JSONObject = JSONObject().put("id", id).put("wish", wish.name).put("where", where.name)
        .put("place", place ?: JSONObject.NULL).put("placeName", placeName ?: JSONObject.NULL)
        .put("words", JSONArray(words)).put("sorts", JSONArray(sorts.map { it.name })).put("need", need?.name ?: JSONObject.NULL)
        .put("said", said).put("at", at).put("missed", missed ?: JSONObject.NULL)

    companion object {
        const val MAX_SAID = 300

        fun fromJson(o: JSONObject): Taste? {
            fun str(k: String) = if (o.isNull(k)) null else o.optString(k).take(MAX_SAID).ifEmpty { null }
            fun list(k: String) = o.optJSONArray(k)?.let { a -> (0 until a.length()).map { a.optString(it).take(60) }.filter { it.isNotEmpty() } }.orEmpty()
            val where = Where.entries.firstOrNull { it.name == o.optString("where") } ?: return null
            val place = str("place")
            if (where != Where.Everywhere && place == null) return null
            return Taste(
                id = str("id") ?: return null,
                wish = Wish.entries.firstOrNull { it.name == o.optString("wish") } ?: return null,
                where = where, place = place, placeName = str("placeName"),
                words = list("words").take(12), sorts = list("sorts").mapNotNull { Sort.parse(it) }.toSet(),
                need = Need.entries.firstOrNull { it.name == str("need") }, said = str("said").orEmpty(), at = o.optLong("at"), missed = str("missed"),
            )
        }
    }
}

/** How often you said yes and no to one kind of thing in one place. */
data class Tally(val yes: Int = 0, val no: Int = 0)

/** What learning says about a new card. */
data class Verdict(val quiet: Boolean, val why: String? = null, val kind: IdeaKind? = null) {
    companion object { val ASK = Verdict(false) }
}

/** The rules of learning. Plain Kotlin; [TasteStore] keeps the numbers. */
object Tastes {
    fun key(place: String, sort: Sort, topic: String) = "$place\t${sort.name}\t$topic"

    /**
     * Newest explanation first, then what you said no to. One No quiets that kind of message from that
     * chat, except when it was aimed at you: a friend asking you to dinner once more is worth a second
     * No. Three Noes to different things of one kind quiet the kind. Twice as many yeses open it again.
     */
    fun judge(f: CardFacts, tastes: List<Taste>, tally: Map<String, Tally>): Verdict {
        var kind: IdeaKind? = null
        for (t in tastes.sortedByDescending { it.at }) {
            if (t.wish == Wish.OnlyAbout) {
                if (inPlace(t, f) && t.words.none { hears(it, f) }) return Verdict(true, "You said: “${t.said}”")
                continue
            }
            if (!about(t, f)) continue
            when (t.wish) {
                Wish.Never -> return Verdict(true, "You said: “${t.said}”")
                Wish.OnlyIf -> if (t.need != null && !holds(t.need, f)) return Verdict(true, "You said: “${t.said}”")
                Wish.Always -> return Verdict(false, kind = kind)
                Wish.AsTodo -> if (kind == null) kind = IdeaKind.Task
                Wish.AsPlan -> if (kind == null && f.hasDay) kind = IdeaKind.Event
                Wish.Note, Wish.OnlyAbout -> Unit
            }
        }
        val quiet = isQuiet(f.place, f.sort, f.topic, f.toYou, tally)
        return Verdict(quiet, if (quiet) "You said no to ${kindName(f.sort, f.topic)} from ${f.placeName}" else null, kind)
    }

    /** Your own words that fit where this message came from and that the rules can't (fully) follow, for the AI. */
    fun notes(tastes: List<Taste>, input: IdeaInput): List<String> = tastes.sortedByDescending { it.at }.filter { it.wish == Wish.Note || it.missed != null }.filter { t ->
        when (t.where) {
            Where.Everywhere -> true
            Where.Chat -> t.place == input.placeKey
            Where.Sender -> t.place.equals(input.sender, ignoreCase = true)
            Where.App -> t.place == input.packageName || (t.place == MAIL && input.packageName in MAIL_APPS)
        }
    }.map { it.said }.distinct()

    fun isQuiet(place: String, sort: Sort, topic: String, toYou: Boolean, tally: Map<String, Tally>): Boolean {
        val t = tally[key(place, sort, topic)] ?: Tally()
        if (t.no > 2 * t.yes && t.no >= (if (toYou) 2 else 1)) return true
        val all = tally.filterKeys { it.startsWith("$place\t${sort.name}\t") }.values
        val no = all.sumOf { it.no }
        return no >= 3 && no > 2 * all.sumOf { it.yes } && all.count { it.no > 0 } >= 2
    }

    /** A kind of message from one place that your Noes quieted, for What I've learned. */
    data class Quieted(val key: String, val kind: String, val no: Int)

    fun quieted(tally: Map<String, Tally>): List<Quieted> = tally.mapNotNull { (key, t) ->
        val p = key.split('\t')
        val sort = p.getOrNull(1)?.let { Sort.parse(it) } ?: return@mapNotNull null
        if (t.no > 0 && isQuiet(p[0], sort, p.getOrElse(2) { "" }, toYou = false, tally)) Quieted(key, kindName(sort, p.getOrElse(2) { "" }), t.no) else null
    }.sortedByDescending { it.no }

    fun holds(n: Need, f: CardFacts): Boolean = when (n) { Need.ToYou -> f.toYou; Need.HasDay -> f.hasDay; Need.HasTime -> f.hasTime }

    private fun inPlace(t: Taste, f: CardFacts): Boolean = when (t.where) {
        Where.Everywhere -> true
        Where.Chat -> t.place == f.place
        Where.Sender -> t.place.equals(f.sender, ignoreCase = true)
        Where.App -> t.place == f.app || (t.place == MAIL && f.app in MAIL_APPS)
    }

    /** Is this explanation about this card? */
    fun about(t: Taste, f: CardFacts): Boolean {
        if (!inPlace(t, f)) return false
        if (t.wish == Wish.OnlyAbout) return true
        if (t.sorts.isNotEmpty() && f.sort !in t.sorts) return false
        return t.words.isEmpty() || t.words.any { hears(it, f) }
    }

    /** Is [word], or a close relative, in the card or its message? */
    fun hears(word: String, f: CardFacts): Boolean {
        val all = relatives(word)
        val text = (f.title + "\n" + f.topic + "\n" + f.text).lowercase().replace('’', '\'')
        val stems = text.split(Regex("[^\\p{L}\\p{N}']+")).map { stem(it) }.toSet()
        return all.any { w -> if (' ' in w) text.contains(w) else stem(w) in stems }
    }

    const val MAIL = "mail"
    val MAIL_APPS = setOf("com.google.android.gm", "com.microsoft.office.outlook", "com.samsung.android.email.provider")

    /** Words you'd mean together. Saying one means all of them; the preview says so. */
    private val families = listOf(
        listOf("practice", "rehearsal", "training"),
        listOf("dinner", "supper"),
        listOf("exam", "final", "midterm", "quiz", "test"),
        listOf("homework", "assignment", "hw"),
        listOf("party", "kickback", "pregame"),
        listOf("game", "match", "scrimmage"),
        listOf("meeting", "sync", "standup", "town hall"),
        listOf("workday", "work day", "build night", "work night"),
        listOf("church", "worship", "bible study", "small group", "service"),
        listOf("payment", "pay", "venmo", "zelle", "dues", "rent", "bill", "statement", "invoice"),
        listOf("ride", "drive", "airport", "pick me up"),
        listOf("groceries", "grocery", "milk", "store", "grab", "buy"),
        listOf("fundraiser", "donation", "donate", "fundraising"),
        listOf("survey", "evaluation", "feedback form", "questionnaire", "poll"),
        listOf("appointment", "dentist", "doctor", "clinic", "checkup"),
        listOf("workshop", "webinar", "info session", "seminar", "career fair"),
    )
    /** Saying the big word means everything in it; not the other way around ("no dinners" leaves lunch alone). */
    private val wide = mapOf(
        "food" to listOf("food", "dinner", "lunch", "breakfast", "brunch", "supper", "meal", "pizza", "tacos", "snack", "potluck", "bbq"),
        "meal" to listOf("meal", "dinner", "lunch", "breakfast", "brunch", "supper"),
        "sport" to listOf("sports", "basketball", "football", "volleyball", "soccer", "hockey", "baseball", "softball", "intramural", "tournament", "scrimmage", "game", "match"),
        "school" to listOf("school", "exam", "final", "midterm", "quiz", "homework", "assignment", "class", "lecture", "lab", "recitation"),
        "money" to listOf("money", "payment", "pay", "venmo", "zelle", "dues", "rent", "bill", "statement", "invoice", "owe"),
    )
    fun relatives(word: String): List<String> {
        val w = word.lowercase().trim()
        wide[stem(w)]?.let { return it }
        return families.firstOrNull { fam -> fam.any { stem(it) == stem(w) } } ?: listOf(w)
    }

    /** Rough: "practices" and "practice", "parties" and "party", "fundraising" and "fundraise" are one word. */
    fun stem(w: String): String = w.lowercase().trim('\'').removeSuffix("'s").let {
        when {
            it.length > 4 && it.endsWith("ies") -> it.dropLast(3) + "y"
            it.length > 4 && (it.endsWith("ches") || it.endsWith("shes") || it.endsWith("sses") || it.endsWith("xes") || it.endsWith("zes")) -> it.dropLast(2)
            it.length > 3 && it.endsWith("s") && !it.endsWith("ss") -> it.dropLast(1)
            else -> it
        }
    }

    // --- In words ---

    private val people = setOf("call", "text", "email", "message", "remind", "ask", "tell", "help", "let", "cover")
    private val alone = setOf("sign up", "signup", "rsvp", "register", "apply", "vote", "schedule", "respond", "reply", "help", "clean", "drive")

    /** "practice announcements", "dinner invites", "asks to send something". */
    fun kindName(sort: Sort, topic: String): String = when (sort) {
        Sort.Ask, Sort.GroupAsk -> (if (sort == Sort.GroupAsk) "group asks to " else "asks to ") + topic + (if (topic in alone) "" else if (topic in people) " someone" else " something")
        Sort.Deadline -> "due dates"
        Sort.Invite -> if (topic.isBlank() || topic == "meet up") "invites" else "$topic invites"
        Sort.Notice -> if (topic.isBlank() || topic == "plans") "announcements" else "$topic announcements"
    }

    /** What an explanation does, as a whole sentence. Shown before you save it and in What I've learned. */
    fun describe(t: Taste): String {
        val place = when (t.where) {
            Where.Everywhere -> "from anywhere"
            Where.App -> if (t.place == MAIL) "from email" else "from ${t.placeName ?: "that app"}"
            else -> "from ${t.placeName ?: "that chat"}"
        }
        val oneKind = t.sorts.size == 1 && t.words.size == 1
        val what = when {
            oneKind -> kindName(t.sorts.first(), t.words.first())
            t.words.isNotEmpty() && t.sorts.isEmpty() -> "anything about ${orList(t.words.flatMap { relatives(it).take(4) }.distinctBy { it.replace(" ", "") })}"
            t.words.isNotEmpty() -> "${sortsName(t.sorts)} about ${orList(t.words.flatMap { relatives(it).take(4) }.distinctBy { it.replace(" ", "") })}"
            t.sorts.isNotEmpty() -> sortsName(t.sorts)
            else -> "anything"
        }
        return when (t.wish) {
            Wish.Never -> "Never suggest $what $place."
            Wish.OnlyIf -> "Only suggest $what $place when ${t.need?.words ?: "it fits"}."
            Wish.OnlyAbout -> "Only suggest $what $place."
            Wish.Always -> "Always ask about $what $place."
            Wish.AsTodo -> "Offer $what $place as a to-do first."
            Wish.AsPlan -> "Offer $what $place for the calendar first."
            Wish.Note -> "The phone's AI reads your words with every new suggestion."
        }
    }

    private fun sortsName(s: Set<Sort>): String = orList(s.map { k ->
        when (k) { Sort.Ask -> "asks"; Sort.GroupAsk -> "group asks"; Sort.Deadline -> "due dates"; Sort.Invite -> "invites"; Sort.Notice -> "announcements" }
    }.let { if (it.containsAll(listOf("asks", "group asks"))) it - "group asks" else it }.let { if (it.containsAll(listOf("asks", "due dates"))) (it - "asks" - "due dates") + "to-dos" else it }
        .let { if (it.containsAll(listOf("invites", "announcements"))) (it - "invites" - "announcements") + "plans" else it })

    private fun orList(l: List<String>): String = when (l.size) { 0 -> "anything"; 1 -> l[0]; else -> l.dropLast(1).joinToString(", ") + " or " + l.last() }

    /** What to say after a No, so you know what it did. */
    fun afterNo(f: CardFacts, tally: Map<String, Tally>): String {
        val kind = kindName(f.sort, f.topic)
        return if (isQuiet(f.place, f.sort, f.topic, f.toYou, tally)) "No more $kind from ${f.placeName}"
        else "Okay. One more No and $kind from ${f.placeName} stop"
    }
}
