package dev.landen.env.home

import android.Manifest
import android.content.Context
import android.content.Intent
import android.provider.Settings
import android.service.notification.NotificationListenerService
import androidx.core.content.edit
import dev.landen.env.core.AppContainer
import dev.landen.env.modes.Rule
import dev.landen.env.modes.RuleType
import dev.landen.env.notifications.EnvNotificationListener
import dev.landen.env.settings.SettingsActivity
import dev.landen.env.settings.SettingsPage
import dev.landen.env.settings.SystemChecks
import dev.landen.env.settings.startSafely
import dev.landen.env.update.UpdateState
import dev.landen.env.update.homeBanner

/** What Home knows about the phone's setup, read again each time you come back to it. */
data class PhoneSetup(
    val isDefaultHome: Boolean = true,
    val notificationAccess: Boolean = true,
    val everGranted: Boolean = false,
    val listenerDownLong: Boolean = false,
    val batteryExempt: Boolean = true,
    val fineLocation: Boolean = true,
    val bluetooth: Boolean = true,
    val calendar: Boolean = true,
    val locationOn: Boolean = true,
    val batteryBannerDismissed: Boolean = false,
) {
    companion object {
        fun read(context: Context, c: AppContainer): PhoneSetup {
            val access = SystemChecks.hasNotificationAccess(context)
            val sensors = c.modeSensors
            return PhoneSetup(
                isDefaultHome = SystemChecks.isDefaultHome(context),
                notificationAccess = access,
                everGranted = c.health.everGranted,
                listenerDownLong = access && c.health.disconnectedLong(System.currentTimeMillis()),
                batteryExempt = SystemChecks.isIgnoringBatteryOptimizations(context),
                fineLocation = sensors.hasFineLocation,
                bluetooth = sensors.hasBluetooth,
                calendar = runCatching { sensors.hasCalendar }.getOrDefault(false),
                locationOn = sensors.locationOn,
                batteryBannerDismissed = prefs(context).getBoolean(BATTERY, false),
            )
        }

        private fun prefs(context: Context) = context.getSharedPreferences("home_banners", Context.MODE_PRIVATE)
        private const val BATTERY = "battery_dismissed"
        fun dismissBattery(context: Context) = prefs(context).edit { putBoolean(BATTERY, true) }
    }
}

/** The short notes at the top of Home when something needs you, each with a tap that fixes it. */
class HomeBanners(
    private val context: Context,
    private val c: AppContainer,
    private val askPermissions: (List<String>) -> Unit,
    private val makeDefaultHome: () -> Unit,
    /** Read the phone's setup again: a tap here just changed it. */
    private val recheck: () -> Unit,
) {
    fun list(update: UpdateState, takeoverOffReason: String?, phone: PhoneSetup, safeMode: Boolean, dbReset: Boolean, dbDown: Boolean, rules: List<Rule>): List<HomeBanner> = buildList {
        if (safeMode) {
            add(HomeBanner("Safe mode is on because the app crashed a few times. Cards, modes and the Feed are paused. Tap to turn everything back on.", urgent = true) {
                c.safeMode.set(false)
                c.modes.refreshSoon()
            })
        }
        if (dbDown) {
            add(HomeBanner("Storage for the Feed and To-do can't open right now. Your apps still work. Tap for details.", urgent = true) { settings(SettingsPage.Developer) })
        } else if (dbReset) {
            add(HomeBanner("The Feed's storage couldn't open, so it was reset. Your apps and settings are fine; old Feed items, to-dos and modes were cleared.", urgent = false, onDismiss = { c.dbHolder.acknowledgeReset() }) {
                c.dbHolder.acknowledgeReset()
            })
        }
        if (!phone.isDefaultHome) {
            add(HomeBanner("Not your default Home yet, so swiping home goes to One UI Home. Tap to fix.", urgent = false, onClick = makeDefaultHome))
        }
        notifications(phone)?.let { add(it) }
        if (phone.notificationAccess && !phone.batteryExempt && !phone.batteryBannerDismissed) {
            add(
                HomeBanner(
                    "Samsung may put Phone Env to sleep, and then the Feed misses things. Tap to allow it to run.",
                    urgent = false,
                    onDismiss = { PhoneSetup.dismissBattery(context); recheck() },
                ) { context.startSafely(SystemChecks.batteryExemptionIntent(context), SystemChecks.appInfoIntent(context)) },
            )
        }
        takeoverOffReason?.let { reason ->
            add(HomeBanner("Hiding from Samsung's panel turned itself off ($reason). Tap to review.", urgent = false) {
                c.settings.update { it.copy(takeoverOffReason = null) }
                settings(SettingsPage.HidePanel)
            })
        }
        if (!safeMode) modeRules(phone, rules)?.let { add(it) }
        update.homeBanner()?.let { text -> add(HomeBanner(text, urgent = false) { (update as? UpdateState.Available)?.let { c.updates.install(it.release) } }) }
    }

    private fun settings(page: SettingsPage) = SettingsActivity.open(context, page)

    private fun notifications(phone: PhoneSetup): HomeBanner? = when {
        !phone.notificationAccess && phone.everGranted ->
            HomeBanner("Notification access is off, so the Feed stopped updating. Tap to fix.", urgent = true) { settings(SettingsPage.Setup) }
        !phone.notificationAccess ->
            HomeBanner("Turn on notification access so the Feed can fill in. Tap to set up.", urgent = false) { settings(SettingsPage.Setup) }
        phone.listenerDownLong ->
            HomeBanner("The Feed stopped listening. Tap to restart it.", urgent = true) {
                runCatching { NotificationListenerService.requestRebind(EnvNotificationListener.componentName(context)) }
                recheck()
            }
        else -> null
    }

    /** One note when a mode rule you turned on can't work yet (missing permission or location off). */
    private fun modeRules(phone: PhoneSetup, rules: List<Rule>): HomeBanner? {
        val types = rules.filter { it.enabled }.map { it.type }.toSet()
        val needsLocation = RuleType.Wifi in types || RuleType.Location in types
        val missing = mutableListOf<String>()
        val what = mutableListOf<String>()
        if (needsLocation && !phone.fineLocation) {
            missing += listOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)
            what += "precise location (for Wi-Fi and place rules)"
        }
        if (RuleType.Bluetooth in types && !phone.bluetooth) {
            missing += Manifest.permission.BLUETOOTH_CONNECT
            what += "nearby devices (for Bluetooth rules)"
        }
        if (RuleType.Calendar in types && !phone.calendar) {
            missing += Manifest.permission.READ_CALENDAR
            what += "calendar (for class rules)"
        }
        return when {
            missing.isNotEmpty() -> HomeBanner("Your modes need ${what.joinToString(", ")}. Tap to allow.", urgent = false) { askPermissions(missing) }
            needsLocation && !phone.locationOn -> HomeBanner("Location is off, so Wi-Fi and place mode rules can't match. Tap to turn it on.", urgent = false) {
                context.startSafely(Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS))
            }
            else -> null
        }
    }
}
