package dev.landen.env.alarms.ring

import dev.landen.env.alarms.Challenge.Kind

/**
 * Silence while you do a challenge. Opening one starts it, and everything that shows you're at it (a key, a
 * shake, a push-up, another code, a touch) keeps it going. Nothing for a while means you may have dozed off,
 * so the sound comes back, until you go on. Pure, tested. Times are any clock that only goes forward.
 */
class Hush {
    @Volatile private var open = false
    @Volatile private var until = 0L
    /** Each challenge's first silence, so closing and opening it again doesn't start another long one. */
    private val first = HashMap<String, Long>()

    /** A challenge came on the screen. [step] tells it apart from the alarm's others. */
    fun open(step: String, kind: Kind, now: Long) {
        open = true
        val end = first[step]
        until = if (end == null) (now + toStart(kind)).also { first[step] = it } else maxOf(end, now + AGAIN)
    }

    /** You did something that counts. */
    fun progress(kind: Kind, now: Long) = longer(now + toGoOn(kind))

    /** You touched the screen. */
    fun touch(now: Long) = longer(now + TOUCH)

    /** This one can't run: long enough to read why and pick math. */
    fun stuck(now: Long) { if (open) until = now + TOUCH }

    /** Back to the alarm's first screen. */
    fun close() { open = false; until = 0 }

    /** Another alarm, or this one all over again. */
    fun reset() { close(); first.clear() }

    fun quiet(now: Long): Boolean = open && now < until

    /** How long it stays silent if you do nothing, in ms. Null when no challenge is open. */
    fun left(now: Long): Long? = if (open) (until - now).coerceAtLeast(0) else null

    private fun longer(end: Long) { if (open) until = maxOf(until, end) }

    companion object {
        /** From opening it to the first thing you do. Walking to a code and leaning the phone somewhere take a while. */
        fun toStart(kind: Kind): Long = when (kind) {
            Kind.Math -> 60_000
            Kind.Shake -> 20_000
            Kind.Scan -> 120_000
            Kind.PushUps -> 60_000
        }

        /** From one thing you do to the next: a hard problem, a breather. */
        fun toGoOn(kind: Kind): Long = when (kind) {
            Kind.Math -> 60_000
            Kind.Shake -> 15_000
            Kind.Scan -> 30_000
            Kind.PushUps -> 45_000
        }

        const val TOUCH = 30_000L
        const val AGAIN = 20_000L
        /** The screen says so this long before the sound comes back. */
        const val WARN = 10_000L
    }
}
