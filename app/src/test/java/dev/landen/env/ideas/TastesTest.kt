package dev.landen.env.ideas

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Learning in Review: what a No quiets, and what the app makes of your own words after holding a card. */
class TastesTest {
    private val practice = CardFacts(
        place = "gm|c:luna", placeName = "Lunabotics", sender = "Sam", app = "com.groupme.android", appLabel = "GroupMe",
        sort = Sort.Notice, topic = "practice", kind = IdeaKind.Event, title = "Lunabotics – Practice", text = "Practice is at 6 tomorrow, don't be late",
        isGroup = true, hasDay = true, hasTime = true,
    )
    private val meeting = practice.copy(topic = "meeting", title = "Lunabotics – Meeting", text = "Meeting moved to 7pm tomorrow")
    private val elsewhere = practice.copy(place = "gm|c:band", placeName = "Band", sender = "Ana", text = "rehearsal tomorrow at 6", topic = "rehearsal", title = "Rehearsal")
    private val dinner = CardFacts(
        place = "sms|c:mom", placeName = "Mom", sender = "Mom", app = "com.samsung.android.messaging", appLabel = "Messages",
        sort = Sort.Invite, topic = "dinner", kind = IdeaKind.Event, title = "Dinner", text = "Dinner Sunday at 6?", isGroup = false, hasDay = true, hasTime = true,
    )
    private val send = practice.copy(sort = Sort.GroupAsk, topic = "send", kind = IdeaKind.Task, title = "Send the parts order", text = "Can someone send the parts order by Thursday?", hasTime = false)

    private fun hear(said: String, f: CardFacts = practice) = TasteParser.parse(said, f, "id", 1L)
    private fun does(said: String, f: CardFacts = practice): String = hear(said, f).taste?.let { Tastes.describe(it) } ?: "?"
    private fun quiet(t: Taste, f: CardFacts) = Tastes.judge(f, listOf(t), emptyMap()).quiet

    // --- No ---

    private fun tally(vararg p: Pair<CardFacts, Tally>) = p.associate { (f, t) -> Tastes.key(f.place, f.sort, f.topic) to t }

    @Test fun oneNoQuietsThatKindFromThatChatOnly() {
        val t = tally(practice to Tally(0, 1))
        assertTrue(Tastes.judge(practice, emptyList(), t).quiet)
        assertFalse("another kind", Tastes.judge(meeting, emptyList(), t).quiet)
        assertFalse("another chat", Tastes.judge(practice.copy(place = "x"), emptyList(), t).quiet)
        assertEquals("No more practice announcements from Lunabotics", Tastes.afterNo(practice, t))
    }

    @Test fun anInviteToYouTakesTwo() {
        assertFalse(Tastes.judge(dinner, emptyList(), tally(dinner to Tally(0, 1))).quiet)
        assertTrue(Tastes.judge(dinner, emptyList(), tally(dinner to Tally(0, 2))).quiet)
        assertEquals("Okay. One more No and dinner invites from Mom stop", Tastes.afterNo(dinner, tally(dinner to Tally(0, 1))))
    }

    @Test fun yesesKeepItOpenAndOpenItAgain() {
        assertFalse(Tastes.judge(practice, emptyList(), tally(practice to Tally(1, 1))).quiet)
        assertFalse(Tastes.judge(practice, emptyList(), tally(practice to Tally(1, 2))).quiet)
        assertTrue(Tastes.judge(practice, emptyList(), tally(practice to Tally(1, 3))).quiet)
    }

    @Test fun threeNoesToDifferentThingsQuietTheKind() {
        val game = practice.copy(topic = "game")
        val t = tally(practice to Tally(0, 2), meeting to Tally(0, 1))
        assertTrue(Tastes.judge(game, emptyList(), t).quiet)
        assertFalse("an ask is another kind", Tastes.judge(send, emptyList(), t).quiet)
    }

    // --- Your own words ---

    @Test fun likeThisMeansThisKindFromThisChat() {
        for (said in listOf("dont recommend stuff like this", "Don't suggest stuff like this", "stop showing me these", "no more like this", "not relevant", "i dont care about this kind of stuff", "never this")) {
            assertEquals(said, "Never suggest practice announcements from Lunabotics.", does(said))
        }
        val t = hear("dont recommend stuff like this").taste!!
        assertTrue(quiet(t, practice))
        assertFalse(quiet(t, meeting))
        assertFalse(quiet(t, elsewhere))
    }

    @Test fun yourOwnTopicCountsEverywhereUnlessYouSayWhere() {
        assertEquals("Never suggest anything about practice, rehearsal or training from anywhere.", does("don't suggest practices"))
        assertTrue(quiet(hear("never show me practices").taste!!, elsewhere))
        assertEquals("Never suggest anything about practice, rehearsal or training from Lunabotics.", does("don't suggest practices from this chat"))
        assertFalse(quiet(hear("don't suggest practices from this chat").taste!!, elsewhere))
        assertEquals("Never suggest anything about fundraiser, donation, donate or fundraising from anywhere.", does("stop with the fundraisers"))
        assertEquals("Never suggest anything about volleyball from anywhere.", does("i don't want volleyball stuff in any chat"))
    }

