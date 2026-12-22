package dev.landen.env.review

import android.Manifest
import android.text.format.DateFormat
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.landen.env.core.AppContainer
import dev.landen.env.core.ui.EnvPanel
import dev.landen.env.core.ui.Notice
import dev.landen.env.core.ui.SectionLabel
import dev.landen.env.core.ui.Tone
import dev.landen.env.core.ui.rememberHaptics
import dev.landen.env.data.CalendarIdeaEntity
import dev.landen.env.data.FeedItemEntity
import dev.landen.env.ideas.CalendarRules
import dev.landen.env.ideas.IdeaStatus
import dev.landen.env.ideas.IdeasRepository
import dev.landen.env.ideas.ReviewText
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * The Review room, above To-do: where the app asks about calendar ideas instead of sending
 * notifications. One question per card. Add writes it to that calendar now; nothing is written
 * until you tap. Long-press a card for "Always ask for this chat" or "Never from this chat".
 */
@OptIn(ExperimentalFoundationApi::class, ExperimentalLayoutApi::class)
@Composable
fun ReviewScreen(container: AppContainer, onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val haptics = rememberHaptics()
    val is24h = remember { DateFormat.is24HourFormat(context) }
    val waiting by remember { container.ideas.observeReview().catch { emit(emptyList()) } }.collectAsStateWithLifecycle(emptyList())
    val skipped by remember { container.ideas.observeSkipped().catch { emit(emptyList()) } }.collectAsStateWithLifecycle(emptyList())
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) { while (true) { delay(60_000); now = System.currentTimeMillis() } }
    var notice by remember { mutableStateOf<String?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var editing by remember { mutableStateOf<CalendarIdeaEntity?>(null) }
    var menuFor by remember { mutableStateOf<Long?>(null) }
    var showSkipped by remember { mutableStateOf(false) }
    var pending by remember { mutableStateOf<(() -> Unit)?>(null) }

    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
        val ok = result.values.all { it }
        if (ok) pending?.invoke() else error = "Phone Env needs calendar access to add events. You can allow it in Setup."
        pending = null
    }

    fun flash(text: String) {
        notice = text
        scope.launch { delay(3_000); if (notice == text) notice = null }
    }

    fun run(label: String, block: suspend () -> String?) {
        error = null
        scope.launch {
            val why = withContext(Dispatchers.IO) { runCatching { block() }.getOrElse { "Something went wrong (${it.javaClass.simpleName})." } }
            if (why == null) { haptics.confirm(); flash(label) } else { haptics.reject(); error = why }
        }
    }

    fun withCalendar(block: () -> Unit) {
        if (container.calendarWriter.canWrite()) block() else {
            pending = block
            permission.launch(arrayOf(Manifest.permission.READ_CALENDAR, Manifest.permission.WRITE_CALENDAR))
        }
    }

    val ordered = remember(waiting, now) { ReviewText.order(waiting, now) }
    val subtitle = if (ordered.isEmpty()) "All caught up" else "${ordered.size} waiting"

    EnvPanel(title = "Review", subtitle = subtitle, onBack = onBack) {
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 32.dp)) {
            notice?.let { n -> item("notice") { Notice(n, tone = Tone.Success) } }
            error?.let { e -> item("error") { Notice(e, tone = Tone.Error) } }
            if (ordered.isEmpty()) {
                item("empty") {
                    Column(Modifier.padding(24.dp)) {
                        Text("Nothing to review.", style = MaterialTheme.typography.titleMedium)
                        Text(
                            "When a message mentions a plan, the question about it shows up here instead of as a notification. " +
                                "Nothing goes on your calendar until you tap Add.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(top = 8.dp),
                        )
                    }
                }
            }
            items(ordered, key = { it.id }) { idea ->
                Box {
                    IdeaCard(
                        idea = idea,
                        question = ReviewText.question(idea, now, is24h = is24h, terms = container.ideaSettings().terms),
                        container = container,
                        onLongPress = { haptics.longPress(); menuFor = idea.id },
                        onEdit = { editing = idea },
                        onCalendar = { cal -> scope.launch(Dispatchers.IO) { runCatching { container.ideas.save(idea.copy(calendar = cal)) } } },
                        onAdd = {
                            withCalendar {
                                if (idea.reason?.startsWith("New place") == true) run("Updated ${idea.title}") { container.ideas.updateEvent(idea.id) }
                                else run(if (idea.kind == IdeasRepository.KIND_TASK) "Added to To-do" else "Added to ${idea.calendar}") { container.ideas.add(idea.id) }
                            }
                        },
                        onTask = { run("Added as a task") { container.ideas.taskInstead(idea.id) } },
                        onNotGoing = { run("Got it, not going") { container.ideas.notGoing(idea.id); null } },
                        onAlready = { run("Okay, it's already there") { container.ideas.alreadyOnIt(idea.id); null } },
                    )
                    DropdownMenu(expanded = menuFor == idea.id, onDismissRequest = { menuFor = null }) {
                        DropdownMenuItem(
                            text = { Text("Always ask for this chat") },
                            onClick = {
                                menuFor = null
                                container.settings.update { it.copy(ideasAlwaysAsk = it.ideasAlwaysAsk + idea.sourceKey) }
                                run("${idea.chatName ?: idea.sourceLabel} will always ask") { null }
                            },
                        )
                        DropdownMenuItem(
                            text = { Text("Never from this chat") },
                            onClick = {
                                menuFor = null
                                container.settings.update { it.copy(ideasSkipChats = it.ideasSkipChats + idea.sourceKey) }
                                run("Won't scan ${idea.chatName ?: idea.sourceLabel} for plans") { container.ideas.dropWaitingFrom(idea.sourceKey); null }
                            },
                        )
                    }
                }
            }
            if (skipped.isNotEmpty()) {
                item("skipped-label") {
                    Row(Modifier.fillMaxWidth().clickable { showSkipped = !showSkipped }) {
                        SectionLabel("Skipped this week", trailing = "${skipped.size} · ${if (showSkipped) "hide" else "show"}")
                    }
                }
                if (showSkipped) {
                    items(skipped, key = { "s-${it.id}" }) { idea ->
                        SkippedRow(idea, now, is24h) {
                            run("Moved to Review") { container.ideas.save(idea.copy(status = IdeaStatus.REVIEW, reason = "You asked to see it", decidedAt = null)); null }
                        }
                    }
                }
            }
        }
    }

    editing?.let { idea ->
        var text by remember(idea.id) { mutableStateOf(idea.title) }
        AlertDialog(
            onDismissRequest = { editing = null },
            title = { Text("Name") },
            text = { OutlinedTextField(value = text, onValueChange = { text = it.take(120) }, singleLine = true) },
            confirmButton = {
                TextButton(onClick = {
                    editing = null
                    scope.launch(Dispatchers.IO) { runCatching { container.ideas.save(idea.copy(title = text.trim().ifEmpty { idea.title })) } }
                }) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { editing = null }) { Text("Cancel") } },
        )
    }
}

