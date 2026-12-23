package dev.landen.env.rooms

import android.text.format.DateFormat
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.landen.env.cards.CalendarDays
import dev.landen.env.cards.CalendarEvent
import dev.landen.env.cards.GoogleCalendar
import dev.landen.env.core.AppContainer
import dev.landen.env.core.ui.Dimens
import dev.landen.env.core.ui.EmptyState
import dev.landen.env.core.ui.EnvPanel
import dev.landen.env.core.ui.SectionLabel
import dev.landen.env.core.ui.WhileVisible
import dev.landen.env.core.ui.overPicture
import dev.landen.env.core.ui.rememberHaptics
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Date
import java.util.Locale

/** The two halves of Plans. */
enum class PlansSide(val title: String) { Todo("To-do"), Calendar("Calendar") }

/**
 * Plans: what you have to do and what's on your calendar, one room with a switch at the top.
 * [todo] is the To-do screen; it's handed the switch to put under its title.
 */
@Composable
fun PlansRoom(
    container: AppContainer,
    side: PlansSide,
    onSide: (PlansSide) -> Unit,
    onOpenSettings: () -> Unit,
    todo: @Composable (header: @Composable () -> Unit) -> Unit,
) {
    // Half a to-do you've typed is still there after a look at the calendar.
    val kept = rememberSaveableStateHolder()
    AnimatedContent(
        targetState = side,
        transitionSpec = { fadeIn(tween(160)) togetherWith fadeOut(tween(120)) },
        label = "plans",
    ) { shown ->
        val header = @Composable { SideSwitch(side, onSide) }
        kept.SaveableStateProvider(shown) {
            when (shown) {
                PlansSide.Todo -> todo(header)
                PlansSide.Calendar -> CalendarSide(container, onOpenSettings, header)
            }
        }
    }
}

@Composable
internal fun SideSwitch(side: PlansSide, onSide: (PlansSide) -> Unit) {
    val haptics = rememberHaptics()
    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().padding(horizontal = Dimens.ScreenPad, vertical = 8.dp)) {
        PlansSide.entries.forEachIndexed { i, s ->
            SegmentedButton(
                selected = s == side,
                onClick = { if (s != side) { haptics.tick(); onSide(s) } },
                shape = SegmentedButtonDefaults.itemShape(i, PlansSide.entries.size),
                colors = SegmentedButtonDefaults.colors(inactiveContainerColor = MaterialTheme.colorScheme.surface.overPicture()),
            ) { Text(s.title) }
        }
    }
}

/** Your next week, from every calendar on the phone (the ones the Now card reads). */
@Composable
private fun CalendarSide(container: AppContainer, onOpenSettings: () -> Unit, header: @Composable () -> Unit) {
    val context = LocalContext.current
    val settings by container.settings.state.collectAsStateWithLifecycle()
    var events by remember { mutableStateOf<List<CalendarEvent>?>(null) }
    var allowed by remember { mutableStateOf(true) }
    val timeFormat = remember { DateFormat.getTimeFormat(context) }
    WhileVisible(settings.calendarIds) {
        while (true) {
            withContext(Dispatchers.IO) {
                runCatching {
                    allowed = container.calendar.hasPermission()
                    events = if (allowed) container.calendar.upcoming(settings.calendarIds, days = 7) else emptyList()
                }
            }
            delay(60_000)
        }
    }
    val zone = ZoneId.systemDefault()
    val now = System.currentTimeMillis()
    val days = remember(events) { CalendarDays.group(events.orEmpty(), now, zone) }
    EnvPanel(title = "Calendar", subtitle = "Your next 7 days, from Google Calendar", onBack = null) {
        header()
        when {
            !allowed -> Box(Modifier.fillMaxSize().padding(Dimens.ScreenPad)) {
                Column {
                    EmptyState(Icons.Filled.DateRange, "Calendar is off", "Allow calendar access in Settings and your Google Calendar week shows up here.")
                    Spacer(Modifier.height(12.dp))
                    FilledTonalButton(onClick = onOpenSettings, modifier = Modifier.align(Alignment.CenterHorizontally)) { Text("Open Settings") }
                }
            }
            events == null -> Unit
            days.isEmpty() -> EmptyState(Icons.Filled.DateRange, "Nothing coming up", "Your next 7 days are clear.", Modifier.padding(Dimens.ScreenPad))
            else -> LazyColumn(Modifier.weight(1f).fillMaxWidth(), contentPadding = PaddingValues(bottom = 24.dp)) {
                days.forEach { (day, list) ->
                    item(key = "d$day") { SectionLabel(dayName(day)) }
                    items(list, key = { "e${it.id}-${it.begin}" }) { e ->
                        Row(
                            Modifier.fillMaxWidth().clickable(onClickLabel = "Open in Google Calendar") { GoogleCalendar.open(context, e) }
                                .padding(horizontal = Dimens.ScreenPad, vertical = 6.dp),
                            verticalAlignment = Alignment.Top,
                        ) {
                            Text(
                                when {
                                    e.allDay -> "All day"
                                    CalendarDays.startedEarlier(e, now, zone) -> "Until ${timeFormat.format(Date(e.end))}".takeIf { e.end - now < 24 * 3_600_000L } ?: "All day"
                                    else -> timeFormat.format(Date(e.begin))
                                },
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.width(76.dp),
                            )
                            Column(Modifier.weight(1f)) {
                                Text(e.title, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurface, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                val sub = listOfNotNull(e.location?.takeIf { it.isNotBlank() }, e.calendarName).joinToString(" · ")
                                if (sub.isNotEmpty()) Text(sub, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun dayName(day: LocalDate): String {
    val today = LocalDate.now()
    return when (day) {
        today -> "Today"
        today.plusDays(1) -> "Tomorrow"
        else -> DateTimeFormatter.ofPattern("EEEE, MMM d", Locale.getDefault()).format(day)
    }
}
