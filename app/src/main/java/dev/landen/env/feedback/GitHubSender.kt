package dev.landen.env.feedback

import android.content.Context
import android.util.Log
import androidx.core.content.edit
import dev.landen.env.immich.KeySafe
import dev.landen.env.immich.PhoneKeySafe
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.util.Base64

/**
 * Sends feedback notes and their pictures to the repo as one issue, with a key of yours. GitHub's own
 * "new issue" page can't be handed a picture, which is why this exists. Only ever runs when you press
 * Send. The pictures go on a branch of their own, so they never mix with the code.
 *
 * The key is locked with the phone's secure hardware, left out of backups and only sent to GitHub.
 */
class GitHubSender(
    context: Context,
    private val repo: String,
    private val safe: KeySafe = PhoneKeySafe("github"),
    private val api: String = "https://api.github.com",
) {
    private val prefs = context.getSharedPreferences("github", Context.MODE_PRIVATE)

    private val _login = MutableStateFlow(prefs.getString("login", null))
    /** Whose key it is, or null when none is set up. */
    val login: StateFlow<String?> = _login.asStateFlow()

    /** Checks the key and keeps it. Returns what's wrong, or null. */
    suspend fun connect(typed: String): String? = withContext(Dispatchers.IO) {
        val key = typed.trim()
        if (!KEY.matches(key)) return@withContext "That doesn't look like a GitHub key. Copy the whole thing, starting with github_pat_."
        try {
            val login = ask("GET", "$api/user", key).getString("login")
            prefs.edit { putString("key", safe.lock(key)); putString("login", login) }
            _login.value = login
            null
        } catch (e: Refused) {
            if (e.code == 401) "GitHub doesn't know that key. Make a new one and copy it again." else "GitHub answered ${e.code}. Try again in a bit."
        } catch (e: IOException) {
            "Couldn't reach GitHub. Check your connection."
        } catch (e: Exception) {
            Log.w(TAG, "connect: ${e.javaClass.simpleName}")
            "Your phone couldn't store the key safely. Try again."
        }
    }

    fun disconnect() {
        prefs.edit(commit = true) { clear() }
        _login.value = null
    }

    /** The repo's issues, read with your key if it's set up. */
    suspend fun issues(): List<FeedbackIssue> =
        FeedbackIssues.read(repo, prefs.getString("key", null)?.let { k -> withContext(Dispatchers.IO) { runCatching { safe.unlock(k) }.getOrNull() } }, api)

    sealed interface Sent {
        data class Done(val url: String, val issue: Int? = null) : Sent
        data class Problem(val text: String) : Sent
    }

    suspend fun send(notes: List<FeedbackEntry>, picture: (String) -> File): Sent = withContext(Dispatchers.IO) {
        val key = prefs.getString("key", null)?.let { safe.unlock(it) } ?: return@withContext Sent.Problem("The key can't be read anymore. Set it up again in Settings → Accounts and AI → GitHub.")
        // A picture that's gone from the phone doesn't hold up the rest.
        val ready = notes.map { n -> n.copy(pictures = n.pictures.filter { picture(it).exists() }) }
        try {
            val names = ready.flatMap { it.pictures }.distinct()
            if (names.isNotEmpty()) {
                makeBranch(key)
                names.forEach { upload(it, picture(it), key) }
            }
            val issue = ask(
                "POST", "$api/repos/$repo/issues", key,
                JSONObject()
                    .put("title", FeedbackFormat.issueTitle(ready))
                    .put("body", FeedbackFormat.issueBody(ready) { "https://github.com/$repo/blob/$BRANCH/$it?raw=true" }),
            )
            Sent.Done(issue.optString("html_url"), issue.optInt("number", 0).takeIf { it > 0 })
        } catch (e: Refused) {
            Log.w(TAG, "send: ${e.code}")
            Sent.Problem(
                when (e.code) {
                    401 -> "GitHub doesn't take the key anymore. It may have run out: make a new one in Settings → Accounts and AI → GitHub."
                    403, 404 -> "The key isn't allowed to do that. It needs Contents and Issues set to Read and write, for ${repo.substringAfter('/')}."
                    else -> "GitHub answered ${e.code}. Nothing was marked as sent, so try again in a bit."
                },
            )
        } catch (e: IOException) {
            Sent.Problem("Couldn't reach GitHub. Your notes are still here.")
        }
    }

    /** An empty branch only for pictures, made the first time. */
    private fun makeBranch(key: String) {
        try {
            ask("GET", "$api/repos/$repo/git/ref/heads/$BRANCH", key)
            return
        } catch (e: Refused) {
            if (e.code != 404) throw e
        }
        val file = JSONObject().put("path", "README.md").put("mode", "100644").put("type", "blob").put("content", "Pictures sent with Phone Env feedback.\n")
        val tree = ask("POST", "$api/repos/$repo/git/trees", key, JSONObject().put("tree", JSONArray().put(file))).getString("sha")
        val commit = ask("POST", "$api/repos/$repo/git/commits", key, JSONObject().put("message", "Feedback pictures").put("tree", tree).put("parents", JSONArray())).getString("sha")
        ask("POST", "$api/repos/$repo/git/refs", key, JSONObject().put("ref", "refs/heads/$BRANCH").put("sha", commit))
    }

    private fun upload(name: String, file: File, key: String) {
        val body = JSONObject().put("message", "Picture for feedback").put("branch", BRANCH).put("content", Base64.getEncoder().encodeToString(file.readBytes()))
        try {
            ask("PUT", "$api/repos/$repo/contents/$name", key, body)
        } catch (e: Refused) {
            // It's there from a try that didn't finish: names are never used twice.
            if (e.code != 422) throw e
        }
    }

    private class Refused(val code: Int) : Exception("HTTP $code")

    private fun ask(method: String, url: String, key: String, body: JSONObject? = null): JSONObject {
        val conn = URL(url).openConnection() as HttpURLConnection
        try {
            conn.requestMethod = method
            conn.connectTimeout = 10_000
            conn.readTimeout = 30_000
            conn.instanceFollowRedirects = false // the key only goes to GitHub's own address
            conn.setRequestProperty("Authorization", "Bearer $key")
            conn.setRequestProperty("Accept", "application/vnd.github+json")
            conn.setRequestProperty("X-GitHub-Api-Version", "2022-11-28")
            conn.setRequestProperty("User-Agent", "phone-environment-feedback")
            if (body != null) {
                conn.doOutput = true
                conn.setRequestProperty("Content-Type", "application/json")
                conn.outputStream.use { it.write(body.toString().toByteArray()) }
            }
            if (conn.responseCode !in 200..299) throw Refused(conn.responseCode)
            return JSONObject(conn.inputStream.bufferedReader().use { it.readText() })
        } finally {
            conn.disconnect()
        }
    }

    companion object {
        private const val TAG = "EnvGitHub"
        const val BRANCH = "feedback-pictures"
        private val KEY = Regex("(github_pat_|ghp_)[A-Za-z0-9_]{20,250}")

        /** GitHub's page for a new key, with everything filled in but which repository. */
        fun newKeyPage(repo: String): String =
            "https://github.com/settings/personal-access-tokens/new?name=Phone%20Env%20feedback&description=Sends%20feedback%20notes%20and%20pictures" +
                "&target_name=${repo.substringBefore('/')}&expires_in=365&contents=write&issues=write"
    }
}