    @Test fun wholeChatsPeopleAndApps() {
        assertEquals("Never suggest anything from Lunabotics.", does("don't suggest anything from this chat"))
        assertEquals("Never suggest anything from Lunabotics.", does("nothing from lunabotics please"))
        assertEquals("Never suggest anything from Sam.", does("ignore everything from sam"))
        assertEquals("Never suggest anything from Snapchat.", does("stop suggesting stuff from snapchat"))
        assertEquals("Never suggest anything about survey, evaluation, feedback form or questionnaire from email.", does("no surveys from email"))
    }

    @Test fun onlyWhen() {
        assertEquals("Only suggest anything from Lunabotics when they ask you directly.", does("only if they ask me directly"))
        assertEquals("Only suggest anything from Lunabotics when they ask you directly.", does("only suggest things from this chat when someone asks me"))
        assertEquals("Only suggest anything from Lunabotics when they ask you directly.", does("don't suggest stuff from this chat that isn't for me"))
        assertEquals("Only suggest anything from Lunabotics when there's a time.", does("only when there's a time"))
        val t = hear("only if they ask me").taste!!
        assertTrue(quiet(t, send))
        assertFalse(quiet(t, send.copy(sort = Sort.Ask, text = "Landen can you send the parts order")))
    }

    @Test fun kindsOfThings() {
        assertEquals("Never suggest announcements from Lunabotics.", does("no announcements from this group"))
        assertEquals("Never suggest to-dos from Lunabotics.", does("don't make to-dos from this chat"))
        assertEquals("Never suggest plans from Lunabotics.", does("no calendar stuff from this chat"))
    }

    @Test fun moreAndWhichList() {
        assertEquals("Always ask about anything about practice, rehearsal or training from Lunabotics.".replace("about anything about", "about anything about"), does("always show me practices from this chat"))
        assertEquals("Offer practice announcements from Lunabotics as a to-do first.", does("put stuff like this on my to-do list"))
        assertEquals("Offer asks to send something from Lunabotics for the calendar first.", does("this should be on my calendar", send).replace("group asks", "asks"))
        val always = hear("more like this").taste!!
        assertFalse("what you asked for beats an old No", Tastes.judge(practice, listOf(always), tally(practice to Tally(0, 5))).quiet)
        assertEquals(IdeaKind.Task, Tastes.judge(practice, listOf(hear("put stuff like this on my to-do list").taste!!), emptyMap()).kind)
    }

    @Test fun onlyAbout() {
        val t = hear("only tell me about meetings and exams from this chat").taste!!
        assertEquals("Only suggest anything about meeting, sync, standup, town hall, exam, final, midterm or quiz from Lunabotics.", Tastes.describe(t))
        assertTrue(quiet(t, practice))
        assertFalse(quiet(t, meeting))
        assertFalse("other chats aren't touched", quiet(t, elsewhere))
    }

    @Test fun thingsItCantCheckAreSaidSo() {
        assertTrue(hear("only practices on weekends").missed.orEmpty().contains("weekends"))
        assertNull(hear("don't suggest stuff more than 2 weeks out").taste)
        assertNotNull(hear("i already have this on my calendar").hint)
        assertNotNull(hear("they're just talking").hint)
    }

    @Test fun theReasonAfterwardsDoesntChangeIt() {
        assertEquals("Never suggest practice announcements from Lunabotics.", does("don't suggest stuff like this because i'm not on the drive team"))
        assertEquals("Never suggest anything about practice, rehearsal or training from anywhere.", does("dont suggest practices, i dont play"))
    }

    @Test fun itSaysWhenItDidntGetIt() {
        for (said in listOf("hmm", "ok", "purple monkey", "the thing with the stuff")) assertNull(said, hear(said).taste)
        val half = hear("don't suggest practices unless coach moves them")
        assertNotNull(half.taste)
        assertEquals("unless coach moves them", half.missed)
        assertNull("everything, everywhere is a switch in Settings", hear("never suggest anything from anyone").taste)
    }

    @Test fun theNewestExplanationWins() {
        val never = hear("no practices from this chat").taste!!.copy(at = 1)
        val always = hear("always show me practices from this chat").taste!!.copy(id = "b", at = 2)
        assertFalse(Tastes.judge(practice, listOf(never, always), emptyMap()).quiet)
        assertTrue(Tastes.judge(practice, listOf(never.copy(at = 3), always), emptyMap()).quiet)
    }

    @Test fun savedAndReadBack() {
        for (said in listOf("dont recommend stuff like this", "only if they ask me", "no surveys from email")) {
            val t = hear(said).taste!!
            assertEquals(t, Taste.fromJson(t.toJson()))
        }
        assertNull(Taste.fromJson(org.json.JSONObject("{\"id\":\"x\",\"wish\":\"Never\",\"where\":\"Chat\"}")))
    }

