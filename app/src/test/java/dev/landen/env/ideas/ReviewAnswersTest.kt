package dev.landen.env.ideas

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import dev.landen.env.data.EnvDatabase
import dev.landen.env.notifications.model.Section
import dev.landen.env.review.onDay
import dev.landen.env.todo.TodoRepository
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.util.TimeZone

/** Answering a Review card, end to end on a real (in-memory) database with a pretend calendar. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class ReviewAnswersTest {
    private class PretendCalendar : CalendarAccess {
        val starts = ArrayList<Long>()
        override fun canWrite() = true
        override fun around(from: Long, to: Long) = emptyList<ExistingEvent>()
        override fun add(calendar: String, title: String, start: Long, end: Long?, allDay: Boolean, location: String?, description: String?, repeat: RepeatRule?): WriteResult {
            synchronized(starts) { starts += start }
            return WriteResult.Added(starts.size.toLong())
        }
        override fun updateLocation(eventId: Long, calendarName: String?, location: String) = false
        override fun delete(eventId: Long) = false
    }

    private lateinit var db: EnvDatabase
    private val calendar = PretendCalendar()
    private lateinit var ideas: IdeasRepository
    private val before: TimeZone = TimeZone.getDefault()

    @Before
    fun setUp() {
        db = EnvDatabase.build(ApplicationProvider.getApplicationContext(), null)
        ideas = IdeasRepository({ db }, calendar, TodoRepository({ db }), { IdeaSettings() })
    }

    @After
    fun tearDown() {
        db.close()
        TimeZone.setDefault(before)
    }

    private fun dinner(zone: ZoneId): IdeaInput = IdeaInput(
        packageName = "com.samsung.android.messaging",
        appLabel = "Messages",
        section = Section.People,
        sender = "Sam",
        title = "Sam",
        text = "Want to get dinner tomorrow at 7pm?",
        postTime = LocalDateTime.of(2027, 1, 4, 15, 0).atZone(zone).toInstant().toEpochMilli(),
        isConversation = true,
    )

    @Test
    fun tappingAddTwiceAddsTheEventOnce() = runBlocking {
        val input = dinner(ZoneId.of(CalendarRules.ZONE))
        val idea = ideas.consider(input, now = input.postTime)!!
        listOf(async { ideas.add(idea.id) }, async { ideas.add(idea.id) }).awaitAll()
        assertEquals("events written", 1, calendar.starts.size)
    }

    @Test
    fun anAnsweredCardStaysAnswered() = runBlocking {
        val input = dinner(ZoneId.of(CalendarRules.ZONE))
        val idea = ideas.consider(input, now = input.postTime)!!
        ideas.add(idea.id)
        ideas.no(idea.id)
        ideas.planInstead(idea.id)
        ideas.taskInstead(idea.id)
        ideas.edit(idea.id) { it.copy(title = "Something else") }
        val after = ideas.get(idea.id)!!
        assertEquals(IdeaStatus.ADDED, after.status)
        assertEquals(idea.title, after.title)
        assertEquals("events written", 1, calendar.starts.size)
    }

    @Test
    fun aSchoolTimeMeansLincolnTimeWhileYoureHome() = runBlocking {
        val denver = ZoneId.of("America/Denver")
        TimeZone.setDefault(TimeZone.getTimeZone(denver))
        val input = IdeaInput(
            packageName = "com.microsoft.office.outlook",
            appLabel = "Outlook",
            section = Section.School,
            sender = "Prof. Lee",
            title = "Exam 1",
            text = "MATH 314 Exam 1 is Monday Feb 8 at 7pm in Avery 115.",
            postTime = LocalDateTime.of(2027, 1, 20, 9, 0).atZone(denver).toInstant().toEpochMilli(),
            isConversation = false,
        )
        val idea = ideas.consider(input, now = input.postTime)!!
        assertEquals(LocalDateTime.of(2027, 2, 8, 19, 0), Instant.ofEpochMilli(idea.startAt!!).atZone(ZoneId.of("America/Chicago")).toLocalDateTime())
        // Shown on the phone's own clock, the same as Google Calendar does.
        assertEquals("Mon Feb 8 at 6 PM", ReviewText.whenText(idea.startAt, true, input.postTime))
    }

    @Test
    fun aDayWithoutATimeStaysThatDayAfterTraveling() {
        val saved = LocalDateTime.of(2027, 2, 8, 23, 59).atZone(ZoneId.of("America/Denver")).toInstant().toEpochMilli()
        assertEquals(LocalDate.of(2027, 2, 8), IdeaTime.day(saved, hasTime = false, zone = ZoneId.of("America/Chicago")))
        assertEquals(LocalDate.of(2027, 2, 8), IdeaTime.day(saved, hasTime = false, zone = ZoneId.of("America/Los_Angeles")))
    }

    @Test
    fun anAllDayEventOnThatDayIsTheSameDay() {
        val noon = LocalDateTime.of(2026, 12, 19, 23, 59).atZone(IdeaTime.phone()).toInstant().toEpochMilli()
        val allDay = ExistingEvent(1, "Lunabotics – Workday", LocalDate.of(2026, 12, 19).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli(), 0, true, CalendarRules.CLUBS, null)
        assertTrue(Dedupe.sameEvent("Lunabotics – Workday", "Lunabotics", noon, false, allDay))
        val nextDay = allDay.copy(begin = allDay.begin + 24 * 3_600_000L)
        assertFalse(Dedupe.sameEvent("Lunabotics – Workday", "Lunabotics", noon, false, nextDay))
    }

    @Test
    fun aTimeInATextMeansTheTimeOnThePhone() = runBlocking {
        val denver = ZoneId.of("America/Denver")
        TimeZone.setDefault(TimeZone.getTimeZone(denver))
        val input = dinner(denver)
        val idea = ideas.consider(input, now = input.postTime)!!
        assertEquals(LocalTime.of(19, 0), Instant.ofEpochMilli(idea.startAt!!).atZone(denver).toLocalTime())
    }

    // --- One Review: To-do, Calendar, No, and explaining ---

    private class PretendBook : TasteBook {
        override var tastes = emptyList<Taste>()
        override var tally = emptyMap<String, Tally>()
        override fun count(key: String, yes: Int, no: Int, placeName: String) { val t = tally[key] ?: Tally(); tally = tally + (key to Tally(t.yes + yes, t.no + no)) }
        override fun save(t: Taste) { tastes = listOf(t) + tastes }
        override fun forget(id: String) { tastes = tastes.filterNot { it.id == id } }
    }
    private val book = PretendBook()
    private var asked = IdeaSettings()
    private fun learning() = IdeasRepository({ db }, calendar, TodoRepository({ db }), { asked }, book = book)
    private val monday = LocalDateTime.of(2027, 1, 4, 15, 0).atZone(ZoneId.of(CalendarRules.ZONE)).toInstant().toEpochMilli()

    private fun luna(text: String, minutes: Int = 0, self: Boolean = false, who: String = "Ana") = IdeaInput(
        packageName = "com.groupme.android", appLabel = "GroupMe", section = Section.Clubs, sender = who, title = "Lunabotics", text = text,
        postTime = monday + minutes * 60_000L, isConversation = true, isGroup = true, isSelf = self, threadKey = "gm|c:luna",
    )
    private suspend fun IdeasRepository.hear(i: IdeaInput) = consider(i, now = i.postTime)
    private suspend fun waiting() = db.ideas().waiting()

    @Test
    fun theSameCardCanGoEitherWay() = runBlocking {
        val r = learning()
        val a = r.hear(luna("Meeting tomorrow at 7pm in the shop"))!!
        assertEquals(null, r.taskInstead(a.id))
        assertEquals(IdeaStatus.TASK, r.get(a.id)!!.status)
        assertEquals(1, db.todos().all().size)
        assertEquals("nothing on the calendar", 0, calendar.starts.size)
        val b = r.hear(luna("Can everyone send me their shirt size by Friday?", 5))!!
        assertEquals("a to-do without a tap on Calendar", IdeasRepository.KIND_TASK, b.kind)
        assertEquals(null, r.planInstead(b.id))
        assertEquals(IdeaStatus.ADDED, r.get(b.id)!!.status)
        assertEquals(1, calendar.starts.size)
    }

    @Test
    fun aNoQuietsThatKindInThatChatAndUndoTakesItBack() = runBlocking {
        val r = learning()
        val a = r.hear(luna("Practice tomorrow at 6pm"))!!
        val (why, said) = r.no(a.id)
        assertEquals(null, why)
        assertTrue(said, said.startsWith("No more practice"))
        val next = r.hear(luna("Practice Thursday at 6pm", 60 * 24))!!
        assertEquals("quiet now", IdeaStatus.SKIPPED, next.status)
        assertEquals("another kind still asks", IdeaStatus.REVIEW, r.hear(luna("Meeting Thursday at 8pm in the shop", 60 * 24 + 5))!!.status)
        assertEquals(null, r.undoNo(a.id))
        assertEquals(IdeaStatus.REVIEW, r.get(a.id)!!.status)
        assertEquals(IdeaStatus.REVIEW, r.hear(luna("Practice Saturday at 6pm", 60 * 48))!!.status)
    }

    @Test
    fun explainingPutsAwayWhatsWaitingAndUndoBringsItBack() = runBlocking {
        val r = learning()
        val a = r.hear(luna("Practice tomorrow at 6pm"))!!
        val b = r.hear(luna("Practice Friday at 6pm", 300))!!
        val m = r.hear(luna("Meeting Thursday at 8pm in the shop", 600))!!
        val heard = TasteParser.parse("don't suggest stuff like this", r.factsOf(a)!!, "id1", monday + 700 * 60_000L)
        assertEquals(2, r.teach(heard.taste!!, monday + 700 * 60_000L))
        assertEquals(listOf(m.id), waiting().map { it.id })
        assertEquals(IdeaStatus.SKIPPED, r.hear(luna("Practice Saturday at 6pm", 800))!!.status)
        r.unteach(heard.taste!!)
        assertTrue(waiting().map { it.id }.containsAll(listOf(a.id, b.id, m.id)))
        assertTrue(book.tastes.isEmpty())
    }

    @Test
    fun cantMakeItSettlesTheCard() = runBlocking {
        val r = learning()
        val a = r.hear(luna("Can someone grab ice before the social tonight at 7?"))
        assertTrue(a != null)
        assertEquals(1, waiting().size)
        r.hear(luna("I got it", 4, who = "Ben"))
        assertEquals("someone else took it", 0, waiting().size)
        assertEquals(IdeaStatus.SKIPPED, r.get(a!!.id)!!.status)
    }

    @Test
    fun aNewTimeChangesTheCardInsteadOfAddingOne() = runBlocking {
        val r = learning()
        r.hear(luna("Meeting tomorrow at 7pm in the shop"))
        r.consider(luna("actually 8pm", 5).copy(before = listOf(ChatLine("Ana", "Meeting tomorrow at 7pm in the shop", monday, false))), now = monday + 300_000L)
        val card = waiting().single()
        assertEquals(LocalTime.of(20, 0), Instant.ofEpochMilli(card.startAt!!).atZone(ZoneId.of(CalendarRules.ZONE)).toLocalTime())
    }

    @Test
    fun theAiLooksFirstAndNothingGetsStuck() = runBlocking {
        asked = IdeaSettings(aiFirst = true)
        val r = learning()
        val a = r.hear(luna("Practice tomorrow at 6pm").copy(feedItemId = 1))!!
        val b = r.hear(luna("Meeting Thursday at 8pm in the shop", 5).copy(feedItemId = 1))!!
        val c = r.hear(luna("Can everyone send me their shirt size by Friday?", 6).copy(feedItemId = 1))!!
        assertEquals(listOf(IdeaStatus.CHECKING, IdeaStatus.CHECKING, IdeaStatus.CHECKING), listOf(a, b, c).map { it.status })
        r.refine(a.id, luna("Practice tomorrow at 6pm"), null, monday, keep = false)
        r.refine(b.id, luna("Meeting Thursday at 8pm in the shop", 5), null, monday, keep = true)
        assertEquals(IdeaStatus.SKIPPED, r.get(a.id)!!.status)
        assertEquals(IdeaStatus.REVIEW, r.get(b.id)!!.status)
        r.showUnchecked(now = monday + 7 * 60_000L)
        assertEquals("the AI never got to it", IdeaStatus.REVIEW, r.get(c.id)!!.status)
    }

    @Test
    fun aChatYouSwitchOffGoesToSkippedAndUndoBringsItBack() = runBlocking {
        val r = learning()
        val a = r.hear(luna("Practice tomorrow at 6pm"))!!
        r.dropWaitingFrom("gm|c:luna")
        assertEquals(IdeaStatus.SKIPPED, r.get(a.id)!!.status)
        r.bringBackFrom("gm|c:luna")
        assertEquals(IdeaStatus.REVIEW, r.get(a.id)!!.status)
    }

    @Test
    fun oldCardsAreReadAgainOnce() = runBlocking {
        val r = learning()
        suspend fun old(title: String, kind: String, text: String, key: String): Pair<Long, IdeaInput> {
            val made = r.hear(luna("Practice tomorrow at 6pm").copy(threadKey = key))!!
            val id = made.id
            db.ideas().update(made.copy(title = title, kind = kind, sort = null, topic = null, messageAt = null, place = null, reason = "Watch-only for now", feedItemId = id, dedupeKey = "old$key"))
            return id to luna(text)
        }
        val junk = old("Practice", "event", "practice was so long today lol", "a")
        val good = old("Meeting", "event", "Meeting tomorrow at 7pm in the shop", "b")
        val gone = old("Something", "task", "", "c")
        val ask = old("Sam: Can everyone send me their shirt size by Friday?", "task", "Can everyone send me their shirt size by Friday?", "d")
        val named = old("My shirt thing", "task", "Can everyone send me their shirt size by Friday?", "e")
        val quoted = luna(ask.second.text).copy(sender = "Sam")
        val texts = mapOf(junk, good, ask.first to quoted, named.first to quoted)
        assertEquals(1, r.readAgain(monday) { texts[it.id] })
        assertEquals(IdeaStatus.SKIPPED, r.get(junk.first)!!.status)
        assertEquals(IdeaStatus.REVIEW, r.get(good.first)!!.status)
        assertEquals("Meeting", r.get(good.first)!!.title)
        assertTrue(r.get(ask.first)!!.title, r.get(ask.first)!!.title.startsWith("Send Sam"))
        assertEquals("a name you typed stays", "My shirt thing", r.get(named.first)!!.title)
        assertEquals("no message left to read, so it stays", IdeaStatus.REVIEW, r.get(gone.first)!!.status)
        assertEquals("only once", 0, db.ideas().oldReadings().size)
        // You can still get it back.
        assertEquals(null, r.backToReview(junk.first))
        assertEquals(IdeaStatus.REVIEW, r.get(junk.first)!!.status)
    }

    @Test
    fun aCardCanMoveToAnotherDay() {
        val zone = ZoneId.of(CalendarRules.ZONE)
        val card = dev.landen.env.data.CalendarIdeaEntity(
            createdAt = 1, kind = "event", title = "x", calendar = "Personal", startAt = monday, endAt = monday + 5_400_000L, hasTime = true, datePhrase = null, location = null,
            bring = null, going = "unknown", repeats = false, score = 1.0, status = "review", reason = null, sourceKey = "k", sourcePackage = "p", sourceLabel = "P", chatName = null,
            sender = null, feedItemId = null, dedupeKey = "d", eventId = null, byModel = false, fromShare = false, suspicious = false, autoAdded = false, decidedAt = null,
        )
        fun at(ms: Long?) = Instant.ofEpochMilli(ms!!).atZone(zone).toLocalDateTime()
        val moved = card.onDay(LocalDate.of(2027, 1, 9), zone)
        assertEquals(LocalDateTime.of(2027, 1, 9, 15, 0), at(moved.startAt))
        assertEquals(LocalDateTime.of(2027, 1, 9, 16, 30), at(moved.endAt))
        val dayOnly = card.copy(startAt = null, endAt = null, hasTime = false).onDay(LocalDate.of(2027, 1, 9), zone)
        assertEquals(LocalDateTime.of(2027, 1, 9, 23, 59), at(dayOnly.startAt))
        assertEquals(null, dayOnly.endAt)
    }

    @Test
    fun thePhonesOwnNotificationsNeverAsk() {
        runBlocking {
            val at = LocalDateTime.of(2026, 12, 27, 22, 40).atZone(ZoneId.of("America/Denver")).toInstant().toEpochMilli()
            fun from(pkg: String, text: String, phone: Boolean? = null) = IdeaInput(
                packageName = pkg, appLabel = "x", section = Section.Updates, sender = "Reminder", title = "Reminder", text = text, postTime = at, isConversation = false, threadKey = "$pkg|$text",
            ).let { if (phone == null) it else it.copy(fromPhone = phone) }
            assertEquals(null, ideas.consider(from("android", "You're now in Mountain Standard Time (GMT-07:00)"), now = at))
            assertEquals(null, ideas.consider(from("com.android.settings", "Please submit the form by Friday at 5pm"), now = at))
            assertEquals("a part without an icon", null, ideas.consider(from("com.maker.part", "Please submit the form by Friday at 5pm", phone = true), now = at))
            assertTrue("an app does", ideas.consider(from("com.some.app", "Please submit the form by Friday at 5pm"), now = at) != null)
        }
    }

    /** What earlier builds left in Review. */
    @Test
    fun cardsFromThePhoneAndFromShopsArePutAwayAfterTheUpdate() {
        runBlocking {
            val at = System.currentTimeMillis()
            val input = dinner(ZoneId.of(CalendarRules.ZONE))
            val real = ideas.consider(input, now = input.postTime)!!
            fun old(n: Int, pkg: String, label: String, title: String) =
                real.copy(id = 0, title = title, sourcePackage = pkg, sourceLabel = label, sort = null, place = null, feedItemId = null, dedupeKey = "old$n", createdAt = at)
            val zone = db.ideas().insert(old(1, "android", "Android System", "Plans"))
            val ad = db.ideas().insert(old(2, "com.maverik.app", "Maverik", "Grab a fresh pizza for dinner"))
            val asked = db.ideas().insert(old(3, "android", "Android System", "Plans again").copy(reason = "You asked to see it"))
            ideas.readAgain(now = at)
            assertEquals(IdeaStatus.SKIPPED, db.ideas().get(zone)!!.status)
            assertEquals(IdeaStatus.SKIPPED, db.ideas().get(ad)!!.status)
            assertEquals("one you brought back stays", IdeaStatus.REVIEW, db.ideas().get(asked)!!.status)
            assertEquals(IdeaStatus.REVIEW, db.ideas().get(real.id)!!.status)
        }
    }
}
