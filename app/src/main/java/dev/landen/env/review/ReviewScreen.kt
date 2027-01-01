package dev.landen.env.review

import android.Manifest
import android.text.format.DateFormat
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.landen.env.core.AppContainer
import dev.landen.env.core.ui.EnvIcons
import dev.landen.env.core.ui.EnvPanel
import dev.landen.env.core.ui.EmptyState
import dev.landen.env.core.ui.Notice
import dev.landen.env.core.ui.SectionLabel
import dev.landen.env.core.ui.Tone
import dev.landen.env.core.ui.rememberHaptics
import dev.landen.env.core.ui.rememberZone
import dev.landen.env.data.CalendarIdeaEntity
import dev.landen.env.feed.MessageBar
import dev.landen.env.ideas.CardFacts
import dev.landen.env.ideas.IdeaTime
import dev.landen.env.ideas.IdeasRepository
import dev.landen.env.ideas.ReviewText
import dev.landen.env.todo.DueDatePicker
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.temporal.ChronoUnit

/** What just happened, and how to take it back. */
private data class Said(val text: String, val undo: (suspend () -> String?)? = null)

/**
 * The Review room, above Plans: every suggestion from a message, to-do or plan, in one list. Each card
 * takes one answer: To-do, Calendar or No. Nothing is added until you tap. Hold a card to say in your
 * own words what you want less or more of.
 */
