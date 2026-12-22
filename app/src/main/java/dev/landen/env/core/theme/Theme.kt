package dev.landen.env.core.theme

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp

/**
 * Material You colors from your wallpaper, always dark so text reads on top of it. When a mode is
 * on, its color becomes the accent (buttons, highlights, the glow at the top of each panel), and
 * it fades over when the mode changes.
 */
@Composable
fun EnvTheme(accent: Color? = null, content: @Composable () -> Unit) {
    val base = dynamicDarkColorScheme(LocalContext.current).spaceBlack()
    val target = accent ?: base.primary
    val primary by animateColorAsState(target, animationSpec = tween(600), label = "accent")
    MaterialTheme(
        colorScheme = if (accent == null) base else base.withAccent(primary),
        shapes = EnvShapes,
        typography = EnvTypography,
        content = content,
    )
}

/**
 * M11: a true-black base (cheaper on the S24's OLED) with panels a few steps lighter. Keeps the
 * wallpaper's hue in the panels, just much darker.
 */
fun ColorScheme.spaceBlack(): ColorScheme = copy(
    background = Color(0xFF020304),
    surface = lerp(surface, Color.Black, 0.82f),
    surfaceDim = lerp(surfaceDim, Color.Black, 0.85f),
    surfaceContainerLowest = Color(0xFF030405),
    surfaceContainerLow = lerp(surfaceContainerLow, Color.Black, 0.62f),
    surfaceContainer = lerp(surfaceContainer, Color.Black, 0.55f),
    surfaceContainerHigh = lerp(surfaceContainerHigh, Color.Black, 0.48f),
    surfaceContainerHighest = lerp(surfaceContainerHighest, Color.Black, 0.40f),
)

/** Tints the scheme with [accent] while keeping the wallpaper-based surfaces. */
fun ColorScheme.withAccent(accent: Color): ColorScheme {
    val onAccent = if (accent.luminance() > 0.45f) Color(0xFF15121C) else Color.White
    return copy(
        primary = accent,
        onPrimary = onAccent,
        primaryContainer = lerp(surfaceContainerHighest, accent, 0.38f),
        onPrimaryContainer = Color.White,
        secondaryContainer = lerp(surfaceContainerHigh, accent, 0.22f),
        onSecondaryContainer = Color.White,
        surfaceTint = accent,
    )
}

val EnvShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(32.dp),
)
