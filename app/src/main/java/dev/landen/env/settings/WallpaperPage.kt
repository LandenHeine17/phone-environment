package dev.landen.env.settings

import android.app.WallpaperManager
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.net.Uri
import android.text.format.DateFormat
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia
import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.landen.env.core.AppContainer
import dev.landen.env.core.ui.Dimens
import dev.landen.env.core.ui.EnvIcons
import dev.landen.env.core.ui.GroupDivider
import dev.landen.env.core.ui.RowGroup
import dev.landen.env.core.ui.SectionLabel
import dev.landen.env.core.ui.SettingRow
import dev.landen.env.core.ui.overPicture
import dev.landen.env.immich.LockScreen
import dev.landen.env.immich.Place
import dev.landen.env.looks.Backdrop
import dev.landen.env.looks.ModeLook
import dev.landen.env.looks.ModeLooksStore
import dev.landen.env.looks.ScreenPictures
import dev.landen.env.looks.rememberHomePhoto
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Date
import kotlin.math.roundToInt

/**
 * What's on one screen: its photos are kept under [id], [source] is null for the phone's own wallpaper.
 * Home and the lock screen work the same way, so both go through this.
 */
internal data class Wall(val id: Long, val place: Place?, val source: Backdrop?, val every: Int)

/** Shows this source from now on; null is the phone's own wallpaper. */
internal fun ModeLook.with(source: Backdrop?): ModeLook = when {
    source != null -> copy(backdrop = source)
    showsPicture -> copy(backdrop = Backdrop.Tinted)
    else -> this
}

/** Both screens side by side. Tap one, and the choices under it are for that one. */
@Composable
internal fun WallpaperPage(c: AppContainer, nav: SettingsNav) {
    val looks by c.looks.looks.collectAsStateWithLifecycle()
    val version by c.looks.photoVersion.collectAsStateWithLifecycle()
    val screens by c.looks.screens.collectAsStateWithLifecycle()
    val lock by c.lockScreen.state.collectAsStateWithLifecycle()
    val immich by c.immich.state.collectAsStateWithLifecycle()
    val look = looks[ModeLooksStore.BACKGROUND] ?: ModeLook()
    val scope = rememberCoroutineScope()
    val resolver = LocalContext.current.contentResolver
    var place by rememberSaveable { mutableStateOf(Place.Home) }
    var asking by remember { mutableStateOf<(() -> Unit)?>(null) }

    val home = Wall(ModeLooksStore.BACKGROUND, Place.Home, look.backdrop.takeIf { look.showsPicture }, look.albumEvery)
    val locked = Wall(ModeLooksStore.LOCK, Place.Lock, lock.source, lock.every)
    fun use(p: Place, source: Backdrop?) =
        if (p == Place.Home) c.looks.setBackground(c.looks.background.with(source)) else c.lockScreen.use(source)

    val homePicture = rememberHomePhoto(c.looks)
    val lockPicture by produceState<ImageBitmap?>(null, lock.source, lock.changedAt, version, immich.lock) {
        value = withContext(Dispatchers.IO) { c.lockScreen.showing()?.let { u -> c.looks.screenSize.let { (w, h) -> c.looks.loadPicture(u, minOf(w, h), maxOf(w, h)) } }?.image }
    }

    Page(SettingsPage.Background.title, nav::back, subtitle = "Tap a screen to change it") {
        Row(Modifier.fillMaxWidth().padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(20.dp, Alignment.CenterHorizontally)) {
            Screen(Place.Lock, lock.source, lockPicture, 0f, place == Place.Lock, { place = Place.Lock }) { LockFace() }
            Screen(Place.Home, home.source, homePicture, look.dim, place == Place.Home, { place = Place.Home }) { HomeFace() }
        }
        Spacer(Modifier.height(16.dp))
        AnimatedContent(place, label = "screen") { p ->
            val wall = if (p == Place.Home) home else locked
            val other = Place.entries.first { it != p }
            Column {
                WallpaperChoices(
                    c, nav, wall,
                    onUse = { use(p, it) },
                    onEvery = { m -> if (p == Place.Home) c.looks.setBackground(c.looks.background.copy(albumEvery = m)) else c.lockScreen.every(m) },
                    onNext = when { p == Place.Lock -> ({ c.appScope.launch { c.lockScreen.change() }; Unit }); look.albumEvery == 0 -> ({ c.looks.shown.next() }); else -> null },
                    // The picture that's there now is gone for good, so that's asked first.
                    before = { go -> if (p == Place.Lock && lock.source == null) asking = go else go() },
                    onBoth = {
                        val source = wall.source
                        val go: () -> Unit = {
                            scope.launch {
                                if (source == Backdrop.Immich) c.immich.pickTheSame(p, other)
                                else if (source == null || !c.looks.copyPictures(wall.id, if (other == Place.Home) home.id else locked.id, source, resolver)) return@launch
                                use(other, source)
                                place = other
                            }
                        }
                        if (other == Place.Lock && lock.source == null) asking = go else go()
                    },
                )
                if (p == Place.Lock) lock.problem?.let { PageText(it, MaterialTheme.colorScheme.error) }
                if (p == Place.Home) HomeExtras(look) { c.looks.setBackground(it(c.looks.background)) }
            }
        }
        SectionLabel("Also")
        RowGroup {
            SettingRow(SettingsPage.OtherScreens.title, subtitle = otherScreensLine(screens), icon = EnvIcons.Picture, onClick = { nav.open(SettingsPage.OtherScreens) })
            GroupDivider()
            SettingRow(
                "Immich",
                subtitle = if (!immich.connected) "Not connected" else immich.albumName?.let { "$it, ${photos(immich.photos.size)}" } ?: "No album chosen yet",
                icon = EnvIcons.Cloud,
                onClick = { nav.open(SettingsPage.Immich) },
            )
        }
    }

    asking?.let { go ->
        AlertDialog(
            onDismissRequest = { asking = null },
            title = { Text("Replace your lock screen picture?") },
            text = { Text(LOCK_WARNING) },
            confirmButton = { TextButton(onClick = { asking = null; go() }) { Text("Replace it") } },
            dismissButton = { TextButton(onClick = { asking = null }) { Text("Cancel") } },
        )
    }
}

