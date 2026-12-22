package dev.landen.env.gmail

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.util.Log
import com.google.android.gms.auth.api.identity.AuthorizationRequest
import com.google.android.gms.auth.api.identity.AuthorizationResult
import com.google.android.gms.auth.api.identity.Identity
import com.google.android.gms.common.api.ApiException
import com.google.android.gms.common.api.Scope
import com.google.android.gms.tasks.Task
import dev.landen.env.core.SettingsStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.security.MessageDigest
import kotlin.coroutines.resume

/** One unread email, kept in memory only (never saved, never logged). */
data class MailItem(val id: String, val from: String, val subject: String, val time: Long, val snippet: String = "", val body: String = "")

data class GmailState(
    /** Turned on in Setup and signed in once. */
    val on: Boolean = false,
    val email: String? = null,
    val loading: Boolean = false,
    val items: List<MailItem> = emptyList(),
    val unread: Int = 0,
    /** More unread than [items] shows. */
    val more: Boolean = false,
    /** Google wants you to sign in again (Setup → Personal Gmail → Reconnect). */
    val needsReconnect: Boolean = false,
    val error: String? = null,
    val updatedAt: Long = 0,
)

/** What happened when we asked Google for access. */
sealed interface GmailAuth {
    data class Token(val token: String) : GmailAuth
    /** Google needs to show its own consent screen first. */
    data class NeedsYou(val intent: PendingIntent) : GmailAuth
    data class Failed(val why: String) : GmailAuth
}

/**
 * Your personal Gmail's unread inbox, read-only, for the Feed. Uses Google's own sign-in sheet
 * (Play services) with the gmail.readonly scope, then Gmail's REST API. Nothing is written to disk
 * except the address you connected, so turning it off leaves nothing behind.
 *
 * Needs a Google Cloud project with an Android OAuth client for this app (see Setup). Without that,
 * Google answers "developer error" and the Feed just doesn't show a Gmail section.
 */
class GmailClient(context: Context, private val settings: SettingsStore, private val scope: CoroutineScope) {
    private val app = context.applicationContext
    private val mutex = Mutex()

    private val _state = MutableStateFlow(GmailState(on = settings.current.gmailOn, email = settings.current.gmailEmail))
    val state: StateFlow<GmailState> = _state.asStateFlow()

    /** M14: each unread email seen for the first time this run goes to calendar ideas (subject and the message's text). */
    var onNewMail: (MailItem) -> Unit = {}
    private val seen = HashSet<String>()

    private val request: AuthorizationRequest
        get() = AuthorizationRequest.builder().setRequestedScopes(listOf(Scope(SCOPE))).build()

    /** Asks for access. From an Activity, so Google's sheet can show if it's needed. */
    suspend fun authorize(context: Context): GmailAuth = runCatching {
        val result = Identity.getAuthorizationClient(context).authorize(request).await()
        result.toAuth()
    }.getOrElse { failure(it) }

    /** After Google's sheet comes back. */
    fun finish(context: Context, data: Intent?): GmailAuth = runCatching {
        Identity.getAuthorizationClient(context).getAuthorizationResultFromIntent(data).toAuth()
    }.getOrElse { failure(it) }

    /** Saves the account (only its address) and loads the inbox. */
    fun connected(token: String) {
        scope.launch {
            val email = withContext(Dispatchers.IO) {
                runCatching { JSONObject(get("users/me/profile", token)).optString("emailAddress").ifBlank { null } }.getOrNull()
            }
            settings.update { it.copy(gmailOn = true, gmailEmail = email) }
            _state.update { it.copy(on = true, email = email, needsReconnect = false, error = null) }
            load(token)
        }
    }

    /**
     * M14: a Gmail notification just arrived, so look at the inbox now (if it's connected) instead
     * of waiting for the Feed to open. Nothing polls; this only runs when Gmail itself notifies.
     */
    fun onGmailNotification() {
        if (!settings.current.gmailOn) return
        refresh(maxAgeMs = 15_000L)
    }

    fun disconnect() {
        seen.clear()
        settings.update { it.copy(gmailOn = false, gmailEmail = null) }
        _state.value = GmailState()
    }

    /** Reloads the inbox if it's on and the last load is older than [maxAgeMs]. Silent: no sheets. */
    fun refresh(maxAgeMs: Long = 2 * 60_000L) {
        val s = _state.value
        if (!settings.current.gmailOn || s.loading) return
        if (System.currentTimeMillis() - s.updatedAt < maxAgeMs && s.error == null && !s.needsReconnect) return
        scope.launch {
            when (val auth = authorize(app)) {
                is GmailAuth.Token -> load(auth.token)
                is GmailAuth.NeedsYou -> _state.update { it.copy(needsReconnect = true, loading = false) }
                is GmailAuth.Failed -> _state.update { it.copy(error = auth.why, loading = false, updatedAt = System.currentTimeMillis()) }
            }
        }
    }

