package dev.landen.env.core.theme

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.material3.Shapes
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp

/**
 * Material You colors from your wallpaper, always dark so text reads on top of it. When a mode is
 * on, its color becomes the accent (buttons, highlights, the glow at the top of each panel), and
 * it fades over when the mode changes.
 */
@Composable
fun EnvTheme(accent: Color? = null, content: @Composable () -> Unit) {
    val base = dynamicDarkColorScheme(LocalContext.current).spaceBlack().readable()
    val target = accent ?: base.primary
    val primary by animateColorAsState(target, animationSpec = tween(600), label = "accent")
    MaterialTheme(
        colorScheme = if (accent == null) base else base.withAccent(primary),
        shapes = EnvShapes,
        typography = EnvTypography,
    ) {
        // Every background here is dark, so text and icons that don't pick a color are light.
        // (Without this, Compose's default is black, which disappears on the dark rooms.)
        CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.onSurface, content = content)
    }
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

/**
 * Tints the scheme with [accent] while keeping the wallpaper-based surfaces. Every text color is
 * checked against what it sits on, so a very dark or very bright mode color never makes text clash:
 * a dark accent is lifted until it reads on the dark panels, and text on accent-filled things turns
 * white or near-black, whichever reads better.
 */
fun ColorScheme.withAccent(accent: Color): ColorScheme {
    val readable = Color(Contrast.ensure(accent.toArgb(), surface.toArgb(), 4.5f))
    val primaryContainer = lerp(surfaceContainerHighest, readable, 0.38f)
    val secondaryContainer = lerp(surfaceContainerHigh, readable, 0.22f)
    return copy(
        primary = readable,
        onPrimary = on(readable),
        primaryContainer = primaryContainer,
        onPrimaryContainer = on(primaryContainer),
        secondaryContainer = secondaryContainer,
        onSecondaryContainer = on(secondaryContainer),
        surfaceTint = readable,
    ).readable()
}

/** Makes sure each container's text color reads on it (the wallpaper-made colors can be close). */
fun ColorScheme.readable(): ColorScheme = copy(
    onPrimary = onIfClose(onPrimary, primary),
    onPrimaryContainer = onIfClose(onPrimaryContainer, primaryContainer),
    onSecondaryContainer = onIfClose(onSecondaryContainer, secondaryContainer),
    onTertiaryContainer = onIfClose(onTertiaryContainer, tertiaryContainer),
    onErrorContainer = onIfClose(onErrorContainer, errorContainer),
    onSurface = onIfClose(onSurface, surface),
    onSurfaceVariant = Color(Contrast.ensure(onSurfaceVariant.toArgb(), surfaceContainerHigh.toArgb(), 4.5f)),
)

private fun on(bg: Color): Color = Color(Contrast.onColor(bg.toArgb()))

private fun onIfClose(fg: Color, bg: Color): Color =
    if (Contrast.ratio(fg.toArgb(), bg.toArgb()) >= 4.5) fg else on(bg)

val EnvShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(32.dp),
)
