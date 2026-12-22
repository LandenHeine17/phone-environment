package dev.landen.env.plane

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import dev.landen.env.looks.Backdrop
import dev.landen.env.looks.FieldStyle
import dev.landen.env.looks.ModeLook

private val Amber = Color(0xFFFFA25C)
private val Base = Color(0xFF020304)

/**
 * M11: one huge backdrop under the whole map. A near-black gradient with a faint dot grid and a
 * soft glow, tinted by the mode, moving at 0.3× the camera so you feel the distance. Your mode's
 * Look still decides the backdrop: Wallpaper and Photo show through (the photo drifts with the
 * camera too), Tinted and Color become the dark field.
 *
 * Everything moves in the draw phase only: a drag never recomposes this.
 */
@Composable
fun Field(camera: PlaneCamera, look: ModeLook, accent: Color, style: FieldStyle, photo: ImageBitmap?, modifier: Modifier = Modifier) {
    val target = if (style.warm) lerp(accent, Amber, 0.55f) else accent
    val tint by animateColorAsState(target, tween(600), label = "fieldTint")
    val glow by animateFloatAsState(style.glow, tween(600), label = "fieldGlow")
    val grid by animateFloatAsState(if (style.dotGrid) 1f else 0f, tween(600), label = "fieldGrid")
    val drift by animateFloatAsState(if (style.parallax) 0.3f else 0f, tween(600), label = "fieldDrift")
    val dim by animateFloatAsState(look.dim.coerceIn(0f, 0.85f), tween(600), label = "fieldDim")
    val spacing = with(LocalDensity.current) { 28f * density }
    val dotRadius = with(LocalDensity.current) { 1.1f * density }
    val showPhoto = look.backdrop == Backdrop.Photo && photo != null
    val showWallpaper = look.backdrop == Backdrop.Wallpaper

    Box(modifier.fillMaxSize()) {
        if (showPhoto && photo != null) {
            Image(
                bitmap = photo,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                colorFilter = if (look.grayscale) ColorFilter.colorMatrix(ColorMatrix().apply { setToSaturation(0f) }) else null,
                modifier = Modifier.fillMaxSize().graphicsLayer {
                    // A little bigger than the screen, so drifting never shows an edge.
                    scaleX = 1.12f
                    scaleY = 1.12f
                    translationX = (-camera.x * size.width * drift * 0.18f).coerceIn(-size.width * 0.05f, size.width * 0.05f)
                    translationY = (-camera.y * size.height * drift * 0.18f).coerceIn(-size.height * 0.05f, size.height * 0.05f)
                },
            )
        }
        Canvas(Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            val ox = -camera.x * w * drift
            val oy = -camera.y * h * drift
            when {
                showPhoto || showWallpaper -> {
                    // Darken so white text stays readable on any picture.
                    drawRect(Brush.verticalGradient(
                        0f to Color.Black.copy(alpha = (dim + 0.15f).coerceAtMost(0.9f)),
                        0.4f to Color.Black.copy(alpha = dim * 0.6f),
                        1f to Color.Black.copy(alpha = (dim + 0.25f).coerceAtMost(0.92f)),
                    ))
                }
                else -> {
                    val strength = if (look.backdrop == Backdrop.Gradient) 0.28f else 0.16f
                    drawRect(Brush.verticalGradient(
                        0f to lerp(Base, tint, strength),
                        0.55f to lerp(Base, tint, strength * 0.35f),
                        1f to Base,
                    ))
                }
            }
            // The glow: a soft pool of the mode color that drifts with the camera.
            if (glow > 0.01f) {
                val center = Offset(w * 0.5f + ox * 0.6f, h * 0.18f + oy * 0.6f)
                drawCircle(
                    brush = Brush.radialGradient(
                        0f to tint.copy(alpha = 0.26f * glow),
                        1f to Color.Transparent,
                        center = center,
                        radius = w * 1.1f,
                    ),
                    radius = w * 1.1f,
                    center = center,
                )
            }
            // Faint dot grid, one dot every 28 dp, sliding at the field's speed.
            if (grid > 0.01f) {
                val dot = Color.White.copy(alpha = 0.07f * grid)
                val startX = ((ox % spacing) + spacing) % spacing
                val startY = ((oy % spacing) + spacing) % spacing
                var yy = startY
                while (yy < h) {
                    var xx = startX
                    while (xx < w) {
                        drawCircle(dot, radius = dotRadius, center = Offset(xx, yy))
                        xx += spacing
                    }
                    yy += spacing
                }
            }
        }
    }
}
