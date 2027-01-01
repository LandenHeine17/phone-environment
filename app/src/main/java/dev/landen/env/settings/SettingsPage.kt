package dev.landen.env.settings

import dev.landen.env.immich.Place

/** Every settings page. Six and Share status on the first screen, the rest one tap further in. */
enum class SettingsPage(val title: String) {
    Main("Settings"),
    Setup("Finish setup"),

    Home("Home"),
    /** Home and the lock screen. The name is older than the page. */
    Background("Wallpaper"),
    OtherScreens("Other screens"),
    Immich("Immich"),
    ImmichPick("Pick photos"),
    Modes("Modes"),
    ModeEdit("Edit mode"),
    Weather("Weather"),
    Rooms("Rooms"),
    PhoneLook("Dark, gray and animations"),

    Feed("Feed"),
    PullDown("Pull the Feed down"),
    QuietApps("Quiet and skipped apps"),
    HidePanel("Hide from Samsung's panel"),
    Learned("What I've learned"),

    Calendar("Calendar and to-dos"),
    Plans("Suggestions from messages"),
    PlanRules("Which calendar gets what"),
    Tasks("Google Tasks"),

    Voice("Voice"),
    VoiceLaunch("Open apps by voice"),
    ShakeCommands("Shake commands"),

    Accounts("Accounts and AI"),
    Gmail("Gmail"),
    GitHub("GitHub"),
    AiModel("On-phone AI"),
    PrivateSpace("Private Space"),

    About("About"),
    Backup("Back up and restore"),
    Developer("Developer tools"),
    RawLog("Raw log"),
    Injector("Test notifications"),

    /** How Phone Env is doing, to share with Claude. */
    Status("Share status"),
}

/** Where you are in Settings: Back goes to the page you came from. Pure, tested. */
data class SettingsTrail(val pages: List<SettingsPage>) {
    val current: SettingsPage get() = pages.last()
    val canGoBack: Boolean get() = pages.size > 1

    fun open(page: SettingsPage): SettingsTrail = when {
        page == current -> this
        // Already behind you: go back to it instead of stacking it twice.
        page in pages -> SettingsTrail(pages.take(pages.indexOf(page) + 1))
        else -> SettingsTrail(pages + page)
    }

    fun back(): SettingsTrail = if (canGoBack) SettingsTrail(pages.dropLast(1)) else this

    fun encode(): String = pages.joinToString(",") { it.name }

    companion object {
        fun of(page: SettingsPage) = SettingsTrail(listOf(page))
        fun decode(s: String?): SettingsTrail =
            SettingsTrail(s.orEmpty().split(',').mapNotNull { n -> SettingsPage.entries.firstOrNull { it.name == n } }.ifEmpty { listOf(SettingsPage.Main) })
    }
}

/** What a page can do besides its own switches. */
interface SettingsNav {
    fun open(page: SettingsPage)
    fun back()
    /** Your Immich album, to pick photos for this place. */
    fun pickPhotos(place: Place)
    /** Goes to a room on Home ([dev.landen.env.MainActivity.SCREEN_FEEDBACK] and friends). */
    fun room(screen: String)
}
