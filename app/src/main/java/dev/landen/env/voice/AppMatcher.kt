package dev.landen.env.voice

import dev.landen.env.home.AppEntry
import dev.landen.env.home.AppSearch

/**
 * Turns what the speech recognizer heard into one of your apps. Pure Kotlin, tested.
 *
 * Each app is known by its label, by "google ..." or "samsung ..." plus its label (so "Google
 * Calendar" and "Samsung Calendar" can be told apart), and by a few built-in nicknames
 * ("insta", "texts", "yt music"). Every guess the recognizer offers is scored; the app only opens
 * when the best match is close and clearly ahead of the next different app. Otherwise the answer
 * is "didn't catch that".
 */
object AppMatcher {

    data class Candidate(val app: AppEntry, val score: Float, val heard: String)

    sealed interface Result {
        /** Sure enough to open. */
        data class Open(val app: AppEntry, val score: Float, val heard: String) : Result
        /** Not sure. [hint] names the close apps when two sound alike (e.g. two "Calendar" apps). */
        data class NotSure(val heard: String?, val hint: String?, val top: List<Candidate>) : Result
    }

    /** At or above this, a match is close enough to open. */
    const val SURE = 0.82f
    /** And at least this far ahead of the next different app. */
    const val MARGIN = 0.08f

    private val FILLER_START = listOf(
        "can you open", "could you open", "please open", "open up", "open the", "open", "launch the", "launch",
        "start the", "start", "go to", "show me", "show", "pull up", "bring up", "the",
    )
    private val FILLER_END = listOf("app please", "please", "app", "application", "for me", "now")

    /** Built-in nicknames by package. Used only when that app is installed. */
    val NICKNAMES: Map<String, List<String>> = mapOf(
        "com.android.chrome" to listOf("chrome", "google chrome", "browser"),
        "com.sec.android.app.sbrowser" to listOf("samsung internet", "internet"),
        "com.instagram.android" to listOf("insta", "ig"),
        "com.snapchat.android" to listOf("snap"),
        "com.google.android.youtube" to listOf("youtube", "yt"),
        "com.google.android.apps.youtube.music" to listOf("youtube music", "yt music"),
        "com.samsung.android.messaging" to listOf("messages", "texts", "texting", "text messages", "messaging"),
        "com.google.android.apps.messaging" to listOf("messages", "texts", "texting", "text messages"),
        "com.google.android.gm" to listOf("gmail", "email", "mail"),
        "com.microsoft.office.outlook" to listOf("outlook", "school email"),
        "com.google.android.apps.maps" to listOf("maps", "google maps"),
        "com.samsung.android.dialer" to listOf("phone", "dialer", "calls"),
        "com.google.android.dialer" to listOf("phone", "dialer", "calls"),
        "com.sec.android.app.camera" to listOf("camera"),
        "com.android.settings" to listOf("settings"),
        "com.google.android.apps.photos" to listOf("photos", "google photos"),
        "com.sec.android.gallery3d" to listOf("gallery", "samsung gallery"),
        "com.groupme.android" to listOf("groupme", "group me"),
        "com.instructure.candroid" to listOf("canvas"),
        "com.spotify.music" to listOf("spotify"),
        "com.zhiliaoapp.musically" to listOf("tiktok", "tik tok"),
        "com.discord" to listOf("discord"),
        "com.bambulab.bambuhandy" to listOf("bambu", "bambu handy"),
    )

    /** Of two apps with the same name, the one a plain name opens: "calendar" means Google Calendar. */
    private val PREFERRED = setOf("com.google.android.calendar")

    /** Removes "open", "please", "the ... app" and the like, so only the app's name is left. */
    fun clean(heard: String): String {
        var s = AppSearch.normalize(heard)
        var changed = true
        while (changed && s.isNotEmpty()) {
            changed = false
            for (f in FILLER_START) if (s == f) { s = ""; changed = true; break } else if (s.startsWith("$f ")) { s = s.removePrefix("$f ").trim(); changed = true; break }
            for (f in FILLER_END) if (s.endsWith(" $f")) { s = s.removeSuffix(" $f").trim(); changed = true; break }
        }
        return s
    }

