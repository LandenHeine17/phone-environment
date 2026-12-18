package dev.landen.env

/** Every screen in the app. Home is the root; Back goes to [parent]. */
enum class Screen {
    Home, Search, Feed, Todo,
    Dismissed,
    Setup, FeedSettings, CardSettings, Developer, RawLog, Injector,
    Modes, ModeEdit, Backup;

    /** Where Back goes from here. */
    val parent: Screen
        get() = when (this) {
            Dismissed -> Feed
            RawLog, Injector -> Developer
            ModeEdit -> Modes
            else -> Home
        }
}
