package dev.landen.env.todo

import dev.landen.env.notifications.model.Section
import org.json.JSONArray
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneId

/** Runs the labeled samples in test resources/todo_samples.json (anonymized, ~half real tasks). */
class TodoDetectorTest {
    private val zone = ZoneId.of("America/Chicago")
    private val posted = LocalDateTime.parse("2026-12-16T10:00").atZone(zone).toInstant().toEpochMilli()

    private data class Labeled(val id: String, val input: DetectInput, val isTask: Boolean, val due: String?, val auto: Boolean)

    private val samples: List<Labeled> by lazy {
        val text = javaClass.classLoader!!.getResourceAsStream("todo_samples.json")!!.bufferedReader().readText()
        val arr = JSONArray(text)
        (0 until arr.length()).map { i ->
            val o = arr.getJSONObject(i)
            Labeled(
                id = o.getString("id"),
                input = DetectInput(
                    packageName = o.getString("pkg"),
                    appLabel = o.getString("pkg").substringAfterLast('.'),
                    section = Section.valueOf(o.getString("section")),
                    sender = if (o.isNull("sender")) null else o.getString("sender"),
                    title = if (o.isNull("title")) null else o.getString("title"),
                    text = o.getString("text"),
                    postTime = posted,
                    isConversation = o.getBoolean("conv"),
                ),
                isTask = o.getBoolean("task"),
                due = o.optString("due").ifEmpty { null },
                auto = o.optBoolean("auto", false),
            )
        }
    }

    @Test fun precisionAndRecallAtLeast70Percent() {
        assertTrue(samples.size >= 30)
        var tp = 0; var fp = 0; var fn = 0
        val misses = ArrayList<String>()
        for (s in samples) {
            val got = TodoDetector.detect(s.input, zone) != null
            when {
                got && s.isTask -> tp++
                got && !s.isTask -> { fp++; misses += "false positive: ${s.id}" }
                !got && s.isTask -> { fn++; misses += "missed: ${s.id}" }
            }
        }
        val precision = tp.toDouble() / (tp + fp).coerceAtLeast(1)
        val recall = tp.toDouble() / (tp + fn).coerceAtLeast(1)
        println("precision=$precision recall=$recall $misses")
        assertTrue("precision $precision $misses", precision >= 0.7)
        assertTrue("recall $recall $misses", recall >= 0.7)
    }

    @Test fun dueDatesMatchTheLabels() {
        for (s in samples.filter { it.due != null }) {
            val got = TodoDetector.detect(s.input, zone) ?: continue
            val local = java.time.Instant.ofEpochMilli(got.dueAt!!).atZone(zone).toLocalDateTime()
            assertEquals(s.id, LocalDateTime.parse(s.due), local)
        }
    }

    @Test fun outlookHomeworkIsDueFridayAt1159() {
        val s = samples.first { it.id == "outlook-hw3" }
        val got = TodoDetector.detect(s.input, zone)
        assertNotNull(got)
        assertEquals(LocalDateTime.parse("2026-12-18T23:59"), java.time.Instant.ofEpochMilli(got!!.dueAt!!).atZone(zone).toLocalDateTime())
        assertEquals("HW3 posted: HW3 is due Friday at 11:59pm", got.title)
    }

    @Test fun snapchatSeeYouFridayIsNotATask() {
        assertNull(TodoDetector.detect(samples.first { it.id == "snap-lol" }.input, zone))
    }

    @Test fun onlyCanvasDueDatesAutoAdd() {
        for (s in samples) {
            val got = TodoDetector.detect(s.input, zone) ?: continue
            assertEquals(s.id, s.auto, got.autoAdd)
        }
    }

    @Test fun noiseAndOwnMessagesNeverSuggest() {
        val base = samples.first { it.id == "gm-bring" }.input
        assertNull(TodoDetector.detect(base.copy(section = Section.Noise), zone))
        assertNull(TodoDetector.detect(base.copy(isSelf = true), zone))
    }

    @Test fun chatTitleIncludesSender() {
        val got = TodoDetector.detect(samples.first { it.id == "gm-bring" }.input, zone)!!
        assertEquals("Avery: Everyone bring your laptops Thursday", got.title)
        assertEquals("com.groupme.android|bring", got.patternKey)
    }

    @Test fun learningMutesAfterRepeatedDismissals() {
        assertTrue(!TodoLearning.isMuted(accepted = 0, dismissed = 2))
        assertTrue(TodoLearning.isMuted(accepted = 0, dismissed = 3))
        assertTrue(!TodoLearning.isMuted(accepted = 2, dismissed = 3))
        assertTrue(TodoLearning.isMuted(accepted = 2, dismissed = 5))
    }
}
