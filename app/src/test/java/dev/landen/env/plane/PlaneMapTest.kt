package dev.landen.env.plane

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class PlaneMapTest {
    private val d = 3f // S24-ish density
    private val h = 2340f

    @Test
    fun theMapKeepsTodaysSwipes() {
        // Drag down (finger +y) on Home = Feed, up = Search, right = To-do, left = Feedback.
        assertEquals(Room.Feed, PlaneMap.neighborForFinger(Room.Home, Axis.Vertical, 50f))
        assertEquals(Room.Search, PlaneMap.neighborForFinger(Room.Home, Axis.Vertical, -50f))
        assertEquals(Room.Todo, PlaneMap.neighborForFinger(Room.Home, Axis.Horizontal, 50f))
        assertEquals(Room.Feedback, PlaneMap.neighborForFinger(Room.Home, Axis.Horizontal, -50f))
    }

    @Test
    fun reviewSitsAboveTodoAndLeftOfFeed() {
        assertEquals(Room.Review, PlaneMap.neighborForFinger(Room.Todo, Axis.Vertical, 50f))
        assertEquals(Room.Review, PlaneMap.neighborForFinger(Room.Feed, Axis.Horizontal, 50f))
        assertEquals(Room.Todo, PlaneMap.neighborForFinger(Room.Review, Axis.Vertical, -50f))
        assertEquals(Room.Feed, PlaneMap.neighborForFinger(Room.Review, Axis.Horizontal, -50f))
    }

    @Test
    fun emptySpotsAreWallsAndThereAreNoDiagonals() {
        assertNull(PlaneMap.neighborForFinger(Room.Feed, Axis.Vertical, 50f)) // nothing above the Feed
        assertNull(PlaneMap.neighborForFinger(Room.Search, Axis.Horizontal, 50f))
        assertNull(PlaneMap.neighborForFinger(Room.Feedback, Axis.Vertical, 50f))
        assertNull(PlaneMap.neighbor(Room.Home, -1, -1))
    }

    @Test
    fun backGoesOneRoomTowardHome() {
        assertEquals(Room.Home, PlaneMap.backTarget(Room.Feed, Room.Home))
        assertEquals(Room.Feed, PlaneMap.backTarget(Room.Review, Room.Feed))
        assertEquals(Room.Todo, PlaneMap.backTarget(Room.Review, Room.Todo))
        assertEquals(Room.Todo, PlaneMap.backTarget(Room.Review, null))
        assertNull(PlaneMap.backTarget(Room.Home, null))
    }

    @Test
    fun aQuarterScreenOrAFlickMovesOn() {
        assertTrue(Snap.movesOn(0.3f * h, 0f, h, d, true))
        assertFalse(Snap.movesOn(0.1f * h, 0f, h, d, true))
        // 1,200 dp/s flick from a short drag.
        assertTrue(Snap.movesOn(40f, 1200f * d, h, d, true))
        // Coasting: 0.15 s × 600 dp/s = 90 dp ≈ 270 px, plus 400 px dragged, past 585 px (25%).
        assertTrue(Snap.movesOn(400f, 600f * d, h, d, true))
    }

    @Test
    fun flickingBackOrAWallSnapsBack() {
        assertFalse(Snap.movesOn(0.6f * h, -1500f * d, h, d, true))
        assertFalse(Snap.movesOn(0.9f * h, 0f, h, d, false))
    }

    @Test
    fun wallsStretchAThirdThenStopAt80dp() {
        val small = Snap.wallStretch(30f, d)
        assertTrue(abs(small - 10f) < 1f)
        assertTrue(Snap.wallStretch(10_000f, d) <= 80f * d)
        assertTrue(Snap.wallStretch(-10_000f, d) >= -80f * d)
        val back = Snap.fingerForStretch(Snap.wallStretch(200f, d), d)
        assertTrue(abs(back - 200f) < 1f)
    }

    @Test
    fun nearestRoom() {
        assertEquals(Room.Feed, PlaneMap.nearest(0.1f, -0.7f))
        assertEquals(Room.Home, PlaneMap.nearest(0.2f, 0.3f))
    }
}
