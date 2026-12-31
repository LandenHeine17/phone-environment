package dev.landen.env.todo

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId

/** Canvas due dates (the only thing that lands on To-do by itself), and what the old Suggested list was taught. */
class TodoDetectorTest {
    private val zone = ZoneId.of("America/Chicago")
    private val posted = LocalDateTime.parse("2026-12-16T10:00").atZone(zone).toInstant().toEpochMilli()

    @Test fun aCanvasDueDateIsRead() {
        val got = TodoDetector.canvas("CSCE 156", "Assignment 5 is due Dec 19 at 11:59 PM", posted, zone)!!
        assertEquals("CSCE 156: Assignment 5 is due Dec 19 at 11:59 PM", got.title)
        assertEquals(LocalDateTime.parse("2026-12-19T23:59"), Instant.ofEpochMilli(got.dueAt).atZone(zone).toLocalDateTime())
    }

    @Test fun canvasGradesAndAnnouncementsArent() {
        assertNull(TodoDetector.canvas("MATH 208", "New announcement: Enjoy your break!", posted, zone))
        assertNull(TodoDetector.canvas("MATH 208", "Your grade for Exam 2 was posted today", posted, zone))
        assertNull(TodoDetector.canvas("MATH 208", "HW1 was due Dec 2", posted, zone))
    }

    @Test fun whatTheOldListLearnedStillCounts() {
        assertTrue(!TodoLearning.isMuted(accepted = 0, dismissed = 2))
        assertTrue(TodoLearning.isMuted(accepted = 0, dismissed = 3))
        assertTrue(!TodoLearning.isMuted(accepted = 2, dismissed = 3))
        assertTrue(TodoLearning.isMuted(accepted = 2, dismissed = 5))
        assertEquals("com.groupme.android|bring", TodoLearning.key("com.groupme.android", "Everyone bring your laptops Thursday"))
        assertEquals("com.groupme.android|due", TodoLearning.key("com.groupme.android", "Club dues payment is due 1/5, please pay"))
        assertNull(TodoLearning.key("com.groupme.android", "nice"))
    }
}
