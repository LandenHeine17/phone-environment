package dev.landen.env.notifications.model

/**
 * Ads and promotions: "20% off today", "Earn double points", reward-app nudges. They never become
 * to-dos or calendar ideas, and by default they don't reach the Feed at all (Feed settings can fold
 * them into Noise instead). Chats are never touched: a friend texting "big sale at Target" is a text.
 */
object Promo {
    /** Android's own label for a promotional notification (Notification.CATEGORY_PROMO). */
    const val CATEGORY = "promo"

    private val channel = Regex("(?i)(promo|marketing|advert|campaign|offers?|deals?|sales?\\b|coupon|newsletter|recommend)")

    /** One of these is enough. */
    private val strong = Regex(
        "(?i)(\\d+\\s?% off|\\$\\d+(\\.\\d\\d)? off|save \\$\\d+|promo code|coupon|flash sale|limited[- ]time|shop now|order now|buy now|" +
            "bogo|buy one,? get one|free shipping|deal of the day|today only|don'?t miss (out|this)|ends (tonight|today|soon|at midnight)|" +
            "exclusive (offer|deal)|unsubscribe|black friday|cyber monday|double points|bonus points|treat yourself|" +
            "\\b(half|\\d+ ?(¢|cents?)) off|\\$0 delivery|(breakfast|lunch|dinner|drinks?|delivery)('?s| is) on us|spin (now|to win)|claim your (free |gift|reward|prize)|(picks|recommended) for you)",
    )

    /** Two of these together, one of them about money or rewards. */
    private val weak = Regex(
        "(?i)\\b(sale|deals?|offers?|rewards?|points|discount|earn|save|free|new arrivals|members? only|limited|special|grab|hurry|" +
            "redeem|perks?|loyalty|exclusive|just for you)\\b",
    )

    fun isPromo(c: Captured, draft: FeedDraft): Boolean {
        if (draft.passThrough || draft.isConversation || c.messages.isNotEmpty()) return false
        if (draft.section != Section.Updates && draft.section != Section.Noise) return false
        if (c.category == CATEGORY) return true
        if (c.channelId?.let { channel.containsMatchIn(it) } == true) return true
        val text = listOfNotNull(draft.title, draft.preview, c.title, c.text, c.bigText, c.subText).joinToString("\n")
        return looksLikeAd(text) || Stores.isAd(c.label, c.packageName, text)
    }

    /**
     * An email that made it into the inbox. Lots of mail worth reading has "unsubscribe" at the bottom (clubs,
     * the university), so that alone doesn't count: the subject has to shout, or the mail has to sell something too.
     */
    fun isAdMail(subject: String, body: String): Boolean {
        if (looksLikeAd(subject)) return true
        if (!unsubscribe.containsMatchIn(body)) return false
        return selling.containsMatchIn("$subject\n$body")
    }

    private val unsubscribe = Regex("(?i)\\b(unsubscribe|opt[ -]out|(manage|update|email) (your )?(email )?preferences|no longer wish to receive)\\b")
    private val selling = Regex(
        "(?i)(\\d+\\s?% off|\\$\\d+(\\.\\d\\d)? off|\\bsave (up to )?(\\$\\d+|\\d+\\s?%)|promo code|coupon|flash sale|doorbusters?|\\b(shop|order|buy) now\\b|\\bbogo\\b|free shipping|limited[- ]time offer|" +
            "deals? of the (day|week)|double points|bonus points|\\bstart your free trial\\b|\\bmonths? (of [^.]{2,30} )?(free|for (\\$0|free))\\b|\\bclearance\\b|\\bnew arrivals\\b)",
    )

    fun looksLikeAd(text: String): Boolean {
        if (strong.containsMatchIn(text)) return true
        val words = weak.findAll(text).map { it.value.lowercase().removeSuffix("s") }.toSet()
        return words.size >= 2 && words.any { it in commerce }
    }

    private val commerce = setOf("sale", "deal", "offer", "reward", "point", "discount", "redeem", "perk", "loyalty", "earn")
}
