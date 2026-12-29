package dev.landen.env.alarms.challenge

import kotlin.random.Random

data class MathProblem(val question: String, val answer: Int)

object MathProblems {
    /** 0: 14 + 9. 1: 7 × 8 + 6. 2: 23 × 7 + 48. Never the same one twice in a row. */
    fun next(level: Int, random: Random = Random, last: MathProblem? = null): MathProblem {
        while (true) {
            val p = make(level, random)
            if (p != last) return p
        }
    }

    private fun make(level: Int, r: Random): MathProblem = when (level) {
        0 -> { val a = r.nextInt(6, 30); val b = r.nextInt(3, 20); MathProblem("$a + $b", a + b) }
        1 -> { val a = r.nextInt(3, 10); val b = r.nextInt(3, 10); val c = r.nextInt(2, 20); MathProblem("$a × $b + $c", a * b + c) }
        else -> { val a = r.nextInt(12, 30); val b = r.nextInt(3, 10); val c = r.nextInt(11, 100); MathProblem("$a × $b + $c", a * b + c) }
    }

    /** What the level looks like, for the editor. */
    fun example(level: Int): String = listOf("14 + 9", "7 × 8 + 6", "23 × 7 + 48")[level.coerceIn(0, 2)]
}
