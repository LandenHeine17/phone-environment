package dev.landen.env.rooms

import android.content.pm.ApplicationInfo

/** What filling the Apps room needs to know about an app. */
data class AppFacts(
    val key: String,
    val label: String,
    val packageName: String,
    /** Android's own category ([ApplicationInfo.category]), often not set. */
    val category: Int = ApplicationInfo.CATEGORY_UNDEFINED,
    /** How long you had it open lately. 0 when usage access is off. */
    val usedMs: Long = 0,
    /** Pinned on Home. */
    val pinned: Boolean = false,
)

/**
 * Fills the Apps room: the ones you use most on their own at the top, the rest in folders by what
 * they're for. Pure, so it's unit tested. Nothing that's already in the room moves.
 */
object AppsLayout {
    /** Two rows of single apps. */
    const val TOP = 8

    enum class Kind(val title: String) {
        Chat("Chat"),
        School("School & work"),
        Photos("Photos & video"),
        Music("Music"),
        Google("Google"),
        Games("Games"),
        Money("Money"),
        Shopping("Shopping & food"),
        Travel("Maps & travel"),
        Reading("News & reading"),
        Health("Health & sports"),
        Samsung("Samsung"),
        Tools("Tools"),
    }

    fun fill(grid: AppGrid, apps: List<AppFacts>): AppGrid {
        val placed = grid.appKeys
        val todo = apps.distinctBy { it.key }.filter { it.key !in placed }.sortedWith(ORDER)
        var g = grid
        // The top spots are for apps you really use, or (without usage access) the ones most people do.
        val single = todo.filter { it.usedMs > 0 || it.pinned || everyday(it) < EVERYDAY.size }.take((TOP - grid.items.count { it.thing is GridThing.App }).coerceAtLeast(0))
        single.forEach { g = g.add(GridThing.App(it.key)) }

        val groups = (todo - single.toSet()).groupBy(::kind).toMutableMap()
        // A folder with one app in it is just an extra tap.
        val lonely = groups.filter { (k, v) -> k != Kind.Tools && v.size < 2 && folderFor(g, k) == null }
        lonely.keys.forEach { groups.remove(it) }
        val tools = (groups.remove(Kind.Tools).orEmpty() + lonely.values.flatten()).sortedWith(ORDER)
        if (tools.isNotEmpty()) groups[Kind.Tools] = tools
        // Folders you'd open most come first; Tools is always last.
        val order = groups.entries.sortedWith(compareBy<Map.Entry<Kind, List<AppFacts>>> { it.key == Kind.Tools }.thenByDescending { e -> e.value.sumOf { it.usedMs } }.thenBy { it.key.ordinal })
        for ((kind, list) in order) {
            val there = folderFor(g, kind)
            if (there != null) list.forEach { g = g.putIn(there.id, it.key) } else g = g.addFolder(kind.title, list.map { it.key })
        }
        return g
    }

    private fun folderFor(g: AppGrid, k: Kind): GridThing.Folder? =
        g.items.mapNotNull { it.thing as? GridThing.Folder }.firstOrNull { it.name.equals(k.title, ignoreCase = true) }

    /** Most used first; without usage: your pins, then everyday apps, then A to Z. */
    private val ORDER = compareByDescending<AppFacts> { it.usedMs }.thenByDescending { it.pinned }.thenBy { everyday(it) }.thenBy { it.label.lowercase() }

    private fun everyday(a: AppFacts): Int = EVERYDAY.indexOf(a.packageName).let { if (it < 0) EVERYDAY.size else it }

    fun kind(a: AppFacts): Kind {
        val p = a.packageName.lowercase()
        val name = a.label.lowercase()
        fun has(vararg words: String) = words.any { it in p }
        fun called(vararg words: String) = words.any { w -> Regex("\\b${Regex.escape(w)}\\b").containsMatchIn(name) }
        return when {
            has("whatsapp", "messag", "groupme", "snapchat", "instagram", "discord", "telegram", "facebook", "orca", "twitter", "threads", "bereal", "signal", "reddit", "tiktok", "musically", "linkedin", "dialer", "contacts") -> Kind.Chat
            has("canvas", "instructure", "outlook", "microsoft", "slack", "notion", "zoom", "teams", "github", "duolingo", "quizlet", "gradescope", "classroom", "todoist", "claude", "openai", "unl.") -> Kind.School
            has("spotify", "music", "soundcloud", "pandora", "audible", "podcast", "shazam") -> Kind.Music
            has("youtube", "netflix", "hulu", "disney", "twitch", "primevideo", "avod", "gallery", "camera", "photos", "capcut", "lightroom", "plex", "hbo") -> Kind.Photos
            has("bank", "venmo", "paypal", "cashapp", "squareup.cash", "wallet", "robinhood", "creditkarma", "chase", "capitalone", "wellsfargo", "samsung.android.spay") || called("bank", "pay", "credit union") -> Kind.Money
            has("amazon.mshop", "ebay", "etsy", "walmart", "target", "doordash", "ubercab.eats", "grubhub", "instacart", "starbucks", "chickfila", "mcdonalds", "dominos", "chipotle", "tacobell") -> Kind.Shopping
            has("maps", "waze", "uber", "lyft", "airbnb", "delta", "united", "aa.android", "southwest", "expedia", "booking") -> Kind.Travel
            has("strava", "fitbit", "shealth", "myfitnesspal", "espn", "hudl", "garmin", "fitness", "mountainproject") -> Kind.Health
            has("kindle", "news", "medium", "libby", "overdrive", "wattpad") -> Kind.Reading
            a.category == ApplicationInfo.CATEGORY_GAME -> Kind.Games
            p.startsWith("com.google.") || p == "com.android.chrome" || p == "com.android.vending" -> Kind.Google
            p.startsWith("com.samsung.") || p.startsWith("com.sec.") -> Kind.Samsung
            else -> when (a.category) {
                ApplicationInfo.CATEGORY_SOCIAL -> Kind.Chat
                ApplicationInfo.CATEGORY_PRODUCTIVITY -> Kind.School
                ApplicationInfo.CATEGORY_IMAGE, ApplicationInfo.CATEGORY_VIDEO -> Kind.Photos
                ApplicationInfo.CATEGORY_AUDIO -> Kind.Music
                ApplicationInfo.CATEGORY_MAPS -> Kind.Travel
                ApplicationInfo.CATEGORY_NEWS -> Kind.Reading
                else -> Kind.Tools
            }
        }
    }

    /** Most people's everyday apps, for when Phone Env can't see which ones are yours. */
    private val EVERYDAY = listOf(
        "com.samsung.android.dialer", "com.google.android.dialer",
        "com.google.android.apps.messaging", "com.samsung.android.messaging",
        "com.android.chrome", "com.sec.android.app.camera",
        "com.google.android.gm", "com.google.android.calendar",
        "com.google.android.apps.maps", "com.google.android.youtube", "com.spotify.music",
        "com.sec.android.gallery3d", "com.instructure.candroid", "com.instagram.android", "com.snapchat.android",
    )
}
