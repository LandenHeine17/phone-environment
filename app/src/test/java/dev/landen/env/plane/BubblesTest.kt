package dev.landen.env.plane

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BubblesTest {
    private val w = 1080f
    private val h = 2340f

    private fun v(x: Float, y: Float, t: Float, ov: Float = 0f) = Bubbles.view(x, y, t, ov)

    @Test
    fun atRestTheRoomFillsTheScreen() {
        val rest = v(0f, 0f, 0f)
        assertEquals(1f, rest.zoom, 0.0001f)
        assertEquals(0f, rest.bubble, 0.0001f)
        assertEquals(0f to 0f, Bubbles.offset(Room.Home, rest, w, h))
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
        val view = v(0f, -0.5f, 0.5f)
        val (_, homeY) = Bubbles.offset(Room.Home, view, w, h)
        val (_, feedY) = Bubbles.offset(Room.Feed, view, w, h)
        assertTrue((homeY - feedY) - h * view.zoom > 0f)
    }

    @Test
    fun longFlightsStayZoomedOut() {
        assertEquals(0.5f, Bubbles.travel(0f, 0f, listOf(Room.Search, Room.Feed)), 0.0001f)
        assertEquals(0f, Bubbles.travel(0f, -1f, listOf(Room.Feed)), 0.0001f)
        assertEquals(0f, Bubbles.travel(3f, 3f, emptyList()), 0.0001f)
    }

    @Test
    fun roomsDontBobInLockstep() {
        val a = Bubbles.bob(Room.Home, 1f, 1f)
        val b = Bubbles.bob(Room.Feed, 1f, 1f)
        assertTrue(a != b)
        assertTrue(kotlin.math.abs(a.second) <= Bubbles.BOB_DP)
    }

    @Test
    fun farRoomsAreOffScreenAtRest() {
        assertFalse(Bubbles.onScreen(Room.Feed, v(0f, 0f, 0f), w, h))
        assertTrue(Bubbles.onScreen(Room.Home, v(0f, 0f, 0f), w, h))
        assertTrue(Bubbles.onScreen(Room.Feed, v(0f, -0.5f, 0.5f), w, h))
        assertTrue(Bubbles.onScreen(Room.Home, v(0f, -0.5f, 0.5f), w, h))
    }

    @Test
    fun theOverviewShowsEveryRoomWithRoomToSpare() {
        // From any room, the zoomed-out view centers the map and fits every bubble on screen.
        val view = v(-1f, 0f, 0f, ov = 1f)
        assertEquals(Bubbles.OVERVIEW_ZOOM, view.zoom, 0.0001f)
        for (r in Room.entries) {
            val (ox, oy) = Bubbles.offset(r, view, w, h)
            assertTrue(kotlin.math.abs(ox) + w * view.zoom / 2f <= w / 2f)
            assertTrue(kotlin.math.abs(oy) + h * view.zoom / 2f <= h / 2f)
            assertEquals(1f, Bubbles.alpha(r, -1f, 0f, 1f), 0.0001f)
        }
    }

    @Test
    fun tappingABubbleInTheOverviewPicksIt() {
        val view = v(0f, 0f, 0f, ov = 1f)
        for (r in Room.entries) {
            val (ox, oy) = Bubbles.offset(r, view, w, h)
            assertEquals(r, Bubbles.roomAt(w / 2f + ox, h / 2f + oy, view, w, h))
        }
    }

    @Test
    fun theRoomYoureInIsSolid() {
        assertEquals(1f, Bubbles.alpha(Room.Todo, -1f, 0f), 0.0001f)
        assertTrue(Bubbles.alpha(Room.Feed, 0f, 0f) < 1f)
    }
}
