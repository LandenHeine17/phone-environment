package dev.landen.env.plane

import android.provider.Settings
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.runtime.derivedStateOf
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import kotlinx.coroutines.flow.collectLatest
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.systemGestures
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import dev.landen.env.core.ui.LocalGlassRooms
import dev.landen.env.looks.ScreenPicture
import dev.landen.env.looks.WithPicture
import dev.landen.env.looks.drawPicture
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import kotlin.math.abs

@Composable
fun rememberPlaneCamera(start: Room = Room.Home, layout: RoomLayout = RoomLayout.DEFAULT): PlaneCamera {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val camera = remember { PlaneCamera(scope, start, layout) }
    LaunchedEffect(layout) { camera.useLayout(layout) }
    LaunchedEffect(Unit) {
        camera.animationsOff = runCatching {
            Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
        }.getOrDefault(false)
    }
    // The bubbles' clock: ticks every frame while the camera moves, stops (and costs nothing) at rest.
    LaunchedEffect(camera) {
        snapshotFlow { camera.moving || camera.overview > 0.001f }.collectLatest { moving ->
            if (!moving) return@collectLatest
            var last = withFrameNanos { it }
            while (true) {
                val now = withFrameNanos { it }
                camera.seconds += (now - last) / 1_000_000_000f
                last = now
            }
        }
    }
    // The zoomed-out view gets its rooms one per frame; until then a room is an empty bubble with its name.
    LaunchedEffect(camera) {
        snapshotFlow { camera.overview > 0.001f }.collectLatest { open ->
            if (!open) return@collectLatest camera.forgetBuilt()
            // A room added while it's open comes too.
            snapshotFlow { camera.layout }.collectLatest { do withFrameNanos {} while (camera.buildNext()) }
        }
    }
    return camera
}

/**
 * The whole map, as bubbles floating in space. [background] is the space behind everything (it
 * leaves a window where the Home bubble is, so your wallpaper shows there and nowhere else). Each
 * room is a bubble: Home fills the screen at rest, the other rooms float with a little space around
 * them. While you move, the camera pulls back so the rooms shrink into rounded bubbles that drift
 * and bob, and the one you're heading for swells to fill the screen as you arrive.
 *
 * Only Home, the room you're on and the room you're heading to are built; any other bubble that
 * drifts into view is drawn as an empty bubble with its name. Zoomed out they're built one by one.
 *
 * Drags start only inside the safe area: Samsung's shade (top), the gesture bar (bottom) and the
 * back-gesture strips (sides) stay Android's.
 */
@Composable
fun HomePlane(
    camera: PlaneCamera,
    accent: Color,
    modifier: Modifier = Modifier,
    background: @Composable BoxScope.() -> Unit = {},
    overlay: @Composable BoxScope.() -> Unit = {},
    onEditRooms: () -> Unit = {},
    /** The picture behind a room other than Home, or null for dark glass. */
    picture: @Composable (Room) -> ScreenPicture? = { null },
    room: @Composable (Room) -> Unit,
) {
    val density = LocalDensity.current
    val dir = LocalLayoutDirection.current
    val gestures = WindowInsets.systemGestures
    val status = WindowInsets.statusBars
    val edges by rememberUpdatedState(
        Edges(
            top = maxOf(status.getTop(density), gestures.getTop(density)).toFloat(),
            bottom = gestures.getBottom(density).toFloat(),
            left = gestures.getLeft(density, dir).toFloat(),
            right = gestures.getRight(density, dir).toFloat(),
        ),
    )
    camera.density = density.density
    val slop = with(density) { Snap.SLOP_DP.dp.toPx() }
    val glass = MaterialTheme.colorScheme.surface

    Box(
        modifier
            .fillMaxSize()
            .onSizeChanged {
                camera.width = it.width.toFloat()
                camera.height = it.height.toFloat()
            }
            .nestedScroll(camera.nestedScroll)
            .pointerInput(camera) { pinches(camera) }
            .pointerInput(camera, slop) { planeDrags(camera, slop) { edges } },
    ) {
        background()
        EmptyBubbles(camera, accent, glass)
        val composed = camera.composed
        for (r in camera.layout.rooms) {
            if (r !in composed) continue
            key(r) {
                val isHome = r == Room.Home
                val behind = if (isHome) null else picture(r)
                Box(
                    Modifier
                        .fillMaxSize()
                        .zIndex(if (camera.onTop == r) 1f else 0f)
                        .then(if (isHome) Modifier else Modifier.roomMargins())
                        .graphicsLayer {
                            val v = camera.view
                            // A room you're moving lifts a little and stops bobbing, and settles back when you let go.
                            val lift = if (camera.onTop == r) camera.lift else 0f
                            // Offsets are between room centers, so each room keeps its own layout at rest.
                            val at = camera.center(r, v)
                            val (bx, by) = Bubbles.bob(r, camera.seconds, v.sway * (1f - lift).coerceIn(0f, 1f))
                            translationX = at.x + bx.dp.toPx()
                            translationY = at.y + by.dp.toPx()
                            scaleX = v.zoom * (1f + 0.12f * lift)
                            scaleY = scaleX
                            alpha = Bubbles.alpha(r, camera.layout, camera.x, camera.y, v.overview)
                            shape = RoundedCornerShape(Bubbles.radiusDp(r, v.bubble).dp.toPx())
                            clip = true
                        }
                        // Glass, but solid while you carry it, so the rooms below don't show through.
                        .then(if (isHome) Modifier else Modifier.drawBehind {
                            val carried = if (camera.onTop == r) camera.lift.coerceIn(0f, 1f) else 0f
                            if (behind == null) drawRect(glass.copy(alpha = 0.86f + 0.14f * carried))
                            else {
                                if (behind.isWallpaper) drawRect(glass.copy(alpha = carried))
                                drawPicture(behind)
                            }
                        })
                        .drawWithContent {
                            drawContent()
                            drawRim(camera, r, accent)
                        },
                ) {
                    CompositionLocalProvider(LocalGlassRooms provides true) { WithPicture(behind) { room(r) } }
                }
            }
        }
        Overview(camera, onEditRooms)
        overlay()
    }
}

