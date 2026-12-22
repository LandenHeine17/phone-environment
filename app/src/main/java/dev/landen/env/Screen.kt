package dev.landen.env

import dev.landen.env.plane.Room

/** Every screen. The first eleven are rooms on the Home plane (M10, five of them optional); the rest open as sheets over it. */
enum class Screen {
    Home, Search, Feed, Todo, Feedback, Review, Calendar, Notes, Music, Weather, Apps,
    Dismissed, Learned,
    Setup, FeedSettings, CardSettings, Developer, RawLog, Injector,
    Modes, ModeEdit, Backup, CalendarIdeas, Rooms;

    /** A plain name for feedback notes ("from To-do"). */
    val title: String
        get() = when (this) {
            Home -> "Home"; Search -> "Search"; Feed -> "Feed"; Todo -> "To-do"; Feedback -> "Feedback"; Review -> "Review"
            Calendar -> "Calendar"; Notes -> "Notes"; Music -> "Music"; Weather -> "Weather"; Apps -> "Apps"; Rooms -> "Rooms"
            Dismissed -> "Recently dismissed"; Learned -> "What I've learned"; Setup -> "Setup"; FeedSettings -> "Feed settings"
            CardSettings -> "Home cards"; Developer -> "Developer"; RawLog -> "Raw log"; Injector -> "Test notifications"
            Modes -> "Modes"; ModeEdit -> "Edit mode"; Backup -> "Backup"; CalendarIdeas -> "Calendar ideas"
        }

    /** Where Back goes from a sheet. Rooms use the plane's own Back (one room toward Home). */
    val parent: Screen
        get() = when (this) {
            Dismissed, Learned -> Feed
            RawLog, Injector -> Developer
            ModeEdit -> Modes
            else -> Home
        }

    /** The room on the plane, or null for a sheet. */
    val room: Room?
        get() = when (this) {
            Home -> Room.Home; Search -> Room.Search; Feed -> Room.Feed; Todo -> Room.Todo
            Feedback -> Room.Feedback; Review -> Room.Review
            Calendar -> Room.Calendar; Notes -> Room.Notes; Music -> Room.Music; Weather -> Room.Weather
            Apps -> Room.Apps
            else -> null
        }

    companion object {
        fun of(room: Room): Screen = when (room) {
            Room.Home -> Home; Room.Search -> Search; Room.Feed -> Feed; Room.Todo -> Todo
            Room.Feedback -> Feedback; Room.Review -> Review
            Room.Calendar -> Calendar; Room.Notes -> Notes; Room.Music -> Music; Room.Weather -> Weather
            Room.Apps -> Apps
        }
    }
}
