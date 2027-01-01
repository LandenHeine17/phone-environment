package dev.landen.env.ideas.model

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.Message
import android.os.Messenger
import kotlinx.coroutines.CancellableContinuation
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume

/** Talks to [ExtractService] in the :extract process: one batch in, one list of answers out. */
class ModelClient(private val context: Context, private val store: ModelStore) {

    data class Batch(val outputs: List<String>, val error: String?, val ms: Long)

    /** Runs [prompts] through the model, each with its own instructions ([systems], or the usual ones). Null when there's no model, or it didn't answer in time. */
    suspend fun run(prompts: List<String>, systems: List<String> = emptyList()): Batch? {
        if (prompts.isEmpty()) return Batch(emptyList(), null, 0)
        val path = store.verifiedPath() ?: return null
        val timeout = 90_000L + prompts.size * 30_000L
        var connection: ServiceConnection? = null
        val result = withTimeoutOrNull(timeout) {
            suspendCancellableCoroutine<Batch?> { cont ->
                val replies = Messenger(Handler(Looper.getMainLooper()) { msg ->
                    if (msg.what == ExtractService.MSG_RESULT && cont.isActive) {
                        val d = msg.data
                        cont.resume(Batch(d.getStringArrayList(ExtractService.KEY_OUTPUTS).orEmpty(), d.getString(ExtractService.KEY_ERROR), d.getLong(ExtractService.KEY_MS)))
                    }
                    true
                })
                val conn = object : ServiceConnection {
                    override fun onServiceConnected(name: ComponentName?, binder: IBinder?) {
                        val msg = Message.obtain(null, ExtractService.MSG_RUN).apply {
                            replyTo = replies
                            data = Bundle().apply {
                                putString(ExtractService.KEY_PATH, path)
                                putStringArrayList(ExtractService.KEY_PROMPTS, ArrayList(prompts))
                                putStringArrayList(ExtractService.KEY_SYSTEMS, ArrayList(systems))
                            }
                        }
                        runCatching { Messenger(binder).send(msg) }.onFailure { if (cont.isActive) cont.resume(null) }
                    }

                    override fun onServiceDisconnected(name: ComponentName?) {
                        // The model process died (out of memory or a native crash): the rules' guesses stand.
                        if (cont.isActive) cont.resume(Batch(emptyList(), "the model stopped", 0))
                    }
                }
                connection = conn
                val ok = runCatching { context.bindService(Intent(context, ExtractService::class.java), conn, Context.BIND_AUTO_CREATE) }.getOrDefault(false)
                if (!ok && cont.isActive) cont.resume(null)
            }
        }
        connection?.let { runCatching { context.unbindService(it) } }
        return result
    }

    /**
     * The model for shake commands: [warmUp] loads it while you're still talking, [ask] gets one
     * answer, [close] frees it. Call from the main thread; everything heavy is in :extract.
     */
    inner class Session {
        private var remote: Messenger? = null
        private var path: String? = null
        private var bound = false
        private var closed = false
        private var nextId = 1
        private val waiting = HashMap<Int, CancellableContinuation<String?>>()
        private var queued: Message? = null

        private val replies = Messenger(Handler(Looper.getMainLooper()) { msg ->
            if (msg.what == ExtractService.MSG_ANSWER) waiting.remove(msg.arg1)?.let { if (it.isActive) it.resume(msg.data.getString(ExtractService.KEY_OUTPUT)) }
            true
        })

        private val connection = object : ServiceConnection {
            override fun onServiceConnected(name: ComponentName?, binder: IBinder?) {
                if (closed) return
                remote = Messenger(binder)
                send(Message.obtain(null, ExtractService.MSG_WARM).apply { data = Bundle().apply { putString(ExtractService.KEY_PATH, path) } })
                queued?.let { send(it) }
                queued = null
            }

            override fun onServiceDisconnected(name: ComponentName?) {
                // The model process stopped: whoever is waiting goes on with the rules' reading.
                remote = null
                val all = waiting.values.toList()
                waiting.clear()
                all.forEach { if (it.isActive) it.resume(null) }
            }
        }

        private fun send(m: Message): Boolean = runCatching { remote?.send(m); remote != null }.getOrDefault(false)

        /** False when there's no usable model. Safe to call again. */
        suspend fun warmUp(): Boolean {
            if (bound) return true
            // Normally just a size and date check; a changed file is hashed again, so off the main thread.
            val p = withContext(Dispatchers.IO) { store.verifiedPath() } ?: return false
            if (closed) return false
            if (bound) return true
            path = p
            bound = runCatching { context.bindService(Intent(context, ExtractService::class.java), connection, Context.BIND_AUTO_CREATE) }.getOrDefault(false)
            return bound
        }

        /** One answer, or null if it didn't come within [timeoutMs]. */
        suspend fun ask(system: String, prompt: String, timeoutMs: Long): String? = withTimeoutOrNull(timeoutMs) {
            if (!warmUp()) return@withTimeoutOrNull null
            suspendCancellableCoroutine<String?> { cont ->
                val id = nextId++
                waiting[id] = cont
                cont.invokeOnCancellation { Handler(Looper.getMainLooper()).post { waiting.remove(id) } }
                val m = Message.obtain(null, ExtractService.MSG_ASK, id, 0).apply {
                    replyTo = replies
                    data = Bundle().apply {
                        putString(ExtractService.KEY_PATH, path)
                        putString(ExtractService.KEY_SYSTEM, system)
                        putString(ExtractService.KEY_PROMPT, prompt)
                    }
                }
                if (remote == null) queued = m
                else if (!send(m)) { waiting.remove(id); cont.resume(null) }
            }
        }

        fun close() {
            closed = true
            queued = null
            send(Message.obtain(null, ExtractService.MSG_COOL))
            if (bound) runCatching { context.unbindService(connection) }
            bound = false
            remote = null
            waiting.clear()
        }
    }
}
