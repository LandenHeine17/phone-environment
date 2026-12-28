package dev.landen.env.looks

import kotlin.random.Random

/**
 * Whose turn it is, at random: every photo comes up once before any comes back, and never twice in a
 * row. Worked out from the turn's number alone, so there's nothing to save. Pure, tested.
 */
object Turns {
    fun at(turn: Long, size: Int): Int {
        if (size <= 1) return 0
        // Two photos can only swap.
        if (size == 2) return turn.mod(2)
        val round = turn.floorDiv(size.toLong())
        val order = order(round, size)
        // The new round would open with the photo that closed the last one: the second goes first.
        if (order[0] == order(round - 1, size)[size - 1]) order[0] = order[1].also { order[1] = order[0] }
        return order[turn.mod(size)]
    }

    private fun order(round: Long, size: Int): IntArray = IntArray(size) { it }.apply { shuffle(Random(round * 1_000_003L + size)) }
}
