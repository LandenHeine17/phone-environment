package dev.landen.env.rooms

import android.app.Application
import android.content.Context
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.PackageInfo
import android.content.pm.ResolveInfo
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.test.core.app.ApplicationProvider
import dev.landen.env.core.theme.EnvTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** The notes page: that nothing you wrote gets lost, and what Google Keep is handed. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, qualifiers = "w360dp-h780dp-xxhdpi")
class NotesTest {
    @get:Rule val rule = createComposeRule()
    private val app = ApplicationProvider.getApplicationContext<Application>()
    private var clock = 1_800_000_000_000L
    private fun store() = NotesStore(app) { clock++ }
    private fun NotesStore.texts() = notes.value.onPage().map { it.text }

    /** A phone with Keep on it; without this, starting it fails like it does on a real one. */
    private fun installKeep() {
        val pm = shadowOf(app.packageManager)
        pm.installPackage(PackageInfo().apply { packageName = Keep.PACKAGE; applicationInfo = android.content.pm.ApplicationInfo().apply { packageName = Keep.PACKAGE } })
        pm.addResolveInfoForIntent(Keep.shareIntent("x"), ResolveInfo().apply { activityInfo = ActivityInfo().apply { packageName = Keep.PACKAGE; name = "Share" } })
    }

    // --- Kept safe ---

    @Test
    fun notesAreThereAfterARestart() {
        val s = store()
        assertNull("nothing in it", s.add("  \n "))
        val a = s.add("  gate code 4417 ")!!
        val b = s.add("robot parts")!!
        s.pin(a.id, true)
        s.edit(b.id, "robot parts\nbearings")
        assertEquals(listOf("gate code 4417", "robot parts\nbearings"), store().texts())
        assertEquals("pinned stays on top", true, store().get(a.id)!!.pinned)
        assertEquals(s.notes.value.toSet(), store().notes.value.toSet())
    }

    @Test
    fun theOldPageIsYourFirstNote() {
        val prefs = app.getSharedPreferences("env_notes", Context.MODE_PRIVATE)
        prefs.edit().putString("notes", "milk\neggs\n").commit()
        assertEquals(listOf("milk\neggs"), store().texts())
        val s = store()
        assertEquals("once", listOf("milk\neggs"), s.texts())
        s.delete(s.notes.value.single().id)
        assertEquals("and it doesn't come back", emptyList<String>(), store().texts())
        assertFalse(prefs.contains("notes"))
    }

    @Test
    fun oneBrokenNoteDoesNotTakeTheOthers() {
        val s = store()
        s.add("still here")
        app.getSharedPreferences("env_notes", Context.MODE_PRIVATE).edit().putString("note_55", "{oops").putInt("note_56", 3).commit()
        assertEquals(listOf("still here"), store().texts())
    }

    @Test
    fun deletedNotesWaitAMonth() {
        val s = store()
        val n = s.add("old plan")!!
        s.delete(n.id)
        assertEquals(emptyList<String>(), s.texts())
        clock += 29L * 86_400_000
        assertEquals(listOf("old plan"), store().notes.value.inTrash().map { it.text })
        store().restore(n.id)
        assertEquals(listOf("old plan"), store().texts())
        store().delete(n.id)
        clock += 31L * 86_400_000
        assertEquals(emptyList<Note>(), store().notes.value)
    }

    @Test
    fun aBackupAddsAndNeverPutsBackSomethingOlder() {
        val s = store()
        val a = s.add("first")!!
        val b = s.add("second")!!
        val c = s.add("third")!!
        val backup = s.notes.value
        s.edit(a.id, "first, changed since")
        s.delete(b.id)
        s.forget(c.id)
        s.merge(backup)
        assertEquals(setOf("first, changed since", "second", "third"), s.texts().toSet())
        s.merge(backup + Note(7, "third", 7))
        assertEquals("nothing twice", 3, s.texts().size)
        s.merge(listOf(Note(a.id, "newer in the backup", 1, edited = clock + 1000)))
        assertEquals("newer in the backup", s.get(a.id)!!.text)
        // The one page in an older backup.
        s.mergePage("milk\neggs")
        s.mergePage("milk\neggs")
        assertEquals(1, s.texts().count { it == "milk\neggs" })
    }

    @Test
    fun searchFindsEveryWord() {
        val list = listOf(Note(1, "Gate code 4417", 1), Note(2, "Robot parts\nbearings, gate valve", 2))
        assertEquals(listOf(1L, 2L), list.matching(" gate ").map { it.id })
        assertEquals(listOf(2L), list.matching("GATE bear").map { it.id })
        assertEquals(2, list.matching("  ").size)
    }

    // --- Lists ---

    private fun e(marked: String) = NoteText.Edit(marked.replace("|", ""), marked.indexOf('|'))
    private fun NoteText.Edit.marked() = text.replaceRange(start, start, "|")

