package dev.landen.env.home

import android.text.format.DateFormat
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.Image
import dev.landen.env.R
import kotlinx.coroutines.delay
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale

/**
 * Home: clock, pinned apps, search bar. Placeholder layout; the look is your call.
 * Gestures: swipe up = Search, swipe down = Feed, swipe right = To-do, long-press empty space = settings.
 */
@Composable
fun HomeScreen(
    state: HomeUiState,
    updateBanner: String?,
    onOpenSearch: () -> Unit,
    onOpenFeed: () -> Unit,
    onOpenTodo: () -> Unit,
    onOpenSettings: () -> Unit,
    onUpdateBannerClick: () -> Unit,
    onLaunch: (String) -> Unit,
    onTogglePin: (String) -> Unit,
    onAppInfo: (String) -> Unit,
) {
    val openSettings by rememberUpdatedState(onOpenSettings)
    Box(
        Modifier
            .fillMaxSize()
            .background(Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0.35f), Color.Transparent, Color.Black.copy(alpha = 0.45f))))
            .pointerInput(Unit) { detectTapGestures(onLongPress = { openSettings() }) }
            .swipeGestures(onSwipeUp = onOpenSearch, onSwipeDown = onOpenFeed, onSwipeRight = onOpenTodo)
            .safeDrawingPadding()
            .padding(horizontal = 24.dp),
    ) {
        Column(Modifier.fillMaxSize()) {
            Spacer(Modifier.height(48.dp))
            Clock()
            if (updateBanner != null) {
                Spacer(Modifier.height(12.dp))
                Text(
                    text = updateBanner,
                    color = Color.White,
                    fontSize = 14.sp,
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .background(Color.White.copy(alpha = 0.15f))
                        .clickable(onClick = onUpdateBannerClick)
                        .padding(horizontal = 14.dp, vertical = 6.dp),
                )
            }
            Spacer(Modifier.weight(1f))

            if (state.pinned.isEmpty()) {
                Text(
                    text = "Swipe up to find any app. Long-press one there to pin it here.",
                    color = Color.White.copy(alpha = 0.7f),
                    fontSize = 15.sp,
                )
            } else {
                Column(
                    Modifier
                        .fillMaxWidth()
                        .weight(1f, fill = false)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.Bottom,
                ) {
                    state.pinned.forEach { app ->
                        AppRow(
                            app = app,
                            isPinned = true,
                            onOpen = { onLaunch(app.key) },
                            onTogglePin = { onTogglePin(app.key) },
                            onAppInfo = { onAppInfo(app.key) },
                            iconSize = 44.dp,
                            textSize = 20.sp,
                        )
                    }
                }
            }

            Spacer(Modifier.height(20.dp))
            SearchBarButton(onClick = onOpenSearch)
            Spacer(Modifier.height(16.dp))
        }
    }
}

@Composable
private fun SearchBarButton(onClick: () -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(50))
            .background(Color.White.copy(alpha = 0.16f))
            .clickable(onClick = onClick)
            .padding(horizontal = 18.dp, vertical = 14.dp),
    ) {
        Image(painterResource(R.drawable.ic_search), contentDescription = null, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(12.dp))
        Text("Search apps", color = Color.White.copy(alpha = 0.8f), fontSize = 16.sp)
    }
}

/** Big clock + date, ticking on the minute. Follows your phone's 12/24-hour setting. */
@Composable
private fun Clock() {
    val context = LocalContext.current
    var now by remember { mutableStateOf(LocalDateTime.now()) }
    LaunchedEffect(Unit) {
        while (true) {
            now = LocalDateTime.now()
            val nextMinute = now.truncatedTo(ChronoUnit.MINUTES).plusMinutes(1)
            delay(ChronoUnit.MILLIS.between(LocalDateTime.now(), nextMinute).coerceAtLeast(250))
        }
    }
    val is24h = DateFormat.is24HourFormat(context)
    val timeFormat = remember(is24h) { DateTimeFormatter.ofPattern(if (is24h) "HH:mm" else "h:mm", Locale.getDefault()) }
    val dateFormat = remember { DateTimeFormatter.ofPattern("EEEE, MMMM d", Locale.getDefault()) }
    Text(now.format(timeFormat), color = Color.White, fontSize = 72.sp, fontWeight = FontWeight.Light)
    Text(now.format(dateFormat), color = Color.White.copy(alpha = 0.85f), fontSize = 18.sp)
}
