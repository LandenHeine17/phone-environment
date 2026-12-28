package dev.landen.env.settings

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.landen.env.core.AppContainer
import dev.landen.env.core.ui.GroupDivider
import dev.landen.env.core.ui.RowGroup
import dev.landen.env.core.ui.SectionLabel
import dev.landen.env.core.ui.SettingRow
import dev.landen.env.core.ui.SwitchRow
import dev.landen.env.looks.Backdrop
import dev.landen.env.looks.ModeLook
import dev.landen.env.looks.ModeLooksStore
import dev.landen.env.looks.PicturePick
import dev.landen.env.looks.PictureScreen
import dev.landen.env.looks.ScreenPictures
import kotlinx.coroutines.launch

/** One switch for a picture behind every screen that's black, which picture, and a choice for each screen. */
@Composable
internal fun OtherScreensPage(c: AppContainer, nav: SettingsNav) {
    val resolver = LocalContext.current.contentResolver
    val scope = rememberCoroutineScope()
    val screens by c.looks.screens.collectAsStateWithLifecycle()
    val looks by c.looks.looks.collectAsStateWithLifecycle()
    val home = looks[ModeLooksStore.BACKGROUND] ?: ModeLook()
    val others = looks[ModeLooksStore.OTHERS] ?: c.looks.others
    var choosing by rememberSaveable { mutableStateOf<PictureScreen?>(null) }
    var photoFor by rememberSaveable { mutableStateOf<PictureScreen?>(null) }
    var problem by remember { mutableStateOf<String?>(null) }

    fun set(next: ScreenPictures) = c.looks.setScreens(next)
    fun setOthers(block: (ModeLook) -> ModeLook) = c.looks.set(ModeLooksStore.OTHERS, block(c.looks.others))

    val pick = rememberLauncherForActivityResult(PickVisualMedia()) { uri: Uri? ->
        val screen = photoFor
        photoFor = null
        if (uri == null || screen == null) return@rememberLauncherForActivityResult
        problem = null
        scope.launch {
            if (c.looks.savePhoto(screen.id, uri)) {
                c.looks.set(screen.id, ModeLook(Backdrop.Photo))
                set(c.looks.screens.value.with(screen, PicturePick.Own))
            } else problem = "Couldn't use that picture. Try another."
        }
    }
    fun pickPhoto(s: PictureScreen) {
        photoFor = s
        runCatching { pick.launch(PickVisualMediaRequest(PickVisualMedia.ImageOnly)) }
    }

    val shared = if (screens.another) others else home
    Page(SettingsPage.OtherScreens.title, nav::back, subtitle = "Feed, Plans, Notes, Settings and the rest") {
        RowGroup(Modifier.padding(top = 8.dp)) {
            SwitchRow(
                "Show a picture behind them",
                checked = screens.on,
                onCheckedChange = { set(screens.copy(on = it)) },
                subtitle = "Every screen that's plain black without it",
            )
        }
        if (!screens.on) return@Page

        SectionLabel("Which picture")
        RowGroup {
            Choice("The same as Home", homeLine(home), selected = !screens.another) { set(screens.copy(another = false)) }
            GroupDivider()
            Choice("Another one", "All of these screens share it", selected = screens.another) { set(screens.copy(another = true)) }
        }
        if (screens.another) {
            Spacer(Modifier.height(12.dp))
            WallpaperChoices(
                c, nav,
                Wall(ModeLooksStore.OTHERS, null, others.backdrop.takeIf { others.showsPicture }, others.albumEvery),
                onUse = { b -> setOthers { it.with(b) } },
                onEvery = { m -> setOthers { it.copy(albumEvery = m) } },
            )
        }

        SectionLabel("Each screen")
        RowGroup {
            PictureScreen.entries.forEachIndexed { i, s ->
                if (i > 0) GroupDivider()
                SettingRow(s.title, subtitle = pickLine(screens.pick(s), s, sharedIsWallpaper = !shared.showsPicture), onClick = { choosing = s })
            }
        }
        problem?.let { PageText(it, MaterialTheme.colorScheme.error) }

        SectionLabel("How dark")
        PageCard {
            ShadeSlider(others.dim) { v -> setOthers { it.copy(dim = v) } }
            Small("Each picture gets the shade it needs so you can read what's on it, and a bright one gets more. This adds to that.")
        }
    }

    choosing?.let { s ->
        val now = screens.pick(s)
        val hasPhoto = remember(s) { c.looks.photoFile(s.id).exists() }
        fun choose(p: PicturePick) { choosing = null; set(screens.with(s, p)) }
        AlertDialog(
            onDismissRequest = { choosing = null },
            title = { Text(s.title) },
            text = {
                Column {
                    Choice("The same as the others", if (s.overApps && !shared.showsPicture) "Black, since your wallpaper can't show here" else "", selected = now == PicturePick.Shared) { choose(PicturePick.Shared) }
                    Choice("A photo of its own", if (hasPhoto) "Yours" else "Pick any picture", selected = now == PicturePick.Own) {
                        if (hasPhoto) choose(PicturePick.Own) else { choosing = null; pickPhoto(s) }
                    }
                    Choice("Black", "", selected = now == PicturePick.Black) { choose(PicturePick.Black) }
                }
            },
            confirmButton = { TextButton(onClick = { choosing = null }) { Text("Close") } },
            dismissButton = if (hasPhoto) ({ TextButton(onClick = { choosing = null; pickPhoto(s) }) { Text("Change its photo") } }) else null,
        )
    }
}

private fun homeLine(home: ModeLook): String = when (home.backdrop) {
    Backdrop.Photo -> "Your photo"
    Backdrop.Album -> "Your album, at random"
    Backdrop.Immich -> "Your photos from Immich, at random"
    else -> "Your phone's wallpaper"
}

internal fun pickLine(pick: PicturePick, s: PictureScreen, sharedIsWallpaper: Boolean): String = when (pick) {
    PicturePick.Own -> "A photo of its own"
    PicturePick.Black -> "Black"
    // Android only shows the wallpaper behind the home screen's own windows, not over another app.
    PicturePick.Shared -> if (s.overApps && sharedIsWallpaper) "Black. It sits on top of other apps, so it needs a photo" else "The same as the others"
}
