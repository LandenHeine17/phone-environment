package dev.landen.env.home

import android.text.format.DateFormat
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.Image
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import dev.landen.env.R
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.togetherWith
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.heightIn
import androidx.compose.ui.graphics.ImageBitmap
import dev.landen.env.core.ui.WhileVisible
import dev.landen.env.core.ui.rememberZone
import dev.landen.env.core.ui.rememberHaptics
import dev.landen.env.looks.HomeBackdrop
import dev.landen.env.looks.ModeLook
import dev.landen.env.modes.ModeSummary
import dev.landen.env.modes.ActiveMode
import kotlinx.coroutines.delay
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale

/**
 * Home: clock with the weather next to it, the mode chip, banners, cards, pinned apps and the search bar.
 * Home sits in the middle of the plane: drag down for the Feed, up for Search, right for Plans,
 * left for Feedback. Long-press empty space = settings. The gear (top right) also opens settings.
 */
@Composable
fun HomeScreen(
    state: HomeUiState,
    banners: List<HomeBanner>,
    cards: @Composable () -> Unit,
    /** The weather, tiny, right of the clock. */
    weather: @Composable () -> Unit = {},
    /** Music or weather opened up: it takes the place of the cards and pinned apps until you fold it back. */
    panel: HomePanel? = null,
    panelContent: @Composable (HomePanel) -> Unit = {},
    onOpenSearch: () -> Unit,
    onOpenSettings: () -> Unit,
    onLaunch: (String) -> Unit,
    onTogglePin: (String) -> Unit,
    onAppInfo: (String) -> Unit,
    mode: ActiveMode? = null,
    onOpenModePicker: () -> Unit = {},
    look: ModeLook = ModeLook(),
    photo: ImageBitmap? = null,
    /** Questions waiting in Review (above Plans on the plane). */
    reviewCount: Int = 0,
    onOpenReview: () -> Unit = {},
    /** M14: "Added Workday to Lunabotics" for something added on its own in the last 12 hours. */
    autoAdded: String? = null,
    onUndoAutoAdded: () -> Unit = {},
    onHideAutoAdded: () -> Unit = {},
    /** Goes up each time you float back to Home: the bubbles on Home drift into place. */
    arrivals: Int = 0,
) {
    val openSettings by rememberUpdatedState(onOpenSettings)
    val haptics = rememberHaptics()
    val accent = mode?.let { Color(it.mode.accent) } ?: Color(0xFF6E8BFF)

    // When the mode changes while Home is up, say so for a few seconds: what changed and why.
    var note by remember { mutableStateOf<ActiveMode?>(null) }
    var lastModeId by remember { mutableStateOf(mode?.mode?.id) }
    LaunchedEffect(mode?.mode?.id) {
        val id = mode?.mode?.id
        if (id != null && lastModeId != null && id != lastModeId) {
            note = mode
            haptics.confirm()
            lastModeId = id
            delay(5_000)
            note = null
        } else {
            lastModeId = id
        }
    }

    // Arriving at Home: each bubble drifts up into place, a beat after the one above it.
    val rise = remember { Animatable(1f) }
    LaunchedEffect(arrivals) {
        if (arrivals > 0) {
            rise.snapTo(0f)
            rise.animateTo(1f, spring(dampingRatio = 0.62f, stiffness = 140f))
        }
    }
    fun Modifier.drift(order: Int): Modifier = graphicsLayer {
        val left = 1f - rise.value
        translationY = left * (18f + 10f * order) * density
        alpha = 1f - left.coerceIn(0f, 1f) * 0.6f
    }

    val light = dev.landen.env.looks.rememberWallpaperIsLight(usingPhoto = look.showsPicture && photo != null)
    androidx.compose.runtime.CompositionLocalProvider(LocalWallpaperLight provides light) {
    Box(Modifier.fillMaxSize()) {
        HomeBackdrop(look = look, photo = photo)
        // Swipes between rooms belong to the plane; long-press empty space still opens settings.
        Box(
            Modifier
                .fillMaxSize()
                .pointerInput(Unit) { detectTapGestures(onLongPress = { haptics.longPress(); openSettings() }) }
                .safeDrawingPadding()
                .padding(horizontal = 20.dp),
        ) {
            Column(Modifier.fillMaxSize()) {
                Row(Modifier.fillMaxWidth().height(56.dp).drift(0), verticalAlignment = Alignment.CenterVertically) {
                    if (mode != null) ModeChip(mode, accent) { haptics.tick(); onOpenModePicker() }
                    Spacer(Modifier.weight(1f))
                    // A small round bubble; long-press on empty space opens settings too.
                    Box(
                        Modifier.size(44.dp).clip(CircleShape).background(homeGlass()).clickable(onClick = onOpenSettings),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(Icons.Filled.Settings, contentDescription = "Settings", tint = Color.White.copy(alpha = 0.9f), modifier = Modifier.size(22.dp))
                    }
                }
                Spacer(Modifier.height(8.dp))
                Box(Modifier.drift(1)) { Column { Clock(weather) } }
                AnimatedContent(
                    targetState = panel,
                    transitionSpec = { (fadeIn(tween(200)) + scaleIn(tween(220), initialScale = 0.94f)) togetherWith fadeOut(tween(120)) using null },
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                    label = "panel",
                ) { opened ->
                    if (opened != null) {
                        Box(Modifier.fillMaxSize().padding(top = 14.dp)) { panelContent(opened) }
                    } else Column(Modifier.fillMaxSize()) {
                        AnimatedVisibility(
                            visible = note != null,
                            enter = fadeIn(tween(250)) + expandVertically(tween(250)),
                            exit = fadeOut(tween(250)) + shrinkVertically(tween(250)),
                        ) {
                            note?.let { ModeOnNote(it, accent) { note = null } }
                        }
                        Column(Modifier.drift(2)) {
                            if (reviewCount > 0) ReviewChip(reviewCount, accent) { haptics.tick(); onOpenReview() }
                            autoAdded?.let { AutoAddedLine(it, onUndo = { haptics.tick(); onUndoAutoAdded() }, onHide = onHideAutoAdded) }
                            HomeBanners(banners)
                        }
                        Spacer(Modifier.height(14.dp))
                        Box(Modifier.drift(3)) { cards() }
                        Spacer(Modifier.weight(1f))

                        if (state.pinned.isEmpty()) {
                            Text(
                                text = "Swipe up to find any app. Long-press one there to pin it here.",
                                color = Color.White.copy(alpha = 0.9f),
                                fontSize = 15.sp,
                                lineHeight = 21.sp,
                                modifier = Modifier.drift(4).clip(RoundedCornerShape(24.dp)).background(homeGlass()).padding(horizontal = 18.dp, vertical = 14.dp),
                            )
                        } else {
                            // Your pinned apps share one glass bubble, so their names read on any wallpaper.
                            Column(
                                Modifier
                                    .fillMaxWidth()
                                    .weight(1f, fill = false)
                                    .drift(4)
                                    .clip(RoundedCornerShape(28.dp))
                                    .background(homeGlass())
                                    .border(1.dp, Color.White.copy(alpha = 0.10f), RoundedCornerShape(28.dp))
                                    .verticalScroll(rememberScrollState())
                                    .padding(horizontal = 10.dp, vertical = 6.dp),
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
                    }
                }

                Spacer(Modifier.height(14.dp))
                Box(Modifier.drift(5)) { SearchBarButton(onClick = onOpenSearch) }
                Spacer(Modifier.height(12.dp))
            }
        }
    }
    }
}

/**
 * The current mode, top left: a glass bubble with the mode's color as its dot and rim. Tap to pick
 * another or go back to automatic (the picker says which it is).
 */
@Composable
private fun ModeChip(active: ActiveMode, accent: Color, onClick: () -> Unit) {
    val tint by animateColorAsState(accent, animationSpec = tween(600), label = "accent")
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .heightIn(min = 44.dp)
            .clip(RoundedCornerShape(50))
            .background(homeGlass())
            .border(1.dp, tint.copy(alpha = 0.7f), RoundedCornerShape(50))
            .clickable(onClick = onClick)
            .padding(start = 14.dp, end = 16.dp, top = 8.dp, bottom = 8.dp),
    ) {
        Box(Modifier.size(12.dp).clip(CircleShape).background(tint))
        Spacer(Modifier.width(10.dp))
        Text(active.mode.name, color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
    }
}

/** "Wind-down is on" with what changed, shown for a few seconds after a switch. */
@Composable
private fun ModeOnNote(active: ActiveMode, accent: Color, onDismiss: () -> Unit) {
    Row(
        Modifier
            .padding(top = 12.dp)
            .fillMaxWidth()
            .clip(RoundedCornerShape(24.dp))
            .background(homeGlass())
            .border(1.dp, accent.copy(alpha = 0.55f), RoundedCornerShape(24.dp))
            .clickable(onClick = onDismiss)
            .padding(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(width = 4.dp, height = 40.dp).clip(RoundedCornerShape(2.dp)).background(accent))
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text("${active.mode.name} is on", color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
            Text(
                ModeSummary.oneLine(active.mode),
                color = Color.White.copy(alpha = 0.8f),
                fontSize = 14.sp,
                lineHeight = 19.sp,
            )
        }
    }
}

/** "2 suggestions in Review": to-dos and plans waiting for you. Never a notification. */
@Composable
private fun ReviewChip(count: Int, accent: Color, onClick: () -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .padding(top = 12.dp)
            .heightIn(min = 40.dp)
            .clip(RoundedCornerShape(50))
            .background(homeGlass())
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 8.dp),
    ) {
        Box(Modifier.size(8.dp).clip(CircleShape).background(accent))
        Spacer(Modifier.width(10.dp))
        Text(
            if (count == 1) "1 suggestion in Review" else "$count suggestions in Review",
            color = Color.White.copy(alpha = 0.9f),
            fontSize = 15.sp,
        )
    }
}

