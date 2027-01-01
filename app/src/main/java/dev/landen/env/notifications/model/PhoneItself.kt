package dev.landen.env.notifications.model

/**
 * Notifications from the phone itself ("Your time zone changed", "Software update", "App running in the
 * background") and from the app stores. They still get their card in the Feed, but nobody is asking you
 * for anything there, so they never become a to-do or a plan.
 */
object PhoneItself {
    private val packages = setOf(
        "android", "com.android.systemui", "com.android.settings", "com.android.providers.downloads", "com.android.vending",
        "com.google.android.gms", "com.google.android.as", "com.google.android.permissioncontroller", "com.google.android.packageinstaller",
        "com.google.android.projection.gearhead", "com.google.android.apps.wellbeing",
        "com.sec.android.app.samsungapps", "com.sec.android.soagent", "com.wssyncmldm", "com.samsung.android.lool", "com.samsung.android.sm",
        "com.samsung.android.app.updatecenter", "com.samsung.android.themestore", "com.samsung.android.forest", "com.samsung.android.app.routines",
    )

    fun isIt(packageName: String) = packageName in packages
}
