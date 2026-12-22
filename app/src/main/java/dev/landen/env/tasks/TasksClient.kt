package dev.landen.env.tasks

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.util.Log
import com.google.android.gms.auth.api.identity.AuthorizationRequest
import com.google.android.gms.auth.api.identity.AuthorizationResult
import com.google.android.gms.auth.api.identity.Identity
import com.google.android.gms.common.api.ApiException
import com.google.android.gms.common.api.Scope
import com.google.android.gms.tasks.Task
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import kotlin.coroutines.resume

sealed interface TasksAuth {
    data class Token(val token: String) : TasksAuth
    /** Google needs to show its consent screen (from Setup). */
    data class NeedsYou(val intent: PendingIntent) : TasksAuth
    data class Failed(val why: String) : TasksAuth
}

class TasksHttpError(val code: Int) : Exception("HTTP $code")

/**
 * Google Tasks REST, with only the tasks scope (no Gmail, no Drive). Uses Google's own sign-in sheet
 * through Play services, like personal Gmail; tokens stay with Play services, never on disk here.
 * All calls go to tasks.googleapis.com over HTTPS; nothing is logged but the error type and code.
 */
class TasksClient(context: Context) {
    private val app = context.applicationContext

    private val request: AuthorizationRequest
        get() = AuthorizationRequest.builder().setRequestedScopes(listOf(Scope(SCOPE))).build()

    /** From an Activity, so Google's sheet can show. From the background it only succeeds silently. */
    suspend fun authorize(context: Context = app): TasksAuth = runCatching {
        Identity.getAuthorizationClient(context).authorize(request).await().toAuth()
    }.getOrElse { failure(it) }

    fun finish(context: Context, data: Intent?): TasksAuth = runCatching {
        Identity.getAuthorizationClient(context).getAuthorizationResultFromIntent(data).toAuth()
    }.getOrElse { failure(it) }

    /** Finds your "Phone Env" list, or makes it. Returns its id. */
    suspend fun ensureList(token: String, title: String = LIST_TITLE): String = io {
        var page: String? = null
        do {
            val o = JSONObject(call("GET", "users/@me/lists?maxResults=100" + (page?.let { "&pageToken=" + enc(it) } ?: ""), token))
            val items = o.optJSONArray("items") ?: JSONArray()
            for (i in 0 until items.length()) {
                val l = items.getJSONObject(i)
                if (l.optString("title").equals(title, ignoreCase = true)) return@io l.getString("id")
            }
            page = o.optString("nextPageToken").ifBlank { null }
        } while (page != null)
        JSONObject(call("POST", "users/@me/lists", token, JSONObject().put("title", title))).getString("id")
    }

    /** True when the list still exists. */
    suspend fun listExists(token: String, listId: String): Boolean = io {
        try { call("GET", "users/@me/lists/${enc(listId)}", token); true } catch (e: TasksHttpError) { if (e.code == 404) false else throw e }
    }

    /** Every task in the list, done ones included. */
    suspend fun all(token: String, listId: String): List<RemoteTask> = io {
        val out = mutableListOf<RemoteTask>()
        var page: String? = null
        var pages = 0
        do {
            val q = "lists/${enc(listId)}/tasks?maxResults=100&showCompleted=true&showHidden=true&showDeleted=false" + (page?.let { "&pageToken=" + enc(it) } ?: "")
            val o = JSONObject(call("GET", q, token))
            val items = o.optJSONArray("items") ?: JSONArray()
            for (i in 0 until items.length()) out += parse(items.getJSONObject(i))
            page = o.optString("nextPageToken").ifBlank { null }
        } while (page != null && ++pages < 20)
        out
    }

    suspend fun create(token: String, listId: String, body: TaskBody): RemoteTask = io {
        parse(JSONObject(call("POST", "lists/${enc(listId)}/tasks", token, json(body))))
    }

