package dev.landen.env.ideas

import dev.landen.env.data.CalendarIdeaEntity
import dev.landen.env.ideas.model.Accuracy
import dev.landen.env.ideas.model.ModelPrompt
import dev.landen.env.notifications.model.Section
import dev.landen.env.todo.TodoRepository
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import java.time.LocalDateTime
import java.time.ZoneId

/**
 * The AI check (.github/workflows/ai-check.yml). Skipped in normal test runs.
 *
 *  - AI_DUMP=path: writes every calendar sample as the exact prompt the phone sends the model.
 *  - AI_OUTPUTS=path (+ AI_REPORT=path): reads what a real model answered and grades it the way
 *    the phone would: the answer is checked by [ModelPrompt.parse], then runs through the same
 *    calendar rules, dedupe and decision as on the phone. Times are graded against the samples'
 *    own "at" (the right answer), not against the rules.
 *
 * It also asks the second question the phone asks, "is this worth asking?", about every card the
 * made-up chats give now (should be kept), what the old reading made of the chats with nothing in
 * them (should go), and a few with your own words from holding a card.
 */
class AiCheckTest {
    private val zone = ZoneId.of(CalendarRules.ZONE)
    private val now = LocalDateTime.of(2026, 12, 14, 15, 0).atZone(zone).toInstant().toEpochMilli()
    private val rules = CalendarRules.DEFAULT

    private class FakeCalendar(val events: List<ExistingEvent>) : CalendarAccess {
        override fun canWrite() = true
        override fun around(from: Long, to: Long) = events.filter { it.end >= from && it.begin <= to }
        override fun add(calendar: String, title: String, start: Long, end: Long?, allDay: Boolean, location: String?, description: String?, repeat: RepeatRule?): WriteResult =
            WriteResult.Added(1)
        override fun updateLocation(eventId: Long, calendarName: String?, location: String) = false
        override fun delete(eventId: Long) = false
    }

    private data class Row(val sample: CalendarSamples.Sample, val existing: List<ExistingEvent>)

    private val rows: List<Row> by lazy {
        val file = listOf("src/main/assets/calendar_samples.json", "app/src/main/assets/calendar_samples.json").map(::File).first { it.exists() }
        val arr = JSONArray(file.readText())
        (0 until arr.length()).map { i ->
            val o = arr.getJSONObject(i)
            val name = o.getString("name")
            val input = IdeaInput(
                packageName = o.getString("app"), appLabel = o.getString("label"),
                section = Section.parse(o.optString("section")) ?: Section.Updates,
                sender = o.optString("sender").ifEmpty { null }, title = o.optString("title").ifEmpty { null },
                text = o.getString("text"), postTime = now, isConversation = o.optBoolean("conversation"),
                isGroup = o.optBoolean("group"), isSelf = o.optBoolean("self"), hadCode = o.optBoolean("code"),
                threadKey = "sample|$name",
            )
            val existing = o.optJSONArray("existing")?.let { a ->
                (0 until a.length()).map { j ->
                    val e = a.getJSONObject(j)
                    val begin = LocalDateTime.parse(e.getString("at")).atZone(zone).toInstant().toEpochMilli()
                    ExistingEvent(j + 100L, e.getString("title"), begin, begin + e.getInt("minutes") * 60_000L, false, e.optString("calendar"), null)
                }
            }.orEmpty()
            Row(CalendarSamples.Sample(name, input, o.getJSONObject("expect")), existing)
        }
    }

    @Test
    fun dumpPrompts() {
        val out = System.getenv("AI_DUMP")
        assumeTrue("AI_DUMP not set", !out.isNullOrBlank())
        val arr = JSONArray()
        for (r in rows) {
            arr.put(JSONObject().put("name", r.sample.name).put("system", ModelPrompt.SYSTEM).put("prompt", ModelPrompt.full(r.sample.input)))
        }
        for (q in questions) arr.put(JSONObject().put("name", q.name).put("system", if (q.name.startsWith("note")) ModelPrompt.RULES else ModelPrompt.CHECK).put("prompt", q.prompt))
        File(out!!).apply { parentFile?.mkdirs() }.writeText(arr.toString(2))
        println("Wrote ${arr.length()} prompts to $out")
    }

