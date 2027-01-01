package dev.landen.env.ideas

import java.time.DayOfWeek

/**
 * Turns what you type after holding a card ("don't suggest stuff like this", "practices are never for
 * me", "only if they ask me") into a [Taste] the app can follow exactly. No AI: it knows a few ways of
 * saying it, shows what it understood before you save, and says so when it didn't get it.
 */
object TasteParser {
    /** [taste] = null: not understood. [missed]: a part of it that was left out, so the preview can say so. */
    data class Heard(val taste: Taste?, val missed: String? = null, val hint: String? = null)

    private val only = Regex("\\b(only|unless|except( when| if)?)\\b")
    private val negative = Regex(
        "\\b(don'?t|do not|doesn'?t|stop|no more|no|never|quit|not|less|fewer|hide|ignore|skip|hate|mute|block|enough|remove|useless|irrelevant|isn'?t|aren'?t|annoying|junk|spam|pointless|without|nothing|sick of|tired of|leave out)\\b",
    )
    private val positive = Regex("\\b(more|always|keep|do (suggest|recommend|show|ask)|i (do )?(like|want|need)|good|yes|show me|important|exactly)\\b")

    private val chat = Regex("\\b(this|the|that|these) (group ?chat|chat|group|gc|channel|thread|conversation|convo|club|team|server)\\b|\\b(from|in) (here|there)\\b")
    private val everywhere = Regex("\\b(any|every|all|other) (chat|group|gc|app|conversation)s?\\b|\\b(anywhere|everywhere|anyone|anybody|at all|in general|period|no matter (who|where))\\b|\\bever\\b")
    private val sender = Regex("\\bfrom (her|him|them|this person|this guy|this girl|this sender)\\b|\\b(she|he) (sends|says|asks|texts)\\b")
    private val apps = listOf(
        Regex("\\bgroup ?me\\b") to ("com.groupme.android" to "GroupMe"), Regex("\\bsnap(chat)?s?\\b") to ("com.snapchat.android" to "Snapchat"),
        Regex("\\bslack\\b") to ("com.Slack" to "Slack"), Regex("\\binsta(gram)?\\b") to ("com.instagram.android" to "Instagram"),
        Regex("\\boutlook\\b") to ("com.microsoft.office.outlook" to "Outlook"), Regex("\\bgmail\\b") to ("com.google.android.gm" to "Gmail"),
        Regex("\\be?-?mails\\b|\\bfrom (my )?e?-?mail\\b") to (Tastes.MAIL to "email"),
        Regex("\\bdiscord\\b") to ("com.discord" to "Discord"),
    )

    private val toYou = Regex(
        "\\b(ask(s|ed|ing)? me|for me|(to|at) me|me directly|directly|my name|mention(s|ed)? me|says landen|i'?m (asked|invited|tagged|mentioned)|invite(s|d)? me|need(s)? me|involve(s)? me|about me|involves me)\\b",
    )
    private val notToYou = Regex(
        "\\b(aren'?t|isn'?t|not|never|weren'?t|wasn'?t)( \\w+)? (for|to|at|asking|about|directed at|meant for|talking to) me\\b|\\bnot mine\\b|\\b(for|to|asking|meant for|about) (someone|somebody|other|everyone|everybody|the (whole|entire) (group|chat)|other people)( else)?\\b|\\bwhole group\\b|\\bnothing to do with me\\b|\\bdon'?t involve me\\b",
    )
    private val timed = Regex("\\b(a |an |the |specific |actual |real |exact )*(time|hour|clock time)\\b")
    private val dayed = Regex("\\b(a |an |the |specific |actual |real |exact )*(date|day|due date|deadline)\\b")

