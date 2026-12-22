package dev.landen.env.plane

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

/**
 * Rooms as bubbles floating in space. Plain Kotlin (no Android), so the motion is unit tested.
 *
 * At rest the room you're in fills the screen. The moment you start moving, the camera pulls back:
 * every room shrinks into a rounded bubble with open space between them, the bubbles bob gently,
 * and the one you're heading for swells back to full size as you arrive. Halfway between two rooms
 * the camera is furthest back, so you see both bubbles (and a glimpse of the ones beyond).
 *
 * [travel] is how far the camera is from the trip's nearest end, in rooms: 0 at rest, 0.5 halfway.
 */
object Bubbles {
    /** How far back the camera pulls halfway between rooms (0.32 = rooms shrink to 68%). */
    const val ZOOM_OUT = 0.32f
    /** Room centers sit this many screens apart, so there's space between the bubbles. */
    const val GAP = 1.14f
    /** Corner radius of a bubble in flight, in dp (before the camera's zoom). */
    const val FLIGHT_RADIUS_DP = 64f
    /** Rooms other than Home float with this corner radius even at rest. */
    const val REST_RADIUS_DP = 34f
    /** How far a bubble bobs while in flight, in dp. */
    const val BOB_DP = 7f

    /** 1 at rest, down to 1 - [ZOOM_OUT] halfway. Smooth at both ends, so starting a drag never jumps. */
    fun zoom(travel: Float): Float {
        val t = travel.coerceIn(0f, 0.5f)
        return 1f - ZOOM_OUT * sin(PI.toFloat() * t)
    }

    /** 0 at rest, 1 once you're a fifth of the way: how "bubbly" the rooms look (corners, bob, rim). */
    fun bubbleness(travel: Float): Float {
        val t = (travel.coerceAtLeast(0f) * 5f).coerceAtMost(1f)
        return t * t * (3f - 2f * t)
    }

    /**
     * Where a room's center sits on screen, as an offset from the screen's center in px.
     * [camX]/[camY] are in rooms, like [PlaneCamera.x]/[PlaneCamera.y].
     */
    fun offset(room: Room, camX: Float, camY: Float, travel: Float, width: Float, height: Float): Pair<Float, Float> {
        val z = zoom(travel)
        return ((room.col - camX) * GAP * z * width) to ((room.row - camY) * GAP * z * height)
    }

    /** Corner radius in dp (in the room's own size, before zoom). */
    fun radiusDp(room: Room, travel: Float): Float {
        val rest = if (room == Room.Home) 0f else REST_RADIUS_DP
        return rest + (FLIGHT_RADIUS_DP - rest) * bubbleness(travel)
    }

    /** Each room bobs on its own rhythm so they never move in lockstep. Returns (dx, dy) in dp. */
    fun bob(room: Room, seconds: Float, travel: Float): Pair<Float, Float> {
        val b = bubbleness(travel)
        if (b <= 0f) return 0f to 0f
        val phase = room.ordinal * 1.7f
        val dy = sin(seconds * 1.6f + phase) * BOB_DP * b
        val dx = cos(seconds * 1.1f + phase * 0.6f) * BOB_DP * 0.5f * b
        return dx to dy
    }

    /** How see-through a room is: the one you're in is solid, far ones fade a little into space. */
    fun alpha(room: Room, camX: Float, camY: Float): Float {
        val away = maxOf(abs(room.col - camX), abs(room.row - camY)).coerceAtMost(1.5f)
        return 1f - 0.22f * min(away, 1f) - 0.3f * (away - 1f).coerceAtLeast(0f)
    }

    /**
     * Trip distance: how far the camera is from the closest end of the trip ([ends] = the room it's
     * heading for, the room it left, the room a drag is pulling toward). Capped at 0.5, so a long
     * flight (Feed to Search through Home) stays zoomed out the whole way instead of pulsing at Home.
     */
    fun travel(camX: Float, camY: Float, ends: Collection<Room>): Float {
        if (ends.isEmpty()) return 0f
        val d = ends.minOf { maxOf(abs(it.col - camX), abs(it.row - camY)) }
        return d.coerceIn(0f, 0.5f)
    }

    /** True if a room's bubble shows any part of itself on screen. */
    fun onScreen(room: Room, camX: Float, camY: Float, travel: Float, width: Float, height: Float): Boolean {
        val (ox, oy) = offset(room, camX, camY, travel, width, height)
        val z = zoom(travel)
        return abs(ox) < width * (0.5f + 0.5f * z) && abs(oy) < height * (0.5f + 0.5f * z)
    }
}