/**
 * The zoomed-out view of every bubble: names under each one, and a tap on a bubble floats you
 * into it (a tap between bubbles goes back to where you were). Long-press a bubble and drag it to
 * move that room: the empty spots around the map show while you hold it, and letting go swaps it
 * with whatever is there. Home stays in the middle. Touches stop here, so nothing inside the little
 * rooms gets pressed by accident.
 */
@Composable
private fun BoxScope.Overview(camera: PlaneCamera, onEditRooms: () -> Unit) {
    val showing by remember { derivedStateOf { camera.overview > 0.01f } }
    if (!showing) return
    val measurer = rememberTextMeasurer()
    val label = MaterialTheme.typography.titleMedium.copy(color = Color.White, fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold)
    val hint = MaterialTheme.typography.bodyMedium.copy(color = Color.White.copy(alpha = 0.8f))
    fun hit(p: Offset, w: Float, h: Float): Room? {
        val v = camera.view
        return camera.layout.rooms.firstOrNull { r ->
            val at = camera.center(r, v)
            abs(p.x - w / 2f - at.x) < w * v.zoom * 0.55f && abs(p.y - h / 2f - at.y) < h * v.zoom * 0.55f
        }
    }
    Canvas(
        Modifier
            .matchParentSize()
            .pointerInput(camera) {
                detectTapGestures(onLongPress = { }) { p ->
                    camera.closeOverview(hit(p, size.width.toFloat(), size.height.toFloat()) ?: camera.settled)
                }
            }
            .pointerInput(camera) {
                detectDragGesturesAfterLongPress(
                    onDragStart = { p ->
                        val r = hit(p, size.width.toFloat(), size.height.toFloat())
                        if (r != null) camera.pickUp(r, p)
                    },
                    onDrag = { change, _ ->
                        change.consume()
                        camera.moveTo(change.position)
                    },
                    onDragEnd = { camera.drop() },
                    onDragCancel = { camera.drop() },
                )
            },
    ) {
        val v = camera.view
        val a = ((v.overview - 0.5f) * 2f).coerceIn(0f, 1f)
        if (a <= 0f) return@Canvas
        // While you hold a room, the free spots show as dashed outlines you can drop it into.
        val e = camera.edit
        if (e > 0.01f) {
            val dash = androidx.compose.ui.graphics.PathEffect.dashPathEffect(floatArrayOf(10.dp.toPx(), 8.dp.toPx()))
            val target = if (camera.moved != null) camera.hovered() else null
            for (c in RoomLayout.ALL_CELLS) {
                val taken = camera.layout.at(c)
                if (taken != null && taken != camera.moved) continue
                val (ox, oy) = Bubbles.offset(c.col.toFloat(), c.row.toFloat(), v, size.width, size.height)
                val w = size.width * v.zoom
                val h = size.height * v.zoom
                val cx = size.width / 2f + ox
                val cy = size.height / 2f + oy
                if (cx + w / 2f < 0f || cx - w / 2f > size.width || cy + h / 2f < 0f || cy - h / 2f > size.height) continue
                val on = c == target
                drawRoundRect(
                    color = Color.White.copy(alpha = (if (on) 0.85f else 0.35f) * e * a),
                    topLeft = Offset(cx - w / 2f, cy - h / 2f),
                    size = Size(w, h),
                    cornerRadius = CornerRadius(Bubbles.FLIGHT_RADIUS_DP.dp.toPx() * v.zoom),
                    style = Stroke(width = (if (on) 2.5f else 1.5f).dp.toPx(), pathEffect = dash),
                )
            }
        }
        for (r in camera.layout.rooms) {
            // The room you're holding has no name under it; it comes back as the bubble settles.
            val seen = if (r == camera.onTop) (1f - camera.lift).coerceIn(0f, 1f) else 1f
            if (seen <= 0.01f) continue
            val (ox, oy) = camera.center(r, v)
            val (bx, by) = Bubbles.bob(r, camera.seconds, v.sway)
            val text = measurer.measure(r.title, label)
            val cx = size.width / 2f + ox + bx.dp.toPx()
            val bottom = size.height / 2f + oy + by.dp.toPx() + size.height * v.zoom / 2f
            // The names shrink with the bubbles, so they stay clear of the row below. A dot marks the room you're in.
            val small = 1f - 0.4f * e.coerceIn(0f, 1f)
            val gap = 5.dp.toPx() * small * small
            val dot = if (r == camera.settled) 10.dp.toPx() else 0f
            scale(small, small, pivot = Offset(cx, bottom + gap)) {
                drawText(text, topLeft = Offset(cx - text.size.width / 2f + dot / 2f, bottom + gap), alpha = a * seen)
                if (dot > 0f) {
                    drawCircle(Color.White.copy(alpha = 0.9f * a * seen), radius = 3.dp.toPx(), center = Offset(cx - text.size.width / 2f - dot / 2f, bottom + gap + text.size.height / 2f))
                }
            }
        }
        val tip = measurer.measure(if (camera.moved != null) "Let go on a spot to move it there" else "Hold a bubble and drag to move it", hint)
        drawText(tip, topLeft = Offset(size.width / 2f - tip.size.width / 2f, size.height - tip.size.height - 64.dp.toPx()), alpha = a)
    }
    // "Rooms" opens Settings → Rooms, to add Notes or Apps (or take them away).
    val alphaNow by remember { derivedStateOf { ((camera.overview - 0.5f) * 2f).coerceIn(0f, 1f) } }
    androidx.compose.material3.TextButton(
        onClick = onEditRooms,
        modifier = Modifier
            .align(androidx.compose.ui.Alignment.BottomCenter)
            .windowInsetsPadding(WindowInsets.navigationBars)
            .padding(bottom = 8.dp)
            .graphicsLayer { alpha = alphaNow },
    ) { androidx.compose.material3.Text("Add or remove rooms", color = Color.White) }
}