    /** Things the rules have no way to check, so they say so instead of guessing. */
    private val tooFine = Regex("\\b(weekends?|weekdays?|weeks?|months?|hours?|minutes?|nights?|mornings?|evenings?|afternoons?|(too )?(far|early|late|soon)|more than|less than|\\d+|away)\\b")
    private val dayNames = listOf("mondays?", "tue(s|sdays?)", "wed(s|nesdays?)", "thu(rs?|rsdays?)", "fri(days?)?", "sat(s|urdays?)", "sundays?").mapIndexed { i, r -> Regex("\\b(?:on |every |any |an? )*$r\\b") to setOf(DayOfWeek.of(i + 1)) }
    private val weekParts = listOf(Regex("\\b(?:on |during |over |an? |the |any )*weekends?\\b") to Times.WEEKEND, Regex("\\b(?:on |during |an? |the |any )*(?:week ?days?|school (?:nights?|days?))\\b") to Times.WEEKDAYS)
    private val clock = Regex("\\b(before|earlier than|after|later than|past) (?:(noon|midnight)|(\\d{1,2})(?::(\\d\\d))? ?(am|pm|a\\.m\\.?|p\\.m\\.?|o'?clock)?(?![\\p{L}\\d:])(?! ?(?:days?|weeks?|hours?|minutes?|mins?|people|times)\\b))")
    private val dayParts = listOf(
        Regex("\\b(?:in the |early |on |the )*mornings?\\b") to (240 to 720), Regex("\\b(?:in the |on |the )*afternoons?\\b") to (720 to 1020),
        Regex("\\b(?:in the |on |the )*evenings?\\b") to (1020 to 1440), Regex("\\b(?:late |at |during the |in the )+nights?\\b|(?<=days? )nights?\\b") to (1080 to 240),
    )
    private val oneTime = Regex("\\b(this|next|last) (mon|tues?|wed|thu|fri|sat|sun|week|month|morning|afternoon|evening)")
    private val cant = Regex("\\b(can'?t|cannot|busy|i work|i'?m working|i have (class|work|church|practice)|i sleep( in)?|i'?m asleep)\\b")

    /** The times in [s], and [s] without them. Null when it names none. */
    private fun timesIn(s: String, notThese: String): Pair<Times, IntRange>? {
        var first = s.length; var last = -1
        fun Regex.hit(): MatchResult? = find(s)?.takeIf { it.value.trim() !in notThese }?.also { first = minOf(first, it.range.first); last = maxOf(last, it.range.last) }
        val days = (weekParts + dayNames).filter { it.first.hit() != null }.flatMap { it.second }.toSet()
        var from: Int? = null; var to: Int? = null
        clock.findAll(s).forEach { m ->
            first = minOf(first, m.range.first); last = maxOf(last, m.range.last)
            val before = m.groupValues[1] in setOf("before", "earlier than")
            val half = m.groupValues[5].take(1)
            val hour = m.groupValues[3].toIntOrNull()
            val minute = when {
                m.groupValues[2] == "noon" -> 720
                m.groupValues[2] == "midnight" -> if (before) 1440 else 0
                hour == null || hour > 23 -> return null
                hour > 12 || hour == 0 -> hour * 60
                // No am or pm: "before 9" is the morning, "after 9" the evening. The preview shows the guess.
                else -> (hour % 12 + (if (half == "p" || (half != "a" && (!before || hour == 12 || hour < 5))) 12 else 0)) * 60
            } + (m.groupValues[4].toIntOrNull() ?: 0)
            if (before) to = minute else from = minute
            if (!before && minute == 0) to = 240
        }
        if (from == null && to == null) dayParts.firstOrNull { it.first.hit() != null }?.let { from = it.second.first; to = it.second.second }
        return if (last < 0) null else Times(days, from, to) to first..last
    }

