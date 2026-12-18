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
        return Normalized(outcome.draft.copy(section = section), outcome.error)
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
