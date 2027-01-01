package dev.landen.env.feedback

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.time.Instant

/** One of the repo's issues. */
data class FeedbackIssue(
    val number: Int,
    val body: String,
    /** Closed because it's done. "Not planned" doesn't count. */
    val solved: Boolean,
    val createdAt: Long,
)

/**
 * Reads the repo's issues (public, no sign-in) so notes you already put in an issue get marked sent,
 * even when you didn't answer "Did you submit?", and leave once that issue is solved. Only issues the repo's
 * owner opened count: anyone can open one on a public repo. Read only; never posts.
 */
object FeedbackIssues {
    private const val PAGE = 100
    private const val PAGES = 5

    /** Empty when it couldn't read all of them, so nothing is decided on half a list. */
    suspend fun read(repo: String, api: String = "https://api.github.com"): List<FeedbackIssue> = withContext(Dispatchers.IO) {
        runCatching {
            val all = ArrayList<FeedbackIssue>()
            for (page in 1..PAGES) {
                val arr = get("$api/repos/$repo/issues?state=all&per_page=$PAGE&page=$page") ?: return@runCatching emptyList()
                (0 until arr.length()).mapNotNullTo(all) { i -> arr.optJSONObject(i)?.let { issue(it, repo.substringBefore('/')) } }
                if (arr.length() < PAGE) return@runCatching all
            }
            emptyList()
        }.getOrDefault(emptyList())
    }

    internal fun issue(o: JSONObject, owner: String): FeedbackIssue? {
        if (o.has("pull_request") || !o.getJSONObject("user").getString("login").equals(owner, ignoreCase = true)) return null
        val body = if (o.isNull("body")) "" else o.optString("body")
        if (body.isBlank()) return null
        return FeedbackIssue(
            number = o.getInt("number"),
            body = body,
            solved = o.getString("state") == "closed" && o.optString("state_reason") !in setOf("not_planned", "duplicate"),
            createdAt = Instant.parse(o.getString("created_at")).toEpochMilli(),
        )
    }

    private fun get(url: String): JSONArray? {
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 8_000
            readTimeout = 15_000
            setRequestProperty("Accept", "application/vnd.github+json")
            setRequestProperty("User-Agent", "phone-environment-feedback")
        }
        try {
            return if (conn.responseCode != 200) null else JSONArray(conn.inputStream.bufferedReader().use { it.readText() })
        } finally {
            conn.disconnect()
        }
    }
}
