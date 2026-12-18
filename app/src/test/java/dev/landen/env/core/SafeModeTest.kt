package dev.landen.env.core

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SafeModeTest {
    @Test
    fun threeCrashesInTwoMinutesTrips() {
        val now = 1_000_000L
        assertTrue(SafeModeStore.shouldTrip(listOf(now - 100_000, now - 50_000, now), now))
    }

    @Test
    fun spreadOutCrashesDoNot() {
        val now = 10_000_000L
        assertFalse(SafeModeStore.shouldTrip(listOf(now - 600_000, now - 300_000, now), now))
        assertFalse(SafeModeStore.shouldTrip(listOf(now - 10_000, now), now))
    }
}
