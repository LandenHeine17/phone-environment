package dev.landen.env.handle

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Your finger on the strip. The strip and the Feed that comes down are two different windows, and
 * the strip keeps the touch, so it passes along where the finger is and how it let go.
 */
class FeedPull {
    sealed interface State {
        data object Idle : State
        /** [y] = how far down the screen the finger is, in pixels. */
        data class Dragging(val y: Float) : State
        /** [velocity] in pixels per second, down is positive. */
        data class LetGo(val y: Float, val velocity: Float) : State
    }

    private val _state = MutableStateFlow<State>(State.Idle)
    val state: StateFlow<State> = _state.asStateFlow()

    fun drag(y: Float) { _state.value = State.Dragging(y) }
    fun letGo(y: Float, velocity: Float) { _state.value = State.LetGo(y, velocity) }
}

/** Where the pulled-down Feed comes to rest. */
enum class FeedStop(val fraction: Float) {
    Closed(0f),
    /** The newest few, with the app still showing below. */
    Peek(0.42f),
    /** Nearly all of it: a bit of the app stays visible to tap back to. */
    Full(0.92f);

    companion object {
        private const val FLICK_DP = 700f

        /**
         * After letting go: a flick goes the way it was flicked (one stop at a time from a peek),
         * otherwise the nearest stop wins. Pure, tested.
         * @param shown how much of the screen is covered, 0..1.
         */
        fun after(shown: Float, velocityDp: Float): FeedStop = when {
            velocityDp > FLICK_DP -> if (shown < Peek.fraction * 0.5f) Peek else Full
            velocityDp < -FLICK_DP -> if (shown > (Peek.fraction + Full.fraction) / 2) Peek else Closed
            shown < Peek.fraction * 0.4f -> Closed
            shown < (Peek.fraction + Full.fraction) / 2 -> Peek
            else -> Full
        }
    }
}
