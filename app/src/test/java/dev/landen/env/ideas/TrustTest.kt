package dev.landen.env.ideas

import dev.landen.env.notifications.model.Section
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TrustTest {
    @Test
    fun trustNeedsThreeYesesAndFewNos() {
        assertFalse(TrustRule.isTrusted(2, 0))
        assertTrue(TrustRule.isTrusted(3, 0))
        assertFalse(TrustRule.isTrusted(3, 1))
        assertTrue(TrustRule.isTrusted(8, 2))
        assertFalse(TrustRule.isTrusted(8, 3))
    }

    @Test
    fun onlyRealAnswersCount() {
        assertEquals(true, TrustRule.count(IdeaStatus.ADDED))
        assertEquals(false, TrustRule.count(IdeaStatus.NOT_GOING))
        assertNull(TrustRule.count(IdeaStatus.ALREADY))
        assertNull(TrustRule.count(IdeaStatus.SKIPPED))
    }

    private val now = 1_766_000_000_000L
    private val input = IdeaInput(
        packageName = "com.microsoft.office.outlook", appLabel = "Outlook", section = Section.Clubs,
        sender = "Lunabotics", title = "Workday", text = "Workday Saturday 10am in the lab, see you there",
        postTime = now, isConversation = false,
    )
    private val soon = Resolved(now + 2 * 24 * 3_600_000L, null, true)

    private fun decide(kind: IdeaKind, autoAdd: Boolean = true, trusted: Boolean = true) = Decide.decide(
        input, Extraction(kind, "Workday", "Lunabotics", "Saturday 10am", going = Going.Yes, confidence = 0.95),
        CalendarRules.PERSONAL, soon, Dedupe.Result.New, CalendarRules.DEFAULT, 0.95, autoAdd, trusted, now,
    )!!

    @Test
    fun tasksNeverAddThemselves() {
        val d = decide(IdeaKind.Task)
        assertEquals(IdeaStatus.REVIEW, d.status)
        assertFalse(d.autoAdded)
    }

    @Test
    fun aSureTrustedEventAddsItselfOnlyWhenTheSwitchIsOn() {
        assertTrue(decide(IdeaKind.Event).autoAdded)
        assertEquals("Watch-only for now", decide(IdeaKind.Event, autoAdd = false).reason)
        assertEquals(IdeaStatus.REVIEW, decide(IdeaKind.Event, trusted = false).status)
    }
}