@Composable
fun ReviewScreen(container: AppContainer, onOpenLearned: () -> Unit, onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val haptics = rememberHaptics()
    val is24h = remember { DateFormat.is24HourFormat(context) }
    val zone = rememberZone()
    val waiting by remember { container.ideas.observeReview().catch { emit(emptyList()) } }.collectAsStateWithLifecycle(emptyList())
    val skipped by remember { container.ideas.observeSkipped().catch { emit(emptyList()) } }.collectAsStateWithLifecycle(emptyList())
    val checking by remember { container.ideas.observeCheckingCount().catch { emit(0) } }.collectAsStateWithLifecycle(0)
    val taught by container.tastes.all.collectAsStateWithLifecycle()
    val settings by container.settings.state.collectAsStateWithLifecycle()
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) { while (true) { delay(60_000); now = System.currentTimeMillis() } }
    var said by remember { mutableStateOf<Said?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var renaming by remember { mutableStateOf<CalendarIdeaEntity?>(null) }
    /** Picking a day for a card, and whether it goes on the calendar right after. */
    var dayFor by remember { mutableStateOf<Pair<CalendarIdeaEntity, Boolean>?>(null) }
    var held by remember { mutableStateOf<Pair<CalendarIdeaEntity, CardFacts>?>(null) }
    var showSkipped by remember { mutableStateOf(false) }
    var pending by remember { mutableStateOf<(() -> Unit)?>(null) }

    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
        val ok = result.values.all { it }
        if (ok) pending?.invoke() else error = "Phone Env needs calendar access to add events. You can allow it in Settings → Calendar and to-dos."
        pending = null
    }
    LaunchedEffect(said) {
        val s = said ?: return@LaunchedEffect
        delay(if (s.undo != null) 7_000 else 3_000)
        said = null
    }

    /** [block] returns what went wrong, or what to say. */
    fun answer(block: suspend () -> Pair<String?, Said?>) {
        error = null
        scope.launch {
            val (why, done) = withContext(Dispatchers.IO) { runCatching { block() }.getOrElse { "Something went wrong (${it.javaClass.simpleName})." to null } }
            if (why == null) { haptics.confirm(); said = done } else { haptics.reject(); error = why }
        }
    }
    fun run(label: String, block: suspend () -> String?) = answer { block() to Said(label) }
    fun change(block: suspend () -> Unit) { scope.launch(Dispatchers.IO) { runCatching { block() } } }

    fun withCalendar(block: () -> Unit) {
        if (container.calendarWriter.canWrite()) block() else {
            pending = block
            permission.launch(arrayOf(Manifest.permission.READ_CALENDAR, Manifest.permission.WRITE_CALENDAR))
        }
    }

    val ordered = remember(waiting, now) { ReviewText.order(waiting, now) }
    val subtitle = if (ordered.isEmpty()) "All caught up" else "${ordered.size} waiting"

    Box(Modifier.fillMaxSize()) {
        EnvPanel(title = "Review", subtitle = subtitle, onBack = onBack) {
            LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 96.dp)) {
                error?.let { e -> item("error") { Notice(e, tone = Tone.Error) } }
                if (ordered.isNotEmpty() && taught.isEmpty()) {
                    item("hint") { Small("Hold a card to tell me what to suggest less or more.") }
                }
                if (checking > 0) {
                    item("checking") {
                        Row(Modifier.fillMaxWidth().padding(start = 24.dp, end = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                if (checking == 1) "The phone's AI is looking at 1 more" else "The phone's AI is looking at $checking more",
                                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f),
                            )
                            TextButton(onClick = { change { container.ideas.showUnchecked() } }) { Text("Show now") }
                        }
                    }
                }
                if (ordered.isEmpty()) {
                    item("empty") {
                        EmptyState(
                            icon = EnvIcons.Inbox,
                            title = "Nothing to review",
                            body = "When someone needs something from you or there's a plan you might join, it shows up here. Nothing is added until you tap.",
                        )
                    }
                }
                items(ordered, key = { it.id }) { idea ->
                    ReviewCard(
                        idea = idea,
                        whenLine = ReviewText.line(idea, now, zone, is24h = is24h, terms = container.ideaSettings().terms),
                        load = { withContext(Dispatchers.IO) { runCatching { loadChat(container, idea) }.getOrNull() } },
                        actions = CardActions(
                            onTodo = { run("Added to To-do") { container.ideas.taskInstead(idea.id) } },
                            onCalendar = {
                                if (idea.startAt == null) dayFor = idea to true
                                else withCalendar { run("Added to ${idea.calendar}") { container.ideas.planInstead(idea.id) } }
                            },
                            onNo = {
                                answer {
                                    val (why, text) = container.ideas.no(idea.id)
                                    why to Said(text) { container.ideas.undoNo(idea.id) }
                                }
                            },
                            onUpdate = { withCalendar { run("Updated ${idea.title}") { container.ideas.updateEvent(idea.id) } } },
                            onHold = {
                                haptics.longPress()
                                scope.launch { held = withContext(Dispatchers.IO) { runCatching { container.ideas.factsOf(idea) }.getOrNull() }?.let { idea to it } }
                            },
                            onRename = { renaming = idea },
                            onDay = { dayFor = idea to false },
                            onPickCalendar = { cal -> change { container.ideas.edit(idea.id) { it.copy(calendar = cal) } } },
                        ),
                    )
                }
                if (skipped.isNotEmpty()) {
                    item("skipped-label") {
                        Row(Modifier.fillMaxWidth().clickable { showSkipped = !showSkipped }) {
                            SectionLabel("Skipped this week", trailing = "${skipped.size} · ${if (showSkipped) "hide" else "show"}")
                        }
                    }
                    if (showSkipped) {
                        items(skipped, key = { "s-${it.id}" }) { idea ->
                            SkippedRow(idea, now, zone, is24h) { run("Moved to Review") { container.ideas.backToReview(idea.id) } }
                        }
                    }
                }
            }
        }
        MessageBar(
            message = said?.text,
            onUndo = said?.undo?.let { undo -> { said = null; answer { undo() to null } } },
            onClose = { said = null },
            modifier = Modifier.align(Alignment.BottomCenter),
        )
    }

    held?.let { (idea, facts) ->
        fun done(block: () -> Unit) { held = null; block() }
        ExplainSheet(
            facts = facts,
            onSave = { taste ->
                done {
                    answer {
                        val gone = container.ideas.teach(taste)
                        null to Said(if (gone == 0) "Got it" else if (gone == 1) "Got it. 1 card put away" else "Got it. $gone cards put away") { container.ideas.unteach(taste); null }
                    }
                }
            },
            onAlready = { done { run("Okay, you have it") { container.ideas.alreadyOnIt(idea.id) } } },
            onNeverChat = {
                done {
                    answer {
                        container.settings.update { it.copy(ideasSkipChats = it.ideasSkipChats + facts.place) }
                        container.ideas.dropWaitingFrom(facts.place)
                        null to Said("Won't read ${facts.placeName}") { container.settings.update { it.copy(ideasSkipChats = it.ideasSkipChats - facts.place) }; container.ideas.bringBackFrom(facts.place); null }
                    }
                }
            }.takeIf { !idea.fromShare },
            onAlwaysAsk = {
                done {
                    container.settings.update { it.copy(ideasAlwaysAsk = it.ideasAlwaysAsk + idea.sourceKey) }
                    said = Said("${facts.placeName} will always ask")
                }
            }.takeIf { settings.ideasAutoAdd && !idea.fromShare },
            onOpenLearned = { done(onOpenLearned) },
            onClose = { held = null },
        )
    }

    dayFor?.let { (idea, thenAdd) ->
        DueDatePicker(
            initial = idea.startAt?.let { IdeaTime.day(it, idea.hasTime) },
            onPick = { d ->
                dayFor = null
                if (d != null) {
                    if (thenAdd) withCalendar {
                        run("Added to ${idea.calendar}") { container.ideas.edit(idea.id) { it.onDay(d) }; container.ideas.planInstead(idea.id) }
                    } else change { container.ideas.edit(idea.id) { it.onDay(d) } }
                }
            },
            onDismiss = { dayFor = null },
        )
    }

    renaming?.let { idea ->
        var text by remember(idea.id) { mutableStateOf(idea.title) }
        AlertDialog(
            onDismissRequest = { renaming = null },
            title = { Text("Name") },
            text = { OutlinedTextField(value = text, onValueChange = { text = it.take(120) }, singleLine = true) },
            confirmButton = {
                TextButton(onClick = {
                    renaming = null
                    change { container.ideas.edit(idea.id) { it.copy(title = text.trim().ifEmpty { it.title }) } }
                }) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { renaming = null }) { Text("Cancel") } },
        )
    }
}

