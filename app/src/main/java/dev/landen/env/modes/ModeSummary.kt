package dev.landen.env.modes

import dev.landen.env.notifications.model.Section

/** Plain words for what a mode changes, for the mode picker and the "mode on" note on Home. */
object ModeSummary {

    fun cardName(c: HomeCard): String = when (c) {
        HomeCard.Weather -> "Weather"
        HomeCard.Now -> "Calendar"
        HomeCard.Todo -> "To-do"
        HomeCard.Music -> "Music"
        HomeCard.Today -> "Today's calendar"
    }

    fun feedLine(mode: Mode): String {
        val all = Section.entries.filter { it != Section.Noise }
        val shown = all.filter { it in mode.breakthrough }
        return when {
            shown.size == all.size -> "Feed shows everything"
            shown.isEmpty() -> "Feed holds everything for later"
            else -> "Feed shows ${shown.joinToString(", ") { it.title }} only"
        }
    }

    fun lines(mode: Mode): List<String> = buildList {
        add(feedLine(mode))
        add(if (mode.cards.isEmpty()) "No Home cards" else "Cards: " + mode.cards.joinToString(", ") { cardName(it) })
        mode.pinnedApps?.let { add(if (it.size == 1) "1 pinned app" else "${it.size} pinned apps") }
        if (mode.hiddenApps.isNotEmpty()) add(if (mode.hiddenApps.size == 1) "1 app hidden" else "${mode.hiddenApps.size} apps hidden")
    }

    fun oneLine(mode: Mode): String = lines(mode).joinToString(" · ")
}
