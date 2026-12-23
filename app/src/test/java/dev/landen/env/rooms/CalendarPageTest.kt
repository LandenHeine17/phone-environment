package dev.landen.env.rooms

import android.app.Application
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.dp
import dev.landen.env.cards.CalendarEvent
import dev.landen.env.cards.CalendarView
import dev.landen.env.core.theme.EnvTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset

/** The calendar in Plans, at the size it has on an S24. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, qualifiers = "en-rUS-w360dp-h780dp-xxhdpi")
class CalendarPageTest {
    @get:Rule val rule = createComposeRule()
    private val zone = ZoneId.systemDefault()
    private val today = LocalDate.of(2026, 12, 23)
    private fun at(day: LocalDate, hour: Int) = day.atTime(hour, 0).atZone(zone).toInstant().toEpochMilli()
    private var view by mutableStateOf(CalendarView.Week)
    private var day by mutableStateOf(today)
    private val opened = ArrayList<Long>()
    private val events = listOf(
        CalendarEvent(1, "Lab", at(today, 9), at(today, 11), false, 1, null, null, 0xFF0B8043.toInt()),
        CalendarEvent(2, "Call", at(today, 10), at(today, 11), false, 1, null, null, 0xFFF6BF26.toInt()),
        CalendarEvent(3, "Break", today.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli(), today.plusDays(1).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli(), true, 1, null, null),
        CalendarEvent(4, "Party", at(today.plusDays(8), 20), at(today.plusDays(8), 22), false, 1, null, null),
    )

    private fun show() = rule.setContent {
        EnvTheme {
            Box(Modifier.size(344.dp, 700.dp)) {
                CalendarPage(view, day, today, at(today, 10), DayOfWeek.SUNDAY, events, onView = { view = it }, onGo = { day = it }, onOpen = { opened += it.id })
            }
        }
    }

    @Test
    fun theWeekShowsEventsAtTheirTimeAndOpensThem() {
        show()
        rule.onNodeWithText("Dec 20 – 26").assertExists()
        val lab = rule.onNodeWithContentDescription("Lab, 9:00 AM – 11:00 AM").getUnclippedBoundsInRoot()
        val call = rule.onNodeWithContentDescription("Call, 10:00 AM – 11:00 AM").getUnclippedBoundsInRoot()
        assertEquals("an hour lower", 52f, (call.top - lab.top).value, 1.5f)
        assertTrue("next to it, not on it", call.left >= lab.right - 1.dp)
        rule.onNodeWithContentDescription("Lab, 9:00 AM – 11:00 AM").performClick()
        rule.onNodeWithText("Break").performClick()
        assertEquals(listOf(1L, 3L), opened)
    }

    @Test
    fun theArrowsAndTodayMoveIt() {
        show()
        rule.onNodeWithContentDescription("Next week").performClick()
        rule.onNodeWithText("Dec 27 – Jan 2").assertExists()
        rule.onNodeWithContentDescription("Party, 8:00 PM – 10:00 PM").assertExists()
        rule.onNodeWithContentDescription("Go to today").performClick()
        rule.onNodeWithText("Dec 20 – 26").assertExists()
        rule.onNodeWithContentDescription("Previous week").performClick()
        rule.onNodeWithContentDescription("Next week").performClick()
        rule.runOnIdle { assertEquals("back on this week is back on today", today, day) }
    }

    @Test
    fun aMonthOpensItsDays() {
        view = CalendarView.Month
        show()
        rule.onNodeWithText("December 2026").assertExists()
        rule.onNodeWithContentDescription("Wednesday, December 23, 3 events").assertExists()
        rule.onNodeWithContentDescription("Thursday, December 31, 1 event").performClick()
        rule.onNodeWithText("Thu, Dec 31").assertExists()
        rule.onNodeWithContentDescription("Party, 8:00 PM – 10:00 PM").performScrollTo().performClick()
        assertEquals(listOf(4L), opened)
        rule.onNodeWithText("Month").performClick()
        rule.onNodeWithContentDescription("Next month").performClick()
        rule.onNodeWithText("January 2027").assertExists()
    }

    @Test
    fun theListIsStillThere() {
        show()
        rule.onNodeWithText("List").performClick()
        rule.onNodeWithText("Next 7 days").assertExists()
        rule.onNodeWithText("Today").assertExists()
        rule.onNodeWithText("Call").assertExists()
        rule.onNodeWithText("Party").assertDoesNotExist()
    }
}