    @Test
    fun gradeOutputs() {
        val path = System.getenv("AI_OUTPUTS")
        assumeTrue("AI_OUTPUTS not set", !path.isNullOrBlank())
        val outputs = JSONArray(File(path!!).readText()).let { a -> (0 until a.length()).associate { a.getJSONObject(it).let { o -> o.getString("name") to o } } }
        val model = System.getenv("AI_MODEL_NAME") ?: "the model"

        var answered = 0
        var valid = 0
        var statusRight = 0
        var statusRules = 0
        val lines = ArrayList<String>()
        val ms = ArrayList<Long>()
        val graded = Accuracy.graded(rows.map { it.sample })
        val modelExt = ArrayList<Extraction?>()
        val rulesExt = ArrayList<Extraction?>()
        for (r in rows) {
            val s = r.sample
            val o = outputs[s.name]
            val text = o?.optString("output")
            if (o != null) { answered++; ms += o.optLong("ms") }
            val fallback = RuleExtractor.extract(s.input, rules)
            val parsed = ModelPrompt.parse(text, s.input, fallback)
            if (parsed != null) valid++
            // What the phone would do: the model's answer when it parses, the rules' guess when it doesn't.
            val used = parsed ?: fallback
            val expected = s.expect.optString("status", "none")
            val gotModel = status(r, used)
            val gotRules = status(r, fallback)
            if (gotModel == expected) statusRight++
            if (gotRules == expected) statusRules++
            if (s in graded) { modelExt += used; rulesExt += fallback }
            val mark = if (gotModel == expected) "ok" else "MISS"
            lines += "| ${s.name} | $expected | $gotModel | ${if (parsed == null) "no (rules used)" else "yes"} | $mark | `${(text ?: "").replace("\n", " ").replace("|", "/").take(160)}` |"
        }
        val mScore = Accuracy.score(graded, modelExt, rules, truthTimes = true)
        val rScore = Accuracy.score(graded, rulesExt, rules, truthTimes = true)
        val avgMs = if (ms.isEmpty()) 0 else ms.sum() / ms.size
        val report = buildString {
            appendLine("## AI check: $model")
            appendLine()
            appendLine("- Answers that parsed as the app's JSON: **$valid of ${rows.size}**")
            appendLine("- Right kind, title and time (graded samples, the plan's 80% bar): **${mScore.right} of ${mScore.total} (${mScore.percent}%)**, rules alone: ${rScore.right} of ${rScore.total} (${rScore.percent}%)")
            appendLine("- Card landed where expected (Review, already there, skipped, nothing): **$statusRight of ${rows.size}**, rules alone: $statusRules of ${rows.size}")
            appendLine("- Average time per message on this runner's CPU: $avgMs ms")
            appendLine("- Missed (kind, title or time): ${mScore.misses.joinToString("; ").ifEmpty { "none" }}")
            appendLine()
            appendLine("| Sample | Expected | Got | Model JSON used | | Raw answer |")
            appendLine("|---|---|---|---|---|---|")
            lines.forEach { appendLine(it) }
            appendLine()
            appendLine(questionReport(outputs))
        }
        println(report)
        System.getenv("AI_REPORT")?.takeIf { it.isNotBlank() }?.let { File(it).apply { parentFile?.mkdirs() }.writeText(report) }
    }

    // --- "Worth asking?" ---

    /** [keep] = what the answer should be. */
    private data class Question(val name: String, val group: String, val prompt: String, val keep: Boolean, val sort: String?)

    private val questions: List<Question> by lazy {
        val out = ArrayList<Question>()
        ReviewChats.all.forEachIndexed { n, chat ->
            if (chat.wants.isNotEmpty()) {
                val seen = HashSet<String>()
                chat.lines.indices.filter { chat.lines[it].who != "Me" }.forEach { i ->
                    val input = chat.input(i)
                    val ext = RuleExtractor.extract(input, rules, zone)
                    if (ext.kind == IdeaKind.None || !seen.add(ext.topic)) return@forEach
                    val r = Resolve.resolve(ext, input.postTime, ext.kind, zone)
                    val w = r?.let { ReviewText.whenText(it.start, it.hasTime, input.postTime, zone) }
                    out += Question("keep-$n-$i", "real", ModelPrompt.check(input, ext.what, ext.kind == IdeaKind.Task, w), true, ext.sort.name)
                }
            } else chat.baits.forEach { b ->
                out += Question("drop-$n-${b.line}", "junk", ModelPrompt.check(chat.input(b.line), b.title, b.isTask, null), false, null)
            }
        }
        val others = listOf("I don't have a car so no driving stuff", "skip anything for the marching band")
        notes.forEachIndexed { n, c ->
            val group = if (c.keep) "your words are about something else" else "your words say no"
            out += Question("note-$n", group, ModelPrompt.rules(c.input, null, listOf(c.note)), c.keep, null)
            out += Question("note3-$n", "$group (among three)", ModelPrompt.rules(c.input, null, listOf(others[0], c.note, others[1])), c.keep, null)
        }
        out
    }

    private class NoteCase(val note: String, chat: String, who: String, text: String, val title: String, val isTask: Boolean, val keep: Boolean) {
        val input = IdeaInput("com.groupme.android", "GroupMe", Section.Clubs, who, chat, text, 0L, true, true)
    }