    @Test
    fun listsTickAndCarryOn() {
        assertEquals("☐ milk|", NoteText.toggleList(e("milk|")).marked())
        assertEquals("milk|", NoteText.toggleList(e("☐ milk|")).marked())
        assertEquals("☐ |", NoteText.toggleList(e("|")).marked())
        assertEquals("Shop\n☐ milk\n☐ eggs", NoteText.toggleList(NoteText.Edit("Shop\nmilk\neggs", 6, 12)).text)
        // Enter goes on with the list, and on an empty line ends it.
        assertEquals("☐ milk\n☐ |", NoteText.typed(e("☐ milk|"), e("☐ milk\n|")).marked())
        assertEquals("☐ mi\n☐ |lk", NoteText.typed(e("☐ mi|lk"), e("☐ mi\n|lk")).marked())
        assertEquals("☐ milk\n|", NoteText.typed(e("☐ milk\n☐ |"), e("☐ milk\n☐ \n|")).marked())
        assertEquals("plain\n|", NoteText.typed(e("plain|"), e("plain\n|")).marked())
        // Backspace right after a box takes the box.
        assertEquals("|milk", NoteText.typed(e("☐ |milk"), e("☐|milk")).marked())
        // A tap on a box ticks it, and again unticks it. A tap on the words doesn't.
        assertEquals("☑ milk|\n☐ eggs", NoteText.typed(e("☐ milk\n☐ eggs|"), e("|☐ milk\n☐ eggs")).marked())
        assertEquals("☐ milk\n☑ eggs|", NoteText.typed(e("☐ mi|lk\n☐ eggs"), e("☐ milk\n☐| eggs")).marked())
        assertEquals("☐ milk|\n☐ eggs", NoteText.typed(e("☐ milk\n☐ eggs|"), e("☐ milk|\n☐ eggs")).marked())
        // Walking past with the arrow keys isn't a tap.
        assertEquals("☐| milk", NoteText.typed(e("☐ |milk"), e("☐| milk")).marked())
        // Typing words is just typing.
        assertEquals("☐ milky|", NoteText.typed(e("☐ milk|"), e("☐ milky|")).marked())
        assertEquals("|", NoteText.typed(e("a|"), e("|")).marked())
    }

    @Test
    fun fastTypingKeepsTheBox() {
        fun next(raw: String, shown: String, then: String) = NoteText.catchUp(e(raw), e(shown), e(then)).marked()
        // The keyboard sends "g" before it knows the new line got a box.
        assertEquals("☐ tape\n☐ g|", next("☐ tape\n|", "☐ tape\n☐ |", "☐ tape\ng|"))
        assertEquals("☐ tape\n☐ glue|", next("☐ tape\ng|", "☐ tape\n☐ g|", "☐ tape\nglue|"))
        assertEquals("in the middle", "☐ ta\n☐ x|pe\n☐ b", next("☐ ta\n|pe\n☐ b", "☐ ta\n☐ |pe\n☐ b", "☐ ta\nx|pe\n☐ b"))
        assertEquals("the list had ended", "☐ tape\ng|", next("☐ tape\n☐ \n|", "☐ tape\n|", "☐ tape\n☐ \ng|"))
        assertEquals("nothing to catch up on", "ab|", next("a|", "a|", "ab|"))
        // A whole list, with the keyboard always one step behind.
        var raw = e("☐ a|")
        var shown = raw
        for (c in "\nbc\nd") {
            val sent = NoteText.Edit(raw.text.replaceRange(raw.start, raw.start, c.toString()), raw.start + 1)
            shown = NoteText.typed(shown, NoteText.catchUp(raw, shown, sent))
            raw = sent
        }
        assertEquals("☐ a\n☐ bc\n☐ d|", shown.marked())
    }

    @Test
    fun aNoteTurnsIntoToDos() {
        assertEquals(listOf("eggs"), NoteText.todos("Shop\n☑ milk\n☐ eggs\n☐ "))
        assertEquals(emptyList<String>(), NoteText.todos("☑ milk"))
        assertEquals(listOf("Call the shop"), NoteText.todos("\nCall the shop\nabout the belt"))
        assertEquals("milk", NoteText.title("☐ milk\n☐ eggs"))
        assertEquals("Shop" to "☐ milk", headAndBody("Shop\n\n☐ milk"))
        assertEquals(null to "just this", headAndBody("just this\n"))
        assertEquals(null to "☐ milk\n☐ eggs", headAndBody("☐ milk\n☐ eggs"))
    }

    // --- Google Keep ---

    @Test
    fun aLongNoteGoesInPieces() {
        assertEquals(listOf("milk"), Keep.parts(" milk "))
        val lines = (1..40).joinToString("\n") { "line number $it" }
        val parts = Keep.parts(lines, max = 100)
        assertTrue(parts.all { it.length <= 100 && it.startsWith("line number") })
        assertEquals("not a word lost", lines, parts.joinToString("\n"))
        assertEquals(250, Keep.parts("x".repeat(250), max = 100).sumOf { it.length })
    }

    private fun show(s: NotesStore, todos: MutableList<String> = ArrayList()) = rule.setContent { EnvTheme { NotesPage(s, Keep(app)) { todos += it } } }

