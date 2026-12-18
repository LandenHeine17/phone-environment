package dev.landen.env.home

import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.unit.dp
import kotlin.math.abs

/**
 * Whole-screen swipes. A swipe counts once it travels about 80dp; the longer axis wins.
 * Gesture feel is your call, this is just a starting point.
 */
@Composable
fun Modifier.swipeGestures(
    onSwipeUp: (() -> Unit)? = null,
    onSwipeDown: (() -> Unit)? = null,
    onSwipeLeft: (() -> Unit)? = null,
    onSwipeRight: (() -> Unit)? = null,
): Modifier {
    val threshold = with(LocalDensity.current) { 80.dp.toPx() }
    // Latest callbacks without restarting the gesture detector on every recomposition.
    val up by rememberUpdatedState(onSwipeUp)
    val down by rememberUpdatedState(onSwipeDown)
    val left by rememberUpdatedState(onSwipeLeft)
    val right by rememberUpdatedState(onSwipeRight)
    return this.pointerInput(threshold) {
        var total = Offset.Zero
        detectDragGestures(
            onDragStart = { total = Offset.Zero },
            onDragCancel = { total = Offset.Zero },
            onDragEnd = {
                val (dx, dy) = total
                if (abs(dy) >= abs(dx)) {
                    if (dy < -threshold) up?.invoke()
                    else if (dy > threshold) down?.invoke()
                } else {
                    if (dx > threshold) right?.invoke()
                    else if (dx < -threshold) left?.invoke()
                }
                total = Offset.Zero
            },
            onDrag = { change, amount ->
                change.consume()
                total += amount
            },
        )
    }
}
