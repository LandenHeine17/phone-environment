package dev.landen.env.notifications.model

/**
 * Finds sign-in / verification codes and swaps them for "[code]" before anything is saved.
 * Rule: 4-8 digits (or 123-456 / 123 456) within ~60 characters of a word like "code" or
 * "verification". The digits only ever live in memory (see CodeStore).
 */
object CodeDetector {

    const val PLACEHOLDER = "[code]"

    private val keyword = Regex(
        "(?i)\\b(code|codes|verification|verify|passcode|one[- ]?time|otp|2fa|two[- ]factor|security code|login|log in|sign[- ]?in|pin)\\b",
    )
    private val digits = Regex("(?<![\\d$.,:/])(\\d{3}[- ]\\d{3}|\\d{4,8})(?![\\d%:/]|\\.\\d)")

    /** Android 15+ swaps OTP notification text for this when a listener isn't trusted. */
    private val systemRedaction = Regex("(?i)sensitive notification content hidden|content hidden")

    private const val NEAR = 60

    data class Result(
        val captured: Captured,
        /** The first code found (digits only), or null. Keep in memory only. */
        val code: String?,
        /** True when Android already hid the text (so we can only say "Code from X"). */
        val redactedBySystem: Boolean,
    ) {
        val hadCode: Boolean get() = code != null || redactedBySystem
    }

    /** Codes found in one string, in order. */
    fun find(text: String): List<String> {
        val keywordRanges = keyword.findAll(text).map { it.range }.toList()
        if (keywordRanges.isEmpty()) return emptyList()
        return digits.findAll(text).filter { m ->
            keywordRanges.any { k -> distance(k, m.range) <= NEAR }
        }.map { it.value }.toList()
    }

    fun redact(c: Captured): Result {
        val found = LinkedHashSet<String>()
        for (t in c.allText()) found += find(t)
        val systemHidden = c.allText().any { systemRedaction.containsMatchIn(it) }
        if (found.isEmpty()) return Result(c, null, systemHidden)
        // Replace every occurrence of a found code in every field (an app may repeat it).
        val sorted = found.sortedByDescending { it.length }
        val redacted = c.mapText { s -> sorted.fold(s) { acc, code -> acc.replace(code, PLACEHOLDER) } }
        val first = found.first().filter { it.isDigit() }
        return Result(redacted, first, systemHidden)
    }

    private fun distance(a: IntRange, b: IntRange): Int = when {
        a.last < b.first -> b.first - a.last
        b.last < a.first -> a.first - b.last
        else -> 0
    }
}
