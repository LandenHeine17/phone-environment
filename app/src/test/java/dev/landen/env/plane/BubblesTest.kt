package dev.landen.env.plane

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BubblesTest {
    private val w = 1080f
    private val h = 2340f

    @Test
    fun atRestTheRoomFillsTheScreen() {
        assertEquals(1f, Bubbles.zoom(0f), 0.0001f)
        assertEquals(0f, Bubbles.bubbleness(0f), 0.0001f)
        assertEquals(0f to 0f, Bubbles.offset(Room.Home, 0f, 0f, 0f, w, h))
        assertEquals(0f, Bubbles.radiusDp(Room.Home, 0f), 0.0001f)
        assertEquals(0f to 0f, Bubbles.bob(Room.Feed, 3.2f, 0f))
    }

    @Test
    fun halfwayIsFurthestBack() {
        val mid = Bubbles.zoom(0.5f)
        assertEquals(1f - Bubbles.ZOOM_OUT, mid, 0.0001f)
        assertTrue(Bubbles.zoom(0.25f) in mid..1f)
        // Starting a drag only pulls back a little: no jump.
        assertTrue(Bubbles.zoom(0.02f) > 0.97f)
    }

    @Test
    fun bubblesHaveSpaceBetweenThem() {
        // Halfway from Home to the Feed, the gap between the two bubbles is open space.
        val t = 0.5f
        val z = Bubbles.zoom(t)
        val (_, homeY) = Bubbles.offset(Room.Home, 0f, -0.5f, t, w, h)
        val (_, feedY) = Bubbles.offset(Room.Feed, 0f, -0.5f, t, w, h)
        val gap = (homeY - feedY) - h * z // centers apart minus one bubble height
        assertTrue(gap > 0f)
    }

    @Test
    fun longFlightsStayZoomedOut() {
        // Feed to Search passes Home; the trip's ends are Feed and Search, so Home doesn't pull it back in.
        val t = Bubbles.travel(0f, 0f, listOf(Room.Search, Room.Feed))
        assertEquals(0.5f, t, 0.0001f)
        assertEquals(0f, Bubbles.travel(0f, -1f, listOf(Room.Feed)), 0.0001f)
        assertEquals(0f, Bubbles.travel(3f, 3f, emptyList()), 0.0001f)
    }

    @Test
    fun roomsDontBobInLockstep() {
        val a = Bubbles.bob(Room.Home, 1f, 0.5f)
        val b = Bubbles.bob(Room.Feed, 1f, 0.5f)
        assertTrue(a != b)
        assertTrue(kotlin.math.abs(a.second) <= Bubbles.BOB_DP)
    }

    @Test
    fun farRoomsAreOffScreenAtRest() {
        assertFalse(Bubbles.onScreen(Room.Feed, 0f, 0f, 0f, w, h))
        assertTrue(Bubbles.onScreen(Room.Home, 0f, 0f, 0f, w, h))
        // Halfway to the Feed both bubbles show.
        assertTrue(Bubbles.onScreen(Room.Feed, 0f, -0.5f, 0.5f, w, h))
        assertTrue(Bubbles.onScreen(Room.Home, 0f, -0.5f, 0.5f, w, h))
    }

    @Test
    fun theRoomYoureInIsSolid() {
        assertEquals(1f, Bubbles.alpha(Room.Todo, -1f, 0f), 0.0001f)
        assertTrue(Bubbles.alpha(Room.Feed, 0f, 0f) < 1f)
    }
}
