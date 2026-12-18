package dev.landen.env.home

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.LauncherActivityInfo
import android.content.pm.LauncherApps
import android.graphics.Rect
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.Process
import android.os.UserHandle
import android.os.UserManager
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * Reads launchable apps from LauncherApps (all profiles, so a work profile shows up too)
 * and reloads whenever something is installed, removed or updated.
 * Failures are caught: worst case the list is empty, Home still opens.
 */
class LauncherAppRepository(
    private val context: Context,
    private val scope: CoroutineScope,
    /** Settings → Private Space apps. Read on every reload. */
    private val showPrivate: () -> Boolean = { true },
) : AppSource {

    /** Android 15's Private Space, as this launcher sees it. */
    data class PrivateSpace(val exists: Boolean = false, val locked: Boolean = false)

    private val _privateSpace = MutableStateFlow(PrivateSpace())
    val privateSpace: StateFlow<PrivateSpace> = _privateSpace.asStateFlow()

    @Volatile
    private var privateUser: UserHandle? = null

    private val profileReceiver = object : BroadcastReceiver() {
        override fun onReceive(c: Context?, intent: Intent?) = scheduleReload(changed = true)
    }

    private val launcherApps = context.getSystemService(LauncherApps::class.java)
    private val userManager = context.getSystemService(UserManager::class.java)

    private val _apps = MutableStateFlow<List<AppEntry>>(emptyList())
    override val apps: StateFlow<List<AppEntry>> = _apps.asStateFlow()

    @Volatile
    private var infoByKey: Map<String, LauncherActivityInfo> = emptyMap()

    /** Called after a reload triggered by a package change (used to drop stale icons). */
    @Volatile
    var onAppsChanged: (() -> Unit)? = null

    private var reloadJob: Job? = null

    private val callback = object : LauncherApps.Callback() {
        override fun onPackageRemoved(packageName: String?, user: UserHandle?) = scheduleReload(changed = true)
        override fun onPackageAdded(packageName: String?, user: UserHandle?) = scheduleReload(changed = true)
        override fun onPackageChanged(packageName: String?, user: UserHandle?) = scheduleReload(changed = true)
        override fun onPackagesAvailable(packageNames: Array<out String>?, user: UserHandle?, replacing: Boolean) =
            scheduleReload(changed = true)
        override fun onPackagesUnavailable(packageNames: Array<out String>?, user: UserHandle?, replacing: Boolean) =
            scheduleReload(changed = true)
    }

    fun start() {
        runCatching { launcherApps.registerCallback(callback, Handler(Looper.getMainLooper())) }
            .onFailure { Log.w(TAG, "registerCallback failed", it) }
        // Private Space (and a work profile) locking or unlocking.
        runCatching {
            val filter = IntentFilter().apply {
                addAction(Intent.ACTION_PROFILE_AVAILABLE)
                addAction(Intent.ACTION_PROFILE_UNAVAILABLE)
                addAction(Intent.ACTION_MANAGED_PROFILE_AVAILABLE)
                addAction(Intent.ACTION_MANAGED_PROFILE_UNAVAILABLE)
            }
            context.registerReceiver(profileReceiver, filter, Context.RECEIVER_NOT_EXPORTED)
        }.onFailure { Log.w(TAG, "profile receiver failed", it) }
        scheduleReload(changed = false, delayMs = 0)
    }

    /** Reload now, for example after the Private Space setting changes. */
    fun refresh() = scheduleReload(changed = false, delayMs = 0)

    /** Asks Android to unlock Private Space (it shows its own lock screen). False if it can't. */
    fun unlockPrivateSpace(): Boolean {
        val user = privateUser ?: return false
        return runCatching { userManager.requestQuietModeEnabled(false, user); true }.getOrDefault(false)
    }

    fun lockPrivateSpace(): Boolean {
        val user = privateUser ?: return false
        return runCatching { userManager.requestQuietModeEnabled(true, user); true }.getOrDefault(false)
    }

    private fun isPrivateProfile(user: UserHandle): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.VANILLA_ICE_CREAM) return false
        return runCatching {
            launcherApps.getLauncherUserInfo(user)?.userType == UserManager.USER_TYPE_PROFILE_PRIVATE
        }.getOrDefault(false)
    }

    @Synchronized
    private fun scheduleReload(changed: Boolean, delayMs: Long = 250) {
        reloadJob?.cancel()
        reloadJob = scope.launch(Dispatchers.IO) {
            delay(delayMs) // installs fire several callbacks in a row; reload once
            reload()
            if (changed) onAppsChanged?.invoke()
        }
    }

    private fun reload() {
        runCatching {
            val me = Process.myUserHandle()
            val map = LinkedHashMap<String, LauncherActivityInfo>()
            val list = ArrayList<AppEntry>()
            var private: UserHandle? = null
            var privateLocked = false
            for (user in launcherApps.profiles) {
                val isPrivate = user != me && isPrivateProfile(user)
                if (isPrivate) {
                    private = user
                    privateLocked = runCatching { userManager.isQuietModeEnabled(user) }.getOrDefault(true)
                    // Locked: nothing to show. Hidden in settings: skip it too.
                    if (privateLocked || !showPrivate()) continue
                }
                val serial = userManager.getSerialNumberForUser(user)
                for (info in launcherApps.getActivityList(null, user)) {
                    val key = AppKey.of(info.componentName.flattenToString(), serial)
                    map[key] = info
                    list += AppEntry(
                        key = key,
                        label = info.label?.toString().orEmpty().ifBlank { info.componentName.packageName },
                        packageName = info.componentName.packageName,
                        isWorkProfile = user != me && !isPrivate,
                        isPrivate = isPrivate,
                    )
                }
            }
            privateUser = private
            _privateSpace.value = PrivateSpace(exists = private != null, locked = privateLocked)
            list.sortWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.label })
            infoByKey = map
            _apps.value = list
        }.onFailure { Log.w(TAG, "app list reload failed", it) }
    }

    fun info(key: String): LauncherActivityInfo? = infoByKey[key]

    /** Opens the app normally, so app blockers like Lock Party still see and block it. */
    fun launch(key: String, sourceBounds: Rect? = null): Boolean {
        val info = infoByKey[key] ?: return false
        return runCatching {
            launcherApps.startMainActivity(info.componentName, info.user, sourceBounds, null)
            true
        }.getOrElse {
            Log.w(TAG, "launch failed for ${info.componentName.packageName}", it)
            false
        }
    }

    fun openAppInfo(key: String) {
        val info = infoByKey[key] ?: return
        runCatching { launcherApps.startAppDetailsActivity(info.componentName, info.user, null, null) }
            .onFailure { Log.w(TAG, "app info failed", it) }
    }

    private companion object {
        const val TAG = "EnvApps"
    }
}
