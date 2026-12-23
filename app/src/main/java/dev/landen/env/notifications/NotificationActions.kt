package dev.landen.env.notifications

import android.app.PendingIntent
import android.app.RemoteInput
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.util.Log
import dev.landen.env.core.PendingIntents
import dev.landen.env.data.FeedItemEntity
import dev.landen.env.notifications.model.TakeoverPolicy

/**
 * Acting on a Feed row through the app's own notification: open, quick reply, action buttons.
 * Only ever uses the *current* notification for that exact key and row (see [LiveNotifications]).
 */
class NotificationActions(
    private val context: Context,
    private val live: LiveNotifications,
    private val launchPackage: (String) -> Boolean,
) {

    data class ActionChip(val index: Int, val title: String)

    data class Available(
        val canReply: Boolean,
        val replyLabel: String?,
        val chips: List<ActionChip>,
        val hasOpen: Boolean,
    )

    private val none = Available(false, null, emptyList(), false)

    fun available(item: FeedItemEntity): Available {
        val entry = live.forRow(item.lastKey, item.threadKey) ?: return none
        return available(entry)
    }

    /** The same for something in the Running row, which has a notification but no card. */
    fun availableFor(key: String): Available = live.get(key)?.let(::available) ?: none

    fun openRunning(key: String, packageName: String): Boolean {
        val pi = live.get(key)?.sbn?.notification?.contentIntent
        return (pi != null && send(pi, null)) || launchPackage(packageName)
    }

    fun runRunning(key: String, index: Int): Boolean {
        val action = live.get(key)?.sbn?.notification?.actions?.getOrNull(index) ?: return false
        return send(action.actionIntent, null)
    }

    private fun available(entry: LiveNotifications.Entry): Available {
        val actions = entry.sbn.notification.actions.orEmpty()
        val reply = actions.firstOrNull { a -> a.remoteInputs?.any { it.allowFreeFormInput } == true }
        val chips = actions.mapIndexedNotNull { i, a ->
            if (a.remoteInputs?.isNotEmpty() == true) null
            else a.title?.toString()?.takeIf { it.isNotBlank() }?.let { ActionChip(i, it) }
        }
        return Available(
            canReply = reply != null,
            replyLabel = reply?.remoteInputs?.firstOrNull { it.allowFreeFormInput }?.label?.toString(),
            chips = chips,
            hasOpen = entry.sbn.notification.contentIntent != null,
        )
    }

    /** Opens the notification's own target (ideally the exact chat), else just the app. */
    fun open(item: FeedItemEntity): Boolean {
        val pi = live.forRow(item.lastKey, item.threadKey)?.sbn?.notification?.contentIntent
        if (pi != null && send(pi, null)) return true
        return launchPackage(item.packageName)
    }

    sealed interface ReplyResult {
        data object Handed : ReplyResult
        data class Failed(val why: String) : ReplyResult
    }

    /** Never auto-sends; called only from the Send button. */
    fun reply(item: FeedItemEntity, text: String): ReplyResult {
        val entry = live.forRow(item.lastKey, item.threadKey)
            ?: return ReplyResult.Failed("This notification is gone, open the app to reply")
        val action = entry.sbn.notification.actions.orEmpty()
            .firstOrNull { a -> a.remoteInputs?.any { it.allowFreeFormInput } == true }
            ?: return ReplyResult.Failed("This app doesn't offer a reply here")
        val inputs = action.remoteInputs ?: return ReplyResult.Failed("No reply box")
        val results = Bundle().apply {
            inputs.filter { it.allowFreeFormInput }.forEach { putCharSequence(it.resultKey, text) }
        }
        val fill = Intent().addFlags(Intent.FLAG_RECEIVER_FOREGROUND)
        RemoteInput.addResultsToIntent(inputs, fill, results)
        RemoteInput.setResultsSource(fill, RemoteInput.SOURCE_FREE_FORM_INPUT)
        return try {
            action.actionIntent.send(context, 0, fill)
            ReplyResult.Handed
        } catch (e: PendingIntent.CanceledException) {
            ReplyResult.Failed("Failed, open the app")
        } catch (e: Exception) {
            Log.w(TAG, "reply failed for ${item.packageName}: ${e.javaClass.simpleName}")
            ReplyResult.Failed("Failed, open the app")
        }
    }

    fun runAction(item: FeedItemEntity, index: Int): Boolean {
        val entry = live.forRow(item.lastKey, item.threadKey) ?: return false
        val action = entry.sbn.notification.actions?.getOrNull(index) ?: return false
        return send(action.actionIntent, null)
    }

    /**
     * Clears the app's original notification (the "also clear the original" option).
     * Same never-list as takeover: calls, alarms, Lock Party, system apps, codes.
     */
    fun clearOriginal(
        item: FeedItemEntity,
        listener: EnvNotificationListener?,
        lockParty: String?,
        /** Opening from the Feed: only clear what Samsung's panel would clear on a tap. */
        onlyIfTapClears: Boolean = false,
    ): Boolean {
        val entry = live.forRow(item.lastKey, item.threadKey) ?: return false
        val n = entry.sbn.notification
        if (onlyIfTapClears && (n.flags and android.app.Notification.FLAG_AUTO_CANCEL) == 0) return false
        if (item.passThrough) return false
        if (TakeoverPolicy.blockedReason(item.packageName, lockParty, context.packageName) != null) return false
        if (n.category in setOf("call", "alarm", "reminder", "event", "navigation", "transport")) return false
        if (n.fullScreenIntent != null || entry.sbn.isOngoing) return false
        val l = listener ?: return false
        return runCatching { l.cancelNotification(entry.sbn.key); true }.getOrDefault(false)
    }

    private fun send(pi: PendingIntent, fill: Intent?): Boolean =
        PendingIntents.sendFromForeground(context, pi, fill)

    private companion object {
        const val TAG = "EnvActions"
    }
}
