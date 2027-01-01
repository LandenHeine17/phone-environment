package dev.landen.env.ideas

import dev.landen.env.notifications.model.Section
import dev.landen.env.todo.DateParser
import java.time.Instant
import java.time.ZoneId
import java.time.ZonedDateTime

/**
 * Step 2: is there something in here for you? It says yes only when somebody needs something from
 * you, something is due, or there's a plan you could join. It reads one sentence at a time (a date in
 * one sentence and "meeting" in another are not a plan), knows talk from asking ("I have a final
 * tomorrow", "great workday today"), and puts a plan together across the last few lines of a chat
 * ("wanna get dinner" · "when" · "tomorrow at 7").
 *
 * Plain Kotlin, measured on the made-up chats in the tests (review_chats.txt).
 */
object RuleExtractor {
    /** How far back the chat counts as the same conversation. */
    const val TALK = 3 * 60 * 60_000L

    /** Your names, for "Priya will you..." (not you) and "Landen can you..." (you). */
    private val you = setOf("landen", "everyone", "everybody", "all", "guys", "yall", "y'all", "team", "folks", "anyone", "someone", "somebody")

    // --- Words ---

    private val eventNouns = listOf(
        "team meeting", "general meeting", "club meeting", "board meeting", "all-hands meeting", "meeting", "workday", "work day", "work night", "build night",
        "practice", "rehearsal", "recital", "build day", "work party", "game night", "movie night", "trivia night", "game", "match", "dinner", "supper", "lunch", "breakfast", "brunch",
        "coffee", "drinks", "party", "exam", "final exam", "final", "midterm", "quiz", "lab", "lecture", "recitation", "office hours", "review session",
        "study session", "study group", "study night", "service", "church", "hangout", "movie", "concert", "show", "interview", "appointment", "dentist appointment", "dentist", "doctor", "haircut", "checkup", "check-up", "eye exam", "flight", "track meet", "swim meet", "alumni meet", "shift", "TA hours",
        "competition", "tournament", "scrimmage", "tryouts", "kickoff", "retreat", "social", "small group", "bible study", "worship", "gathering",
        "town hall", "banquet", "workshop", "info session", "design review", "peer review", "code review", "critique", "demo day", "demo", "orientation", "ceremony", "graduation", "wedding", "potluck", "bbq", "cookout", "bonfire",
        "fundraiser", "standup", "stand-up", "sync", "launch", "test flight", "hike", "road trip", "field trip", "reservation", "webinar", "trip", "visit", "clinic", "outing", "tour", "gift exchange", "exchange", "presentation", "ceremony", "event", "class", "call",
    )
    private val nounRegex = words(eventNouns)

    /** "The final version", "class of 2030", "a tough call", "game changer": not something to go to. */
    private val notNoun = Regex(
        "(?i)^(final (version|number|project|grade|draft|score|stretch|result|copy|list|push|touch|week|day|exam grade|one)|finals|class (of|action|notes)|" +
            "game (changer|plan)|show (up|me|you|ed)|service (fee|charge|request)|event (deals|calendar)|social (media|security)|lab (report|notebook|coat|partner)|" +
            "practice (test|problem|exam|quiz)|quiz (grade|score)|exam (grade|score|room)|lunch break|coffee (maker|shop)|call (me|us|you|it|him|her|them|in|back)|party of|match (the|my|your)|trip (up|over)|visit (our|the|us|my)|exchange (rate|it|them)|tour(ing|ist))",
    )

    /** Things you can be asked to do. Only these count after "can you", so "can you believe" doesn't. */
    private const val DO =
        "bring|send|email|e-mail|text|call|message|submit|turn in|hand in|fill out|fill in|complete|finish|sign up|signup|sign|register|rsvp|apply|enroll|" +
            "pay|venmo|zelle|order|buy|get|grab|pick up|pick me up|pick|drop off|drop|print|upload|share|post|review|proofread|look over|look at|look into|check|fix|update|" +
            "turn (?:it|them|this|that|those|your [a-z]+) in|pick (?:it|them|this|that|those) up|drop (?:it|them|this|that|those) off|fill (?:it|this) out|unplug|run|lead|teach|host|present|sub|handle|do|write|make|bake|cook|book|reserve|schedule|set up|clean|wash|take out|take|feed|water|walk|move|help|cover|remind|ask|tell|let|return|give|lend|" +
            "be (?:home|there|here|ready|back|at)|lock up|lock|empty|clear|thank|3d print|rebase|merge|approve|restart|plug in|charge|install|download|test|build|order|find|put|reply|respond|confirm|vote|read|prepare|prep|mail|renew|cancel|come get|come pick|come help|drive|watch the|watch my|save|add|edit"
    /** The ones that make a request all by themselves at the start of a sentence ("Bring your laptops"). */
    private const val DO_FIRST =
        "vacuum|empty|clean|wash|take out|lock up|bring|send|email|text|submit|turn in|hand in|turn (?:it|them|this|that|those|your [a-z]+) in|pick (?:it|them|this|that|those) up|drop (?:it|them|this|that|those) off|fill (?:it|this) out|fill out|complete|finish|sign up|signup|register|rsvp|apply|enroll|pay|venmo|zelle|order|buy|grab|" +
            "pick up|drop off|print|upload|return|renew|remind|reply by|respond by|vote|proofread"

    private const val POLITE = "(?:please |pls |plz |just |also |maybe |possibly |quickly )*"
    private val canYou = Regex("(?i)\\b(?:can|could|would|will|might|think) (?:(you guys|you all|you|u|ya|yall|y'all|everyone|everybody|each of you|all of you)|(someone|anyone|somebody|anybody|one of you|any of you))(?: be able to)? $POLITE($DO)\\b(?! (?:it on|believe|not|crazy))")
    private val anyChance = Regex("(?i)\\b(?:any chance|any way|possible|think|wondering if|hoping|be great if|appreciate it if) (?:that )?(?:you|u) (?:can|could|would|might) $POLITE($DO)\\b")
    private val dontForget = Regex("(?i)\\b(?:don'?t forget|do not forget|remember|you'?ll need) ((?:the|your|a|an) [^,.!?]{3,50})")
    private val fromYou = Regex("(?i)\\bneeds? (?:a |an |your |some )?(?:quick |final )?(review|approval|look|signature|answer|reply|input|feedback|ok|sign-?off)(?: from (?:@?landen|you|u))\\b")
    private val youCan = Regex("(?i)\\b(?:you|u) can (?:still |just )?($DO)\\b")
    private val whoCan = Regex("(?i)\\b(?:who can|who could|who'?s able to|who is able to|who wants to|(?:^|[,.;!] |\\band )(?:someone|somebody|one of you)(?: please| pls)?) $POLITE($DO|play|come|go|stay|volunteer|join|work|host)\\b")
    private val wouldYouMind = Regex("(?i)\\b(?:would|do) (?:you|u) mind ([a-z]+ing)\\b")
    private val please = Regex("(?i)\\b(?:please|pls|plz) (?:just |also |remember to |make sure to |make sure you |don't forget to )*($DO)\\b")
    private val youNeed = Regex("(?i)\\b(?:(?:you|u|everyone|everybody|yall|y'all|you guys|you all) (?:guys |all )?(?:need to|needs to|have to|has to|must|gotta|should|are supposed to|'?re supposed to)|need (?:you|u|everyone|yall|y'all) to|want (?:you|u) to) $POLITE($DO)\\b")
    private val remember = Regex("(?i)\\b(?:don'?t forget to|do not forget to|remember to|make sure to|make sure (?:you|u|everyone|yall|y'all)|be sure to|reminder to) $POLITE($DO)\\b")
    private val first = Regex("(?i)^(?:hey|hi|also|and|so|ok|okay|yo|then|reminder|everyone|everybody|all|guys|yall|y'all|team|landen|\\W)*[,:!\\s]*($DO_FIRST)\\b(?! (?:it on|it back to|for (?:more|details)))")
    private val soDo = Regex("(?i)\\b(?:(?:so|and|then|also),? (?:please |just )*($DO) your|so (?:please |just )*($DO) the(?! (?:bus|train|elevator|stairs|day|time|night)))\\b")
    private val getItDone = Regex("(?i)\\bget (?:it|this|that|them|these) (?:done|fixed|checked|in|sorted|taken care of)\\b")
    /** "can I borrow your notes" */
    private val canI = Regex("(?i)\\b(?:can|could|may|mind if) i (?:please |maybe |just )*(borrow|have|get|use|see|copy|steal) ((?:your|the|a|an|some|that|those) [^,.!?]{2,50})")
    private val needYour = Regex("(?i)\\b(?:i |we |still |i still |we still )?need your ([a-z][a-z' -]{2,40}?)(?= (?:by|before|asap|today|tonight|tomorrow|end of|on|for)\\b|[.!?,]|$)")
    private val needBy = Regex("(?i)\\b(?:i|we) (?:still |also )?need (?:the |all |a |an |everyone'?s |all of your )([a-z][a-z' -]{2,40}?)(?= (?:by|before|asap|no later)\\b)")
    private val owe = Regex("(?i)\\b(?:you|u|everyone|everybody|yall|y'all) (?:still |all )?owes? (?:me|us)\\b ?([^,.!?]*)")
    private val closing = Regex("(?i)\\b(application|registration|sign-?ups?|form|survey|poll|rsvps?|enrollment|voting|submissions?|evaluations?|nominations?)s?\\b.*\\b(closes?|ends?|(is|are) open (until|till|through))\\b(.*)")
    private val needHelp = Regex("(?i)\\b(?:need|could use|want) (?:some |your |a )?(?:help|hand)\\b(?: with)? ?([a-z][a-z' -]{2,40})?")
    private val due = Regex("(?i)\\b(?:is|are|'s|'re|being|be)? ?due\\b(?! (?:for|to)\\b)|\\bdeadline\\b|\\b(?:(?:needs?|has|have) to|must) be (?:done|in|finished|submitted|turned in|signed|paid|completed|returned|renewed)\\b")
    private val noTask = Regex(
        "(?i)\\b(call (us|me crazy)|send it$|save (me |us )?(a |some )?(seat|spot|food)|let me know (when|if|what|how)|tell me about|get (home|better|some rest|some sleep|well|over it)|" +
            "make it\\b|(confirm|verify|update|reset) your (email|e-mail|account|address|password|identity|info|information|payment)|log ?in|sign in|rate (your|us|this)|review your (order|purchase|stay|trip|visit)|give me a (sec|second|minute|min)|take (care|your time|it easy)|(have|get) (a|some) (sec|second|minute|min|word|ride|bite|refill|hug|amen|picture)|help yourself|look at (this|that|him|her|them|you)|check (this|it) out|get this|make sure (someone|somebody))",
    )

