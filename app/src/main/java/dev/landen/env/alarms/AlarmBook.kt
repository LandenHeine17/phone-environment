package dev.landen.env.alarms

import org.json.JSONArray
import org.json.JSONObject
import java.time.ZoneId

/** An alarm that's ringing (or waiting for the one before it to be turned off). */
data class Ring(
    val id: Int,
    /** When it was due. */
    val due: Long,
    /** When this round started. */
    val since: Long,
    /** Snoozed this many times already. */
    val snoozes: Int = 0,
    /** Nobody reacted this many times: it goes quiet for a few minutes and rings again. */
    val rounds: Int = 0,
    /** "Ring it now": nothing about the alarm itself changes. */
    val test: Boolean = false,
)

/** Quiet until [until], then it rings again. */
data class Nap(val id: Int, val until: Long, val ring: Ring)

/** How often alarms rang and how that went, for Share status. Counts only. Trying one out doesn't count. */
data class AlarmTally(
    val rang: Int = 0,
    /** Turned off, and how many of those after a challenge. */
    val off: Int = 0,
    val challenges: Int = 0,
    val snoozed: Int = 0,
    /** Nobody turned it off in all its rounds, or the phone was off when it was due. */
    val missed: Int = 0,
    val lastRang: Long = 0,
    /** How long after its time the last one started, and the worst of all of them. */
    val lastLate: Long = 0,
    val mostLate: Long = 0,
    /** Something ended the process in the middle of ringing, and it started again. */
    val cutOff: Int = 0,
    val lastCutOff: Long = 0,
) {
    fun toJson(): JSONObject = JSONObject().put("rang", rang).put("off", off).put("challenges", challenges).put("snoozed", snoozed).put("missed", missed)
        .put("lastRang", lastRang).put("lastLate", lastLate).put("mostLate", mostLate)
        .put("cutOff", cutOff).put("lastCutOff", lastCutOff)

    companion object {
        fun fromJson(o: JSONObject?): AlarmTally = if (o == null) AlarmTally() else AlarmTally(
            o.optInt("rang"), o.optInt("off"), o.optInt("challenges"), o.optInt("snoozed"), o.optInt("missed"), o.optLong("lastRang"), o.optLong("lastLate"), o.optLong("mostLate"),
            o.optInt("cutOff"), o.optLong("lastCutOff"),
        )
    }
}

/** The phone was off when it should have rung, or nobody turned it off. */
data class Missed(val id: Int, val at: Long, val rang: Boolean)

/**
 * Everything about your alarms: what they are, when each rings next, which one is ringing or snoozed.
 * Every change is a function from one book to the next, with no Android in it, so what happens after a
 * restart, a time zone change or two alarms at once is unit tested.
 */
