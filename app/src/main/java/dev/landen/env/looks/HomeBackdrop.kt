package dev.landen.env.looks

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.ContentScale

/**
 * What sits behind Home for the current mode. The window already shows your wallpaper, so
 * "Wallpaper" only darkens it a little; the other looks paint over it. Changes fade over 600 ms.
 */
@Composable
fun HomeBackdrop(look: ModeLook, accent: Color, photo: ImageBitmap?, modifier: Modifier = Modifier) {
    val tint by animateColorAsState(accent, tween(600), label = "tint")
    val dim by animateFloatAsState(look.dim.coerceIn(0f, 0.85f), tween(600), label = "dim")
    Box(modifier.fillMaxSize()) {
        AnimatedContent(
            targetState = if (look.backdrop == Backdrop.Photo && photo == null) Backdrop.Tinted else look.backdrop,
            transitionSpec = { fadeIn(tween(600)) togetherWith fadeOut(tween(600)) },
            label = "backdrop",
        ) { backdrop ->
            when (backdrop) {
                Backdrop.Wallpaper -> Box(Modifier.fillMaxSize())
                Backdrop.Tinted -> Box(
                    Modifier.fillMaxSize().background(
                        Brush.verticalGradient(
                            0f to tint.copy(alpha = 0.55f),
                            0.45f to tint.copy(alpha = 0.22f),
                            1f to Color.Black.copy(alpha = 0.35f),
                        ),
                    ),
                )
                Backdrop.Gradient -> Box(
                    Modifier.fillMaxSize().background(
                        Brush.verticalGradient(
                            0f to lerp(tint, Color.Black, 0.25f),
                            0.55f to lerp(tint, Color.Black, 0.7f),
                            1f to Color(0xFF050608),
                        ),
                    ),
                )
                Backdrop.Photo -> if (photo != null) {
                    Image(
                        bitmap = photo,
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        colorFilter = if (look.grayscale) ColorFilter.colorMatrix(ColorMatrix().apply { setToSaturation(0f) }) else null,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
            }
        }
        // Darken so white text stays readable on any picture, stronger at the top and bottom.
        Box(
            Modifier.fillMaxSize().background(
                Brush.verticalGradient(
                    0f to Color.Black.copy(alpha = (dim + 0.15f).coerceAtMost(0.9f)),
                    0.35f to Color.Black.copy(alpha = dim * 0.6f),
                    1f to Color.Black.copy(alpha = (dim + 0.25f).coerceAtMost(0.92f)),
                ),
            ),
        )
    }
}
