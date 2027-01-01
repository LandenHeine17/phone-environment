package dev.landen.env.ideas

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import dev.landen.env.data.CalendarIdeaEntity
import dev.landen.env.data.EnvDatabase
import dev.landen.env.todo.TodoRepository
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.Instant
import java.util.TimeZone

/**
 * Whole made-up chats, message by message, on a real database: what ends up in Review, and is it what
 * you'd want asked? The rules were written with these, so they have to stay right; chats nobody tuned
 * for do worse (about half of the real ones are missed, see DATA_MODEL.md).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class ReviewChatsTest {
    private object NoCalendar : CalendarAccess {
        override fun canWrite() = true
        override fun around(from: Long, to: Long) = emptyList<ExistingEvent>()
        override fun add(calendar: String, title: String, start: Long, end: Long?, allDay: Boolean, location: String?, description: String?, repeat: RepeatRule?): WriteResult = WriteResult.Added(1)
        override fun updateLocation(eventId: Long, calendarName: String?, location: String) = false
        override fun delete(eventId: Long) = false
    }

    private val before: TimeZone = TimeZone.getDefault()
    private lateinit var db: EnvDatabase

    @Before fun setUp() {
        TimeZone.setDefault(TimeZone.getTimeZone(ReviewChats.zone))
        db = EnvDatabase.build(ApplicationProvider.getApplicationContext(), null)
    }

    @After fun tearDown() {
        db.close()
        TimeZone.setDefault(before)
    }

    private class Score(val set: String) {
        var cards = 0; var right = 0; var junk = 0; var missed = 0; var timed = 0; var onTime = 0; var kinds = 0; var kindRight = 0
        val notes = ArrayList<String>()
        override fun toString() = "$set: $cards cards, $right right ($onTime of $timed at the right time, $kindRight of $kinds the right kind), $junk junk, $missed missed\n" + notes.joinToString("\n")
    }

    private fun score(set: String): Score = runBlocking {
        val s = Score(set)
        for (chat in ReviewChats.all.filter { it.set == set }) {
            db.ideas().deleteAll()
            val repo = IdeasRepository({ db }, NoCalendar, TodoRepository({ db }), { IdeaSettings() })
            chat.lines.indices.forEach { i -> chat.input(i).let { repo.consider(it, now = it.postTime) } }
            val open = chat.wants.toMutableList()
            for (card in db.ideas().waiting()) {
                s.cards++
                val hit = open.firstOrNull { it.fits(card.title + " / " + card.topic) }
                if (hit == null) { s.junk++; s.notes += "  junk in ${chat.title}: ${line(card)}"; continue }
                open -= hit
                s.right++
                if (hit.whenText != null) { s.timed++; if (at(card).startsWith(hit.whenText)) s.onTime++ else s.notes += "  wrong time in ${chat.title}: ${line(card)}, wanted ${hit.whenText}" }
                if (hit.kind != "either") { s.kinds++; if ((hit.kind == "todo") == (card.kind == IdeasRepository.KIND_TASK)) s.kindRight++ else s.notes += "  wrong kind in ${chat.title}: ${line(card)}" }
            }
            s.missed += open.size
            open.forEach { s.notes += "  missed in ${chat.title}: ${it.words}" }
        }
        println("REVIEW CHATS $s")
        s
    }

    private fun at(c: CalendarIdeaEntity) = c.startAt?.let { Instant.ofEpochMilli(it).atZone(ReviewChats.zone).toLocalDateTime().toString() }.orEmpty()
    private fun line(c: CalendarIdeaEntity) = "${c.kind} \"${c.title}\" ${at(c)}"

    @Test fun chatsTheRulesWereWrittenWithStayRight() {
        for (set in listOf("tune", "fresh", "late", "seen")) {
            val s = score(set)
            assertTrue(s.toString(), s.junk == 0 && s.missed <= 3 && s.onTime == s.timed && s.kindRight == s.kinds)
        }
    }
}