    private val invited = Regex(
        "(?i)(are (you|u|yall|y'all) (guys )?(still )?(coming|going|in\\b|down|joining|gonna be there|able to make)|(you|u) (guys )?(coming|down)\\b|can (you|u) (guys )?(come|make it|join|play)|" +
            "\\b(you|u) (guys |all )?in( or| ?$|\\?)|(would|are|will) (you|u) (be )?(free|available|around|up for|down) (to|for)\\b|what (time|day) works|when works|can (you|u|we) (guys )?(all )?meet\\b|who'?s (in|coming|going|down|playing|free)|who is (in|coming|going|down)|\\b(you|u) (tryna|trying to|tryin to)\\b|who (wants|all wants)|(anyone|anybody|yall|y'all|you guys) (want|wanna|down|coming|free|up for)|" +
            "wanna\\b|(do )?(you|u) (guys )?(want|wanna|wannna)\\b|(^|[,.!?] |hey |hi |yo )want to\\b|join (us|me)\\b(?! in\\b)|come (with|over|hang|to|out|by|watch|join)|meet (me|us)\\b|welcome to (come|join)|(does|would|will) [^.!?]{3,40} work\\b[^.!]*\\?|if (you|u) (want|wanna|want to) (come|join|go|my extra|the extra|an extra|a ticket)|if (you|u) (came|could come)|mean a lot if|extra ticket|invited?\\b|you'?re invited|rsvp|let me know if you (can|want|'re|are)|" +
            "let us know if you can|hope to see you|(having|hosting) (everyone|everybody|people|friends|the family|family|some people|you|yall|y'all|the team|a few people) (over|for)\\b|love to have (you|u)|love for (you|u) to|(you|u) should (come|join|stop by)|hope (you|u) can (come|make)|come (see|visit)\\b|need (at least )?(\\d+|a few|some|one|two|three|more) (more )?(people|players|subs?)|looking for (volunteers|people|players|subs?|helpers)|let'?s\\b(?! (you|me|us|him|her|them|see|go+\\W*$|get it|f\\w+ go))|up for|(should we|shall we|how about|what about))",
    )
    /** What comes after "wanna", "let's go", "coming to": the plan's own words when no event word is there. */
    private val activity = Regex(
        "(?i)(?:wanna|want to|tryna|trying to|tryin to|let'?s|down to|up for|coming to|going to|come to|invited to|how about|join (?:us|me) (?:for|at)|should we)\\s+(?:please\\s+)?" +
            "(?:go to|go get|go|come to|come|get|grab|do|have|watch|see|play|hit|try|meet for|meet|hang out|hang)?\\s*(?:out |over )?(?:(?:to|for|the|a|an|my|our|some|your) )*([a-z][a-z'&-]*(?: [a-z][a-z'&-]*){0,3})",
    )
    private val meetAt = Regex("(?i)\\b(meet(?:ing)?(?: (?:me|us))?(?: up)?|be|show up|arrive|leave|leaving|heading out) (?:at|by|in|around|@|outside)\\b")

    private val going = Regex(
        "(?i)(see you (there|then|at)|you'?re (all set|booked|on|signed up|registered|confirmed|scheduled)|your (\\w+ )?(shift|appointment|interview|reservation|exam|flight|booking) (is|has been|on|at|time)|" +
            "confirmed|is scheduled for|you have been scheduled|(moved|scheduled|rescheduled|booked|signed|put|got) (you|u) (to|for|in|up|down|at)\\b|your flight( [a-z]{0,2} ?\\d{1,4})? (departs|leaves|is|on|to)\\b)",
    )
    private val reminder = Regex("(?i)\\b(don'?t forget|do not forget|remember|reminder)\\b")

    /** Talking about something that already happened, or how it was. */
    private val past = Regex(
        "(?i)\\b(was|wasn'?t|were|weren'?t|went|had|did|didn'?t|got|gave|came|saw|missed|won|lost|played|killed|bombed|failed|passed|posted|covered|uploaded|submitted|finished|started|" +
            "learned|showed up|signed up|turned out|destroyed|yesterday|last (night|week|weekend|time|month|year|mon|tues?|wed|thu|thurs|fri|sat|sun)\\w*|earlier today|this morning|ago|already|" +
            "thanks for|thank you|thx|congrat\\w*|photos from|recap)\\b",
    )
    private val praise = Regex(
        "(?i)(^\\W*(great|good|nice|fun|awesome|amazing|solid|crazy|insane|wild|happy|merry|congrats|omg|wow|love|loved|proud|shout ?out|gg)\\b(?! (time|day) to\\b)(?!,)|" +
            "\\b(so (fun|good|hard|dumb|boring|long|bad|nervous|excited|tired|mad|sick)|looks (so |really |kinda )?(dumb|fun|bad|good|boring|cool)|imagine|good luck|hope (your|the|that|it|things|everything)\\b|i hate|i love|pray for|wish me luck|kill(ed|ing)? me|can'?t wait to be done))",
    )
    /** It's their thing, not yours: "I have a final tomorrow", "your mom has a meeting", "my recital is Sunday". */
    private val theirs = Regex(
        "(?i)(\\b(i|we|he|she|they|it|mom|dad|your (mom|dad|brother|sister|uncle|aunt)|my (mom|dad|brother|sister|roommate|boss|friend|gf|bf|girlfriend|boyfriend)|(?-i:[A-Z][a-z]+))('ve got|'s got| have| has| had| got| gotta| need to| needs to| have to| has to|'ll be at| will be at| am at|'m at| can'?t (come|make|play|do|go))\\b(?! to go\\b))|" +
            "\\b(i'?m|i am|i'?ll|i will|i should|i might|i can|i could|i was|i just|im gonna|i'?m gonna|he'?s|she'?s|they'?re)\\b|" +
            "(^|[,;] |\\b(and|but|so|because|since) )my (\\w+ ){0,2}(is|are|starts|got|'s)\\b",
    )
    private val off = Regex("(?i)\\b(cancell?ed|cancell?ing|called off|scrubbed|postponed|rained out|(isn'?t|not|wasn'?t) (even )?due|no rush|not happening|no longer|no (meeting|practice|class|game|workday|rehearsal|service|lecture|lab)|(is|are) off\\b)")
    private val digest = Regex("(?i)(this week at|happening this week|upcoming events|event calendar|newsletter|new this month|this month at|weekly (digest|update|roundup)|follow us|view in browser|in this issue|series starts)")
    private val condition = Regex("(?i)\\b(whoever|if (you(?!'?re (going|coming))|anyone|anybody|u|interested|not)\\b|anyone who|for those who|in case)")

    private val repeatRegex = Regex(
        "(?i)\\b(every (other )?(monday|tuesday|wednesday|thursday|friday|saturday|sunday|week|day|morning|night|mon|tue|tues|wed|thu|thur|thurs|fri|sat|sun)s?|weekly|each week|mondays|tuesdays|wednesdays|thursdays|fridays|saturdays|sundays)\\b",
    )
    private val whereRegex = Regex(
        "\\b(?:[Aa]t|[Ii]n|@) +(?:the +)?((?:[Rr]oom +\\d+[A-Za-z]?)|(?:[A-Z][\\w'’&-]*(?: +(?:[A-Z][\\w'’&-]*|\\d+[A-Za-z]?))*))",
    )
    private val withRegex = Regex("\\b((?i:breakfast|brunch|lunch|dinner|coffee|movie|hangout|supper))\\s+with\\s+([A-Z][\\w'’-]+|grandma|grandpa|mom|dad)")
    private val bringRegex = Regex("(?i)\\bbring\\s+(?:your\\s+|a\\s+|an\\s+|the\\s+)?([^.!?\\n]{2,60})")
    private val endRegex = Regex("(?i)(?:-|–|to|till|until)\\s*(\\d{1,2}(?::\\d{2})?\\s*(?:am|pm)?)\\b")
    private val bareHour = Regex("(?i)\\b(?:at|@|around|like|by|for)\\s+(\\d{1,2})(?::(\\d{2}))?(?!\\s*(?:am|pm|a\\.m|p\\.m|people|of|min|hour|day|week|%|\\$|/|:|\\d|st\\b|nd\\b|rd\\b|th\\b))\\b")
    private val evening = setOf("dinner", "supper", "movie", "movie night", "party", "concert", "show", "game", "game night", "drinks", "practice", "meeting", "team meeting", "general meeting", "club meeting", "rehearsal", "hangout", "build night", "trivia night", "bible study", "small group", "social", "bonfire", "worship", "recital")
    private val morning = setOf("breakfast", "brunch", "church", "service", "class", "lecture", "standup", "stand-up")
    private val timeWords = setOf(
        "noon", "midnight", "tonight", "today", "tomorrow", "monday", "tuesday", "wednesday", "thursday", "friday", "saturday", "sunday",
        "mon", "tue", "tues", "wed", "thu", "thur", "thurs", "fri", "sat", "sun", "january", "february", "march", "april", "may", "june",
        "july", "august", "september", "october", "november", "december", "jan", "feb", "mar", "apr", "jun", "jul", "aug", "sep", "sept",
        "oct", "nov", "dec", "the", "least", "all", "once", "first", "last", "this", "next",
    )

