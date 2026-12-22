package dev.landen.env.plane

import android.provider.Settings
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
    return camera
}

/**
 * The whole map. [background] is fixed behind everything; each room is drawn at its spot minus the
 * camera. Only Home, the room you're on and the room you're heading to are built.
 *
 * Drags start only inside the safe area: Samsung's shade (top), the gesture bar (bottom) and the
 * back-gesture strips (sides) stay Android's.
 */
@Composable
fun HomePlane(
    camera: PlaneCamera,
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

    Box(
        modifier
            .fillMaxSize()
            .onSizeChanged {
                camera.width = it.width.toFloat()
                camera.height = it.height.toFloat()
            }
            .nestedScroll(camera.nestedScroll)
            .pointerInput(camera, slop) { planeDrags(camera, slop) { edges } },
    ) {
        background()
        val composed = camera.composed
        for (r in Room.entries) {
            if (r !in composed) continue
            key(r) {
                Box(
                    Modifier
                        .fillMaxSize()
                        .graphicsLayer {
                            val dx = r.col - camera.x
                            val dy = r.row - camera.y
                            translationX = dx * size.width
                            translationY = dy * size.height
                            // M11: the room you're leaving dims to 60% and shrinks to 96%; the one you're
                            // arriving at does the reverse.
                            val away = maxOf(abs(dx), abs(dy)).coerceAtMost(1f)
                            alpha = 1f - 0.4f * away
                            val scale = 1f - 0.04f * away
                            scaleX = scale
                            scaleY = scale
                        },
                ) {
                    CompositionLocalProvider(LocalGlassRooms provides true) { room(r) }
                }
            }
        }
        overlay()
    }
}

private data class Edges(val top: Float, val bottom: Float, val left: Float, val right: Float)

/**
 * Drags on parts of a room that don't scroll. Runs after the room's own handlers, so a list that
 * scrolls, a card that swipes away or a text field that selects keeps its drag; only an unclaimed
 * drag moves the camera. The first [slop] px pick the axis: no diagonals.
 */
private suspend fun androidx.compose.ui.input.pointer.PointerInputScope.planeDrags(
    camera: PlaneCamera,
    slop: Float,
    edges: () -> Edges,
) {
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Main)
        val e = edges()
        val p = down.position
        val inSafeArea = p.y > e.top && p.y < size.height - e.bottom && p.x > e.left && p.x < size.width - e.right
        if (!inSafeArea) return@awaitEachGesture
        camera.catch()
        val tracker = VelocityTracker()
        tracker.addPosition(down.uptimeMillis, down.position)
        var axis: Axis? = null
        var total = Offset.Zero
        var claimedByChild = false
        while (true) {
            val event = awaitPointerEvent(PointerEventPass.Main)
            val change = event.changes.firstOrNull { it.id == down.id } ?: break
            if (!change.pressed) {
                if (axis != null) {
                    val v = tracker.calculateVelocity()
                    camera.release(if (axis == Axis.Horizontal) v.x else v.y)
                } else if (!camera.isDragging) {
                    camera.settleNearest()
                }
                break
            }
            tracker.addPosition(change.uptimeMillis, change.position)
            if (axis == null) {
                if (change.isConsumed || claimedByChild) {
                    // A list, swipeable card or text field took this drag.
                    claimedByChild = true
                    continue
                }
                total += change.positionChange()
                if (abs(total.x) > slop || abs(total.y) > slop) {
                    axis = if (abs(total.x) > abs(total.y)) Axis.Horizontal else Axis.Vertical
                    camera.beginDrag(axis)
                    camera.dragBy(if (axis == Axis.Horizontal) total.x else total.y)
                    change.consume()
                }
            } else {
                val d = change.positionChange()
                camera.dragBy(if (axis == Axis.Horizontal) d.x else d.y)
                change.consume()
            }
        }
    }
}