/** What was added on its own, with Undo right there. */
@Composable
private fun AutoAddedLine(text: String, onUndo: () -> Unit, onHide: () -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .padding(top = 10.dp)
            .heightIn(min = 40.dp)
            .clip(RoundedCornerShape(50))
            .background(homeGlass())
            .padding(start = 14.dp, end = 4.dp),
    ) {
        Text(text, color = Color.White.copy(alpha = 0.9f), fontSize = 15.sp, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
        Text(
            "Undo",
            color = Color.White,
            fontSize = 15.sp,
            fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold,
            modifier = Modifier.clip(RoundedCornerShape(50)).clickable(onClick = onUndo).padding(horizontal = 12.dp, vertical = 10.dp),
        )
        Text(
            "✕",
            color = Color.White.copy(alpha = 0.6f),
            fontSize = 14.sp,
            modifier = Modifier.clip(CircleShape).clickable(onClickLabel = "Hide", onClick = onHide).padding(horizontal = 10.dp, vertical = 10.dp),
        )
    }
}

@Composable
private fun SearchBarButton(onClick: () -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .clip(RoundedCornerShape(50))
            .background(homeGlass())
            .clickable(onClick = onClick)
            .padding(horizontal = 20.dp, vertical = 16.dp),
    ) {
        Image(painterResource(R.drawable.ic_search), contentDescription = null, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(12.dp))
        Text("Search apps", color = Color.White.copy(alpha = 0.85f), fontSize = 17.sp)
    }
}

