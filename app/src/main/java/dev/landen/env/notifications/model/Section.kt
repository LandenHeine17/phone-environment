package dev.landen.env.notifications.model

/** Feed sections, in display order. Names are placeholders (your call). */
enum class Section(val title: String) {
    People("People"),
    School("School"),
    Clubs("Clubs & work"),
    Updates("Updates"),
    Noise("Noise");

    companion object {
        fun parse(name: String?): Section? = entries.firstOrNull { it.name.equals(name, ignoreCase = true) }
    }
}