/** For the row that leads here. */
internal fun wallpaperLine(home: ModeLook?, lock: Backdrop?): String {
    val h = wallLine(home?.backdrop?.takeIf { home.showsPicture })
    val l = wallLine(lock)
    return if (h == l) "Home and lock screen: $h" else "Home: $h. Lock screen: $l"
}

private fun wallLine(source: Backdrop?) = when (source) {
    Backdrop.Photo -> "one photo"
    Backdrop.Album -> "an album"
    Backdrop.Immich -> "Immich"
    else -> "the phone's own"
}

/** One line on what the other screens show now. */
internal fun otherScreensLine(s: ScreenPictures): String = when {
    !s.on -> "Black. Feed, Plans, Notes, Settings and the rest"
    s.another -> "A picture of their own"
    else -> "The same as Home"
}

// --- The two phones ---

@Composable
private fun Screen(place: Place, source: Backdrop?, picture: ImageBitmap?, dim: Float, on: Boolean, onClick: () -> Unit, face: @Composable BoxScope.() -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(26.dp)
    Column(
        Modifier.width(148.dp).clip(RoundedCornerShape(30.dp)).clickable(onClick = onClick)
            .semantics { selected = on; role = Role.Tab; contentDescription = place.title },
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            Modifier.fillMaxWidth().aspectRatio(9f / 18.5f)
                .border(if (on) 3.dp else 1.dp, if (on) scheme.primary else scheme.outlineVariant, RoundedCornerShape(30.dp))
                .padding(5.dp).clip(shape),
        ) {
            if (picture != null) Image(picture, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            else if (source == null) Box(Modifier.fillMaxSize().background(Brush.linearGradient(phoneColors(place))))
            else Box(Modifier.fillMaxSize().background(scheme.surfaceContainerHigh)) // still being read
            if (dim > 0f) Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = dim)))
            face()
        }
        Row(Modifier.padding(top = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            if (on) Icon(Icons.Filled.Check, null, Modifier.padding(end = 4.dp).size(16.dp), tint = scheme.primary)
            Text(place.title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, color = if (on) scheme.primary else scheme.onSurface)
        }
        Text(wallLine(source).replaceFirstChar { it.uppercase() }, style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant, textAlign = TextAlign.Center, modifier = Modifier.padding(bottom = 8.dp))
    }
}