/**
 * Pinch anywhere to zoom out to every bubble (and pinch apart to zoom back in). Watches before
 * the rooms do, so a pinch inside a list zooms instead of scrolling.
 */
private suspend fun androidx.compose.ui.input.pointer.PointerInputScope.pinches(camera: PlaneCamera) {
    awaitEachGesture {
        awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
        var pinching = false
        var scale = 1f
        while (true) {
            val event = awaitPointerEvent(PointerEventPass.Initial)
            if (event.changes.none { it.pressed }) break
            if (event.changes.count { it.pressed } >= 2) {
                if (!pinching) {
                    pinching = true
                    camera.beginPinch()
                }
                scale *= event.calculateZoom()
                camera.pinchTo(scale)
                event.changes.forEach { if (it.positionChanged()) it.consume() }
            }
        }
        if (pinching) camera.endPinch()
    }
}

/** Rooms other than Home float with a little open space around them, below the status bar. */
@Composable
private fun Modifier.roomMargins(): Modifier = this
    .windowInsetsPadding(roomInsets())
    .padding(horizontal = ROOM_SIDE, vertical = ROOM_TOP)

@Composable
internal fun roomInsets(): WindowInsets = WindowInsets.statusBars.union(WindowInsets.navigationBars).union(WindowInsets.displayCutout)
internal val ROOM_SIDE = 8.dp
internal val ROOM_TOP = 6.dp

/** A thin rim of light around a bubble: brighter on top, a touch of the mode's color at the bottom. */
private fun DrawScope.drawRim(camera: PlaneCamera, r: Room, accent: Color) {
    val b = camera.view.bubble
    val strength = if (r == Room.Home) b else 0.55f + 0.45f * b
    if (strength <= 0.01f) return
    val radius = Bubbles.radiusDp(r, b).dp.toPx()
    val stroke = (1.2f + 0.8f * b).dp.toPx()
    drawRoundRect(
        brush = Brush.verticalGradient(
            0f to Color.White.copy(alpha = 0.30f * strength),
            0.45f to Color.White.copy(alpha = 0.06f * strength),
            1f to accent.copy(alpha = 0.40f * strength),
        ),
        topLeft = Offset(stroke / 2f, stroke / 2f),
        size = Size(size.width - stroke, size.height - stroke),
        cornerRadius = CornerRadius(radius, radius),
        style = Stroke(stroke),
    )
}

