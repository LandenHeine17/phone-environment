package dev.landen.env.tasks

import dev.landen.env.data.TodoEntity
import dev.landen.env.todo.TodoRepository
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime

class TasksMergeTest {
    private val zone = ZoneId.of("America/Chicago")
    private val now = ZonedDateTime.of(2026, 12, 22, 9, 0, 0, 0, zone).toInstant().toEpochMilli()

    private fun todo(id: Long, title: String, remoteId: String? = null, dirty: Boolean = false, status: String = TodoRepository.STATUS_ACTIVE, dueAt: Long? = null, hasTime: Boolean = false) =
        TodoEntity(
            id = id, title = title, dueAt = dueAt, hasTime = hasTime, datePhrase = null, sourceFeedItemId = null, sourcePackage = null,
            patternKey = null, origin = TodoRepository.ORIGIN_MANUAL, status = status, createdAt = 1, doneAt = null,
            dedupeKey = "k$id", remoteId = remoteId, remoteUpdated = 1, dirty = dirty,
        )

    @Test
    fun newTaskOnLaptopShowsUp() {
        val steps = TasksMerge.pull(emptyList(), listOf(RemoteTask("r1", "Email advisor", LocalDate.of(2026, 12, 23), false, 5)), true, zone, now)
        val ins = steps.single() as TasksMerge.Step.Insert
        assertEquals("Email advisor", ins.todo.title)
        assertEquals("r1", ins.todo.remoteId)
        assertTrue(!ins.todo.dirty)
    }

    @Test
    fun completedTaskYouNeverHadStaysOut() {
        assertTrue(TasksMerge.pull(emptyList(), listOf(RemoteTask("r1", "Old", null, true, 5)), true, zone, now).isEmpty())
    }

    @Test
    fun phoneEditWinsUntilPushed() {
        val local = todo(1, "Buy batteries AA", remoteId = "r1", dirty = true)
        assertTrue(TasksMerge.pull(listOf(local), listOf(RemoteTask("r1", "Buy batteries", null, false, 9)), true, zone, now).isEmpty())
    }

    @Test
    fun laptopEditAppliesWhenPhoneDidntChange() {
        val local = todo(1, "Buy batteries", remoteId = "r1")
        val up = TasksMerge.pull(listOf(local), listOf(RemoteTask("r1", "Buy batteries AA", null, true, 9)), true, zone, now).single() as TasksMerge.Step.Update
        assertEquals("Buy batteries AA", up.todo.title)
        assertEquals(TodoRepository.STATUS_DONE, up.todo.status)
        assertEquals(9L, up.todo.remoteUpdated)
    }

    @Test
    fun sameDateKeepsTheTimeOfDay() {
        val at = ZonedDateTime.of(2026, 12, 23, 15, 30, 0, 0, zone).toInstant().toEpochMilli()
        val local = todo(1, "Lab report", remoteId = "r1", dueAt = at, hasTime = true)
        val r = RemoteTask("r1", "Lab report", LocalDate.of(2026, 12, 23), false, 1)
        assertEquals(local.copy(remoteUpdated = 1), TasksMerge.apply(local, r, zone))
    }

    @Test
    fun goneFromTheListIsRemovedHereOnlyAfterAFullRead() {
        val local = todo(1, "Buy batteries", remoteId = "r1")
        assertEquals(listOf(TasksMerge.Step.Delete(1)), TasksMerge.pull(listOf(local), emptyList(), true, zone, now))
        assertTrue(TasksMerge.pull(listOf(local), emptyList(), false, zone, now).isEmpty())
    }

    @Test
    fun phoneToDoWithSameWordsLinksInsteadOfDuplicating() {
        val local = todo(1, "Buy batteries!")
        val up = TasksMerge.pull(listOf(local), listOf(RemoteTask("r1", "buy batteries", null, false, 3)), true, zone, now).single() as TasksMerge.Step.Update
        assertEquals("r1", up.todo.remoteId)
        assertTrue(up.todo.dirty)
    }

    @Test
    fun timeOfDayGoesInNotesBecauseTasksKeepsOnlyTheDate() {
        val at = ZonedDateTime.of(2026, 12, 23, 15, 30, 0, 0, zone).toInstant().toEpochMilli()
        val body = TasksMerge.toRemote(todo(1, "Lab report", dueAt = at, hasTime = true), zone)
        assertEquals("2026-12-23T00:00:00.000Z", body.due)
        assertEquals("Due at 3:30 PM (from Phone Env)", body.notes)
        assertNull(TasksMerge.toRemote(todo(2, "No date"), zone).due)
    }

    @Test
    fun parsesGoogleDates() {
        assertEquals(LocalDate.of(2026, 12, 23), TasksMerge.parseDue("2026-12-23T00:00:00.000Z"))
        assertNull(TasksMerge.parseDue("garbage"))
        assertEquals(0L, TasksMerge.parseTime(null))
    }

    @Test
    fun aDayFromMountainTimeIsTheSameDayInLincoln() {
        val mountain = ZoneId.of("America/Denver")
        val local = todo(1, "Library book", remoteId = "r1", dueAt = ZonedDateTime.of(2026, 12, 23, 23, 59, 0, 0, mountain).toInstant().toEpochMilli())
        assertEquals("2026-12-23T00:00:00.000Z", TasksMerge.toRemote(local, zone).due)
        assertEquals(local, TasksMerge.apply(local, RemoteTask("r1", "Library book", LocalDate.of(2026, 12, 23), false, 1), zone))
    }
}
