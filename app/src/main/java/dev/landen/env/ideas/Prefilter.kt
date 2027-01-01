package dev.landen.env.ideas

import dev.landen.env.notifications.model.Promo
import dev.landen.env.notifications.model.Section
import dev.landen.env.notifications.model.Stores

/**
 * Step 1, inside the listener: who's never read at all. Apps and chats you switched off never get
 * past here, and neither do ads, sign-in codes, the phone's own notifications, Lock Party and your own messages.
 */
object Prefilter {
    const val CANVAS = "com.instructure.candroid"

    enum class Verdict { Keep, Off, Skip }

    /**
     * @param skipApps apps switched off in Settings → Suggestions from messages.
     * @param skipChats chats switched off by holding a card ("Never from this chat").
     * @param lockParty Lock Party's own package: its notifications are never touched. Apps it blocks are read normally.
     */
    fun check(input: IdeaInput, skipApps: Set<String>, skipChats: Set<String>, lockParty: String?): Verdict {
        if (input.packageName in skipApps) return Verdict.Off
        if (input.threadKey != null && input.threadKey in skipChats) return Verdict.Off
        if (input.sourceKey in skipChats || input.placeKey in skipChats) return Verdict.Off
        if (input.isSelf || input.hadCode) return Verdict.Skip
        if (input.section == Section.Noise && !input.fromShare) return Verdict.Skip
        if (input.packageName == lockParty) return Verdict.Skip
        if (input.fromPhone && !input.fromShare) return Verdict.Skip
        // Canvas due dates go straight to To-do, and your Canvas sync app owns the calendar side.
        if (input.packageName == CANVAS) return Verdict.Skip
        val text = combined(input)
        if (text.length < 6) return Verdict.Skip
        // Ads and promotions are never plans ("Double points this Saturday!"). Chats are never ads.
        if (!input.isConversation && !input.fromShare && (Promo.looksLikeAd(text) || Stores.isAd(input.appLabel, input.packageName, text))) return Verdict.Skip
        return Verdict.Keep
    }

    fun combined(input: IdeaInput): String =
        if (input.isConversation) input.text else listOfNotNull(input.title, input.text).filter { it.isNotBlank() }.joinToString("\n")
}
