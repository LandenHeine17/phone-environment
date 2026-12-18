package dev.landen.env.home

/**
 * One launchable app activity. Plain Kotlin on purpose (no Android types) so search,
 * pinning and the ViewModel can be unit tested.
 *
 * [key] is "package/activity#userSerial", stable across reboots and safe to save.
 */
data class AppEntry(
    val key: String,
    val label: String,
    val packageName: String,
    val isWorkProfile: Boolean = false,
    /** From Android's Private Space (only listed while it's unlocked). */
    val isPrivate: Boolean = false,
)

object AppKey {
    fun of(flattenedComponent: String, userSerial: Long): String = "$flattenedComponent#$userSerial"
}
