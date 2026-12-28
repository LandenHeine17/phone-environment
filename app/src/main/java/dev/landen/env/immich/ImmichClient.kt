package dev.landen.env.immich

import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import javax.net.ssl.SSLException

/** What went wrong, in words you can do something about. Never holds the address or the key. */
class ImmichError(val kind: Kind, val detail: String = "") : IOException(kind.name) {
    enum class Kind { NoAnswer, Certificate, NotImmich, Moved, TooOld, Key, Permission, AlbumGone, Server }

    val text: String
        get() = when (kind) {
            Kind.NoAnswer -> "Couldn't reach Immich. Check the address, and that your phone can get to it from here (same Wi-Fi, or Tailscale on)."
            Kind.Certificate -> "Android doesn't trust that address's certificate. A Tailscale or home address with http:// works too."
            Kind.NotImmich -> "Something answered there, but it isn't Immich. If a sign-in page sits in front of it, use an address that goes around it."
            Kind.Moved -> "That address sends you on to another one. Type the one your browser ends up at."
            Kind.TooOld -> "Your Immich is version $detail. This needs ${ImmichClient.OLDEST} or newer."
            Kind.Key -> "Immich didn't accept that key. Make a new one in Immich and put it in under Photos from Immich."
            Kind.Permission -> "The key is missing a permission: $detail. Tick it in Immich under your API keys, or make a new key."
            Kind.AlbumGone -> "That album is gone, or not shared with you anymore. Your picked photos stay on the phone. Pick another album to go on."
            Kind.Server -> "Immich had a problem of its own ($detail). Try again in a bit."
        }
}

data class ImmichVersion(val major: Int, val minor: Int, val patch: Int = 0) {
    fun atLeast(a: Int, b: Int) = major > a || (major == a && minor >= b)
    override fun toString() = "$major.$minor.$patch"
}

data class ImmichAlbum(val id: String, val name: String, val count: Int)

/** Reads albums and photos from your Immich server. It never changes anything there. All of it off the main thread. */
class ImmichClient(private val base: String, private val key: String?) {

    /** Asks for the version, which needs no key, so a wrong address never gets to see one. */
    fun version(): ImmichVersion {
        val o = json(open("server/version", withKey = false)).let { runCatching { JSONObject(it) }.getOrNull() }
        if (o == null || !o.has("major") || !o.has("minor")) throw ImmichError(ImmichError.Kind.NotImmich)
        val v = ImmichVersion(o.optInt("major"), o.optInt("minor"), o.optInt("patch"))
        if (!v.atLeast(1, 135)) throw ImmichError(ImmichError.Kind.TooOld, v.toString())
        return v
    }

    /** Your albums and the ones shared with you, by name. */
    fun albums(v: ImmichVersion): List<ImmichAlbum> {
        val lists = mutableListOf(parse { JSONArray(json(open("albums"))) })
        // Before version 3 the plain list leaves out what others shared with you.
        if (!v.atLeast(3, 0)) lists += parse { JSONArray(json(open("albums?shared=true"))) }
        return lists.flatMap { l -> (0 until l.length()).map { l.getJSONObject(it) } }
            .map { ImmichAlbum(it.getString("id"), it.optString("albumName").ifBlank { "Untitled" }, it.optInt("assetCount")) }
            .distinctBy { it.id }
            .sortedBy { it.name.lowercase() }
    }

    /** The ids of an album's photos, newest first. No videos, nothing from the trash. */
    fun photos(album: String, v: ImmichVersion): List<String> {
        // The search would just come back empty for an album that's gone.
        try { json(open("albums/$album?withoutAssets=true")) } catch (e: ImmichError) {
            if (e.kind == ImmichError.Kind.Server && e.detail in listOf("400", "404")) throw ImmichError(ImmichError.Kind.AlbumGone)
            throw e
        }
        val out = LinkedHashSet<String>()
        var next: String? = null
        for (page in 0 until MOST_PAGES) {
            val found = parse { JSONObject(json(open("search/metadata", body = question(album, v, next)))).getJSONObject("assets") }
            val items = found.getJSONArray("items")
            for (i in 0 until items.length()) items.getJSONObject(i).let { if (shows(it)) out += it.getString("id") }
            val then = found.text(if (v.atLeast(3, 2)) "nextCursor" else "nextPage")
            if (then == null || then == next || items.length() == 0) return out.toList()
            next = then
        }
        return out.toList()
    }

    private fun question(album: String, v: ImmichVersion, next: String?): JSONObject {
        val q = JSONObject().put("size", PAGE)
        if (v.atLeast(3, 2)) {
            q.put("filter", JSONObject().put("albumIds", JSONObject().put("any", JSONArray().put(album))).put("type", JSONObject().put("eq", "IMAGE")))
            if (next != null) q.put("cursor", next)
        } else {
            q.put("albumIds", JSONArray().put(album)).put("type", "IMAGE")
            if (next != null) q.put("page", next.toInt())
        }
        return q
    }

    private fun shows(o: JSONObject) =
        o.optString("type") == "IMAGE" && !o.optBoolean("isTrashed") && o.optString("visibility") !in listOf("hidden", "locked") && ID.matches(o.optString("id"))

    enum class Size(val word: String) { Small("thumbnail"), Screen("preview") }