/** Big clock + date, ticking on the minute, with [beside] right next to the time. Follows your phone's 12/24-hour setting. */
@Composable
private fun Clock(beside: @Composable () -> Unit) {
    val context = LocalContext.current
    var now by remember { mutableStateOf(LocalDateTime.now()) }
    // Starts over each time Home shows again: a wait set before the phone slept runs late.
    WhileVisible(rememberZone()) {
        while (true) {
            now = LocalDateTime.now()
            val nextMinute = now.truncatedTo(ChronoUnit.MINUTES).plusMinutes(1)
            delay(ChronoUnit.MILLIS.between(LocalDateTime.now(), nextMinute).coerceAtLeast(250))
        }
    }
    val is24h = DateFormat.is24HourFormat(context)
    val timeFormat = remember(is24h) { DateTimeFormatter.ofPattern(if (is24h) "HH:mm" else "h:mm", Locale.getDefault()) }
    val dateFormat = remember { DateTimeFormatter.ofPattern("EEEE, MMMM d", Locale.getDefault()) }
    // Large, light, fixed-width numerals in the display face.
    // What's beside it drops under the time when big text leaves no room.
    FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), itemVerticalAlignment = Alignment.CenterVertically) {
        Text(
            now.format(timeFormat),
            color = Color.White,
            fontSize = 84.sp,
            fontWeight = FontWeight.Light,
            lineHeight = 88.sp,
            fontFamily = dev.landen.env.core.theme.DisplayFamily,
            letterSpacing = (-2).sp,
            style = androidx.compose.ui.text.TextStyle(fontFeatureSettings = dev.landen.env.core.theme.TABULAR, shadow = HomeTextShadow),
        )
        beside()
    }
    Text(
        now.format(dateFormat),
        color = Color.White.copy(alpha = 0.9f),
        fontSize = 17.sp,
        fontWeight = FontWeight.Normal,
        fontFamily = dev.landen.env.core.theme.TextFamily,
        letterSpacing = 0.4.sp,
        style = androidx.compose.ui.text.TextStyle(shadow = HomeTextShadow),
    )
}