    private val wrong = Regex("\\b((got|has|have) .{0,20}wrong|(is|was|are|its|it's) (wrong|incorrect|off by)|wrong (time|day|date|name|chat|place)|duplicates?|(was|is|its|it's|here) (here |in here )?twice|same (one|thing) (again|twice))\\b")
    private val aboutOnly = Regex("\\b(?:only\\b.*?\\b(?:if|when)|unless|except(?: if| when| for)?) (?:(?:it'?s |they'?re |it is |they are |that'?s |its )(?:about |for |an? |the |some )*|about |for )(?:an? |the |some )*([a-z][a-z' /]{2,40}?)\\W*$")
    /** The whole of it: "not for me", "this isn't for me". */
    private val shortNo = Regex("^\\W*(this|that|these|those|it)?('?s| is| are)? ?(not|isn'?t|aren'?t) (really )?(for me|my thing|my job|relevant( to me)?)\\W*$")
    private val done = Regex("\\b(already (have|had|on|in|there|added|got|know)|(on|in) my calendar already)\\b")
    private val talk = Regex("\\b(already happened|happened|in the past|is over|talking|chatting|joking|a joke|(isn'?t|not|aren'?t) (even )?(a |an |real |actual )*(plans?|events?|tasks?|to-?dos?))\\b")
    private val makeTodo = Regex("\\b(make|turn) (it|this|that|these|those|them|stuff like this) (into )?(a |an )?(to-?dos?|tasks?)\\b")
    private val makePlan = Regex("\\b(make|turn) (it|this|that|these|those|them|stuff like this) (into )?(a |an )?(calendar )?(events?|plans?)\\b")

    private val sortWords = listOf(
        Regex("\\b(invit(e|es|ation|ations)|asking if i'?m (coming|going|free))\\b") to setOf(Sort.Invite),
        Regex("\\b(announcements?)\\b") to setOf(Sort.Notice),
        Regex("\\b(when |if )?(random |other )?(people|someone|somebody) (just )?(ask|asks|asking|want|wants|need|needs)(?! me)( for)?( (stuff|things|help|favors|something))?\\b") to setOf(Sort.Ask, Sort.GroupAsk),
        Regex("\\b(deadlines?|due dates?)\\b") to setOf(Sort.Deadline),
        Regex("\\b(requests?|favou?rs?|chores?|errands?)\\b") to setOf(Sort.Ask, Sort.GroupAsk),
        Regex("\\b(to-?dos?|to dos?|tasks?)\\b") to setOf(Sort.Ask, Sort.GroupAsk, Sort.Deadline),
        Regex("\\b(events?|plans|calendar( stuff| things?| events?)?)\\b") to setOf(Sort.Invite, Sort.Notice),
    )

    private val asTodo = Regex("\\b(as|be|into|on|to|in|onto) (an? |my |the )?(to-?dos?|to do|task|list)( list)?\\b|\\b(not|never|instead of|don'?t (put|add|want)( \\w+)?)( an?| my| the| on| to| for)* calendar\\b")
    private val asPlan = Regex("\\b(as|be|into|on|to|in|onto) (an? |my |the )?(calendar|event|plan)\\b|\\b(not|instead of)( an?| my| the| on| to)* (to-?do|task)( list)?\\b")

    private val likeThis = Regex("\\b(like (this|that|these|those)|this (one|stuff|kind|type|sort)|these|those|this|that(?! (starts?|begins?|happens?|goes|costs?|needs?|is|are|isn'?t|aren'?t|has|have|do|does|don'?t|doesn'?t|says?|asks?|someone|people)\\b)|(this|that) (kind|type|sort) of \\w+|similar)\\b")
    private val because = Regex("\\b(because|since|cause|cuz|coz|bc|b/c|as i|i'?m not|i am not|i don'?t (go|do|care|need|play|have)|they'?re|it'?s|its|that'?s)\\b")

