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
 * Runs the model in its own process (":extract"), so its memory never pushes the launcher out
 * and Home always opens. One batch per bind: load the model, read up to 20 messages, free it.
 * Not exported; only this app can bind it. Nothing it reads is logged or saved here.
 *
 * Shake commands use it too: the model loads while you're still talking ([MSG_WARM]), answers one
 * question at a time ([MSG_ASK]), and is freed when the shake screen closes.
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

    /** The loaded model, while the shake screen wants it kept. Only touched on [thread]. */
    private var warm: Engine? = null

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
        when (msg.what) {
            MSG_RUN -> runBatch(msg)
            MSG_WARM -> runCatching { warmUp(msg.data.getString(KEY_PATH) ?: return) }
                .onFailure { Log.w(TAG, "warm-up failed: ${it.javaClass.simpleName}") }
            MSG_ASK -> answerOne(msg)
            MSG_COOL -> { runCatching { warm?.close() }; warm = null }
        }
    }

    private fun load(path: String): Engine =
        Engine(EngineConfig(modelPath = path, backend = Backend.CPU(), maxNumTokens = 1536, cacheDir = cacheDir.path)).also { it.initialize() }

    private fun warmUp(path: String): Engine = warm ?: load(path).also { warm = it }

    private fun ask(engine: Engine, system: String, p: String): String =
        engine.createConversation(
            ConversationConfig(
                systemInstruction = Contents.of(system),
                samplerConfig = SamplerConfig(topK = 1, topP = 1.0, temperature = 0.1, seed = 7),
            ),
        ).use { conversation ->
            val answer = conversation.sendMessage(p)
            answer.contents.contents.filterIsInstance<Content.Text>().joinToString("") { it.text }
        }

    /** One shake command. The answer carries the question's number, so a late one is never mixed up. */
    private fun answerOne(msg: Message) {
        val reply = msg.replyTo ?: return
        val data = msg.data
        val started = SystemClock.elapsedRealtime()
        var error: String? = null
        val out = try {
            ask(warmUp(data.getString(KEY_PATH)!!), data.getString(KEY_SYSTEM)!!, data.getString(KEY_PROMPT)!!)
        } catch (t: Throwable) {
            Log.w(TAG, "command failed: ${t.javaClass.simpleName}")
            error = t.javaClass.simpleName
            null
        }
        val answer = Message.obtain(null, MSG_ANSWER, msg.arg1, 0).apply {
            this.data = Bundle().apply {
                putString(KEY_OUTPUT, out)
                putString(KEY_ERROR, error)
                putLong(KEY_MS, SystemClock.elapsedRealtime() - started)
            }
        }
        runCatching { reply.send(answer) }
    }

    private fun runBatch(msg: Message) {
        val reply = msg.replyTo ?: return
        val data = msg.data
        val path = data.getString(KEY_PATH)
        val prompts = data.getStringArrayList(KEY_PROMPTS).orEmpty()
        val systems = data.getStringArrayList(KEY_SYSTEMS).orEmpty()
        val out = ArrayList<String>()
        var error: String? = null
        val started = SystemClock.elapsedRealtime()
        if (path == null) {
            error = "no model"
        } else {
            try {
                // Never two copies of the model at once: use the shake screen's if it's loaded.
                val shared = warm
                val engine = shared ?: load(path)
                try {
                    prompts.forEachIndexed { i, p ->
                        out += runCatching { ask(engine, systems.getOrNull(i) ?: ModelPrompt.SYSTEM, p) }.getOrElse { e ->
                            Log.w(TAG, "one message failed: ${e.javaClass.simpleName}")
                            ""
                        }
                    }
                } finally {
                    if (shared == null) runCatching { engine.close() }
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
        /** Load the model now and keep it until [MSG_COOL] or everyone lets go. */
        const val MSG_WARM = 3
        const val MSG_ASK = 4
        const val MSG_ANSWER = 5
        const val MSG_COOL = 6
        const val KEY_PATH = "path"
        const val KEY_PROMPTS = "prompts"
        const val KEY_SYSTEMS = "systems"
        const val KEY_OUTPUTS = "outputs"
        const val KEY_ERROR = "error"
        const val KEY_MS = "ms"
        const val KEY_SYSTEM = "system"
        const val KEY_PROMPT = "prompt"
        const val KEY_OUTPUT = "output"
    }
}
