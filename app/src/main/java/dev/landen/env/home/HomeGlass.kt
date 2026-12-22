package dev.landen.env.home

import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

/** The glass every bubble on Home is made of: dark enough that white text reads on your wallpaper. */
@Composable
fun homeGlass(): Color = Color(0xFF05070C).copy(alpha = 0.46f)
