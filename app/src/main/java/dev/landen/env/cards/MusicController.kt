package dev.landen.env.cards

import android.content.ComponentName
import android.content.Context
import android.graphics.Bitmap
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.core.graphics.scale
import dev.landen.env.core.PendingIntents
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * What's playing, from the system's media sessions. Works because the app has notification
 * access (getActiveSessions needs the listener's component). Only runs while Home or the Feed is on screen.
 */
class MusicController(
    private val context: Context,
    private val listenerComponent: ComponentName,
) {
    data class NowPlaying(
        val title: String,
        val artist: String?,
        val art: ImageBitmap?,
        val isPlaying: Boolean,
        val packageName: String,
    )

    private val _state = MutableStateFlow<NowPlaying?>(null)
    val state: StateFlow<NowPlaying?> = _state.asStateFlow()

    private val msm = context.getSystemService(MediaSessionManager::class.java)
    private val handler = Handler(Looper.getMainLooper())
    private var controller: MediaController? = null
    private val watching = HashSet<String>()
    /** When playback last stopped being "playing"; paused strips hide after 15 minutes. */
    private var pausedSince = 0L

    private val sessionsListener = MediaSessionManager.OnActiveSessionsChangedListener { list -> pick(list.orEmpty()) }

    private val callback = object : MediaController.Callback() {
        override fun onPlaybackStateChanged(state: PlaybackState?) = publish()
        override fun onMetadataChanged(metadata: MediaMetadata?) = publish()
        override fun onSessionDestroyed() {
            controller?.unregisterCallback(this)
            controller = null
            refreshSessions()
        }
    }

    /** [who]: the screen that shows it, so one closing doesn't stop it for the other. */
    fun start(who: String = "home") {
        if (!watching.add(who) || watching.size > 1) return
        runCatching { msm?.addOnActiveSessionsChangedListener(sessionsListener, listenerComponent, handler) }
            .onFailure { Log.i(TAG, "no media access yet (${it.javaClass.simpleName})") }
        refreshSessions()
    }

    fun stop(who: String = "home") {
        if (!watching.remove(who) || watching.isNotEmpty()) return
        runCatching { msm?.removeOnActiveSessionsChangedListener(sessionsListener) }
        controller?.unregisterCallback(callback)
        controller = null
        others.forEach { it.unregisterCallback(starting) }
        others = emptyList()
    }

    private fun refreshSessions() {
        val list = runCatching { msm?.getActiveSessions(listenerComponent) }.getOrNull().orEmpty()
        pick(list)
    }

    private fun pick(list: List<MediaController>) {
        val playing = list.firstOrNull { it.playbackState?.state == PlaybackState.STATE_PLAYING }
        val chosen = playing ?: list.firstOrNull { it.playbackState?.state == PlaybackState.STATE_PAUSED }
        if (chosen?.sessionToken != controller?.sessionToken) {
            controller?.unregisterCallback(callback)
            controller = chosen
            chosen?.registerCallback(callback, handler)
        }
        others.forEach { it.unregisterCallback(starting) }
        others = list.filter { it.sessionToken != chosen?.sessionToken }
        others.forEach { it.registerCallback(starting, handler) }
        publish()
    }

    private fun publish() {
        val c = controller
        val state = c?.playbackState?.state
        val meta = c?.metadata
        val now = System.currentTimeMillis()
        val isPlaying = state == PlaybackState.STATE_PLAYING || state == PlaybackState.STATE_BUFFERING
        if (isPlaying) pausedSince = 0L else if (pausedSince == 0L) pausedSince = now
        val visible = c != null && meta != null && (isPlaying || (state == PlaybackState.STATE_PAUSED && now - pausedSince < 15 * 60_000L))
        if (!visible) {
            _state.value = null
            return
        }
        val title = meta!!.getString(MediaMetadata.METADATA_KEY_TITLE)
            ?: meta.getString(MediaMetadata.METADATA_KEY_DISPLAY_TITLE) ?: "Playing"
        val artist = meta.getString(MediaMetadata.METADATA_KEY_ARTIST)
            ?: meta.getString(MediaMetadata.METADATA_KEY_ALBUM_ARTIST)
        val bitmap: Bitmap? = meta.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART)
            ?: meta.getBitmap(MediaMetadata.METADATA_KEY_ART)
            ?: meta.getBitmap(MediaMetadata.METADATA_KEY_DISPLAY_ICON)
        val prev = _state.value
        val art = if (prev != null && prev.title == title && prev.art != null) prev.art
        else bitmap?.let { b -> runCatching { b.scale(128, 128).asImageBitmap() }.getOrNull() }
        _state.value = NowPlaying(title, artist, art, isPlaying, c.packageName)
    }

    /** Players that are open but not the one showing. A player opens first and starts playing after, and Android only announces the opening. */
    private var others: List<MediaController> = emptyList()
    private val starting = object : MediaController.Callback() {
        override fun onPlaybackStateChanged(state: PlaybackState?) {
            if (state?.state == PlaybackState.STATE_PLAYING) refreshSessions()
        }
    }

    fun playPause() {
        val c = controller ?: return
        if (c.playbackState?.state == PlaybackState.STATE_PLAYING) c.transportControls.pause() else c.transportControls.play()
    }

    fun next() { controller?.transportControls?.skipToNext() }
    fun previous() { controller?.transportControls?.skipToPrevious() }

    /** Opens the player app (its own "now playing" screen if it offers one). */
    fun open(fallback: (String) -> Unit) {
        val c = controller ?: return
        val pi = c.sessionActivity
        if (pi == null || !PendingIntents.sendFromForeground(context, pi)) fallback(c.packageName)
    }

    private companion object {
        const val TAG = "EnvMusic"
    }
}