    @Test
    fun aMovedNoteStaysUntilYouSayItArrived() {
        installKeep()
        shadowOf(app).checkActivities(true)
        val s = store()
        val n = s.add("gate code 4417")!!
        show(s)
        rule.onNodeWithText("gate code 4417").performTouchInput { longClick() }
        rule.onNodeWithText("Move to Keep").performClick()
        rule.waitForIdle()
        val sent = shadowOf(app).nextStartedActivity
        assertEquals(Intent.ACTION_SEND, sent.action)
        assertEquals("text/plain", sent.type)
        assertEquals("com.google.android.keep", sent.`package`)
        assertEquals("gate code 4417", sent.getStringExtra(Intent.EXTRA_TEXT))
        assertTrue("never an earlier note", sent.flags and Intent.FLAG_ACTIVITY_MULTIPLE_TASK != 0)
        assertEquals("still here", listOf("gate code 4417"), store().texts())
        rule.onNodeWithText("Yes, remove it here").performClick()
        rule.waitForIdle()
        assertEquals(emptyList<String>(), s.texts())
        rule.onNodeWithText("Undo").performClick()
        rule.waitForIdle()
        assertEquals(listOf("gate code 4417"), s.texts())
        assertFalse(s.get(n.id)!!.moving)
    }

    @Test
    fun addingToKeepLeavesTheNoteAlone() {
        installKeep()
        shadowOf(app).checkActivities(true)
        val s = store()
        s.add("milk")
        show(s)
        rule.onNodeWithText("milk").performClick()
        rule.onNodeWithText("Keep").performClick()
        rule.onNodeWithText("Add to Keep").performClick()
        rule.waitForIdle()
        assertEquals("milk", shadowOf(app).nextStartedActivity.getStringExtra(Intent.EXTRA_TEXT))
        assertFalse(s.notes.value.single().moving)
    }

    @Test
    fun withoutKeepItOffersToGetIt() {
        shadowOf(app).checkActivities(true)
        val s = store()
        s.add("milk")
        show(s)
        rule.onNodeWithText("milk").performClick()
        rule.onNodeWithText("Keep").performClick()
        rule.onNodeWithText("Get Google Keep").assertExists()
        rule.onNodeWithText("Move to Keep").assertDoesNotExist()
    }

    // --- The page ---

    @Test
    fun writeOneOpenItAndDeleteIt() {
        val s = store()
        val todos = ArrayList<String>()
        show(s, todos)
        rule.onNodeWithText("Nothing written down yet").assertExists()
        rule.onNode(hasSetTextAction()).performTextInput("belt size")
        rule.onNodeWithContentDescription("Add").performClick()
        rule.waitForIdle()
        assertEquals(listOf("belt size"), s.texts())
        rule.onNodeWithText("belt size").performClick()
        rule.waitForIdle()
        rule.onNodeWithTag("note").assertTextContains("belt size")
        rule.onNodeWithTag("note").performTextInput(" 6 mm")
        rule.waitForIdle()
        assertEquals("saved as you type", listOf("belt size 6 mm"), store().texts())
        rule.onNodeWithContentDescription("More").performClick()
        rule.onNodeWithText("Add to To-do").performClick()
        rule.waitForIdle()
        assertEquals(listOf("belt size 6 mm"), todos)
        rule.onNodeWithContentDescription("More").performClick()
        rule.onNodeWithText("Delete").performClick()
        rule.waitForIdle()
        assertEquals(emptyList<String>(), s.texts())
        rule.onNodeWithText("Undo").performClick()
        rule.waitForIdle()
        rule.onNodeWithText("belt size 6 mm").assertExists()
    }

    @Test
    fun aNewNoteWithNothingInItLeavesNothingBehind() {
        val s = store()
        show(s)
        rule.onNodeWithContentDescription("New note").performClick()
        rule.waitForIdle()
        rule.onNodeWithTag("note").performTextInput("a")
        rule.waitForIdle()
        assertNotNull(s.notes.value.singleOrNull())
        s.edit(s.notes.value.single().id, "")
        rule.onNodeWithContentDescription("Back to your notes").performClick()
        rule.waitForIdle()
        assertEquals(emptyList<Note>(), s.notes.value)
    }

    @Test
    fun searchAndRecentlyDeleted() {
        val s = store()
        s.add("gate code")
        val gone = s.add("old plan")!!
        s.delete(gone.id)
        show(s)
        rule.onNodeWithContentDescription("Search notes").performClick()
        rule.waitForIdle()
        rule.onNode(hasSetTextAction() and hasText("Search notes")).performTextInput("belt")
        rule.waitForIdle()
        rule.onNodeWithText("gate code").assertDoesNotExist()
        rule.onNodeWithContentDescription("Close search").performClick()
        rule.onNodeWithContentDescription("More").performClick()
        rule.onNodeWithText("Recently deleted").performClick()
        rule.waitForIdle()
        rule.onNodeWithText("Put it back").performClick()
        rule.waitForIdle()
        rule.onNodeWithText("Done").performClick()
        rule.waitForIdle()
        assertEquals(setOf("gate code", "old plan"), s.texts().toSet())
        rule.onNodeWithText("old plan").assertExists()
    }
}
