package dev.landen.env.voice

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import java.time.ZoneId
import java.time.ZonedDateTime

/**
 * Loose ways of saying things, for the AI check (.github/workflows/ai-check.yml): the rules can't
 * read most of them, so they go to the model. Contacts are made up.
 */
class CommandAiCheckTest {
    private val now = ZonedDateTime.of(2026, 12, 22, 15, 0, 0, 0, ZoneId.of("America/Chicago"))
    private fun p(name: String) = Person(name, name, emptyList(), listOf(PhoneNumber("3085550100", PhoneNumber.Kind.Mobile)))
    private val people = listOf("Abby Nelson", "Mom", "Dad", "Sam Ortiz", "Lori Quist", "Patrick Hale", "Will Davis", "Coach Reed").map(::p)

    /** [want]: "todo", "call Name", "text Name" or "none"; [words]: words the to-do or text has to have. */
    private class Case(val heard: String, val want: String, vararg val words: String)

    private val cases = listOf(
        Case("we're out of milk", "todo", "milk"),
        Case("Abby should know I'm going to be ten minutes late", "text Abby Nelson", "late"),
        Case("I should get ahold of mom", "call Mom"),
        Case("can you put me through to dad", "call Dad"),
        Case("the printer needs more filament", "todo", "filament"),
        Case("I need to call mom", "call Mom|todo"),
        Case("I need to get gas", "todo", "gas"),
        Case("see if Sam wants to climb tomorrow", "text Sam Ortiz", "climb", "tomorrow"),
        Case("my calc homework is due Friday", "todo", "calc", "friday"),
        Case("Patrick needs to hear that the board works", "text Patrick Hale", "board", "works"),
        Case("I want to talk to Lori", "call Lori Quist"),
        Case("wish mom a merry Christmas", "text Mom", "christmas"),
        Case("make sure I bring my laptop tomorrow", "todo", "laptop", "tomorrow"),
        Case("find out when Coach Reed is free", "text Coach Reed", "free"),
        Case("the dog's nails need trimming this weekend", "todo", "nails"),
        Case("how tall is the Eiffel Tower", "none"),
        Case("turn on the flashlight", "none"),
        Case("banana helicopter", "none"),
        Case("Sam it's me, running behind", "text Sam Ortiz", "behind"),
        Case("somebody has to schedule the oil change", "todo", "oil"),
        // Added after the first round was used to fix the reader, so these weren't tuned for.
        Case("we're almost out of dish soap", "todo", "soap"),
        Case("I haven't talked to dad in a while, get him on the phone", "call Dad"),
        Case("Lori is waiting to hear if I can volunteer Saturday, I can", "text Lori Quist", "saturday"),
        Case("my registration opens tomorrow", "todo", "registration", "tomorrow"),
        Case("shoot Will something like happy birthday man", "text Will Davis", "birthday"),
        Case("I never sent Patrick the parts list", "todo|text Patrick Hale", "parts"),
        Case("what time is it", "none"),
        Case("mom should know I made it home", "text Mom", "home"),
        Case("the bike has a flat tire", "todo", "tire"),
        Case("see whether Abby can grab my charger", "text Abby Nelson", "charger"),
    )

    private fun rules(c: Case) = CommandBrain.rules(listOf(c.heard), people, now)
    private fun asks(c: Case) = !rules(c).sure

    private fun right(o: Outcome, c: Case): Boolean {
        val (kind, text) = when (o) {
            is Outcome.AddTodo -> "todo" to o.task
            is Outcome.Call -> "call ${o.person.name}" to ""
            is Outcome.Text -> "text ${o.person.name}" to o.say.orEmpty()
            is Outcome.Unclear -> "none" to ""
            else -> "other" to ""
        }
        return kind in c.want.split('|') && c.words.all { text.contains(it, ignoreCase = true) }
    }

    private fun show(o: Outcome) = when (o) {
        is Outcome.AddTodo -> "todo: ${o.task}"
        is Outcome.Call -> "call ${o.person.name}"
        is Outcome.Text -> "text ${o.person.name}: ${o.say ?: "(asks what to say)"}"
        is Outcome.Unclear -> "didn't catch that"
        else -> o.javaClass.simpleName
    }

    @Test fun looseWordingGoesToTheModel() {
        assertEquals(emptyList<String>(), cases.filter { !asks(it) }.map { it.heard })
    }

    @Test fun dumpPrompts() {
        val out = System.getenv("AI_COMMANDS_DUMP")
        assumeTrue("AI_COMMANDS_DUMP not set", !out.isNullOrBlank())
        val arr = JSONArray()
        cases.forEach { c -> arr.put(JSONObject().put("name", c.heard).put("system", CommandPrompt.SYSTEM).put("prompt", CommandPrompt.full(c.heard, CommandBrain.namesIn(c.heard, people)))) }
        File(out!!).apply { parentFile?.mkdirs() }.writeText(arr.toString(2))
    }

    @Test fun gradeOutputs() {
        val path = System.getenv("AI_COMMANDS_OUTPUTS")
        assumeTrue("AI_COMMANDS_OUTPUTS not set", !path.isNullOrBlank())
        val answers = JSONArray(File(path!!).readText()).let { a -> (0 until a.length()).associate { i -> a.getJSONObject(i).let { it.getString("name") to it } } }
        var withModel = 0
        var alone = 0
        var ms = 0L
        val lines = cases.map { c ->
            val r = rules(c)
            val a = answers[c.heard]
            ms += a?.optLong("ms") ?: 0
            val d = CommandBrain.withModel(a?.optString("output"), r, people, now)
            if (right(r.outcome, c)) alone++
            val ok = right(d.outcome, c)
            if (ok) withModel++
            "| ${if (ok) "ok" else "MISS"} | ${c.heard} | ${c.want} | ${show(d.outcome)} | `${a?.optString("output").orEmpty().replace("\n", " ").replace("|", "/").take(170)}` |"
        }
        val report = buildString {
            appendLine("## Shake commands, loose wording: ${System.getenv("AI_MODEL_NAME") ?: "the model"}")
            appendLine("- Right with the model: **$withModel of ${cases.size}**, rules alone: $alone of ${cases.size}")
            appendLine("- Average time per command on this runner's CPU: ${ms / cases.size} ms")
            appendLine()
            appendLine("| | Said | Wanted | Got | Raw answer |")
            appendLine("|---|---|---|---|---|")
            lines.forEach { appendLine(it) }
        }
        println(report)
        System.getenv("AI_COMMANDS_REPORT")?.takeIf { it.isNotBlank() }?.let { File(it).apply { parentFile?.mkdirs() }.writeText(report) }
    }
}
