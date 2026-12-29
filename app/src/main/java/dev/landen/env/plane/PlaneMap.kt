package dev.landen.env.plane

import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.sign

/**
 * Every main screen is a room on one flat map. Where each room sits is a [RoomLayout] (you
 * can move them in the zoomed-out view). Plain Kotlin (no Android), so the map and the snapping
 * rules are unit tested.
 */
enum class Room(val title: String, val optional: Boolean = false) {
    Home("Home"),
    Feed("Feed"),
    Search("Search"),
    /** To-do and your calendar, with a switch between them. Saved maps know it as "Todo". */
    Todo("Plans"),
    Feedback("Feedback"),
    Review("Review"),
    Notes("Notes", optional = true),
    Apps("Apps", optional = true),
    Alarms("Alarms", optional = true),
}

object PlaneMap {
    /** The room [dCol]/[dRow] steps away (diagonals count), or null for an empty spot. */
    fun neighbor(layout: RoomLayout, from: Room, dCol: Int, dRow: Int): Room? {
        if (dCol == 0 && dRow == 0) return null
        val c = layout.cell(from) ?: return null
        return layout.at(c.col + dCol, c.row + dRow)
    }

    /** Every room next to [from], straight or diagonal. */
    fun neighbors(layout: RoomLayout, from: Room): List<Room> =
        (-1..1).flatMap { dc -> (-1..1).mapNotNull { dr -> neighbor(layout, from, dc, dr) } }

    /** Back moves one room toward Home: Review goes back the way you came in, everything else goes Home. */
    fun backTarget(from: Room, cameFrom: Room?): Room? = when (from) {
        Room.Home -> null
        Room.Review -> if (cameFrom == Room.Feed || cameFrom == Room.Todo) cameFrom else Room.Home
        else -> Room.Home
    }

    /** The room on the map nearest the camera at ([col], [row]). */
    fun nearest(layout: RoomLayout, col: Float, row: Float): Room =
        layout.rooms.minBy { (layout.col(it) - col) * (layout.col(it) - col) + (layout.row(it) - row) * (layout.row(it) - row) }
}

/**
 * Free movement: the camera follows your finger in any direction, diagonals included, and on
 * release glides to the room you were heading for. Plain Kotlin, unit tested.
 *
 * A direction with a room behind it moves freely; a direction with nothing there stretches a
 * little and springs back, like a wall.
 */
object FreeMove {
    /** On release, a room within this angle of where you were heading counts (cos 0.8 ≈ 37°). */
    const val AIM = 0.8f

    /**
     * Where the camera shows (in rooms) when your finger wants it at ([rawX], [rawY]). It stays
     * within one room of [settled]; toward an empty spot it stretches like a wall.
     */
    fun show(layout: RoomLayout, settled: Room, rawX: Float, rawY: Float, width: Float, height: Float, density: Float): Pair<Float, Float> {
        val s = layout.cell(settled) ?: Cell(0, 0)
        val rx = rawX.coerceIn(s.col - 1f, s.col + 1f)
        val ry = rawY.coerceIn(s.row - 1f, s.row + 1f)
        val n = layout.cell(PlaneMap.nearest(layout, rx, ry)) ?: s
        var ox = rx - n.col
        var oy = ry - n.row
        val sx = sgn(ox)
        val sy = sgn(oy)
        val diagonal = sx != 0 && sy != 0 && layout.at(n.col + sx, n.row + sy) != null
        val freeX = sx != 0 && (layout.at(n.col + sx, n.row) != null || diagonal)
        val freeY = sy != 0 && (layout.at(n.col, n.row + sy) != null || diagonal)
        if (!freeX && width > 1f) ox = Snap.wallStretch(ox * width, density) / width
        if (!freeY && height > 1f) oy = Snap.wallStretch(oy * height, density) / height
        return (n.col + ox) to (n.row + oy)
    }

    /**
     * Where the camera glides when you let go at ([x], [y]) with velocity ([vx], [vy]) in rooms
     * per second (camera direction). A quarter of a screen or a flick moves on; the room nearest
     * the direction you were heading wins, straight or diagonal. A fast flick back toward where
     * you started stays put.
     */
    fun target(layout: RoomLayout, settled: Room, x: Float, y: Float, vx: Float, vy: Float, width: Float, height: Float, density: Float): Room {
        val s = layout.cell(settled) ?: return settled
        val ox = x - s.col
        val oy = y - s.row
        val speedPx = kotlin.math.hypot(vx * width, vy * height)
        val fast = speedPx > Snap.FLICK_DP_PER_S * density
        if (fast && ox * vx + oy * vy < 0f && kotlin.math.hypot(ox, oy) > 0.02f) return settled
        val px = ox + vx * Snap.PROJECTION_SECONDS
        val py = oy + vy * Snap.PROJECTION_SECONDS
        val far = maxOf(abs(px), abs(py)) > Snap.DISTANCE_SHARE
        if (!far && !fast) return settled
        val (dx, dy) = if (fast) vx to vy else px to py
        val len = kotlin.math.hypot(dx, dy)
        if (len < 1e-4f) return settled
        var best: Room = settled
        var bestCos = AIM
        for (r in PlaneMap.neighbors(layout, settled)) {
            val c = layout.cell(r) ?: continue
            val cx = (c.col - s.col).toFloat()
            val cy = (c.row - s.row).toFloat()
            val cos = (dx * cx + dy * cy) / (len * kotlin.math.hypot(cx, cy))
            if (cos > bestCos) { bestCos = cos; best = r }
        }
        return best
    }

    private fun sgn(v: Float): Int = if (v > 1e-4f) 1 else if (v < -1e-4f) -1 else 0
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
    /** A drag starts once the finger has moved this far. */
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
