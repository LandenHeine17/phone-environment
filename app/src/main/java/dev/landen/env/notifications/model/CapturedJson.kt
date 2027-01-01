package dev.landen.env.notifications.model

import org.json.JSONArray
import org.json.JSONObject

/**
 * Captured <-> JSON. Used for the Raw log (every field), the sample injector, and test fixtures.
 * Decoding is forgiving: unknown or missing fields fall back to defaults, so a half-written
 * sample still goes through the parser (that's the "malformed sample" test).
 */
object CapturedJson {

    fun encode(c: Captured): JSONObject = JSONObject().apply {
        put("packageName", c.packageName)
        putOpt("appLabel", c.appLabel)
        put("key", c.key)
        put("postTime", c.postTime)
        putOpt("groupKey", c.groupKey)
        put("flags", c.flags)
        putOpt("category", c.category)
        putOpt("channelId", c.channelId)
        putOpt("title", c.title)
        putOpt("text", c.text)
        putOpt("bigText", c.bigText)
        putOpt("subText", c.subText)
        if (c.textLines.isNotEmpty()) put("textLines", JSONArray(c.textLines))
        putOpt("conversationTitle", c.conversationTitle)
        put("isGroupConversation", c.isGroupConversation)
        putOpt("selfName", c.selfName)
        if (c.people.isNotEmpty()) put("people", JSONArray(c.people))
        putOpt("shortcutId", c.shortcutId)
        if (c.messages.isNotEmpty()) {
            put("messages", JSONArray().apply {
                c.messages.forEach { m ->
                    put(JSONObject().apply {
                        putOpt("sender", m.sender)
                        put("text", m.text)
                        put("time", m.time)
                        put("isSelf", m.isSelf)
                    })
                }
            })
        }
        if (c.actions.isNotEmpty()) {
            put("actions", JSONArray().apply {
                c.actions.forEach { a ->
                    put(JSONObject().apply {
                        put("index", a.index)
                        put("title", a.title)
                        put("hasRemoteInput", a.hasRemoteInput)
                        put("semantic", a.semantic)
                    })
                }
            })
        }
        put("isGroupSummary", c.isGroupSummary)
        put("isOngoing", c.isOngoing)
        put("hasFullScreenIntent", c.hasFullScreenIntent)
        put("hasContentIntent", c.hasContentIntent)
        if (c.hasProgress) put("hasProgress", true)
        if (c.isMedia) put("isMedia", true)
        if (c.isPhonePart) put("isPhonePart", true)
    }

    fun decode(json: String, fallbackTime: Long = 0L): Captured = decode(JSONObject(json), fallbackTime)

    fun decode(o: JSONObject, fallbackTime: Long = 0L): Captured {
        val pkg = o.optStringOrNull("packageName") ?: "com.android.shell"
        val time = if (o.has("postTime")) o.optLong("postTime", fallbackTime) else fallbackTime
        return Captured(
            packageName = pkg,
            appLabel = o.optStringOrNull("appLabel"),
            key = o.optStringOrNull("key") ?: "sample|$pkg|$time",
            postTime = time,
            groupKey = o.optStringOrNull("groupKey"),
            flags = o.optInt("flags", 0),
            category = o.optStringOrNull("category"),
            channelId = o.optStringOrNull("channelId"),
            title = o.optStringOrNull("title"),
            text = o.optStringOrNull("text"),
            bigText = o.optStringOrNull("bigText"),
            subText = o.optStringOrNull("subText"),
            textLines = o.optJSONArray("textLines").strings(),
            conversationTitle = o.optStringOrNull("conversationTitle"),
            isGroupConversation = o.optBoolean("isGroupConversation", false),
            selfName = o.optStringOrNull("selfName"),
            people = o.optJSONArray("people").strings(),
            shortcutId = o.optStringOrNull("shortcutId"),
            messages = o.optJSONArray("messages").objects().mapIndexedNotNull { i, m ->
                val text = m.optStringOrNull("text") ?: return@mapIndexedNotNull null
                CapturedMessage(
                    sender = m.optStringOrNull("sender"),
                    text = text,
                    // Samples can give times as offsets ("time": -60000 = a minute before postTime).
                    time = m.optLong("time", time).let { if (it <= 0L) time + it + i else it },
                    isSelf = m.optBoolean("isSelf", false),
                )
            },
            actions = o.optJSONArray("actions").objects().mapIndexed { i, a ->
                CapturedAction(
                    index = a.optInt("index", i),
                    title = a.optStringOrNull("title") ?: "Action",
                    hasRemoteInput = a.optBoolean("hasRemoteInput", false),
                    semantic = a.optInt("semantic", 0),
                )
            },
            isGroupSummary = o.optBoolean("isGroupSummary", false),
            isOngoing = o.optBoolean("isOngoing", false),
            hasFullScreenIntent = o.optBoolean("hasFullScreenIntent", false),
            hasContentIntent = o.optBoolean("hasContentIntent", false),
            hasProgress = o.optBoolean("hasProgress", false),
            isMedia = o.optBoolean("isMedia", false),
            isPhonePart = o.optBoolean("isPhonePart", false),
        )
    }

    private fun JSONObject.optStringOrNull(name: String): String? =
        if (!has(name) || isNull(name)) null else optString(name).takeIf { it.isNotEmpty() }

    private fun JSONArray?.strings(): List<String> =
        if (this == null) emptyList() else (0 until length()).mapNotNull { i -> optString(i).takeIf { !isNull(i) && it.isNotEmpty() } }

    private fun JSONArray?.objects(): List<JSONObject> =
        if (this == null) emptyList() else (0 until length()).mapNotNull { optJSONObject(it) }
}
