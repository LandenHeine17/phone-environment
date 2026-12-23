package dev.landen.env.rooms

import android.app.Application
import android.content.Context
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.PackageInfo
import android.content.pm.ResolveInfo
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import dev.landen.env.core.theme.EnvTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** Notes on their way to Google Keep: what Keep is handed, and that nothing you wrote gets lost. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class NotesTest {
    @get:Rule val rule = createComposeRule()
    private val app = ApplicationProvider.getApplicationContext<Application>()
    private val notes = NotesStore(app)
    private val keep = Keep(app, notes)

    /** A phone with Keep on it; without this, starting it fails like it does on a real one. */
    private fun installKeep() {
        val pm = shadowOf(app.packageManager)
        pm.installPackage(PackageInfo().apply { packageName = Keep.PACKAGE; applicationInfo = android.content.pm.ApplicationInfo().apply { packageName = Keep.PACKAGE } })
        pm.addResolveInfoForIntent(Keep.shareIntent("x"), ResolveInfo().apply { activityInfo = ActivityInfo().apply { packageName = Keep.PACKAGE; name = "Share" } })
    }

    @Test
    fun keepGetsTheWordsInANewNote() {
        installKeep()
        shadowOf(app).checkActivities(true)
        assertTrue(keep.installed())
        assertTrue(keep.add("  gate code 4417 "))
        val sent = shadowOf(app).nextStartedActivity
        assertEquals(Intent.ACTION_SEND, sent.action)
        assertEquals("text/plain", sent.type)
        assertEquals("com.google.android.keep", sent.`package`)
        assertEquals("gate code 4417", sent.getStringExtra(Intent.EXTRA_TEXT))
        assertTrue("never an earlier note", sent.flags and Intent.FLAG_ACTIVITY_MULTIPLE_TASK != 0)
        assertEquals(listOf("gate code 4417" to true), notes.out.value.map { it.text to it.handed })
        assertFalse("nothing in it", keep.add("   "))
    }

    @Test
    fun withoutKeepTheNoteWaits() {
        shadowOf(app).checkActivities(true)
        assertFalse(keep.installed())
        assertFalse(keep.add("gate code 4417"))
        assertEquals(listOf("gate code 4417" to false), NotesStore(app).out.value.map { it.text to it.handed })
        assertEquals("in the backup too", "gate code 4417", notes.forBackup())
        installKeep()
        assertTrue(keep.send(notes.out.value.single()))
        assertEquals("", notes.forBackup())
    }

    @Test
    fun onlyNotesThatWentToKeepAreForgotten() {
        repeat(30) { i -> notes.add("waiting $i") }
        repeat(30) { i -> notes.handed(notes.add("sent $i")!!.id) }
        val back = NotesStore(app).out.value
        assertEquals(30, back.count { !it.handed })
        assertEquals((29 downTo 20).map { "sent $it" }, back.filter { it.handed }.map { it.text })
        assertEquals("each has its own id", back.size, back.map { it.id }.toSet().size)
    }

    @Test
    fun theOldPageSurvivesAndABackupAddsToIt() {
        app.getSharedPreferences("env_notes", Context.MODE_PRIVATE).edit().putString("notes", "milk\neggs").commit()
        val s = NotesStore(app)
        assertEquals("milk\neggs", s.text.value)
        s.add("solder")
        val saved = s.forBackup()
        assertEquals("milk\neggs\n\nsolder", saved)
        s.merge(saved)
        assertEquals("the page isn't doubled", "milk\neggs\n\nsolder", s.text.value)
        s.merge("bread")
        assertEquals("milk\neggs\n\nsolder\n\nbread", s.text.value)
        assertNull(s.add(""))
    }

    @Test
    fun aLongPageGoesInPieces() {
        assertEquals(listOf("milk"), Keep.parts(" milk "))
        val lines = (1..40).joinToString("\n") { "line number $it" }
        val parts = Keep.parts(lines, max = 100)
        assertTrue(parts.all { it.length <= 100 && it.startsWith("line number") })
        assertEquals("not a word lost", lines, parts.joinToString("\n"))
        assertEquals(250, Keep.parts("x".repeat(250), max = 100).sumOf { it.length })
    }

    @Test
    fun theOldPageCanBeSentAndIsOnlyDeletedWhenYouSaySo() {
        val sent = ArrayList<String>()
        var deleted = false
        rule.setContent { EnvTheme { androidx.compose.foundation.layout.Column { OldPage("milk", hasKeep = true, onSend = { sent += it }, onDelete = { deleted = true }) } } }
        rule.onNodeWithText("Send to Keep").performClick()
        rule.waitForIdle()
        assertEquals(listOf("milk"), sent)
        rule.onNodeWithText("milk").assertExists()
        rule.onNodeWithText("Delete").performClick()
        rule.waitForIdle()
        assertFalse(deleted)
        rule.onNodeWithText("Cancel").performClick()
        rule.waitForIdle()
        assertFalse(deleted)
    }

    @Test
    fun waitingNotesShowWithTheirButtons() {
        val sent = ArrayList<Long>()
        val removed = ArrayList<Long>()
        rule.setContent {
            EnvTheme { androidx.compose.foundation.layout.Column { NotesWaiting(listOf(NoteOut(2, "gate code", false), NoteOut(1, "old one", true)), hasKeep = true, onSend = { sent += it.id }, onRemove = { removed += it.id }) } }
        }
        rule.onNodeWithText("Send to Keep").performClick()
        rule.onNodeWithText("old one").assertDoesNotExist()
        rule.onNodeWithContentDescription("Remove").performClick()
        rule.onNodeWithText("Opened in Keep lately · 1").performClick()
        rule.waitForIdle()
        rule.onNodeWithText("Send again").performClick()
        rule.waitForIdle()
        assertEquals(listOf(2L, 1L), sent)
        assertEquals(listOf(2L), removed)
    }
}