@OptIn(ExperimentalFoundationApi::class, ExperimentalLayoutApi::class)
@Composable
private fun IdeaCard(
    idea: CalendarIdeaEntity,
    question: String,
    container: AppContainer,
    onLongPress: () -> Unit,
    onEdit: () -> Unit,
    onCalendar: (String) -> Unit,
    onAdd: () -> Unit,
    onTask: () -> Unit,
    onNotGoing: () -> Unit,
    onAlready: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    // One line of the message, read from the Feed row (nothing is copied into Review). Quiet apps show none.
    val line by produceState<String?>(null, idea.feedItemId) {
        value = idea.feedItemId?.let { id ->
            withContext(Dispatchers.IO) {
                runCatching {
                    val item = container.database().feed().get(id)
                    if (item == null || item.packageName in container.settings.current.quietApps) null else item.preview
                }.getOrNull()
            }
        }
    }
    var calendarMenu by remember { mutableStateOf(false) }
    // Tap the card to read the whole message it came from.
    var expanded by remember(idea.id) { mutableStateOf(false) }
    val full by produceState<FullMessage?>(null, idea.feedItemId, expanded) {
        if (!expanded) return@produceState
        value = withContext(Dispatchers.IO) { runCatching { loadFull(container, idea) }.getOrNull() } ?: FullMessage.Gone
    }
    Column(
        Modifier
            .padding(horizontal = 16.dp, vertical = 6.dp)
            .fillMaxWidth()
            .clip(RoundedCornerShape(24.dp))
            .background(scheme.surfaceContainerHigh)
            .combinedClickable(onClick = { expanded = !expanded }, onLongClick = onLongPress)
            .animateContentSize()
            .padding(16.dp),
    ) {
        Text(question, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
        val from = listOfNotNull(idea.sourceLabel, idea.chatName ?: idea.sender).distinct().joinToString(" · ")
        Text(from, style = MaterialTheme.typography.labelMedium, color = scheme.primary, modifier = Modifier.padding(top = 6.dp))
        if (!expanded) {
            line?.takeIf { it.isNotBlank() }?.let {
                Text(it, style = MaterialTheme.typography.bodyMedium, color = scheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Text("Tap to read the message", style = MaterialTheme.typography.labelSmall, color = scheme.onSurfaceVariant.copy(alpha = 0.7f), modifier = Modifier.padding(top = 2.dp))
        } else {
            FullMessageView(full, onOpen = {
                val item = (full as? FullMessage.Shown)?.item ?: (full as? FullMessage.Quiet)?.item
                if (item != null) container.actions.open(item)
            })
        }
        Spacer(Modifier.height(10.dp))
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (idea.kind != IdeasRepository.KIND_TASK) {
                Box {
                    Pill(idea.calendar) { calendarMenu = true }
                    DropdownMenu(expanded = calendarMenu, onDismissRequest = { calendarMenu = false }) {
                        CalendarRules.ALLOWED.forEach { cal ->
                            DropdownMenuItem(text = { Text(cal) }, onClick = { calendarMenu = false; onCalendar(cal) })
                        }
                    }
                }
            }
            Pill(idea.title, modifier = Modifier.weight(1f, fill = false), onClick = onEdit)
        }
        idea.reason?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant, modifier = Modifier.padding(top = 8.dp)) }
        idea.bring?.let { Text("Bring: $it", style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant) }
        Spacer(Modifier.height(12.dp))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            val update = idea.reason?.startsWith("New place") == true
            Button(onClick = onAdd, modifier = Modifier.heightIn(min = 44.dp)) { Text(if (update) "Update it" else "Add") }
            if (idea.kind != IdeasRepository.KIND_TASK) OutlinedButton(onClick = onTask, modifier = Modifier.heightIn(min = 44.dp)) { Text("Task instead") }
            OutlinedButton(onClick = onNotGoing, modifier = Modifier.heightIn(min = 44.dp)) { Text(if (idea.kind == IdeasRepository.KIND_TASK) "No" else "Not going") }
            if (idea.kind != IdeasRepository.KIND_TASK) OutlinedButton(onClick = onAlready, modifier = Modifier.heightIn(min = 44.dp)) { Text("Already on it") }
        }
    }
}

