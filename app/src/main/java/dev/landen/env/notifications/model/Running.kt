package dev.landen.env.notifications.model

/**
 * Notifications that stay up while something is running: a VPN, music, directions, a recorder.
 * They get their own row at the top of the Feed instead of a card. Plain Kotlin, so what counts as
 * running and what may be hidden from Samsung's bar are unit tested.
 */
enum class RunningKind { Music, Directions, Other }

data class RunningNote(
    val key: String,
    val packageName: String,
    val appLabel: String,
    val title: String,
    val text: String,
    val kind: RunningKind,
    /** The notification says it's ongoing. False = it's here because you marked it persistent. */
    val ongoing: Boolean,
    /** The learned rule that put it here or keeps it out, if any. */
    val ruleId: String? = null,
    /** False = known, but kept out of the row (you hid it, or it's only background chatter). */
    val shown: Boolean = true,
    /** Why it can't leave Samsung's bar (null = it can). */
    val stuck: String? = null,
    /** An alarm, a sign-in code or Lock Party: no rule can move or hide it. */
    val fixed: Boolean = false,
) {
    /** What to call it in a sentence: "Updating messages…", or just the app. */
    val status: String? get() = StatusNote.find(title, text, appLabel)

    /** Worth a line of its own: directions change every minute. Everything else is a small button. */
    val wide: Boolean get() = kind == RunningKind.Directions && packageName != Running.ANDROID_AUTO && (title.isNotEmpty() || text.isNotEmpty())
}

object Running {
    private const val FLAG_FOREGROUND_SERVICE = 0x40
    private const val FLAG_USER_INITIATED_JOB = 0x8000

    /** Android stopped marking "this app is running" notifications as ongoing, so the service flags count too. */
    fun isOngoing(c: Captured): Boolean =
        c.isOngoing || c.flags and (FLAG_FOREGROUND_SERVICE or FLAG_USER_INITIATED_JOB) != 0

    /** Hidden from Samsung's bar unless you say otherwise: they only ever say "still on". */
    val HIDE_BY_DEFAULT: Set<String> = setOf("com.tailscale.ipn", "com.wispr.flowapp")

    /** Android's own chatter ("USB debugging connected", "running in the background"): stays in Samsung's bar only. */
    private fun isSystem(pkg: String) = pkg == "android" || pkg == "com.android.systemui" || pkg == "com.android.settings"

    private fun isOurs(pkg: String) = pkg == "dev.landen.env" || pkg == "dev.landen.env.dev"

    const val ANDROID_AUTO = "com.google.android.projection.gearhead"

    private val directionPackages = setOf("com.google.android.apps.maps", "com.waze", ANDROID_AUTO)

    private fun kindOf(c: Captured): RunningKind = when {
        c.isMedia || c.category == Categories.TRANSPORT -> RunningKind.Music
        c.category == Categories.NAVIGATION || c.packageName in directionPackages -> RunningKind.Directions
        else -> RunningKind.Other
    }

    /**
     * Where this notification stands with the Running row, or null when it's an ordinary one.
     * Calls and missed calls are always cards. Alarms, sign-in codes and Lock Party can show here
     * while they're ongoing, but no rule moves them and they never leave Samsung's bar.
     */
    fun note(c: Captured, hadCode: Boolean, rules: List<LearnedRule>, lockParty: String?): RunningNote? {
        if (c.isGroupSummary || c.category == Categories.CALL || c.category == Categories.MISSED_CALL || isOurs(c.packageName)) return null
        val ongoing = isOngoing(c)
        val protected = hadCode || c.packageName == lockParty || c.category == Categories.ALARM
        // These were cards all along unless they're truly ongoing, and still are.
        if (protected && !c.isOngoing) return null
        val status = StatusNote.find(c)
        val rule = if (protected) null else LearnedRules.firstMatch(rules, LearnSubject.of(c, status != null, ongoing))
        val marked = rule?.action == LearnAction.Persistent
        if (!ongoing && !marked) return null
        // Someone writing to you is a card, even from an app that keeps itself running.
        if (!c.isOngoing && !marked && c.messages.isNotEmpty()) return null
        val chatter = isSystem(c.packageName) || (status != null && StatusNote.isBusy(status) && !c.hasProgress)
        return RunningNote(
            key = c.key,
            packageName = c.packageName,
            appLabel = c.label,
            title = c.title?.trim().orEmpty(),
            text = (c.text ?: c.bigText ?: c.textLines.lastOrNull())?.trim().orEmpty(),
            kind = kindOf(c),
            ongoing = ongoing,
            ruleId = rule?.id,
            shown = marked || (rule?.action != LearnAction.Hide && !chatter),
            stuck = stuck(c, hadCode, lockParty),
            fixed = protected,
        )
    }

    /** The same never-list as clearing cards from the panel, for the same reasons. */
    private fun stuck(c: Captured, hadCode: Boolean, lockParty: String?): String? = when {
        hadCode -> "Sign-in codes always stay in Samsung's bar"
        c.category == Categories.ALARM || c.category == Categories.STOPWATCH || c.hasFullScreenIntent -> "Alarms and timers always stay in Samsung's bar"
        c.packageName == lockParty -> "Lock Party is never touched"
        TakeoverPolicy.blockedReason(c.packageName, lockParty, "dev.landen.env") != null -> "Android's and Samsung's own always stay in Samsung's bar"
        else -> null
    }

    /** Music and directions stay in Samsung's bar until you say so: hiding them takes them off the lock screen too. */
    fun hideWhenMarked(c: Captured?, packageName: String): Boolean =
        packageName !in directionPackages && (c == null || kindOf(c) == RunningKind.Other)

    /** What hiding this one from Samsung's bar costs you. */
    fun hideCost(kind: RunningKind): String = when (kind) {
        RunningKind.Music -> "The player leaves your lock screen too. The buttons here still work."
        RunningKind.Directions -> "Directions leave your lock screen too. They still show here."
        RunningKind.Other -> "The app keeps running, and it still shows here."
    }
}
