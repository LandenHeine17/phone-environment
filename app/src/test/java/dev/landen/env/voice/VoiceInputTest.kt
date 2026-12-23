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
    private class PretendEars(override val onDevice: Boolean = true, override val regular: Boolean = true) : Ears {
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
}