/** The same card on another day: a time stays, and without one it's the end of that day. */
internal fun CalendarIdeaEntity.onDay(d: LocalDate, zone: ZoneId = IdeaTime.phone()): CalendarIdeaEntity {
    val old = startAt?.takeIf { hasTime }?.let { Instant.ofEpochMilli(it).atZone(zone) }
    val start = d.atTime(old?.toLocalTime() ?: LocalTime.of(23, 59)).atZone(zone)
    val end = endAt?.takeIf { old != null }?.let { e -> start.plus(ChronoUnit.MINUTES.between(old, Instant.ofEpochMilli(e).atZone(zone)), ChronoUnit.MINUTES).toInstant().toEpochMilli() }
    return copy(startAt = start.toInstant().toEpochMilli(), endAt = end, repeats = repeats && old?.dayOfWeek == d.dayOfWeek)
}

@Composable
private fun Small(text: String) = Text(
    text,
    style = MaterialTheme.typography.bodySmall,
    color = MaterialTheme.colorScheme.onSurfaceVariant,
    modifier = Modifier.padding(horizontal = 24.dp, vertical = 4.dp),
)

@Composable
private fun SkippedRow(idea: CalendarIdeaEntity, now: Long, zone: ZoneId, is24h: Boolean, onAsk: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(idea.title, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            val w = ReviewText.whenText(idea.startAt, idea.hasTime, now, zone, is24h)
            Text(listOfNotNull(w, idea.chatName ?: idea.sender, idea.reason).joinToString(" · "), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        Spacer(Modifier.width(8.dp))
        TextButton(onClick = onAsk) { Text("Ask me") }
    }
}

/** The chat around a card, read back from the Feed (nothing is copied into Review). */
private suspend fun loadChat(container: AppContainer, idea: CalendarIdeaEntity): CardChat? {
    val id = idea.feedItemId ?: return null
    val feed = container.database().feed()
    val item = feed.get(id) ?: return null
    val open: () -> Unit = { container.actions.open(item) }
    if (item.packageName in container.settings.current.quietApps) return CardChat(item.title, item.appLabel, emptyList(), hidden = true, open = open)
    val all = feed.recentMessages(id, limit = 60).reversed().filter { it.text.isNotBlank() }
    if (all.isEmpty()) return CardChat(item.title, item.appLabel, listOf(CardChat.Line(null, item.preview, true)).filter { it.text.isNotBlank() }, open = open)
    // The message it's about, with a little before and after it.
    val at = all.indexOfLast { !it.isSelf && (if (idea.messageAt != null) it.time == idea.messageAt else it.time <= idea.createdAt) }
    val from = if (at >= 0) (at - 8).coerceAtLeast(0) else (all.size - 12).coerceAtLeast(0)
    val lines = all.withIndex().filter { it.index >= from && (at < 0 || it.index <= at + 6) }
        .map { (i, m) -> CardChat.Line(if (m.isSelf) "You" else m.sender.takeIf { item.isGroup || it != item.title }, m.text, i == at) }
    return CardChat(item.title, item.appLabel, lines, open = open)
}
