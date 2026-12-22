package dev.landen.env.plane

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import kotlin.math.cos
import kotlin.math.sin

class DiagonalTest {
    private val slop = 36f

    private fun at(deg: Double, dist: Float) =
        (dist * cos(Math.toRadians(deg))).toFloat() to (dist * sin(Math.toRadians(deg))).toFloat()

    @Test
    fun diagonalsOnTheMap() {
        // Drag down-right on Home (camera up-left) = Review.
        assertEquals(Room.Review, PlaneMap.diagonalForFinger(Room.Home, 10f, 10f))
        assertEquals(Room.Todo, PlaneMap.diagonalForFinger(Room.Feed, 10f, -10f))
        assertEquals(Room.Feedback, PlaneMap.diagonalForFinger(Room.Search, -10f, 10f))
        assertNull(PlaneMap.diagonalForFinger(Room.Home, -10f, -10f)) // nothing at (1, 1)
    }

    @Test
    fun aClearlyDiagonalSwipeGoesDiagonal() {
        val (x, y) = at(45.0, slop * 4)
        assertEquals(DragPick.Diagonal, PlaneMap.pickDrag(x, y, slop, true))
        val (x2, y2) = at(40.0, slop * 4)
        assertEquals(DragPick.Diagonal, PlaneMap.pickDrag(x2, y2, slop, true))
    }

    @Test
    fun aSloppySwipeStaysStraight() {
        val (x, y) = at(30.0, slop * 4)
        assertEquals(DragPick.Horizontal, PlaneMap.pickDrag(x, y, slop, true))
        val (x2, y2) = at(62.0, slop * 1.5f)
        assertEquals(DragPick.Vertical, PlaneMap.pickDrag(x2, y2, slop, true))
    }

    @Test
    fun itWaitsBeforeGoingDiagonal() {
        val (x, y) = at(45.0, slop * 1.5f)
        assertEquals(DragPick.Undecided, PlaneMap.pickDrag(x, y, slop, true))
    }

    @Test
    fun noRoomNoDiagonal() {
        val (x, y) = at(45.0, slop * 4)
        assertEquals(DragPick.Vertical, PlaneMap.pickDrag(x, y + 0.01f, slop, false))
    }
}
