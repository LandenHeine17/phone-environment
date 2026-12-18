package dev.landen.env.feedback

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import java.util.Locale

/**
 * Talk-to-type for feedback, using Android's own speech recognizer inside the app (no popup).
 * Prefers the on-device recognizer, so what you say stays on the phone; falls back to the regular
 * one if the on-device language pack isn't there. Must be used on the main thread.
 */
class SpeechInput(private val context: Context, private val events: Events) {

    interface Events {
        fun onListening()
        fun onLevel(level: Float)
        fun onPartial(text: String)
        fun onResult(text: String)
        /** [useDialog] = the in-app recognizer can't work here; use Android's speech popup instead. */
        fun onError(message: String, useDialog: Boolean)
        fun onStopped()
    }

    private var recognizer: SpeechRecognizer? = null
    private var onDeviceFailed = false
    var listening = false
        private set

    val inAppAvailable: Boolean
        get() = runCatching {
            SpeechRecognizer.isOnDeviceRecognitionAvailable(context) || SpeechRecognizer.isRecognitionAvailable(context)
        }.getOrDefault(false)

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
            events.onError("Speech isn't available in the app here.", useDialog = true)
            return
        }
        recognizer = r
        r.setRecognitionListener(Listener(onDevice))
        listening = true
        runCatching { r.startListening(recognizerIntent(context)) }.onFailure {
            listening = false
            events.onError("Couldn't start listening.", useDialog = true)
        }
    }

    /** Stop and keep what was heard so far (a final result still arrives). */
    fun stop() {
        runCatching { recognizer?.stopListening() }
    }

    fun cancel() {
        runCatching { recognizer?.cancel() }
        runCatching { recognizer?.destroy() }
        recognizer = null
        if (listening) {
            listening = false
            events.onStopped()
        }
    }

    fun destroy() = cancel()

    private inner class Listener(private val onDevice: Boolean) : RecognitionListener {
        override fun onReadyForSpeech(params: Bundle?) = events.onListening()
        override fun onBeginningOfSpeech() {}
        override fun onRmsChanged(rmsdB: Float) = events.onLevel(((rmsdB + 2f) / 12f).coerceIn(0f, 1f))
        override fun onBufferReceived(buffer: ByteArray?) {}
        override fun onEndOfSpeech() {}
        override fun onEvent(eventType: Int, params: Bundle?) {}

        override fun onPartialResults(partialResults: Bundle?) {
            best(partialResults)?.let { events.onPartial(it) }
        }

        override fun onResults(results: Bundle?) {
            listening = false
            best(results)?.let { events.onResult(it) } ?: events.onError("Didn't catch that. Try again?", useDialog = false)
            events.onStopped()
        }

        override fun onError(error: Int) {
            listening = false
            val languageMissing = error == SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED ||
                error == SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE
            if (onDevice && (languageMissing || error == SpeechRecognizer.ERROR_SERVER_DISCONNECTED || error == SpeechRecognizer.ERROR_CLIENT)) {
                // On-device speech isn't set up for this language: try the regular recognizer once.
                onDeviceFailed = true
                runCatching { recognizer?.destroy() }
                recognizer = null
                start()
                return
            }
            when (error) {
                SpeechRecognizer.ERROR_NO_MATCH, SpeechRecognizer.ERROR_SPEECH_TIMEOUT ->
                    events.onError("Didn't catch that. Try again?", useDialog = false)
                SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS ->
                    events.onError("Microphone permission is off.", useDialog = true)
                SpeechRecognizer.ERROR_NETWORK, SpeechRecognizer.ERROR_NETWORK_TIMEOUT ->
                    events.onError("Speech needs a connection right now. You can type instead.", useDialog = false)
                SpeechRecognizer.ERROR_RECOGNIZER_BUSY ->
                    events.onError("The speech service is busy. Try again in a second.", useDialog = false)
                else -> events.onError("Speech stopped (error $error).", useDialog = true)
            }
            events.onStopped()
        }
    }

    companion object {
        fun recognizerIntent(context: Context): Intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, Locale.getDefault().toLanguageTag())
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, context.packageName)
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 2_500L)
        }

        /** Android's own speech popup (needs no microphone permission for this app). */
        fun dialogIntent(): Intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_PROMPT, "Say your feedback")
        }

        fun best(b: Bundle?): String? =
            b?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()?.trim()?.ifEmpty { null }
    }
}
