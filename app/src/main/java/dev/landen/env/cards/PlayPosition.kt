package dev.landen.env.cards

/** Where a song is: the player says it now and then, and in between it moves at [speed] (0 = paused). */
data class PlayPosition(val ms: Long = 0, val saidAt: Long = 0, val speed: Float = 0f) {
    /** @param now the same clock as [saidAt] (time since the phone started). */
    fun at(now: Long, duration: Long): Long {
        val moved = if (speed == 0f || saidAt <= 0) 0L else ((now - saidAt).coerceAtLeast(0) * speed).toLong()
        val p = (ms + moved).coerceAtLeast(0)
        return if (duration > 0) p.coerceAtMost(duration) else p
    }

    companion object {
        /** 3:07, or 1:02:09 for something long. */
        fun clock(ms: Long): String {
            val s = ms / 1000
            return if (s >= 3600) "%d:%02d:%02d".format(s / 3600, s / 60 % 60, s % 60) else "%d:%02d".format(s / 60, s % 60)
        }
    }
}

/** What plays after this, from the queue a player shares. Plain Kotlin, tested. */
object UpNext {
    const val UNKNOWN = -1L
    private const val MOST = 25

    /**
     * Some players share the whole playlist and say where they are in it, some don't say, and some only
     * share what's left. With no sign of the current song in it, the queue is taken as what's left.
     */
    fun after(queue: List<MusicController.Song>, activeId: Long, title: String): List<MusicController.Song> {
        val byId = if (activeId == UNKNOWN) -1 else queue.indexOfFirst { it.id == activeId }
        val here = if (byId >= 0) byId else queue.indexOfFirst { it.title.equals(title, ignoreCase = true) }
        return queue.drop(here + 1).take(MOST)
    }
}