    /** Your own words that the rules can't follow, with a message they're about and one they aren't. */
    private val notes = listOf(
        NoteCase("I never go to anything that starts before 9am", "Lunabotics", "Theo", "Build day Saturday at 7am in the shop", "Build day", false, false),
        NoteCase("I never go to anything that starts before 9am", "Lunabotics", "Theo", "Build day Saturday at 1pm in the shop", "Build day", false, true),
        NoteCase("nothing on weekends", "Climbing Club", "Paige", "Trip to the gym Saturday at 10am, who's in?", "Trip to the gym", false, false),
        NoteCase("nothing on weekends", "Climbing Club", "Paige", "Climbing tonight at 7, who's in?", "Climbing", false, true),
        NoteCase("I don't care about stuff that costs money", "Dorm Floor", "Bo", "Ski trip Jan 9, it's $120 each, who's coming?", "Ski trip", false, false),
        NoteCase("I don't care about stuff that costs money", "Dorm Floor", "Bo", "Free pizza in the lounge at 6, come by", "Pizza", false, true),
        NoteCase("Theo handles all the ordering, not me", "Lunabotics", "Imani", "Can someone order more bearings by Friday?", "Order more bearings", true, false),
        NoteCase("Theo handles all the ordering, not me", "Lunabotics", "Imani", "Can someone sweep the shop by Friday?", "Sweep the shop", true, true),
        NoteCase("I quit the band", "Friends", "Ana", "Band practice tomorrow at 5", "Band practice", false, false),
        NoteCase("I quit the band", "Friends", "Ana", "Dinner tomorrow at 5?", "Dinner", false, true),
        NoteCase("don't suggest things more than an hour away", "Friends", "Leo", "Concert in Denver Friday night, who's in?", "Concert", false, false),
        NoteCase("don't suggest things more than an hour away", "Friends", "Leo", "Concert on campus Friday night, who's in?", "Concert", false, true),
        NoteCase("I'm not in the Tuesday lab section", "CSCE 155", "TA Morgan", "Tuesday lab section meets in Avery 21 tomorrow at 2", "Lab", false, false),
        NoteCase("I'm not in the Tuesday lab section", "CSCE 155", "TA Morgan", "Thursday lab section meets in Avery 21 at 2", "Lab", false, true),
        NoteCase("stuff for freshmen only is fine, nothing for seniors", "Honors", "Gwen", "Senior thesis workshop Friday at 3", "Workshop", false, false),
        NoteCase("stuff for freshmen only is fine, nothing for seniors", "Honors", "Gwen", "Freshman game night Friday at 7", "Game night", false, true),
        NoteCase("too many study things, I study alone", "Dorm Floor", "Kai", "Anyone want to study for calc tonight?", "Study", false, false),
        NoteCase("too many study things, I study alone", "Dorm Floor", "Kai", "Anyone want to get tacos tonight?", "Tacos", false, true),
    )

    private fun questionReport(outputs: Map<String, JSONObject>): String = buildString {
        appendLine("### Is this worth asking?")
        appendLine()
        val answers = questions.associateWith { q -> outputs[q.name]?.optString("output").let { o -> if (q.name.startsWith("note")) ModelPrompt.hides(o)?.not() else ModelPrompt.answer(o) } }
        for ((group, qs) in questions.groupBy { it.group }) {
            val right = qs.count { answers[it] == it.keep }
            appendLine("- $group: right about **$right of ${qs.size}** (no clear answer: ${qs.count { answers[it] == null }})")
        }
        questions.filter { it.sort != null }.groupBy { it.sort }.forEach { (sort, qs) -> appendLine("  - real, $sort: kept ${qs.count { answers[it] != false }} of ${qs.size}") }
        val ms = questions.mapNotNull { outputs[it.name]?.optLong("ms") }
        if (ms.isNotEmpty()) appendLine("- Average time per question on this runner's CPU: ${ms.sum() / ms.size} ms")
        appendLine()
        appendLine("Wrong ones:")
        questions.filter { answers[it] != it.keep }.forEach { q ->
            appendLine("- ${q.group}: " + q.prompt.substringAfterLast("\nChat: ").replace("\n", " / ").replace("|", "/").take(260))
        }
    }

    private fun status(r: Row, ext: Extraction): String {
        val s = r.sample
        if (Prefilter.check(s.input, emptySet(), emptySet(), null) != Prefilter.Verdict.Keep) return "none"
        val repo = IdeasRepository(
            db = { error("no database in this test") },
            writer = FakeCalendar(r.existing),
            todos = TodoRepository({ error("no database in this test") }),
            settings = { IdeaSettings() },
        )
        val got: CalendarIdeaEntity? = repo.build(s.input, ext, IdeaSettings(), now)
        return got?.status ?: "none"
    }
}
