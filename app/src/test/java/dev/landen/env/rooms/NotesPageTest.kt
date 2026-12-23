package dev.landen.env.rooms

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.assertTextContains
import androidx.test.core.app.ApplicationProvider
import dev.landen.env.core.theme.EnvTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The Notes room keeps the last thing you typed, however fast you leave. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class NotesPageTest {
    @get:Rule val rule = createComposeRule()
    private val notes = NotesStore(ApplicationProvider.getApplicationContext())

    @Test
    fun leavingRightAfterTypingKeepsIt() {
        var here by mutableStateOf(true)
        rule.setContent { EnvTheme { if (here) NotesPage(notes) } }
        rule.mainClock.autoAdvance = false
        rule.onNode(hasSetTextAction()).performTextInput("buy solder")
        rule.mainClock.advanceTimeByFrame()
        rule.runOnUiThread { here = false }
        rule.mainClock.advanceTimeByFrame()
        rule.mainClock.advanceTimeByFrame()
        assertEquals("buy solder", notes.text.value)
        assertEquals("buy solder", NotesStore(ApplicationProvider.getApplicationContext()).text.value)
    }

    @Test
    fun aRestoredBackupShowsUp() {
        notes.set("milk")
        rule.setContent { EnvTheme { NotesPage(notes) } }
        rule.runOnIdle { notes.merge("eggs") }
        rule.waitForIdle()
        rule.onNode(hasSetTextAction()).assertTextContains("milk\n\neggs", substring = true)
        assertEquals("milk\n\neggs", notes.text.value)
    }
}
