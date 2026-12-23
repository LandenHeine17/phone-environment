package dev.landen.env.home

import android.os.SystemClock
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.landen.env.R
import dev.landen.env.cards.MusicController
import dev.landen.env.cards.PlayPosition
import dev.landen.env.cards.Weather
import dev.landen.env.cards.WeatherParse
import dev.landen.env.core.AppContainer
import dev.landen.env.core.theme.TextFamily
import dev.landen.env.core.ui.WhileVisible
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/** What's opened up on Home, between the clock and the search bar. One at a time. */
enum class HomePanel { Music, Weather }

private val Dim = Color.White.copy(alpha = 0.7f)

/** One bubble with a name, a way to fold it back, and whatever it holds. */
@Composable
private fun PanelShell(title: String, onCollapse: () -> Unit, actions: @Composable RowScope.() -> Unit = {}, content: @Composable ColumnScope.() -> Unit) {
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(28.dp))
            .background(homeGlass())
            .border(1.dp, Color.White.copy(alpha = 0.10f), RoundedCornerShape(28.dp))
            .padding(start = 18.dp, end = 18.dp, top = 6.dp, bottom = 16.dp),
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(title, color = Dim, fontSize = 14.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            actions()
            IconButton(onClick = onCollapse) { Icon(Icons.Filled.KeyboardArrowUp, contentDescription = "Collapse", tint = Color.White) }
        }
        content()
    }
}

// --- Weather ---

/** The weather in a few characters, right of the clock. Tap to open it up. */
@Composable
fun TinyWeather(container: AppContainer, askForCity: Boolean, onOpen: () -> Unit, onSetUp: () -> Unit) {
    val settings by container.settings.state.collectAsStateWithLifecycle()
    val weather by container.weather.weather.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) { withContext(Dispatchers.IO) { runCatching { container.weather.loadCache() } } }
    val w = weather
    when {
        w != null -> TinyWeather(w, onOpen)
        askForCity && settings.weatherLat == null -> TinyShell("Pick your city for the weather", onSetUp) {
            Text("Set a city for weather", color = Color.White.copy(alpha = 0.9f), fontSize = 13.sp, lineHeight = 16.sp, fontFamily = TextFamily, style = TextStyle(shadow = HomeTextShadow))
        }
    }
}

@Composable
internal fun TinyWeather(w: Weather, onOpen: () -> Unit) = TinyShell("Open the weather", onOpen) {
    Text(w.temp(w.temperature), color = Color.White, fontSize = 24.sp, lineHeight = 27.sp, maxLines = 1, fontFamily = TextFamily, style = TextStyle(shadow = HomeTextShadow))
    Text(w.condition, color = Color.White.copy(alpha = 0.9f), fontSize = 13.sp, lineHeight = 15.sp, maxLines = 2, overflow = TextOverflow.Ellipsis, fontFamily = TextFamily, style = TextStyle(shadow = HomeTextShadow))
}

@Composable
private fun TinyShell(label: String, onClick: () -> Unit, content: @Composable ColumnScope.() -> Unit) = Column(
    Modifier.widthIn(min = 48.dp, max = 92.dp).clip(RoundedCornerShape(16.dp)).clickable(onClickLabel = label, onClick = onClick).padding(horizontal = 6.dp, vertical = 6.dp),
    content = content,
)

/** The weather opened up: now, the next hours, the next days. */
@Composable
fun WeatherPanel(container: AppContainer, onSetUp: () -> Unit, onCollapse: () -> Unit) {
    val weather by container.weather.weather.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    var failed by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    suspend fun load(force: Boolean) {
        busy = true
        failed = !container.weather.refresh(force = force)
        busy = false
    }
    // A copy saved by an older version has no hours in it yet.
    WhileVisible { load(force = container.weather.weather.value?.hours.isNullOrEmpty()) }
    val w = weather ?: return
    WeatherPanel(w, failed, busy, onRefresh = { scope.launch { load(force = true) } }, onSetUp = onSetUp, onCollapse = onCollapse)
}

