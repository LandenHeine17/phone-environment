package dev.landen.env.notifications

import dev.landen.env.notifications.handlers.Handlers
import dev.landen.env.notifications.model.Captured
import dev.landen.env.notifications.model.CapturedJson
import dev.landen.env.notifications.model.FeedDraft
import dev.landen.env.notifications.model.Pipeline
import dev.landen.env.notifications.model.Section
import org.json.JSONArray
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** Runs every bundled sample (the same file the in-app injector uses) through the real pipeline. */
class SamplesTest {

    private val now = 1_765_000_000_000L
    private val pipeline = Pipeline(Handlers(), denylist = { emptySet() }, userRules = { emptyList() })

    private val samples: Map<String, Captured> by lazy {
        val file = listOf("src/main/assets/samples.json", "app/src/main/assets/samples.json").map(::File).first { it.exists() }
        val arr = JSONArray(file.readText())
        (0 until arr.length()).associate { i ->
            val o = arr.getJSONObject(i)
            o.getString("name") to CapturedJson.decode(o.getJSONObject("sample"), now)
        }
    }

    private fun draft(nameStartsWith: String): Pair<Pipeline.Prepared, FeedDraft?> {
        val c = samples.entries.first { it.key.startsWith(nameStartsWith) }.value
        val p = pipeline.prepare(c)!!
        return p to pipeline.normalize(p).draft
    }

    @Test fun everySampleParsesWithoutCrashing() {
        assertTrue(samples.size >= 15)
        samples.values.forEach { c ->
            val p = pipeline.prepare(c)
            assertNotNull(p)
            pipeline.normalize(p!!)
        }
    }

    @Test fun groupMeFiveMessagesIsOneClubsRowWithFiveMessages() {
        val (_, d) = draft("GroupMe: club chat")
        assertEquals(Section.Clubs, d!!.section)
        assertEquals(5, d.messages.size)
        assertEquals("com.groupme.android|c:gm-sample-club", d.threadKey)
        assertEquals("Robotics Club", d.title)
    }

    @Test fun groupMePlainTextSplitsTheSender() {
        val (_, d) = draft("GroupMe: plain text")
        assertEquals(Section.Clubs, d!!.section)
        assertEquals("Taylor", d.sender)
        assertEquals("anyone have the notes from today?", d.messages.single().text)
    }

    @Test fun instagramActivityBatchesIntoNoiseAndDmGoesToPeople() {
        val keys = listOf("Instagram: like", "Instagram: follow", "Instagram: comment like").map { n ->
            val (_, d) = draft(n)
            assertEquals(Section.Noise, d!!.section)
            d.threadKey
        }
        assertEquals(1, keys.toSet().size)
        assertEquals(Section.People, draft("Instagram: DM").second!!.section)
    }

    @Test fun snapchatContentFreeBecomesNewChatFrom() {
        val (_, d) = draft("Snapchat: content-free")
        assertEquals(Section.People, d!!.section)
        assertEquals("New chat from Casey", d.preview)
        assertEquals("lol see you friday", draft("Snapchat: lol").second!!.preview)
    }

    @Test fun schoolMailAndCanvasGoToSchool() {
        assertEquals(Section.School, draft("Outlook").second!!.section)
        assertEquals(Section.School, draft("Canvas").second!!.section)
        // A store newsletter ("20% off everything") is an ad: it sinks to Noise, or leaves the Feed when promotions are hidden.
        assertEquals(Section.Noise, draft("Gmail: newsletter").second!!.section)
    }

    @Test fun signInCodeIsRedactedBeforeAnythingIsSaved() {
        val (p, d) = draft("Sign-in code (SMS)")
        assertEquals("482913", p.code)
        assertFalse(CapturedJson.encode(p.captured).toString().contains("482913"))
        assertTrue(d!!.preview.contains("[code]"))
        assertFalse(d.messages.any { it.text.contains("482913") })
    }

    @Test fun codeHiddenByAndroidIsNoticed() {
        val (p, _) = draft("Sign-in code hidden")
        assertNull(p.code)
        assertTrue(p.codeRedactedBySystem)
    }

    @Test fun missedCallIsNeverNoise() {
        assertTrue(draft("Missed call").second!!.section != Section.Noise)
    }

    @Test fun denylistedAppsStoreNothing() {
        val strict = Pipeline(Handlers(), denylist = { setOf("com.instagram.android") }, userRules = { emptyList() })
        assertNull(strict.prepare(samples.getValue("Instagram: like")))
    }

    @Test fun lockPartyPassesThroughUntouched() {
        val handlers = Handlers(lockPartyPackage = { "com.example.lockparty" })
        val c = Captured(packageName = "com.example.lockparty", key = "k", postTime = now, title = "Blocked", text = "Instagram is blocked until 5 PM")
        val d = handlers.handle(c).draft
        assertTrue(d.passThrough)
        assertEquals("lockparty", d.handler)
    }
}
