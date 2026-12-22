package dev.landen.env.home

import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow

/** True while Home's picture is light, so its bubbles get darker glass. Set by Home. */
val LocalWallpaperLight = compositionLocalOf { false }

/**
 * The glass every bubble on Home is made of: dark enough that white text reads on your wallpaper,
 * and darker still on a light wallpaper.
 */
@Composable
fun homeGlass(): Color = Color(0xFF05070C).copy(alpha = if (LocalWallpaperLight.current) 0.62f else 0.46f)

/** A soft shadow under text that sits right on the wallpaper (the clock, the date, the weather). */
val HomeTextShadow = Shadow(color = Color.Black.copy(alpha = 0.6f), offset = Offset(0f, 2f), blurRadius = 14f)
