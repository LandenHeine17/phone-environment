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
 * The camera over the room map. [x]/[y] are in rooms (1.0 = one screen), so Home is (0, 0). Rooms
 * draw at their spot minus the camera, so moving the camera moves the whole world at once. Only
 * the draw phase reads [x]/[y]; a drag never recomposes the rooms.
 *
 * While a finger is down the camera follows it 1:1 in any direction, diagonals included (toward
 * an empty spot it stretches like a wall). On release it glides to the room you were heading for
 * ([FreeMove.target]), springing from the release speed. A touch during the glide catches it.
 */
@Stable
class PlaneCamera(
    private val scope: CoroutineScope,
    start: Room = Room.Home,
    layout: RoomLayout = RoomLayout.DEFAULT,
) {
    /** Where each room sits. Changes when you move a room in the zoomed-out view or add one in Settings. */
    var layout by mutableStateOf(layout)
        private set

    var x by mutableFloatStateOf(layout.col(start).toFloat())
        private set
    var y by mutableFloatStateOf(layout.row(start).toFloat())
        private set

    /** The room the camera belongs to (or is gliding to). */
    var settled by mutableStateOf(start)
        private set

    /** The room you came from when you entered [settled] (Back from Review goes there). */
    var cameFrom: Room? = null
        private set

    /** The room a drag is heading toward, so it's built before it slides in. */
    var heading by mutableStateOf<Room?>(null)
        private set

    /** True while a finger drags the camera or it glides. */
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
        get() = Bubbles.travel(x, y, listOfNotNull(settled, heading, leaving), layout)

    /** A running clock in seconds for the bubbles' bob; it only ticks while the camera moves. */
    var seconds by mutableFloatStateOf(0f)

    /**
     * The zoomed-out view of every bubble: 0 = off, 1 = fully zoomed out. A pinch drives it
     * directly; letting go springs it fully in or out.
     */
    var overview by mutableFloatStateOf(0f)
        private set

    /** True once the zoomed-out view is open (or opening); a tap on a bubble or Back closes it. */
    var overviewOn by mutableStateOf(false)
        private set

    /** The room you're moving in the zoomed-out view (long-press, then drag), or null. */
    var moved by mutableStateOf<Room?>(null)
        private set

    /** The room on top of the others: the one you're moving, and for a moment after you let go. */
    var onTop by mutableStateOf<Room?>(null)
        private set

    /** 0..1: how far [onTop] is lifted off the map. */
    var lift by mutableFloatStateOf(0f)
        private set

    /** Your finger while you move a room, and where on the bubble it grabbed (from its center, in bubble sizes). */
    private var finger by mutableStateOf(Offset.Zero)
    private var grab = Offset.Zero

    /** Center of the room you're moving, on screen in px. Read it only in the draw phase. */
    val movedAt: Offset
        get() = view.zoom.let { z -> finger - Offset(grab.x * z, grab.y * z) }

    // Bubbles never jump to a new spot: each glides from where it was when the map changed.
    /** The map as shown: while you hold a room over a taken spot, that spot's room already makes way. */
    private var showing by mutableStateOf(layout)
    private var from: Map<Room, Offset> = emptyMap()
    private var fromFrame: Bubbles.Frame? = null
    /** 0..1: how far the bubbles are from where they were to where they belong. */
    private var arrange by mutableFloatStateOf(1f)
    private var arrangeJob: Job? = null
    private var liftJob: Job? = null

    /** Where a room is on the map right now, in rooms. Read it only in the draw phase. */
    fun spot(room: Room): Offset {
        val to = Offset(showing.col(room).toFloat(), showing.row(room).toFloat())
        val t = arrange
        val was = from[room] ?: return to
        return if (t == 1f) to else was + (to - was) * t
    }

    /** Where a room's center is on screen, from the middle of the screen in px. Read it only in the draw phase. */
    fun center(room: Room, v: Bubbles.View): Offset {
        if (room == moved) return movedAt - Offset(width / 2f, height / 2f)
        val s = spot(room)
        return Bubbles.offset(s.x, s.y, v, width, height).let { (ox, oy) -> Offset(ox, oy) }
    }

    /** 0..1: how far the zoomed-out view has widened to show empty spots while you move a room. */
    var edit by mutableFloatStateOf(0f)
        private set

    /** The rooms the zoomed-out view has built so far. Building all of them in one frame made the pinch stick at its start. */
    private var built by mutableStateOf(emptySet<Room>())

    /** One more room for the zoomed-out view, the ones nearest to you first. False when they're all there. */
    fun buildNext(): Boolean {
        val here = layout.cell(settled) ?: Cell(0, 0)
        val next = layout.rooms.filter { it !in composed }.minByOrNull { r -> layout.cell(r)!!.let { abs(it.col - here.col) + abs(it.row - here.row) } } ?: return false
        built = built + next
        return true
    }

    fun forgetBuilt() { built = emptySet() }

    /** Rooms that need to exist right now: Home always, plus whatever is on or coming onto the screen (one by one, all of them in the overview). */
    val composed: Set<Room> by derivedStateOf {
        val near = setOfNotNull(Room.Home, settled, heading, leaving, moved)
        (if (overview > 0.001f) near + built else near).filter { layout.has(it) }.toSet()
    }

    /** This frame's camera for the bubbles. Read it only in the draw phase. */
    val view: Bubbles.View
        get() = Bubbles.view(x, y, travel, overview, frame())

    /** What the zoomed-out view frames, gliding along when the map grows or shrinks. */
    private fun frame(): Bubbles.Frame {
        val to = Bubbles.frame(layout, edit)
        val t = arrange
        return if (t == 1f) to else fromFrame?.toward(to, t) ?: to
    }

    var width = 1f
    var height = 1f
    var density = 1f

    /** Android's "Remove animations": the camera jumps instead of gliding. */
    var animationsOff = false
    /** Wind-down: slower springs. */
    var stiffness = Snap.STIFFNESS

    /** Called when the camera commits to a room (on release, a Home press or Back). */
    var onSettle: (Room) -> Unit = {}
    /** The magnet takes hold: a light tick when the camera crosses into the next room's half. */
    var onHalfway: () -> Unit = {}
    /** You moved a room in the zoomed-out view: save the new map. */
    var onLayoutChange: (RoomLayout) -> Unit = {}

    private var glide: Job? = null
    private var overviewJob: Job? = null
    private var editJob: Job? = null
    private var pinchStart = 0f
    private var dragging = false
    /** Where the finger wants the camera (in rooms), before walls stretch it. */
    private var rawX = 0f
    private var rawY = 0f
    private var halfwayRoom: Room? = null

    val isDragging: Boolean get() = dragging
    val isGliding: Boolean get() = glide?.isActive == true
    val atRest: Boolean get() = !isDragging && !isGliding && x == layout.col(settled).toFloat() && y == layout.row(settled).toFloat()

    /** A new map from Settings (an added or removed room). The camera stays where it is if its room is still there. */
    fun useLayout(next: RoomLayout) {
        if (next == layout) return
        if (overview > 0f) rearrange(next) { layout = next }
        else {
            // Nobody sees the map: the rooms are simply in their new places.
            arrangeJob?.cancel()
            arrange = 1f
            layout = next
            showing = next
        }
        if (!next.has(settled)) flyTo(Room.Home) else if (atRest) {
            x = next.col(settled).toFloat()
            y = next.row(settled).toFloat()
        } else if (!isDragging) glideTo(settled, 0f, 0f)
    }

    /** A finger touched down: stop any glide where it is, so you can flick past a room or change your mind. */
    fun catch() {
        if (!isGliding) return
        glide?.cancel()
        glide = null
        val near = PlaneMap.nearest(layout, x, y)
        if (near != settled) commit(near)
        leaving = null
    }

    /** The finger moved past the slop: the camera follows it from here, in any direction. */
    fun beginDrag() {
        catch()
        dragging = true
        rawX = x
        rawY = y
        halfwayRoom = settled
        moving = true
    }

    /** Moves the camera with the finger by ([dx], [dy]) px (finger right/down = camera left/up). */
    fun dragBy(dx: Float, dy: Float) {
        if (!dragging || width <= 1f || height <= 1f) return
        rawX -= dx / width
        rawY -= dy / height
        val (sx, sy) = FreeMove.show(layout, settled, rawX, rawY, width, height, density)
        x = sx
        y = sy
        val near = PlaneMap.nearest(layout, x, y)
        heading = near.takeIf { it != settled } ?: aimed()
        if (near != halfwayRoom) {
            halfwayRoom = near
            onHalfway()
        }
    }

    /** The room the drag points at (so it's built before it slides in), or null. */
    private fun aimed(): Room? {
        val ox = x - layout.col(settled)
        val oy = y - layout.row(settled)
        if (kotlin.math.hypot(ox, oy) < 0.02f) return null
        return FreeMove.target(layout, settled, layout.col(settled) + ox * 10f, layout.row(settled) + oy * 10f, 0f, 0f, width, height, density)
            .takeIf { it != settled }
    }

    /** Finger lifted with velocity ([vx], [vy]) px/s (finger right/down positive). */
    fun release(vx: Float, vy: Float) {
        if (!dragging) { settleNearest(); return }
        dragging = false
        val rvx = if (width > 1f) -vx / width else 0f
        val rvy = if (height > 1f) -vy / height else 0f
        val target = FreeMove.target(layout, settled, x, y, rvx, rvy, width, height, density)
        glideTo(target, rvx, rvy)
    }

    /** The gesture ended without a drag (a child scrolled instead): make sure the camera isn't left between rooms. */
    fun settleNearest() {
        dragging = false
        if (atRest) { moving = false; return }
        glideTo(PlaneMap.nearest(layout, x, y), 0f, 0f)
    }

    /** Two fingers went down: any drag stops, and the pinch takes over the zoom. */
    fun beginPinch() {
        if (dragging) {
            dragging = false
            glideTo(settled, 0f, 0f)
        }
        overviewJob?.cancel()
        pinchStart = overview
    }

    /** [scale] is how far the fingers have pinched since they went down (below 1 = together = zoom out). */
    fun pinchTo(scale: Float) {
        overview = (pinchStart + (1f - scale) * 2.2f).coerceIn(0f, 1f)
        val on = overview > 0.001f
        if (on && !overviewOn) {
            overviewOn = true
            onHalfway()
        }
    }

    /** Fingers lifted: past about 40% the view opens fully, otherwise it closes. */
    fun endPinch() {
        if (overview > 0.4f) openOverview() else closeOverview()
    }

    fun openOverview() {
        if (!overviewOn) onHalfway()
        overviewOn = true
        animateOverview(1f)
    }

    /** Closes the zoomed-out view, floating into [room] (the room you were in, unless you tapped another). */
    fun closeOverview(room: Room = settled) {
        overviewOn = false
        if (moved != null) drop() else animateEdit(0f)
        if (room != settled || !atRest) glideTo(room, 0f, 0f)
        animateOverview(0f)
    }

    // --- Moving rooms in the zoomed-out view ---

    /** A long-press on a bubble in the zoomed-out view picks it up, right where you hold it (Home stays where it is). */
    fun pickUp(room: Room, at: Offset): Boolean {
        if (!overviewOn || room == Room.Home || !layout.has(room)) return false
        val v = view
        val center = center(room, v) + Offset(width / 2f, height / 2f)
        grab = (at - center) / v.zoom
        finger = at
        moved = room
        onTop = room
        onHalfway()
        animateEdit(1f)
        animateLift(1f)
        return true
    }

    fun moveTo(at: Offset) {
        val room = moved ?: return
        finger = at
        // The room on the spot you're over makes way before you let go.
        val next = layout.move(room, hovered()) ?: layout
        if (next != showing) {
            rearrange(next)
            onHalfway()
        }
    }

    /** The spot under the bubble you're holding. */
    fun hovered(): Cell = movedAt.let { Bubbles.cellAt(it.x, it.y, view, width, height) }

    /** Let go of the room you're moving: it glides onto the spot it's over (and swaps with what was there). */
    fun drop() {
        val room = moved ?: return
        val next = layout.move(room, hovered()) ?: layout
        val v = view
        val held = movedAt.let { Bubbles.spotAt(it.x, it.y, v, width, height) }
        val changed = next != layout
        rearrange(next, held = room to Offset(held.first, held.second)) {
            moved = null
            layout = next
        }
        if (changed) {
            onLayoutChange(next)
            onHalfway()
        }
        animateEdit(0f)
        animateLift(0f)
    }

    /** Sends every bubble from where it is now to its spot on [next]. */
    private fun rearrange(next: RoomLayout, held: Pair<Room, Offset>? = null, change: () -> Unit = {}) {
        val now = layout.rooms.associateWith { spot(it) }
        val frameNow = frame()
        arrangeJob?.cancel()
        change()
        from = if (held != null) now + held else now
        fromFrame = frameNow
        showing = next
        if (animationsOff) {
            arrange = 1f
            return
        }
        arrange = 0f
        val spec = spring<Float>(dampingRatio = 0.82f, stiffness = 320f)
        arrangeJob = scope.launch { animate(0f, 1f, 0f, spec) { v, _ -> arrange = v } }
    }

    private fun animateLift(target: Float) {
        liftJob?.cancel()
        if (animationsOff) {
            lift = target
            if (target == 0f) onTop = null
            return
        }
        liftJob = scope.launch {
            animate(lift, target, 0f, spring(dampingRatio = 0.75f, stiffness = 420f)) { v, _ -> lift = v }
            if (target == 0f) onTop = null
        }
    }

    private fun animateEdit(target: Float) {
        editJob?.cancel()
        if (animationsOff) { edit = target; return }
        val spec = spring<Float>(dampingRatio = 0.85f, stiffness = 300f)
        editJob = scope.launch { animate(edit, target, 0f, spec) { v, _ -> edit = v } }
    }

    private fun animateOverview(target: Float) {
        overviewJob?.cancel()
        if (animationsOff) {
            overview = target
            return
        }
        val spec = spring<Float>(dampingRatio = 0.8f, stiffness = 260f)
        overviewJob = scope.launch { animate(overview, target, 0f, spec) { v, _ -> overview = v } }
    }

    /** Home press, Back, a card that opens To-do: fly straight there. */
    fun flyTo(room: Room) {
        if (!layout.has(room)) return
        if (overviewOn || overview > 0f) { closeOverview(room); return }
        if (room == settled && atRest) return
        dragging = false
        glideTo(room, 0f, 0f)
    }

    /** Predictive back: the camera leans toward [target] as your thumb moves, so you can peek and cancel. */
    fun peek(target: Room, progress: Float) {
        if (isGliding) return
        heading = target
        moving = true
        val lean = 0.3f * progress.coerceIn(0f, 1f)
        x = layout.col(settled) + (layout.col(target) - layout.col(settled)) * lean
        y = layout.row(settled) + (layout.row(target) - layout.row(settled)) * lean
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
        val tx = layout.col(target).toFloat()
        val ty = layout.row(target).toFloat()
        if (animationsOff) {
            x = tx
            y = ty
            heading = null
            leaving = null
            glide = null
            moving = false
            return
        }
        moving = true
        val spec = spring<Float>(dampingRatio = Snap.DAMPING, stiffness = stiffness)
        glide = scope.launch {
            val jx = launch { animate(x, tx, vx, spec) { v, _ -> x = v } }
            val jy = launch { animate(y, ty, vy, spec) { v, _ -> y = v } }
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
            if (source != NestedScrollSource.UserInput || !dragging) return Offset.Zero
            dragBy(available.x, available.y)
            return available
        }

        override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
            if (source != NestedScrollSource.UserInput) return Offset.Zero
            if (!dragging) {
                // Only what the list couldn't use, and only when that's most of the movement: a list that's
                // scrolling (with a little sideways wobble) keeps the drag.
                val left = kotlin.math.hypot(available.x, available.y)
                if (left <= 0.5f || left <= kotlin.math.hypot(consumed.x, consumed.y)) return Offset.Zero
                beginDrag()
            }
            dragBy(available.x, available.y)
            return available
        }

        override suspend fun onPreFling(available: Velocity): Velocity {
            if (!dragging) return Velocity.Zero
            release(available.x, available.y)
            return available
        }
    }
}
