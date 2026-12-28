package dev.landen.env.immich

import java.io.Closeable
import java.net.ServerSocket
import java.net.Socket
import kotlin.concurrent.thread

/** A tiny web server on this computer that answers like Immich would. */
class StandIn(private val answer: (Ask) -> Answer) : Closeable {
    class Ask(val method: String, val path: String, val headers: Map<String, String>, val body: String) {
        val key: String? get() = headers["x-api-key"]
    }

    class Answer(val code: Int, val body: ByteArray = ByteArray(0), val headers: Map<String, String> = emptyMap()) {
        constructor(code: Int, text: String) : this(code, text.toByteArray())
    }

    val asked = java.util.Collections.synchronizedList(mutableListOf<Ask>())
    private val socket = ServerSocket(0, 50, java.net.InetAddress.getByName("127.0.0.1"))
    val url = "http://127.0.0.1:${socket.localPort}"

    init {
        thread(isDaemon = true) {
            while (!socket.isClosed) {
                val s = runCatching { socket.accept() }.getOrNull() ?: break
                thread(isDaemon = true) { runCatching { s.use(::talk) } }
            }
        }
    }

    private fun talk(s: Socket) {
        val from = s.getInputStream()
        fun line(): String = buildString { while (true) { val c = from.read(); if (c < 0 || c == '\n'.code) break; if (c != '\r'.code) append(c.toChar()) } }
        val (method, path) = line().split(' ')
        val headers = generateSequence { line().ifEmpty { null } }.associate { it.substringBefore(':').lowercase() to it.substringAfter(':').trim() }
        val body = ByteArray(headers["content-length"]?.toInt() ?: 0).also { var at = 0; while (at < it.size) at += from.read(it, at, it.size - at) }
        val ask = Ask(method, path, headers, String(body))
        asked += ask
        val a = answer(ask)
        val out = s.getOutputStream()
        val extra = a.headers.entries.joinToString("") { "${it.key}: ${it.value}\r\n" }
        out.write("HTTP/1.1 ${a.code} X\r\nContent-Length: ${a.body.size}\r\nConnection: close\r\n$extra\r\n".toByteArray())
        out.write(a.body)
        out.flush()
    }

    override fun close() = socket.close()
}
