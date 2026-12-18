package dev.landen.env.core.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext

/**
 * Material You colors pulled from your wallpaper, always dark so white text reads on top of it.
 * This is just a base: the look is your call.
 */
@Composable
fun EnvTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = dynamicDarkColorScheme(LocalContext.current),
        content = content,
    )
}
