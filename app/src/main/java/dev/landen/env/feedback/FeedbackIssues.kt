package dev.landen.env.feedback

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import java.net.HttpURLConnection
import java.net.URL

/**
 * Reads the bodies of the repo's issues (public, no sign-in) so notes you already put in an issue
 * get marked sent, even when you didn't answer "Did you submit?". Read only; never posts.
 */
object FeedbackIssues {
    suspend fun bodies(repo: String): List<String> = withContext(Dispatchers.IO) {
        runCatching {
            val conn = (URL("https://api.github.com/repos/$repo/issues?state=all&per_page=50").openConnection() as HttpURLConnection).apply {
                connectTimeout = 8_000
                readTimeout = 15_000
                setRequestProperty("Accept", "application/vnd.github+json")
                setRequestProperty("User-Agent", "phone-environment-feedback")
            }
            try {
                if (conn.responseCode != 200) return@runCatching emptyList()
                val arr = JSONArray(conn.inputStream.bufferedReader().use { it.readText() })
                (0 until arr.length()).mapNotNull { i ->
                    val o = arr.optJSONObject(i) ?: return@mapNotNull null
                    if (o.has("pull_request")) null else o.optString("body").takeIf { it.isNotBlank() }
                }
            } finally {
                conn.disconnect()
            }
        }.getOrDefault(emptyList())
    }
}
