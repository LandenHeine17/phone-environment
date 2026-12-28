package dev.landen.env.settings

import android.graphics.Bitmap
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.landen.env.core.AppContainer
import dev.landen.env.core.ui.Dimens
import dev.landen.env.core.ui.EmptyState
import dev.landen.env.core.ui.EnvCard
import dev.landen.env.core.ui.EnvIcons
import dev.landen.env.core.ui.EnvPanel
import dev.landen.env.core.ui.Notice
import dev.landen.env.core.ui.Pill
import dev.landen.env.core.ui.Tone
import dev.landen.env.immich.ImmichState
import dev.landen.env.immich.Place
import dev.landen.env.looks.Backdrop
import dev.landen.env.looks.ModeLooksStore
import dev.landen.env.looks.Picture
import kotlinx.coroutines.launch

private enum class Filter(val title: String) { All("All"), Picked("Picked"), Left("Not picked") }

/** Every photo in the album. Tap to pick for Home or for the lock screen, hold to see how it looks there. */
@Composable
internal fun ImmichPickPage(c: AppContainer, place: Place, onPlace: (Place) -> Unit, onBack: () -> Unit) {
    val s by c.immich.state.collectAsStateWithLifecycle()
    val looks by c.looks.looks.collectAsStateWithLifecycle()
    val lock by c.lockScreen.state.collectAsStateWithLifecycle()
    var filter by rememberSaveable { mutableStateOf(Filter.All) }
    var open by rememberSaveable { mutableStateOf<String?>(null) }
    val picks = s.picks(place)
    // Worked out when you choose the filter, so a photo doesn't jump away under your finger as you tap it.
    val shown = remember(s.photos, filter, place) {
        when (filter) { Filter.All -> s.photos; Filter.Picked -> s.photos.filter { it in picks }; Filter.Left -> s.photos.filter { it !in picks } }
    }
    LaunchedEffect(Unit) { c.appScope.launch { c.immich.sync(maxAgeMs = 60_000) } }

    val inUse = if (place == Place.Home) looks[ModeLooksStore.BACKGROUND]?.backdrop == Backdrop.Immich else lock.source == Backdrop.Immich
    EnvPanel(
        title = SettingsPage.ImmichPick.title,
        subtitle = "${s.albumName ?: "Your album"} · tap to pick, hold to look",
        onBack = onBack,
        bottomBar = {
            when {
                s.problem != null -> Notice(s.problem.orEmpty(), tone = Tone.Error)
                s.showing(place).isNotEmpty() && !inUse && place == Place.Home ->
                    UseThem("Home doesn't use these yet.", "Use them on Home") { c.looks.setBackground(c.looks.background.copy(backdrop = Backdrop.Immich)) }
                s.showing(place).isNotEmpty() && !inUse ->
                    UseThem("Your lock screen doesn't use these yet." + (if (lock.on) "" else " $LOCK_WARNING"), "Use them on the lock screen") { c.lockScreen.use(Backdrop.Immich) }
                s.getting > 0 -> PageText("Copying ${s.getting} to your phone…")
            }
        },
    ) {
        Row(Modifier.fillMaxWidth().padding(horizontal = Dimens.ScreenPad, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Place.entries.forEach { p -> PlaceTab(p, s.showing(p).size, p == place, Modifier.weight(1f)) { onPlace(p) } }
        }
        Row(Modifier.padding(horizontal = Dimens.ScreenPad), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Filter.entries.forEach { f -> FilterChip(selected = f == filter, onClick = { filter = f }, label = { Text(f.title) }) }
        }
        if (shown.isEmpty()) {
            if (s.syncing && s.photos.isEmpty()) PageText("Reading the album…")
            else EmptyState(EnvIcons.Picture, if (s.photos.isEmpty()) "No photos in this album" else "Nothing here", if (filter == Filter.Picked) "Tap photos under All to pick them for ${where(place)}." else if (s.photos.isEmpty()) "Add some in Immich and they show up here." else "You picked them all.")
        } else LazyVerticalGrid(
            columns = GridCells.Fixed(3),
            state = rememberLazyGridState(),
            contentPadding = PaddingValues(Dimens.ScreenPad),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.weight(1f).fillMaxWidth(),
        ) {
            itemsIndexed(shown, key = { _, id -> id }) { i, id ->
                PhotoTile(c, s, id, i + 1, place, onOpen = { open = id }) { c.immich.pick(id, place, id !in s.picks(place)) }
            }
        }
    }
    open?.let { id -> HowItLooks(c, s, id) { open = null } }
}

@Composable
private fun UseThem(text: String, button: String, onUse: () -> Unit) {
    EnvCard(Modifier.padding(horizontal = Dimens.ScreenPad, vertical = 6.dp)) {
        Text(text, style = MaterialTheme.typography.bodyMedium)
        Button(onClick = onUse, Modifier.fillMaxWidth().padding(top = 10.dp)) { Text(button) }
    }
}

private fun where(p: Place) = if (p == Place.Home) "Home" else "the lock screen"

@Composable
private fun PlaceTab(place: Place, count: Int, on: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Row(
        modifier.heightIn(min = 52.dp).clip(RoundedCornerShape(18.dp))
            .background(if (on) scheme.primary else scheme.surfaceContainerHigh)
            .clickable(onClick = onClick)
            .semantics { selected = on }
            .padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        Text(place.title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, color = if (on) scheme.onPrimary else scheme.onSurface)
        Text("  $count", style = MaterialTheme.typography.titleSmall, color = (if (on) scheme.onPrimary else scheme.onSurface).copy(alpha = 0.7f))
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun PhotoTile(c: AppContainer, s: ImmichState, id: String, n: Int, place: Place, onOpen: () -> Unit, onTap: () -> Unit) {
    val picked = id in s.picks(place)
    val other = Place.entries.first { it != place }
    val elsewhere = id in s.picks(other)
    val shape = RoundedCornerShape(16.dp)
    val small by produceState<Bitmap?>(c.immich.smallNow(id), id) { if (value == null) value = c.immich.small(id) }
    Box(
        Modifier.aspectRatio(3f / 4f).clip(shape)
            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .then(if (picked) Modifier.border(4.dp, MaterialTheme.colorScheme.primary, shape) else Modifier)
            .combinedClickable(onClick = onTap, onLongClickLabel = "See how it looks", onLongClick = onOpen)
            .semantics {
                selected = picked
                contentDescription = "Photo $n" + (if (picked) ", picked for ${where(place)}" else "") + (if (elsewhere) ", on ${where(other)}" else "")
            },
    ) {
        small?.let { b -> Image(remember(b) { b.asImageBitmap() }, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
        if (picked) Box(Modifier.align(Alignment.TopEnd).padding(8.dp).size(26.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primary), contentAlignment = Alignment.Center) {
            Icon(Icons.Filled.Check, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onPrimary)
        }
        if (elsewhere) Pill(if (other == Place.Home) "Home" else "Lock", Modifier.align(Alignment.BottomStart).padding(8.dp))
    }
}

/** One photo, cut the way the screen would show it, with a switch for each place. */
@Composable
private fun HowItLooks(c: AppContainer, s: ImmichState, id: String, onClose: () -> Unit) {
    val picture by produceState<Pair<Boolean, Picture?>>(true to null, id) { value = false to c.immich.preview(id) }
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Column(Modifier.fillMaxSize().background(Color.Black).safeDrawingPadding(), horizontalAlignment = Alignment.CenterHorizontally) {
            Box(Modifier.weight(1f).padding(12.dp), contentAlignment = Alignment.Center) {
                val image = picture.second?.image
                when {
                    image != null -> Image(image, "How it looks on your screen", Modifier.fillMaxHeight().aspectRatio(image.width / image.height.toFloat(), matchHeightConstraintsFirst = true).clip(RoundedCornerShape(28.dp)), contentScale = ContentScale.Crop)
                    picture.first -> {
                        // The small one until the real cut is worked out.
                        c.immich.smallNow(id)?.let { b -> Image(remember(b) { b.asImageBitmap() }, null, Modifier.fillMaxHeight().aspectRatio(c.looks.screenSize.let { (w, h) -> minOf(w, h) / maxOf(w, h).toFloat() }, matchHeightConstraintsFirst = true).clip(RoundedCornerShape(28.dp)), contentScale = ContentScale.Crop, alpha = 0.5f) }
                        CircularProgressIndicator()
                    }
                    else -> Text("Couldn't get this photo from Immich.", color = Color.White)
                }
            }
            EnvCard(Modifier.padding(horizontal = Dimens.ScreenPad, vertical = 8.dp)) {
                Place.entries.forEach { p -> CardSwitch(p.title, null, id in s.picks(p)) { on -> c.immich.pick(id, p, on) } }
                TextButton(onClick = onClose, Modifier.align(Alignment.End)) { Text("Done") }
            }
        }
    }
}
