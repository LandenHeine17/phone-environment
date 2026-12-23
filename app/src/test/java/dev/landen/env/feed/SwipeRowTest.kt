package dev.landen.env.feed

import android.app.Application
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.unit.dp
import dev.landen.env.core.theme.EnvTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Swiping a Feed card away, then a new message bringing the same chat back. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class SwipeRowTest {
    @get:Rule val rule = createComposeRule()

    @Test
    fun aChatYouSwipedAwayComesBackReadable() {
        var chats by mutableStateOf(listOf(1L, 2L))
        rule.setContent {
            EnvTheme {
                LazyColumn {
                    items(chats, key = { "i$it" }) { id ->
                        SwipeRow(onDismiss = { chats = chats - id }) { Text("Chat $id", Modifier.fillMaxWidth().height(80.dp)) }
                    }
                }
            }
        }
        val start = rule.onNodeWithText("Chat 1").fetchSemanticsNode().positionInRoot.x
        rule.onNodeWithText("Chat 1").performTouchInput { swipeLeft() }
        rule.waitForIdle()
        rule.onNodeWithText("Chat 1").assertDoesNotExist()

        rule.runOnIdle { chats = listOf(1L, 2L) }
        rule.waitForIdle()
        rule.onNodeWithText("Chat 1").assertIsDisplayed()
        assertEquals("back in its place", start, rule.onNodeWithText("Chat 1").fetchSemanticsNode().positionInRoot.x, 1f)
    }
}
