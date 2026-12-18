package dev.landen.env

/** Every screen in the app. Home is the root; Back goes to [parent]. */
enum class Screen {
    Home, Search, Feed, Todo, Feedback,
    Dismissed, Learned,
    Setup, FeedSettings, CardSettings, Developer, RawLog, Injector,
    Modes, ModeEdit, Backup;

    /** A plain name for feedback notes ("from To-do"). */
    val title: String
        get() = when (this) {
            Home -> "Home"; Search -> "Search"; Feed -> "Feed"; Todo -> "To-do"; Feedback -> "Feedback"
            Dismissed -> "Recently dismissed"; Learned -> "What I've learned"; Setup -> "Setup"; FeedSettings -> "Feed settings"
            CardSettings -> "Home cards"; Developer -> "Developer"; RawLog -> "Raw log"; Injector -> "Test notifications"
            Modes -> "Modes"; ModeEdit -> "Edit mode"; Backup -> "Backup"
        }

    /** Where Back goes from here. */
    val parent: Screen
        get() = when (this) {
            Dismissed, Learned -> Feed
            RawLog, Injector -> Developer
            ModeEdit -> Modes
            else -> Home
        }
}
