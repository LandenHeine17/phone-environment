package dev.landen.env.feed

import android.app.Application
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import dev.landen.env.core.theme.EnvTheme
import dev.landen.env.data.FeedItemEntity
import dev.landen.env.notifications.NotificationActions
import dev.landen.env.notifications.model.LearnAction
import dev.landen.env.notifications.model.LearnChoice
import dev.landen.env.notifications.model.LearnScope
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The hold menu on screen: two taps from holding a card to having taught it. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, qualifiers = "w411dp-h891dp")
class LearnMenuTest {
    @get:Rule val rule = createComposeRule()
    private val picked = ArrayList<Pair<LearnAction, LearnChoice>>()

    private fun show(item: FeedItemEntity, teachable: Boolean = true) = rule.setContent {
        EnvTheme { LearnMenu(FeedRow(item, false, NotificationActions.Available(false, null, emptyList(), false), null, teachable), emptyList(), onLearn = { a, c -> picked += a to c }) }
    }

    private fun item(title: String, preview: String, conversation: Boolean, thread: String) = FeedItemEntity(
        id = 1, threadKey = thread, packageName = "com.snapchat.android", appLabel = "Snapchat", section = "People", sender = title, conversationId = null,
        title = title, preview = preview, isConversation = conversation, isGroup = false, unreadCount = 1, totalCount = 1, latestTime = 1, lastMessageTime = 1,
        lastKey = "k", passThrough = false, isSample = false, firstSeen = 1,
    )

    /** A card build 82 already had in the Feed when the update arrives. */
    @Test fun updatingMessages() {
        show(item("Updating messages...", "New chat from Updating messages...", true, "com.snapchat.android|t:updating messages..."))
        rule.onNodeWithText("From Updating messages...", substring = true).assertDoesNotExist()
        rule.onNodeWithText("Hide").performClick()
        rule.waitForIdle()
        rule.onNodeWithText("Every Snapchat status note").assertIsDisplayed()
        rule.onNodeWithText("Just \u201CUpdating messages...\u201D").performClick()
        val (action, choice) = picked.single()
        assertEquals(LearnAction.Hide, action)
        assertEquals(LearnScope.Kind, choice.scope)
        assertTrue(choice.notMessages)
    }

    @Test fun aChatCanStillBeCalledPersistent() {
        show(item("Alex", "sent you a chat", true, "com.snapchat.android|t:alex"))
        rule.onNodeWithText("Persistent").assertDoesNotExist()
        rule.onNodeWithText("More\u2026").performScrollTo().performClick()
        rule.waitForIdle()
        rule.onNodeWithText("It's not a message, it's persistent").performScrollTo().performClick()
        assertEquals(LearnAction.Persistent, picked.single().first)
    }

    @Test fun nothingToTeachOnACall() {
        show(item("Mom", "Missed call", false, "t"), teachable = false)
        rule.onNodeWithText("Hide").assertDoesNotExist()
        rule.onNodeWithText("Clear just this one").assertIsDisplayed()
    }
}
