package dev.landen.env.gmail

import android.content.Context
import android.util.Log
import dev.landen.env.core.SettingsStore
import dev.landen.env.google.GoogleAccess
import dev.landen.env.google.GoogleAuth
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/** One unread email. Never logged; what the Feed keeps of it goes through the same path as a notification. */
data class MailItem(val id: String, val from: String, val subject: String, val time: Long, val snippet: String = "", val body: String = "", /** The conversation it's in. */ val thread: String = id)

data class GmailState(
    /** Turned on in Settings and signed in once. */
    val on: Boolean = false,
    val email: String? = null,
    val loading: Boolean = false,
    /** Google wants you to sign in again (Settings → Accounts and AI → Gmail). */
    val needsReconnect: Boolean = false,
    val error: String? = null,
    /** [error] won't go away by itself (Google refuses), so the Feed says so. Being offline isn't worth a card. */
    val stuck: Boolean = false,
    val updatedAt: Long = 0,
)

/**
 * Your personal Gmail's unread inbox, read-only: each email becomes a card in the Feed like any
 * notification ([MailCards]). Uses Google's own sign-in sheet (Play services) with the gmail.readonly
 * scope, then Gmail's REST API. Each email is fetched once; after that a look at the inbox is one
 * small request. Turning it off takes its cards out of the Feed.
 *
 * Needs a Google Cloud project with an Android OAuth client for this app (Settings shows the steps). Without that,
 * Google answers "developer error" and the Feed just doesn't show a Gmail section.
 */
class GmailClient(context: Context, private val settings: SettingsStore, private val scope: CoroutineScope) {
    private val app = context.applicationContext
    private val mutex = Mutex()

    private val _state = MutableStateFlow(GmailState(on = settings.current.gmailOn, email = settings.current.gmailEmail))
    val state: StateFlow<GmailState> = _state.asStateFlow()

    /** Each unread email seen for the first time: onto a card, and to calendar ideas. Oldest first. */
    var onNewMail: suspend (MailItem) -> Unit = {}
    /** True for an email that was seen before this app last started. */
    var isKnown: suspend (id: String) -> Boolean = { false }
    /** The conversations that still have unread mail in them. Only told when that's all of them. */
    var onUnread: suspend (threads: Set<String>) -> Unit = {}
    /** Gmail was disconnected: its cards go. */
    var onForget: suspend () -> Unit = {}
    private val seen = HashSet<String>()

    val access = GoogleAccess(app, SCOPE)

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
     * A Gmail notification just arrived, so look at the inbox now (if it's connected) instead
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
        scope.launch { mutex.withLock { runCatching { onForget() } } }
    }

    /** Reloads the inbox if it's on and the last load is older than [maxAgeMs]. Silent: no sheets. */
    fun refresh(maxAgeMs: Long = 2 * 60_000L) {
        val s = _state.value
        if (!settings.current.gmailOn || s.loading) return
        if (System.currentTimeMillis() - s.updatedAt < maxAgeMs && s.error == null && !s.needsReconnect) return
        scope.launch {
            when (val auth = access.authorize()) {
                is GoogleAuth.Token -> load(auth.token)
                is GoogleAuth.NeedsYou -> _state.update { it.copy(needsReconnect = true, loading = false) }
                is GoogleAuth.Failed -> _state.update { it.copy(error = auth.why, stuck = false, loading = false, updatedAt = System.currentTimeMillis()) }
            }
        }
    }

    private suspend fun load(token: String) = mutex.withLock {
        // Disconnected while this was waiting its turn.
        if (!settings.current.gmailOn) return@withLock
        _state.update { it.copy(loading = true) }
        val result = withContext(Dispatchers.IO) {
            runCatching {
                val q = URLEncoder.encode("is:unread in:inbox category:primary newer_than:${DAYS}d", "UTF-8")
                val list = JSONObject(get("users/me/messages?maxResults=$MOST_LISTED&q=$q", token))
                val unread = list.optJSONArray("messages")?.let { a -> (0 until a.length()).map { a.getJSONObject(it) } }.orEmpty()
                val fresh = unread.map { it.getString("id") }.filter { it !in seen && !isKnown(it) }.take(MOST_NEW)
                // The whole message, not just Gmail's 200-character preview, so a date at the bottom is still found.
                val mails = fresh.mapNotNull { id -> runCatching { MailBody.mail(get("users/me/messages/$id?format=full", token)) }.getOrNull() }
                for (m in mails.sortedBy { it.time }) if (runCatching { onNewMail(m) }.isSuccess) seen += m.id
                if (!list.has("nextPageToken")) runCatching { onUnread(unread.map { it.optString("threadId") }.toSet()) }
            }
        }
        result.onSuccess {
            _state.update { it.copy(loading = false, error = null, stuck = false, needsReconnect = false, updatedAt = System.currentTimeMillis()) }
        }.onFailure { e ->
            Log.w(TAG, "inbox load failed: ${e.javaClass.simpleName}")
            val code = (e as? HttpError)?.code
            val why = when (code) {
                null -> "Couldn't reach Gmail. Check your connection."
                401 -> null
                403 -> "Gmail refused. Check the Gmail API is turned on in your Google Cloud project."
                else -> "Gmail answered $code. It tries again the next time you open the Feed."
            }
            _state.update { it.copy(loading = false, error = why, stuck = code == 403, needsReconnect = it.needsReconnect || code == 401, updatedAt = System.currentTimeMillis()) }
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

    companion object {
        private const val TAG = "EnvGmail"
        private const val SCOPE = "https://www.googleapis.com/auth/gmail.readonly"
        private const val BASE = "https://gmail.googleapis.com/gmail/v1"
        /** An unread email older than this isn't news. */
        private const val DAYS = 7
        private const val MOST_LISTED = 100
        private const val MOST_NEW = 25
        const val GMAIL_PACKAGE = "com.google.android.gm"

        /** "Ana Ruiz <ana@x.com>" → "Ana Ruiz"; "ana@x.com" stays. */
        fun displayName(header: String): String {
            val name = header.substringBefore('<').trim().trim('"').trim()
            return name.ifBlank { header.substringAfter('<').substringBefore('>').trim() }
        }
    }
}
