package dev.landen.env.modes

import dev.landen.env.notifications.model.Section
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneId

class ModeEngineTest {
    private val zone = ZoneId.of("America/Chicago")
    private fun now(s: String) = LocalDateTime.parse(s).atZone(zone)

    private fun mode(id: Long, name: String, priority: Int, default: Boolean = false) =
        Mode(id, name, 0xFF000000, priority, null, emptySet(), Section.entries.toSet(), HomeCard.DEFAULT_ORDER, default)

    private val free = mode(1, "Free", 0, default = true)
    private val classMode = mode(2, "Class", 40)
    private val build = mode(3, "Build", 30)
    private val wind = mode(4, "Wind-down", 20)
    private val modes = listOf(free, classMode, build, wind)

    @Test fun noMatchIsFree() {
        val p = ModeEngine.pick(modes, emptyList(), ModeContext(now("2026-12-16T10:00")))!!
        assertEquals("Free", p.mode.name)
        assertTrue(p.matchedRules.isEmpty())
    }

    @Test fun overlappingRulesPickTheHigherPriority() {
        val rules = listOf(
            Rule(10, build.id, RuleType.Time, days = emptySet(), startMinute = 9 * 60, endMinute = 12 * 60),
            Rule(11, classMode.id, RuleType.Calendar, text = "CSCE"),
        )
        val ctx = ModeContext(now("2026-12-16T10:00"), currentEvents = listOf("CSCE 156 lecture" to 5L))
        val p = ModeEngine.pick(modes, rules, ctx)!!
        assertEquals("Class", p.mode.name)
        assertEquals(setOf(10L, 11L), p.matchedRules)
    }

    @Test fun calendarEventSwitchesToClassAtItsStart() {
        val rules = listOf(Rule(11, classMode.id, RuleType.Calendar, text = "csce 156"))
        assertEquals("Free", ModeEngine.pick(modes, rules, ModeContext(now("2026-12-16T09:29")))!!.mode.name)
        assertEquals("Class", ModeEngine.pick(modes, rules, ModeContext(now("2026-12-16T09:30"), listOf("CSCE 156" to 1L)))!!.mode.name)
    }

    @Test fun calendarRuleCanBeLimitedToOneCalendar() {
        val rules = listOf(Rule(11, classMode.id, RuleType.Calendar, text = "CSCE", calendarId = 7))
        assertEquals("Free", ModeEngine.pick(modes, rules, ModeContext(now("2026-12-16T10:00"), listOf("CSCE 156" to 8L)))!!.mode.name)
        assertEquals("Class", ModeEngine.pick(modes, rules, ModeContext(now("2026-12-16T10:00"), listOf("CSCE 156" to 7L)))!!.mode.name)
    }

    @Test fun wifiAndBluetooth() {
        val rules = listOf(
            Rule(20, build.id, RuleType.Wifi, text = "Lab-5G"),
            Rule(21, wind.id, RuleType.Bluetooth, text = "Sony WH-1000XM5"),
        )
        assertEquals("Build", ModeEngine.pick(modes, rules, ModeContext(now("2026-12-16T10:00"), wifiName = "\"Lab-5G\""))!!.mode.name)
        assertEquals("Wind-down", ModeEngine.pick(modes, rules, ModeContext(now("2026-12-16T10:00"), bluetoothNames = setOf("sony wh-1000xm5")))!!.mode.name)
        assertEquals("Free", ModeEngine.pick(modes, rules, ModeContext(now("2026-12-16T10:00"), wifiName = "Home"))!!.mode.name)
    }

    @Test fun locationRadius() {
        val rules = listOf(Rule(30, build.id, RuleType.Location, text = "Lab", lat = 40.8202, lon = -96.7005, radiusMeters = 150))
        assertEquals("Build", ModeEngine.pick(modes, rules, ModeContext(now("2026-12-16T10:00"), lat = 40.8205, lon = -96.7007))!!.mode.name)
        assertEquals("Free", ModeEngine.pick(modes, rules, ModeContext(now("2026-12-16T10:00"), lat = 40.83, lon = -96.70))!!.mode.name)
    }