@Composable
private fun Pill(text: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Text(
        text,
        style = MaterialTheme.typography.labelLarge,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = modifier
            .clip(RoundedCornerShape(50))
            .background(MaterialTheme.colorScheme.surfaceContainerHighest)
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 8.dp),
    )
}

@Composable
private fun SkippedRow(idea: CalendarIdeaEntity, now: Long, is24h: Boolean, onAsk: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(idea.title, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            val w = ReviewText.whenText(idea.startAt, idea.hasTime, now, is24h = is24h)
            Text(listOfNotNull(w, idea.reason).joinToString(" · "), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Spacer(Modifier.width(8.dp))
        TextButton(onClick = onAsk) { Text("Ask me") }
    }
}

/** What tapping a Review card shows: the message the idea came from. */
private sealed interface FullMessage {
    data class Shown(val item: FeedItemEntity, val lines: List<Pair<String?, String>>) : FullMessage
    /** A Quiet app: its text stays hidden here too, like in the Feed. */
    data class Quiet(val item: FeedItemEntity) : FullMessage
    /** The Feed row is gone (cleared long ago, or it came from Share). */
    data object Gone : FullMessage
}

private suspend fun loadFull(container: AppContainer, idea: CalendarIdeaEntity): FullMessage {
    val id = idea.feedItemId ?: return FullMessage.Gone
    val item = container.database().feed().get(id) ?: return FullMessage.Gone
    if (item.packageName in container.settings.current.quietApps) return FullMessage.Quiet(item)
    val messages = container.database().feed().recentMessages(id, limit = 12).reversed()
    val lines = if (messages.isNotEmpty()) {
        messages.map { m -> (if (m.isSelf) "You" else m.sender.takeIf { item.isGroup || it != item.title }) to m.text }
    } else {
        listOf(null to item.preview)
    }
    return FullMessage.Shown(item, lines.filter { it.second.isNotBlank() })
}

@Composable
private fun FullMessageView(full: FullMessage?, onOpen: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Column(
        Modifier
            .padding(top = 10.dp)
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(scheme.surfaceContainerHighest)
            .padding(12.dp),
    ) {
        when (full) {
            null -> Text("Loading…", style = MaterialTheme.typography.bodyMedium, color = scheme.onSurfaceVariant)
            FullMessage.Gone -> Text(
                "The message isn't in the Feed anymore, so there's nothing more to show.",
                style = MaterialTheme.typography.bodyMedium,
                color = scheme.onSurfaceVariant,
            )
            is FullMessage.Quiet -> Text(
                "${full.item.appLabel} is a quiet app, so its text stays hidden. Open it to read the message.",
                style = MaterialTheme.typography.bodyMedium,
                color = scheme.onSurfaceVariant,
            )
            is FullMessage.Shown -> {
                Text(full.item.title, style = MaterialTheme.typography.labelLarge, color = scheme.primary)
                full.lines.forEach { (who, text) ->
                    Text(
                        if (who != null) "$who: $text" else text,
                        style = MaterialTheme.typography.bodyMedium,
                        color = scheme.onSurface,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                }
            }
        }
        if (full is FullMessage.Shown || full is FullMessage.Quiet) {
            val label = (full as? FullMessage.Shown)?.item?.appLabel ?: (full as FullMessage.Quiet).item.appLabel
            TextButton(onClick = onOpen, modifier = Modifier.padding(top = 4.dp)) { Text("Open in $label") }
        }
    }
}
