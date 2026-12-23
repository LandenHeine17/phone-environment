package dev.landen.env.ideas

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import dev.landen.env.data.EnvDatabase
import dev.landen.env.notifications.model.Section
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
        ideas.notGoing(idea.id)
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
}
