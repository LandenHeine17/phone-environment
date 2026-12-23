package dev.landen.env.rooms

import android.text.format.DateFormat
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.landen.env.R
import dev.landen.env.cards.CalendarDays
import dev.landen.env.cards.CalendarEvent
import dev.landen.env.cards.GoogleCalendar
import dev.landen.env.core.AppContainer
import dev.landen.env.core.ui.Dimens
import dev.landen.env.core.ui.EmptyState
import dev.landen.env.core.ui.EnvCard
import dev.landen.env.core.ui.EnvPanel
import dev.landen.env.core.ui.WhileVisible
import dev.landen.env.core.ui.SectionLabel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Date
import java.util.Locale

/**
 * The optional rooms you can put on the map (Settings → Rooms, or "Add or remove rooms" in the
 * zoomed-out view): your week from the calendar, a notes page, what's playing, and the weather.
 */

/** Your next week, from every calendar on the phone (the ones the Now card reads). */
@Composable
fun CalendarRoom(container: AppContainer, onOpenSettings: () -> Unit) {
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

/** One page of notes that saves as you type. */
@Composable
fun NotesRoom(container: AppContainer) = NotesPage(container.notes)

@Composable
internal fun NotesPage(notes: NotesStore) {
    val text by notes.text.collectAsStateWithLifecycle()
    var draft by remember { mutableStateOf(text) }
    // What was saved when the draft last matched it, to tell your typing from a change made elsewhere.
    var saved by remember { mutableStateOf(text) }
    LaunchedEffect(text) {
        // A restored backup adds to the page: show it, unless you're in the middle of a word.
        if (draft == saved) draft = text
        saved = text
    }
    LaunchedEffect(draft) {
        delay(400)
        if (draft != notes.text.value) notes.set(draft)
    }
    // The last keystrokes are saved right here when the room goes away mid-word.
    DisposableEffect(Unit) {
        onDispose { if (draft != saved && draft != notes.text.value) notes.set(draft) }
    }
    EnvPanel(
        title = "Notes",
        subtitle = if (draft.isBlank()) "Saves as you type" else "${draft.trim().lines().size} lines",
        onBack = null,
    ) {
        OutlinedTextField(
            value = draft,
            onValueChange = { draft = it.take(NotesStore.MAX) },
            modifier = Modifier.weight(1f).fillMaxWidth().padding(horizontal = Dimens.ScreenPad, vertical = 8.dp).imePadding(),
            placeholder = { Text("Lists, ideas, anything") },
            textStyle = MaterialTheme.typography.bodyLarge,
            colors = TextFieldDefaults.colors(
                focusedContainerColor = Color.Black.copy(alpha = 0.18f),
                unfocusedContainerColor = Color.Black.copy(alpha = 0.12f),
            ),
        )
    }
}

/** What's playing, big, with the controls. */
@Composable
fun MusicRoom(container: AppContainer, onOpenApp: (String) -> Unit) {
    val np by container.music.state.collectAsStateWithLifecycle()
    EnvPanel(title = "Music", subtitle = np?.let { if (it.isPlaying) "Playing" else "Paused" } ?: "Nothing playing", onBack = null) {
        val playing = np
        if (playing == null) {
            EmptyState(Icons.Filled.PlayArrow, "Nothing playing right now", "Start something in any music app and it shows up here with its controls.", Modifier.padding(Dimens.ScreenPad))
            return@EnvPanel
        }
        Column(
            Modifier.weight(1f).fillMaxWidth().padding(horizontal = 32.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            val art = playing.art
            if (art != null) {
                Image(art, contentDescription = null, modifier = Modifier.fillMaxWidth(0.8f).aspectRatio(1f).clip(RoundedCornerShape(28.dp)))
                Spacer(Modifier.height(28.dp))
            }
            Text(
                playing.title,
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.clickable { container.music.open(onOpenApp) },
            )
            playing.artist?.let { Text(it, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis) }
            Spacer(Modifier.height(24.dp))
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                BigButton(R.drawable.ic_previous, "Previous") { container.music.previous() }
                BigButton(if (playing.isPlaying) R.drawable.ic_pause else R.drawable.ic_play, if (playing.isPlaying) "Pause" else "Play", big = true) { container.music.playPause() }
                BigButton(R.drawable.ic_next, "Next") { container.music.next() }
            }
        }
    }
}

@Composable
private fun BigButton(icon: Int, label: String, big: Boolean = false, onClick: () -> Unit) {
    val size = if (big) 76.dp else 60.dp
    Box(
        Modifier.size(size).clip(RoundedCornerShape(50)).background(Color.White.copy(alpha = if (big) 0.18f else 0.10f)).clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Image(painterResource(icon), contentDescription = label, modifier = Modifier.size(if (big) 34.dp else 26.dp))
    }
}

/** The weather, big: now, today's high and low, and where it's for. */
@Composable
fun WeatherRoom(container: AppContainer, onOpenSettings: () -> Unit) {
    val weather by container.weather.weather.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    var refreshing by remember { mutableStateOf(false) }
    var configured by remember { mutableStateOf(true) }
    // Null while the first try is still running.
    var worked by remember { mutableStateOf<Boolean?>(null) }
    WhileVisible {
        withContext(Dispatchers.IO) {
            container.weather.loadCache()
            configured = container.weather.isConfigured()
            if (configured) worked = container.weather.refresh()
        }
    }
    EnvPanel(
        title = "Weather",
        subtitle = weather?.place,
        onBack = null,
        actions = {
            if (configured) IconButton(onClick = {
                if (!refreshing) scope.launch {
                    refreshing = true
                    worked = null
                    worked = container.weather.refresh(force = true)
                    refreshing = false
                }
            }) { Icon(Icons.Filled.Refresh, contentDescription = "Refresh") }
        },
    ) {
        val w = weather
        if (!configured || w == null) {
            Column(Modifier.padding(Dimens.ScreenPad)) {
                when {
                    !configured -> EmptyState(Icons.Filled.Edit, "Weather isn't set up", "Pick a city or allow location in Settings.")
                    worked == false -> EmptyState(Icons.Filled.Refresh, "Couldn't get the weather", "Check your connection, or pick a city in Settings if location is off. The arrow at the top tries again.")
                    else -> EmptyState(Icons.Filled.Refresh, "Loading the weather", "One moment.")
                }
                if (!configured) {
                    Spacer(Modifier.height(12.dp))
                    FilledTonalButton(onClick = onOpenSettings, modifier = Modifier.align(Alignment.CenterHorizontally)) { Text("Open Settings") }
                }
            }
            return@EnvPanel
        }
        Column(
            Modifier.weight(1f).fillMaxWidth().padding(horizontal = 32.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Text(w.temp(w.temperature), fontSize = 112.sp, fontWeight = FontWeight.Light, color = MaterialTheme.colorScheme.onSurface)
            Text(w.condition, style = MaterialTheme.typography.headlineSmall, color = MaterialTheme.colorScheme.onSurface)
            Spacer(Modifier.height(16.dp))
            val hl = listOfNotNull(w.high?.let { "High ${w.temp(it)}" }, w.low?.let { "Low ${w.temp(it)}" }).joinToString("   ")
            if (hl.isNotEmpty()) Text(hl, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(32.dp))
            EnvCard(color = Color.Black.copy(alpha = 0.18f)) {
                val mins = ((System.currentTimeMillis() - w.fetchedAt) / 60_000L).coerceAtLeast(0)
                Text(
                    if (mins < 2) "Updated just now" else "Updated $mins min ago",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}