    @Test fun moreWaysPeopleSayIt() {
        assertEquals("Only suggest anything about lunch from Lunabotics.", does("dont show me these unless its about lunch"))
        assertEquals("Never suggest practice announcements from Lunabotics.", does("not for me"))
        assertEquals("Never suggest asks from Lunabotics.", does("dont suggest when random people ask for stuff"))
        assertTrue(does("no more food stuff").startsWith("Never suggest anything about food, dinner, lunch"))
        assertEquals("no dinners leaves lunch alone", listOf("dinner", "supper"), Tastes.relatives("dinners"))
        assertTrue(Tastes.relatives("dues").let { "venmo" in it && "homework" !in it })
        assertNotNull(hear("it got the time wrong").hint)
        assertNull(hear("only tell me if it's due soon").taste)
    }

    // --- Days and times ---

    private fun at(day: Int, hour: Int, minute: Int = 0) = java.time.LocalDateTime.of(2027, 1, day, hour, minute)   // January 2, 2027 is a Saturday

    @Test fun daysAndTimesInYourWords() {
        mapOf(
            "nothing on weekends" to "Never suggest anything from Lunabotics on weekends.",
            "nothing before 9am" to "Never suggest anything from Lunabotics before 9 AM.",
            "I never go to anything that starts before 9" to "Never suggest anything from Lunabotics before 9 AM.",
            "no practices on weekends" to "Never suggest anything about practice, rehearsal or training from anywhere on weekends.",
            "don't suggest stuff like this on tuesdays" to "Never suggest practice announcements from Lunabotics on Tuesdays.",
            "nothing on tuesdays and thursdays after 5pm" to "Never suggest anything from Lunabotics on Tuesdays and Thursdays after 5 PM.",
            "no morning practices" to "Never suggest anything about practice, rehearsal or training from anywhere between 4 AM and noon.",
            "nothing after 10 from anyone" to "Never suggest anything from anywhere after 10 PM.",
            "nothing past midnight" to "Never suggest anything from Lunabotics between midnight and 4 AM.",
            "only on weekends" to "Only suggest anything from Lunabotics on weekends.",
            "only show these if it's after 5:30" to "Only suggest practice announcements from Lunabotics after 5:30 PM.",
            "i can't go on friday nights" to "Never suggest anything from Lunabotics on Fridays between 6 PM and 4 AM.",
            "i work on saturdays" to "Never suggest anything from Lunabotics on Saturdays.",
            "don't suggest practice unless it's on a weekend" to "Only suggest anything about practice, rehearsal or training from anywhere on weekends.",
        ).forEach { (said, does) -> assertEquals(said, does, does(said)) }
        assertEquals("not a day of its own", null, hear("not this saturday").taste)
        assertTrue(hear("not this saturday").hint != null)
        assertEquals("a game night is a thing, not a time", null, hear("no game nights").taste?.times)
        val named = practice.copy(placeName = "Friday Night Lights")
        assertEquals("Never suggest anything from Friday Night Lights.", does("nothing from friday night lights", named))
    }

    @Test fun daysAndTimesHoldOnlyThen() {
        val weekend = hear("nothing on weekends").taste!!
        assertTrue(quiet(weekend, practice.copy(at = at(2, 10))))
        assertFalse(quiet(weekend, practice.copy(at = at(4, 10))))
        assertFalse("no day, so it can't tell", quiet(weekend, practice.copy(hasDay = false, hasTime = false)))
        val early = hear("nothing before 9am").taste!!
        assertTrue(quiet(early, practice.copy(at = at(4, 8, 59))))
        assertFalse(quiet(early, practice.copy(at = at(4, 9))))
        assertFalse("a day with no time", quiet(early, practice.copy(at = at(4, 0), hasTime = false)))
        val only = hear("only on weekends").taste!!
        assertFalse(quiet(only, practice.copy(at = at(3, 10))))
        assertTrue(quiet(only, practice.copy(at = at(5, 10))))
        assertFalse("a to-do without a day still asks", quiet(only, send.copy(hasDay = false)))
        val night = hear("i can't go on friday nights").taste!!
        assertTrue(quiet(night, practice.copy(at = at(8, 21))))
        assertTrue("still Friday night", quiet(night, practice.copy(at = at(9, 1))))
        assertFalse(quiet(night, practice.copy(at = at(8, 15))))
        assertFalse(quiet(night, practice.copy(at = at(9, 21))))
        for (t in listOf(weekend, early, only, night)) assertEquals(t, Taste.fromJson(org.json.JSONObject(t.toJson().toString())))
    }

    @Test fun moneyIsAlsoADollarSign() {
        val t = hear("no stuff that costs money").taste!!
        assertTrue(quiet(t, practice.copy(text = "Ski trip Jan 9, it's \$120 each, who's coming?", title = "Ski trip", topic = "trip")))
        assertFalse(quiet(t, practice.copy(text = "Free pizza at 6", title = "Pizza", topic = "pizza")))
    }
}