    /** The names an app answers to, each with the most it can score. */
    fun names(app: AppEntry): List<Pair<String, Float>> {
        val label = AppSearch.normalize(app.label)
        val out = mutableListOf(label to 1f)
        vendor(app.packageName)?.let { v -> if (!label.startsWith("$v ")) out += "$v $label" to 1f }
        NICKNAMES[app.packageName]?.forEach { out += AppSearch.normalize(it) to 0.97f }
        return out.filter { it.first.isNotEmpty() }
    }

    private fun vendor(pkg: String): String? = when {
        pkg.startsWith("com.google.") -> "google"
        pkg.startsWith("com.samsung.") || pkg.startsWith("com.sec.") -> "samsung"
        pkg.startsWith("com.microsoft.") -> "microsoft"
        else -> null
    }

    /** 0..1: how close a spoken name is to an app name (spaces ignored, small slips allowed). */
    fun similarity(spoken: String, name: String): Float {
        val a = spoken.replace(" ", "")
        val b = name.replace(" ", "")
        if (a.isEmpty() || b.isEmpty()) return 0f
        if (a == b) return 1f
        val edit = 1f - levenshtein(a, b).toFloat() / maxOf(a.length, b.length)
        // "insta" -> "instagram": a clear start of the name counts, but never as much as the whole name.
        val prefix = if (a.length >= 4 && b.startsWith(a)) 0.84f else 0f
        return maxOf(edit, prefix)
    }

    /**
     * [heard] = the recognizer's guesses, best first. [apps] = what's installed (Phone Env's own
     * entries should already be left out).
     */
    fun match(heard: List<String>, apps: List<AppEntry>): Result {
        val guesses = heard.map { clean(it) }.filter { it.isNotEmpty() }.distinct().take(5)
        if (guesses.isEmpty() || apps.isEmpty()) return Result.NotSure(heard.firstOrNull()?.trim()?.ifEmpty { null }, null, emptyList())

        // One entry per app: your personal copy beats a work-profile or Private Space copy.
        val byPackage = apps.groupBy { it.packageName }.values.map { same ->
            same.minWith(compareBy<AppEntry>({ it.isWorkProfile }, { it.isPrivate }, { it.label.length }))
        }
        val scored = byPackage.map { app ->
            var best = 0f
            var bestHeard = guesses.first()
            for ((rank, g) in guesses.withIndex()) {
                val rankWeight = 1f - 0.03f * rank
                for ((name, cap) in names(app)) {
                    val s = minOf(similarity(g, name), cap) * rankWeight
                    if (s > best) { best = s; bestHeard = g }
                }
            }
            Candidate(app, best, bestHeard)
        }.sortedWith(compareByDescending<Candidate> { it.score }.thenBy { it.app.label })

        val top = scored.take(3)
        val first = top.first()
        val second = top.getOrNull(1)
        val sure = first.score >= SURE && (second == null || first.score - second.score >= MARGIN)
        if (sure) return Result.Open(first.app, first.score, first.heard)
        // Two apps with the very same name: the one you use wins, as long as you didn't say the other's maker.
        if (second != null && first.score >= SURE && AppSearch.normalize(first.app.label) == AppSearch.normalize(second.app.label)) {
            listOf(first, second).firstOrNull { it.app.packageName in PREFERRED }?.let { return Result.Open(it.app, it.score, it.heard) }
        }
        val hint = if (second != null && first.score >= SURE && second.score >= SURE) {
            "Say \"${spokenName(first.app)}\" or \"${spokenName(second.app)}\""
        } else null
        return Result.NotSure(heard.firstOrNull()?.trim()?.ifEmpty { null }, hint, top.filter { it.score > 0.5f })
    }

    /** How to tell two same-named apps apart out loud. */
    private fun spokenName(app: AppEntry): String {
        val v = vendor(app.packageName)
        return if (v != null && !app.label.lowercase().startsWith(v)) "${v.replaceFirstChar { it.uppercase() }} ${app.label}" else app.label
    }

    private fun levenshtein(a: String, b: String): Int {
        var prev = IntArray(b.length + 1) { it }
        var cur = IntArray(b.length + 1)
        for (i in 1..a.length) {
            cur[0] = i
            for (j in 1..b.length) {
                val cost = if (a[i - 1] == b[j - 1]) 0 else 1
                cur[j] = minOf(prev[j] + 1, cur[j - 1] + 1, prev[j - 1] + cost)
            }
            val t = prev; prev = cur; cur = t
        }
        return prev[b.length]
    }
}
