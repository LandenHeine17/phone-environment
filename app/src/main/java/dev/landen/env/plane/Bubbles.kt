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

    /** How small the bubbles get in the zoomed-out view of the whole map (all nine spots fit). */
    const val OVERVIEW_ZOOM = 0.27f

    /**
     * Everything the bubbles need for one frame: the point the camera looks at ([cx], [cy], in
     * rooms), how far back it is ([zoom]), how bubbly the rooms are ([bubble]) and how far into the
     * zoomed-out view of the whole map it is ([overview], 0..1).
     */
    data class View(val cx: Float, val cy: Float, val zoom: Float, val bubble: Float, val overview: Float)

    /** Blends a trip ([travel]) with the zoomed-out view ([overview]): the overview centers the whole map. */
    fun view(camX: Float, camY: Float, travel: Float, overview: Float = 0f): View {
        val ov = overview.coerceIn(0f, 1f)
        val z = zoom(travel)
        return View(
            cx = camX * (1f - ov),
            cy = camY * (1f - ov),
            zoom = z + (OVERVIEW_ZOOM - z) * ov,
            bubble = maxOf(bubbleness(travel), ov),
            overview = ov,
        )
    }

    /** Where a room's center sits on screen, as an offset from the screen's center in px. */
    fun offset(room: Room, v: View, width: Float, height: Float): Pair<Float, Float> =
        ((room.col - v.cx) * GAP * v.zoom * width) to ((room.row - v.cy) * GAP * v.zoom * height)

    /** Corner radius in dp (in the room's own size, before zoom), for bubbliness [b]. */
    fun radiusDp(room: Room, b: Float): Float {
        val rest = if (room == Room.Home) 0f else REST_RADIUS_DP
        return rest + (FLIGHT_RADIUS_DP - rest) * b.coerceIn(0f, 1f)
    }

    /** Each room bobs on its own rhythm so they never move in lockstep. Returns (dx, dy) in dp. */
    fun bob(room: Room, seconds: Float, b: Float): Pair<Float, Float> {
        if (b <= 0f) return 0f to 0f
        val phase = room.ordinal * 1.7f
        val dy = sin(seconds * 1.6f + phase) * BOB_DP * b
        val dx = cos(seconds * 1.1f + phase * 0.6f) * BOB_DP * 0.5f * b
        return dx to dy
    }

    /** How see-through a room is: the one you're in is solid, far ones fade a little; all solid in the overview. */
    fun alpha(room: Room, camX: Float, camY: Float, overview: Float = 0f): Float {
        val away = maxOf(abs(room.col - camX), abs(room.row - camY)).coerceAtMost(1.5f)
        val a = 1f - 0.22f * min(away, 1f) - 0.3f * (away - 1f).coerceAtLeast(0f)
        return a + (1f - a) * overview.coerceIn(0f, 1f)
    }

    /** True if a room's bubble shows any part of itself on screen. */
    fun onScreen(room: Room, v: View, width: Float, height: Float): Boolean {
        val (ox, oy) = offset(room, v, width, height)
        return abs(ox) < width * (0.5f + 0.5f * v.zoom) && abs(oy) < height * (0.5f + 0.5f * v.zoom)
    }

    /** The room whose bubble is under ([px], [py]) on screen, or the nearest one if the tap is between bubbles. */
    fun roomAt(px: Float, py: Float, v: View, width: Float, height: Float): Room =
        Room.entries.minBy { r ->
            val (ox, oy) = offset(r, v, width, height)
            val dx = (px - width / 2f - ox) / width
            val dy = (py - height / 2f - oy) / height
            dx * dx + dy * dy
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

}
