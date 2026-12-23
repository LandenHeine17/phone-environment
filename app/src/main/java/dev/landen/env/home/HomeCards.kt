package dev.landen.env.home

import android.text.format.DateFormat
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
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
import dev.landen.env.cards.MusicController
import dev.landen.env.cards.NowCard
import dev.landen.env.cards.NowCardLogic
import dev.landen.env.cards.Weather
import dev.landen.env.core.AppContainer
import dev.landen.env.core.ui.WhileVisible
import dev.landen.env.modes.HomeCard
import dev.landen.env.todo.TodoFormat
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.time.ZoneId
import java.util.Date

/** A line at the top of Home: setup needed, something broke, an update is ready. */
data class HomeBanner(
    val text: String,
    val urgent: Boolean,
    /** Shows a small ✕ when set. */
    val onDismiss: (() -> Unit)? = null,
    val onClick: () -> Unit,
)

@Composable
fun HomeBanners(banners: List<HomeBanner>) {
    banners.forEach { b ->
        Spacer(Modifier.height(8.dp))
        Row(
            Modifier
                .clip(RoundedCornerShape(20.dp))
                .background(if (b.urgent) Color(0xEE9C1F18) else homeGlass()),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = b.text,
                color = Color.White,
                fontSize = 15.sp,
                lineHeight = 20.sp,
                modifier = Modifier
                    .weight(1f, fill = false)
                    .clickable(onClick = b.onClick)
                    .padding(start = 16.dp, end = if (b.onDismiss == null) 16.dp else 4.dp, top = 12.dp, bottom = 12.dp),
            )
            b.onDismiss?.let { dismiss ->
                Text(
                    "✕",
                    color = Color.White.copy(alpha = 0.8f),
                    fontSize = 14.sp,
                    modifier = Modifier.clickable(onClick = dismiss).padding(horizontal = 16.dp, vertical = 12.dp),
                )
            }
        }
    }
}

/**
 * Weather line, Now card and music strip. Every source is wrapped so a failure only hides its
 * own card; Home itself never waits on any of them.
 */
@Composable
fun HomeCards(
    container: AppContainer,
    onOpenWeather: () -> Unit,
    onAllowCalendar: () -> Unit,
    order: List<HomeCard> = HomeCard.DEFAULT_ORDER,
    onOpenTodo: () -> Unit = {},
    askForCity: Boolean = false,
) {
    val context = LocalContext.current
    val settings by container.settings.state.collectAsStateWithLifecycle()
    val weather by container.weather.weather.collectAsStateWithLifecycle()
    val music by container.music.state.collectAsStateWithLifecycle()
    var now by remember { mutableStateOf<NowCard?>(null) }
    var today by remember { mutableStateOf<List<CalendarDays.Line>?>(null) }
    var hasCalendar by remember { mutableStateOf(true) }

    val timeFormat = remember { DateFormat.getTimeFormat(context) }
    WhileVisible(settings.calendarIds) {
        while (true) {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val has = container.calendar.hasPermission()
                    val events = if (has) container.calendar.upcoming(settings.calendarIds) else emptyList()
                    val at = System.currentTimeMillis()
                    val zone = ZoneId.systemDefault()
                    val time = { t: Long -> timeFormat.format(Date(t)) }
                    Triple(has, NowCardLogic.pick(events, at, zone, time), CalendarDays.today(events, at, zone, time))
                }.getOrNull()
            }
            if (result != null) {
                hasCalendar = result.first
                now = result.second
                today = result.third
            }
            delay(30_000)
        }
    }
    LaunchedEffect(Unit) { withContext(Dispatchers.IO) { runCatching { container.weather.loadCache() } } }

    Column(Modifier.fillMaxWidth()) {
        order.forEachIndexed { i, card ->
            val gap = if (i == 0) 0.dp else 12.dp
            when (card) {
                HomeCard.Weather -> {
                    val w = weather
                    if (w != null) {
                        Spacer(Modifier.height(gap))
                        WeatherLine(w, onClick = onOpenWeather)
                    } else if (askForCity && settings.weatherLat == null) {
                        Spacer(Modifier.height(gap))
                        CardShell(onClick = onOpenWeather) { CardHint("Pick your city to see the weather here.") }
                    }
                }
                HomeCard.Today -> {
                    val lines = today
                    if (!hasCalendar || lines != null) Spacer(Modifier.height(gap))
                    if (!hasCalendar) CardShell(onClick = onAllowCalendar) { CardHint(ASK_CALENDAR) }
                    else if (lines != null) TodayCard(lines) { event -> if (event != null) GoogleCalendar.open(context, event) else GoogleCalendar.openDay(context) }
                }
                HomeCard.Now -> when {
                    now != null -> { Spacer(Modifier.height(gap)); NowCardView(now!!) { event -> if (event != null) GoogleCalendar.open(context, event) else GoogleCalendar.openDay(context) } }
                    !hasCalendar -> {
                        Spacer(Modifier.height(gap))
                        CardShell(onClick = onAllowCalendar) { CardHint(ASK_CALENDAR) }
                    }
                }
                HomeCard.Todo -> TodoCard(container, gap, onOpenTodo)
                HomeCard.Music -> music?.let {
                    Spacer(Modifier.height(gap))
                    MusicStrip(it, container.music, onOpenApp = { pkg -> container.launchPackage(pkg) })
                }
            }
        }
    }
}