    private fun words(list: List<String>) =
        Regex("(?i)(?<![\\p{L}'-])(" + list.sortedByDescending { it.length }.joinToString("|") { Regex.escape(it) } + ")(?![\\p{L}])")

    // --- Reading ---

    private data class Said(val text: String, val at: Long, val who: String?)

    /** One sentence that has something in it. [date] may still be missing. */
    private data class Found(
        val kind: IdeaKind,
        val sort: Sort,
        val topic: String,
        val what: String,
        val said: Said,
        val date: DateParser.Parsed?,
        val noun: String? = null,
        val invited: Boolean = false,
        val sure: Double = 0.0,
        /** Fine without a date ("can you send me the slides"). */
        val okUndated: Boolean = false,
        /** A new time for something said before. */
        val changes: Boolean = false,
    )

    fun extract(input: IdeaInput, rules: CalendarRules, zone: ZoneId = IdeaTime.zoneFor(input)): Extraction {
        val text = plain(Prefilter.combined(input))
        val now = sentences(input, text)
        val hits = join(now.mapNotNull { read(it, input, rules, zone) }, now, input, zone)
        if (!input.isConversation && !input.fromShare && nothingToDo.containsMatchIn(text)) return nothing(text)
        // An email that lists lots of things to do on campus is a bulletin, not a plan of yours.
        if (!input.isConversation && !input.fromShare && (digest.containsMatchIn(text) || hits.count { it.kind == IdeaKind.Event && it.date != null } >= 3)) return nothing(text)
        val found = pick(hits, now, input, zone)
            ?: changed(now, input, rules, zone)
            ?: followUp(now, input, rules, zone)
            ?: shared(input, text, zone)
            ?: return nothing(text)
        return toExtraction(found, input, rules, text, zone)
    }

    /** One way of writing things: straight apostrophes, "r u" as "are you", no emoji. */
    private fun plain(t: String): String = hours(slang.fold(DateParser.withoutOffsets(t).replace('’', '\'').replace(symbols, " ")) { acc, (r, w) -> r.replace(acc, w) })
    /** "Saturday 10-3" = 10am-3pm; "tomorrow 6-8" = 6pm-8pm. */
    private val range = Regex("(?i)\\b((?:mon|tues?|wed(?:nes)?|thu(?:rs)?|fri|sat(?:ur)?|sun)(?:day)?|today|tonight|tomorrow|tmrw|\\d(?:st|nd|rd|th)?|from)(,? )(\\d{1,2})(:\\d\\d)? ?[-–] ?(\\d{1,2})(:\\d\\d)?(?! ?[ap]\\.?m|[/\\d:%-])\\b")
    /** "9-11am": the 9 is in the morning too. */
    private val halfRange = Regex("(?i)(?<![\\d:/-])(\\d{1,2})(:\\d\\d)? ?[-–] ?(\\d{1,2})(:\\d\\d)? ?([ap])\\.?m\\b")
    private fun hours(t: String): String = range.replace(halfRange.replace(t) { m ->
        val a = m.groupValues[1].toInt(); val b = m.groupValues[3].toInt(); val pm = m.groupValues[5].equals("p", ignoreCase = true)
        if (a !in 1..12 || b !in 1..12) return@replace m.value
        // 11-1pm starts in the morning, 1-3pm doesn't.
        val first = if (a % 12 <= b % 12) pm else !pm
        "$a${m.groupValues[2]}${if (first) "pm" else "am"}-$b${m.groupValues[4]}${if (pm) "pm" else "am"}"
    }) { m ->
        val a = m.groupValues[3].toInt(); val b = m.groupValues[5].toInt()
        if (a !in 1..12 || b !in 1..12) return@replace m.value
        val first = if (a in 7..11 && (a > b || b == 12 || (a >= 8 && a < b))) "am" else "pm"
        val last = if (first == "am" && b in a..11) "am" else "pm"
        "${m.groupValues[1]}${m.groupValues[2]}$a${m.groupValues[4]}$first-$b${m.groupValues[6]}$last"
    }
    private val symbols = Regex("[\\p{So}\\p{Sk}\\p{Cs}\\x{FE0F}\\x{200D}\\x{1F000}-\\x{1FAFF}]+")
    private val slang = listOf(
        Regex("(?i)\\br (?=u\\b|you\\b|yall\\b)") to "are ", Regex("(?i)(?<![\\p{L}.])u(?![\\p{L}.])") to "you", Regex("(?i)\\bur\\b") to "your",
        Regex("(?i)\\btn\\b") to "tonight", Regex("(?i)^(\\W*(?:(?:perfect|ok|okay|cool|sure|great|nice|yeah|yes|lets do|let's do|how about|say)[, ]+)?)(\\d{1,2}(?::\\d\\d)?)(?= (?:at |works|is good|sounds good|then)\\b| ?\\?*$)") to "\$1at \$2", Regex("(?i)\\btysm\\b") to "thank you", Regex("(?i)\\bw/ ?") to "with ", Regex("(?i)\\bb4\\b") to "before", Regex("(?i)(?<!at |around |like |by |:)\\b(\\d{1,2}(:\\d\\d)?) ?-?ish\\b") to "around \$1", Regex("(?i)(?<=\\d) ?-?ish\\b") to "",
    )

    private val nothingToDo = Regex("(?i)\\b(auto-?pay (is|has been) (on|set|scheduled|enabled)|no (further )?action (is |was )?(needed|required)|nothing (else )?(to do|you need to do)|you don'?t (need|have) to do anything)\\b")

    private fun nothing(text: String) = Extraction(
        kind = IdeaKind.None, what = "", going = if (invited.containsMatchIn(text)) Going.Invited else Going.Unknown, confidence = 0.35,
    )

    private fun sentences(input: IdeaInput, text: String): List<Said> = split(text).map { Said(it, input.postTime, input.sender) }

    private val stops = Regex("(?i)\\b(a\\.m|p\\.m|dr|mr|mrs|ms|prof|dept|st|vs|no|jan|feb|mar|apr|aug|sept|sep|oct|nov|dec|mon|tue|wed|thu|fri|sat|sun)\\.(?=\\s)")

    private fun split(text: String): List<String> {
        val safe = stops.replace(text) { it.value.dropLast(1) + '\u0001' }
        return safe.split(Regex("(?<=[.!?])\\s+|\\n+")).map { it.replace('\u0001', '.').trim() }.filter { it.isNotEmpty() }
    }

    private fun parse(s: Said, zone: ZoneId): DateParser.Parsed? {
        val sent = ZonedDateTime.ofInstant(Instant.ofEpochMilli(s.at), zone)
        // "Move our 2pm meeting tomorrow to 3pm": the second time is the one that counts.
        val text = moves.find(s.text)?.let { m -> s.text.removeRange(m.groups[1]!!.range) } ?: s.text
        val d = DateParser.parse(text, sent) ?: return null
        // "Pushed to 4:30 today", said at noon, isn't this morning.
        if (d.hasTime && d.at.isBefore(sent)) twelveHour.find(d.phrase)?.let { m ->
            if (d.at.plusHours(12).isAfter(sent)) return d.copy(at = d.at.plusHours(12), phrase = d.phrase.replace(m.value, m.value + "pm"))
        }
        return d
    }
    private val moves = Regex("(?i)\\b(?:move|moving|moved|push|pushed|change|changed|bump|bumped|reschedule|rescheduled)\\b.*?(\\d{1,2}(?::\\d\\d)? ?(?:[ap]m)?)\\b.*?\\bto \\d{1,2}(?::\\d\\d)? ?(?:[ap]m)?\\b")
    private val twelveHour = Regex("(?i)(?<![\\d:])([1-9]|1[01]):[0-5]\\d(?!\\d| ?[ap]\\.?m)")

    /** "@Marcus can you", "Priya will you": somebody else is being asked. */
    private fun toSomeoneElse(s: String): Boolean {
        val name = Regex("^\\W*@([\\p{L}]+)").find(s)?.groupValues?.get(1)
            ?: Regex("^(?:[Hh]ey |[Hh]i |[Yy]o )?([A-Z][a-z]+),? (?:can|could|will|would|please|pls) ").find(s)?.groupValues?.get(1)
            ?: return false
        return name.lowercase() !in you && name.lowercase() !in setOf("hey", "hi", "yo", "also", "ok", "okay", "so", "and", "please", "channel", "here", "who", "what", "anyone", "someone", "somebody")
    }