    private val empty = (
        "suggest suggests suggested suggesting suggestion suggestions recommend recommends recommending recommendation recommendations show showing give giving tell telling ask asks asking " +
            "stuff thing things like kind kinds type types sort sorts of message messages texts text about me my mine i i'm im i've to the a an and or for from in on at it its it's please pls plz anything everything " +
            "something nothing anymore more again want need care really just is are be been do does did don't dont doesn't not no never stop quit less fewer hide ignore skip hate mute block enough remove when if they " +
            "them their people someone somebody anyone everybody everyone who that this these those there here with without so such than too also only unless except always keep good yes useless irrelevant relevant " +
            "annoying junk spam pointless you your we us he she him her his isn't isnt aren't arent any all every ever some one ones way have has had will would should could can can't cant get gets getting got " +
            "going go sends send says say asked invited what whatever which where how why um uh hey ok okay lol tbh honestly actually literally even much many lot lots of as by card cards review app put add make made " +
            "making to-do todo to-dos todos task tasks list calendar event events plan plans chat chats group groups gc channel thread conversation time date day directly name mention mentions other others matter person guy girl " +
            "sick tired leave out important exactly similar anywhere everywhere period general phone notification notifications reminder reminders random new old thanks thank landen start starts starting begin begins happen happens happening goes scheduled up into onto be it'll sure think know mean means whole else notify let see mentioned tagged club team server instead post posts posting posted was were been being already already now today there's theres i've i'd youre you're they're theyre dont suggesting telling listed list"
        ).split(' ').toSet()

