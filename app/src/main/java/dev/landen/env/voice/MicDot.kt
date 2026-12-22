package dev.landen.env.voice

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.unit.dp
import dev.landen.env.core.ui.EnvIcons

/** The mic on the voice screens. Swells with your voice while it's listening. */
@Composable
internal fun MicDot(active: Boolean, level: Float) {
    val grow by animateFloatAsState(if (active) 1f + level * 0.35f else 1f, tween(120), label = "mic")
    Box(contentAlignment = Alignment.Center) {
        Box(
            Modifier
                .size(72.dp)
                .scale(grow)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.primary.copy(alpha = if (active) 0.25f else 0.12f)),
        )
        Box(
            Modifier.size(56.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primary),
            contentAlignment = Alignment.Center,
        ) {
            Icon(EnvIcons.Mic, contentDescription = null, tint = MaterialTheme.colorScheme.onPrimary, modifier = Modifier.size(28.dp))
        }
    }
}