    private fun noun(s: String): String? =
        nounRegex.findAll(s).firstOrNull { m -> !notNoun.containsMatchIn(s.substring(m.range.first)) && !around.containsMatchIn(s.substring(0, m.range.first)) }?.let { m ->
            // "Exam 2", "Quiz 5"
            val number = Regex("^ #?\\d{1,2}(?![\\d:/]| ?(am|pm|people)\\b)", RegexOption.IGNORE_CASE).find(s.substring(m.range.last + 1))?.value
            if (number != null && m.value.lowercase() in numbered) m.value + number else m.value
        }
    /** "after dinner", "before class": when, not what. */
    private val around = Regex("(?i)\\b(after|before|during|since|until|till|from)( the| my| our| your)? $")
    private val numbered = setOf("exam", "quiz", "midterm", "lab", "lecture", "game", "practice")

    /** What's in one sentence, or null when it's just talk. */
    private fun read(s: Said, input: IdeaInput, rules: CalendarRules, zone: ZoneId): Found? =
        read(s, input, rules, zone, bringToo = false) ?: if (bringWord.containsMatchIn(s.text)) read(s, input, rules, zone, bringToo = true) else null

    private val bringWord = Regex("(?i)\\b(bring|forget|remember|need)\\b")
    private val extras = setOf("bring", "remember")

    /** [bringToo] = false: "bring snacks" at the end of a plan is part of it, so look for the plan first. */
    private fun read(s: Said, input: IdeaInput, rules: CalendarRules, zone: ZoneId, bringToo: Boolean): Found? {
        val t = s.text
        if (off.containsMatchIn(t) || toSomeoneElse(t)) return null
        val date = parse(s, zone) ?: laterToday(s, input, zone)
        val asks = invited.containsMatchIn(t)
        val talk = past.containsMatchIn(t) || praise.containsMatchIn(t)
        val formal = input.section == Section.School || input.section == Section.Clubs
        val email = !input.isConversation

        // Something is due, or somebody asks. "Trip Jan 16, sign up by Jan 5": each part of the sentence has its own day.
        for (part in clauses(t)) duty(part, t, s, date, asks, formal, input, rules, zone)?.takeIf { bringToo || it.topic !in extras || date == null || isBy(t, date) || !Regex("[,.;&]|(?i:\\band\\b)").containsMatchIn(t.take(bringWord.find(t)?.range?.first ?: 0)) }?.let { return it }

        // "Can I pick it up Thursday at noon", "can I come by later": they need you there.
        if (date != null && comeBy.containsMatchIn(t)) askedBy(input.sender)?.let { who -> return Found(IdeaKind.Event, Sort.Invite, "visit", "Visit from $who", s, date, invited = true, sure = 0.1) }
        rideFrom(t, input)?.let { who ->
            // "I'll pick you up at 1": the day is this one, or the one the chat was about.
            val day = date?.takeIf { hasDay(t) } ?: recent(input).lastOrNull { hasDay(it.text) && !past.containsMatchIn(it.text) }?.let { d -> parse(d, zone)?.let { p -> bareHour.find(t)?.let { h -> DateParser.parse("${clockWords.replace(p.phrase, " ").trim()} ${h.groupValues[1]}:${h.groupValues[2].ifEmpty { "00" }}${if (h.groupValues[1].toInt() in 7..11) "am" else "pm"}", ZonedDateTime.ofInstant(Instant.ofEpochMilli(d.at), zone)) } ?: p } } ?: date
            if (day != null) return Found(IdeaKind.Event, Sort.Invite, "ride", "Ride from $who", s, day, invited = true, sure = 0.1)
        }

        // A plan.
        val noun = (if (formal || input.isGroup) named(t, date) else null) ?: noun(t) ?: (if (going.containsMatchIn(t) && Regex("(?i)\\bschedule\\b").containsMatchIn(t)) "shift" else null)
        val yours = going.containsMatchIn(t) || reminder.containsMatchIn(t)
        if (talk && !asks && !yours) return null
        if (Regex("(?i)\\bdo (you|u) have\\b|\\bhow (was|did)\\b|\\bwhat time (is|are|was|do|does)\\b|\\bwhen (is|are|was)\\b").containsMatchIn(t)) return null
        if (theirs.containsMatchIn(t) && !asks && !yours) return null
        val meet = meetAt.containsMatchIn(t)
        if (asks) {
            val doing = activity.find(t)?.groupValues?.get(1)?.let { trimActivity(it) }?.takeIf { it.isNotEmpty() }
            // "Wanna study for the calc final": studying, not the final.
            val goal = noun != null && doing != null && !doing.contains(noun, ignoreCase = true) &&
                Regex("(?i)\\bfor (the |our |my |your )?([a-z0-9]+ )?" + Regex.escape(noun)).containsMatchIn(t)
            val over = if (hosting.containsMatchIn(t)) date?.phrase?.takeIf { p -> Regex("(?i)(eve|christmas|xmas|new year|halloween)").containsMatchIn(p) }?.replace(Regex("(?i) ?\\d.*$"), "") ?: "Get-together" else null
            val what = noun.takeIf { !goal } ?: over ?: doing ?: (if (meet || Regex("(?i)\\bmeet\\b|what (time|day) works|when works").containsMatchIn(t)) "meet up" else null) ?: leading(t, date)
            if (what != null) return Found(IdeaKind.Event, Sort.Invite, topicOf(what), what, s, date, noun = noun, invited = true, sure = 0.1)
            return null
        }
        // "Exchange is Dec 24 at 3pm": what's in front of the day, in a chat that tells you things.
        if (noun == null && date != null && (date.hasTime || bareHour.containsMatchIn(t)) && input.isConversation && (yours || formal || input.isGroup)) {
            val m = Regex("(?i)(?:^|[,:] )(?:the |our )?([a-z][a-z' -]{2,30}?) (?:is|are) (?:now |on |at |moved to |this |next )*" + Regex.escape(date.phrase.substringBefore(' '))).find(t)
            val name = m?.groupValues?.get(1)?.trim()
            if (name != null && name.lowercase().substringBefore(' ') !in setOf("it", "he", "she", "they", "we", "there", "this", "that", "who", "what")) {
                return Found(IdeaKind.Event, Sort.Notice, name.lowercase(), name, s, date, sure = 0.05)
            }
        }
        if (noun == null && date != null && input.isConversation && t.length < 40 && t.trimEnd().endsWith("?")) spot(t)?.let { what ->
            return Found(IdeaKind.Event, Sort.Invite, what.lowercase(), what, s, date, invited = true)
        }
        if (noun == null && !(meet && date?.hasTime == true) && rules.orgIn(t) == null) return null
        // Announced, not asked: it has to read like an announcement, and be the kind of place that announces things to you.
        val opens = noun != null && t.lowercase().substringBefore(noun.lowercase()).trim().split(Regex("\\s+")).let { b -> b.size <= 8 && b.lastOrNull() !in setOf("that", "his", "her", "their", "my") }
        val question = t.trimEnd().endsWith("?")
        val ok = when {
            yours -> true
            email && input.section == Section.Updates -> false
            email -> date?.hasTime == true && (noun?.lowercase()?.replace(Regex(" \\d+$"), "") in official || rules.orgIn(t) != null || Regex("(?i)\\b(your|we'll|we will|our)\\b").containsMatchIn(t))
            question -> date != null && t.length < 60
            formal || input.isGroup -> opens || meet || rules.orgIn(t) != null
            else -> opens && t.length < 80
        }
        if (!ok) return null
        val what = noun ?: rules.orgIn(t) ?: "meet up"
        return Found(IdeaKind.Event, if (question) Sort.Invite else Sort.Notice, topicOf(what), what, s, date, noun = noun, invited = question, sure = 0.1)
    }

    /** "study session at 6", "you coming at 5?": no day means today, when that hour is still ahead. */
    private fun laterToday(s: Said, input: IdeaInput, zone: ZoneId): DateParser.Parsed? {
        if (!input.isConversation) return null
        val h = bareHour.find(s.text) ?: return null
        if (Regex("(?i)\\b(closes?|closed|opens?|open|until|till|off work|starts serving)\\b").containsMatchIn(s.text)) return null
        val hour = h.groupValues[1].toInt()
        val sent = ZonedDateTime.ofInstant(Instant.ofEpochMilli(s.at), zone)
        if (hour !in 1..12 || (hour % 12) + 12 <= sent.hour) return null
        return DateParser.parse("today", sent)
    }

    /** "rec center at 9?" · "tacos tonight?": what's in front, when nothing else is said. */
    private fun spot(t: String): String? {
        val w = t.split(Regex("(?i) (at|around|tonight|today|tomorrow|this|on|by|mon|tue|wed|thu|fri|sat|sun)[a-z]*\\b")).first().trim(' ', '?', ',')
        val words = w.lowercase().split(' ')
        val not = setOf("i", "you", "he", "she", "they", "we", "it", "is", "are", "am", "was", "were", "did", "do", "does", "what", "who", "when", "where", "why", "how", "which", "there", "that", "this", "ready", "still", "still", "not", "and", "so", "ok", "really", "for", "home", "back", "free", "u", "im", "i'm", "like")
        return w.takeIf { words.size in 1..3 && it.length >= 3 && words.none { x -> x in not } && it.all { c -> c.isLetter() || c == ' ' || c == '\'' } }?.replaceFirstChar { it.uppercase() }
    }
    private val hosting = Regex("(?i)\\b(having|hosting) \\w+( \\w+)? over\\b")
    private val comeBy = Regex("(?i)\\b(?:can|could|may|mind if) i (?:please |maybe |just )*(pick (?:it|them|this|that|those) up|pick up|come (?:by|over|get|grab|pick)|stop by|swing by|drop (?:it|them|this|that|those) off|drop by)\\b")

