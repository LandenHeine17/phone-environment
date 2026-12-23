package dev.landen.env.rooms

import android.app.Activity
import android.appwidget.AppWidgetHost
import android.appwidget.AppWidgetHostView
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProviderInfo
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.util.SizeF
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlin.math.ceil

/**
 * Android widgets for the Apps room and the Notes room (Keep's). Phone Env is their host: it asks Android for a widget id, gets
 * your OK to show that app's widget (Android's own "Allow" dialog, once per app or for good), runs
 * the widget's setup screen if it has one, then the grid places it.
 */
class Widgets(context: Context, /** Keep's widget in the Notes room: not on the grid, but in use. */ private val notesWidget: () -> Int = { 0 }) {
    private val app = context.applicationContext
    val manager: AppWidgetManager = AppWidgetManager.getInstance(app)
    val host: AppWidgetHost = AppWidgetHost(app, HOST_ID)

    /** A widget on its way in: waiting for Android's Allow dialog or its own setup screen. */
    data class Pending(val id: Int, val info: AppWidgetProviderInfo, val needsBind: Boolean, val spot: Spot)

    /** Which room asked for the widget. */
    enum class Spot { Apps, Notes }

    data class Ready(val id: Int, val info: AppWidgetProviderInfo, val spot: Spot)

    private val _pending = MutableStateFlow<Pending?>(null)
    val pending: StateFlow<Pending?> = _pending.asStateFlow()

    /** A widget that's ready to be placed (the room that asked takes it and clears this). */
    private val _ready = MutableStateFlow<Ready?>(null)
    val ready: StateFlow<Ready?> = _ready.asStateFlow()

    fun start() { runCatching { host.startListening() } }

    fun stop() { runCatching { host.stopListening() } }

    /** Every widget your apps offer, by app then name. */
    fun providers(context: Context): List<AppWidgetProviderInfo> = runCatching {
        manager.installedProviders.sortedWith(compareBy({ appLabel(context, it).lowercase() }, { it.loadLabel(context.packageManager).lowercase() }))
    }.getOrDefault(emptyList())

    fun appLabel(context: Context, info: AppWidgetProviderInfo): String = runCatching {
        val pm = context.packageManager
        pm.getApplicationLabel(pm.getApplicationInfo(info.provider.packageName, 0)).toString()
    }.getOrDefault(info.provider.packageName)

    fun info(id: Int): AppWidgetProviderInfo? = runCatching { manager.getAppWidgetInfo(id) }.getOrNull()

    /** Step 1: you picked a widget. Binds it if Android already allows this; otherwise the room shows Android's Allow dialog. */
    fun pick(activity: Activity, info: AppWidgetProviderInfo, spot: Spot = Spot.Apps) {
        cancelPending()
        val id = runCatching { host.allocateAppWidgetId() }.getOrNull() ?: return
        val bound = runCatching { manager.bindAppWidgetIdIfAllowed(id, info.profile, info.provider, null) }.getOrDefault(false)
        if (bound) configureOrPlace(activity, id, info, spot) else _pending.value = Pending(id, info, needsBind = true, spot)
    }

    /** Android's Allow dialog, for the room to launch. */
    fun bindIntent(p: Pending): Intent = Intent(AppWidgetManager.ACTION_APPWIDGET_BIND)
        .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, p.id)
        .putExtra(AppWidgetManager.EXTRA_APPWIDGET_PROVIDER, p.info.provider)
        .putExtra(AppWidgetManager.EXTRA_APPWIDGET_PROVIDER_PROFILE, p.info.profile)

    /** Step 2: the Allow dialog came back. */
    fun onBindResult(activity: Activity, ok: Boolean) {
        val p = _pending.value ?: return
        if (ok) configureOrPlace(activity, p.id, p.info, p.spot) else cancelPending()
    }

    private fun configureOrPlace(activity: Activity, id: Int, info: AppWidgetProviderInfo, spot: Spot) {
        val optional = info.widgetFeatures and AppWidgetProviderInfo.WIDGET_FEATURE_CONFIGURATION_OPTIONAL != 0
        if (info.configure != null && !optional) {
            _pending.value = Pending(id, info, needsBind = false, spot)
            val started = runCatching { host.startAppWidgetConfigureActivityForResult(activity, id, 0, REQUEST_CONFIGURE, null) }.isSuccess
            if (!started) place(id, info, spot)
        } else {
            place(id, info, spot)
        }
    }

    /** Step 3 (only for widgets with a setup screen): MainActivity hands the result here. */
    fun onConfigureResult(ok: Boolean) {
        val p = _pending.value ?: return
        if (ok) place(p.id, p.info, p.spot) else cancelPending()
    }

    private fun place(id: Int, info: AppWidgetProviderInfo, spot: Spot) {
        _pending.value = null
        _ready.value = Ready(id, info, spot)
    }

    fun takeReady() { _ready.value = null }

    fun cancelPending() {
        val p = _pending.value ?: return
        _pending.value = null
        delete(p.id)
    }

    fun delete(id: Int) { runCatching { host.deleteAppWidgetId(id) } }

    /** Gives back widget ids the grid no longer uses (a cancelled add, a widget you removed). */
    fun cleanup(keep: Set<Int>) {
        val busy = setOfNotNull(_pending.value?.id, _ready.value?.id, notesWidget().takeIf { it != 0 })
        runCatching { host.appWidgetIds }.getOrNull()?.forEach { if (it !in keep && it !in busy) delete(it) }
    }

    fun createView(context: Context, id: Int, info: AppWidgetProviderInfo): AppWidgetHostView =
        host.createView(context, id, info)

    companion object {
        const val HOST_ID = 4_721
        const val REQUEST_CONFIGURE = 4_722

        /** How many grid spots a new widget takes: its own suggestion, else its minimum size. */
        fun startSpan(info: AppWidgetProviderInfo, cellWidthPx: Float, cellHeightPx: Float): Pair<Int, Int> {
            val w = info.targetCellWidth.takeIf { it > 0 } ?: ceil(info.minWidth / cellWidthPx).toInt()
            val h = info.targetCellHeight.takeIf { it > 0 } ?: ceil(info.minHeight / cellHeightPx).toInt()
            return w.coerceIn(1, AppGrid.COLUMNS) to h.coerceIn(1, AppGrid.MAX_SPAN)
        }

        fun setSize(view: AppWidgetHostView, widthDp: Float, heightDp: Float) {
            runCatching { view.updateAppWidgetSize(Bundle(), listOf(SizeF(widthDp, heightDp))) }
        }
    }
}
