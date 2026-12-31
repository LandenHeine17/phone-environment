package dev.landen.env.backup

import dev.landen.env.modes.HomeCard
import dev.landen.env.modes.Mode
import dev.landen.env.modes.Rule
import dev.landen.env.modes.RuleType
import dev.landen.env.notifications.model.Section
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BackupFormatTest {
    private val free = Mode(1, "Free", 0xFF8AB4F8, 0, null, emptySet(), Section.entries.toSet(), HomeCard.DEFAULT_ORDER, true)
    private val klass = Mode(7, "Class", 0xFFF28B82, 40, listOf("a/b#0"), setOf("c/d#0"), setOf(Section.People, Section.School), listOf(HomeCard.Now, HomeCard.Todo), false, 2)
    private val rules = listOf(
        Rule(3, 7, RuleType.Time, days = setOf(1, 3, 5), startMinute = 600, endMinute = 650),
        Rule(4, 7, RuleType.Location, text = "Library", lat = 40.8, lon = -96.7, radiusMeters = 300),
    )

    @Test
    fun roundTrips() {
        val todo = BackupTodo("Call mom Friday", 123L, false, false, 99L, null)
        val text = BackupFormat.encode(Backup(listOf(free, klass), rules, listOf(todo)), 5L)
        val back = BackupFormat.decode(text)
        assertEquals(listOf(free, klass), back.modes)
        assertEquals(rules.map { it.copy(id = 0) }, back.rules)
        assertEquals(listOf(todo), back.todos)
    }

    @Test
    fun rejectsOtherFiles() {
        val e = runCatching { BackupFormat.decode("{\"hello\":1}") }.exceptionOrNull()
        assertTrue(e is IllegalArgumentException)
        assertTrue(runCatching { BackupFormat.decode("not json") }.exceptionOrNull() is IllegalArgumentException)
    }

    @Test
    fun dropsRulesForMissingModes() {
        val text = BackupFormat.encode(Backup(listOf(free), rules, emptyList()), 5L)
        assertEquals(0, BackupFormat.decode(text).rules.size)
        assertNull(BackupFormat.decode(text).modes.single().pinnedApps)
    }

    @Test
    fun feedbackRoundTripsAndOldFilesStillLoad() {
        val note = dev.landen.env.feedback.FeedbackEntry(11, 22, "Bigger buttons", false, "Free", "Home", "0.1.11")
        val text = BackupFormat.encode(Backup(listOf(free), emptyList(), emptyList(), listOf(note)), 5L)
        assertEquals(listOf(note), BackupFormat.decode(text).feedback)
        // A version 1 file (no feedback key) still restores.
        val v1 = org.json.JSONObject(text).put("version", 1).apply { remove("feedback") }.toString()
        val old = BackupFormat.decode(v1)
        assertEquals(listOf(free), old.modes)
        assertEquals(emptyList<dev.landen.env.feedback.FeedbackEntry>(), old.feedback)
    }

    @Test
    fun roomMapAndNotesRoundTripAndOldFilesHaveNone() {
        val layout = dev.landen.env.plane.RoomLayout.DEFAULT.move(dev.landen.env.plane.Room.Notes, dev.landen.env.plane.Cell(2, 0))!!.encode()
        val note = dev.landen.env.rooms.Note(7, "milk\neggs", created = 5, edited = 9, pinned = true)
        val screens = dev.landen.env.looks.ScreenPictures(on = true).with(dev.landen.env.looks.PictureScreen.Feed, dev.landen.env.looks.PicturePick.Black)
        val text = BackupFormat.encode(Backup(listOf(free), emptyList(), emptyList(), roomLayout = layout, notes = listOf(note), screens = screens), 5L)
        val back = BackupFormat.decode(text)
        assertEquals(layout, back.roomLayout)
        assertEquals(listOf(note), back.notes)
        assertEquals(screens, back.screens)
        val old = BackupFormat.decode(BackupFormat.encode(Backup(listOf(free), emptyList(), emptyList()), 5L).replace("\"version\": ${BackupFormat.VERSION}", "\"version\": 3"))
        assertEquals(emptyList<dev.landen.env.ideas.Taste>(), old.tastes)
        val taste = dev.landen.env.ideas.Taste(
            "t1", dev.landen.env.ideas.Wish.OnlyIf, dev.landen.env.ideas.Where.Chat, "gm|c:luna", "Lunabotics", listOf("practice"), setOf(dev.landen.env.ideas.Sort.Notice),
            dev.landen.env.ideas.Need.ToYou, "only if they ask me", 9,
        )
        val everywhere = taste.copy(id = "t2", where = dev.landen.env.ideas.Where.Everywhere, place = null, placeName = null, need = null, words = emptyList(), sorts = emptySet())
        assertEquals(listOf(taste, everywhere), BackupFormat.decode(BackupFormat.encode(Backup(listOf(free), emptyList(), emptyList(), tastes = listOf(taste, everywhere)), 5L)).tastes)
        assertNull(old.roomLayout)
        assertEquals(emptyList<dev.landen.env.rooms.Note>(), old.notes)
        assertNull(old.screens)
        // A file from when Notes was one page.
        val page = BackupFormat.decode(BackupFormat.encode(Backup(listOf(free), emptyList(), emptyList()), 5L).replace("\"rules\"", "\"notes\": \"milk\", \"rules\""))
        assertEquals("milk", page.notesPage)
        // One saved when there were more rooms.
        val before = BackupFormat.decode(text.replace(layout, "Feed:0,-1;Search:0,1;Todo:-1,0;Feedback:1,0;Review:-1,-1;Calendar:1,-1;Notes:2,0;Music:1,1;Weather:2,2;Apps:-1,1"))
        assertEquals("Feed:0,-1;Search:0,1;Todo:-1,0;Feedback:1,0;Review:-1,-1;Notes:2,0;Apps:-1,1", before.roomLayout)
        // A broken map in the file can't put Home anywhere odd.
        val broken = BackupFormat.decode(text.replace(layout, "Home:2,2;Feed:0,0"))
        assertEquals(dev.landen.env.plane.Cell(0, 0), dev.landen.env.plane.RoomLayout.decode(broken.roomLayout).cell(dev.landen.env.plane.Room.Home))
    }

    @Test
    fun appGridRoundTripsAndOlderFilesHaveNone() {
        val grid = dev.landen.env.rooms.AppGrid().add(dev.landen.env.rooms.GridThing.App("com.a/.Main#0")).add(dev.landen.env.rooms.GridThing.Widget(12), 2, 2).encode()
        val text = BackupFormat.encode(Backup(listOf(free), emptyList(), emptyList(), appGrid = grid), 5L)
        assertEquals(grid, BackupFormat.decode(text).appGrid)
        val v4 = org.json.JSONObject(text).put("version", 4).apply { remove("appGrid") }.toString()
        assertNull(BackupFormat.decode(v4).appGrid)
    }
}
