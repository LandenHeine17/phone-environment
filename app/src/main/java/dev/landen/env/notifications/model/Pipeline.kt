package dev.landen.env.notifications.model

import dev.landen.env.notifications.handlers.Handlers

/**
 * The whole path from a captured notification to a Feed draft, as plain functions:
 * denylist -> code redaction (always first) -> skip summaries/ongoing -> handler -> sorting.
 */
class Pipeline(
    private val handlers: Handlers,
    private val denylist: () -> Set<String>,
    private val userRules: () -> List<SectionRule>,
    /** Rules taught by long-pressing a Feed card. */
    private val learned: () -> List<LearnedRule> = { emptyList() },
    /** Lock Party: never touched by learned rules. */
    private val protectedPackage: () -> String? = { null },
    /** Ads and promotions: true = keep them out of the Feed, false = fold them into Noise. */
    private val hidePromos: () -> Boolean = { false },
) {
    data class Prepared(
        /** Redacted copy. This, and only this, is what gets saved. */
        val captured: Captured,
        val code: String?,
        val codeRedactedBySystem: Boolean,
    )

    data class Normalized(
        val draft: FeedDraft?,
        val handlerError: String?,
        /** The learned rule that decided this one, if any (for the "caught N times" count). */
        val learnedRuleId: String? = null,
    )

    /** Null = denylisted: store nothing at all. */
    fun prepare(c: Captured): Prepared? {
        if (Denylist.isDenied(c.packageName, denylist())) return null
        val r = CodeDetector.redact(c)
        return Prepared(r.captured, r.code, r.redactedBySystem)
    }

    fun normalize(p: Prepared): Normalized {
        val c = p.captured
        // Group summaries and ongoing notifications stay in the Raw log only.
        // Ongoing calls are the exception: they're shown, never hidden.
        if (c.isGroupSummary) return Normalized(null, null)
        if (c.isOngoing && c.category != Categories.CALL) return Normalized(null, null)
        val outcome = handlers.handle(c)
        val section = Classifier.classify(c, outcome.draft, userRules())
        val draft = outcome.draft.copy(section = section)

        // Learned rules come last, so what you taught wins. Calls, alarms, sign-in codes,
        // pass-through rows and Lock Party are never touched.
        val code = p.code != null || p.codeRedactedBySystem
        if (isProtected(c, draft, code)) return Normalized(draft, outcome.error)
        val rule = LearnedRules.firstMatch(learned(), c.packageName, draft.sender, draft.title, learnText(c, draft))
            ?: return promo(c, draft, outcome.error)
        return when (rule.action) {
            LearnAction.Hide -> Normalized(null, outcome.error, rule.id)
            else -> Normalized(draft.copy(section = LearnedRules.sectionFor(rule.action) ?: draft.section), outcome.error, rule.id)
        }
    }

    /** No rule of yours matched: ads and promotions leave the Feed (or sink to Noise). */
    private fun promo(c: Captured, draft: FeedDraft, error: String?): Normalized = when {
        !Promo.isPromo(c, draft) -> Normalized(draft, error)
        hidePromos() -> Normalized(null, error, PROMO_RULE)
        else -> Normalized(draft.copy(section = Section.Noise), error)
    }

    private fun isProtected(c: Captured, draft: FeedDraft, hadCode: Boolean): Boolean =
        draft.passThrough || hadCode || c.packageName == protectedPackage() ||
            c.category == Categories.CALL || c.category == Categories.MISSED_CALL || c.category == Categories.ALARM

    companion object {
        /** Stands in for a learned rule's id when a promotion was kept out. */
        const val PROMO_RULE = "promo"

        /** The newest text only. A chat notification carries its history; matching that could hide a real chat. */
        fun learnText(c: Captured, draft: FeedDraft): String = listOfNotNull(
            draft.title, draft.preview, c.title, c.text, c.bigText, c.messages.lastOrNull()?.text,
        ).joinToString("\n")
    }
}

object Denylist {
    /** Banking, password managers, authenticators, wallets. Edit in Feed settings (your call). */
    val DEFAULT: Set<String> = setOf(
        "com.google.android.apps.authenticator2",
        "com.azure.authenticator",
        "com.authy.authy",
        "com.duosecurity.duomobile",
        "com.x8bit.bitwarden",
        "com.onepassword.android",
        "com.agilebits.onepassword",
        "com.lastpass.lpandroid",
        "com.dashlane",
        "proton.android.pass",
        "com.samsung.android.spay",
        "com.samsung.android.samsungpass",
        "com.google.android.apps.walletnfcrel",
        "com.chase.sig.android",
        "com.wf.wellsfargomobile",
        "com.infonow.bofa",
        "com.usaa.mobile.android.usaa",
        "com.konylabs.capitalone",
        "com.discoverfinancial.mobile",
        "com.americanexpress.android.acctsvcs.us",
        "com.venmo",
        "com.paypal.android.p2pmobile",
        "com.squareup.cash",
        "com.zellepay.zelle",
    )

    fun isDenied(pkg: String, list: Set<String>): Boolean = pkg in list
}
