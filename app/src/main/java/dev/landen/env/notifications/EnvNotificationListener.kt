package dev.landen.env.notifications

import android.app.NotificationManager
import android.content.ComponentName
import android.content.Context
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.util.Log
import dev.landen.env.EnvApp
import dev.landen.env.alarms.ring.AlarmNotes
import dev.landen.env.notifications.model.TakeoverPolicy
import kotlinx.coroutines.launch

/**
 * Sees every notification. Bound by the system (not a foreground service).
 * Work happens on the container's single-file "ingest" dispatcher; this class only hands off.
 */
class EnvNotificationListener : NotificationListenerService(), PanelHider.Bar {

    private val container get() = (application as EnvApp).container

    override fun onListenerConnected() {
        super.onListenerConnected()
        val c = container
        // The optional edge handle lives as long as the listener keeps the app running.
        runCatching { c.edgeHandle.sync() }
        // Voice launch: the twist watcher lives as long as the listener keeps the app running too.
        runCatching { c.twist.sync() }
        c.health.lastConnected = System.currentTimeMillis()
        c.health.everGranted = true
        c.listener = this
        c.live.clear()
        val active = runCatching { activeNotifications?.toList().orEmpty() }.getOrDefault(emptyList())
        Log.i(TAG, "connected, ${active.size} active")
        c.ingestScope.launch {
            for (sbn in active) handle(sbn, source = "active")
            runCatching { c.panelHider.onConnected() }
            // Anything handled while we weren't listening (update, restart, reboot) leaves the Feed too.
            if (c.settings.current.shadeSync && !c.safeMode.isOn) {
                val keys = active.map { it.key }.toSet()
                val cleared = c.feedRepository.clearStale(keys, c.live.threads())
                if (cleared > 0) Log.i(TAG, "cleared $cleared cards handled while away")
            }
        }
    }

    override fun onListenerDisconnected() {
        super.onListenerDisconnected()
        val c = container
        c.health.lastDisconnected = System.currentTimeMillis()
        if (c.listener === this) c.listener = null
        c.live.clear()
        // Safety: takeover never runs blind.
        c.settings.turnOffTakeoverNow("the notification listener disconnected")
        Log.i(TAG, "disconnected, asking to rebind")
        runCatching { requestRebind(componentName(this)) }
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        sbn ?: return
        container.health.lastPost = System.currentTimeMillis()
        container.ingestScope.launch { handle(sbn, source = "listener") }
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification?, rankingMap: RankingMap?, reason: Int) {
        sbn ?: return
        val c = container
        // We cleared it ourselves (takeover / dismiss / open from the Feed): keep it live, so open and
        // reply can still try. The Feed already did whatever it meant to do with the card.
        if (reason == REASON_LISTENER_CANCEL) return
        // We hid it from Samsung's bar ourselves: it's still running, and still in the Running row.
        if (reason == REASON_SNOOZED && c.panelHider.isHidden(sbn.key)) return
        c.panelHider.onGone(sbn.key)
        val threadKey = c.live.get(sbn.key)?.threadKey
        c.live.remove(sbn.key)
        if (c.safeMode.isOn) return
        // Cleared, tapped or read somewhere else: the card leaves the Feed too (sync on), or is
        // marked read (sync off). Queued behind any re-post, so "still showing" is checked after it's saved.
        c.ingestScope.launch {
            c.feedRepository.onRemoved(
                key = sbn.key,
                threadKey = threadKey,
                reason = reason,
                syncOn = c.settings.current.shadeSync,
                stillShowing = { t -> c.live.hasThread(t) },
            )
        }
    }

    private suspend fun handle(sbn: StatusBarNotification, source: String) {
        val c = container
        // Safe mode: stop processing so a crash here can't loop. Originals stay in the shade.
        if (c.safeMode.isOn) return
        // Our own alarm: it has a screen of its own, and nothing here may hide, clear or file it.
        if (sbn.packageName == packageName && sbn.notification.channelId?.startsWith(AlarmNotes.PREFIX) == true) return
        try {
            val captured = c.extractor.extract(sbn)
            val result = c.feedRepository.ingest(captured, source, pinCode = source == "listener")
            if (result.captured == null) return // denylisted: nothing stored, not even in memory
            c.live.put(sbn, result.threadKey, result.prepared)
            result.running?.let { note ->
                c.panelHider.onPosted(note)
                return
            }

            // Take over the shade: only after the Room write succeeded, only for allowlisted apps.
            if (result.stored && result.threadKey != null && !result.passThrough) {
                val s = c.settings.current
                val ctx = TakeoverPolicy.Context(s.takeoverEnabled, s.takeoverApps, c.lockPartyPackage(), packageName, allApps = s.takeoverAllApps)
                if (TakeoverPolicy.canDismiss(result.captured, result.hadCode, ctx)) {
                    runCatching { cancelNotification(sbn.key) }
                    result.feedItemId?.let { c.database().feed().markOriginalCleared(it) }
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "capture failed for ${sbn.packageName}: ${e.javaClass.simpleName}")
            if (e !is dev.landen.env.data.DbUnavailable) runCatching { c.problems.add("capture (${sbn.packageName})", e) }
        }
    }

    // --- What PanelHider asks of Android ---

    override fun snooze(key: String, millis: Long) = snoozeNotification(key, millis)
    override fun showing(): List<StatusBarNotification> = activeNotifications?.toList().orEmpty()
    override fun snoozed(): List<StatusBarNotification> = snoozedNotifications?.toList().orEmpty()
    override fun isLoud(key: String): Boolean {
        val r = Ranking()
        return currentRanking?.getRanking(key, r) == true && r.importance >= NotificationManager.IMPORTANCE_DEFAULT
    }

    companion object {
        private const val TAG = "EnvListener"
        fun componentName(context: Context) = ComponentName(context, EnvNotificationListener::class.java)
    }
}
