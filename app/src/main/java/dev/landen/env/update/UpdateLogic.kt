package dev.landen.env.update

import org.json.JSONObject

data class ReleaseAsset(val name: String, val downloadUrl: String, val size: Long)

data class ReleaseInfo(
    val tag: String,
    val versionCode: Int,
    val asset: ReleaseAsset,
    val notes: String,
    /** Tells Android what to compile while it installs, so the update is quick right away. Older releases have none. */
    val profile: ReleaseAsset? = null,
)

/** Pure update logic, unit tested. Release tags look like "v0.1.42"; the last number is the versionCode. */
object UpdateLogic {

    fun versionCodeFromTag(tag: String): Int? =
        Regex("""(\d+)\s*$""").find(tag)?.groupValues?.get(1)?.toIntOrNull()

    /** Stable build looks for "phone-env-42.apk", the .dev build for "phone-env-dev-42.apk". */
    fun pickAsset(assets: List<ReleaseAsset>, prefix: String): ReleaseAsset? {
        val pattern = Regex("^" + Regex.escape(prefix) + """\d+\.apk$""")
        return assets.firstOrNull { pattern.matches(it.name) }
    }

    /** "phone-env-42.dm" next to "phone-env-42.apk". */
    fun pickProfile(assets: List<ReleaseAsset>, apk: ReleaseAsset): ReleaseAsset? {
        val name = apk.name.removeSuffix(".apk") + ".dm"
        return assets.firstOrNull { it.name == name && it.downloadUrl.startsWith("https://github.com/") && it.size in 1..MAX_PROFILE }
    }

    private const val MAX_PROFILE = 2_000_000L

    fun isNewer(remoteVersionCode: Int, installedVersionCode: Int): Boolean =
        remoteVersionCode > installedVersionCode

    /** Parses GitHub's "latest release" JSON. Returns null if this build has no matching APK in it. */
    fun parseRelease(json: String, assetPrefix: String): ReleaseInfo? {
        val obj = JSONObject(json)
        val tag = obj.optString("tag_name")
        val code = versionCodeFromTag(tag) ?: return null
        val assetsJson = obj.optJSONArray("assets") ?: return null
        val assets = (0 until assetsJson.length()).map { i ->
            val a = assetsJson.getJSONObject(i)
            ReleaseAsset(
                name = a.optString("name"),
                downloadUrl = a.optString("browser_download_url"),
                size = a.optLong("size", -1L),
            )
        }
        val asset = pickAsset(assets, assetPrefix) ?: return null
        if (!asset.downloadUrl.startsWith("https://github.com/")) return null
        return ReleaseInfo(tag = tag, versionCode = code, asset = asset, notes = obj.optString("body"), profile = pickProfile(assets, asset))
    }
}
