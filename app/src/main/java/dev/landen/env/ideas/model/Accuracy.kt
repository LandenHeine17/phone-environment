package dev.landen.env.ideas.model

import dev.landen.env.ideas.CalendarRules
import dev.landen.env.ideas.CalendarSamples
import dev.landen.env.ideas.Extraction
import dev.landen.env.ideas.IdeaKind
import dev.landen.env.ideas.Resolve
import dev.landen.env.ideas.RuleExtractor
import org.json.JSONObject

/**
 * M13 accuracy check (Developer): runs the calendar samples through the rules and the model and
 * counts how many come out with the right kind, title and time. The plan's bar is 80%.
 */
object Accuracy {
    data class Score(val right: Int, val total: Int, val misses: List<String>) {
        val percent: Int get() = if (total == 0) 0 else right * 100 / total
    }

    /** Samples that should become a card (the "none" ones only test the prefilter). */
    fun graded(samples: List<CalendarSamples.Sample>) = samples.filter { it.expect.optString("status", "none") != "none" && it.expect.has("title") || it.expect.has("titleStarts") }

    fun grade(sample: CalendarSamples.Sample, ext: Extraction?, rules: CalendarRules): Boolean {
        ext ?: return false
        val e: JSONObject = sample.expect
        val kind = if (e.optString("kind") == "task") IdeaKind.Task else IdeaKind.Event
        if (ext.kind != kind) return false
        val title = if (ext.kind == IdeaKind.Task) ext.what else rules.title(ext.org, ext.what, rules.pickCalendar(sample.input.text + " " + ext.org.orEmpty(), sample.input.isConversation))
        if (e.has("title") && !title.equals(e.getString("title"), ignoreCase = true)) return false
        if (e.has("titleStarts") && !title.startsWith(e.getString("titleStarts"), ignoreCase = true)) return false
        // The time must match what the rules' date parser reads from the message.
        val truth = RuleExtractor.extract(sample.input, rules)
        val a = Resolve.resolve(ext, sample.input.postTime, ext.kind)?.start
        val b = Resolve.resolve(truth, sample.input.postTime, truth.kind)?.start
        return a == b
    }

    fun score(samples: List<CalendarSamples.Sample>, extractions: List<Extraction?>, rules: CalendarRules): Score {
        val misses = ArrayList<String>()
        var right = 0
        samples.forEachIndexed { i, s -> if (grade(s, extractions.getOrNull(i), rules)) right++ else misses += s.name }
        return Score(right, samples.size, misses)
    }
}
