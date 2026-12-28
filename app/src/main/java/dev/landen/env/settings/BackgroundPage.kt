package dev.landen.env.settings

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.landen.env.core.AppContainer
import dev.landen.env.core.ui.EnvIcons
import dev.landen.env.core.ui.GroupDivider
import dev.landen.env.core.ui.RowGroup
import dev.landen.env.core.ui.SectionLabel
import dev.landen.env.core.ui.SettingRow
import dev.landen.env.immich.Place
import dev.landen.env.looks.Backdrop
import dev.landen.env.looks.ModeLook
import dev.landen.env.looks.ModeLooksStore
import dev.landen.env.looks.ScreenPictures
import dev.landen.env.looks.rememberHomePhoto
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

/** Home's background, the same in every mode: your wallpaper, one photo, or an album that moves along. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun BackgroundPage(c: AppContainer, nav: SettingsNav) {
    val looks by c.looks.looks.collectAsStateWithLifecycle()
    val screens by c.looks.screens.collectAsStateWithLifecycle()
    val look = looks[ModeLooksStore.BACKGROUND] ?: ModeLook()
    val picture = rememberHomePhoto(c.looks)
    fun set(block: (ModeLook) -> ModeLook) = c.looks.setBackground(block(c.looks.background))

    Page(SettingsPage.Background.title, nav::back, subtitle = "Behind Home, the same in every mode") {
        if (look.showsPicture && picture != null) {
            Box(Modifier.fillMaxWidth().padding(vertical = 8.dp), contentAlignment = Alignment.Center) {
                Box(Modifier.fillMaxWidth(0.42f).aspectRatio(9f / 19.5f).clip(RoundedCornerShape(24.dp))) {
                    Image(picture, contentDescription = "How Home looks", contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                    Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = look.dim)))
                }
            }
        }
        PictureChoices(c, ModeLooksStore.BACKGROUND, look, onNext = { c.looks.shown.next() }, onImmich = { nav.open(SettingsPage.Immich) }) { set(it) }
        RowGroup(Modifier.padding(top = 16.dp)) {
            SettingRow(SettingsPage.OtherScreens.title, subtitle = otherScreensLine(screens), icon = EnvIcons.Picture, onClick = { nav.open(SettingsPage.OtherScreens) })
        }
        SectionLabel("How dark")
        PageCard {
            ShadeSlider(look.dim) { v -> set { it.copy(dim = v) } }
            Small("${(look.dim * 100).roundToInt()}% shade, so the clock and icons stay easy to read")
        }
        SectionLabel("Space around the other rooms")
        PageCard {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                val plain = Backdrop.entries.filter { !ModeLook(it).showsPicture }
                plain.forEach { b ->
                    FilterChip(selected = look.backdrop == b, enabled = !look.showsPicture, onClick = { set { it.copy(backdrop = b) } }, label = { Text(b.title) })
                }
            }
            Small(if (look.showsPicture) "With a photo, the space takes the mode's color" else look.backdrop.blurb)
        }
    }
}

/** One line on what the other screens show now, for the rows that lead there. */
internal fun otherScreensLine(s: ScreenPictures): String = when {
    !s.on -> "Off, they're black. Feed, Plans, Notes, Settings and the rest"
    s.another -> "On, with a picture of their own"
    else -> "On, the same as Home"
}

@Composable
internal fun ShadeSlider(value: Float, onChange: (Float) -> Unit) {
    var dim by remember(value) { mutableFloatStateOf(value) }
    Slider(value = dim, onValueChange = { dim = (it * 20).roundToInt() / 20f }, onValueChangeFinished = { onChange(dim) }, valueRange = 0f..0.8f)
}

