package dev.landen.env.voice

import android.Manifest
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.speech.RecognitionListener
import android.speech.RecognitionService
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import java.util.Locale

/**
 * Listens with Android's own speech recognizer, inside the app: an app's name, a command, or a whole
 * feedback note. Uses the on-phone recognizer when there is one, so what you say stays on the phone. A
 * feedback note starts with the recognizer behind Android's voice box, asked the way the voice box asks it:
 * on a phone where the other way heard nothing, the voice box did.
 * When the speech service drops out it starts over by itself a few times ([SpeechRetry]), and when it
 * doesn't answer at all this doesn't wait for it forever.
 * Main thread only.
 */
class VoiceInput(
    private val context: Context,
    private val kind: Kind,
    private val events: Events,
    private val ears: Ears = AndroidEars(context, kind.likeBox),
) {

    /** What you're about to say, and how long a pause ends it. */
    enum class Kind(
        val freeForm: Boolean,
        val silenceMs: Long,
        val maybeDoneMs: Long?,
        /** Recognizers sometimes end with nothing after showing words all along. In a note those words are what you said. */
        val keepsWords: Boolean = false,
        /** Starts with the voice box's own recognizer, with nothing extra in the question. */
        val likeBox: Boolean = false,
    ) {
        AppName(freeForm = false, silenceMs = 900, maybeDoneMs = 700),
        Command(freeForm = true, silenceMs = 1_600, maybeDoneMs = 1_200),
        Dictation(freeForm = true, silenceMs = 2_500, maybeDoneMs = null, keepsWords = true, likeBox = true),
    }

    interface Events {
        /** Asked the recognizer to listen; [onListening] follows once it does. */
        fun onStarting() {}
        fun onListening() {}
        /** Whose recognizer it is, just before [onListening]: "Google", "this phone", or "" for any other. */
        fun onWho(who: String) {}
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
        /** How it ended, for the counts in Share status. */
        fun onEnd(end: SpeechEnd) {}
        /** One recognizer's turn is over. There can be a few before [onEnd]. */
        fun onTry(t: SpeechTry) {}
    }

    private val main = Handler(Looper.getMainLooper())
    private val retry = SpeechRetry()
    private var ear: Ear? = null
    private var talking = false
    /** What it has understood so far. */
    private var words: String? = null
    /** It heard a voice, whether or not it made words of it. */
    private var loud = false
    private val phoneEar = PhoneEar(context)
    /** The on-phone recognizer made nothing of it just now, so the regular one is having a go. */
    private var second = false
    /** You tapped stop: it doesn't start over by itself after that. */
    private var stopped = false
    private var onDeviceNow = false
    private var turn: Turn? = null

    /** What one recognizer did, for Share status. */
    private inner class Turn(val who: String) {
        val began = SystemClock.elapsedRealtime()
        var readyAt = 0L
        var shown = 0
        /** It says how loud it is at all. */
        var measures = false
        fun over(error: Int, heard: Boolean) {
            val now = SystemClock.elapsedRealtime()
            turn = null
            events.onTry(SpeechTry(kind, who, error, if (readyAt == 0L) -1 else readyAt - began, now - began, if (!measures) null else loud, shown, heard))
        }
    }
    private var ready = false
    /** You stopped talking (or tapped stop): only its answer is still to come. */
    private var ending = false

    /** Names to lean toward (Android 13+ recognizers that support it). */
    var hints: List<String> = emptyList()

    var listening = false
        private set

    val available: Boolean get() = ears.onDevice || ears.regular

    fun start() {
        cancel()
        retry.fresh()
        listening = true
        second = false
        stopped = false
        events.onStarting()
        open(onDevice = ears.onDevice && !retry.noLanguagePack && ((!phoneEar.skip && !kind.likeBox) || !ears.regular))
    }

    // --- Not waiting forever ---

    private val late = Runnable { whenLate?.invoke() }
    private var whenLate: (() -> Unit)? = null

    private fun expect(withinMs: Long, otherwise: () -> Unit) {
        main.removeCallbacks(late)
        whenLate = otherwise
        main.postDelayed(late, withinMs)
    }

    /** It's done: with the words it has, or with nothing. */
    private fun finish(error: Int) {
        val heard = words?.takeIf { kind.keepsWords }
        turn?.over(error, heard != null)
        drop()
        ended()
        if (heard != null) {
            gotWords()
            events.onEnd(SpeechEnd(SpeechEnd.How.Kept, error, onDeviceNow))
            events.onHeard(listOf(heard))
        } else {
            if (onDeviceNow && (loud || error == SpeechRecognizer.ERROR_NO_MATCH)) phoneEar.missed()
            events.onEnd(SpeechEnd(SpeechEnd.How.Nothing, error, onDeviceNow))
            events.onNothing()
        }
    }

    private fun gotWords() {
        if (onDeviceNow) phoneEar.heard() else if (second) phoneEar.otherHeard()
    }

    private fun drop() {
        main.removeCallbacks(late)
        ear?.close()
        ear = null
    }

    private fun open(onDevice: Boolean) {
        ear?.close()
        // Whichever was asked for, or the one this phone has.
        val use = if (onDevice) ears.onDevice else !ears.regular && ears.onDevice && !retry.noLanguagePack
        val e = if (use || ears.regular) ears.open(use) else null
        ear = e
        talking = false
        words = null
        loud = false
        onDeviceNow = use
        if (e == null) return fail(SpeechProblem.NoService, 0)
        turn = Turn(e.name)
        ending = false
        ready = false
        val listener = Listener(e, use)
        expect(READY_MS) { listener.noAnswer() }
        runCatching { e.listen(intent(plain = kind.likeBox && !use), listener) }.onFailure { fail(SpeechProblem.Dropped, 0) }
    }

    /** Stop and keep what was heard so far (a final result still arrives). */
    fun stop() {
        // Between two tries there's nothing to finish.
        val e = ear?.takeIf { ready } ?: return cancel()
        ending = true
        stopped = true
        e.stop()
        expect(LAST_WORDS_MS) { finish(SpeechEnd.NO_ANSWER) }
    }

    fun cancel() {
        turn?.over(SpeechEnd.STOPPED, heard = false)
        main.removeCallbacksAndMessages(null)
        drop()
        ended()
    }

    private fun ended() {
        if (!listening) return
        listening = false
        events.onStopped()
    }

    private fun fail(problem: SpeechProblem, error: Int) {
        turn?.over(error, heard = false)
        drop()
        ended()
        events.onEnd(SpeechEnd(SpeechEnd.How.Problem, error, onDeviceNow))
        events.onProblem(problem)
    }

    private fun intent(plain: Boolean): Intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
        putExtra(
            RecognizerIntent.EXTRA_LANGUAGE_MODEL,
            if (kind.freeForm) RecognizerIntent.LANGUAGE_MODEL_FREE_FORM else RecognizerIntent.LANGUAGE_MODEL_WEB_SEARCH,
        )
        putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
        if (plain) return@apply
        putExtra(RecognizerIntent.EXTRA_LANGUAGE, languageTag(Locale.getDefault()))
        putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 5)
        putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, context.packageName)
        putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, kind.silenceMs)
        kind.maybeDoneMs?.let { putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, it) }
        if (hints.isNotEmpty()) putStringArrayListExtra(RecognizerIntent.EXTRA_BIASING_STRINGS, ArrayList(hints.take(200)))
    }

    private inner class Listener(private val from: Ear, private val onDevice: Boolean) : RecognitionListener {
        /** A recognizer that was already replaced can still call back late; it's ignored. */
        private val current get() = ear === from

        override fun onReadyForSpeech(params: Bundle?) {
            if (!current) return
            ready = true
            turn?.readyAt = SystemClock.elapsedRealtime()
            goesOn()
            events.onWho(if ("google" in from.name) "Google" else if (from.name == ON_PHONE) "this phone" else "")
            events.onListening()
        }
        override fun onBeginningOfSpeech() { if (current) { talking = true; goesOn() } }
        override fun onRmsChanged(rmsdB: Float) {
            if (!current) return
            turn?.measures = true
            val level = ((rmsdB + 2f) / 12f).coerceIn(0f, 1f)
            if (level > LOUD) { loud = true; goesOn() }
            events.onLevel(level)
        }
        override fun onBufferReceived(buffer: ByteArray?) {}
        override fun onEndOfSpeech() {
            if (!current || ending) return
            ending = true
            expect(RESULT_MS) { finish(SpeechEnd.NO_ANSWER) }
        }
        override fun onEvent(eventType: Int, params: Bundle?) {}

        override fun onPartialResults(partialResults: Bundle?) {
            if (!current) return
            guesses(partialResults).firstOrNull()?.let {
                talking = true
                turn?.let { t -> t.shown++ }
                words = it
                goesOn()
                events.onPartial(it)
            }
        }

        override fun onResults(results: Bundle?) {
            if (!current) return
            val heard = guesses(results)
            if (heard.isEmpty()) return if (wordless(SpeechRecognizer.ERROR_NO_MATCH)) trySecond(0) else finish(0)
            turn?.over(0, heard = true)
            // Let go right away: a recognizer that's only closed when the next one opens can take that one down with it.
            drop()
            ended()
            gotWords()
            events.onEnd(SpeechEnd(SpeechEnd.How.Heard, 0, onDevice))
            events.onHeard(heard)
        }

        private fun goesOn() { if (!ending) expect(QUIET_MS) { finish(SpeechEnd.NO_ANSWER) } }

        private val other get() = if (onDevice) ears.regular else ears.onDevice

        /** Not even "ready" came back. */
        fun noAnswer() { if (current) next(retry.noAnswer(onDevice, other), SpeechEnd.NO_ANSWER) }

        override fun onError(error: Int) {
            if (current) if (wordless(error)) trySecond(error) else next(retry.after(error, onDevice, ears.allowed, other), error)
        }

        /**
         * On some phones the on-phone recognizer runs fine and never makes a word of anything. Until it has shown that
         * it can, "no match" from it means the regular one gets your sentence too.
         */
        private fun wordless(error: Int) = onDevice && words == null && !second && !stopped && ears.regular && !phoneEar.works &&
            (error == SpeechRecognizer.ERROR_NO_MATCH || error == SpeechRecognizer.ERROR_SPEECH_TIMEOUT && loud)

        private fun trySecond(error: Int) {
            phoneEar.missed()
            turn?.over(error, heard = false)
            second = true
            events.onStartedOver()
            drop()
            main.postDelayed({ open(onDevice = false) }, 250)
        }

        private fun next(next: SpeechRetry.Next, error: Int) {
            when (next) {
                SpeechRetry.Next.Nothing -> finish(error)
                is SpeechRetry.Next.GiveUp -> fail(next.problem, error)
                is SpeechRetry.Next.Again -> {
                    turn?.over(error, heard = false)
                    if (talking) events.onStartedOver()
                    drop()
                    main.postDelayed({ open(next.onDevice) }, next.waitMs)
                }
            }
        }
    }

    private fun guesses(b: Bundle?): List<String> =
        b?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION).orEmpty().map { it.trim() }.filter { it.isNotEmpty() }

    companion object {
        /** How long the recognizer gets to say it's ready. Loading its language for the first time takes a few seconds. */
        const val READY_MS = 8_000L
        /** With no new word for this long it has stopped listening without saying so. */
        const val QUIET_MS = 25_000L
        /** From the end of your sentence to its words. */
        const val RESULT_MS = 10_000L
        /** The same after you tap stop. */
        const val LAST_WORDS_MS = 4_000L
        private const val LOUD = 0.5f
        const val ON_PHONE = "on-phone"

        /** "en-US", without what Android adds for your units and calendar ("en-US-u-mu-fahrenhe"): recognizers don't know those. */
        fun languageTag(l: Locale): String = runCatching { Locale.Builder().setLocale(l).clearExtensions().build() }.getOrDefault(l).toLanguageTag()

        /** Android's own speech popup, for when listening inside the app doesn't work (it needs no microphone permission here). */
        fun popup(prompt: String): Intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            .putExtra(RecognizerIntent.EXTRA_PROMPT, prompt)
    }
}

