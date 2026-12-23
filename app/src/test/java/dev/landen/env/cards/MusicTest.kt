package dev.landen.env.cards

import dev.landen.env.cards.MusicController.Song
import org.junit.Assert.assertEquals
import org.junit.Test

class MusicTest {
    private val list = listOf(Song(1, "Intro", "A"), Song(2, "Second", "A"), Song(3, "Third", "B"), Song(4, "Second", "C"))

    @Test fun whatsNextStartsAfterTheSongPlaying() {
        assertEquals(listOf(3L, 4L), UpNext.after(list, 2, "Second").map { it.id })
        assertEquals("the player didn't say where it is, so the title does", listOf(2L, 3L, 4L), UpNext.after(list, UpNext.UNKNOWN, "intro").map { it.id })
        assertEquals("only what's left is shared", list, UpNext.after(list, 99, "Something else"))
        assertEquals("the last song", emptyList<Song>(), UpNext.after(list, 4, "Second"))
        assertEquals(emptyList<Song>(), UpNext.after(emptyList(), UpNext.UNKNOWN, "Intro"))
    }

    @Test fun theBarKeepsMovingBetweenUpdates() {
        val p = PlayPosition(ms = 60_000, saidAt = 1_000_000, speed = 1f)
        assertEquals(65_000, p.at(1_005_000, 180_000))
        assertEquals("not past the end", 180_000, p.at(9_000_000, 180_000))
        assertEquals("paused", 60_000, p.copy(speed = 0f).at(9_000_000, 180_000))
        assertEquals("3:07", PlayPosition.clock(187_400))
        assertEquals("1:02:09", PlayPosition.clock(3_729_000))
    }
}
