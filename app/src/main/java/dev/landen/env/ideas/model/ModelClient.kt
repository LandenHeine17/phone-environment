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
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume

/** Talks to [ExtractService] in the :extract process: one batch in, one list of answers out. */
class ModelClient(private val context: Context, private val store: ModelStore) {

    data class Batch(val outputs: List<String>, val error: String?, val ms: Long)

    /** Runs [prompts] through the model. Null when there's no model, or it didn't answer in time. */
    suspend fun run(prompts: List<String>): Batch? {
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
}
