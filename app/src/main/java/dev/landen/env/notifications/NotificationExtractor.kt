package dev.landen.env.notifications

import android.app.Notification
import android.app.Person
import android.content.pm.PackageManager
import android.service.notification.StatusBarNotification
import androidx.core.app.NotificationCompat
import dev.landen.env.notifications.model.Captured
import dev.landen.env.notifications.model.CapturedAction
import dev.landen.env.notifications.model.CapturedMessage
import java.util.concurrent.ConcurrentHashMap

/**
 * Copies a StatusBarNotification into a plain [Captured]. Every read is defensive: apps put all
 * sorts of things (or nothing) in their extras.
 */
class NotificationExtractor(private val pm: PackageManager) {

    private val labels = ConcurrentHashMap<String, String>()

    fun label(pkg: String): String = labels.getOrPut(pkg) {
        runCatching { pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString() }.getOrDefault(pkg)
    }

    fun extract(sbn: StatusBarNotification): Captured {
        val n = sbn.notification
        val extras = n.extras
        fun cs(key: String): String? = runCatching { extras?.getCharSequence(key)?.toString() }.getOrNull()?.takeIf { it.isNotBlank() }

        val style = runCatching { NotificationCompat.MessagingStyle.extractMessagingStyleFromNotification(n) }.getOrNull()
        val selfName = style?.user?.name?.toString()
        val messages = style?.messages.orEmpty().mapNotNull { m ->
            val text = m.text?.toString() ?: return@mapNotNull null
            val person = m.person
            val isSelf = person == null || (selfName != null && person.name?.toString() == selfName && person.key == style?.user?.key)
            CapturedMessage(
                sender = if (person == null) null else person.name?.toString(),
                text = text,
                time = m.timestamp,
                isSelf = isSelf,
            )
        }

        val people = runCatching {
            extras?.getParcelableArrayList(Notification.EXTRA_PEOPLE_LIST, Person::class.java)
                ?.mapNotNull { it.name?.toString() }
        }.getOrNull().orEmpty()

        val lines = runCatching { extras?.getCharSequenceArray(Notification.EXTRA_TEXT_LINES)?.map { it.toString() } }
            .getOrNull().orEmpty()

        val actions = n.actions.orEmpty().mapIndexed { i, a ->
            CapturedAction(
                index = i,
                title = a.title?.toString().orEmpty().ifBlank { "Action" },
                hasRemoteInput = a.remoteInputs?.any { it.allowFreeFormInput } == true,
                semantic = a.semanticAction,
            )
        }

        return Captured(
            packageName = sbn.packageName,
            appLabel = label(sbn.packageName),
            key = sbn.key,
            postTime = sbn.postTime,
            groupKey = sbn.groupKey,
            flags = n.flags,
            category = n.category,
            channelId = n.channelId,
            title = cs(Notification.EXTRA_TITLE_BIG) ?: cs(Notification.EXTRA_TITLE),
            text = cs(Notification.EXTRA_TEXT),
            bigText = cs(Notification.EXTRA_BIG_TEXT),
            subText = cs(Notification.EXTRA_SUB_TEXT),
            textLines = lines,
            conversationTitle = style?.conversationTitle?.toString() ?: cs(Notification.EXTRA_CONVERSATION_TITLE),
            isGroupConversation = style?.isGroupConversation ?: (extras?.getBoolean(Notification.EXTRA_IS_GROUP_CONVERSATION) == true),
            selfName = selfName,
            people = people,
            shortcutId = n.shortcutId ?: n.locusId?.id,
            messages = messages,
            actions = actions,
            isGroupSummary = n.flags and Notification.FLAG_GROUP_SUMMARY != 0,
            isOngoing = sbn.isOngoing,
            hasFullScreenIntent = n.fullScreenIntent != null,
            hasContentIntent = n.contentIntent != null,
            hasProgress = runCatching {
                (extras?.getInt(Notification.EXTRA_PROGRESS_MAX, 0) ?: 0) > 0 && extras?.getBoolean(Notification.EXTRA_PROGRESS_INDETERMINATE) != true
            }.getOrDefault(false),
            isMedia = runCatching { extras?.containsKey(Notification.EXTRA_MEDIA_SESSION) == true }.getOrDefault(false),
        )
    }
}
