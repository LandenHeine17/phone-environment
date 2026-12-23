package dev.landen.env.settings

import dev.landen.env.core.ui.PermissionRule
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Back in Settings, the setup list, and when a "Don't allow" is just a no. */
class SettingsTrailTest {
    @Test
    fun backGoesToThePageYouCameFrom() {
        val trail = SettingsTrail.of(SettingsPage.Main).open(SettingsPage.Home).open(SettingsPage.Modes).open(SettingsPage.ModeEdit)
        assertEquals(SettingsPage.Modes, trail.back().current)
        assertEquals(SettingsPage.Home, trail.back().back().current)
        assertEquals(SettingsPage.Main, trail.back().back().back().current)
    }

    @Test
    fun openedOnOnePageBackLeavesInsteadOfGoingSomewhereYouWerent() {
        val trail = SettingsTrail.of(SettingsPage.Weather)
        assertFalse(trail.canGoBack)
        // From there further in, Back returns to that page.
        assertEquals(SettingsPage.Weather, trail.open(SettingsPage.Setup).back().current)
    }

    @Test
    fun aPageYouAlreadyPassedIsNotStackedTwice() {
        val trail = SettingsTrail.of(SettingsPage.Main).open(SettingsPage.Setup).open(SettingsPage.Weather).open(SettingsPage.Setup)
        assertEquals(listOf(SettingsPage.Main, SettingsPage.Setup), trail.pages)
    }

    @Test
    fun itSurvivesBeingClosedByAndroid() {
        val trail = SettingsTrail.of(SettingsPage.Main).open(SettingsPage.Voice).open(SettingsPage.ShakeCommands)
        assertEquals(trail, SettingsTrail.decode(trail.encode()))
        assertEquals(SettingsPage.Main, SettingsTrail.decode(null).current)
        assertEquals("a page from another version", SettingsPage.Main, SettingsTrail.decode("Gone").current)
    }

    private val all = SetupFacts(
        homeApp = true, notifications = true, battery = true, calendar = true, weather = true,
        microphone = true, usesVoice = true, laptopCommand = true, usesPhoneLook = true,
    )

    @Test
    fun setupOnlyAsksForWhatYouUse() {
        assertTrue(all.missing.isEmpty())
        val plain = all.copy(microphone = false, usesVoice = false, laptopCommand = false, usesPhoneLook = false)
        assertTrue("no voice and no gray mode, so neither is asked for", plain.missing.isEmpty())
        assertEquals(5, plain.steps.size)
        assertEquals(listOf(SetupStep.LaptopCommand), all.copy(laptopCommand = false).missing)
    }

    @Test
    fun theFirstDontAllowIsJustANo() {
        // First time asked, said no: Android would now offer to explain.
        assertFalse(PermissionRule.androidSaidNoItself(couldExplainBefore = false, couldExplainNow = true, askedBefore = false))
        // First time asked and dismissed without an answer.
        assertFalse(PermissionRule.androidSaidNoItself(couldExplainBefore = false, couldExplainNow = false, askedBefore = false))
        // Second time, said no on a box that was really shown.
        assertFalse(PermissionRule.androidSaidNoItself(couldExplainBefore = true, couldExplainNow = false, askedBefore = true))
        // Third time: Android answers by itself, so its settings page is the only way.
        assertTrue(PermissionRule.androidSaidNoItself(couldExplainBefore = false, couldExplainNow = false, askedBefore = true))
    }
}
