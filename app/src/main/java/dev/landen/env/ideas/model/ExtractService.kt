package dev.landen.env.ideas.model

import android.app.Service
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.os.Looper
import android.os.Message
import android.os.Messenger
import android.os.Process
import android.os.SystemClock
import android.util.Log
import com.google.ai.edge.litertlm.Backend
import com.google.ai.edge.litertlm.Content
import com.google.ai.edge.litertlm.Contents
import com.google.ai.edge.litertlm.ConversationConfig
import com.google.ai.edge.litertlm.Engine
import com.google.ai.edge.litertlm.EngineConfig
import com.google.ai.edge.litertlm.SamplerConfig

/**
 * M13: runs the model in its own process (":extract"), so its memory never pushes the launcher out
 * and Home always opens. One batch per bind: load the model, read up to 20 messages, free it.
 * Not exported; only this app can bind it. Nothing it reads is logged or saved here.
 */
class ExtractService : Service() {
    private lateinit var thread: HandlerThread
    private lateinit var messenger: Messenger

    override fun onCreate() {
        super.onCreate()
        thread = HandlerThread("extract").apply { start() }
        messenger = Messenger(Handler(thread.looper) { msg -> handle(msg); true })
    }

    override fun onBind(intent: Intent?): IBinder = messenger.binder

    override fun onUnbind(intent: Intent?): Boolean {
        stopSelf()
        return false
    }

    override fun onDestroy() {
        thread.quitSafely()
        super.onDestroy()
        // Hand the memory straight back: this process only exists to run a batch.
        Handler(Looper.getMainLooper()).postDelayed({ Process.killProcess(Process.myPid()) }, 500)
    }

    private fun handle(msg: Message) {
        if (msg.what != MSG_RUN) return
        val reply = msg.replyTo ?: return
        val data = msg.data
        val path = data.getString(KEY_PATH)
        val prompts = data.getStringArrayList(KEY_PROMPTS).orEmpty()
        val out = ArrayList<String>()
        var error: String? = null
        val started = SystemClock.elapsedRealtime()
        if (path == null) {
            error = "no model"
        } else {
            try {
                val engine = Engine(EngineConfig(modelPath = path, backend = Backend.CPU(), maxNumTokens = 1536, cacheDir = cacheDir.path))
                engine.initialize()
                try {
                    for (p in prompts) {
                        out += runCatching {
                            engine.createConversation(
                                ConversationConfig(
                                    systemInstruction = Contents.of(ModelPrompt.SYSTEM),
                                    samplerConfig = SamplerConfig(topK = 1, topP = 1.0, temperature = 0.1, seed = 7),
                                ),
                            ).use { conversation ->
                                val answer = conversation.sendMessage(p)
                                answer.contents.contents.filterIsInstance<Content.Text>().joinToString("") { it.text }
                            }
                        }.getOrElse { e ->
                            Log.w(TAG, "one message failed: ${e.javaClass.simpleName}")
                            ""
                        }
                    }
                } finally {
                    runCatching { engine.close() }
                }
            } catch (t: Throwable) {
                Log.w(TAG, "model load failed: ${t.javaClass.simpleName}")
                error = t.javaClass.simpleName
            }
        }
        val answer = Message.obtain(null, MSG_RESULT).apply {
            this.data = Bundle().apply {
                putStringArrayList(KEY_OUTPUTS, out)
                putString(KEY_ERROR, error)
                putLong(KEY_MS, SystemClock.elapsedRealtime() - started)
            }
        }
        runCatching { reply.send(answer) }
    }

    companion object {
        private const val TAG = "EnvExtract"
        const val MSG_RUN = 1
        const val MSG_RESULT = 2
        const val KEY_PATH = "path"
        const val KEY_PROMPTS = "prompts"
        const val KEY_OUTPUTS = "outputs"
        const val KEY_ERROR = "error"
        const val KEY_MS = "ms"
    }
}
