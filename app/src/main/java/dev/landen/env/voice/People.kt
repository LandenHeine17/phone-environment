package dev.landen.env.voice

import dev.landen.env.home.AppSearch

/** A contact with at least one phone number. Plain Kotlin. */
data class Person(
    val id: String,
    val name: String,
    val nicknames: List<String> = emptyList(),
    val numbers: List<PhoneNumber>,
    val starred: Boolean = false,
) {
    /** What they answer to, worked out once (a few hundred contacts are checked for every guess). */
    internal val spoken: List<PeopleMatcher.SpokenName> by lazy { PeopleMatcher.names(this) }
}

data class PhoneNumber(val number: String, val kind: Kind, val preferred: Boolean = false) {
    enum class Kind(val label: String) { Mobile("Mobile"), Home("Home"), Work("Work"), Other("Other") }
}

/**
 * Finds who you mean from a spoken name. Pure, tested. Speech spells names its own way ("Abbie"
 * for Abby, "Lorie" for Lori), so names are compared by letters and by how they sound.
 */
object PeopleMatcher {
    data class Match(val person: Person, val score: Float)
    internal class SpokenName(val text: String, val sound: String, val cap: Float)

    /** At or above this, it's probably them (you still see the name before anything happens). */
    const val GOOD = 0.8f
    /** Closer than this and both are shown for you to pick. */
    const val MARGIN = 0.06f

    private val RELATIONS = listOf(
        listOf("mom", "mother", "mama", "mum", "mommy", "my mom"),
        listOf("dad", "father", "papa", "daddy", "pops", "my dad"),
        listOf("grandma", "grandmother", "nana", "granny"),
        listOf("grandpa", "grandfather", "papaw"),
    )

    /** What a contact answers to, each with the most it can score. */
    internal fun names(p: Person): List<SpokenName> {
        val full = norm(p.name)
        val words = full.split(' ').filter { it.isNotEmpty() }
        val out = ArrayList<Pair<String, Float>>()
        out += full to 1f
        if (words.size > 1) {
            out += words.first() to 0.97f
            out += words.last() to 0.88f
            if (words.size > 2) out += "${words.first()} ${words.last()}" to 1f
        }
        p.nicknames.forEach { out += norm(it) to 0.98f }
        RELATIONS.firstOrNull { group -> out.any { it.first in group } }?.forEach { out += it to 0.96f }
        return out.filter { it.first.isNotEmpty() }.map { (text, cap) -> SpokenName(text, sound(text), cap) }
    }

    fun norm(s: String): String = AppSearch.normalize(s.replace("'", "").replace("’", "")).replace(Regex("\\bdr\\b"), "doctor")

    /** 0..1 for one spoken name against one contact. */
    fun score(spoken: String, p: Person): Float = best(spoken, listOf(p))

    /** The best match among [people], 0..1. */
    fun best(spoken: String, people: List<Person>): Float {
        val s = norm(spoken).removePrefix("my ").trim()
        if (s.isEmpty()) return 0f
        val heard = sound(s)
        var top = 0f
        for (p in people) for (n in p.spoken) {
            val c = minOf(closeness(s, heard, n.text, n.sound), n.cap)
            if (c > top) top = c
        }
        return top
    }

    private fun closeness(a: String, sa: String, b: String, sb: String): Float {
        if (a == b) return 1f
        if (sa == sb && sa.length >= 2) return 0.94f
        // Short names are too easy to confuse by letters alone ("Dan" and "Dad").
        if (minOf(a.length, b.length) <= 3) return 0f
        if (a.first() != b.first() && sa.firstOrNull() != sb.firstOrNull()) return 0f
        return maxOf(AppMatcher.similarity(a, b).takeIf { a.length >= 5 || it >= 0.99f } ?: 0f, AppMatcher.similarity(sa, sb) * 0.95f)
    }

    /** Everyone it could be, best first: one when it's clear, a few when it isn't, none when nobody fits. */
    fun find(spoken: String, people: List<Person>): List<Match> {
        val scored = people.map { Match(it, score(spoken, it)) }.filter { it.score >= GOOD }
            .sortedWith(compareByDescending<Match> { it.score }.thenByDescending { it.person.starred }.thenBy { it.person.name })
        val top = scored.firstOrNull() ?: return emptyList()
        return scored.filter { top.score - it.score < MARGIN }.distinctBy { it.person.name.lowercase() to it.person.numbers.map { n -> digits(n.number) } }.take(4)
    }

    /** Which number to use: the one you asked for, else the default, else mobile, else the first. */
    fun pickNumber(p: Person, wanted: PhoneNumber.Kind?): Int {
        val list = p.numbers
        if (wanted != null) list.indexOfFirst { it.kind == wanted }.takeIf { it >= 0 }?.let { return it }
        list.indexOfFirst { it.preferred }.takeIf { it >= 0 }?.let { return it }
        list.indexOfFirst { it.kind == PhoneNumber.Kind.Mobile }.takeIf { it >= 0 }?.let { return it }
        return 0
    }

    fun digits(s: String) = s.filter { it.isDigit() || it == '+' }

    /** A rough "sounds like" key: Abbie/Abby, Laurie/Lori, Kathryn/Catherine land close or equal. */
    internal fun sound(s: String): String {
        var t = s.replace(" ", "")
        t = t.replace("ph", "f").replace("gh", "").replace("ck", "k").replace("qu", "k").replace("sh", "s").replace("ch", "k")
            .replace("th", "t").replace("wh", "w").replace("kn", "n").replace("wr", "r")
        t = t.replace('c', 'k').replace('z', 's').replace('q', 'k')
        t = t.replace(Regex("(ie|ey|ee|ea|y|i)$"), "i").replace("au", "o").replace("aw", "o").replace('y', 'i')
        t = t.replace(Regex("(.)\\1+"), "$1")
        // A silent e at the end ("Anne", "Mike").
        if (t.length > 2 && t.endsWith("e")) t = t.dropLast(1)
        return t
    }
}