    private fun rideFrom(t: String, input: IdeaInput): String? =
        if (Regex("(?i)\\b(i'?ll|i will|i can|we'?ll|gonna) (come )?(pick (you|u) up|get (you|u) (at|from)|come get (you|u))\\b").containsMatchIn(t) && !Regex("(?i)\\bif\\b").containsMatchIn(t)) askedBy(input.sender) else null

    /** "Build day Saturday 10-3, lunch provided": the name in front of the day, not a later word. */
    private fun named(t: String, date: DateParser.Parsed?): String? {
        date ?: return null
        val day = t.indexOf(date.phrase.substringBefore(' '), ignoreCase = true)
        val n = noun(t) ?: return null
        if (day <= 0 || t.indexOf(n, ignoreCase = true) < day) return null
        return leading(t, date)?.takeIf { it.split(' ').size >= 2 || nounRegex.containsMatchIn(it) }
    }

    /** What to call whoever asked: "Sam", but "Dr. Hahn" and "Roommate Jay". */
    private val toAll = Regex("(?i)\\b(everyone|everybody|you all|y'?all|each of you)\\b")
    private val runsOut = Regex("(?i)\\b(?:out of|low on|need|no more) (?:more |some |a |the )?([a-z][a-z ]{2,24}?)(?=,|\\.|!| can\\b| could\\b| and\\b| so\\b|$)")

    private fun askedBy(who: String?): String? {
        val w = who?.trim()?.split(' ')?.filter { it.isNotEmpty() } ?: return null
        if (w.isEmpty() || !w[0].first().isLetter()) return null
        return if (w.size > 1 && w[0].lowercase().trimEnd('.') in titles) "${w[0]} ${w[1]}" else w[0]
    }
    private val titles = setOf("dr", "prof", "professor", "mr", "mrs", "ms", "coach", "ra", "aunt", "uncle", "roommate", "pastor", "big", "lil")

    /** "by Sunday", "before Friday": a deadline and not when it is. */
    private fun isBy(t: String, date: DateParser.Parsed): Boolean =
        Regex("(?i)\\b(by|before|no later than|until)\\s+(this |next |the |end of |midnight |\\d)*" + Regex.escape(date.phrase.substringBefore(' '))).containsMatchIn(t)

    private fun clauses(t: String): List<String> =
        t.split(Regex(",\\s+(?!\\d|(january|february|march|april|may|june|july|august|september|october|november|december)\\b)|\\s[-–—]\\s|;\\s+", RegexOption.IGNORE_CASE)).map { it.trim() }.filter { it.isNotEmpty() }

    /** A deadline or an ask in one [part] of the sentence [t]. */
    private fun duty(part: String, t: String, s: Said, whole: DateParser.Parsed?, asks: Boolean, formal: Boolean, input: IdeaInput, rules: CalendarRules, zone: ZoneId): Found? {
        val own = parse(s.copy(text = part), zone)
        val date = own ?: whole
        val email = !input.isConversation

        val isDue = due.containsMatchIn(part) && own != null && !Regex("(?i)\\b(was|were) due\\b").containsMatchIn(part) && !t.trimEnd().endsWith("?") &&
            !Regex("(?i)\\b(i|we|he|she|they) (have|has|had|got)\\b|\\bmy \\w+|^(is|are|when|what|was)\\b|^(did|do|does|have|has) (you|u|he|she|they)\\b").containsMatchIn(part) &&
            // "Two exams and a paper due Friday" is a friend's bad week; "rent is due Friday" is for you.
            (formal || email || Regex("(?i)\\b(is|are|'s) due\\b|\\bdeadline\\b").containsMatchIn(part))
        if (isDue) return Found(IdeaKind.Task, Sort.Deadline, "due", dueTitle(part, own!!, input), s, own, sure = 0.3)
        if (formal) closing.find(part)?.let { m ->
            val end = parse(s.copy(text = m.groupValues[5]), zone) ?: return@let
            val name = (part.substring(0, m.range.first) + m.groupValues[1]).replace(Regex("(?i)^(the|our|your) "), "")
            return Found(IdeaKind.Task, Sort.Deadline, "due", "Due: " + name.replaceFirstChar { it.uppercase() }, s, end, sure = 0.25)
        }

        // "You can turn it in by Sunday": leave with a last day is a deadline.
        val (sort, verb, what) = ask(part, input)
            ?: youCan.find(part)?.takeIf { date != null && isBy(part, date) }?.let { m -> Triple(Sort.Ask, m.groupValues[1].lowercase(), part.substring(m.groups[1]!!.range.first)) } ?: return null
        val conditional = condition.find(part)?.let { it.range.first < part.length / 3 } == true || condition.find(t)?.range?.first == 0
        if (conditional || noTask.matchesAt(what, 0)) return null
        // A question to the room is only yours to weigh when it has a day on it, or it's your club.
        if (sort == Sort.GroupAsk && date == null && !formal) return null
        // "Someone left clothes in the dryer, please move them": that someone isn't you.
        if (input.isGroup && date == null && !t.contains("landen", ignoreCase = true) && Regex("(?i)^[a-z ]+ (it|them|that|those)( back)?\\W*$").containsMatchIn(what)) return null
        // "Bring a snack" next to a time and a place is part of the plan.
        if (verb == "bring" && (date?.hasTime == true || date != null && bareHour.containsMatchIn(t)) && (noun(t) != null || rules.orgIn(t) != null || meetAt.containsMatchIn(t)) && !isBy(t, date!!)) return null
        // "RSVP for the banquet by Sunday" is a deadline; "RSVP, dinner Friday at 6" is a dinner.
        if (asks && noun(t) != null && date != null && verb in setOf("rsvp", "let", "make", "get", "grab", "help", "take", "do", "reply") && !isBy(t, date)) return null
        var title = clean(what, date, s)
        // "Turn it in", "Complete them": the subject of the email says what.
        if (email && title.length < 30 && Regex("(?i)\\b(it|them|this|these|those|that)\\b").containsMatchIn(title)) {
            val subject = input.title?.replace(Regex("(?i)^((re|fwd?|aw): *)+"), "")?.trim().orEmpty()
            if (subject.isNotEmpty()) title = "$subject: ${title.replaceFirstChar { it.lowercase() }}"
        }
        // "Truck needs an oil change, get it done": what's in front says what.
        if (getItDone.containsMatchIn(title)) t.substringBefore(part, "").trim(' ', ',', '.').takeIf { it.length in 4..70 }?.let { title = it.replaceFirstChar { c -> c.uppercase() } }
        // "We're out of toilet paper, can you grab some": some what?
        Regex("(?i)^(grab|get|buy|pick up|bring|order) (some|more|one|it|them)( more)?\\b").find(title)?.let { m ->
            val said = listOf(t) + recent(input).filter { it.who != "\u0000you" }.asReversed().take(2).map { it.text }
            said.firstNotNullOfOrNull { runsOut.find(it) }?.let { of -> title = m.groupValues[1] + " " + of.groupValues[1] + title.substring(m.range.last + 1) }
        }
        // "Bring your student ID" at the end of a mail to everyone, with no day: not a to-do.
        if (email && date == null && verb in extras) return null
        if (title.length < 3) return null
        return Found(IdeaKind.Task, sort, verb, title, s, date, sure = if (sort == Sort.Ask) 0.25 else 0.15, okUndated = sort == Sort.Ask && (!email || formal))
    }

    /** Things a school or club email tells you about because you're in them. */
    private val official = setOf("exam", "final exam", "final", "midterm", "quiz", "lab", "lecture", "recitation", "class", "meeting", "team meeting", "general meeting", "club meeting", "review session", "office hours", "practice", "rehearsal", "workday", "town hall", "ta hours", "shift", "interview", "appointment", "orientation", "presentation")

    /** "poker saturday night at my place, you in?": the words before the day. */
    private fun leading(t: String, date: DateParser.Parsed?): String? {
        date ?: return null
        val i = t.indexOf(date.phrase.substringBefore(' '), ignoreCase = true).takeIf { it >= 0 } ?: bareHour.find(t)?.range?.first ?: -1
        if (i <= 1) return null
        val w = t.substring(0, i).replace(Regex("(?i) (is|are|will be|'s)( now| on| going to be)? *$"), " ").split(Regex("(?i) (at|in|on|with|for|from) ")).first().split(' ').map { it.trim(',', ':', '-') }.filter { it.isNotEmpty() && it.lowercase() !in setOf("on", "this", "the", "a", "hey", "yo", "at", "next", "so", "ok") }
        val talk = setOf("i", "you", "he", "she", "they", "we", "it", "is", "are", "am", "free", "around", "what", "who", "when", "how", "want", "wanna", "coming", "going", "there", "in", "hi", "hello", "all", "everyone", "everybody", "guys", "dear", "please", "reminder", "yes", "no", "our", "your")
        return w.joinToString(" ").takeIf { w.size in 1..3 && it.length >= 3 && it.all { c -> c.isLetter() || c == ' ' || c == '\'' } && w.none { x -> x.lowercase() in talk } }
    }

