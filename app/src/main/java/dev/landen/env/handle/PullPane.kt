package dev.landen.env.handle

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

private val BAR = 30.dp

/**
 * The sheet that comes down from the top like Samsung's panel. It uncovers from the top, so the
 * newest notifications show first; its edge follows your finger, and it rests at a peek or full.
 * The bar at its bottom edge drags it further down or back up; tapping it opens all of it.
 *
 * @param following it was opened by a drag that's still going (else it opens all the way by itself).
 */
@Composable
fun PullPane(pull: StateFlow<FeedPull.State>, following: Boolean, onClosed: () -> Unit, content: @Composable () -> Unit) {
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val full = constraints.maxHeight.toFloat()
        val density = LocalDensity.current
        val scope = rememberCoroutineScope()
        val shown = remember { Animatable(0f) }
        // Where it rests; null while it moves.
        var stop by remember { mutableStateOf<FeedStop?>(null) }

        suspend fun settle(to: FeedStop, velocity: Float = 0f) {
            stop = null
            shown.animateTo(to.fraction * full, spring(dampingRatio = 0.9f, stiffness = 420f), initialVelocity = velocity)
            stop = to
            if (to == FeedStop.Closed) onClosed()
        }
        suspend fun letGo(velocity: Float) = settle(FeedStop.after(shown.value / full, velocity / density.density), velocity)

        LaunchedEffect(Unit) {
            if (!following) return@LaunchedEffect settle(FeedStop.Full)
            pull.collectLatest { s ->
                when (s) {
                    // A stiff spring: right behind your finger, and it catches up smoothly after opening.
                    is FeedPull.State.Dragging -> {
                        stop = null
                        shown.animateTo(s.y.coerceIn(0f, FeedStop.Full.fraction * full), spring(stiffness = 2_500f))
                    }
                    is FeedPull.State.LetGo -> {
                        // Let go before the first frame: start from where the finger was.
                        val at = s.y.coerceIn(0f, FeedStop.Full.fraction * full)
                        settle(FeedStop.after(at / full, s.velocity / density.density), s.velocity)
                    }
                    FeedPull.State.Idle -> Unit
                }
            }
        }
        BackHandler { scope.launch { settle(FeedStop.Closed) } }

        Box(
            Modifier
                .fillMaxSize()
                .graphicsLayer { alpha = (shown.value / (FeedStop.Peek.fraction * full)).coerceIn(0f, 1f) }
                .background(Color.Black.copy(alpha = 0.45f))
                .testTag("outside")
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { scope.launch { settle(FeedStop.Closed) } },
        )
        // At a peek the list is only as tall as what you see, so you can scroll all of it.
        val height = with(density) { (if (stop == FeedStop.Peek) FeedStop.Peek.fraction * full else FeedStop.Full.fraction * full).toDp() }
        Box(
            Modifier
                .fillMaxWidth()
                .height(height)
                .graphicsLayer {
                    clip = true
                    shape = Uncovered(shown.value, 32.dp.toPx())
                }
                .testTag("pane")
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {},
        ) {
            Box(Modifier.fillMaxSize().padding(bottom = BAR)) { content() }
            Box(
                Modifier
                    .offset { IntOffset(0, (shown.value - BAR.toPx()).roundToInt()) }
                    .fillMaxWidth()
                    .height(BAR)
                    .background(androidx.compose.material3.MaterialTheme.colorScheme.surface)
                    .testTag("bar")
                    .draggable(
                        rememberDraggableState { d ->
                            stop = null
                            scope.launch { shown.snapTo((shown.value + d).coerceIn(0f, FeedStop.Full.fraction * full)) }
                        },
                        Orientation.Vertical,
                        onDragStopped = { v -> letGo(v) },
                    )
                    .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClickLabel = "Show all of it") {
                        scope.launch { settle(if (stop == FeedStop.Full) FeedStop.Closed else FeedStop.Full) }
                    },
                contentAlignment = Alignment.Center,
            ) {
                Box(Modifier.size(width = 44.dp, height = 5.dp).clip(RoundedCornerShape(50)).background(Color.White.copy(alpha = 0.4f)))
            }
        }
    }
}

/** The top [height] pixels, with the bottom corners rounded. */
private class Uncovered(private val height: Float, private val radius: Float) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline {
        val r = CornerRadius(radius.coerceAtMost(height / 2))
        return Outline.Rounded(
            RoundRect(
                left = 0f, top = 0f, right = size.width, bottom = height.coerceIn(0f, size.height),
                topLeftCornerRadius = CornerRadius.Zero, topRightCornerRadius = CornerRadius.Zero, bottomRightCornerRadius = r, bottomLeftCornerRadius = r,
            ),
        )
    }
}