@Composable
internal fun WeatherPanel(w: Weather, failed: Boolean, busy: Boolean, onRefresh: () -> Unit, onSetUp: () -> Unit, onCollapse: () -> Unit, now: Long = System.currentTimeMillis()) {
    val zone = remember { ZoneId.systemDefault() }
    val is24h = android.text.format.DateFormat.is24HourFormat(LocalContext.current)
    val hourFormat = remember(is24h) { DateTimeFormatter.ofPattern(if (is24h) "HH" else "h a", Locale.getDefault()) }
    val dayFormat = remember { DateTimeFormatter.ofPattern("EEEE", Locale.getDefault()) }
    val hours = w.nextHours(now, 6)
    val days = w.nextDays(LocalDate.ofInstant(Instant.ofEpochMilli(now), zone), 5)
    PanelShell(
        w.place ?: "Weather where you are",
        onCollapse,
        actions = { IconButton(onClick = onRefresh, enabled = !busy) { Icon(Icons.Filled.Refresh, contentDescription = "Refresh", tint = Color.White.copy(alpha = if (busy) 0.4f else 1f)) } },
    ) {
        Column(Modifier.verticalScroll(rememberScrollState())) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(w.temp(w.temperature), color = Color.White, fontSize = 56.sp, lineHeight = 60.sp, fontWeight = FontWeight.Light)
                Spacer(Modifier.width(16.dp))
                Column {
                    Text(w.condition, color = Color.White, fontSize = 18.sp)
                    val hl = listOfNotNull(w.high?.let { "High ${w.temp(it)}" }, w.low?.let { "Low ${w.temp(it)}" }).joinToString("  ")
                    if (hl.isNotEmpty()) Text(hl, color = Dim, fontSize = 15.sp)
                }
            }
            if (hours.isNotEmpty()) {
                Spacer(Modifier.height(14.dp))
                Row(Modifier.fillMaxWidth()) {
                    hours.forEachIndexed { i, h ->
                        Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(if (i == 0) "Now" else hourFormat.format(Instant.ofEpochMilli(h.at).atZone(zone)), color = Dim, fontSize = 13.sp, maxLines = 1)
                            Text(w.temp(h.temperature), color = Color.White, fontSize = 17.sp, maxLines = 1, modifier = Modifier.padding(vertical = 2.dp))
                            Text(WeatherParse.short(h.code), color = Dim, fontSize = 12.sp, maxLines = 1, softWrap = false)
                        }
                    }
                }
            }
            if (days.isNotEmpty()) Spacer(Modifier.height(12.dp))
            days.forEach { d ->
                Row(Modifier.fillMaxWidth().padding(vertical = 5.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(dayFormat.format(d.date), color = Color.White, fontSize = 15.sp, maxLines = 1, modifier = Modifier.width(100.dp))
                    Text(WeatherParse.describe(d.code), color = Dim, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                    Text("${w.temp(d.high)} / ${w.temp(d.low)}", color = Color.White, fontSize = 15.sp, maxLines = 1)
                }
            }
            Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                val mins = ((now - w.fetchedAt) / 60_000L).coerceAtLeast(0)
                val age = when {
                    mins < 2 -> "just now"
                    mins < 120 -> "$mins min ago"
                    else -> "${mins / 60} hours ago"
                }
                Text(
                    if (failed && !busy) "Couldn't update. This is from $age." else "Updated $age",
                    color = Dim, fontSize = 13.sp, modifier = Modifier.weight(1f),
                )
                TextButton(onClick = onSetUp) { Text("Change city", color = Color.White) }
            }
        }
    }
}

// --- Music ---

/** What's playing, on Home: the strip, with a button that opens it up. */
@Composable
internal fun MusicStrip(np: MusicController.NowPlaying, onExpand: () -> Unit, onPlayPause: () -> Unit, onNext: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(24.dp))
            .background(homeGlass())
            .border(1.dp, Color.White.copy(alpha = 0.08f), RoundedCornerShape(24.dp))
            .clickable(onClickLabel = "Open the player", onClick = onExpand)
            .padding(start = 10.dp, end = 4.dp, top = 10.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (np.art != null) {
            Image(np.art, contentDescription = null, modifier = Modifier.size(44.dp).clip(RoundedCornerShape(8.dp)))
            Spacer(Modifier.width(12.dp))
        }
        Column(Modifier.weight(1f)) {
            Text(np.title, color = Color.White, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            np.artist?.let { Text(it, color = Dim, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis) }
        }
        Round(if (np.isPlaying) R.drawable.ic_pause else R.drawable.ic_play, if (np.isPlaying) "Pause" else "Play", onClick = onPlayPause)
        Round(R.drawable.ic_next, "Next", onClick = onNext)
        Round(R.drawable.ic_expand, "Expand", onClick = onExpand)
    }
}

@Composable
private fun Round(icon: Int, label: String, size: Int = 48, picture: Int = 24, fill: Float = 0f, onClick: () -> Unit) {
    Box(
        Modifier.size(size.dp).clip(CircleShape).background(Color.White.copy(alpha = fill)).clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Image(painterResource(icon), contentDescription = label, modifier = Modifier.size(picture.dp))
    }
}

/** What a tap in the opened-up player does. */
class MusicMoves(
    val playPause: () -> Unit = {},
    val next: () -> Unit = {},
    val previous: () -> Unit = {},
    val seek: (Long) -> Unit = {},
    val jump: (MusicController.Song) -> Unit = {},
    val press: (MusicController.Extra) -> Unit = {},
    val openApp: () -> Unit = {},
)

@Composable
fun MusicPanel(container: AppContainer, onCollapse: () -> Unit) {
    val np by container.music.state.collectAsStateWithLifecycle()
    val moves = remember(container) {
        val m = container.music
        MusicMoves(m::playPause, m::next, m::previous, m::seekTo, m::playFromQueue, m::press) { m.open { pkg -> container.launchPackage(pkg) } }
    }
    np?.let { MusicPanel(it, moves, onCollapse) }
}