/** One connection to a speech recognizer. */
interface Ear {
    /** Whose it is, for Share status. */
    val name: String get() = ""
    fun listen(intent: Intent, listener: RecognitionListener)
    fun stop()
    fun close()
}

/** The recognizers this phone has, behind an interface so the retries are tested without one. */
interface Ears {
    val onDevice: Boolean
    val regular: Boolean
    /** Phone Env may use the microphone. */
    val allowed: Boolean
    fun open(onDevice: Boolean): Ear?
}

private class AndroidEars(private val context: Context, private val likeBox: Boolean) : Ears {
    /** The voice box belongs to an app, and that app's recognizer listens for the voice box. Null: it has none to offer. */
    private val box: ComponentName? by lazy {
        runCatching {
            val pm = context.packageManager
            val intent = VoiceInput.popup("")
            val apps = listOfNotNull(intent.resolveActivity(pm)?.packageName) + pm.queryIntentActivities(intent, 0).map { it.activityInfo.packageName }
            val services = pm.queryIntentServices(Intent(RecognitionService.SERVICE_INTERFACE), 0).map { it.serviceInfo }.filter { it.exported }
            // With more than one voice box Android asks which, and then the first one that can listen here will do.
            apps.firstNotNullOfOrNull { app -> services.firstOrNull { it.packageName == app } }?.let { ComponentName(it.packageName, it.name) }
        }.getOrNull()
    }

    private fun default(): String = runCatching {
        Settings.Secure.getString(context.contentResolver, "voice_recognition_service")?.substringBefore('/')
    }.getOrNull().orEmpty().ifEmpty { "the default one" }

    override val onDevice: Boolean get() = runCatching { SpeechRecognizer.isOnDeviceRecognitionAvailable(context) }.getOrDefault(false)
    override val regular: Boolean get() = runCatching { SpeechRecognizer.isRecognitionAvailable(context) }.getOrDefault(false)

    override val allowed: Boolean get() = context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

    override fun open(onDevice: Boolean): Ear? = runCatching {
        val from = if (likeBox && !onDevice) box else null
        val r = when {
            onDevice -> SpeechRecognizer.createOnDeviceSpeechRecognizer(context)
            from != null -> SpeechRecognizer.createSpeechRecognizer(context, from)
            else -> SpeechRecognizer.createSpeechRecognizer(context)
        }
        object : Ear {
            override val name = if (onDevice) VoiceInput.ON_PHONE else from?.packageName ?: default()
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
