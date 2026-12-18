package dev.landen.env

/** The places in the app. Home is the center; Search, Feed and To-do are one swipe away. */
enum class Screen {
    Home, Search, Feed, Todo,
    Dismissed,
    Setup, FeedSettings, CardSettings, Developer, RawLog, Injector;

    /** Where Back goes from here. */
    val parent: Screen
        get() = when (this) {
            Dismissed -> Feed
            RawLog, Injector -> Developer
            else -> Home
        }
}