/**
 * Bubbles for rooms that aren't built right now but drift into view while the camera is pulled
 * back: same size and glass as a real room, with the room's name, so the map reads as one space.
 */
@Composable
private fun EmptyBubbles(camera: PlaneCamera, accent: Color, glass: Color) {
    val measurer = rememberTextMeasurer()
    val label = MaterialTheme.typography.titleLarge.copy(color = Color.White.copy(alpha = 0.85f))
    Canvas(Modifier.fillMaxSize()) {
        val v = camera.view
        if (v.bubble <= 0.01f) return@Canvas
        val composed = camera.composed
        val z = v.zoom
        val b = v.bubble
        val margin = 8.dp.toPx()
        for (r in camera.layout.rooms) {
            if (r in composed) continue
            if (!Bubbles.onScreen(r, camera.layout, v, size.width, size.height)) continue
            val (ox, oy) = Bubbles.offset(r, camera.layout, v, size.width, size.height)
            val (bx, by) = Bubbles.bob(r, camera.seconds, v.sway)
            val w = (size.width - 2 * margin) * z
            val h = (size.height - 2 * margin) * z
            val cx = size.width / 2f + ox + bx.dp.toPx()
            val cy = size.height / 2f + oy + by.dp.toPx()
            val radius = Bubbles.radiusDp(r, b).dp.toPx() * z
            val a = Bubbles.alpha(r, camera.layout, camera.x, camera.y, v.overview) * b
            val topLeft = Offset(cx - w / 2f, cy - h / 2f)
            drawRoundRect(glass.copy(alpha = 0.7f * a), topLeft, Size(w, h), CornerRadius(radius, radius))
            drawRoundRect(
                brush = Brush.verticalGradient(
                    0f to Color.White.copy(alpha = 0.26f * a),
                    1f to accent.copy(alpha = 0.32f * a),
                    startY = topLeft.y,
                    endY = topLeft.y + h,
                ),
                topLeft = topLeft,
                size = Size(w, h),
                cornerRadius = CornerRadius(radius, radius),
                style = Stroke(1.5.dp.toPx()),
            )
            val text = measurer.measure(r.title, label)
            drawText(
                text,
                topLeft = Offset(cx - text.size.width / 2f, cy - text.size.height / 2f),
                alpha = a,
            )
        }
    }
}

private data class Edges(val top: Float, val bottom: Float, val left: Float, val right: Float)

/**
 * Drags on parts of a room that don't scroll. Runs after the room's own handlers, so a list that
 * scrolls, a card that swipes away or a text field that selects keeps its drag; only an unclaimed
 * drag moves the camera. Once the finger passes the slop the camera follows it in any direction,
 * diagonals included, and glides to the room you were heading for when you let go.
 */
private suspend fun androidx.compose.ui.input.pointer.PointerInputScope.planeDrags(
    camera: PlaneCamera,
    slop: Float,
    edges: () -> Edges,
) {
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Main)
        // In the zoomed-out view a tap picks a bubble and a long-press moves one; drags don't move the camera.
        if (camera.overviewOn || camera.overview > 0.01f) return@awaitEachGesture
        val e = edges()
        val p = down.position
        val inSafeArea = p.y > e.top && p.y < size.height - e.bottom && p.x > e.left && p.x < size.width - e.right
        if (!inSafeArea) return@awaitEachGesture
        camera.catch()
        val tracker = VelocityTracker()
        tracker.addPosition(down.uptimeMillis, down.position)
        var started = false
        var total = Offset.Zero
        var claimedByChild = false
        while (true) {
            val event = awaitPointerEvent(PointerEventPass.Main)
            val change = event.changes.firstOrNull { it.id == down.id } ?: break
            if (!change.pressed) {
                val v = tracker.calculateVelocity()
                if (started) camera.release(v.x, v.y) else if (!camera.isDragging) camera.settleNearest()
                break
            }
            tracker.addPosition(change.uptimeMillis, change.position)
            if (!started) {
                if (change.isConsumed || claimedByChild) {
                    // A list, swipeable card or text field took this drag.
                    claimedByChild = true
                    continue
                }
                total += change.positionChange()
                if (total.getDistance() >= slop) {
                    started = true
                    camera.beginDrag()
                    camera.dragBy(total.x, total.y)
                    change.consume()
                }
            } else {
                val d = change.positionChange()
                camera.dragBy(d.x, d.y)
                change.consume()
            }
        }
    }
}