/** The player opened up: the song, where you are in it, the controls, and what's next when the player shares it. */
@Composable
internal fun MusicPanel(np: MusicController.NowPlaying, moves: MusicMoves, onCollapse: () -> Unit) {
    val d = np.details
    PanelShell(
        d.app.ifEmpty { "Music" },
        onCollapse,
        actions = { TextButton(onClick = moves.openApp) { Text("Open app", color = Color.White) } },
    ) {
        if (d.upNext.isEmpty()) {
            // Nothing more to show, so the cover gets the room.
            Column(Modifier.verticalScroll(rememberScrollState()), horizontalAlignment = Alignment.CenterHorizontally) {
                np.art?.let {
                    Image(it, contentDescription = null, modifier = Modifier.padding(top = 4.dp, bottom = 14.dp).fillMaxWidth(0.58f).aspectRatio(1f).clip(RoundedCornerShape(20.dp)))
                }
                Text(np.title, color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
                np.artist?.let { Text(it, color = Dim, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                Seek(np, moves.seek)
                Controls(np, moves)
            }
        } else {
            Row(verticalAlignment = Alignment.CenterVertically) {
                np.art?.let {
                    Image(it, contentDescription = null, modifier = Modifier.size(72.dp).clip(RoundedCornerShape(14.dp)))
                    Spacer(Modifier.width(14.dp))
                }
                Column(Modifier.weight(1f)) {
                    Text(np.title, color = Color.White, fontSize = 19.sp, lineHeight = 23.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    np.artist?.let { Text(it, color = Dim, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                }
            }
            Seek(np, moves.seek)
            Controls(np, moves)
            Text("UP NEXT", color = Dim, fontSize = 12.sp, fontWeight = FontWeight.Medium, modifier = Modifier.padding(top = 12.dp, bottom = 4.dp))
            LazyColumn(Modifier.weight(1f, fill = false)) {
                itemsIndexed(d.upNext, key = { i, s -> "$i-${s.id}" }) { _, s ->
                    Column(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
                            .then(if (d.canJump) Modifier.clickable(onClickLabel = "Play this") { moves.jump(s) } else Modifier)
                            .padding(vertical = 7.dp),
                    ) {
                        Text(s.title, color = Color.White, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        s.artist?.let { Text(it, color = Dim, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                    }
                }
            }
        }
    }
}

/** The bar with the times. Only something to look at when the player can't be moved, and gone without a length. */
@Composable
private fun Seek(np: MusicController.NowPlaying, onSeek: (Long) -> Unit) {
    val d = np.details
    if (d.durationMs <= 0) return
    var at by remember { mutableLongStateOf(d.position.at(SystemClock.elapsedRealtime(), d.durationMs)) }
    var held by remember { mutableStateOf<Float?>(null) }
    // Where you let go, until the player says it's there.
    var asked by remember(d.position) { mutableStateOf<Long?>(null) }
    WhileVisible(d.position, d.durationMs) {
        while (true) {
            at = d.position.at(SystemClock.elapsedRealtime(), d.durationMs)
            delay(500)
        }
    }
    val shown = held?.let { (it * d.durationMs).toLong() } ?: asked ?: at
    val share = held ?: (shown.toFloat() / d.durationMs)
    Column(Modifier.fillMaxWidth().padding(top = 8.dp)) {
        Slider(
            value = share.coerceIn(0f, 1f),
            onValueChange = { held = it },
            onValueChangeFinished = {
                held?.let { h ->
                    val to = (h * d.durationMs).toLong()
                    asked = to
                    onSeek(to)
                }
                held = null
            },
            enabled = d.canSeek,
            colors = SliderDefaults.colors(
                thumbColor = Color.White, activeTrackColor = Color.White, inactiveTrackColor = Color.White.copy(alpha = 0.25f),
                disabledThumbColor = Color.Transparent, disabledActiveTrackColor = Color.White.copy(alpha = 0.8f), disabledInactiveTrackColor = Color.White.copy(alpha = 0.25f),
            ),
        )
        Row(Modifier.fillMaxWidth()) {
            Text(PlayPosition.clock(shown), color = Dim, fontSize = 12.sp, modifier = Modifier.weight(1f))
            Text(PlayPosition.clock(d.durationMs), color = Dim, fontSize = 12.sp)
        }
    }
}

@Composable
private fun Controls(np: MusicController.NowPlaying, moves: MusicMoves) {
    Column(Modifier.fillMaxWidth().padding(top = 4.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(20.dp)) {
            Round(R.drawable.ic_previous, "Previous", size = 52, fill = 0.10f, onClick = moves.previous)
            Round(if (np.isPlaying) R.drawable.ic_pause else R.drawable.ic_play, if (np.isPlaying) "Pause" else "Play", size = 64, picture = 32, fill = 0.18f, onClick = moves.playPause)
            Round(R.drawable.ic_next, "Next", size = 52, fill = 0.10f, onClick = moves.next)
        }
        if (np.details.extras.isNotEmpty()) {
            Row(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                np.details.extras.forEach { e ->
                    IconButton(onClick = { moves.press(e) }) { Icon(e.icon, contentDescription = e.name, tint = Color.White, modifier = Modifier.size(24.dp)) }
                }
            }
        }
    }
}
