package dev.landen.env

import dev.landen.env.plane.Room

/** Where you are on Home: a room on the plane, or one of the two sheets the Feed opens over it. */
enum class Screen(
    /** A plain name for feedback notes ("from Plans"). */
    val title: String,
    /** The room on the plane, or null for a sheet. */
    val room: Room? = null,
) {
    Home("Home", Room.Home),
    Search("Search", Room.Search),
    Feed("Feed", Room.Feed),
    Todo("Plans", Room.Todo),
    Feedback("Feedback", Room.Feedback),
    Review("Review", Room.Review),
    Notes("Notes", Room.Notes),
    Apps("Apps", Room.Apps),
    Alarms("Alarms", Room.Alarms),
    Dismissed("Recently dismissed"),
    Learned("What I've learned");

    companion object {
        fun of(room: Room): Screen = entries.first { it.room == room }
    }
}
