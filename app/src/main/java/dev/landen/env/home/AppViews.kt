package dev.landen.env.home

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

val LocalIconCache = compositionLocalOf<IconCache?> { null }

/** The app's real icon. Draws an empty space of the same size until it's loaded. */
@Composable
fun AppIcon(key: String, size: Dp, modifier: Modifier = Modifier) {
    val cache = LocalIconCache.current
    val bitmap: ImageBitmap? by produceState(initialValue = cache?.peek(key), key, cache) {
        if (value == null && cache != null) value = cache.load(key)
    }
    val image = bitmap
    if (image != null) {
        Image(bitmap = image, contentDescription = null, modifier = modifier.size(size))
    } else {
        Box(modifier.size(size))
    }
}

/**
 * One app: icon + name. Tap opens it; long-press shows Pin/Unpin and App info.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun AppRow(
    app: AppEntry,
    isPinned: Boolean,
    onOpen: () -> Unit,
    onTogglePin: () -> Unit,
    onAppInfo: () -> Unit,
    modifier: Modifier = Modifier,
    iconSize: Dp = 40.dp,
    textSize: TextUnit = 18.sp,
) {
    var menuOpen by remember { mutableStateOf(false) }
    Box(modifier) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .combinedClickable(onClick = onOpen, onLongClick = { menuOpen = true })
                .heightIn(min = 52.dp)
                .padding(vertical = 6.dp, horizontal = 4.dp),
        ) {
            AppIcon(app.key, iconSize)
            Spacer(Modifier.width(16.dp))
            Text(
                text = app.label,
                color = Color.White,
                fontSize = textSize,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            if (app.isWorkProfile || app.isPrivate) {
                Text(if (app.isPrivate) "Private" else "Work", color = Color.White.copy(alpha = 0.6f), style = MaterialTheme.typography.labelMedium)
            }
        }
        DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
            DropdownMenuItem(
                text = { Text(if (isPinned) "Unpin from Home" else "Pin to Home") },
                onClick = { menuOpen = false; onTogglePin() },
            )
            DropdownMenuItem(
                text = { Text("App info") },
                onClick = { menuOpen = false; onAppInfo() },
            )
        }
    }
}