/** Android doesn't let an app see the phone's own wallpaper, only its main colors. */
@Composable
private fun phoneColors(place: Place): List<Color> {
    val context = LocalContext.current
    val fallback = listOf(MaterialTheme.colorScheme.primaryContainer, MaterialTheme.colorScheme.surfaceContainerHighest)
    return remember(place, fallback) {
        runCatching {
            val wm = WallpaperManager.getInstance(context)
            val colors = (if (place == Place.Lock) wm.getWallpaperColors(WallpaperManager.FLAG_LOCK) else null) ?: wm.getWallpaperColors(WallpaperManager.FLAG_SYSTEM)
            colors?.let { listOfNotNull(it.primaryColor, it.secondaryColor, it.tertiaryColor).map { x -> Color(x.toArgb()) } }?.let { if (it.size == 1) it + it.first().copy(alpha = 0.6f) else it }
        }.getOrNull() ?: fallback
    }
}

@Composable
private fun clock(): String {
    val context = LocalContext.current
    return remember { DateFormat.format(if (DateFormat.is24HourFormat(context)) "H:mm" else "h:mm", Date()).toString() }
}

@Composable
private fun BoxScope.LockFace() {
    Column(Modifier.align(Alignment.TopCenter).padding(top = 34.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Icon(Icons.Filled.Lock, null, Modifier.size(12.dp), tint = Color.White)
        Text(clock(), color = Color.White, fontSize = 34.sp, fontWeight = FontWeight.Light, lineHeight = 40.sp)
        Text(remember { DateFormat.format("EEE, MMM d", Date()).toString() }, color = Color.White, fontSize = 10.sp, lineHeight = 14.sp)
    }
    Row(Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(12.dp), horizontalArrangement = Arrangement.SpaceBetween) {
        repeat(2) { Box(Modifier.size(22.dp).clip(CircleShape).background(Color.Black.copy(alpha = 0.35f))) }
    }
}

@Composable
private fun BoxScope.HomeFace() {
    val glass = Color.Black.copy(alpha = 0.34f)
    Column(Modifier.align(Alignment.TopStart).fillMaxWidth().padding(horizontal = 10.dp).padding(top = 18.dp)) {
        Box(Modifier.width(38.dp).height(14.dp).clip(CircleShape).background(glass))
        Text(clock(), Modifier.padding(top = 8.dp), color = Color.White, fontSize = 34.sp, fontWeight = FontWeight.Light, lineHeight = 40.sp)
        Text(remember { DateFormat.format("EEEE, MMM d", Date()).toString() }, color = Color.White, fontSize = 9.sp, lineHeight = 13.sp, maxLines = 1)
        Box(Modifier.padding(top = 12.dp).fillMaxWidth().height(44.dp).clip(RoundedCornerShape(10.dp)).background(glass))
    }
    Row(Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(10.dp).height(24.dp).clip(CircleShape).background(glass).padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(Icons.Filled.Search, null, Modifier.size(11.dp), tint = Color.White.copy(alpha = 0.8f))
    }
}

// --- What a screen shows ---

/** The same four choices for every screen, and under them what goes with the one you chose. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun WallpaperChoices(
    c: AppContainer,
    nav: SettingsNav,
    wall: Wall,
    onUse: (Backdrop?) -> Unit,
    onEvery: (Int) -> Unit,
    onNext: (() -> Unit)? = null,
    before: (() -> Unit) -> Unit = { it() },
    onBoth: (() -> Unit)? = null,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val version by c.looks.photoVersion.collectAsStateWithLifecycle()
    val immich by c.immich.state.collectAsStateWithLifecycle()
    val hasPhoto = remember(version, wall.id) { c.looks.photoFile(wall.id).exists() }
    val album by produceState<List<Uri>>(emptyList(), version, wall.id) { value = withContext(Dispatchers.IO) { c.looks.albumPhotos(wall.id) } }
    val hasAlbum = remember(version, wall.id) { c.looks.hasAlbum(wall.id) }
    val picked = wall.place?.let { immich.showing(it) }.orEmpty()
    var problem by remember { mutableStateOf<String?>(null) }
    var working by remember { mutableStateOf(false) }

    fun take(uris: List<Uri>, asAlbum: Boolean) {
        if (uris.isEmpty()) return
        problem = null
        working = true
        scope.launch {
            val ok = if (asAlbum) c.looks.saveAlbumPhotos(wall.id, uris, context.contentResolver) > 0 else c.looks.savePhoto(wall.id, uris.first())
            working = false
            if (ok) onUse(if (asAlbum) Backdrop.Album else Backdrop.Photo)
            else problem = "Couldn't use ${if (uris.size == 1) "that picture" else "those photos"}. Try another."
        }
    }
    val onePhoto = rememberLauncherForActivityResult(PickVisualMedia()) { uri -> take(listOfNotNull(uri), asAlbum = false) }
    val manyPhotos = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(ModeLooksStore.MAX_ALBUM)) { uris -> take(uris, asAlbum = true) }
    val folder = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) {
            problem = null
            c.looks.setAlbumFolder(wall.id, uri, context.contentResolver)
            onUse(Backdrop.Album)
        }
    }
    val images = PickVisualMediaRequest(PickVisualMedia.ImageOnly)
    fun pickPhoto() { runCatching { onePhoto.launch(images) } }
    fun pickAlbum() { runCatching { manyPhotos.launch(images) } }
    fun openImmich() = if (wall.place != null && immich.connected && immich.albumId != null) nav.pickPhotos(wall.place) else nav.open(SettingsPage.Immich)

    Row(Modifier.fillMaxWidth().padding(horizontal = Dimens.ScreenPad), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Source("Phone's own", EnvIcons.Phone, wall.source == null) { if (wall.source != null) onUse(null) }
        Source("One photo", EnvIcons.Picture, wall.source == Backdrop.Photo) {
            if (wall.source != Backdrop.Photo) before { if (hasPhoto) onUse(Backdrop.Photo) else pickPhoto() }
        }
        Source("Album", EnvIcons.Album, wall.source == Backdrop.Album) {
            if (wall.source != Backdrop.Album) before { if (hasAlbum) onUse(Backdrop.Album) else pickAlbum() }
        }
        // Without photos to show yet, picking comes first, and asks there.
        if (wall.place != null) Source("Immich", EnvIcons.Cloud, wall.source == Backdrop.Immich) {
            if (picked.isEmpty()) openImmich() else if (wall.source != Backdrop.Immich) before { onUse(Backdrop.Immich) }
        }
    }
    Spacer(Modifier.height(8.dp))
    PageCard {
        when (wall.source) {
            Backdrop.Photo -> OutlinedButton(onClick = ::pickPhoto) { Text("Change the photo") }
            Backdrop.Album -> {
                Text(
                    when {
                        album.size == 1 -> "1 photo"
                        album.isNotEmpty() -> "${album.size} photos, one at random"
                        else -> "The folder has no photos in it, or it's gone"
                    },
                    style = MaterialTheme.typography.titleSmall,
                )
                Thumbs(album.take(THUMBS), { it.toString() }, onPick = ::pickAlbum) { smallCopy(context.contentResolver, it) }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = ::pickAlbum) { Text("Pick photos") }
                    TextButton(onClick = { runCatching { folder.launch(null) } }) { Text("Use a whole folder") }
                }
                Small("With a folder, new photos in it join by themselves. In Samsung Gallery each album is a folder, like DCIM/Camera.")
            }
            Backdrop.Immich -> {
                Text(when (picked.size) { 0 -> "No photos picked"; 1 -> "1 photo"; else -> "${picked.size} photos, one at random" }, style = MaterialTheme.typography.titleSmall)
                Thumbs(picked.take(THUMBS), { it }, onPick = ::openImmich) { c.immich.small(it) }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = ::openImmich) { Text("Pick photos") }
                    SyncNow(c, immich)
                }
                Small(syncLine(immich))
                immich.problem?.let { Small(it, MaterialTheme.colorScheme.error) }
            }
            else -> {
                Text(if (wall.place == Place.Lock) "Phone Env leaves your lock screen alone. Change it in your phone's settings, or choose a picture here." else "Whatever is set in your phone's settings.", style = MaterialTheme.typography.bodyMedium)
                OutlinedButton(onClick = { context.startSafely(Intent(Intent.ACTION_SET_WALLPAPER)) }) { Text("Phone's wallpaper settings") }
            }
        }
        if (working) Small("Copying your photos…")
        problem?.let { Small(it, MaterialTheme.colorScheme.error) }
        if (onBoth != null && wall.source != null) TextButton(onClick = onBoth) { Text(if (wall.place == Place.Home) "Use this on the lock screen too" else "Use this on Home too") }
    }
    if (wall.source == Backdrop.Album || wall.source == Backdrop.Immich) {
        SectionLabel("Next photo")
        PageCard {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                (if (wall.place == Place.Lock) LockScreen.EVERY else ModeLook.ALBUM_EVERY).forEach { m ->
                    FilterChip(selected = wall.every == m, onClick = { onEvery(m) }, label = { Text(everyLabel(m, wall.place)) })
                }
            }
            if (onNext != null) TextButton(onClick = onNext) { Text("Show the next one now") }
            if (wall.place == Place.Lock) Small("It changes as soon as the screen turns off. If you still see Samsung's own picture, turn off Dynamic Lock screen in Samsung's Settings → Wallpaper and style.")
        }
    }
}

private const val THUMBS = 12

private fun everyLabel(minutes: Int, place: Place?) = when (minutes) {
    0 -> if (place == Place.Lock) "Each time it locks" else "Each visit"
    60 -> "1 hour"
    1440 -> "1 day"
    else -> "$minutes min"
}

@Composable
private fun androidx.compose.foundation.layout.RowScope.Source(title: String, icon: ImageVector, on: Boolean, onClick: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val ink = if (on) scheme.onPrimaryContainer else scheme.onSurface
    Column(
        Modifier.weight(1f).heightIn(min = 84.dp).clip(RoundedCornerShape(20.dp))
            .background(if (on) scheme.primaryContainer else scheme.surfaceContainerHigh.overPicture())
            .then(if (on) Modifier.border(2.dp, scheme.primary, RoundedCornerShape(20.dp)) else Modifier)
            .clickable(onClick = onClick)
            .semantics(mergeDescendants = true) { selected = on; role = Role.RadioButton }
            .padding(horizontal = 4.dp, vertical = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterVertically),
    ) {
        Icon(icon, null, Modifier.size(24.dp), tint = if (on) ink else scheme.primary)
        Text(title, style = MaterialTheme.typography.labelMedium, color = ink, maxLines = 1, textAlign = TextAlign.Center)
    }
}

/** The photos taking turns, small, and a plus that leads to picking them. */
@Composable
private fun <T : Any> Thumbs(from: List<T>, key: (T) -> Any, onPick: () -> Unit, load: suspend (T) -> Bitmap?) {
    val shape = RoundedCornerShape(12.dp)
    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        items(from, key = key) { x ->
            val picture by produceState<Bitmap?>(null, x) { value = load(x) }
            Box(Modifier.width(54.dp).height(80.dp).clip(shape).background(MaterialTheme.colorScheme.surfaceContainerHighest)) {
                picture?.let { b -> Image(remember(b) { b.asImageBitmap() }, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
            }
        }
        item("pick") {
            Box(
                Modifier.width(54.dp).height(80.dp).clip(shape).background(MaterialTheme.colorScheme.surfaceContainerHighest).clickable(onClick = onPick),
                contentAlignment = Alignment.Center,
            ) { Icon(Icons.Filled.Add, contentDescription = "Choose which photos", tint = MaterialTheme.colorScheme.primary) }
        }
    }
}

private suspend fun smallCopy(resolver: android.content.ContentResolver, uri: Uri): Bitmap? = withContext(Dispatchers.IO) {
    runCatching {
        ImageDecoder.decodeBitmap(ImageDecoder.createSource(resolver, uri)) { d, info, _ ->
            val scale = 240f / minOf(info.size.width, info.size.height)
            if (scale < 1f) d.setTargetSize((info.size.width * scale).roundToInt().coerceAtLeast(1), (info.size.height * scale).roundToInt().coerceAtLeast(1))
        }
    }.getOrNull()
}

// --- Only for Home ---

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun HomeExtras(look: ModeLook, set: ((ModeLook) -> ModeLook) -> Unit) {
    SectionLabel("How dark")
    PageCard {
        ShadeSlider(look.dim) { v -> set { it.copy(dim = v) } }
        Small("${(look.dim * 100).roundToInt()}% shade, so the clock and icons stay easy to read")
    }
    // With a photo, the space takes the mode's color by itself.
    if (look.showsPicture) return
    SectionLabel("Space around the other rooms")
    PageCard {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Backdrop.entries.filter { !ModeLook(it).showsPicture }.forEach { b ->
                FilterChip(selected = look.backdrop == b, onClick = { set { it.copy(backdrop = b) } }, label = { Text(b.title) })
            }
        }
        Small(look.backdrop.blurb)
    }
}

@Composable
internal fun ShadeSlider(value: Float, onChange: (Float) -> Unit) {
    var dim by remember(value) { mutableFloatStateOf(value) }
    Slider(value = dim, onValueChange = { dim = (it * 20).roundToInt() / 20f }, onValueChangeFinished = { onChange(dim) }, valueRange = 0f..0.8f)
}

@Composable
internal fun Choice(title: String, subtitle: String, selected: Boolean, onClick: () -> Unit) =
    SettingRow(title, subtitle = subtitle.ifEmpty { null }, onClick = onClick, trailing = { RadioButton(selected = selected, onClick = onClick) })