private const val ASK_CALENDAR = "Allow calendar access to see what's next on your Google Calendar."

@Composable
private fun CardHint(text: String) = Text(text, color = Color.White.copy(alpha = 0.8f), fontSize = 15.sp)

/** The rest of today, a line per event. Tap a line for that event, or anywhere else for the day. */
@Composable
private fun TodayCard(lines: List<CalendarDays.Line>, onOpen: (CalendarEvent?) -> Unit) {
    CardShell(onClick = { onOpen(null) }) {
        Column {
            Text("TODAY", color = Color.White.copy(alpha = 0.6f), fontSize = 12.sp, fontWeight = FontWeight.Medium)
            if (lines.isEmpty()) Text("Nothing on your calendar.", color = Color.White, fontSize = 17.sp, modifier = Modifier.padding(top = 4.dp))
            lines.take(TODAY_LINES).forEach { l ->
                Row(Modifier.fillMaxWidth().clickable { onOpen(l.event) }.padding(vertical = 5.dp)) {
                    Text(l.time, color = Color.White.copy(alpha = 0.7f), fontSize = 15.sp, maxLines = 1, softWrap = false, modifier = Modifier.width(120.dp))
                    Text(l.title, color = Color.White, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                }
            }
            if (lines.size > TODAY_LINES) Text("and ${lines.size - TODAY_LINES} more", color = Color.White.copy(alpha = 0.7f), fontSize = 13.sp)
        }
    }
}

private const val TODAY_LINES = 5

/** Next 3 active to-dos and how many suggestions are waiting. Hidden when there's nothing. */
@Composable
private fun TodoCard(container: AppContainer, gap: androidx.compose.ui.unit.Dp, onOpen: () -> Unit) {
    val active by remember { container.todos.observeActive(3).catch { emit(emptyList()) } }.collectAsStateWithLifecycle(emptyList())
    val suggested by remember { container.todos.observeSuggestedCount().catch { emit(0) } }.collectAsStateWithLifecycle(0)
    if (active.isEmpty() && suggested == 0) return
    val context = LocalContext.current
    val is24h = remember { DateFormat.is24HourFormat(context) }
    val zone = remember { ZoneId.systemDefault() }
    val now = System.currentTimeMillis()
    Spacer(Modifier.height(gap))
    CardShell(onClick = onOpen) {
        Column {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("TO-DO", color = Color.White.copy(alpha = 0.6f), fontSize = 12.sp, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f))
                if (suggested > 0) {
                    Text(
                        "$suggested suggested",
                        color = Color.Black,
                        fontSize = 12.sp,
                        modifier = Modifier.clip(RoundedCornerShape(50)).background(Color(0xFFFFD27A)).padding(horizontal = 8.dp, vertical = 2.dp),
                    )
                }
            }
            active.forEach { t ->
                Row(Modifier.padding(top = 4.dp)) {
                    Text(t.title, color = Color.White, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                    TodoFormat.due(t.dueAt, t.hasTime, now, zone, is24h)?.let { d ->
                        Spacer(Modifier.width(8.dp))
                        Text(d, color = if (TodoFormat.isOverdue(t.dueAt, now)) Color(0xFFFF8A80) else Color.White.copy(alpha = 0.6f), fontSize = 13.sp, maxLines = 1)
                    }
                }
            }
            if (active.isEmpty()) Text("Tap to check them.", color = Color.White.copy(alpha = 0.8f), fontSize = 15.sp, modifier = Modifier.padding(top = 4.dp))
        }
    }
}

