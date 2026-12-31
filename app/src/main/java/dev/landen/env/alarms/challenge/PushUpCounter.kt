package dev.landen.env.alarms.challenge

import kotlin.math.acos
import kotlin.math.exp
import kotlin.math.hypot

/** A point on the picture, right way up: x to the right, y down. */
data class Spot(val x: Float, val y: Float)

/** One arm as the camera sees it. [sure] is the least certain of the three, 0 to 1. */
data class Arm(val shoulder: Spot, val elbow: Spot, val wrist: Spot, val sure: Float) {
    val length: Float get() = dist(shoulder, elbow) + dist(elbow, wrist)
    /** 180 = straight. */
    val angle: Float get() {
        val ax = shoulder.x - elbow.x; val ay = shoulder.y - elbow.y
        val bx = wrist.x - elbow.x; val by = wrist.y - elbow.y
        val d = hypot(ax, ay) * hypot(bx, by)
        return if (d < 1e-3f) 180f else Math.toDegrees(acos(((ax * bx + ay * by) / d).coerceIn(-1f, 1f)).toDouble()).toFloat()
    }

    private fun dist(a: Spot, b: Spot) = hypot(a.x - b.x, a.y - b.y)
}

/**
 * Counts push-ups from where your shoulders, elbows and wrists are, seen from the side or from the front.
 * One counts when your arms go straight, then bend while your shoulders come down over hands that stay
 * put, then go straight again. Waving your arms or curling them moves the hands instead, so that doesn't
 * count. Pure Kotlin, tested with made-up bodies and with what the body tracker saw in real videos.
 */
class PushUpCounter {
    enum class Hint { NoBody, GetReady, Down, Up }

    var count = 0
        private set
    var hint = Hint.NoBody
        private set

    /** The longest your arm has looked lately: what "straight" is on this picture. */
    private var reach = 0f
    private var angle = 180f
    private var lift = 1f
    private var up = false
    private var down = false
    private var shoulderUp = 0f
    private var wristUp = 0f
    private var changed = 0L
    private var seen = 0L
    /** The last picture, with you in it or not. */
    private var looked = 0L
    private var smooth = false

    /** One picture. Returns true when it finished a push-up. */
    fun onArms(ms: Long, left: Arm?, right: Arm?): Boolean {
        // A slow phone looks less often. That's not you leaving the picture.
        val gone = ms - seen > LOST_MS && (looked > seen || ms - seen > SLOWEST_MS)
        looked = ms
        val arms = listOfNotNull(left, right).filter { it.sure >= SURE && it.length > 0 }
        if (arms.isEmpty()) {
            if (gone) { hint = Hint.NoBody; up = false; down = false; smooth = false }
            return false
        }
        val gap = (ms - seen).coerceIn(0, 60_000).toFloat()
        if (gone) { reach = 0f; smooth = false }
        seen = ms
        // From the side one arm hides the other: go by the surer one, unless both are clear.
        val best = arms.maxOf { it.sure }
        val use = arms.filter { it.sure >= best - 0.15f }
        fun avg(f: (Arm) -> Float) = use.map(f).average().toFloat()
        reach = maxOf(reach * exp(-gap / 40_000f), use.maxOf { it.length })
        val a = avg { it.angle }
        val shoulder = avg { it.shoulder.y }
        val wrist = avg { it.wrist.y }
        val l = (wrist - shoulder) / reach
        val fresh = 1 - exp(-gap / 120f) // by time, so a slow phone doesn't lag behind and a fast one doesn't jitter
        if (smooth) { angle += (a - angle) * fresh; lift += (l - lift) * fresh } else { angle = a; lift = l; smooth = true }

        val straight = angle > STRAIGHT && lift > HIGH
        val bent = angle < BENT || lift < LOW
        if (straight && !down) {
            // Follows you while you're up there, so shuffling into place doesn't matter.
            if (!up) changed = ms
            up = true
            shoulderUp = shoulder
            wristUp = wrist
            hint = Hint.Down
            return false
        }
        if (up && !down && bent) {
            val dropped = (shoulder - shoulderUp) / reach
            val handsMoved = kotlin.math.abs(wrist - wristUp) / reach
            if (dropped >= DROP && handsMoved <= dropped * 0.6f) {
                down = true
                changed = ms
                hint = Hint.Up
            } else if (handsMoved > dropped * 0.6f && handsMoved > DROP) {
                up = false // the hands came up, not the body down
                hint = Hint.GetReady
            }
            return false
        }
        if (down && straight) {
            down = false
            shoulderUp = shoulder
            wristUp = wrist
            hint = Hint.Down
            val quick = ms - changed < FASTEST_MS
            changed = ms
            if (quick) return false
            count++
            return true
        }
        if (!up) hint = Hint.GetReady
        return false
    }

    companion object {
        const val SURE = 0.5f
        const val STRAIGHT = 148f
        const val HIGH = 0.72f
        const val BENT = 118f
        const val LOW = 0.6f
        /** How far the shoulders come down, as a share of the arm. */
        const val DROP = 0.18f
        const val FASTEST_MS = 200L
        const val LOST_MS = 1_500L
        const val SLOWEST_MS = 6_000L
    }
}
