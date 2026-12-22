package dev.landen.env.plane

import androidx.compose.animation.core.animate
import androidx.compose.animation.core.spring
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.unit.Velocity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlin.math.abs

/**
 * The camera over the room map. [x]/[y] are in rooms (1.0 = one screen), so Home is (0, 0) and the
 * Feed is (0, -1). Rooms draw at their spot minus the camera, so moving the camera moves the whole
 * world at once. Only the draw phase reads [x]/[y]; a drag never recomposes the rooms.
 *
 * While a finger is down the camera follows it 1:1 (a wall stretches instead). On release it picks
 * a room with [Snap] and springs there from the release speed. A touch during the glide catches it.
 */
@Stable
class PlaneCamera(
    private val scope: CoroutineScope,
    start: Room = Room.Home,
) {
    var x by mutableFloatStateOf(start.col.toFloat())
        private set
    var y by mutableFloatStateOf(start.row.toFloat())
        private set

    /** The room the camera belongs to (or is gliding to). */
    var settled by mutableStateOf(start)
        private set

    /** The room you came from when you entered [settled] (Back from Review goes there). */
    var cameFrom: Room? = null
        private set

    /** The neighbor a drag is heading toward, so it's built before it slides in. */
    var heading by mutableStateOf<Room?>(null)
        private set

    /** True while a finger drags the camera or it glides (the mini-map and room names show). */
    var moving by mutableStateOf(false)
        private set

    /** The room a glide is leaving, kept on screen until the glide ends. */
    private var leaving by mutableStateOf<Room?>(null)

    /**
     * How far into a trip the camera is, in rooms (0 at rest, 0.5 halfway). Drives the bubbles:
     * how far the camera pulls back, how round the rooms get and how much they bob. Read it only
     * in the draw phase.
     */
    val travel: Float
        get() = Bubbles.travel(x, y, listOfNotNull(settled, heading, leaving))

    /** A running clock in seconds for the bubbles' bob; it only ticks while the camera moves. */
    var seconds by mutableFloatStateOf(0f)

    /** Rooms that need to exist right now: Home always, plus whatever is on or coming onto the screen. */
    val composed: Set<Room> by derivedStateOf { setOfNotNull(Room.Home, settled, heading, leaving) }

    var width = 1f
    var height = 1f
    var density = 1f

    /** Android's "Remove animations": the camera jumps instead of gliding. */
    var animationsOff = false
    /** Wind-down: slower springs. */
    var stiffness = Snap.STIFFNESS

    /** Called when the camera commits to a room (on release, a Home press or Back). */
    var onSettle: (Room) -> Unit = {}
    /** The magnet takes hold: a light tick at the halfway line. */
    var onHalfway: () -> Unit = {}

    private var glide: Job? = null
    private var axis: Axis? = null
    /** Finger travel along [axis] since the drag started, in px (right/down positive). */
    private var finger = 0f
    /** Where the camera was (in rooms, relative to [settled]) when this drag started. */
    private var startOffset = 0f
    private var pastHalfway = false

    val isDragging: Boolean get() = axis != null
    val isGliding: Boolean get() = glide?.isActive == true
    val atRest: Boolean get() = !isDragging && !isGliding && x == settled.col.toFloat() && y == settled.row.toFloat()

    private fun sizeFor(a: Axis) = if (a == Axis.Horizontal) width else height

    /** A finger touched down: stop any glide where it is, so you can flick past a room or change your mind. */
    fun catch() {
        if (!isGliding) return
        glide?.cancel()
        glide = null
        val near = PlaneMap.nearest(x, y)
        if (near != settled) commit(near)
        leaving = null
    }

    /** First movement past the slop: the drag is locked to [a] until release. */
    fun beginDrag(a: Axis) {
        catch()
        axis = a
        finger = 0f
        pastHalfway = false
        startOffset = if (a == Axis.Horizontal) x - settled.col else y - settled.row
        moving = true
    }

    /** Moves the camera with the finger. [delta] is in px along the locked axis. */
    fun dragBy(delta: Float) {
        val a = axis ?: return
        val size = sizeFor(a)
        if (size <= 1f) return
        finger += delta
        // Where the finger says the camera should be, relative to the room (in finger px: + = right/down).
        val wanted = finger - startOffset * size
        val next = PlaneMap.neighborForFinger(settled, a, wanted)
        val shown = if (next != null) wanted.coerceIn(-size, size) else Snap.wallStretch(wanted, density)
        heading = next
        val roomsOff = -shown / size
        if (a == Axis.Horizontal) x = settled.col + roomsOff else y = settled.row + roomsOff
        val half = next != null && abs(shown) >= size / 2f
        if (half != pastHalfway) {
            pastHalfway = half
            onHalfway()
        }
    }

    /** Finger lifted with [velocity] px/s along the locked axis (right/down positive). */
    fun release(velocity: Float) {
        val a = axis ?: run { settleNearest(); return }
        val size = sizeFor(a)
        val offsetRooms = if (a == Axis.Horizontal) x - settled.col else y - settled.row
        val offsetFinger = -offsetRooms * size
        val direction = if (offsetFinger != 0f) offsetFinger else velocity
        val next = PlaneMap.neighborForFinger(settled, a, direction)
        val moveOn = Snap.movesOn(offsetFinger, velocity, size, density, next != null)
        axis = null
        val roomsPerSecond = if (size > 1f) -velocity / size else 0f
        val target = if (moveOn && next != null) next else settled
        glideTo(target, if (a == Axis.Horizontal) roomsPerSecond else 0f, if (a == Axis.Vertical) roomsPerSecond else 0f)
    }

    /** The gesture ended without a drag (a child scrolled instead): make sure the camera isn't left between rooms. */
    fun settleNearest() {
        axis = null
        if (atRest) { moving = false; return }
        glideTo(PlaneMap.nearest(x, y), 0f, 0f)
    }

    /** Home press, Back, a card that opens To-do: fly straight there. */
    fun flyTo(room: Room) {
        if (room == settled && atRest) return
        axis = null
        glideTo(room, 0f, 0f)
    }

    /** Predictive back: the camera leans toward [target] as your thumb moves, so you can peek and cancel. */
    fun peek(target: Room, progress: Float) {
        if (isGliding) return
        heading = target
        moving = true
        val lean = 0.3f * progress.coerceIn(0f, 1f)
        x = settled.col + (target.col - settled.col) * lean
        y = settled.row + (target.row - settled.row) * lean
    }

    fun cancelPeek() = glideTo(settled, 0f, 0f)

    private fun commit(room: Room) {
        if (room == settled) return
        cameFrom = settled
        settled = room
        onSettle(room)
    }

    private fun glideTo(target: Room, vx: Float, vy: Float) {
        glide?.cancel()
        val from = settled
        commit(target)
        leaving = if (from != target) from else null
        finger = 0f
        if (animationsOff) {
            x = target.col.toFloat()
            y = target.row.toFloat()
            heading = null
            leaving = null
            glide = null
            moving = false
            return
        }
        moving = true
        val spec = spring<Float>(dampingRatio = Snap.DAMPING, stiffness = stiffness)
        glide = scope.launch {
            val jx = launch { animate(x, target.col.toFloat(), vx, spec) { v, _ -> x = v } }
            val jy = launch { animate(y, target.row.toFloat(), vy, spec) { v, _ -> y = v } }
            jx.join()
            jy.join()
            heading = null
            leaving = null
            moving = false
        }
    }

    /**
     * Lists inside rooms scroll first; only what's left after a list hits its end moves the camera.
     * Once the camera is moving, the rest of that drag goes to the camera (the list stays put).
     */
    val nestedScroll = object : NestedScrollConnection {
        override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
            if (source != NestedScrollSource.UserInput) return Offset.Zero
            return when (axis) {
                Axis.Vertical -> { dragBy(available.y); Offset(0f, available.y) }
                Axis.Horizontal -> { dragBy(available.x); Offset(available.x, 0f) }
                null -> Offset.Zero
            }
        }

        override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
            if (source != NestedScrollSource.UserInput) return Offset.Zero
            if (axis == null) {
                when {
                    abs(available.y) > 0.5f && abs(available.y) >= abs(available.x) -> beginDrag(Axis.Vertical)
                    abs(available.x) > 0.5f -> beginDrag(Axis.Horizontal)
                    else -> return Offset.Zero
                }
            }
            return when (axis) {
                Axis.Vertical -> { dragBy(available.y); Offset(0f, available.y) }
                Axis.Horizontal -> { dragBy(available.x); Offset(available.x, 0f) }
                null -> Offset.Zero
            }
        }

        override suspend fun onPreFling(available: Velocity): Velocity {
            val a = axis ?: return Velocity.Zero
            release(if (a == Axis.Vertical) available.y else available.x)
            return available
        }
    }
}
