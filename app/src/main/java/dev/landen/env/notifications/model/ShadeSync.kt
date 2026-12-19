package dev.landen.env.notifications.model

import android.service.notification.NotificationListenerService as L

/**
 * Keeping the Feed in step with Samsung's panel. When a notification leaves the panel because
 * someone dealt with it (you cleared it, tapped it, read it in the app, the app took it back),
 * its Feed card goes too. When it only moved (Android regrouped it, snoozed it, lockdown), the
 * card stays.
 */
object ShadeSync {

    enum class Removal {
        /** Someone dealt with it: the card leaves the Feed. */
        Handled,
        /** It'll be back later: the card stays, marked read. */
        Snoozed,
        /** Nothing about the card changes (we cleared it ourselves, or Android just regrouped it). */
        Ignore,
    }

    private val handled = setOf(
        L.REASON_CLICK,
        L.REASON_CANCEL,
        L.REASON_CANCEL_ALL,
        L.REASON_APP_CANCEL,
        L.REASON_APP_CANCEL_ALL,
        L.REASON_GROUP_SUMMARY_CANCELED,
        L.REASON_TIMEOUT,
        L.REASON_PACKAGE_BANNED,
        L.REASON_CHANNEL_BANNED,
        L.REASON_CHANNEL_REMOVED,
        L.REASON_CLEAR_DATA,
        L.REASON_USER_STOPPED,
    )

    fun classify(reason: Int): Removal = when (reason) {
        in handled -> Removal.Handled
        L.REASON_SNOOZED -> Removal.Snoozed
        else -> Removal.Ignore
    }

    /** What a card needs to know for the decisions below. */
    data class Card(
        val id: Long,
        val threadKey: String,
        val lastKey: String?,
        val isDismissed: Boolean,
        val originalCleared: Boolean,
        val isSample: Boolean,
    )

    /**
     * Should this card leave the Feed now that a notification behind it was handled?
     * Not if another notification for the same conversation is still showing, not if we cleared
     * the original on purpose (takeover keeps it only in the Feed), and never for samples.
     */
    fun clearCard(card: Card, stillShowingForThread: Boolean): Boolean =
        !card.isDismissed && !card.originalCleared && !card.isSample && !stillShowingForThread

    /**
     * After the listener reconnects (app update, restart, reboot), the cards whose notifications
     * went away while we weren't looking.
     */
    fun staleCards(cards: List<Card>, activeKeys: Set<String>, activeThreads: Set<String>): List<Long> =
        cards.filter { c ->
            !c.isDismissed && !c.originalCleared && !c.isSample &&
                c.lastKey != null && c.lastKey !in activeKeys && c.threadKey !in activeThreads
        }.map { it.id }
}
