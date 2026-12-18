package dev.landen.env.modes

import dev.landen.env.notifications.model.Section
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ModeSummaryTest {
    private fun mode(sections: Set<Section>, cards: List<HomeCard> = emptyList(), pins: List<String>? = null, hidden: Set<String> = emptySet()) =
        Mode(1, "Test", 0xFF8AB4F8, 10, pins, hidden, sections, cards, false)

    @Test
    fun feedLines() {
        assertEquals("Feed shows everything", ModeSummary.feedLine(mode(Section.entries.toSet())))
        assertEquals("Feed holds everything for later", ModeSummary.feedLine(mode(emptySet())))
        assertTrue(ModeSummary.feedLine(mode(setOf(Section.People))).startsWith("Feed shows "))
    }

    @Test
    fun oneLine() {
        val line = ModeSummary.oneLine(mode(emptySet(), listOf(HomeCard.Todo), pins = listOf("a", "b"), hidden = setOf("c")))
        assertEquals("Feed holds everything for later · Cards: To-do · 2 pinned apps · 1 app hidden", line)
        assertTrue(ModeSummary.oneLine(mode(emptySet())).contains("No Home cards"))
    }

    @Test
    fun calendarRuleInPlainWords() {
        val r = Rule(1, 1, RuleType.Calendar, text = "CSCE, Lecture,  , Lab")
        assertEquals("during an event named with CSCE, Lecture, Lab", ModeEngine.describe(r))
        assertEquals("during any timed calendar event", ModeEngine.describe(r.copy(text = "")))
        assertEquals("Calendar keywords", RuleType.Calendar.title)
    }
}
