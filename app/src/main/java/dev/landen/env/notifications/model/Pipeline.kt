package dev.landen.env.notifications.model

import dev.landen.env.gmail.MailCards
import dev.landen.env.notifications.handlers.Handlers

/**
 * The whole path from a captured notification to a Feed draft, as plain functions:
 * denylist -> code redaction (always first) -> skip summaries -> the Running row -> handler -> sorting.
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
        /** It belongs in the Running row, not on a card (then [draft] is null). */
        val running: RunningNote? = null,
    )

    /** Null = denylisted: store nothing at all. */
    fun prepare(c: Captured): Prepared? {
        if (Denylist.isDenied(c.packageName, denylist())) return null
        val r = CodeDetector.redact(c)
        return Prepared(r.captured, r.code, r.redactedBySystem)
    }

    fun normalize(p: Prepared): Normalized {
        val c = p.captured
        val code = p.code != null || p.codeRedactedBySystem
        // Group summaries stay in the Raw log only.
        if (c.isGroupSummary) return Normalized(null, null)
        running(p)?.let { return Normalized(null, null, running = it) }
        // Ongoing calls are shown, never hidden. Anything else ongoing that isn't in Running stays in the Raw log.
        if (c.isOngoing && c.category != Categories.CALL) return Normalized(null, null)

        val outcome = handlers.handle(c)
        val status = if (outcome.draft.passThrough || code || isCallOrAlarm(c) || c.packageName == protectedPackage()) null else StatusNote.find(c)
        val sorted = if (status != null) statusDraft(c, status) else outcome.draft
        val draft = sorted.copy(section = Classifier.classify(c, sorted, userRules()))

        // Learned rules come last, so what you taught wins. Calls, alarms, sign-in codes,
        // pass-through rows and Lock Party are never touched.
        if (isProtected(c, draft, code)) return Normalized(draft, outcome.error)
        val rule = LearnedRules.firstMatch(learned(), LearnSubject.of(c, status != null, Running.isOngoing(c), draft))
            ?: return if (status != null) Normalized(draft, outcome.error) else promo(c, draft, outcome.error)
        return when (rule.action) {
            LearnAction.Hide -> Normalized(null, outcome.error, rule.id)
            else -> Normalized(draft.copy(section = LearnedRules.sectionFor(rule.action) ?: draft.section), outcome.error, rule.id)
        }
    }

    /** Where a notification stands with the Running row right now (your rules can change that at any time). */
    fun running(p: Prepared): RunningNote? =
        Running.note(p.captured, p.code != null || p.codeRedactedBySystem, learned(), protectedPackage())

    /** An app's note about itself: one card per app, folded into Noise, never anyone's message. */
    private fun statusDraft(c: Captured, status: String) = FeedDraft(
        threadKey = Grouping.threadKey(c, GroupMode.Batch, status, StatusNote.BATCH),
        section = Section.Noise,
        sender = null,
        conversationId = null,
        title = status,
        preview = listOfNotNull(c.title, c.text).firstOrNull { it.isNotBlank() && it.trim() != status && !it.trim().equals(c.label, ignoreCase = true) }.orEmpty(),
        isConversation = false,
        isGroup = false,
        messages = listOf(CapturedMessage(null, status, c.postTime)),
        handler = StatusNote.BATCH,
    )

    /** No rule of yours matched: ads and promotions leave the Feed (or sink to Noise). */
    private fun promo(c: Captured, draft: FeedDraft, error: String?): Normalized = when {
        !(if (MailCards.isMail(c)) MailCards.isAd(c) else Promo.isPromo(c, draft)) -> Normalized(draft, error)
        hidePromos() -> Normalized(null, error, PROMO_RULE)
        else -> Normalized(draft.copy(section = Section.Noise), error)
    }

    private fun isProtected(c: Captured, draft: FeedDraft, hadCode: Boolean): Boolean =
        draft.passThrough || hadCode || c.packageName == protectedPackage() || isCallOrAlarm(c)

    private fun isCallOrAlarm(c: Captured) =
        c.category == Categories.CALL || c.category == Categories.MISSED_CALL || c.category == Categories.ALARM

    companion object {
        /** Stands in for a learned rule's id when a promotion was kept out. */
        const val PROMO_RULE = "promo"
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