    /** Who's asked, the verb, and the words from the verb on. */
    private fun ask(t: String, input: IdeaInput): Triple<Sort, String, String>? {
        fun rest(from: Int) = t.substring(from)
        canYou.find(t)?.let { m ->
            val sort = if (m.groupValues[2].isNotEmpty()) Sort.GroupAsk else Sort.Ask
            return Triple(sort, m.groupValues[3].lowercase(), rest(m.groups[3]!!.range.first))
        }
        whoCan.find(t)?.let { m -> return Triple(Sort.GroupAsk, m.groupValues[1].lowercase(), rest(m.groups[1]!!.range.first)) }
        anyChance.find(t)?.let { m -> return Triple(Sort.Ask, m.groupValues[1].lowercase(), rest(m.groups[1]!!.range.first)) }
        fromYou.find(t)?.let { m -> return Triple(Sort.Ask, "review", m.groupValues[1].replaceFirstChar { it.uppercase() } + " for ${askedBy(input.sender) ?: "them"}") }
        wouldYouMind.find(t)?.let { m -> return Triple(Sort.Ask, m.groupValues[1].lowercase().removeSuffix("ing"), rest(m.groups[1]!!.range.first)) }
        for (r in listOf(remember, please, youNeed)) r.find(t)?.let { m -> return Triple(Sort.Ask, m.groupValues[1].lowercase(), rest(m.groups[1]!!.range.first)) }
        first.find(t)?.let { m ->
            if (!t.trimEnd().endsWith("?")) return Triple(Sort.Ask, m.groupValues[1].lowercase(), rest(m.groups[1]!!.range.first))
        }
        soDo.find(t)?.let { m -> if (!Regex("(?i)\\b(you|u) (can|could) .*$").containsMatchIn(t.substring(0, m.range.first))) return (m.groups[1] ?: m.groups[2])!!.let { g -> Triple(Sort.Ask, g.value.lowercase(), rest(g.range.first)) } }
        getItDone.find(t)?.let { m -> if (!Regex("(?i)\\b(i|we|i'?ll|we'?ll|gotta|to|they|he|she) (just |should |need to |will )*$").containsMatchIn(t.substring(0, m.range.first))) return Triple(Sort.Ask, "get", rest(m.range.first)) }
        canI.find(t)?.let { m ->
            val lend = m.groupValues[1].lowercase() !in setOf("see", "copy", "have", "get")
            val who = askedBy(input.sender)
            if (Regex("(?i)^(a|the) (ride|lift)\\b").containsMatchIn(m.groupValues[2])) return Triple(Sort.Ask, "drive", "Give ${who ?: "them"} " + m.groupValues[2] + rest(m.range.last + 1))
            return Triple(Sort.Ask, if (lend) "lend" else "send", (if (lend) "Lend " else "Send ") + (who ?: "them") + " " + m.groupValues[2] + rest(m.range.last + 1))
        }
        if (!t.trimEnd().endsWith("?")) dontForget.find(t)?.takeIf { m -> noun(m.groupValues[1]) == null }?.let { m -> return Triple(Sort.Ask, "remember", "Don't forget " + m.groupValues[1]) }
        needYour.find(t)?.let { m -> return Triple(Sort.Ask, "send", "Send ${m.groupValues[1].trim()}" + rest(m.range.last + 1)) }
        needBy.find(t)?.let { m -> return Triple(Sort.Ask, "send", "Send ${m.groupValues[1].trim()}" + rest(m.range.last + 1)) }
        owe.find(t)?.let { m -> return Triple(Sort.Ask, "pay", "Pay me ${m.groupValues[1].trim()}") }
        needHelp.find(t)?.let { m ->
            if (!Regex("(?i)\\b(you|u|he|she|they) need|don'?t need").containsMatchIn(t)) return Triple(if (input.isGroup) Sort.GroupAsk else Sort.Ask, "help", "Help " + (if (m.groupValues[1].isEmpty()) "out" else "with " + m.groupValues[1]))
        }
        return null
    }

    /** The best of what's in the new message. A date in the sentence next to it counts too. */
    private fun pick(hits: List<Found>, all: List<Said>, input: IdeaInput, zone: ZoneId): Found? {
        val dated = hits.map { f ->
            if (f.date != null) return@map f
            val i = all.indexOf(f.said)
            // Only a neighbor that's nothing but a day and time ("Friday at 7."), or the title of an email.
            val near = listOfNotNull(all.getOrNull(i + 1), all.getOrNull(i - 1)).firstOrNull { n -> isWhen(n, zone) }
            if (near != null) f.copy(date = parse(near, zone)) else f
        }.map { f -> dayFromChat(f, input, zone) }
        // Something with a day that's still ahead; then an ask that's fine without one.
        val ready = dated.filter { it.date != null && !it.isOver(input.postTime) }
        // The subject says "Your flight on Dec 19", the mail says when: the one with the time.
        val event = ready.firstOrNull { it.kind == IdeaKind.Event }?.let { e -> if (e.date!!.hasTime) e else ready.firstOrNull { it.kind == IdeaKind.Event && it.date!!.hasTime && it.date.at.toLocalDate() == e.date.at.toLocalDate() } ?: e }
        val task = ready.firstOrNull { it.kind == IdeaKind.Task }
        // "Lab moved to 3pm. Bring your notebook." is the plan; "Exam Friday. Register by Wednesday." is the deadline.
        return if (event != null && task != null) (if (event.date?.hasTime == true || task.date == null) event else task)
        else event ?: task ?: fromChat(dated.lastOrNull { it.date == null }, input, zone) ?: dated.firstOrNull { it.kind == IdeaKind.Task && it.okUndated && it.date == null }
    }

    /** "Poker Saturday, 8pm. You in?" and "Study tomorrow? Library at 2pm": two sentences, one plan. */
    private fun join(hits: List<Found>, all: List<Said>, input: IdeaInput, zone: ZoneId): List<Found> {
        if (!input.isConversation || all.size < 2) return hits
        val timed = hits.map { f ->
            if (f.kind != IdeaKind.Event || f.date == null || f.date.hasTime) return@map f
            val i = all.indexOf(f.said)
            val next = listOfNotNull(all.getOrNull(i + 1), all.getOrNull(i - 1)).firstOrNull { n -> !hasDay(n.text) && isWhen(n, zone) && parse(n, zone)?.hasTime == true } ?: return@map f
            f.copy(date = DateParser.parse("${f.date.phrase} ${parse(next, zone)!!.phrase}", ZonedDateTime.ofInstant(Instant.ofEpochMilli(f.said.at), zone)) ?: f.date)
        }
        if (timed.isNotEmpty() || all.none { it.text.length < 45 && invited.containsMatchIn(it.text) }) return timed
        val dated = all.firstOrNull { parse(it, zone) != null && !past.containsMatchIn(it.text) && !theirs.containsMatchIn(it.text) && !off.containsMatchIn(it.text) } ?: return timed
        val what = leading(dated.text, parse(dated, zone)) ?: return timed
        return listOf(Found(IdeaKind.Event, Sort.Invite, topicOf(what), what, dated, parse(dated, zone), invited = true, sure = 0.05))
    }

    private fun Found.isOver(now: Long): Boolean = date != null && date.at.toInstant().toEpochMilli() < now - 60_000L

    /** Just a day, a time or a place: "tomorrow at 7", "8am at the mill", "like at 5pm today". */
    private fun isWhen(s: Said, zone: ZoneId): Boolean = parse(s, zone)?.let { isWhen(s, it) } == true

    private fun isWhen(s: Said, d: DateParser.Parsed): Boolean {
        if (past.containsMatchIn(s.text) || theirs.containsMatchIn(s.text) || off.containsMatchIn(s.text)) return false
        val left = strip(s.text, d).split(Regex("[^\\p{L}\\p{N}']+")).filter { it.isNotEmpty() && it.lowercase() !in fillers }
        return left.size <= 4
    }
    private val fillers = setOf("at", "on", "by", "the", "like", "maybe", "say", "around", "how", "about", "what", "is", "it", "works", "work", "for", "me", "in", "ok", "sure", "yeah", "yes", "lets", "let's", "do", "then", "sounds", "good", "starts", "start", "its", "it's", "a", "to", "if", "possible", "you", "can", "ideally", "or", "so", "earlier", "sooner", "latest", "preferably")

    /** Something without a day in this message: did the chat just say when? ("you free Saturday" · "concert in Omaha") */
    private fun fromChat(f: Found?, input: IdeaInput, zone: ZoneId): Found? {
        f ?: return null
        val back = recent(input).filter { !past.containsMatchIn(it.text) && !off.containsMatchIn(it.text) }
        val day = back.asReversed().firstOrNull { l -> parse(l, zone) != null && (available.containsMatchIn(l.text) || isWhen(l, zone) || (l.who == input.sender && f.kind == IdeaKind.Task && l.text.length < 60)) } ?: return null
        return f.copy(date = parse(day, zone), said = f.said.copy(at = day.at))
    }

    /** "you free Saturday?" · "concert in Omaha, starts at 8pm": the time is here, the day was said before. */
    private fun dayFromChat(f: Found, input: IdeaInput, zone: ZoneId): Found {
        val d = f.date ?: return f
        if (!input.isConversation || !d.hasTime || hasDay(f.said.text)) return f
        val day = recent(input).lastOrNull { l -> available.containsMatchIn(l.text) && hasDay(l.text) } ?: return f
        val said = parse(day, zone) ?: return f
        val both = DateParser.parse("${said.phrase} ${d.phrase}", ZonedDateTime.ofInstant(Instant.ofEpochMilli(day.at), zone)) ?: return f
        return f.copy(date = both, said = f.said.copy(at = day.at))
    }
    private val available = Regex("(?i)\\b(are |r )?(you|u|y'all|yall) (guys )?(still )?(free|around|busy|doing anything|available|down)\\b|\\b(still )?(on|good|set) for\\b|\\bu around\\b|what are you (doing|up to)")

    private fun recent(input: IdeaInput): List<Said> =
        input.before.filter { input.postTime - it.at in 0..TALK && it.text.isNotBlank() }.takeLast(6)
            .map { Said(plain(it.text), it.at, if (it.isSelf) "\u0000you" else it.who) }

