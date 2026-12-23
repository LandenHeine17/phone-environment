package dev.landen.env.looks

import android.app.WallpaperColors
import android.app.WallpaperManager
import android.os.Handler
import android.os.Looper
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext

/**
 * What sits behind Home: your own picture, and only on Home. That's your phone's wallpaper (the
 * space around the bubbles leaves a window for it), or the picture you picked if the mode's Look is
 * Photo. A light shade keeps text readable: a little at the top for the clock and status bar, a
 * little at the bottom for your apps, and more of it when the picture is light. The mode's Shade
 * slider still darkens the whole picture.
 */
@Composable
fun HomeBackdrop(look: ModeLook, photo: ImageBitmap?, modifier: Modifier = Modifier) {
    val picture = photo.takeIf { look.showsPicture }
    val light = rememberWallpaperIsLight(usingPhoto = picture != null)
    val dim = animateFloatAsState(look.dim.coerceIn(0f, 0.85f), tween(600), label = "dim")
    val edge = animateFloatAsState(if (light) 0.55f else 0.35f, tween(600), label = "edge")
    // An album's next photo fades in over the last one.
    var last by remember { mutableStateOf<ImageBitmap?>(null) }
    var now by remember { mutableStateOf(picture) }
    val fade = remember { Animatable(1f) }
    LaunchedEffect(picture) {
        if (picture === now) return@LaunchedEffect
        last = now
        fade.snapTo(0f)
        now = picture
        if (picture != null) fade.animateTo(1f, tween(1200)) else fade.snapTo(1f)
        last = null
    }
    val gray = remember(look.grayscale) { if (look.grayscale) ColorFilter.colorMatrix(ColorMatrix().apply { setToSaturation(0f) }) else null }
    // All of it in one go, and only drawn again, never laid out again, while it changes.
    Spacer(
        modifier.fillMaxSize().drawBehind {
            last?.let { drawFilling(it, filter = gray) }
            now?.let { drawFilling(it, alpha = fade.value, filter = gray) }
            if (dim.value > 0f) drawRect(Color.Black.copy(alpha = dim.value * 0.55f))
            drawRect(
                Brush.verticalGradient(
                    0f to Color.Black.copy(alpha = edge.value),
                    0.3f to Color.Transparent,
                    0.62f to Color.Transparent,
                    1f to Color.Black.copy(alpha = edge.value + 0.1f),
                ),
            )
        },
    )
}

/**
 * True when the wallpaper is light enough that white text needs more help. Asks Android for the
 * wallpaper's colors (no permission needed) and follows changes. A picked photo counts as medium.
 */
@Composable
fun rememberWallpaperIsLight(usingPhoto: Boolean = false): Boolean {
    val context = LocalContext.current
    var light by remember { mutableStateOf(false) }
    DisposableEffect(context) {
        val wm = runCatching { WallpaperManager.getInstance(context) }.getOrNull()
        fun read(colors: WallpaperColors?) {
            light = colors?.let { isLight(it) } ?: false
        }
        read(runCatching { wm?.getWallpaperColors(WallpaperManager.FLAG_SYSTEM) }.getOrNull())
        val listener = WallpaperManager.OnColorsChangedListener { colors, which ->
            if (which and WallpaperManager.FLAG_SYSTEM != 0) read(colors)
        }
        runCatching { wm?.addOnColorsChangedListener(listener, Handler(Looper.getMainLooper())) }
        onDispose { runCatching { wm?.removeOnColorsChangedListener(listener) } }
    }
    return if (usingPhoto) false else light
}

private fun isLight(colors: WallpaperColors): Boolean {
    if (colors.colorHints and WallpaperColors.HINT_SUPPORTS_DARK_TEXT != 0) return true
    val c = colors.primaryColor.toArgb()
    return Color(c).luminance() > 0.5f
}
