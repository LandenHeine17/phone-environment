package dev.landen.env.update

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.net.Uri
import android.provider.Settings
import android.util.Log
import androidx.core.content.edit
import dev.landen.env.BuildConfig
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.net.HttpURLConnection
import java.net.URL

sealed interface UpdateState {
    data object Idle : UpdateState
    data object Checking : UpdateState
    data object UpToDate : UpdateState
    data class Available(val release: ReleaseInfo) : UpdateState
    data class Downloading(val percent: Int) : UpdateState
    data object WaitingForConfirm : UpdateState
    data class Error(val message: String) : UpdateState
}

/**
 * Checks this repo's public GitHub releases and installs newer APKs through Android's installer.
 * The only network call it makes is a plain GET to GitHub; nothing from the phone is sent.
 * Never runs on Home's startup path.
 */
class UpdateManager(
    private val context: Context,
    private val scope: CoroutineScope,
) {
    private val _state = MutableStateFlow<UpdateState>(UpdateState.Idle)
    val state: StateFlow<UpdateState> = _state.asStateFlow()

    private val prefs = context.getSharedPreferences("updates", Context.MODE_PRIVATE)
    private var job: Job? = null

    private val busy: Boolean
        get() = job?.isActive == true ||
            _state.value is UpdateState.Downloading ||
            _state.value is UpdateState.WaitingForConfirm

    /** Quiet background check, at most every 6 hours. */
    fun checkIfDue() {
        val last = prefs.getLong(KEY_LAST_CHECK, 0L)
        if (System.currentTimeMillis() - last < CHECK_INTERVAL_MS) return
        check(silent = true, delayMs = 3_000)
    }

    fun check(silent: Boolean = false, delayMs: Long = 0) {
        if (busy) return
        job = scope.launch(Dispatchers.IO) {
            delay(delayMs)
            if (!silent) _state.value = UpdateState.Checking
            val result = runCatching { fetchLatest() }
            prefs.edit { putLong(KEY_LAST_CHECK, System.currentTimeMillis()) }
            _state.value = result.fold(
                onSuccess = { release ->
                    when {
                        release == null ->
                            if (silent) UpdateState.Idle
                            else UpdateState.Error("No release found for this build. Is the repo public?")
                        UpdateLogic.isNewer(release.versionCode, BuildConfig.VERSION_CODE) -> UpdateState.Available(release)
                        silent -> UpdateState.Idle
                        else -> UpdateState.UpToDate
                    }
                },
                onFailure = { e ->
                    Log.w(TAG, "update check failed: ${e.javaClass.simpleName}")
                    if (silent) UpdateState.Idle else UpdateState.Error("Couldn't reach GitHub")
                },
            )
        }
    }

    private fun fetchLatest(): ReleaseInfo? {
        val conn = open("https://api.github.com/repos/${BuildConfig.UPDATE_REPO}/releases/latest")
        conn.setRequestProperty("Accept", "application/vnd.github+json")
        try {
            if (conn.responseCode == HttpURLConnection.HTTP_NOT_FOUND) return null
            if (conn.responseCode !in 200..299) error("HTTP ${conn.responseCode}")
            val body = conn.inputStream.bufferedReader().use { it.readText() }
            return UpdateLogic.parseRelease(body, BuildConfig.UPDATE_ASSET_PREFIX)
        } finally {
            conn.disconnect()
        }
    }

    fun install(release: ReleaseInfo) {
        if (busy) return
        if (!context.packageManager.canRequestPackageInstalls()) {
            // One-time: Android needs you to allow this app to install updates.
            val intent = Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${context.packageName}"))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            runCatching { context.startActivity(intent) }
            _state.value = UpdateState.Error("Allow \"Install unknown apps\" for this app, then tap install again")
            return
        }
        start(release, withProfile = release.profile != null)
    }

    /** The install under way that came with a profile, so it can start over without if Android minds. */
    @Volatile private var withProfile: ReleaseInfo? = null

    private fun start(release: ReleaseInfo, withProfile: Boolean) {
        job = scope.launch(Dispatchers.IO) {
            val installer = context.packageManager.packageInstaller
            var sessionId = -1
            try {
                _state.value = UpdateState.Downloading(0)
                val profile = if (withProfile) release.profile?.let { runCatching { small(it) }.getOrNull() } else null
                val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
                    setAppPackageName(context.packageName)
                    if (release.asset.size > 0) setSize(release.asset.size)
                }
                sessionId = installer.createSession(params)
                installer.openSession(sessionId).use { session ->
                    val conn = open(release.asset.downloadUrl)
                    try {
                        val total = release.asset.size.takeIf { it > 0 } ?: conn.contentLengthLong
                        conn.inputStream.use { input ->
                            session.openWrite("base.apk", 0, total).use { out ->
                                val buffer = ByteArray(64 * 1024)
                                var written = 0L
                                var lastPercent = -1
                                while (true) {
                                    val n = input.read(buffer)
                                    if (n < 0) break
                                    out.write(buffer, 0, n)
                                    written += n
                                    if (total > 0) {
                                        val percent = (written * 100 / total).toInt()
                                        if (percent != lastPercent) {
                                            lastPercent = percent
                                            _state.value = UpdateState.Downloading(percent)
                                        }
                                    }
                                }
                                session.fsync(out)
                            }
                        }
                    } finally {
                        conn.disconnect()
                    }
                    // Its name has to match the APK's.
                    if (profile != null) session.openWrite("base.dm", 0, profile.size.toLong()).use { it.write(profile); session.fsync(it) }
                    this@UpdateManager.withProfile = release.takeIf { profile != null }
                    val callback = Intent(context, InstallStatusReceiver::class.java)
                    val pending = PendingIntent.getBroadcast(
                        context,
                        sessionId,
                        callback,
                        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE,
                    )
                    _state.value = UpdateState.WaitingForConfirm
                    session.commit(pending.intentSender)
                }
            } catch (e: Exception) {
                Log.w(TAG, "update install failed: ${e.javaClass.simpleName}")
                if (sessionId != -1) runCatching { installer.abandonSession(sessionId) }
                _state.value = UpdateState.Error("Update failed, try again")
            }
        }
    }

    private fun small(asset: ReleaseAsset): ByteArray {
        val conn = open(asset.downloadUrl)
        try {
            return conn.inputStream.use { it.readBytes() }.also { check(it.size.toLong() == asset.size) }
        } finally {
            conn.disconnect()
        }
    }

    /** Called by [InstallStatusReceiver] with the installer's final answer. */
    fun onInstallResult(status: Int) {
        val again = withProfile
        withProfile = null
        if (again != null && status == PackageInstaller.STATUS_FAILURE_INVALID) return start(again, withProfile = false)
        _state.value = when (status) {
            PackageInstaller.STATUS_SUCCESS -> UpdateState.Idle
            PackageInstaller.STATUS_FAILURE_ABORTED -> UpdateState.Idle
            PackageInstaller.STATUS_FAILURE_CONFLICT,
            PackageInstaller.STATUS_FAILURE_INCOMPATIBLE ->
                UpdateState.Error("This APK is signed with a different key. Uninstall once, then install it from GitHub")
            else -> UpdateState.Error("Install didn't finish (code $status)")
        }
    }

    private fun open(url: String): HttpURLConnection =
        (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 10_000
            readTimeout = 30_000
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", "phone-environment-updater")
        }

    private companion object {
        const val TAG = "EnvUpdate"
        const val KEY_LAST_CHECK = "last_check"
        const val CHECK_INTERVAL_MS = 6 * 60 * 60 * 1000L
    }
}

/** Short status line for Home and the settings sheet. */
fun UpdateState.homeBanner(): String? = when (this) {
    is UpdateState.Available -> "Update ready (${release.tag}) · tap to install"
    is UpdateState.Downloading -> "Downloading update… $percent%"
    UpdateState.WaitingForConfirm -> "Confirm the update to finish"
    else -> null
}

fun UpdateState.settingsText(): String = when (this) {
    UpdateState.Idle -> ""
    UpdateState.Checking -> "Checking…"
    UpdateState.UpToDate -> "You're on the latest build"
    is UpdateState.Available -> "${release.tag} is ready to install"
    is UpdateState.Downloading -> "Downloading… $percent%"
    UpdateState.WaitingForConfirm -> "Confirm the install on screen"
    is UpdateState.Error -> message
}
