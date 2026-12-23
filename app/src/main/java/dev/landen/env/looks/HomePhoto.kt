package dev.landen.env.looks

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/**
 * The picture behind Home: your photo, or the album's current one. Null for the other
 * looks. [visits] goes up each time you float back to Home; an album set to "each visit" moves on then.
 */
@Composable
fun rememberHomePhoto(looks: ModeLooksStore, look: ModeLook, visits: Int): ImageBitmap? {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val resources = LocalContext.current.resources
    val maxPx = remember { resources.displayMetrics.let { maxOf(it.widthPixels, it.heightPixels) } }
    val version by looks.photoVersion.collectAsStateWithLifecycle()
    val visit by rememberUpdatedState(visits)
    val photo by produceState<ImageBitmap?>(null, version, look.backdrop, look.albumEvery) {
        when (look.backdrop) {
            Backdrop.Photo -> value = withContext(Dispatchers.IO) { looks.loadPhoto(ModeLooksStore.BACKGROUND, maxPx)?.asImageBitmap() }
            Backdrop.Album -> {
                val photos = withContext(Dispatchers.IO) { looks.albumPhotos(ModeLooksStore.BACKGROUND) }
                if (photos.isEmpty()) {
                    value = null
                    return@produceState
                }
                suspend fun show(i: Int) {
                    val next = withContext(Dispatchers.IO) { looks.loadUri(photos[i.mod(photos.size)], maxPx)?.asImageBitmap() }
                    if (next != null) value = next
                }
                // Only while you can see it: no photo work with the screen off or another app open.
                lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
                    if (look.albumEvery <= 0) {
                        val start = photos.indices.random()
                        snapshotFlow { visit }.collect { show(start + it) }
                    } else {
                        val period = look.albumEvery * 60_000L
                        while (true) {
                            val now = System.currentTimeMillis()
                            show((now / period).mod(photos.size))
                            delay(period - now % period)
                        }
                    }
                }
            }
            else -> value = null
        }
    }
    return photo
}