    /** A smaller copy that Immich made. */
    fun small(id: String, size: Size, to: File) = save(open("assets/${checked(id)}/thumbnail?size=${size.word}&edited=true"), to)

    /** The photo itself, as you edited it in Immich. */
    fun original(id: String, to: File) = save(open("assets/${checked(id)}/original?edited=true"), to)

    private fun checked(id: String) = id.also { require(ID.matches(it)) }

    private fun open(path: String, body: JSONObject? = null, withKey: Boolean = true): HttpURLConnection {
        val conn = URL("$base/api/$path").openConnection() as HttpURLConnection
        conn.connectTimeout = if (withKey) 10_000 else 6_000
        conn.readTimeout = 30_000
        // It would take the key along to wherever it's sent.
        conn.instanceFollowRedirects = false
        conn.setRequestProperty("Accept", if (path.startsWith("assets/")) "*/*" else "application/json")
        if (withKey) conn.setRequestProperty("x-api-key", key ?: throw ImmichError(ImmichError.Kind.Key))
        try {
            if (body != null) {
                conn.requestMethod = "POST"
                conn.doOutput = true
                conn.setRequestProperty("Content-Type", "application/json; charset=utf-8")
                conn.outputStream.use { it.write(body.toString().toByteArray()) }
            }
            val code = conn.responseCode
            if (code in 200..299) return conn
            val said = runCatching { conn.errorStream?.use { it.upTo(4_000) }?.toString(Charsets.UTF_8) }.getOrNull().orEmpty()
            conn.disconnect()
            throw refused(code, said, withKey)
        } catch (e: ImmichError) {
            throw e
        } catch (e: SSLException) {
            throw ImmichError(if (e.isCertificate()) ImmichError.Kind.Certificate else ImmichError.Kind.NoAnswer)
        } catch (e: IOException) {
            throw ImmichError(ImmichError.Kind.NoAnswer)
        }
    }

    private fun Throwable.isCertificate(): Boolean = generateSequence(this) { it.cause }.take(6).any { it is java.security.cert.CertificateException || it is java.security.cert.CertPathValidatorException || it is javax.net.ssl.SSLPeerUnverifiedException }

    private fun refused(code: Int, said: String, withKey: Boolean) = when (code) {
        in 300..399 -> ImmichError(ImmichError.Kind.Moved)
        401 -> ImmichError(if (withKey) ImmichError.Kind.Key else ImmichError.Kind.NotImmich)
        403 -> PERMISSIONS.firstOrNull { it in said }?.let { ImmichError(ImmichError.Kind.Permission, it) }
            ?: ImmichError(if (withKey) ImmichError.Kind.Key else ImmichError.Kind.NotImmich)
        404 -> if (withKey) ImmichError(ImmichError.Kind.Server, "404") else ImmichError(ImmichError.Kind.NotImmich)
        else -> ImmichError(ImmichError.Kind.Server, "$code")
    }

    private fun json(conn: HttpURLConnection): String = reading { conn.inputStream.use { it.upTo(MOST_JSON) }.toString(Charsets.UTF_8) }

    private fun save(conn: HttpURLConnection, to: File) = reading {
        to.parentFile?.mkdirs()
        val part = File(to.parentFile, "${to.name}.${System.nanoTime()}.part")
        try {
            conn.inputStream.use { from -> part.outputStream().use { from.copyTo(it) } }
            if (part.length() == 0L || !part.renameTo(to)) throw IOException()
        } finally {
            part.delete()
        }
    }

    private fun <T> reading(block: () -> T): T = try { block() } catch (e: ImmichError) { throw e } catch (e: IOException) { throw ImmichError(ImmichError.Kind.NoAnswer) }

    /** An answer that isn't what Immich sends (a sign-in page, say). */
    private fun <T> parse(block: () -> T): T = try { block() } catch (e: org.json.JSONException) { throw ImmichError(ImmichError.Kind.NotImmich) }

    private fun InputStream.upTo(most: Int): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        val buf = ByteArray(16_384)
        while (true) {
            val n = read(buf)
            if (n < 0) return out.toByteArray()
            out.write(buf, 0, n)
            if (out.size() > most) throw IOException("too long")
        }
    }

    private fun JSONObject.text(name: String): String? = if (isNull(name)) null else optString(name).ifBlank { null }

    companion object {
        /** The first version that can search inside one album. */
        const val OLDEST = "1.135"
        val PERMISSIONS = listOf("album.read", "asset.read", "asset.view", "asset.download")
        private val ID = Regex("[0-9a-fA-F-]{36}")
        private const val PAGE = 500
        private const val MOST_PAGES = 20
        private const val MOST_JSON = 20_000_000

        /** The first of [urls] that Immich answers at, and its version. */
        fun find(urls: List<String>): Pair<String, ImmichVersion> {
            var first: ImmichError? = null
            for (url in urls) {
                try {
                    return url to ImmichClient(url, null).version()
                } catch (e: ImmichError) {
                    if (e.kind == ImmichError.Kind.TooOld) throw e
                    // "Nothing there" says less than any other answer.
                    if (first == null || first.kind == ImmichError.Kind.NoAnswer) first = e
                }
            }
            throw first ?: ImmichError(ImmichError.Kind.NoAnswer)
        }
    }
}
