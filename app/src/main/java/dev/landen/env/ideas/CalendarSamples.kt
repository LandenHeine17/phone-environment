package dev.landen.env.ideas

import android.content.Context
import dev.landen.env.notifications.model.Section
import org.json.JSONArray

/**
 * The anonymized calendar samples (assets/calendar_samples.json), shared by the unit tests and the
 * injector's "Calendar samples" button. On the phone they're dated now, so "Sunday" means this Sunday.
 */
object CalendarSamples {
    data class Sample(val name: String, val input: IdeaInput, val expect: org.json.JSONObject = org.json.JSONObject())

    const val KEY_PREFIX = "sample|"

    fun load(context: Context, now: Long = System.currentTimeMillis()): List<Sample> = runCatching {
        val arr = JSONArray(context.assets.open("calendar_samples.json").bufferedReader().use { it.readText() })
        (0 until arr.length()).map { i ->
            val o = arr.getJSONObject(i)
            val name = o.getString("name")
            Sample(
                name,
                IdeaInput(
                    packageName = o.getString("app"),
                    appLabel = "Sample: " + o.getString("label"),
                    section = Section.parse(o.optString("section")) ?: Section.Updates,
                    sender = o.optString("sender").ifEmpty { null },
                    title = o.optString("title").ifEmpty { null },
                    text = o.getString("text"),
                    postTime = now,
                    isConversation = o.optBoolean("conversation"),
                    isGroup = o.optBoolean("group"),
                    isSelf = o.optBoolean("self"),
                    hadCode = o.optBoolean("code"),
                    threadKey = KEY_PREFIX + name,
                ),
                o.optJSONObject("expect") ?: org.json.JSONObject(),
            )
        }
    }.getOrDefault(emptyList())
}
