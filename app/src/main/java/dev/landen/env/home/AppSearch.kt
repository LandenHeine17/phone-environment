package dev.landen.env.home

import java.text.Normalizer

/**
 * Pure search ranking. Lower score = better match:
 * 0 exact, 1 name starts with it, 2 a word starts with it, 3 initials ("gm" -> Google Maps),
 * 4 contains it anywhere. Ties sort alphabetically.
 */
object AppSearch {

    fun filter(apps: List<AppEntry>, query: String): List<AppEntry> {
        val q = normalize(query)
        if (q.isEmpty()) return apps.sortedWith(byLabel)
        return apps
            .mapNotNull { app -> score(app.label, q)?.let { it to app } }
            .sortedWith(compareBy<Pair<Int, AppEntry>> { it.first }.thenBy(byLabel) { it.second })
            .map { it.second }
    }

    fun score(label: String, normalizedQuery: String): Int? {
        val name = normalize(label)
        if (name.isEmpty()) return null
        val compactName = name.replace(" ", "")
        val compactQuery = normalizedQuery.replace(" ", "")
        val words = words(label)
        return when {
            name == normalizedQuery || compactName == compactQuery -> 0
            name.startsWith(normalizedQuery) || compactName.startsWith(compactQuery) -> 1
            words.any { it.startsWith(compactQuery) } -> 2
            words.joinToString("") { it.take(1) }.startsWith(compactQuery) -> 3
            name.contains(normalizedQuery) || compactName.contains(compactQuery) -> 4
            else -> null
        }
    }

    /** Lowercase, accents removed, anything that isn't a letter or digit becomes a single space. */
    fun normalize(text: String): String =
        Normalizer.normalize(text, Normalizer.Form.NFD)
            .replace(Regex("\\p{Mn}+"), "")
            .lowercase()
            .replace(Regex("[^\\p{L}\\p{N}]+"), " ")
            .trim()

    /** Splits on spaces/punctuation and camelCase, so "GroupMe" gives "group" and "me". */
    fun words(label: String): List<String> {
        val spaced = Normalizer.normalize(label, Normalizer.Form.NFD)
            .replace(Regex("\\p{Mn}+"), "")
            .replace(Regex("(?<=\\p{Ll})(?=\\p{Lu})"), " ")
        return normalize(spaced).split(' ').filter { it.isNotEmpty() }
    }

    private val byLabel: Comparator<AppEntry> =
        compareBy<AppEntry, String>(String.CASE_INSENSITIVE_ORDER) { it.label }.thenBy { it.key }
}
