package dev.landen.env.voice

import android.app.Application
import android.content.Intent
import android.os.Bundle
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.SpeechRecognizer
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.Duration

/** Error 11 and friends: the speech service drops out, and listening starts over by itself. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class VoiceInputTest {
    private class PretendEars(override val onDevice: Boolean = true, override val regular: Boolean = true, override val allowed: Boolean = true) : Ears {
        val opened = ArrayList<Boolean>()
        var closed = 0
        lateinit var listener: RecognitionListener
        override fun open(onDevice: Boolean): Ear {
            opened += onDevice
            return object : Ear {
                override fun listen(intent: Intent, listener: RecognitionListener) { this@PretendEars.listener = listener }
                override fun stop() {}
                override fun close() { closed++ }
            }
        }
    }

    private class Heard : VoiceInput.Events {
        var starting = 0
        var stopped = 0
        val ends = ArrayList<SpeechEnd>()
        override fun onStarting() { starting++ }
        override fun onStopped() { stopped++ }
        override fun onEnd(end: SpeechEnd) { ends += end }
        var guesses: List<String>? = null
        var nothing = 0
        var problem: SpeechProblem? = null
        var startedOver = 0
        override fun onHeard(guesses: List<String>) { this.guesses = guesses }
        override fun onNothing() { nothing++ }
        override fun onProblem(problem: SpeechProblem) { this.problem = problem }
        override fun onStartedOver() { startedOver++ }
    }

    private fun words(vararg s: String) = Bundle().apply { putStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION, arrayListOf(*s)) }
    private fun letTimePass() = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(2))
    private fun input(ears: Ears, heard: Heard) = VoiceInput(ApplicationProvider.getApplicationContext(), VoiceInput.Kind.Command, heard, ears)

    @Test fun droppingOutMidSentenceListensAgain() {
        val ears = PretendEars()
        val heard = Heard()
        val input = input(ears, heard)
        input.start()
        ears.listener.onPartialResults(words("add a timer"))
        ears.listener.onError(SpeechRecognizer.ERROR_SERVER_DISCONNECTED)
        letTimePass()
        assertEquals(1, heard.startedOver)
        assertEquals(null, heard.problem)
        assertEquals(2, ears.opened.size)
        assertTrue(input.listening)
        ears.listener.onResults(words("add a timer for 5 minutes"))
        assertEquals(listOf("add a timer for 5 minutes"), heard.guesses)
        assertFalse(input.listening)
    }

    @Test fun itGivesUpInPlainWordsAfterAFewTries() {
        val ears = PretendEars()
        val heard = Heard()
        input(ears, heard).start()
        repeat(SpeechRetry.MAX + 1) {
            assertEquals(null, heard.problem)
            ears.listener.onError(SpeechRecognizer.ERROR_SERVER_DISCONNECTED)
            letTimePass()
        }
        assertEquals(SpeechProblem.Dropped, heard.problem)
        assertFalse(SpeechProblem.Dropped.message.contains("11"))
        // Both recognizers got a turn, and every connection was let go.
        assertTrue(true in ears.opened && false in ears.opened)
        assertEquals(1 + SpeechRetry.MAX, ears.opened.size)
        assertTrue(ears.closed >= ears.opened.size)
    }

    @Test fun aNewTryStartsTheCountOver() {
        val retry = SpeechRetry()
        repeat(SpeechRetry.MAX) { assertTrue(retry.after(SpeechRecognizer.ERROR_SERVER_DISCONNECTED, true) is SpeechRetry.Next.Again) }
        assertTrue(retry.after(SpeechRecognizer.ERROR_SERVER_DISCONNECTED, true) is SpeechRetry.Next.GiveUp)
        retry.fresh()
        assertTrue(retry.after(SpeechRecognizer.ERROR_SERVER_DISCONNECTED, true) is SpeechRetry.Next.Again)
    }

    @Test fun silenceIsNotAnError() {
        val ears = PretendEars()
        val heard = Heard()
        input(ears, heard).start()
        ears.listener.onError(SpeechRecognizer.ERROR_SPEECH_TIMEOUT)
        assertEquals(1, heard.nothing)
        assertEquals(1, ears.opened.size)
    }

    @Test fun aMissingLanguagePackIsRemembered() {
        val ears = PretendEars()
        val heard = Heard()
        val input = input(ears, heard)
        input.start()
        ears.listener.onError(SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE)
        letTimePass()
        input.start()
        assertEquals(listOf(true, false, false), ears.opened)
    }

    /** Error 9 also means the recognizer's own app may not use the mic. It used to blame this app, without trying the other one. */
    @Test fun aRecognizerWithoutTheMicGivesWayToTheOther() {
        val ears = PretendEars()
        val heard = Heard()
        input(ears, heard).start()
        ears.listener.onError(SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS)
        letTimePass()
        assertEquals(listOf(true, false), ears.opened)
        ears.listener.onError(SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS)
        letTimePass()
        assertEquals(2, ears.opened.size)
        assertEquals(SpeechProblem.NoMicThere, heard.problem)
    }

    @Test fun withoutTheMicItselfItSaysSo() {
        val ears = PretendEars(allowed = false)
        val heard = Heard()
        input(ears, heard).start()
        ears.listener.onError(SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS)
        letTimePass()
        assertEquals(1, ears.opened.size)
        assertEquals(SpeechProblem.NoMic, heard.problem)
    }

    @Test fun closingWhileItWaitsStaysClosed() {
        val ears = PretendEars()
        val heard = Heard()
        val input = input(ears, heard)
        input.start()
        ears.listener.onError(SpeechRecognizer.ERROR_SERVER_DISCONNECTED)
        input.cancel()
        letTimePass()
        assertEquals(1, ears.opened.size)
        assertFalse(input.listening)
    }

    @Test fun aPhoneWithoutSpeechSaysSo() {
        val heard = Heard()
        input(PretendEars(onDevice = false, regular = false), heard).start()
        assertEquals(SpeechProblem.NoService, heard.problem)
    }

    private fun note(ears: Ears, heard: Heard) = VoiceInput(ApplicationProvider.getApplicationContext(), VoiceInput.Kind.Dictation, heard, ears)
    private fun passTime(ms: Long) = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ms))

    /** The words showed while you spoke, and then the recognizer ended with nothing: they used to vanish. */
    @Test fun aNoteKeepsTheWordsItShowed() {
        for (ending in listOf<(RecognitionListener) -> Unit>({ it.onResults(words()) }, { it.onResults(words(" ")) }, { it.onError(SpeechRecognizer.ERROR_NO_MATCH) }, { it.onError(SpeechRecognizer.ERROR_SPEECH_TIMEOUT) })) {
            val ears = PretendEars()
            val heard = Heard()
            val input = note(ears, heard)
            input.start()
            ears.listener.onReadyForSpeech(null)
            ears.listener.onPartialResults(words("the button is too small"))
            ending(ears.listener)
            assertEquals(listOf("the button is too small"), heard.guesses)
            assertEquals(0, heard.nothing)
            assertEquals(SpeechEnd.How.Kept, heard.ends.single().how)
            assertFalse(input.listening)
        }
    }

    /** A command isn't a note: half a command could do the wrong thing. */
    @Test fun aCommandDoesNot() {
        val ears = PretendEars()
        val heard = Heard()
        input(ears, heard).start()
        ears.listener.onPartialResults(words("call"))
        ears.listener.onError(SpeechRecognizer.ERROR_NO_MATCH)
        assertEquals(null, heard.guesses)
        assertEquals(1, heard.nothing)
    }

    @Test fun aRecognizerThatNeverAnswersIsSwappedAndThenItSaysSo() {
        val ears = PretendEars()
        val heard = Heard()
        val input = note(ears, heard)
        input.start()
        assertEquals("you see it's trying", 1, heard.starting)
        passTime(VoiceInput.READY_MS + 1_000)
        assertEquals(listOf(true, false), ears.opened)
        passTime(VoiceInput.READY_MS + 1_000)
        assertEquals(SpeechProblem.NoAnswer, heard.problem)
        assertEquals(SpeechEnd.NO_ANSWER, heard.ends.single().error)
        assertEquals(1, heard.stopped)
        assertFalse(input.listening)
    }

    @Test fun stopAlwaysEnds() {
        val ears = PretendEars()
        val heard = Heard()
        val input = note(ears, heard)
        input.start()
        ears.listener.onReadyForSpeech(null)
        ears.listener.onPartialResults(words("the button"))
        input.stop()
        ears.listener.onPartialResults(words("the button is too small"))
        passTime(VoiceInput.LAST_WORDS_MS + 500)
        assertEquals(listOf("the button is too small"), heard.guesses)
        assertFalse(input.listening)
    }

    /** Some recognizers show no words on the way, only how loud you are. A long note isn't cut off. */
    @Test fun aLongNoteWithoutWordsOnTheWayGoesOn() {
        val ears = PretendEars()
        val heard = Heard()
        val input = note(ears, heard)
        input.start()
        ears.listener.onReadyForSpeech(null)
        repeat(12) { ears.listener.onRmsChanged(8f); passTime(10_000) }
        assertTrue(input.listening)
        ears.listener.onResults(words("a very long note"))
        assertEquals(listOf("a very long note"), heard.guesses)
    }

    @Test fun anOnPhoneRecognizerThatHearsYouButNoWordsGivesWay() {
        val ears = PretendEars()
        val input = note(ears, Heard())
        repeat(3) {
            input.start()
            ears.listener.onReadyForSpeech(null)
            ears.listener.onRmsChanged(9f)
            ears.listener.onError(SpeechRecognizer.ERROR_NO_MATCH)
        }
        assertEquals(listOf(true, true, false), ears.opened)
    }

    @Test fun itAsksForPlainEnglish() {
        assertEquals("en-US", VoiceInput.languageTag(java.util.Locale.forLanguageTag("en-US-u-mu-fahrenhe-fw-sun")))
        assertEquals("en-US", VoiceInput.languageTag(java.util.Locale.US))
    }
}
