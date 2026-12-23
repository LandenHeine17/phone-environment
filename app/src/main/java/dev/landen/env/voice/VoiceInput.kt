package dev.landen.env.voice

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import java.util.Locale

/**
 * Listens with Android's own speech recognizer, inside the app: an app's name, a command, or a whole
 * feedback note. Uses the on-phone recognizer when there is one, so what you say stays on the phone.
 * When the speech service drops out it starts over by itself a few times ([SpeechRetry]).
 * Main thread only.
 */
class VoiceInput(
    private val context: Context,
    private val kind: Kind,
    private val events: Events,
    private val ears: Ears = AndroidEars(context),
) {

    /** What you're about to say, and how long a pause ends it. */
    enum class Kind(val freeForm: Boolean, val silenceMs: Long, val maybeDoneMs: Long?) {
        AppName(freeForm = false, silenceMs = 900, maybeDoneMs = 700),
        Command(freeForm = true, silenceMs = 1_600, maybeDoneMs = 1_200),
        Dictation(freeForm = true, silenceMs = 2_500, maybeDoneMs = null),
    }

    interface Events {
        fun onListening() {}
        fun onLevel(level: Float) {}
        fun onPartial(text: String) {}
        /** Every guess the recognizer has, best first. */
        fun onHeard(guesses: List<String>)
        /** Nothing usable was heard (silence, noise). */
        fun onNothing()
        fun onProblem(problem: SpeechProblem)
        /** The speech service dropped out while you were talking, and it's listening again: say it once more. */
        fun onStartedOver() {}
        /** Not listening any more, for whatever reason. */
        fun onStopped() {}
    }

    private val main = Handler(Looper.getMainLooper())
    private val retry = SpeechRetry()
    private var ear: Ear? = null
    private var talking = false

    /** Names to lean toward (Android 13+ recognizers that support it). */
    var hints: List<String> = emptyList()

    var listening = false
        private set

    val available: Boolean get() = ears.onDevice || ears.regular

    fun start() {
        cancel()
        retry.fresh()
        open(onDevice = ears.onDevice && !retry.noLanguagePack)
    }

    private fun open(onDevice: Boolean) {
        ear?.close()
        // Whichever was asked for, or the one this phone has.
        val use = if (onDevice) ears.onDevice else !ears.regular && ears.onDevice && !retry.noLanguagePack
        val e = if (use || ears.regular) ears.open(use) else null
        ear = e
        talking = false
        if (e == null) return fail(SpeechProblem.NoService)
        listening = true
        runCatching { e.listen(intent(), Listener(e, use)) }.onFailure { fail(SpeechProblem.Dropped) }
    }

    /** Stop and keep what was heard so far (a final result still arrives). */
    fun stop() {
        // Between two tries there's nothing to finish.
        ear?.stop() ?: cancel()
    }

    fun cancel() {
        main.removeCallbacksAndMessages(null)
        ear?.close()
        ear = null
        ended()
    }

    private fun ended() {
        if (!listening) return
        listening = false
        events.onStopped()
    }

    private fun fail(problem: SpeechProblem) {
        ear?.close()
        ear = null
        ended()
        events.onProblem(problem)
    }

    private fun intent(): Intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
        putExtra(
            RecognizerIntent.EXTRA_LANGUAGE_MODEL,
            if (kind.freeForm) RecognizerIntent.LANGUAGE_MODEL_FREE_FORM else RecognizerIntent.LANGUAGE_MODEL_WEB_SEARCH,
        )
        putExtra(RecognizerIntent.EXTRA_LANGUAGE, Locale.getDefault().toLanguageTag())
        putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
        putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 5)
        putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, context.packageName)
        putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, kind.silenceMs)
        kind.maybeDoneMs?.let { putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, it) }
        if (hints.isNotEmpty()) putStringArrayListExtra(RecognizerIntent.EXTRA_BIASING_STRINGS, ArrayList(hints.take(200)))
    }

    private inner class Listener(private val from: Ear, private val onDevice: Boolean) : RecognitionListener {
        /** A recognizer that was already replaced can still call back late; it's ignored. */
        private val current get() = ear === from

        override fun onReadyForSpeech(params: Bundle?) { if (current) events.onListening() }
        override fun onBeginningOfSpeech() { if (current) talking = true }
        override fun onRmsChanged(rmsdB: Float) { if (current) events.onLevel(((rmsdB + 2f) / 12f).coerceIn(0f, 1f)) }
        override fun onBufferReceived(buffer: ByteArray?) {}
        override fun onEndOfSpeech() {}
        override fun onEvent(eventType: Int, params: Bundle?) {}

        override fun onPartialResults(partialResults: Bundle?) {
            if (!current) return
            guesses(partialResults).firstOrNull()?.let {
                talking = true
                events.onPartial(it)
            }
        }

        override fun onResults(results: Bundle?) {
            if (!current) return
            val heard = guesses(results)
            ended()
            if (heard.isEmpty()) events.onNothing() else events.onHeard(heard)
        }

        override fun onError(error: Int) {
            if (!current) return
            when (val next = retry.after(error, onDevice)) {
                SpeechRetry.Next.Nothing -> { ended(); events.onNothing() }
                is SpeechRetry.Next.GiveUp -> fail(next.problem)
                is SpeechRetry.Next.Again -> {
                    if (talking) events.onStartedOver()
                    ear?.close()
                    ear = null
                    main.postDelayed({ open(next.onDevice) }, next.waitMs)
                }
            }
        }
    }

    private fun guesses(b: Bundle?): List<String> =
        b?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION).orEmpty().map { it.trim() }.filter { it.isNotEmpty() }

    companion object {
        /** Android's own speech popup, for when listening inside the app doesn't work (it needs no microphone permission here). */
        fun popup(prompt: String): Intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            .putExtra(RecognizerIntent.EXTRA_PROMPT, prompt)
    }
}

/** One connection to a speech recognizer. */
interface Ear {
    fun listen(intent: Intent, listener: RecognitionListener)
    fun stop()
    fun close()
}

/** The recognizers this phone has, behind an interface so the retries are tested without one. */
interface Ears {
    val onDevice: Boolean
    val regular: Boolean
    fun open(onDevice: Boolean): Ear?
}

private class AndroidEars(private val context: Context) : Ears {
    override val onDevice: Boolean get() = runCatching { SpeechRecognizer.isOnDeviceRecognitionAvailable(context) }.getOrDefault(false)
    override val regular: Boolean get() = runCatching { SpeechRecognizer.isRecognitionAvailable(context) }.getOrDefault(false)

    override fun open(onDevice: Boolean): Ear? = runCatching {
        val r = if (onDevice) SpeechRecognizer.createOnDeviceSpeechRecognizer(context) else SpeechRecognizer.createSpeechRecognizer(context)
        object : Ear {
            override fun listen(intent: Intent, listener: RecognitionListener) {
                r.setRecognitionListener(listener)
                r.startListening(intent)
            }
            override fun stop() { runCatching { r.stopListening() } }
            override fun close() {
                runCatching { r.cancel() }
                runCatching { r.destroy() }
            }
        }
    }.getOrNull()
}
