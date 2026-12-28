package dev.landen.env.immich

import java.net.URI

/**
 * Turns what you type into addresses to try. The key goes along with every request, so it only ever
 * travels encrypted, or inside your own network or Tailscale (which encrypts by itself). Pure, tested.
 */
object ImmichAddress {
    sealed interface Typed {
        /** Try these in order. No slash at the end. */
        data class Try(val urls: List<String>) : Typed
        data class Wrong(val why: String) : Typed
    }

    private const val PORT = 2283

    fun read(typed: String): Typed {
        val text = typed.trim()
        if (text.isEmpty()) return Typed.Wrong("Type your Immich address first")
        val scheme = Regex("^([a-zA-Z][a-zA-Z0-9+.-]*)://").find(text)?.groupValues?.get(1)?.lowercase()
        if (scheme != null && scheme != "http" && scheme != "https") return Typed.Wrong("That doesn't look like a web address")
        val uri = runCatching { URI(if (scheme == null) "https://$text" else text) }.getOrNull()
        val host = uri?.host?.lowercase()
        if (uri == null || host.isNullOrBlank() || uri.userInfo != null) return Typed.Wrong("That doesn't look like a web address")
        val port = if (uri.port > 0) ":${uri.port}" else ""
        val path = path(uri.rawPath.orEmpty())
        fun url(s: String, p: String = port) = "$s://$host$p$path"
        val near = isNear(host)
        return when {
            scheme == "https" -> Typed.Try(listOf(url("https")))
            scheme == "http" && near -> Typed.Try(listOf(url("http")))
            scheme == "http" -> Typed.Wrong("That address isn't encrypted, so your key could be read on the way. Use its https:// address, or its Tailscale one.")
            !near -> Typed.Try(listOf(url("https")))
            port.isNotEmpty() -> Typed.Try(listOf(url("http"), url("https")))
            else -> Typed.Try(listOf(url("https"), url("http", ":$PORT"), url("http")))
        }
    }

    /** People copy the address from the browser, or from Immich's own docs with /api at the end. */
    private fun path(raw: String): String {
        val parts = raw.split('/').filter { it.isNotEmpty() }
        val page = parts.indexOfFirst { it in PAGES }
        return (if (page >= 0) parts.take(page) else parts).joinToString("") { "/$it" }
    }

    private val PAGES = setOf("api", "albums", "photos", "explore", "map", "sharing", "user-settings", "auth", "folders", "search", "favorites", "admin")

    /** At home or on Tailscale: nothing on the way there is open to others. */
    fun isNear(host: String): Boolean {
        val h = host.lowercase().removePrefix("[").removeSuffix("]").substringBefore('%')
        if (':' in h) return h == "::1" || Regex("^(f[cd][0-9a-f]{2}|fe[89ab][0-9a-f]):").containsMatchIn(h)
        val ip = h.split('.').takeIf { it.size == 4 }?.map { it.toIntOrNull()?.takeIf { n -> n in 0..255 } }
        if (ip != null && null !in ip) {
            val (a, b) = ip.map { it!! }
            return a == 10 || a == 127 || (a == 172 && b in 16..31) || (a == 192 && b == 168) || (a == 169 && b == 254) || (a == 100 && b in 64..127)
        }
        return '.' !in h || NEAR_NAMES.any { h.endsWith(it) }
    }

    private val NEAR_NAMES = listOf(".local", ".lan", ".home", ".internal", ".home.arpa", ".ts.net")
}
