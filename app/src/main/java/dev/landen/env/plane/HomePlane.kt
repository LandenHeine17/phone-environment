package dev.landen.env.plane

import android.provider.Settings
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.runtime.derivedStateOf
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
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
import kotlin.math.abs

@Composable
fun rememberPlaneCamera(start: Room = Room.Home): PlaneCamera {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val camera = remember { PlaneCamera(scope, start) }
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
 * drifts into view is drawn as an empty bubble with its name.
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
        for (r in Room.entries) {
            if (r !in composed) continue
            key(r) {
                val isHome = r == Room.Home
                Box(
                    Modifier
                        .fillMaxSize()
                        .then(if (isHome) Modifier else Modifier.roomMargins())
                        .graphicsLayer {
                            val v = camera.view
                            // Offsets are between room centers, so each room keeps its own layout at rest.
                            val (ox, oy) = Bubbles.offset(r, v, camera.width, camera.height)
                            val (bx, by) = Bubbles.bob(r, camera.seconds, v.bubble)
                            translationX = ox + bx.dp.toPx()
                            translationY = oy + by.dp.toPx()
                            scaleX = v.zoom
                            scaleY = v.zoom
                            alpha = Bubbles.alpha(r, camera.x, camera.y, v.overview)
                            shape = RoundedCornerShape(Bubbles.radiusDp(r, v.bubble).dp.toPx())
                            clip = true
                        }
                        .then(if (isHome) Modifier else Modifier.background(glass.copy(alpha = 0.86f)))
                        .drawWithContent {
                            drawContent()
                            drawRim(camera, r, accent)
                        },
                ) {
                    CompositionLocalProvider(LocalGlassRooms provides true) { room(r) }
                }
            }
        }
        Overview(camera)
        overlay()
    }
}

/**
 * The zoomed-out view of every bubble: names under each one, and a tap on a bubble floats you
 * into it (a tap between bubbles goes back to where you were). Touches stop here, so nothing
 * inside the little rooms gets pressed by accident.
 */
