package dev.landen.env.home

import android.text.format.DateFormat
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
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
import dev.landen.env.cards.MusicController
import dev.landen.env.cards.NowCard
import dev.landen.env.cards.NowCardLogic
import dev.landen.env.cards.Weather
import dev.landen.env.core.AppContainer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.time.ZoneId
import java.util.Date

/** A line at the top of Home: setup needed, something broke, an update is ready. */
data class HomeBanner(val text: String, val urgent: Boolean, val onClick: () -> Unit)

@Composable
fun HomeBanners(banners: List<HomeBanner>) {
    banners.forEach { b ->
        Spacer(Modifier.height(8.dp))
        Text(
            text = b.text,
            color = Color.White,
            fontSize = 14.sp,
            modifier = Modifier
                .clip(RoundedCornerShape(16.dp))
                .background(if (b.urgent) Color(0xCCB3261E) else Color.White.copy(alpha = 0.15f))
                .clickable(onClick = b.onClick)
                .padding(horizontal = 14.dp, vertical = 8.dp),
        )
    }
}

/**
 * Weather line, Now card and music strip. Every source is wrapped so a failure only hides its
 * own card; Home itself never waits on any of them.
 */
@Composable
fun HomeCards(container: AppContainer, onOpenCardSettings: () -> Unit, onOpenSetup: () -> Unit) {
    val context = LocalContext.current
    val settings by container.settings.state.collectAsStateWithLifecycle()
    val weather by container.weather.weather.collectAsStateWithLifecycle()
    val music by container.music.state.collectAsStateWithLifecycle()
    var now by remember { mutableStateOf<NowCard?>(null) }
    var hasCalendar by remember { mutableStateOf(true) }

    val timeFormat = remember { DateFormat.getTimeFormat(context) }
    LaunchedEffect(settings.calendarIds) {
        while (true) {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val has = container.calendar.hasPermission()
                    val events = if (has) container.calendar.upcoming(settings.calendarIds) else emptyList()
                    has to NowCardLogic.pick(events, System.currentTimeMillis(), ZoneId.systemDefault()) { timeFormat.format(Date(it)) }
                }.getOrNull()
            }
            if (result != null) {
                hasCalendar = result.first
                now = result.second
            }
            delay(30_000)
        }
    }
    LaunchedEffect(Unit) { withContext(Dispatchers.IO) { runCatching { container.weather.loadCache() } } }

    Column(Modifier.fillMaxWidth()) {
        weather?.let { WeatherLine(it, onClick = onOpenCardSettings) }
        Spacer(Modifier.height(16.dp))
        when {
            now != null -> NowCardView(now!!)
            !hasCalendar -> CardShell(onClick = onOpenSetup) {
                Text("Allow calendar access to see what's next here.", color = Color.White.copy(alpha = 0.8f), fontSize = 15.sp)
            }
        }
        music?.let {
            Spacer(Modifier.height(12.dp))
            MusicStrip(it, container.music, onOpenApp = { pkg -> container.launchPackage(pkg) })
        }
    }
}

@Composable
private fun WeatherLine(w: Weather, onClick: () -> Unit) {
    val hiLo = if (w.high != null && w.low != null) " · ${w.temp(w.high)} / ${w.temp(w.low)}" else ""
    Text(
        text = "${w.temp(w.temperature)} ${w.condition}$hiLo" + (w.place?.let { " · $it" } ?: ""),
        color = Color.White.copy(alpha = 0.85f),
        fontSize = 16.sp,
        modifier = Modifier.clickable(onClick = onClick).padding(top = 4.dp),
    )
}

@Composable
private fun CardShell(onClick: (() -> Unit)? = null, content: @Composable () -> Unit) {
    Box(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .background(Color.White.copy(alpha = 0.12f))
            .let { if (onClick != null) it.clickable(onClick = onClick) else it }
            .padding(16.dp),
    ) { content() }
}

@Composable
private fun NowCardView(card: NowCard) {
    CardShell {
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
            .clip(RoundedCornerShape(20.dp))
            .background(Color.White.copy(alpha = 0.12f))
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
        Modifier.size(40.dp).clip(RoundedCornerShape(50)).clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Image(painterResource(icon), contentDescription = label, modifier = Modifier.size(24.dp))
    }
}
