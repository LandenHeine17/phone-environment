package dev.landen.env.voice

import dev.landen.env.voice.SpokenTimer.Timer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneId
import java.time.ZonedDateTime

/** "Add a timer for 5 minutes" and the other ways of saying it. */
class SpokenTimerTest {
    private val now = ZonedDateTime.of(2026, 12, 22, 15, 0, 0, 0, ZoneId.of("America/Chicago"))
    private fun outcome(heard: String) = CommandBrain.rules(listOf(heard), emptyList(), now).outcome

    @Test fun setsATimer() {
        val five = Timer(300, null)
        for (s in listOf(
            "add a timer for 5 minutes", "set a timer for five minutes", "set a 5-minute timer", "timer for 5 minutes", "5 minute timer",
            "start timer 5 minutes", "set a timer for 5", "put on a five minute timer", "set a timer for me for 5 minutes",
        )) assertEquals(s, five, SpokenTimer.read(s))
    }

    @Test fun lengths() {
        assertEquals(5400, SpokenTimer.duration("an hour and a half"))
        assertEquals(1800, SpokenTimer.duration("half an hour"))
        assertEquals(1800, SpokenTimer.duration("a half hour"))
        assertEquals(5400, SpokenTimer.duration("1 and a half hours"))
        assertEquals(5400, SpokenTimer.duration("1.5 hours"))
        assertEquals(5400, SpokenTimer.duration("one hour thirty"))
        assertEquals(1500, SpokenTimer.duration("twenty five minutes"))
        assertEquals(90, SpokenTimer.duration("a minute and 30 seconds"))
        assertEquals(4800, SpokenTimer.duration("eighty minutes"))
        assertNull(SpokenTimer.duration("tomorrow"))
        assertNull(SpokenTimer.duration("30 hours"))
        assertEquals(5400, SpokenTimer.read("set an hour and a half timer")!!.seconds)
        assertEquals(1500, SpokenTimer.read("set a timer for twenty five")!!.seconds)
    }

    @Test fun whatItsFor() {
        val pasta = Timer(600, "Pasta")
        for (s in listOf(
            "set a pasta timer for 10 minutes", "set a timer for 10 minutes for the pasta", "set a timer for the pasta for 10 minutes",
            "set a 10 minute pasta timer", "set a 10 minute timer for pasta", "set a timer for 10 minutes called pasta",
        )) assertEquals(s, pasta, SpokenTimer.read(s))
    }

    @Test fun otherThingsWithATimerInThem() {
        assertNull(SpokenTimer.read("buy a kitchen timer"))
        assertNull(SpokenTimer.read("add a timer to my to-do list"))
        assertNull(SpokenTimer.read("how long is left on my timer"))
        assertNull(SpokenTimer.read("remind me to set a timer for 5 minutes"))
        assertEquals(Outcome.AddTodo("Buy a kitchen timer"), outcome("add buy a kitchen timer to my list"))
    }

    @Test fun theCommandScreenSetsItInsteadOfAddingAToDo() {
        assertEquals(Outcome.Timer(300, null), outcome("add a timer for 5 minutes"))
        assertEquals(Outcome.Timer(300, null), outcome("hey can you please set a timer for 5 minutes"))
        // No length: it asks.
        assertEquals(Outcome.Timer(null, null), outcome("set a timer"))
        assertTrue(outcome("add milk to my list") is Outcome.AddTodo)
    }

    @Test fun saysItBack() {
        assertEquals("5 minutes", SpokenTimer.say(300))
        assertEquals("1 hour 30 minutes", SpokenTimer.say(5400))
        assertEquals("1 minute 1 second", SpokenTimer.say(61))
    }
}