    fun parse(said: String, f: CardFacts, id: String, now: Long): Heard {
        val words = said.trim().take(Taste.MAX_SAID)
        var s = " " + words.lowercase().replace('’', '\'').replace(Regex("\\s+"), " ") + " "
        if (s.isBlank() || s.trim().length < 3) return Heard(null)

        // "Lunabotics", "Sam": names on the card.
        val nameOfPlace = f.placeName.lowercase()
        val nameOfSender = f.sender?.lowercase().orEmpty()
        fun names(n: String) = n.length >= 2 && Regex("(?<![\\p{L}])" + Regex.escape(n) + "(?![\\p{L}])").containsMatchIn(s)
        val senderFirst = nameOfSender.split(' ').first()

        val app = apps.firstOrNull { it.first.containsMatchIn(s) }?.second ?: (f.app to f.appLabel).takeIf { f.appLabel.length > 3 && Regex("\\b(from|on|in) ${Regex.escape(f.appLabel.lowercase())}\\b").containsMatchIn(s) }
        val saidSender = f.isGroup && nameOfSender.isNotEmpty() && (sender.containsMatchIn(s) || names(nameOfSender) || (senderFirst.length > 2 && names(senderFirst)))
        val saidChat = chat.containsMatchIn(s) || names(nameOfPlace) || (!f.isGroup && (sender.containsMatchIn(s) || (senderFirst.length > 2 && names(senderFirst))))
        val saidAll = everywhere.containsMatchIn(s)

        if (done.containsMatchIn(s)) return Heard(null, hint = "Tap “Already on my calendar” below for that one.")
        if (talk.containsMatchIn(s)) return Heard(null, hint = "That one shouldn't have been here. I can't make a rule out of it, but No counts it against this kind.")

        if (wrong.containsMatchIn(s)) return Heard(null, hint = "You can tap the card to fix its name or day. I can't learn from that kind of mistake yet.")

        // "On weekends", "before 9am": taken out first, so what's left says the rest.
        val once = oneTime.find(s)?.takeIf { it.value !in nameOfPlace }
        if (once != null) return Heard(null, once.value.trim(), "I can't do just one day. No puts this one away.")
        val found = timesIn(s, nameOfPlace)
        var times = found?.first
        val timeWords = found?.second?.let { s.substring(it).trim() }
        var onlyThen = false
        if (found != null) {
            val o = only.find(s)?.range?.takeIf { it.first < found.second.first }
            if (o != null) {
                val between = s.substring(o.last + 1, found.second.first.coerceAtLeast(o.last + 1))
                if (between.split(Regex("[^\\p{L}\\p{N}'-]+")).any { it.length >= 3 && it !in empty }) return Heard(null, timeWords)
                onlyThen = true
            }
            s = (dayParts.map { it.first } + weekParts.map { it.first } + dayNames.map { it.first }).fold(clock.replace(s, " ")) { t, r -> r.replace(t) { m -> if (m.value.trim() in nameOfPlace) m.value else " " } }.replace(Regex("\\s+"), " ")
        }

        // "Only show these if it's a meeting", "nothing unless it's about lunch".
        val onlyIf = aboutOnly.find(s)?.groupValues?.get(1)?.trim()?.split(' ', '/')?.filter { it.length >= 3 && it !in empty && it != "or" }.orEmpty()

        if (onlyIf.isNotEmpty() && tooFine.containsMatchIn(aboutOnly.find(s)!!.value)) return Heard(null, aboutOnly.find(s)!!.groupValues[1].trim())

        // Which way it goes.
        val needs = when {
            notToYou.containsMatchIn(s) -> Need.ToYou
            Regex("\\b(without|no|don'?t have|doesn'?t have|missing)( \\w+)? ").containsMatchIn(s) && Regex("\\b(without|no|(don'?t|doesn'?t) have|missing) (${timed.pattern.removePrefix("\\b")})").containsMatchIn(s) -> Need.HasTime
            Regex("\\b(without|no|(don'?t|doesn'?t) have|missing) (${dayed.pattern.removePrefix("\\b")})").containsMatchIn(s) -> Need.HasDay
            only.containsMatchIn(s) -> s.substring(only.find(s)!!.range.first).let { tail -> if (toYou.containsMatchIn(tail)) Need.ToYou else if (timed.containsMatchIn(tail)) Need.HasTime else if (dayed.containsMatchIn(tail)) Need.HasDay else null }
            else -> null
        }
        var missed: String? = null
        val wish = when {
            makeTodo.containsMatchIn(s) -> Wish.AsTodo
            makePlan.containsMatchIn(s) -> Wish.AsPlan
            shortNo.containsMatchIn(s) -> Wish.Never
            needs != null -> { if (times != null && !onlyThen) { missed = timeWords; times = null }; Wish.OnlyIf }
            onlyThen && onlyIf.isEmpty() -> Wish.OnlyIf
            onlyIf.isNotEmpty() -> Wish.OnlyAbout
            // "Only tell me about exams and homework."
            only.find(s)?.let { it.value == "only" && it.range.first < 12 } == true && Regex("\\b(about|show|suggest|want|care about|for|recommend)\\b").containsMatchIn(s) && !Regex("\\bif\\b|\\bwhen\\b").containsMatchIn(s) -> Wish.OnlyAbout
            asPlan.containsMatchIn(s) && !Regex("\\b(don'?t|never|stop)\\b").containsMatchIn(s) -> Wish.AsPlan
            asTodo.containsMatchIn(s) && (!Regex("\\b(don'?t|never|stop)\\b").containsMatchIn(s) || Regex("calendar").containsMatchIn(s) && !likeCalendarOnly(s)) -> Wish.AsTodo
            Regex("\\b(don'?t|do not|never|stop|no|quit) (\\w+ ){0,3}(miss|hide|skip|ignore|lose)\\b").containsMatchIn(s) -> Wish.Always
            only.containsMatchIn(s) -> {
                // "...unless they change the time": the first half is clear, the second isn't.
                val at = only.find(s)!!.range.first
                missed = s.substring(at).trim()
                val head = s.substring(0, at)
                if (!negative.containsMatchIn(head)) return Heard(null, missed)
                s = "$head "
                Wish.Never
            }
            Regex("\\bmore (of |like |stuff|things)").containsMatchIn(s) && !Regex("\\b(no|not|don'?t|stop|any) (\\w+ )?(any )?more\\b").containsMatchIn(s) -> Wish.Always
            negative.containsMatchIn(s) || (times != null && cant.containsMatchIn(s)) -> Wish.Never
            positive.containsMatchIn(s) -> Wish.Always
            else -> return Heard(null)
        }

        // What it's about: words of your own, or this card.
        val reason = because.find(s)?.range?.first?.takeIf { it > 12 }
        val main = if (reason != null) s.substring(0, reason) else s
        var rest = main
        for (n in listOf(nameOfPlace, nameOfSender, senderFirst)) if (n.length > 2) rest = rest.replace(Regex("(?<![\\p{L}])" + Regex.escape(n) + "('s)?(?![\\p{L}])"), " ")
        apps.forEach { rest = it.first.replace(rest, " ") }
        val sorts = if (wish == Wish.AsTodo || wish == Wish.AsPlan) emptySet() else sortWords.filter { it.first.containsMatchIn(rest) }.flatMap { it.second }.toSet()
        sortWords.forEach { rest = it.first.replace(rest, " ") }
        if (times != null) rest = cant.replace(rest, " ")
        if (tooFine.containsMatchIn(rest)) return Heard(null, tooFine.find(rest)!!.value)
        val own = if (wish == Wish.OnlyAbout && onlyIf.isNotEmpty()) onlyIf.take(4) else rest.split(Regex("[^\\p{L}\\p{N}'-]+")).map { it.trim('\'', '-') }.filter { it.length >= 3 && it !in empty }.distinct()
        // "stuff like this" with a word from the card narrows it to that word; words of its own stand by themselves.
        val points = likeThis.containsMatchIn(everywhere.replace(chat.replace(sender.replace(main, " "), " "), " "))
        val fromCard = own.filter { Tastes.hears(it, f) }
        val about = when {
            own.isEmpty() -> emptyList()
            wish == Wish.OnlyAbout && onlyIf.isNotEmpty() -> own
            points && fromCard.isNotEmpty() -> fromCard
            points -> { missed = missed ?: own.joinToString(" "); emptyList() }
            else -> own.take(4)
        }
        if (wish == Wish.OnlyAbout && (about.isEmpty() || times != null)) return Heard(null, missed ?: timeWords)
        val wholePlace = own.isEmpty() && sorts.isEmpty() && !points && (saidSender || saidChat || app != null)
        val (topicWords, topicSorts) = when {
            about.isNotEmpty() -> about to sorts
            sorts.isNotEmpty() && !points -> emptyList<String>() to sorts
            wholePlace -> emptyList<String>() to emptySet()
            // Nothing but a need ("only if they ask me"): about everything in that place.
            (wish == Wish.OnlyIf || times != null) && !points -> emptyList<String>() to sorts
            else -> listOf(f.topic).filter { it.isNotBlank() } to setOf(f.sort)
        }

        // Where: what you said; else your own words count everywhere, and "like this" counts in this chat.
        val where = when {
            saidAll && !saidChat -> Where.Everywhere
            saidSender && !saidChat -> Where.Sender
            saidChat -> Where.Chat
            app != null -> Where.App
            about.isNotEmpty() && !points && wish != Wish.OnlyAbout -> Where.Everywhere
            else -> Where.Chat
        }
        // "Never suggest anything from anyone" is what the switch in Settings is for.
        if (where == Where.Everywhere && own.isEmpty() && sorts.isEmpty() && !points && wish == Wish.Never && times == null) return Heard(null)
        val taste = Taste(
            id = id, wish = wish, where = where,
            place = when (where) { Where.Everywhere -> null; Where.Chat -> f.place; Where.Sender -> f.sender; Where.App -> app!!.first },
            placeName = when (where) { Where.Everywhere -> null; Where.Chat -> f.placeName; Where.Sender -> f.sender; Where.App -> app!!.second },
            words = topicWords, sorts = topicSorts, need = needs, said = words, at = now, times = times,
        )
        return Heard(taste, missed)
    }

    /** "Don't put calendar stuff from here" is a no to plans, not a wish for to-dos. */
    private fun likeCalendarOnly(s: String) = !Regex("\\b(put|add) (this|that|it|these|stuff)\\b|\\binstead\\b|\\bto-?do\\b").containsMatchIn(s)
}