    /** "actually 8", "moved to 8:30": the plan from just before, at the new time. */
    private fun changed(now: List<Said>, input: IdeaInput, rules: CalendarRules, zone: ZoneId): Found? {
        if (!input.isConversation) return null
        val s = now.firstOrNull { change.containsMatchIn(it.text) && it.text.length < 60 && !past.containsMatchIn(it.text) && !off.containsMatchIn(it.text) } ?: return null
        val time = clock.find(s.text.replace(Regex("\\bfrom \\d{1,2}(:\\d\\d)?"), "")) ?: return null
        val open = recent(input).asReversed().firstNotNullOfOrNull { l ->
            if (l.who == "\u0000you") null else split(l.text).firstNotNullOfOrNull { read(Said(it, l.at, l.who), input, rules, zone) }?.takeIf { it.kind == IdeaKind.Event && it.date != null }
        } ?: return null
        val old = open.date!!
        val half = time.groupValues[2].ifEmpty { if (old.hasTime && old.at.hour < 12 && time.groupValues[1].substringBefore(':').toInt() in 7..11) "am" else "pm" }
        val day = if (hasDay(s.text)) parse(s, zone)?.phrase ?: return null else old.phrase
        val phrase = "${clockWords.replace(day, " ").trim()} ${time.groupValues[1]} $half"
        val from = if (hasDay(s.text)) s.at else open.said.at
        val date = DateParser.parse(phrase, ZonedDateTime.ofInstant(Instant.ofEpochMilli(from), zone)) ?: return null
        return open.copy(date = date, said = open.said.copy(at = from), changes = true)
    }
    private val movedTo = Regex("(?i)\\b(moved|changed|switched|pushed|bumped|rescheduled) (it )?(back |up )?to\\b|\\binstead\\b")
    private val change = Regex("(?i)\\b(actually|make it|make that|let'?s do|moved? (it )?(back |up )?to|(changed|switched|pushed|bumped) (it )?(back |up )?to|now at|instead|\\*\\d)\\b|^\\*?\\d{1,2}(:\\d\\d)? ?([ap]m)?\\*$")
    private val clock = Regex("(?i)(?<![\\d/:$#-])(\\d{1,2}(?::[0-5]\\d)?) ?([ap]m)?\\b(?! ?(people|of|ppl|min|mins|minutes|hours|hrs|bucks|dollars|%|/|weeks?|days?|more|st|nd|rd|th))")
    private val clockWords = Regex("(?i)(,? ?\\b(at|by|around|from)|@)? ?\\b\\d{1,2}(:\\d\\d)? ?([ap]\\.?m\\.?)?\\b(?!/|(st|nd|rd|th))( ?(-|to) ?\\d{1,2}(:\\d\\d)? ?([ap]m)?)?$")

    private val askWhen = Regex("(?i)\\b(when|what (time|day))( is|'s|s| are| does| do)?\\b")

    /** "tomorrow at 7" by itself: what was it about? */
    private fun followUp(now: List<Said>, input: IdeaInput, rules: CalendarRules, zone: ZoneId): Found? {
        if (!input.isConversation) return null
        val timed = now.firstOrNull { (parse(it, zone) ?: laterToday(it, input, zone)) != null && !off.containsMatchIn(it.text) && !past.containsMatchIn(it.text) } ?: return null
        val back = recent(input)
        // "concert in omaha, starts at 8pm" after "are you free saturday": the time is here, the day is there.
        val open = back.asReversed().firstNotNullOfOrNull { l ->
            val asked = askWhen.find(l.text)?.let { m -> noun(l.text.substring(m.range.first)) }
            if (asked != null) Found(IdeaKind.Event, Sort.Notice, topicOf(asked), asked, Said(l.text, l.at, input.sender), null, noun = asked)
            else if (l.who == "\u0000you") null else split(l.text).firstNotNullOfOrNull { read(Said(it, l.at, l.who), input, rules, zone) }?.takeIf { it.date == null || !it.date.hasTime }
        } ?: return null
        val here = parse(timed, zone) ?: laterToday(timed, input, zone)!!
        if (!isWhen(timed, here)) return null
        // "What time works tomorrow?" · "4 at the mill": the hour is read with the day from before.
        if (open.date != null && !open.date.hasTime && !here.hasTime && !hasDay(timed.text)) return open.copy(sure = open.sure - 0.05)
        // A day from before and a time from now belong together.
        val joined = if (open.date != null && here.hasTime && !hasDay(timed.text)) DateParser.parse("${open.date.phrase} ${here.phrase}", ZonedDateTime.ofInstant(Instant.ofEpochMilli(open.said.at), zone)) else here
        return open.copy(date = joined ?: here, said = open.said.copy(at = timed.at), sure = open.sure - 0.05)
    }

    private val dayWord = Regex("(?i)\\b(today|tonight|tonite|tomorrow|tmrw|tmr|mon|tue|tues|wed|thu|thur|thurs|fri|sat|sun|monday|tuesday|wednesday|thursday|friday|saturday|sunday|jan|feb|mar|apr|may|jun|jul|aug|sep|sept|oct|nov|dec|january|february|march|april|june|july|august|september|october|november|december)\\b|\\d/\\d")
    private fun hasDay(t: String) = dayWord.containsMatchIn(t)

    /** You shared it here yourself, so a day in it is enough. */
    private fun shared(input: IdeaInput, text: String, zone: ZoneId): Found? {
        if (!input.fromShare) return null
        val s = Said(text, input.postTime, input.sender)
        val date = parse(s, zone) ?: return null
        val n = noun(text)
        return Found(IdeaKind.Event, Sort.Notice, topicOf(n ?: "plans"), n ?: "Plans", s, date, noun = n)
    }

    // --- Putting it into words ---

    private fun toExtraction(f: Found, input: IdeaInput, rules: CalendarRules, text: String, zone: ZoneId): Extraction {
        val chat = (recent(input).map { it.text } + text).joinToString("\n")
        val org = rules.orgIn(text) ?: input.title?.let { t -> rules.orgIn(t) }
        val own = if (f.said.text in text) text else f.said.text
        val withMatch = withRegex.find(own)
        val what = if (f.kind == IdeaKind.Task) f.what else withMatch?.let { "${it.groupValues[1].replaceFirstChar { c -> c.uppercase() }} with ${it.groupValues[2].replaceFirstChar { c -> c.uppercase() }}" } ?: cleanNoun(f.what)
        val spot = f.said.text + "\n" + text
        val where = whereRegex.findAll(spot)
            .map { m -> m.groupValues[1].trim().split(Regex("\\s+")).takeWhile { it.lowercase().trim(',', '.') !in timeWords }.joinToString(" ").trimEnd(',', '.') }
            .firstOrNull { w -> w.isNotEmpty() && !w.first().isDigit() && w.length <= 40 }
        val date = f.date
        val guess = date?.takeIf { (f.kind == IdeaKind.Event || (it.phrase == "today" && !hasDay(f.said.text))) && (!it.hasTime || it.phrase.lowercase() in setOf("tonight", "tonite")) }?.let { guessHour(f, text, zone) }
        // "Movie tomorrow, it's at 7:15": evening, unless it's a morning thing or the clock runs to 24.
        val half = date?.takeIf { f.kind == IdeaKind.Event && it.hasTime }?.let { d ->
            Regex("(?i)(?<![\\d:])([1-9]|1[0-2]):[0-5]\\d(?!\\d| ?[ap]\\.?m)").find(d.phrase)?.takeIf { m ->
                val h = m.groupValues[1].toInt(); val w = (f.noun ?: f.what).lowercase()
                h in 1..5 || h == 12 || (h in 6..11 && w in evening) || (f.invited && h in 6..8 && w !in morning)
            }
        }
        val phrase = date?.phrase?.let { p -> if (guess != null) "$p $guess" else if (half != null) p.replace(half.value, half.value + "pm") else p }
        val end = date?.let { d -> endRegex.find(text.substring(minOf(text.length, text.indexOf(d.phrase).coerceAtLeast(0))))?.groupValues?.get(1) }

        var confidence = 0.35
        if (date != null) confidence += 0.2
        if (date?.hasTime == true) confidence += 0.15
        if (f.noun != null) confidence += 0.1
        if (org != null) confidence += 0.1
        if (!input.isConversation && input.section in setOf(Section.School, Section.Clubs)) confidence += 0.05
        if (f.kind == IdeaKind.Task) confidence = 0.4 + f.sure + (if (date != null) 0.15 else 0.0) + (if (org != null) 0.05 else 0.0)

        return Extraction(
            kind = f.kind,
            what = what,
            org = org,
            whenPhrase = phrase,
            endPhrase = end,
            where = where,
            going = when {
                going.containsMatchIn(f.said.text) -> Going.Yes
                f.invited || invited.containsMatchIn(text) -> Going.Invited
                else -> Going.Unknown
            },
            repeats = repeatRegex.containsMatchIn(f.said.text) || (f.kind == IdeaKind.Event && repeatRegex.containsMatchIn(text)),
            bring = if (f.kind == IdeaKind.Event) bringRegex.find(chat.substringAfterLast('\n').ifEmpty { text })?.groupValues?.get(1)?.trim()?.trimEnd(',', ';') ?: bringRegex.find(text)?.groupValues?.get(1)?.trim()?.trimEnd(',', ';') else null,
            confidence = confidence.coerceIn(0.0, 0.95),
            sort = f.sort,
            topic = f.topic,
            saidAt = f.said.at.takeIf { it != input.postTime },
            guessedTime = guess != null || half != null,
            changes = f.changes || (f.kind == IdeaKind.Event && movedTo.containsMatchIn(f.said.text)),
        )
    }

