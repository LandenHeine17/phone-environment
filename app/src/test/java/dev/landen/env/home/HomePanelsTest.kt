package dev.landen.env.home

import android.app.Application
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertHasNoClickAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import dev.landen.env.cards.MusicController
import dev.landen.env.cards.MusicController.Details
import dev.landen.env.cards.MusicController.NowPlaying
import dev.landen.env.cards.MusicController.Song
import dev.landen.env.cards.Weather
import dev.landen.env.core.theme.EnvTheme
import dev.landen.env.rooms.PlansSide
import dev.landen.env.rooms.SideSwitch
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

/** Music and weather opened up on Home, at the size they have on an S24. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, qualifiers = "w360dp-h780dp-xxhdpi")
class HomePanelsTest {
    @get:Rule val rule = createComposeRule()
    private val did = ArrayList<String>()
    private val moves = MusicMoves(
        playPause = { did += "playPause" }, next = { did += "next" }, previous = { did += "previous" },
        jump = { did += "jump ${it.id}" }, openApp = { did += "open" },
    )
    private fun song(details: Details) = NowPlaying("Paper Lanterns", "The Outlets", null, true, "com.player", details)
    private fun show(content: @androidx.compose.runtime.Composable () -> Unit) = rule.setContent { EnvTheme { Box(Modifier.size(320.dp, 430.dp)) { content() } } }

    @Test
    fun whatsNextShowsWhenThePlayerSharesIt() {
        show { MusicPanel(song(Details("Player", 200_000, canSeek = true, canJump = true, upNext = listOf(Song(7, "Slow Morning", "Mara")))), moves) { did += "collapse" } }
        rule.onNodeWithText("UP NEXT").assertExists()
        rule.onNodeWithText("Slow Morning", useUnmergedTree = false).performClick()
        rule.onNodeWithContentDescription("Pause").performClick()
        rule.onNodeWithContentDescription("Previous").performClick()
        rule.onNodeWithText("Open app").performClick()
        rule.onNodeWithContentDescription("Collapse").performClick()
        assertEquals(listOf("jump 7", "playPause", "previous", "open", "collapse"), did)
        rule.onNodeWithText("3:20").assertExists()
    }

    @Test
    fun withoutAQueueThatPartIsLeftOut() {
        show { MusicPanel(song(Details("Player")), moves) {} }
        rule.onNodeWithText("UP NEXT").assertDoesNotExist()
        rule.onNodeWithText("Paper Lanterns").assertExists()
    }

    @Test
    fun aQueueThatCantBeJumpedInIsJustAList() {
        show { MusicPanel(song(Details("Player", upNext = listOf(Song(7, "Slow Morning", null)))), moves) {} }
        rule.onNodeWithText("Slow Morning").assertHasNoClickAction()
    }

    @Test
    fun theStripOpensUp() {
        show { MusicStrip(song(Details()), onExpand = { did += "expand" }, onPlayPause = {}, onNext = {}) }
        rule.onNodeWithContentDescription("Expand").assertHasClickAction().performClick()
        assertEquals(listOf("expand"), did)
    }

    @Test
    fun weatherOpensFromTheClock() {
        val at = LocalDateTime.of(2026, 12, 23, 10, 5).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        val w = Weather(
            28.0, 33.0, 19.0, 71, true, false, "Lincoln", at,
            hours = (0..8).map { Weather.Hour(at - 300_000 + it * 3_600_000L, 28.0 + it, 71) },
            days = (0..5).map { Weather.Day(LocalDate.of(2026, 12, 23).plusDays(it.toLong()), 40.0 + it, 20.0, 0) },
        )
        show {
            androidx.compose.foundation.layout.Column {
                TinyWeather(w) { did += "open" }
                WeatherPanel(w, failed = false, busy = false, onRefresh = { did += "refresh" }, onSetUp = {}, onCollapse = { did += "collapse" }, now = at)
            }
        }
        rule.onNodeWithText("Now").assertExists()
        rule.onNodeWithText("Thursday").assertExists()
        rule.onNodeWithText("45° / 20°").assertExists()
        rule.onNodeWithText("Wednesday").assertDoesNotExist()
        rule.onNodeWithContentDescription("Refresh").performClick()
        rule.onNodeWithContentDescription("Collapse").performClick()
        assertEquals(listOf("refresh", "collapse"), did)
    }

    @Test
    fun plansSwitchesSides() {
        show { SideSwitch(PlansSide.Todo) { did += it.name } }
        rule.onNodeWithText("Calendar").performClick()
        rule.onNodeWithText("To-do").performClick()
        assertEquals("the side you're on stays", listOf("Calendar"), did)
    }
}
