package dev.landen.env.voice

import dev.landen.env.todo.DateParser
import org.json.JSONObject
import java.time.ZonedDateTime

/**
 * What the on-phone model is asked when the plain rules aren't sure what you meant, and how its
 * answer is checked. Pure, tested. The model picks what kind of thing it is and pulls the parts
 * out; every part has to come from what you said, and it never does anything itself: calls and
 * texts still wait for your tap.
 */
object CommandPrompt {

    val SYSTEM = """
You turn one spoken request into a command for a phone.
Answer with one JSON object and nothing else, with these keys:
do: "todo" to put something on the to-do list, "call" to phone a person, "text" to send a person a message, "none" if it is none of these
who: the person to call or text, copied from the request, else null
say: for "text", the message to send, written the way the speaker would write it to that person, else null
task: for "todo", what to do, in the speaker's words with any day or time kept, else null
Use only what was said. Never add names, times or facts.
""".trim()

    val EXAMPLES: List<Pair<String, String>> = listOf(
        "we're out of dog food" to """{"do":"todo","who":null,"say":null,"task":"Buy dog food"}""",
        "I should really get ahold of Jordan" to """{"do":"call","who":"Jordan","say":null,"task":null}""",
        "Sam needs to know practice moved to six" to """{"do":"text","who":"Sam","say":"Practice moved to six","task":null}""",
        "my lab report is due Thursday at noon" to """{"do":"todo","who":null,"say":null,"task":"Lab report due Thursday at noon"}""",
        "see if Riley wants to get lunch" to """{"do":"text","who":"Riley","say":"Do you want to get lunch?","task":null}""",
        "what's the weather like" to """{"do":"none","who":null,"say":null,"task":null}""",
    )

    /** @param names contacts whose names are in what you said, so the model knows they're people. */
    fun full(heard: String, names: List<String>): String = buildString {
        EXAMPLES.forEach { (q, a) -> append("Request: ").append(q).append("\nJSON: ").append(a).append("\n\n") }
        if (names.isNotEmpty()) append("People: ").append(names.take(3).joinToString(", ") { clean(it).take(40) }).append('\n')
        append("Request: ").append(clean(heard).take(400)).append("\nReply with the JSON only.")
    }

    private fun clean(s: String) = s.replace(Regex("[\\s{}]+"), " ").trim()

    /**
     * The model's reading, checked against what you said. Null = nothing usable (or "none").
     *
     * A small model often pulls the parts out right and then picks the wrong kind ("todo" with a
     * person and a message filled in, "call" with "Schedule oil change" as the task), so when the
     * kind doesn't fit the parts, the parts decide. Tested with a real model on CI.
     *
     * @param isPerson how well some words match one of your contacts, 0..1.
     */
    fun parse(output: String?, heard: String, now: ZonedDateTime, isPerson: (String) -> Float): Command? {
        if (output.isNullOrBlank()) return null
        val start = output.indexOf('{')
        val end = output.indexOf('}', start.coerceAtLeast(0))
        if (start < 0 || end <= start || end - start > 1_500) return null
        val o = runCatching { JSONObject(output.substring(start, end + 1)) }.getOrNull() ?: return null
        fun str(k: String): String? {
            val v = (o.opt(k) as? String)?.replace(Regex("\\s+"), " ")?.trim() ?: return null
            return v.takeIf { it.isNotEmpty() && !it.equals("null", true) && !it.equals("none", true) && it.length <= 600 }
        }
        val who = str("who")?.let(CommandRules::cleanWho)?.takeIf { said(it, heard) }
        val contact = who?.takeIf { isPerson(it) >= PeopleMatcher.GOOD }
        val say = str("say")?.takeIf { grounded(it, heard) }?.let(CommandRules::message)
        val task = str("task")
        fun todo(t: String): Command {
            // Words you didn't say: keep yours instead.
            val mine = if (grounded(t, heard)) t else CommandRules.tidy(heard)
            return Command.Todo(withDay(mine, heard, now).replaceFirstChar { it.uppercase() }.take(200))
        }
        return when (o.optString("do").lowercase()) {
            "call" -> when {
                // A call has no message: "see whether Abby can grab my charger" is a text.
                contact != null && say != null -> Command.Text(contact, say)
                contact != null -> Command.Call(contact)
                task != null && grounded(task, heard) -> todo(task)
                else -> who?.let { Command.Call(it) }
            }
            "text" -> who?.let { Command.Text(it, say) }
            "todo" -> if (contact != null && say != null) Command.Text(contact, say) else task?.let(::todo)
            "none" -> if (contact != null && say != null) Command.Text(contact, say) else null
            else -> null
        }
    }

    /** The day you said has to survive: "tomorrow" is put back if the model dropped it. */
    private fun withDay(task: String, heard: String, now: ZonedDateTime): String {
        val mine = DateParser.parse(heard, now) ?: return task
        val its = DateParser.parse(task, now)
        if (its != null) return if (its.at.isEqual(mine.at)) task else CommandRules.tidy(heard)
        return "$task ${mine.phrase}"
    }

    private fun said(name: String, heard: String): Boolean = PeopleMatcher.norm(heard).contains(PeopleMatcher.norm(name).removePrefix("my "))

    /** At least 60% of its real words are yours (a "buy" or a "do you" may be added). */
    internal fun grounded(text: String, heard: String): Boolean {
        val mine = words(heard).map(::stem).toSet()
        val its = words(text).filter { it.length > 2 && it !in SMALL }.map(::stem)
        if (its.isEmpty()) return words(text).any { it in words(heard) }
        return its.count { it in mine } >= its.size * 0.6
    }

    private fun words(s: String) = PeopleMatcher.norm(s).split(' ').filter { it.isNotEmpty() }
    private fun stem(w: String) = if (w.length > 4) w.removeSuffix("ing").removeSuffix("ed").removeSuffix("es").removeSuffix("s") else w.removeSuffix("s")
    private val SMALL = setOf(
        "the", "and", "you", "your", "are", "was", "will", "ill", "youre", "for", "that", "this", "buy", "get", "pick", "has", "have", "does", "did", "want",
        "can", "could", "would", "about", "its", "ive", "she", "her", "him", "his", "they", "them", "with", "due", "need",
    )
}
