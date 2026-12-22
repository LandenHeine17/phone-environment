package dev.landen.env.plane

import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.sign

/**
 * M10: every main screen is a room on one flat map. Plain Kotlin (no Android), so the map and the
 * snapping rules are unit tested.
 *
 *              Review (-1,-1)   Feed (0,-1)
 *              To-do  (-1, 0)   Home (0, 0)   Feedback (1, 0)
 *                               Search (0, 1)
 *
 * Columns grow to the right, rows grow downward. Dragging your finger right moves the camera left.
 */
enum class Room(val col: Int, val row: Int, val title: String) {
    Home(0, 0, "Home"),
    Feed(0, -1, "Feed"),
    Search(0, 1, "Search"),
    Todo(-1, 0, "To-do"),
    Feedback(1, 0, "Feedback"),
    Review(-1, -1, "Review");

    companion object {
        fun at(col: Int, row: Int): Room? = entries.firstOrNull { it.col == col && it.row == row }
    }
}

enum class Axis { Horizontal, Vertical }

/** What the start of a drag turned out to be. Diagonal is only picked when the swipe is clearly diagonal. */
enum class DragPick { Undecided, Horizontal, Vertical, Diagonal }

object PlaneMap {
    /** The room one step away, or null for a wall. [dCol]/[dRow] are -1, 0 or 1 (never both non-zero). */
    fun neighbor(from: Room, dCol: Int, dRow: Int): Room? {
        if (dCol != 0 && dRow != 0) return null // no diagonals
        if (dCol == 0 && dRow == 0) return null
        return Room.at(from.col + dCol, from.row + dRow)
    }

    /** The room diagonally across from [from], or null. [dCol]/[dRow] are -1 or 1. */
    fun diagonal(from: Room, dCol: Int, dRow: Int): Room? {
        if (dCol == 0 || dRow == 0) return null
        return Room.at(from.col + dCol, from.row + dRow)
    }

    /** The diagonal room a finger moving ([fingerX], [fingerY]) heads for (finger right/down = camera left/up). */
    fun diagonalForFinger(from: Room, fingerX: Float, fingerY: Float): Room? {
        if (fingerX == 0f || fingerY == 0f) return null
        return diagonal(from, -fingerX.sign.toInt(), -fingerY.sign.toInt())
    }

    /** A drag within this many degrees of 45° may go diagonal… */
    const val DIAGONAL_START = 10f
    /** …and only if it's still within this many degrees once it has gone [DIAGONAL_CONFIRM]× the slop. */
    const val DIAGONAL_KEEP = 12f
    const val DIAGONAL_CONFIRM = 3f

    /**
     * Picks the drag's direction from how far the finger has moved. Straight is the default: a drag
     * only goes diagonal when it starts within 10° of a perfect diagonal, a room is there, and it
     * stays that way for three times the usual distance (about 36 dp). Anything else locks to
     * the stronger axis, so an ordinary sloppy swipe never goes diagonal by accident.
     */
    fun pickDrag(dx: Float, dy: Float, slop: Float, hasDiagonal: Boolean): DragPick {
        val ax = abs(dx)
        val ay = abs(dy)
        val dist = kotlin.math.hypot(ax, ay)
        if (dist < slop) return DragPick.Undecided
        val straight = if (ax > ay) DragPick.Horizontal else DragPick.Vertical
        if (!hasDiagonal) return straight
        val off45 = abs(Math.toDegrees(kotlin.math.atan2(ay.toDouble(), ax.toDouble())).toFloat() - 45f)
        if (dist < slop * DIAGONAL_CONFIRM) return if (off45 <= DIAGONAL_START) DragPick.Undecided else straight
        return if (off45 <= DIAGONAL_KEEP) DragPick.Diagonal else straight
    }

    /**
     * Which room the camera heads for when a finger moves [fingerDelta] px along [axis].
     * Finger right/down = camera left/up.
     */
    fun neighborForFinger(from: Room, axis: Axis, fingerDelta: Float): Room? {
        if (fingerDelta == 0f) return null
        val step = -fingerDelta.sign.toInt()
        return when (axis) {
            Axis.Horizontal -> neighbor(from, step, 0)
            Axis.Vertical -> neighbor(from, 0, step)
        }
    }

    /** Back moves one room toward Home: Review goes back the way you came in, everything else goes Home. */
    fun backTarget(from: Room, cameFrom: Room?): Room? = when (from) {
        Room.Home -> null
        Room.Review -> if (cameFrom == Room.Feed || cameFrom == Room.Todo) cameFrom else Room.Todo
        else -> Room.Home
    }

    fun nearest(col: Float, row: Float): Room =
        Room.entries.minBy { (it.col - col) * (it.col - col) + (it.row - row) * (it.row - row) }
}

/**
 * The magnet: where the camera goes when you let go, and how a wall stretches.
 * All distances are in px; [density] turns the dp numbers from the plan into px.
 */
object Snap {
    /** Release speed × this = how far the camera would coast. */
    const val PROJECTION_SECONDS = 0.15f
    /** Past this share of a screen, the camera moves on to the next room. */
    const val DISTANCE_SHARE = 0.25f
    /** Or a flick faster than this (dp per second). */
    const val FLICK_DP_PER_S = 1000f
    /** A wall stretches at most this far (dp). */
    const val WALL_MAX_DP = 80f
    /** Spring: soft and floaty, with a small drift past the room before it settles, like a bubble. */
    const val DAMPING = 0.72f
    const val STIFFNESS = 300f
    /** The first part of a drag picks the axis. */
    const val SLOP_DP = 12f

    /**
     * @param offset how far the camera already is from its room along the axis, in px, in finger
     *   terms (positive = finger moved right/down).
     * @param velocity release speed in px/s, same sign convention.
     * @return true to move on to the neighbor in the direction of [offset].
     */
    fun movesOn(offset: Float, velocity: Float, screen: Float, density: Float, hasNeighbor: Boolean): Boolean {
        if (!hasNeighbor || screen <= 0f) return false
        if (offset == 0f && velocity == 0f) return false
        val flick = FLICK_DP_PER_S * density
        // A fast flick back toward the room always snaps back, however far you dragged.
        if (offset != 0f && velocity != 0f && sign(offset) != sign(velocity) && abs(velocity) > flick) return false
        val projected = offset + velocity * PROJECTION_SECONDS
        if (offset != 0f && sign(projected) != sign(offset)) return false
        if (abs(projected) > DISTANCE_SHARE * screen) return true
        return abs(velocity) > flick && (offset == 0f || sign(velocity) == sign(offset))
    }

    /** Finger distance → how far a wall stretches: a third of the finger at first, never past 80 dp. */
    fun wallStretch(finger: Float, density: Float): Float {
        val max = WALL_MAX_DP * density
        val k = 3f * max
        return finger.sign * max * (1f - exp(-abs(finger) / k))
    }

    /** The finger distance that gives [stretch] (to pick up a wall that's already stretched). */
    fun fingerForStretch(stretch: Float, density: Float): Float {
        val max = WALL_MAX_DP * density
        val k = 3f * max
        val f = (abs(stretch) / max).coerceAtMost(0.999f)
        return stretch.sign * (-k * ln(1f - f))
    }
}
