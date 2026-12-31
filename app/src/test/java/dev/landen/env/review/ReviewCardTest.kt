package dev.landen.env.review

import android.app.Application
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import dev.landen.env.core.theme.EnvTheme
import dev.landen.env.data.CalendarIdeaEntity
import dev.landen.env.ideas.CardFacts
import dev.landen.env.ideas.IdeaKind
import dev.landen.env.ideas.Sort
import dev.landen.env.ideas.Taste
import dev.landen.env.ideas.Where
import dev.landen.env.ideas.Wish
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** A Review card and the view you get by holding it, on screen. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, qualifiers = "w411dp-h891dp")
class ReviewCardTest {
    @get:Rule val rule = createComposeRule()
    private val did = ArrayList<String>()
    private val saved = ArrayList<Taste>()

    private val idea = CalendarIdeaEntity(
        id = 1, createdAt = 1, kind = "event", title = "Practice", calendar = "Clubs & Activities", startAt = 1L, endAt = null, hasTime = true, datePhrase = null, location = null, bring = null,
        going = "unknown", repeats = false, score = 1.0, status = "review", reason = null, sourceKey = "k", sourcePackage = "com.groupme.android", sourceLabel = "GroupMe", chatName = "Lunabotics",
        sender = "Sam", feedItemId = 1, dedupeKey = "d", eventId = null, byModel = false, fromShare = false, suspicious = false, autoAdded = false, decidedAt = null, sort = Sort.Notice.name, topic = "practice",
    )
    private val facts = CardFacts(
        place = "k", placeName = "Lunabotics", sender = "Sam", app = "com.groupme.android", appLabel = "GroupMe", sort = Sort.Notice, topic = "practice", kind = IdeaKind.Event,
        title = "Practice", text = "Practice at 6 tomorrow", isGroup = true, hasDay = true, hasTime = true,
    )

    private fun card(i: CalendarIdeaEntity = idea) = rule.setContent {
        EnvTheme {
            ReviewCard(
                i, "Tomorrow at 6 PM",
                CardActions(onTodo = { did += "todo" }, onCalendar = { did += "calendar" }, onNo = { did += "no" }, onUpdate = { did += "update" }, onHold = { did += "hold" }),
            ) { CardChat("Lunabotics", "GroupMe", listOf(CardChat.Line("Ana", "are we on for tomorrow", false), CardChat.Line("Sam", "Practice at 6 tomorrow", true))) }
        }
    }

    @Test fun everyCardTakesOneAnswer() {
        card()
        rule.waitForIdle()
        rule.onNodeWithText("Tomorrow at 6 PM").assertIsDisplayed()
        rule.onNodeWithText("Sam in Lunabotics · GroupMe").assertIsDisplayed()
        rule.onNodeWithText("“Practice at 6 tomorrow”").assertIsDisplayed()
        rule.onNodeWithText("To-do").performClick()
        rule.onNodeWithText("Calendar").performClick()
        rule.onNodeWithText("No").performClick()
        assertEquals(listOf("todo", "calendar", "no"), did)
    }

    @Test fun aTapShowsTheChatAndAHoldExplains() {
        card()
        rule.waitForIdle()
        rule.onNodeWithText("Practice").performClick()
        rule.waitForIdle()
        rule.onNodeWithText("Ana: are we on for tomorrow").assertIsDisplayed()
        rule.onNodeWithText("Calendar: Clubs & Activities").assertIsDisplayed()
        rule.onNodeWithText("Tomorrow at 6 PM").performTouchInput { longClick() }
        assertEquals(listOf("hold"), did)
    }

    @Test fun aNewPlaceOnlyAsksToUpdate() {
        card(idea.copy(reason = "New place: Avery 20"))
        rule.waitForIdle()
        rule.onNodeWithText("To-do").assertDoesNotExist()
        rule.onNodeWithText("Update it").performClick()
        assertEquals(listOf("update"), did)
    }

    private fun explain(ai: Boolean = false) = rule.setContent { EnvTheme { ExplainMenu(facts, ai, onSave = { saved += it }) } }
    private fun type(t: String) { rule.onNode(hasSetTextAction()).performTextInput(t); rule.waitForIdle() }

    @Test fun yourWordsAreReadBackBeforeYouSave() {
        explain()
        type("dont recommend stuff like this")
        rule.onNodeWithText("Never suggest practice announcements from Lunabotics.").assertIsDisplayed()
        rule.onNodeWithText("Everywhere").performClick()
        rule.waitForIdle()
        rule.onNodeWithText("Never suggest practice announcements from anywhere.").assertIsDisplayed()
        rule.onNodeWithText("Save").performScrollTo().performClick()
        assertEquals(Wish.Never, saved.single().wish)
        assertEquals(Where.Everywhere, saved.single().where)
        assertEquals("dont recommend stuff like this", saved.single().said)
    }

    @Test fun anExampleFillsItIn() {
        explain()
        rule.onNodeWithText("Only if they ask me").performClick()
        rule.waitForIdle()
        rule.onNodeWithText("when they ask you directly", substring = true).assertIsDisplayed()
        rule.onNodeWithText("Save").performScrollTo().assertIsEnabled()
    }

    @Test fun whatItCantReadIsSaidSo() {
        explain()
        type("the vibe of these is off somehow")
        rule.onNodeWithText("I didn't get that one", substring = true).assertIsDisplayed()
        rule.onNodeWithText("Save").performScrollTo().assertIsNotEnabled()
        assertTrue(saved.isEmpty())
    }

    @Test fun withTheAiItsKeptForTheAi() {
        explain(ai = true)
        type("the vibe of these is off somehow")
        rule.onNodeWithText("The phone's AI reads your words with every new suggestion.").assertIsDisplayed()
        rule.onNodeWithText("Save").performScrollTo().performClick()
        assertEquals(Wish.Note, saved.single().wish)
    }
}