    /** "Dinner tomorrow at 7" means 7 PM. Only when it's hardly ever the other one; the card says I picked it. */
    private fun guessHour(f: Found, text: String, zone: ZoneId): String? {
        val m = bareHour.find(if (f.said.text in text) f.said.text else text) ?: bareHour.find(text) ?: return null
        val h = m.groupValues[1].toInt()
        if (h !in 1..12) return null
        val min = m.groupValues[2].ifEmpty { "00" }
        val word = (f.noun ?: f.what).lowercase()
        return when {
            word in morning && h in 6..11 -> "$h:${min}am"
            h == 12 || h in 1..5 -> "$h:${min}pm"
            word in evening && h in 6..11 -> "$h:${min}pm"
            // Said this afternoon about tonight.
            f.date?.phrase?.lowercase() == "today" && ZonedDateTime.ofInstant(Instant.ofEpochMilli(f.said.at), zone).hour >= h -> "$h:${min}pm"
            h in 6..(if (f.invited) 8 else 7) && word !in morning -> "$h:${min}pm"
            else -> null
        }
    }

    private fun cleanNoun(n: String): String = when (n.lowercase()) {
        "work day" -> "Workday"
        "final" -> "Final Exam"
        "all-hands meeting" -> "Meeting"
        else -> n
    }

    private fun topicOf(n: String): String = when (val w = n.lowercase().replace(Regex(" #?\\d+$"), "")) {
        "team meeting", "general meeting", "club meeting", "board meeting", "all-hands meeting", "standup", "stand-up", "sync", "meet up" -> "meeting"
        "work day", "work night", "build night", "build day", "work party" -> "workday"
        "final", "final exam", "midterm", "quiz" -> "exam"
        "supper" -> "dinner"
        "game night" -> "game night"
        "movie night" -> "movie"
        else -> w
    }

    private fun trimActivity(a: String): String =
        a.split(' ').takeWhile { it.lowercase() !in timeWords && it.lowercase() !in setOf("at", "on", "in", "with", "and", "or", "if", "after", "before", "sometime", "later", "soon", "when", "but", "so", "because", "for", "am", "pm", "tonight", "tmrw", "it", "that", "there", "out", "over", "know") }
            .joinToString(" ").trim().takeIf { it.lowercase() !in setOf("come", "go", "join", "do", "be", "meet") }.orEmpty()

    /** The title of a deadline: "HW3", "Club dues", "Rent". */
    private fun dueTitle(t: String, date: DateParser.Parsed, input: IdeaInput): String {
        val before = Regex("(?i)^(.*?)\\b(?:(?:is|are|'s|'re|will be|being)\\s+)?(?:due|needs? to be|has to be|have to be|must be)\\b").find(t)?.groupValues?.get(1)?.trim()
            ?.replace(Regex("(?i) (is|are|will be)( now| still| also| officially)?$"), "")
            ?.replace(Regex("(?i)^(reminder:?|hey|hi|also|just|remember)\\b[ ,:]*(that )?"), "")?.replace(Regex("(?i)^(the|your|our|that) "), "")?.trim(' ', ',', ':', '-').orEmpty()
        val name = if (before.length in 2..50 && !before.lowercase().let { it == "it" || it == "this" || it == "they" }) before else input.title.takeIf { !input.isConversation } ?: strip(t, date)
        return ("Due: " + name.replaceFirstChar { it.uppercase() }).take(80)
    }

    /** An ask as a to-do: no date words (they're shown next to it), and "me" is whoever asked. */
    private fun clean(what: String, date: DateParser.Parsed?, s: Said): String {
        var t = split(what).firstOrNull() ?: what
        if (date != null) t = strip(t, date)
        val who = askedBy(s.who)
        if (who != null) t = t.replace(Regex("(?i)\\bme\\b"), who).replace(Regex("\\bmy\\b"), "$who's")
        // "Can everyone send me their size": yours, for you.
        toAll.find(s.text)?.takeIf { s.text.indexOf(t.substringBefore(' '), it.range.last, ignoreCase = true) > 0 }?.let { t = t.replace(Regex("(?i)\\btheir\\b"), "your") }
        t = t.replace(Regex("(?i) (sometime|some time)( soon)?( (this|next) (week|weekend|month))?\\b"), "")
        t = t.replace(Regex("\\s+"), " ").replace(Regex("(?i)[ ,]+(please|pls|plz|thanks|thx|asap|by|before|on|at|until)$"), "").trim().trimEnd('.', '!', '?', ',', ' ')
        // The reason isn't part of the to-do: "finish the training or you can't be in the shop".
        t = t.replace(Regex("(?i)[ ,]+(or (you|we|i|it|they|else)\\b|otherwise\\b|so (that )?(we|i|you|they)\\b|because\\b|since\\b|if (you|u)\\b|when (you|u) (can|get)\\b|whenever\\b|and (i|we)\\b).*$"), "")
        t = t.replace(Regex("(?i)([ ,]+(please|pls|plz|by|before|on|at|from|and|to|the|if|each|either))+$"), "").trim(' ', ',', '-', ':')
        return (if (t.length <= 80) t else t.take(78).trimEnd() + "…").replaceFirstChar { it.uppercase() }
    }

    /** Takes the date words out, with the "by" or "on" in front of them. */
    private fun strip(t: String, date: DateParser.Parsed): String {
        fun cut(s: String, p: String): String? {
            val i = s.indexOf(p, ignoreCase = true)
            // "before Friday's meeting" isn't "before Friday".
            if (i < 0 || s.startsWith("'s", i + p.length)) return null
            val head = s.substring(0, i).replace(Regex("(?i)\\b(by|before|on|at|until|till|for|the|end of|this|next|coming)\\s*$"), "").replace(Regex("(?i)\\b(by|before|on|at)\\s*$"), "").trimEnd()
            // "Thursday night", "2pm-5pm": the rest of the time words go too.
            val tail = s.substring(i + p.length).replace(Regex("(?i)^( (night|morning|afternoon|evening)\\b)?( ?(-|–|to|till|until) ?\\d{1,2}(:\\d{2})? ?(am|pm)?\\b)?"), "")
            return (head + " " + tail.trimStart()).trim()
        }
        cut(t, date.phrase)?.let { return it.replace(Regex("(?i)[ ,]*\\b(by|before|on)? ?(mon|tues|wednes|thurs|fri|satur|sun)day,?$"), "") }
        val w = date.phrase.split(' ')
        for (k in 1 until w.size) {
            val one = cut(t, w.take(k).joinToString(" ")) ?: continue
            cut(one, w.drop(k).joinToString(" "))?.let { return it }
        }
        return t
    }

    // --- What a message does to a card that's already waiting ---

    enum class Close(val why: String) {
        YouCant("You said you can't"),
        Done("You said it's done"),
        Off("It was called off in the chat"),
        Taken("Someone else took it"),
    }

    private val noFromYou = Regex("(?i)^\\W*(no\\b(?! (problem|worries|prob))|nah|nope|can'?t|cannot|i can'?t|sorry,? (i )?can'?t|not (tonight|today|this|gonna)|i'?m (busy|not)|won'?t|maybe (next|another)|rain check|i have (class|work|practice|a )|pass)")
    private val noAnywhere = Regex("(?i)\\b(can'?t (make it|come|go|do it|tonight|sorry)|won'?t be able|not gonna make it|rain ?check|have to pass)\\b")
    private val doneByYou = Regex("(?i)\\b(already (did|sent|done|paid|submitted|brought|got)|just (sent|did|paid|submitted)|i did (it )?(yesterday|already)|sent it|it'?s done|done!?$|yeah yesterday)|^\\W*(sent|paid|done|did|ordered|submitted|emailed|venmoed|texted|called|bought|grabbed)( (it|you|them|him|her))?\\b.{0,12}$")
    private val offOneToOne = Regex("(?i)\\b(can'?t (make it|come|tonight|today|do it|anymore)|have to cancel|gotta cancel|never ?mind|nvm|rain ?check|something came up|raincheck)\\b")
    private val takenBy = Regex("(?i)^\\W*(on it|i'?(ve)? got it|i can( do (it|that))?|i'?ll (do|get|send|bring|grab|take|handle|print) |got it covered|i did|done|yep|sure)")

    /** Does this message settle the [sort] card that's waiting in the same chat? */
    fun closes(text: String, isSelf: Boolean, isGroup: Boolean, sort: Sort?): Close? {
        val t = text.replace('’', '\'').trim()
        if (isSelf) return when {
            doneByYou.containsMatchIn(t) && sort != Sort.Invite && sort != Sort.Notice -> Close.Done
            noFromYou.containsMatchIn(t) || noAnywhere.containsMatchIn(t) -> Close.YouCant
            else -> null
        }
        return when {
            off.containsMatchIn(t) -> Close.Off
            !isGroup && offOneToOne.containsMatchIn(t) -> Close.Off
            isGroup && sort == Sort.GroupAsk && takenBy.containsMatchIn(t) -> Close.Taken
            else -> null
        }
    }

    private val yesFromYou = Regex("(?i)^\\W*(yes|yeah|yea|yep|yup|sure|bet|ok|okay|sounds good|i'?m (in|down|there)|i'?ll be there|down|perfect|for sure|definitely|of course|works|see you|cool|alright|absolutely|count me in)\\b")
    fun agrees(text: String): Boolean = yesFromYou.containsMatchIn(text) && !noAnywhere.containsMatchIn(text)
}