    suspend fun patch(token: String, listId: String, taskId: String, body: TaskBody): RemoteTask = io {
        parse(JSONObject(call("PATCH", "lists/${enc(listId)}/tasks/${enc(taskId)}", token, json(body, patch = true))))
    }

    /** Deleting one that's already gone counts as done. */
    suspend fun delete(token: String, listId: String, taskId: String) = io {
        try { call("DELETE", "lists/${enc(listId)}/tasks/${enc(taskId)}", token) } catch (e: TasksHttpError) { if (e.code != 404) throw e }
        Unit
    }

    private fun json(b: TaskBody, patch: Boolean = false): JSONObject = JSONObject().apply {
        put("title", b.title)
        if (b.notes != null) put("notes", b.notes) else if (patch) put("notes", JSONObject.NULL)
        if (b.due != null) put("due", b.due) else if (patch) put("due", JSONObject.NULL)
        put("status", if (b.completed) "completed" else "needsAction")
        if (!b.completed && patch) put("completed", JSONObject.NULL)
    }

    private fun parse(o: JSONObject) = RemoteTask(
        id = o.getString("id"),
        title = o.optString("title"),
        due = TasksMerge.parseDue(o.optString("due").ifBlank { null }),
        completed = o.optString("status") == "completed",
        updated = TasksMerge.parseTime(o.optString("updated").ifBlank { null }),
        deleted = o.optBoolean("deleted", false),
    )

    private fun call(method: String, path: String, token: String, body: JSONObject? = null): String {
        val conn = URL("$BASE/$path").openConnection() as HttpURLConnection
        conn.connectTimeout = 10_000
        conn.readTimeout = 15_000
        // HttpURLConnection has no PATCH; Google accepts the override header.
        if (method == "PATCH") {
            conn.requestMethod = "POST"
            conn.setRequestProperty("X-HTTP-Method-Override", "PATCH")
        } else {
            conn.requestMethod = method
        }
        conn.setRequestProperty("Authorization", "Bearer $token")
        conn.setRequestProperty("Accept", "application/json")
        try {
            if (body != null) {
                conn.doOutput = true
                conn.setRequestProperty("Content-Type", "application/json; charset=utf-8")
                conn.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
            }
            val code = conn.responseCode
            if (code !in 200..299) throw TasksHttpError(code)
            return if (code == 204) "" else conn.inputStream.bufferedReader().use { it.readText() }
        } finally {
            conn.disconnect()
        }
    }

    private suspend fun <T> io(block: suspend () -> T): T = withContext(Dispatchers.IO) { block() }
    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8")

    private fun AuthorizationResult.toAuth(): TasksAuth {
        val pending = pendingIntent
        return when {
            hasResolution() && pending != null -> TasksAuth.NeedsYou(pending)
            accessToken != null -> TasksAuth.Token(accessToken!!)
            else -> TasksAuth.Failed("Google didn't give access. Try again.")
        }
    }

    private fun failure(e: Throwable): TasksAuth.Failed {
        val code = (e as? ApiException)?.statusCode
        Log.w(TAG, "authorize failed: ${e.javaClass.simpleName} $code")
        return TasksAuth.Failed(
            when (code) {
                10 -> "Google doesn't know this app yet. Add the Android OAuth client with the package and SHA-1 shown here, then try again."
                7 -> "No internet connection."
                12501, 16 -> "Sign-in was cancelled."
                else -> "Google sign-in didn't work${if (code != null) " (code $code)" else ""}. Check the steps above."
            },
        )
    }

    companion object {
        private const val TAG = "EnvTasks"
        const val SCOPE = "https://www.googleapis.com/auth/tasks"
        private const val BASE = "https://tasks.googleapis.com/tasks/v1"
        const val LIST_TITLE = "Phone Env"
    }
}

private suspend fun <T> Task<T>.await(): T = suspendCancellableCoroutine { cont ->
    addOnSuccessListener { cont.resume(it) }
    addOnFailureListener { cont.resumeWith(Result.failure(it)) }
    addOnCanceledListener { cont.cancel() }
}