data class AlarmBook(
    val alarms: List<Alarm> = emptyList(),
    val codes: List<SavedCode> = emptyList(),
    /** What Android was asked to wake us for. */
    val armed: Map<Int, Occurrence> = emptyMap(),
    val naps: List<Nap> = emptyList(),
    val ringing: List<Ring> = emptyList(),
    val missed: List<Missed> = emptyList(),
    /** When each last started to ring. */
    val ranAt: Map<Int, Long> = emptyMap(),
    val tally: AlarmTally = AlarmTally(),
) {
    fun alarm(id: Int): Alarm? = alarms.firstOrNull { it.id == id }
    fun nap(id: Int): Nap? = naps.firstOrNull { it.id == id }
    fun isRinging(id: Int): Boolean = ringing.any { it.id == id }

    /** The next moment anything rings. */
    fun next(): Pair<Alarm, Long>? = (armed.mapNotNull { (id, o) -> alarm(id)?.let { it to o.at } } + naps.mapNotNull { n -> alarm(n.id)?.let { it to n.until } }).minByOrNull { it.second }

    fun nextId(): Int = (alarms.maxOfOrNull { it.id } ?: 0).coerceAtLeast(ranAt.keys.maxOrNull() ?: 0) + 1

    /** Adds or changes an alarm. Any snooze of it is over. [day] is for a one-time alarm on a day you named; without it, it's the next time that comes. */
    fun save(a: Alarm, now: Long, zone: ZoneId, day: Long? = null): AlarmBook {
        val named = day?.takeIf { AlarmTimes.moment(it, a.hour, a.minute, zone) > now }
        val ready = if (!a.repeats && a.on) a.copy(onceDay = named ?: AlarmTimes.onceDay(a.hour, a.minute, now, zone), skipDay = 0) else a
        val rest = if (alarm(a.id) != null) alarms.map { if (it.id == a.id) ready else it } else alarms + ready
        return forget(a.id).copy(alarms = rest).plan(now, zone)
    }

    fun delete(id: Int, now: Long, zone: ZoneId): AlarmBook =
        forget(id).copy(alarms = alarms.filter { it.id != id }, ringing = ringing.filter { it.id != id }, missed = missed.filter { it.id != id }).plan(now, zone)

    fun turn(id: Int, on: Boolean, now: Long, zone: ZoneId): AlarmBook = alarm(id)?.let { save(it.copy(on = on, skipDay = 0), now, zone) } ?: this

    /** Leaves out the next time only. Again = back on. */
    fun skipNext(id: Int, now: Long, zone: ZoneId): AlarmBook {
        val a = alarm(id)?.takeIf { it.repeats && it.on } ?: return this
        val today = AlarmTimes.day(now, zone)
        val day = if (a.skipDay >= today) 0 else AlarmTimes.next(a.copy(skipDay = 0), now, zone, ranAt[id] ?: 0)?.day ?: 0
        return copy(alarms = alarms.map { if (it.id == id) a.copy(skipDay = day) else it }, armed = armed - id).plan(now, zone)
    }

    private fun forget(id: Int) = copy(armed = armed - id, naps = naps.filter { it.id != id }, ranAt = ranAt - id)

    /**
     * Works out when everything rings next, and starts what should have rung a moment ago. Safe to run
     * at any time and as often as you like: after a restart, an update, a clock or time zone change.
     */
    fun plan(now: Long, zone: ZoneId): AlarmBook {
        var b = copy(missed = missed.filter { now - it.at < FORGET_MISSED })
        for (a in b.alarms) {
            val o = b.armed[a.id]?.takeIf { a.on && it.at <= now } ?: continue
            b = when {
                now - o.at <= LATE_OK -> b.start(a.id, o.at, now)
                // Further off than that is a clock that was wrong (a phone starting up in 1970), not an alarm you slept through.
                now - o.at < CLOCK_WAS_WRONG -> b.copy(missed = b.missed.filter { it.id != a.id } + Missed(a.id, o.at, rang = false), tally = b.tally.copy(missed = b.tally.missed + 1))
                else -> b
            }
            b = b.copy(armed = b.armed - a.id)
        }
        for (n in b.naps.filter { it.until <= now }) {
            b = b.copy(naps = b.naps - n)
            b = if (now - n.until <= LATE_OK) b.startAgain(n.ring, now)
            else if (n.ring.test) b
            else b.copy(missed = b.missed.filter { it.id != n.id } + Missed(n.id, n.ring.due, rang = true), tally = b.tally.copy(missed = b.tally.missed + 1))
        }
        // A one-time alarm whose moment is behind us is done.
        val list = b.alarms.map { a -> if (a.on && !a.repeats && AlarmTimes.moment(a.onceDay, a.hour, a.minute, zone) <= now && b.armed[a.id] == null) a.copy(on = false) else a }
        val today = AlarmTimes.day(now, zone)
        val tidy = list.map { if (it.skipDay in 1 until today) it.copy(skipDay = 0) else it }
        val armed = tidy.filter { it.on }.mapNotNull { a ->
            val was = b.armed[a.id]
            val next = AlarmTimes.next(a, now, zone, b.ranAt[a.id] ?: 0)
            // Another time zone put the clock past an alarm that hasn't rung yet: it still rings when it was going to.
            val jumped = was != null && was.at > now && was.at - now < 2 * DAY && (next == null || next.day > was.day)
            (if (jumped) was else next)?.let { a.id to it }
        }.toMap()
        return b.copy(alarms = tidy, armed = armed)
    }

    /** Android says it's time for [id]. */
    fun due(id: Int, now: Long, zone: ZoneId): AlarmBook {
        val o = armed[id] ?: return plan(now, zone)
        // However late Android is, it rings: better late than not at all.
        return if (o.at <= now + EARLY_OK) start(id, o.at, now).copy(armed = armed - id).plan(maxOf(now, o.at), zone) else plan(now, zone)
    }

    /** Android says a snooze is over. */
    fun napOver(id: Int, now: Long, zone: ZoneId): AlarmBook {
        val n = nap(id) ?: return plan(now, zone)
        return if (n.until <= now + EARLY_OK) copy(naps = naps - n).startAgain(n.ring, now).plan(now, zone) else plan(now, zone)
    }

    private fun start(id: Int, due: Long, now: Long): AlarmBook {
        // It's still ringing or snoozed from last time: that one goes on.
        if (isRinging(id)) return copy(ranAt = ranAt + (id to due))
        return copy(ringing = ringing + Ring(id, due, now), naps = naps.filter { it.id != id }, ranAt = ranAt + (id to due), missed = missed.filter { it.id != id }, tally = rang(due, now))
    }

    private fun rang(due: Long, now: Long): AlarmTally = (now - due).coerceAtLeast(0).let { late ->
        tally.copy(rang = tally.rang + 1, lastRang = now, lastLate = late, mostLate = maxOf(tally.mostLate, late))
    }

    /** It's ringing again after something ended it in the middle. */
    fun cutOff(now: Long): AlarmBook = copy(tally = tally.copy(cutOff = tally.cutOff + 1, lastCutOff = now))

    private fun startAgain(r: Ring, now: Long) = if (isRinging(r.id) || alarm(r.id) == null) this else copy(ringing = ringing + r.copy(since = now))

    fun test(id: Int, now: Long): AlarmBook = if (isRinging(id) || alarm(id) == null) this else copy(ringing = ringing + Ring(id, now, now, test = true))

    fun canSnooze(r: Ring): Boolean = alarm(r.id)?.let { it.snooze > 0 && (it.snoozes == 0 || r.snoozes < it.snoozes) } == true

    fun snooze(id: Int, now: Long): AlarmBook {
        val r = ringing.firstOrNull { it.id == id } ?: return this
        val a = alarm(id) ?: return this
        if (!canSnooze(r)) return this
        return copy(ringing = ringing - r, naps = naps.filter { it.id != id } + Nap(id, now + a.snooze * 60_000L, r.copy(snoozes = r.snoozes + 1)), tally = if (r.test) tally else tally.copy(snoozed = tally.snoozed + 1)).handOver(now)
    }

    /** Turned off for good (until its next time). Also ends a snooze. */
    fun done(id: Int, now: Long): AlarmBook {
        val r = ringing.firstOrNull { it.id == id } ?: nap(id)?.ring
        val did = if (r == null || r.test) tally else tally.copy(off = tally.off + 1, challenges = tally.challenges + if (alarm(id)?.challenges.isNullOrEmpty()) 0 else 1)
        return copy(ringing = ringing.filter { it.id != id }, naps = naps.filter { it.id != id }, missed = missed.filter { it.id != id }, tally = did).handOver(now)
    }

    /** It rang for [ROUND] and nobody did anything: quiet for a bit, then again, and after [ROUNDS] it gives up. */
    fun nobodyThere(id: Int, now: Long): AlarmBook {
        val r = ringing.firstOrNull { it.id == id } ?: return this
        val rest = copy(ringing = ringing - r)
        return (if (r.rounds + 1 < ROUNDS) rest.copy(naps = rest.naps + Nap(id, now + REST, r.copy(rounds = r.rounds + 1)))
        else if (r.test) rest
        else rest.copy(missed = rest.missed.filter { it.id != id } + Missed(id, r.due, rang = true), tally = tally.copy(missed = tally.missed + 1))).handOver(now)
    }

    /** The next one in line gets its full time from now. */
    private fun handOver(now: Long) = if (ringing.isEmpty()) this else copy(ringing = listOf(ringing.first().copy(since = now)) + ringing.drop(1))

    /** From a backup: the ones you don't have yet (same time, days and name) are added. */
    fun restore(old: List<Alarm>, oldCodes: List<SavedCode>, now: Long, zone: ZoneId): AlarmBook {
        var b = this
        val codeIds = HashMap<Int, Int>()
        for (c in oldCodes) {
            val have = b.codes.firstOrNull { it.print == c.print } ?: c.copy(id = (b.codes.maxOfOrNull { it.id } ?: 0) + 1).also { b = b.copy(codes = b.codes + it) }
            codeIds[c.id] = have.id
        }
        for (a in old) {
            if (b.alarms.any { it.hour == a.hour && it.minute == a.minute && it.days == a.days && it.label == a.label }) continue
            b = b.save(a.copy(id = b.nextId(), challenges = a.challenges.map { it.copy(code = codeIds[it.code] ?: 0) }), now, zone)
        }
        return b
    }

    fun toJson(): JSONObject = JSONObject()
        .put("version", 1)
        .put("alarms", JSONArray().apply { alarms.forEach { put(it.toJson()) } })
        .put("codes", JSONArray().apply { codes.forEach { put(it.toJson()) } })
        .put("armed", JSONArray().apply { armed.forEach { (id, o) -> put(JSONObject().put("id", id).put("day", o.day).put("at", o.at)) } })
        .put("naps", JSONArray().apply { naps.forEach { put(JSONObject().put("id", it.id).put("until", it.until).put("ring", ring(it.ring))) } })
        .put("ringing", JSONArray().apply { ringing.forEach { put(ring(it)) } })
        .put("missed", JSONArray().apply { missed.forEach { put(JSONObject().put("id", it.id).put("at", it.at).put("rang", it.rang)) } })
        .put("ranAt", JSONArray().apply { ranAt.forEach { (id, at) -> put(JSONObject().put("id", id).put("at", at)) } })
        .put("tally", tally.toJson())

    companion object {
        private const val MIN = 60_000L
        private const val DAY = 24 * 60 * MIN
        /** Found out this long after: it still rings (the phone restarted, or was off for a moment). */
        const val LATE_OK = 60 * MIN
        const val CLOCK_WAS_WRONG = 3 * DAY
        const val FORGET_MISSED = 2 * DAY
        /** Android may be a hair early after a clock correction. */
        const val EARLY_OK = 2_000L
        const val ROUND = 15 * MIN
        const val REST = 5 * MIN
        const val ROUNDS = 4

        private fun ring(r: Ring) = JSONObject().put("id", r.id).put("due", r.due).put("since", r.since).put("snoozes", r.snoozes).put("rounds", r.rounds).put("test", r.test)
        private fun ring(o: JSONObject) = Ring(o.optInt("id"), o.optLong("due"), o.optLong("since"), o.optInt("snoozes"), o.optInt("rounds"), o.optBoolean("test"))

        /** Whatever can't be read is left out; the rest of your alarms stay. */
        fun fromJson(o: JSONObject): AlarmBook {
            val alarms = o.optJSONArray("alarms").objects().mapNotNull { Alarm.fromJson(it) }.distinctBy { it.id }
            val ids = alarms.map { it.id }.toSet()
            return AlarmBook(
                alarms = alarms,
                codes = o.optJSONArray("codes").objects().mapNotNull { SavedCode.fromJson(it) }.distinctBy { it.id },
                armed = o.optJSONArray("armed").objects().filter { it.optInt("id") in ids }.associate { it.optInt("id") to Occurrence(it.optLong("day"), it.optLong("at")) },
                naps = o.optJSONArray("naps").objects().mapNotNull { n -> n.optJSONObject("ring")?.let { Nap(n.optInt("id"), n.optLong("until"), ring(it)) } }.filter { it.id in ids },
                ringing = o.optJSONArray("ringing").objects().map { ring(it) }.filter { it.id in ids }.distinctBy { it.id },
                missed = o.optJSONArray("missed").objects().map { Missed(it.optInt("id"), it.optLong("at"), it.optBoolean("rang")) }.filter { it.id in ids },
                ranAt = o.optJSONArray("ranAt").objects().associate { it.optInt("id") to it.optLong("at") },
                tally = AlarmTally.fromJson(o.optJSONObject("tally")),
            )
        }
    }
}
