package dev.landen.env.ideas

import dev.landen.env.ideas.model.Accuracy
import dev.landen.env.ideas.model.ModelPrompt
import dev.landen.env.notifications.model.Section
import org.json.JSONArray
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.time.LocalDateTime
import java.time.ZoneId

/**
 * M13 accuracy grading, against the right answers stored in the samples ("at"). Posted Mon Dec 14,
 * 2026 at 3 PM in Lincoln, so "Sunday" is Dec 20.
 */
class AccuracyTest {
    private val zone = ZoneId.of(CalendarRules.ZONE)
    private val now = LocalDateTime.of(2026, 12, 14, 15, 0).atZone(zone).toInstant().toEpochMilli()
    private val rules = CalendarRules.DEFAULT

    private val samples: List<CalendarSamples.Sample> by lazy {
        val file = listOf("src/main/assets/calendar_samples.json", "app/src/main/assets/calendar_samples.json").map(::File).first { it.exists() }
        val arr = JSONArray(file.readText())
        (0 until arr.length()).map { i ->
            val o = arr.getJSONObject(i)
            val name = o.getString("name")
            CalendarSamples.Sample(
                name,
                IdeaInput(
                    packageName = o.getString("app"), appLabel = o.getString("label"),
                    section = Section.parse(o.optString("section")) ?: Section.Updates,
                    sender = o.optString("sender").ifEmpty { null }, title = o.optString("title").ifEmpty { null },
                    text = o.getString("text"), postTime = now, isConversation = o.optBoolean("conversation"),
                    isGroup = o.optBoolean("group"), isSelf = o.optBoolean("self"), hadCode = o.optBoolean("code"),
                    threadKey = "sample|$name",
                ),
                o.getJSONObject("expect"),
            )
        }
    }

    @Test
    fun everyCardSampleHasTheRightAnswerStored() {
        val cards = samples.filter { it.expect.optString("status") == "review" }
        val missing = cards.filter { !it.expect.has("at") }.map { it.name }
        assertTrue("no 'at': $missing", missing.isEmpty())
        assertTrue(Accuracy.graded(samples).size >= 20)
        assertTrue(Accuracy.graded(samples).none { it.expect.optString("status") in setOf("none", "already", "skipped") })
    }

    @Test
    fun theRulesAloneMeetTheBar() {
        val graded = Accuracy.graded(samples)
        val score = Accuracy.score(graded, graded.map { RuleExtractor.extract(it.input, rules) }, rules, truthTimes = true)
        println("Rules alone: ${score.right}/${score.total}, missed ${score.misses}")
        assertTrue("rules alone: ${score.percent}% ${score.misses}", score.percent >= 80)
    }

    @Test
    fun aWrongTimeIsAMiss() {
        val fll = samples.first { it.name.startsWith("Outlook: FLL team meeting") }
        val right = RuleExtractor.extract(fll.input, rules)
        assertTrue(Accuracy.grade(fll, right, rules, truthTimes = true))
        assertFalse(Accuracy.grade(fll, right.copy(whenPhrase = "Saturday at 2pm"), rules, truthTimes = true))
        assertFalse(Accuracy.grade(fll, right.copy(kind = IdeaKind.Task), rules, truthTimes = true))
        assertFalse(Accuracy.grade(fll, null, rules, truthTimes = true))
    }

    @Test
    fun aGoodModelAnswerGradesRight() {
        val fll = samples.first { it.name.startsWith("Outlook: FLL team meeting") }
        val out = """{"k":"event","w":"Team Meeting","o":"FLL","t":"this Sunday at 2pm","e":null,"p":"the robotics room","g":"unknown","r":false,"b":"your notebooks","c":0.9}"""
        val ext = ModelPrompt.parse(out, fll.input, RuleExtractor.extract(fll.input, rules))
        assertTrue(Accuracy.grade(fll, ext, rules, truthTimes = true))
        assertEquals("the robotics room", ext!!.where)
    }
}
