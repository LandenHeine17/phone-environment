package dev.landen.env.home

import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.runtime.Composable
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
    return this.pointerInput(onSwipeUp, onSwipeDown, onSwipeLeft, onSwipeRight) {
        var total = Offset.Zero
        detectDragGestures(
            onDragStart = { total = Offset.Zero },
            onDragCancel = { total = Offset.Zero },
            onDragEnd = {
                val (dx, dy) = total
                if (abs(dy) >= abs(dx)) {
                    if (dy < -threshold) onSwipeUp?.invoke()
                    else if (dy > threshold) onSwipeDown?.invoke()
                } else {
                    if (dx > threshold) onSwipeRight?.invoke()
                    else if (dx < -threshold) onSwipeLeft?.invoke()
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
