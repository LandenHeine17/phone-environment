package dev.landen.env.notifications.handlers

import dev.landen.env.notifications.model.Captured
import dev.landen.env.notifications.model.FeedDraft

/** Picks the handler for a package, and falls back to the default one if it throws. */
class Handlers(private val lockPartyPackage: () -> String? = { null }) {

    data class Outcome(val draft: FeedDraft, val error: String?)

    fun forPackage(pkg: String): NotificationHandler = when {
        pkg == lockPartyPackage() -> LockPartyHandler
        pkg in MessagesHandler.packages -> MessagesHandler
        pkg == GroupMeHandler.PACKAGE -> GroupMeHandler
        pkg == SnapchatHandler.PACKAGE -> SnapchatHandler
        pkg == InstagramHandler.PACKAGE -> InstagramHandler
        pkg == OutlookHandler.PACKAGE -> OutlookHandler
        pkg == GmailHandler.PACKAGE -> GmailHandler
        pkg == CanvasHandler.PACKAGE -> CanvasHandler
        else -> DefaultHandler
    }

    fun handle(c: Captured): Outcome {
        val handler = forPackage(c.packageName)
        val result = runCatching { handler.handle(c) }
        result.getOrNull()?.let { return Outcome(it, null) }
        val error = "${handler.name}: ${result.exceptionOrNull()?.javaClass?.simpleName}"
        val fallback = runCatching { DefaultHandler.handle(c) }.getOrElse {
            // Even the default failed: make a bare row so nothing is lost.
            FeedDraft(
                threadKey = "${c.packageName}|k:${c.key}",
                section = dev.landen.env.notifications.model.Section.Updates,
                sender = null,
                conversationId = null,
                title = c.label,
                preview = "",
                isConversation = false,
                isGroup = false,
                messages = emptyList(),
                handler = "bare",
            )
        }
        return Outcome(fallback, error)
    }
}