@Composable
private fun WeatherLine(w: Weather, onClick: () -> Unit) {
    val hiLo = if (w.high != null && w.low != null) " · ${w.temp(w.high)} / ${w.temp(w.low)}" else ""
    Text(
        text = "${w.temp(w.temperature)} ${w.condition}$hiLo" + (w.place?.let { " · $it" } ?: ""),
        color = Color.White.copy(alpha = 0.92f),
        fontSize = 16.sp,
        style = androidx.compose.ui.text.TextStyle(shadow = HomeTextShadow),
        modifier = Modifier.clickable(onClick = onClick).padding(top = 4.dp),
    )
}

@Composable
private fun CardShell(onClick: (() -> Unit)? = null, content: @Composable () -> Unit) {
    // See-through so the wallpaper (or the mode's color) shows behind it.
    Box(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(24.dp))
            .background(homeGlass())
            .border(1.dp, Color.White.copy(alpha = 0.08f), RoundedCornerShape(24.dp))
            .let { if (onClick != null) it.clickable(onClick = onClick) else it }
            .padding(horizontal = 18.dp, vertical = 16.dp),
    ) { content() }
}

@Composable
private fun NowCardView(card: NowCard, onOpen: (CalendarEvent?) -> Unit) {
    CardShell(onClick = { onOpen(card.event) }) {
        Column {
            Text(card.label.uppercase(), color = Color.White.copy(alpha = 0.6f), fontSize = 12.sp, fontWeight = FontWeight.Medium)
            Text(card.title, color = Color.White, fontSize = 20.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
            val detail = listOfNotNull(card.detail.ifBlank { null }, card.location?.ifBlank { null }).joinToString(" · ")
            if (detail.isNotEmpty()) Text(detail, color = Color.White.copy(alpha = 0.8f), fontSize = 15.sp)
            card.deadline?.let {
                Spacer(Modifier.height(6.dp))
                Text("Due: $it", color = Color(0xFFFFD27A), fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            if (card.today.isNotEmpty()) {
                Text("Today: " + card.today.joinToString(", "), color = Color.White.copy(alpha = 0.7f), fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

@Composable
private fun MusicStrip(np: MusicController.NowPlaying, music: MusicController, onOpenApp: (String) -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(24.dp))
            .background(homeGlass())
            .border(1.dp, Color.White.copy(alpha = 0.08f), RoundedCornerShape(24.dp))
            .clickable { music.open(onOpenApp) }
            .padding(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (np.art != null) {
            Image(np.art, contentDescription = null, modifier = Modifier.size(44.dp).clip(RoundedCornerShape(8.dp)))
            Spacer(Modifier.width(12.dp))
        }
        Column(Modifier.weight(1f)) {
            Text(np.title, color = Color.White, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            np.artist?.let { Text(it, color = Color.White.copy(alpha = 0.7f), fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis) }
        }
        IconButtonish(R.drawable.ic_previous, "Previous") { music.previous() }
        IconButtonish(if (np.isPlaying) R.drawable.ic_pause else R.drawable.ic_play, if (np.isPlaying) "Pause" else "Play") { music.playPause() }
        IconButtonish(R.drawable.ic_next, "Next") { music.next() }
    }
}

@Composable
private fun IconButtonish(icon: Int, label: String, onClick: () -> Unit) {
    Box(
        Modifier.size(48.dp).clip(RoundedCornerShape(50)).clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Image(painterResource(icon), contentDescription = label, modifier = Modifier.size(24.dp))
    }
}