    private suspend fun load(token: String) = mutex.withLock {
        _state.update { it.copy(loading = true) }
        val result = withContext(Dispatchers.IO) {
            runCatching {
                val q = URLEncoder.encode("is:unread in:inbox category:primary", "UTF-8")
                val list = JSONObject(get("users/me/messages?maxResults=$MAX&q=$q", token))
                val ids = list.optJSONArray("messages")?.let { a -> (0 until a.length()).map { a.getJSONObject(it).getString("id") } }.orEmpty()
                val items = ids.mapNotNull { id ->
                    runCatching {
                        val m = JSONObject(get("users/me/messages/$id?format=metadata&metadataHeaders=From&metadataHeaders=Subject", token))
                        val headers = m.optJSONObject("payload")?.optJSONArray("headers")
                        var from = ""
                        var subject = ""
                        if (headers != null) for (i in 0 until headers.length()) {
                            val h = headers.getJSONObject(i)
                            when (h.optString("name").lowercase()) {
                                "from" -> from = displayName(h.optString("value"))
                                "subject" -> subject = h.optString("value")
                            }
                        }
                        val snippet = android.text.Html.fromHtml(m.optString("snippet"), android.text.Html.FROM_HTML_MODE_LEGACY).toString()
                        MailItem(id, from.ifBlank { "Unknown sender" }, subject.ifBlank { "(no subject)" }, m.optString("internalDate").toLongOrNull() ?: 0L, snippet)
                    }.getOrNull()
                }
                Triple(items, list.optInt("resultSizeEstimate", items.size), list.has("nextPageToken"))
            }
        }
        result.onSuccess { (items, estimate, more) ->
            val fresh = items.filter { seen.add(it.id) }
            if (fresh.isNotEmpty()) {
                // The whole message, not just Gmail's 200-character preview, so a date at the bottom is still found.
                val full = withContext(Dispatchers.IO) {
                    fresh.map { m -> runCatching { m.copy(body = MailBody.text(get("users/me/messages/${m.id}?format=full", token))) }.getOrDefault(m) }
                }
                full.forEach { m -> runCatching { onNewMail(m) } }
            }
            _state.update {
                it.copy(loading = false, items = items, unread = maxOf(estimate, items.size), more = more, error = null, needsReconnect = false, updatedAt = System.currentTimeMillis())
            }
        }.onFailure { e ->
            Log.w(TAG, "inbox load failed: ${e.javaClass.simpleName}")
            val why = (e as? HttpError)?.let { err ->
                when (err.code) {
                    401 -> null.also { _state.update { s -> s.copy(needsReconnect = true) } }
                    403 -> "Gmail refused. Check the Gmail API is turned on in your Google Cloud project."
                    else -> "Gmail answered ${err.code}. Pull down later to try again."
                }
            } ?: if (e is HttpError) null else "Couldn't reach Gmail. Check your connection."
            _state.update { it.copy(loading = false, error = why, updatedAt = System.currentTimeMillis()) }
        }
    }

    private class HttpError(val code: Int) : Exception("HTTP $code")

    private fun get(path: String, token: String): String {
        val conn = URL("$BASE/$path").openConnection() as HttpURLConnection
        conn.connectTimeout = 10_000
        conn.readTimeout = 15_000
        conn.setRequestProperty("Authorization", "Bearer $token")
        conn.setRequestProperty("Accept", "application/json")
        try {
            val code = conn.responseCode
            if (code !in 200..299) throw HttpError(code)
            return conn.inputStream.bufferedReader().use { it.readText() }
        } finally {
            conn.disconnect()
        }
    }

    private fun AuthorizationResult.toAuth(): GmailAuth {
        val pending = pendingIntent
        return when {
            hasResolution() && pending != null -> GmailAuth.NeedsYou(pending)
            accessToken != null -> GmailAuth.Token(accessToken!!)
            else -> GmailAuth.Failed("Google didn't give access. Try again.")
        }
    }

    private fun failure(e: Throwable): GmailAuth.Failed {
        val code = (e as? ApiException)?.statusCode
        Log.w(TAG, "authorize failed: ${e.javaClass.simpleName} $code")
        return GmailAuth.Failed(
            when (code) {
                10 -> "Google doesn't know this app yet. Add an Android OAuth client with package ${app.packageName} and the SHA-1 shown in Setup, then try again."
                7 -> "No internet connection."
                12501, 16 -> "Sign-in was cancelled."
                else -> "Google sign-in didn't work${if (code != null) " (code $code)" else ""}. Check the steps in Setup."
            },
        )
    }

    /** The SHA-1 of this build's signing key, which the Google Cloud OAuth client needs. */
    fun signingSha1(): String? = runCatching {
        val info = app.packageManager.getPackageInfo(app.packageName, PackageManager.GET_SIGNING_CERTIFICATES)
        val cert = info.signingInfo?.apkContentsSigners?.firstOrNull() ?: return null
        MessageDigest.getInstance("SHA-1").digest(cert.toByteArray()).joinToString(":") { "%02X".format(it) }
    }.getOrNull()

    val packageName: String get() = app.packageName

    companion object {
        private const val TAG = "EnvGmail"
        private const val SCOPE = "https://www.googleapis.com/auth/gmail.readonly"
        private const val BASE = "https://gmail.googleapis.com/gmail/v1"
        private const val MAX = 6
        const val GMAIL_PACKAGE = "com.google.android.gm"

        /** "Ana Ruiz <ana@x.com>" → "Ana Ruiz"; "ana@x.com" stays. */
        fun displayName(header: String): String {
            val name = header.substringBefore('<').trim().trim('"').trim()
            return name.ifBlank { header.substringAfter('<').substringBefore('>').trim() }
        }
    }
}

private suspend fun <T> Task<T>.await(): T = suspendCancellableCoroutine { cont ->
    addOnSuccessListener { cont.resume(it) }
    addOnFailureListener { cont.resumeWith(Result.failure(it)) }
    addOnCanceledListener { cont.cancel() }
}
