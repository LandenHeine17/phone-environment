package dev.landen.env.modes

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.landen.env.core.AppContainer
import dev.landen.env.settings.CardSwitch
import dev.landen.env.settings.LaptopCommand
import dev.landen.env.looks.Backdrop
import dev.landen.env.looks.ModeLook
import kotlinx.coroutines.flow.first
import kotlin.math.roundToInt

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun LookSection(
    look: ModeLook,
    accent: Color,
    hasPhoto: Boolean,
    container: AppContainer,
    onLook: (ModeLook) -> Unit,
    onPickPhoto: () -> Unit,
    onRemovePhoto: () -> Unit,
    hasAlbum: Boolean = false,
    albumNote: String? = null,
    onPickAlbum: () -> Unit = {},
    onRemoveAlbum: () -> Unit = {},
) {
    Heading("Look on Home")
    Text("Home always shows your wallpaper, or a picture you pick. The color choices tint the space around the other rooms.", style = MaterialTheme.typography.bodySmall)
    Spacer(Modifier.height(8.dp))
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Backdrop.entries.forEach { b ->
            FilterChip(
                selected = look.backdrop == b,
                onClick = {
                    when {
                        b == Backdrop.Photo && !hasPhoto -> onPickPhoto()
                        b == Backdrop.Album && !hasAlbum -> onPickAlbum()
                        else -> onLook(look.copy(backdrop = b))
                    }
                },
                label = { Text(b.title) },
            )
        }
    }
    Text(look.backdrop.blurb, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 4.dp))
    if (look.backdrop == Backdrop.Photo || hasPhoto) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TextButton(onClick = onPickPhoto) { Text(if (hasPhoto) "Change picture" else "Pick a picture") }
            if (hasPhoto) TextButton(onClick = onRemovePhoto) { Text("Remove picture") }
        }
    }
    if (look.backdrop == Backdrop.Album || hasAlbum) {
        albumNote?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 4.dp)) }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TextButton(onClick = onPickAlbum) { Text(if (hasAlbum) "Change album" else "Pick an album") }
            if (hasAlbum) TextButton(onClick = onRemoveAlbum) { Text("Remove album") }
        }
        if (look.backdrop == Backdrop.Album) {
            Text("Next photo", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 4.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                dev.landen.env.looks.ModeLook.ALBUM_EVERY.forEach { m ->
                    FilterChip(
                        selected = look.albumEvery == m,
                        onClick = { onLook(look.copy(albumEvery = m)) },
                        label = { Text(when (m) { 0 -> "Each visit"; 1 -> "1 min"; 60 -> "1 hour"; else -> "$m min" }) },
                    )
                }
            }
        }
    }
    // Small preview of the shade.
    Box(
        Modifier
            .padding(top = 8.dp)
            .fillMaxWidth()
            .height(56.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(
                androidx.compose.ui.graphics.Brush.verticalGradient(
                    listOf(accent.copy(alpha = if (look.backdrop == Backdrop.Wallpaper) 0.15f else 0.6f), Color.Black.copy(alpha = 0.5f + look.dim / 2f)),
                ),
            ),
        contentAlignment = Alignment.Center,
    ) {
        Text("Shade ${(look.dim * 100).roundToInt()}%", color = Color.White, style = MaterialTheme.typography.labelLarge)
    }
    Slider(value = look.dim, onValueChange = { onLook(look.copy(dim = (it * 20).roundToInt() / 20f)) }, valueRange = 0f..0.8f)

    PhoneSwitches(look, container, onLook)
}

/** What a mode changes on the whole phone. Both need the laptop command; without it they say so and stay off. */
@Composable
private fun PhoneSwitches(look: ModeLook, container: AppContainer, onLook: (ModeLook) -> Unit) {
    val allowed by container.systemLook.allowed.collectAsStateWithLifecycle()
    var showHow by remember { mutableStateOf(false) }
    Heading("The whole phone")
    CardSwitch(
        "Gray screen",
        when {
            allowed -> "Everything goes gray while this mode is on"
            look.grayscale -> "Wanted, but it needs one command from your laptop first"
            else -> "Needs one command from your laptop"
        },
        checked = look.grayscale && allowed,
        enabled = allowed,
    ) { onLook(look.copy(grayscale = it)) }
    CardSwitch(
        "Quiet status bar",
        if (allowed) "Hides most status bar icons. Some Samsung versions ignore this" else "Needs the same command",
        checked = look.quietStatusBar && allowed,
        enabled = allowed,
    ) { onLook(look.copy(quietStatusBar = it)) }
    if (!allowed) {
        if (showHow) Column(verticalArrangement = Arrangement.spacedBy(10.dp)) { LaptopCommand(container) }
        else TextButton(onClick = { showHow = true }) { Text("Show me the command") }
    }
}
