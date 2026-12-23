package dev.landen.env.ideas.model

import dev.landen.env.ideas.CalendarRules
import dev.landen.env.ideas.CalendarSamples
import dev.landen.env.ideas.Extraction
import dev.landen.env.ideas.IdeaKind
import dev.landen.env.ideas.IdeaTime
import dev.landen.env.ideas.Resolve
import dev.landen.env.ideas.RuleExtractor
import org.json.JSONObject
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime

/**
 * M13 accuracy check (Developer): runs the calendar samples through the rules and the model and
 * counts how many come out with the right kind, title and time. The plan's bar is 80%.
 */
object Accuracy {
    data class Score(val right: Int, val total: Int, val misses: List<String>) {
        val percent: Int get() = if (total == 0) 0 else right * 100 / total
    }

    /** Samples that should become a card with a known name or time (the "none" ones only test the prefilter). */
    fun graded(samples: List<CalendarSamples.Sample>) = samples.filter {
        val e = it.expect
        e.optString("status", "none") !in setOf("none", "already", "skipped") && (e.has("title") || e.has("titleStarts") || e.has("at"))
    }

    /**
     * @param truthTimes grade the time against the sample's own "at" (the right answer, only valid
     *   when the samples are posted Mon Dec 14, 2026 at 3 PM as in the tests). Otherwise the time
     *   must match what the rules' date parser reads (on the phone the samples are dated now).
     */
    fun grade(sample: CalendarSamples.Sample, ext: Extraction?, rules: CalendarRules, truthTimes: Boolean = false): Boolean {
        ext ?: return false
        val e: JSONObject = sample.expect
        val kind = if (e.optString("kind") == "task") IdeaKind.Task else IdeaKind.Event
        if (ext.kind != kind) return false
        val title = if (ext.kind == IdeaKind.Task) ext.what else rules.title(ext.org, ext.what, rules.pickCalendar(sample.input.text + " " + ext.org.orEmpty(), sample.input.isConversation))
        if (e.has("title") && !title.equals(e.getString("title"), ignoreCase = true)) return false
        if (e.has("titleStarts") && !title.startsWith(e.getString("titleStarts"), ignoreCase = true)) return false
        val zone = IdeaTime.zoneFor(sample.input)
        val got = Resolve.resolve(ext, sample.input.postTime, ext.kind, zone)
        if (truthTimes && e.has("at")) {
            got ?: return false
            val at = e.getString("at")
            val local = Instant.ofEpochMilli(got.start).atZone(zone).toLocalDateTime()
            // A date alone ("2026-12-19") is a plan with no time given: only the day has to match.
            return if (at.length <= 10) local.toLocalDate() == LocalDate.parse(at)
            else got.hasTime && local == LocalDateTime.parse(at)
        }
        // The time must match what the rules' date parser reads from the message.
        val truth = RuleExtractor.extract(sample.input, rules)
        val b = Resolve.resolve(truth, sample.input.postTime, truth.kind, zone)?.start
        return got?.start == b
    }

    fun score(samples: List<CalendarSamples.Sample>, extractions: List<Extraction?>, rules: CalendarRules, truthTimes: Boolean = false): Score {
        val misses = ArrayList<String>()
        var right = 0
        samples.forEachIndexed { i, s -> if (grade(s, extractions.getOrNull(i), rules, truthTimes)) right++ else misses += s.name }
        return Score(right, samples.size, misses)
    }
}
