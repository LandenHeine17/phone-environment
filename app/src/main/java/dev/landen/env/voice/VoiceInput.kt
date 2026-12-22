package dev.landen.env.voice

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import java.util.Locale

/**
 * Listens for one app name with Android's speech recognizer, on the phone when it can (falls back
 * to the regular recognizer once if the on-device language pack isn't there). Gives back every
 * guess the recognizer has, best first, so the matcher can pick the right app. Main thread only.
 */
class VoiceInput(
    private val context: Context,
    /** Shake commands: whole sentences, with a little more time to think mid-sentence. */
    private val sentences: Boolean = false,
    private val events: Events,
) {

    interface Events {
        fun onListening()
        fun onLevel(level: Float)
        fun onPartial(text: String)
        fun onHeard(guesses: List<String>)
        /** Nothing usable was heard (silence, noise). */
        fun onNothing()
        fun onProblem(message: String)
    }

    private var recognizer: SpeechRecognizer? = null
    private var onDeviceFailed = false
    /** App names to lean toward (Android 13+ recognizers that support it). */
    var hints: List<String> = emptyList()

    fun start() {
        cancel()
        val onDevice = !onDeviceFailed && runCatching { SpeechRecognizer.isOnDeviceRecognitionAvailable(context) }.getOrDefault(false)
        val r = runCatching {
            when {
                onDevice -> SpeechRecognizer.createOnDeviceSpeechRecognizer(context)
                SpeechRecognizer.isRecognitionAvailable(context) -> SpeechRecognizer.createSpeechRecognizer(context)
                else -> null
            }
        }.getOrNull()
        if (r == null) {
            events.onProblem("Speech recognition isn't available on this phone.")
            return
        }
        recognizer = r
        r.setRecognitionListener(Listener(onDevice))
        runCatching { r.startListening(intent()) }.onFailure { events.onProblem("Couldn't start listening.") }
    }

    fun cancel() {
        runCatching { recognizer?.cancel() }
        runCatching { recognizer?.destroy() }
        recognizer = null
    }

    private fun intent(): Intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
        putExtra(
            RecognizerIntent.EXTRA_LANGUAGE_MODEL,
            if (sentences) RecognizerIntent.LANGUAGE_MODEL_FREE_FORM else RecognizerIntent.LANGUAGE_MODEL_WEB_SEARCH,
        )
        putExtra(RecognizerIntent.EXTRA_LANGUAGE, Locale.getDefault().toLanguageTag())
        putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
        putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 5)
        putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, context.packageName)
        // App names are short: stop soon after you stop talking.
        putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, if (sentences) 1_600L else 900L)
        putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, if (sentences) 1_200L else 700L)
        if (hints.isNotEmpty()) putStringArrayListExtra(RecognizerIntent.EXTRA_BIASING_STRINGS, ArrayList(hints.take(200)))
    }

    private inner class Listener(private val onDevice: Boolean) : RecognitionListener {
        override fun onReadyForSpeech(params: Bundle?) = events.onListening()
        override fun onBeginningOfSpeech() {}
        override fun onRmsChanged(rmsdB: Float) = events.onLevel(((rmsdB + 2f) / 12f).coerceIn(0f, 1f))
        override fun onBufferReceived(buffer: ByteArray?) {}
        override fun onEndOfSpeech() {}
        override fun onEvent(eventType: Int, params: Bundle?) {}

        override fun onPartialResults(partialResults: Bundle?) {
            all(partialResults).firstOrNull()?.let { events.onPartial(it) }
        }

        override fun onResults(results: Bundle?) {
            val guesses = all(results)
            if (guesses.isEmpty()) events.onNothing() else events.onHeard(guesses)
        }

        override fun onError(error: Int) {
            val languageMissing = error == SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED ||
                error == SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE
            if (onDevice && (languageMissing || error == SpeechRecognizer.ERROR_SERVER_DISCONNECTED || error == SpeechRecognizer.ERROR_CLIENT)) {
                onDeviceFailed = true
                runCatching { recognizer?.destroy() }
                recognizer = null
                start()
                return
            }
            when (error) {
                SpeechRecognizer.ERROR_NO_MATCH, SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> events.onNothing()
                SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> events.onProblem("The microphone is off for Phone Env.")
                SpeechRecognizer.ERROR_NETWORK, SpeechRecognizer.ERROR_NETWORK_TIMEOUT ->
                    events.onProblem("Speech needs a connection right now.")
                SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> events.onProblem("The speech service is busy. Try again in a second.")
                SpeechRecognizer.ERROR_AUDIO -> events.onProblem("The microphone is in use by something else.")
                else -> events.onProblem("Speech stopped (error $error).")
            }
        }
    }

    private fun all(b: Bundle?): List<String> =
        b?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION).orEmpty().map { it.trim() }.filter { it.isNotEmpty() }
}
