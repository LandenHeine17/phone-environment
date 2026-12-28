package dev.landen.env.looks

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TurnsTest {
    @Test
    fun everyPhotoComesUpOnceBeforeAnyComesBack() {
        for (size in 1..12) for (round in -3L..5L) {
            val seen = (0 until size).map { Turns.at(round * size + it, size) }
            assertEquals("size $size, round $round", (0 until size).toList(), seen.sorted())
        }
    }

    @Test
    fun neverTheSameTwiceInARow() {
        for (size in 2..12) for (t in -200L..2_000L) assertNotEquals("size $size, turn $t", Turns.at(t, size), Turns.at(t + 1, size))
    }

    @Test
    fun itsNotInOrder() {
        val rounds = (0L until 20L).map { r -> (0 until 8).map { Turns.at(r * 8 + it, 8) } }
        assertTrue("rounds differ", rounds.toSet().size > 15)
        assertTrue("none goes one after another", rounds.none { it == (0 until 8).toList() })
    }

    @Test
    fun oneOrNoPhotos() {
        assertEquals(0, Turns.at(7, 1))
        assertEquals(0, Turns.at(7, 0))
    }
}
