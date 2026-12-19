package dev.landen.env.handle

import android.app.PendingIntent
import android.app.StatusBarManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.drawable.Icon
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import androidx.core.content.edit
import dev.landen.env.R

/**
 * A "Feed" tile for Samsung's quick panel. If you pull the panel down out of habit, one tap takes
 * you to the Feed instead. Opens the same Feed as the handle, on top of whatever you were doing.
 */
class FeedTileService : TileService() {

    override fun onStartListening() {
        super.onStartListening()
        qsTile?.let { t ->
            t.state = Tile.STATE_INACTIVE
            t.label = getString(R.string.feed_tile_label)
            t.updateTile()
        }
    }

    override fun onTileAdded() {
        super.onTileAdded()
        FeedTile.setAdded(this, true)
    }

    override fun onTileRemoved() {
        super.onTileRemoved()
        FeedTile.setAdded(this, false)
    }

    override fun onClick() {
        super.onClick()
        FeedTile.setAdded(this, true)
        if (isLocked) unlockAndRun { openFeed() } else openFeed()
    }

    private fun openFeed() {
        val pi = PendingIntent.getActivity(
            this,
            0,
            Intent(this, FeedOverlayActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        runCatching { startActivityAndCollapse(pi) }
    }
}

object FeedTile {
    private fun prefs(context: Context) = context.getSharedPreferences("feed_tile", Context.MODE_PRIVATE)

    fun isAdded(context: Context): Boolean = prefs(context).getBoolean("added", false)

    fun setAdded(context: Context, added: Boolean) = prefs(context).edit { putBoolean("added", added) }

    /**
     * Asks Android to show its "Add tile?" box. [onResult] gets a short line to show, or null when
     * the box was shown and answered normally.
     */
    fun requestAdd(context: Context, onResult: (String?) -> Unit) {
        val sbm = context.getSystemService(StatusBarManager::class.java)
        if (sbm == null) {
            onResult("Couldn't ask. Add it by hand: pull down the panel, tap the pencil, drag Feed in.")
            return
        }
        runCatching {
            sbm.requestAddTileService(
                ComponentName(context, FeedTileService::class.java),
                context.getString(R.string.feed_tile_label),
                Icon.createWithResource(context, R.drawable.ic_feed_tile),
                context.mainExecutor,
            ) { result ->
                when (result) {
                    StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ADDED,
                    StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ALREADY_ADDED -> {
                        setAdded(context, true)
                        onResult(null)
                    }
                    StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_NOT_ADDED -> onResult(null)
                    else -> onResult("Samsung didn't show the box. Add it by hand: pull down the panel, tap the pencil, drag Feed in.")
                }
            }
        }.onFailure { onResult("Couldn't ask. Add it by hand: pull down the panel, tap the pencil, drag Feed in.") }
    }
}
