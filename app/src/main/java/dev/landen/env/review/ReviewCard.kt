package dev.landen.env.review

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
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.landen.env.core.ui.overPicture
import dev.landen.env.data.CalendarIdeaEntity
import dev.landen.env.ideas.CalendarRules
import dev.landen.env.ideas.IdeasRepository
import dev.landen.env.ideas.ReviewText

/** The chat a card came from, as much of it as the Feed still has. */
data class CardChat(
    val title: String,
    val appLabel: String,
    val lines: List<Line>,
    /** A Quiet app: its text stays hidden here too, like in the Feed. */
    val hidden: Boolean = false,
    val open: () -> Unit = {},
) {
    data class Line(val who: String?, val text: String, /** The message the card is about. */ val isIt: Boolean)

    val it: Line? get() = lines.lastOrNull { l -> l.isIt } ?: lines.lastOrNull()
}

/** What you can do with a card. */
class CardActions(
    val onTodo: () -> Unit = {},
    val onCalendar: () -> Unit = {},
    val onNo: () -> Unit = {},
    /** A known event got a new place. */
    val onUpdate: () -> Unit = {},
    val onHold: () -> Unit = {},
    val onRename: () -> Unit = {},
    val onDay: () -> Unit = {},
    val onPickCalendar: (String) -> Unit = {},
)

/**
 * One suggestion. What it is, when, and why it's here; tap to read the chat around it, and to change
 * its name, day or calendar. The button that fits best is the filled one.
 */
@OptIn(ExperimentalFoundationApi::class, ExperimentalLayoutApi::class)
@Composable
internal fun ReviewCard(
    idea: CalendarIdeaEntity,
    whenLine: String,
    actions: CardActions,
    /** The chat; null when the message isn't in the Feed anymore. */
    load: suspend () -> CardChat?,
) {
    val scheme = MaterialTheme.colorScheme
    var open by remember(idea.id) { mutableStateOf(false) }
    val chat by produceState<Loaded>(Loaded(false, null), idea.id, idea.messageAt, open) { value = Loaded(true, load()) }
    val isTask = idea.kind == IdeasRepository.KIND_TASK
    val update = idea.reason?.startsWith("New place") == true
    Column(
        Modifier
            .padding(horizontal = 16.dp, vertical = 6.dp)
            .fillMaxWidth()
            .clip(RoundedCornerShape(24.dp))
            .background(scheme.surfaceContainerHigh.overPicture())
            .combinedClickable(onLongClickLabel = "Explain", onClickLabel = if (open) "Close" else "Read the chat", onClick = { open = !open }, onLongClick = actions.onHold)
            .animateContentSize()
            .padding(16.dp),
    ) {
        Text(idea.title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
        Text(whenLine, style = MaterialTheme.typography.bodyMedium, color = scheme.onSurface, modifier = Modifier.padding(top = 2.dp))
        idea.reason?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = scheme.tertiary, modifier = Modifier.padding(top = 2.dp)) }
        idea.bring?.let { Text("Bring: $it", style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant) }
        Text(ReviewText.why(idea), style = MaterialTheme.typography.labelMedium, color = scheme.primary, modifier = Modifier.padding(top = 8.dp))
        if (!open) {
            chat.chat?.takeIf { !it.hidden }?.it?.let { l ->
                Text("“${l.text}”", style = MaterialTheme.typography.bodyMedium, color = scheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        } else {
            ChatView(chat)
            FlowRow(Modifier.padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Change("Name", actions.onRename)
                Change(if (idea.startAt == null) "Pick a day" else "Day", actions.onDay)
                if (!isTask) {
                    var menu by remember { mutableStateOf(false) }
                    Box {
                        Change("Calendar: ${idea.calendar}") { menu = true }
                        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                            CalendarRules.ALLOWED.forEach { cal -> DropdownMenuItem(text = { Text(cal) }, onClick = { menu = false; actions.onPickCalendar(cal) }) }
                        }
                    }
                }
            }
        }
        Row(Modifier.fillMaxWidth().padding(top = 14.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (update) {
                Answer("Update it", true, Modifier.weight(1f), actions.onUpdate)
            } else {
                Answer("To-do", isTask, Modifier.weight(1f), actions.onTodo)
                Answer("Calendar", !isTask, Modifier.weight(1.2f), actions.onCalendar)
            }
            Answer("No", false, Modifier.weight(0.8f), actions.onNo)
        }
    }
}

private data class Loaded(val done: Boolean, val chat: CardChat?)

@Composable
private fun Answer(text: String, filled: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val m = modifier.heightIn(min = 46.dp)
    val pad = PaddingValues(horizontal = 8.dp)
    if (filled) Button(onClick = onClick, modifier = m, contentPadding = pad) { Text(text, maxLines = 1) }
    else OutlinedButton(onClick = onClick, modifier = m, contentPadding = pad) { Text(text, maxLines = 1) }
}

@Composable
private fun Change(text: String, onClick: () -> Unit) {
    Text(
        text,
        style = MaterialTheme.typography.labelLarge,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(MaterialTheme.colorScheme.surfaceContainerHighest)
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 10.dp),
    )
}

@Composable
private fun ChatView(state: Loaded) {
    val scheme = MaterialTheme.colorScheme
    val chat = state.chat
    Column(
        Modifier
            .padding(top = 8.dp)
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(scheme.surfaceContainerHighest)
            .padding(12.dp),
    ) {
        when {
            !state.done -> Text("Loading…", style = MaterialTheme.typography.bodyMedium, color = scheme.onSurfaceVariant)
            chat == null -> Text("The message isn't in the Feed anymore, so there's nothing more to show.", style = MaterialTheme.typography.bodyMedium, color = scheme.onSurfaceVariant)
            chat.hidden -> Text("${chat.appLabel} is a quiet app, so its text stays hidden. Open it to read the message.", style = MaterialTheme.typography.bodyMedium, color = scheme.onSurfaceVariant)
            else -> {
                Text(chat.title, style = MaterialTheme.typography.labelLarge, color = scheme.primary)
                chat.lines.forEach { l ->
                    Text(
                        if (l.who != null) "${l.who}: ${l.text}" else l.text,
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = if (l.isIt) FontWeight.SemiBold else null,
                        color = if (l.isIt) scheme.onSurface else scheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                }
            }
        }
        if (chat != null) TextButton(onClick = chat.open, modifier = Modifier.padding(top = 4.dp)) { Text("Open in ${chat.appLabel}") }
    }
}