/** The wallpaper, one photo or an album, kept under [id]. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun PictureChoices(c: AppContainer, id: Long, look: ModeLook, onNext: (() -> Unit)? = null, onImmich: (() -> Unit)? = null, set: ((ModeLook) -> ModeLook) -> Unit) {
    val resolver = LocalContext.current.contentResolver
    val scope = rememberCoroutineScope()
    val version by c.looks.photoVersion.collectAsStateWithLifecycle()
    val hasPhoto = remember(version) { c.looks.photoFile(id).exists() }
    val album by produceState<List<Uri>>(emptyList(), version) { value = withContext(Dispatchers.IO) { c.looks.albumPhotos(id) } }
    val hasAlbum = remember(version) { c.looks.hasAlbum(id) }
    var problem by remember { mutableStateOf<String?>(null) }
    var working by remember { mutableStateOf(false) }

    fun use(uris: List<Uri>, asAlbum: Boolean) {
        if (uris.isEmpty()) return
        problem = null
        working = true
        scope.launch {
            val ok = if (asAlbum) c.looks.saveAlbumPhotos(id, uris, resolver) > 0 else c.looks.savePhoto(id, uris.first())
            working = false
            if (ok) set { it.copy(backdrop = if (asAlbum) Backdrop.Album else Backdrop.Photo) }
            else problem = "Couldn't use ${if (uris.size == 1) "that picture" else "those photos"}. Try another."
        }
    }
    val onePhoto = rememberLauncherForActivityResult(PickVisualMedia()) { uri -> use(listOfNotNull(uri), asAlbum = false) }
    val manyPhotos = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(ModeLooksStore.MAX_ALBUM)) { uris -> use(uris, asAlbum = true) }
    val folder = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) {
            problem = null
            c.looks.setAlbumFolder(id, uri, resolver)
            set { it.copy(backdrop = Backdrop.Album) }
        }
    }
    val images = PickVisualMediaRequest(PickVisualMedia.ImageOnly)
    fun pickPhoto() { runCatching { onePhoto.launch(images) } }
    fun pickAlbum() { runCatching { manyPhotos.launch(images) } }

    RowGroup(Modifier.padding(top = 8.dp)) {
        Choice("Your phone's wallpaper", "Whatever is set in Android", selected = !look.showsPicture) {
            set { if (it.showsPicture) it.copy(backdrop = Backdrop.Tinted) else it }
        }
        GroupDivider()
        Choice("One photo", if (hasPhoto) "Yours" else "Pick any picture", selected = look.backdrop == Backdrop.Photo) {
            if (hasPhoto) set { it.copy(backdrop = Backdrop.Photo) } else pickPhoto()
        }
        GroupDivider()
        Choice(
            "Photos from an album",
            when {
                album.size == 1 -> "1 photo"
                album.isNotEmpty() -> "${album.size} photos, at random"
                hasAlbum -> "The folder has no photos in it, or it's gone"
                else -> "They change by themselves"
            },
            selected = look.backdrop == Backdrop.Album,
        ) { if (hasAlbum) set { it.copy(backdrop = Backdrop.Album) } else pickAlbum() }
        if (onImmich != null) {
            val immich by c.immich.state.collectAsStateWithLifecycle()
            val picked = immich.showing(Place.Home).size
            GroupDivider()
            Choice(
                "Photos from Immich",
                when (picked) { 0 -> "Your album there, only the ones you pick"; 1 -> "1 photo you picked"; else -> "$picked photos you picked, at random" },
                selected = look.backdrop == Backdrop.Immich,
            ) { if (picked > 0) set { it.copy(backdrop = Backdrop.Immich) } else onImmich() }
        }
    }
    if (working) PageText("Copying your photos…")
    problem?.let { PageText(it, MaterialTheme.colorScheme.error) }

    if (look.backdrop == Backdrop.Photo) {
        PageCard { OutlinedButton(onClick = ::pickPhoto) { Text("Change the photo") } }
    }
    if (look.backdrop == Backdrop.Immich && onImmich != null) {
        SectionLabel("Next photo")
        PageCard {
            EveryChips(look) { m -> set { it.copy(albumEvery = m) } }
            if (onNext != null && look.albumEvery == 0) TextButton(onClick = onNext) { Text("Show me the next one") }
            Button(onClick = onImmich) { Text("Pick photos") }
        }
    }
    if (look.backdrop == Backdrop.Album) {
        SectionLabel("Next photo")
        PageCard {
            EveryChips(look) { m -> set { it.copy(albumEvery = m) } }
            if (onNext != null && look.albumEvery == 0 && album.size > 1) TextButton(onClick = onNext) { Text("Show me the next one") }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = ::pickAlbum) { Text("Pick photos") }
                OutlinedButton(onClick = { runCatching { folder.launch(null) } }) { Text("Use a folder") }
            }
            Small("Each photo is cut around the faces in it. Your phone finds them itself, once per photo.")
            Small("Pick up to ${ModeLooksStore.MAX_ALBUM} photos, or a folder so new photos in it join by themselves. In Samsung Gallery each album is a folder, like DCIM/Camera.")
        }
    }
}

/** How often Home's next photo comes up. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun EveryChips(look: ModeLook, onEvery: (Int) -> Unit) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        ModeLook.ALBUM_EVERY.forEach { m ->
            FilterChip(
                selected = look.albumEvery == m,
                onClick = { onEvery(m) },
                label = { Text(when (m) { 0 -> "Each visit"; 1 -> "1 min"; 60 -> "1 hour"; else -> "$m min" }) },
            )
        }
    }
}

@Composable
internal fun Choice(title: String, subtitle: String, selected: Boolean, onClick: () -> Unit) =
    SettingRow(title, subtitle = subtitle.ifEmpty { null }, onClick = onClick, trailing = { RadioButton(selected = selected, onClick = onClick) })
