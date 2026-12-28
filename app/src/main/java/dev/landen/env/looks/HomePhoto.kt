package dev.landen.env.looks

import android.net.Uri
import android.os.Process
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.ImageBitmap
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.channels.ProducerScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.concurrent.Executors
import kotlin.random.Random

/** The picture behind Home: your photo, or the album's current one. Null for the other looks. */
@Composable
fun rememberHomePhoto(looks: ModeLooksStore): ImageBitmap? = rememberPicture(looks, ModeLooksStore.BACKGROUND)?.image

/** The picture kept under [id] in [looks], or null when its look isn't a picture (or it's still loading). */
@Composable
fun rememberPicture(looks: ModeLooksStore, id: Long): Picture? {
    val picture by remember(looks, id) { looks.shown.of(id) }.collectAsStateWithLifecycle()
    return picture
}

/**
 * The pictures on show, one for each place they're kept, shared by every screen that shows them. Each
 * screen used to work out and open its own, so moving to a room meant opening a photo from storage in
 * the middle of the move (and an album set to "each visit" showed a different one in every room).
 *
 * Only works while a screen that shows one is up: nothing happens with the screen off or in another app.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class ShownPictures(private val looks: ModeLooksStore) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val flows = HashMap<Long, StateFlow<Picture?>>()

    /** Which photo of an album set to "each visit" is up. Starts somewhere else each time the app does. */
    private val visit = MutableStateFlow(Random.nextInt(ModeLooksStore.MAX_ALBUM * 10))

    /** Looking for faces stays out of the way of whatever you're doing. */
    private val quiet = Executors.newSingleThreadExecutor { r ->
        Thread({ Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND); r.run() }, "faces").apply { isDaemon = true }
    }.asCoroutineDispatcher()

    fun of(id: Long): StateFlow<Picture?> = synchronized(flows) {
        flows.getOrPut(id) { pictures(id).stateIn(scope, SharingStarted.WhileSubscribed(STAYS_MS), null) }
    }

    /** Albums set to "each visit" move on. */
    fun next() = visit.update { it + 1 }

    private data class Source(val backdrop: Backdrop, val every: Int, val version: Int)

    private fun pictures(id: Long): Flow<Picture?> =
        combine(looks.looks, looks.photoVersion) { all, version -> (all[id] ?: ModeLook()).let { Source(it.backdrop, it.albumEvery, version) } }
            .distinctUntilChanged()
            .flatMapLatest { s ->
                channelFlow {
                    when (s.backdrop) {
                        Backdrop.Photo -> {
                            send(looks.photoFile(id).takeIf { it.exists() }?.let { load(Uri.fromFile(it)) })
                            looks.photos.rest()
                        }
                        Backdrop.Album, Backdrop.Immich -> album(looks.takingTurns(id, s.backdrop), s.every)
                        else -> send(null)
                    }
                }
            }
            .flowOn(Dispatchers.IO)

    private suspend fun ProducerScope<Picture?>.album(photos: List<Uri>, every: Int) {
        if (photos.isEmpty()) {
            send(null)
            return
        }
        fun photo(i: Long) = photos[Turns.at(i, photos.size)]
        launch(quiet) { findFaces(photos) }
        if (every <= 0) {
            visit.collectLatest { n ->
                load(photo(n.toLong()))?.let { send(it) }
                // The next one is ready before you come back.
                delay(NEXT_MS)
                load(photo(n + 1L))
            }
        } else {
            val period = every * 60_000L
            while (true) {
                val now = System.currentTimeMillis()
                load(photo(now / period))?.let { send(it) }
                delay(period - now % period)
            }
        }
    }

    /** The one time each photo in the album is looked at for faces. Picks up where it left off. */
    private suspend fun findFaces(photos: List<Uri>) {
        val left = photos.filterNot { looks.photos.knows(it) }
        if (left.isEmpty()) return
        delay(NEXT_MS)
        for (uri in left) {
            looks.photos.facesIn(uri)
            delay(150)
        }
        looks.photos.rest()
    }

    private fun load(uri: Uri): Picture? = looks.screenSize.let { (w, h) -> looks.loadPicture(uri, w, h) }

    private companion object {
        /** A picture stays put this long after the last screen showing it went away. */
        const val STAYS_MS = 10_000L
        const val NEXT_MS = 2_000L
    }
}