    @Test fun timeWindowPastMidnightUsesTheStartDay() {
        // Friday nights 22:00-07:00 only.
        val r = Rule(40, wind.id, RuleType.Time, days = setOf(5), startMinute = 22 * 60, endMinute = 7 * 60)
        assertTrue(ModeEngine.timeMatches(r, now("2026-12-18T23:00"))) // Fri 11 PM
        assertTrue(ModeEngine.timeMatches(r, now("2026-12-19T06:00"))) // Sat 6 AM, started Friday
        assertFalse(ModeEngine.timeMatches(r, now("2026-12-19T23:00"))) // Sat 11 PM
        assertFalse(ModeEngine.timeMatches(r, now("2026-12-18T21:00")))
    }

    @Test fun disabledRulesDontMatch() {
        val rules = listOf(Rule(10, build.id, RuleType.Time, enabled = false, startMinute = 0, endMinute = 0))
        assertEquals("Free", ModeEngine.pick(modes, rules, ModeContext(now("2026-12-16T10:00")))!!.mode.name)
    }

    @Test fun overrideLastsUntilTheMatchingRulesChange() {
        assertTrue(ModeOverride.stillValid(setOf(11L), setOf(11L)))
        assertFalse(ModeOverride.stillValid(setOf(11L), emptySet()))
        assertFalse(ModeOverride.stillValid(emptySet(), setOf(11L)))
    }

    @Test fun clockAndDays() {
        assertEquals("10 PM", ModeEngine.clock(22 * 60))
        assertEquals("7:30 AM", ModeEngine.clock(7 * 60 + 30))
        assertEquals("12 AM", ModeEngine.clock(0))
        assertEquals("Weekdays", ModeEngine.daysText(setOf(1, 2, 3, 4, 5)))
    }

    @Test fun cardListRoundTrips() {
        val list = listOf(HomeCard.Now, HomeCard.Music)
        assertEquals(list, HomeCard.parseList(HomeCard.encode(list)))
        assertEquals(listOf(HomeCard.Todo), HomeCard.parseList("todo, nonsense ,TODO"))
    }

    @Test fun inTheBackgroundWifiAndPlaceKeepTheirLastAnswer() {
        // Android hides the Wi-Fi name from an app you're not looking at, so "no Wi-Fi" isn't an answer.
        val rules = listOf(
            Rule(10, build.id, RuleType.Wifi, text = "Workshop"),
            Rule(11, wind.id, RuleType.Time, startMinute = 23 * 60, endMinute = 6 * 60),
        )
        val ctx = ModeContext(now("2026-12-16T23:30"))
        assertEquals("Build", ModeEngine.pick(modes, rules, ctx, carried = setOf(10L))!!.mode.name)
        assertEquals("Wind-down", ModeEngine.pick(modes, rules, ctx, carried = emptySet())!!.mode.name)
        assertEquals("on screen everything is checked again", "Wind-down", ModeEngine.pick(modes, rules, ctx)!!.mode.name)
    }

    @Test fun theNextTimeAModeStartsOrEnds() {
        val rules = listOf(
            Rule(1, wind.id, RuleType.Time, startMinute = 23 * 60, endMinute = 6 * 60),
            Rule(2, build.id, RuleType.Time, startMinute = 9 * 60, endMinute = 9 * 60), // all day, never changes
            Rule(3, classMode.id, RuleType.Calendar, text = "CSCE"),
        )
        assertEquals(now("2026-12-16T23:00"), ModeEngine.nextTimeChange(rules, now("2026-12-16T22:59")))
        assertEquals("not the same minute again", now("2026-12-17T06:00"), ModeEngine.nextTimeChange(rules, now("2026-12-16T23:00")))
        assertEquals(now("2026-12-16T06:00"), ModeEngine.nextTimeChange(rules, now("2026-12-16T01:00")))
        assertEquals(null, ModeEngine.nextTimeChange(rules.drop(1), now("2026-12-16T01:00")))
        assertEquals("no alarm for a rule that's off", null, ModeEngine.nextTimeChange(rules.map { it.copy(enabled = false) }, now("2026-12-16T01:00")))
    }
}
