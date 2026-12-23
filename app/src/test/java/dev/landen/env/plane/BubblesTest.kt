package dev.landen.env.plane

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BubblesTest {
    private val w = 1080f
    private val h = 2340f

    private val map = RoomLayout.DEFAULT
    private fun v(x: Float, y: Float, t: Float, ov: Float = 0f) = Bubbles.view(x, y, t, ov, map)

    @Test
    fun atRestTheRoomFillsTheScreen() {
        val rest = v(0f, 0f, 0f)
        assertEquals(1f, rest.zoom, 0.0001f)
        assertEquals(0f, rest.bubble, 0.0001f)
        assertEquals(0f to 0f, Bubbles.offset(Room.Home, map, rest, w, h))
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
        val (_, homeY) = Bubbles.offset(Room.Home, map, view, w, h)
        val (_, feedY) = Bubbles.offset(Room.Feed, map, view, w, h)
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
        assertFalse(Bubbles.onScreen(Room.Feed, map, v(0f, 0f, 0f), w, h))
        assertTrue(Bubbles.onScreen(Room.Home, map, v(0f, 0f, 0f), w, h))
        assertTrue(Bubbles.onScreen(Room.Feed, map, v(0f, -0.5f, 0.5f), w, h))
        assertTrue(Bubbles.onScreen(Room.Home, map, v(0f, -0.5f, 0.5f), w, h))
    }

    @Test
    fun theOverviewShowsEveryRoomWithRoomToSpare() {
        // From any room, the zoomed-out view centers the map and fits every bubble on screen.
        val view = v(-1f, 0f, 0f, ov = 1f)
        assertTrue(view.zoom <= Bubbles.OVERVIEW_ZOOM)
        for (r in map.rooms) {
            val (ox, oy) = Bubbles.offset(r, map, view, w, h)
            assertTrue(kotlin.math.abs(ox) + w * view.zoom / 2f <= w / 2f)
            assertTrue(kotlin.math.abs(oy) + h * view.zoom / 2f <= h / 2f)
            assertEquals(1f, Bubbles.alpha(r, map, -1f, 0f, 1f), 0.0001f)
        }
    }

    @Test
    fun tappingABubbleInTheOverviewPicksIt() {
        val view = v(0f, 0f, 0f, ov = 1f)
        for (r in map.rooms) {
            val (ox, oy) = Bubbles.offset(r, map, view, w, h)
            assertEquals(r, Bubbles.roomAt(w / 2f + ox, h / 2f + oy, map, view, w, h))
        }
    }

    @Test
    fun theRoomYoureInIsSolid() {
        assertEquals(1f, Bubbles.alpha(Room.Todo, map, -1f, 0f), 0.0001f)
        assertTrue(Bubbles.alpha(Room.Feed, map, 0f, 0f) < 1f)
    }

    @Test
    fun theOverviewFitsABiggerMapAndShowsSpotsToDropInto() {
        val big = map.move(Room.Notes, Cell(2, 2))!!.show(Room.Apps)!!.move(Room.Apps, Cell(-2, -2))!!
        for (edit in listOf(0f, 1f)) {
            val view = Bubbles.view(0f, 0f, 0f, 1f, big, edit)
            for (r in big.rooms) {
                val (ox, oy) = Bubbles.offset(r, big, view, w, h)
                assertTrue("$r $edit", kotlin.math.abs(ox) + w * view.zoom / 2f <= w / 2f + 0.5f)
                assertTrue("$r $edit", kotlin.math.abs(oy) + h * view.zoom / 2f <= h / 2f + 0.5f)
            }
        }
        // While moving a room, the empty spots next to the map fit too.
        val editing = Bubbles.view(0f, 0f, 0f, 1f, map, 1f)
        val (ox, _) = Bubbles.offset(-2f, 0f, editing, w, h)
        assertTrue(kotlin.math.abs(ox) + w * editing.zoom / 2f <= w / 2f + 0.5f)
    }

    @Test
    fun aDropLandsOnTheSpotUnderYourFinger() {
        val view = Bubbles.view(0f, 0f, 0f, 1f, map, 1f)
        for (c in listOf(Cell(0, 0), Cell(-2, 1), Cell(2, -2), Cell(1, 1))) {
            val (ox, oy) = Bubbles.offset(c.col.toFloat(), c.row.toFloat(), view, w, h)
            assertEquals(c, Bubbles.cellAt(w / 2f + ox + 10f, h / 2f + oy - 10f, view, w, h))
        }
    }
}