@Composable
private fun BoxScope.Overview(camera: PlaneCamera) {
    val showing by remember { derivedStateOf { camera.overview > 0.01f } }
    if (!showing) return
    val measurer = rememberTextMeasurer()
    val label = MaterialTheme.typography.titleMedium.copy(color = Color.White, fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold)
    Canvas(
        Modifier
            .matchParentSize()
            .pointerInput(camera) {
                detectTapGestures { p ->
                    val v = camera.view
                    val room = Bubbles.roomAt(p.x, p.y, v, size.width.toFloat(), size.height.toFloat())
                    val (ox, oy) = Bubbles.offset(room, v, size.width.toFloat(), size.height.toFloat())
                    val inside = abs(p.x - size.width / 2f - ox) < size.width * v.zoom * 0.6f &&
                        abs(p.y - size.height / 2f - oy) < size.height * v.zoom * 0.6f
                    camera.closeOverview(if (inside) room else camera.settled)
                }
            },
    ) {
        val v = camera.view
        val a = ((v.overview - 0.5f) * 2f).coerceIn(0f, 1f)
        if (a <= 0f) return@Canvas
        for (r in Room.entries) {
            val (ox, oy) = Bubbles.offset(r, v, size.width, size.height)
            val (bx, by) = Bubbles.bob(r, camera.seconds, v.bubble)
            val text = measurer.measure(r.title, label)
            val cx = size.width / 2f + ox + bx.dp.toPx()
            val bottom = size.height / 2f + oy + by.dp.toPx() + size.height * v.zoom / 2f
            drawText(text, topLeft = Offset(cx - text.size.width / 2f, bottom + 6.dp.toPx()), alpha = a)
            if (r == camera.settled) {
                drawCircle(Color.White.copy(alpha = 0.9f * a), radius = 3.dp.toPx(), center = Offset(cx, bottom + 6.dp.toPx() + text.size.height + 6.dp.toPx()))
            }
        }
    }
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
    .windowInsetsPadding(WindowInsets.statusBars.union(WindowInsets.navigationBars).union(WindowInsets.displayCutout))
    .padding(horizontal = 8.dp, vertical = 6.dp)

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
        for (r in Room.entries) {
            if (r in composed) continue
            if (!Bubbles.onScreen(r, v, size.width, size.height)) continue
            val (ox, oy) = Bubbles.offset(r, v, size.width, size.height)
            val (bx, by) = Bubbles.bob(r, camera.seconds, b)
            val w = (size.width - 2 * margin) * z
            val h = (size.height - 2 * margin) * z
            val cx = size.width / 2f + ox + bx.dp.toPx()
            val cy = size.height / 2f + oy + by.dp.toPx()
            val radius = Bubbles.radiusDp(r, b).dp.toPx() * z
            val a = Bubbles.alpha(r, camera.x, camera.y) * b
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
 * drag moves the camera. The start of the drag picks its direction: straight unless the swipe is
 * clearly diagonal and a room sits diagonally across (see [PlaneMap.pickDrag]).
 */
private suspend fun androidx.compose.ui.input.pointer.PointerInputScope.planeDrags(
    camera: PlaneCamera,
    slop: Float,
    edges: () -> Edges,
) {
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Main)
        // In the zoomed-out view a tap picks a bubble; drags don't move the camera.
        if (camera.overviewOn || camera.overview > 0.01f) return@awaitEachGesture
        val e = edges()
        val p = down.position
        val inSafeArea = p.y > e.top && p.y < size.height - e.bottom && p.x > e.left && p.x < size.width - e.right
        if (!inSafeArea) return@awaitEachGesture
        camera.catch()
        val tracker = VelocityTracker()
        tracker.addPosition(down.uptimeMillis, down.position)
        var pick = DragPick.Undecided
        var total = Offset.Zero
        var claimedByChild = false
        while (true) {
            val event = awaitPointerEvent(PointerEventPass.Main)
            val change = event.changes.firstOrNull { it.id == down.id } ?: break
            if (!change.pressed) {
                val v = tracker.calculateVelocity()
                when (pick) {
                    DragPick.Horizontal -> camera.release(v.x)
                    DragPick.Vertical -> camera.release(v.y)
                    DragPick.Diagonal -> camera.releaseDiagonal(v.x, v.y)
                    DragPick.Undecided -> if (!camera.isDragging) camera.settleNearest()
                }
                break
            }
            tracker.addPosition(change.uptimeMillis, change.position)
            if (pick == DragPick.Undecided) {
                if (change.isConsumed || claimedByChild) {
                    // A list, swipeable card or text field took this drag.
                    claimedByChild = true
                    continue
                }
                total += change.positionChange()
                val hasDiagonal = PlaneMap.diagonalForFinger(camera.settled, total.x, total.y) != null
                pick = PlaneMap.pickDrag(total.x, total.y, slop, hasDiagonal)
                when (pick) {
                    DragPick.Horizontal -> { camera.beginDrag(Axis.Horizontal); camera.dragBy(total.x); change.consume() }
                    DragPick.Vertical -> { camera.beginDrag(Axis.Vertical); camera.dragBy(total.y); change.consume() }
                    DragPick.Diagonal -> {
                        camera.beginDiagonal(if (total.x > 0) 1 else -1, if (total.y > 0) 1 else -1)
                        camera.dragDiagonal(total.x, total.y)
                        change.consume()
                    }
                    DragPick.Undecided -> Unit
                }
            } else {
                val d = change.positionChange()
                when (pick) {
                    DragPick.Horizontal -> camera.dragBy(d.x)
                    DragPick.Vertical -> camera.dragBy(d.y)
                    DragPick.Diagonal -> camera.dragDiagonal(d.x, d.y)
                    DragPick.Undecided -> Unit
                }
                change.consume()
            }
        }
    }
}
