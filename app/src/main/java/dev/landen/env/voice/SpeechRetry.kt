package dev.landen.env.voice

import android.speech.SpeechRecognizer

/**
 * What to do when listening stops with an error. Android's speech service sometimes drops out in the
 * middle (error 11), is still busy with the last thing, or hasn't let go of the mic yet. Those are
 * worth another go with a fresh connection; a few times, then it says so. Pure, tested.
 */
class SpeechRetry {
    sealed interface Next {
        /** Listen again, after [waitMs] so the service can let go. */
        data class Again(val onDevice: Boolean, val waitMs: Long) : Next
        data object Nothing : Next
        data class GiveUp(val problem: SpeechProblem) : Next
    }

    private var retries = 0
    /** The on-phone language pack isn't there, so don't ask for it again. */
    var noLanguagePack = false
        private set

    /** A new "say something": the count starts over. */
    fun fresh() {
        retries = 0
        switched = false
    }

    /**
     * @param allowed this app may use the microphone.
     * @param other the phone has the other recognizer too.
     */
    fun after(error: Int, onDevice: Boolean, allowed: Boolean = false, other: Boolean = false): Next = when (error) {
        SpeechRecognizer.ERROR_NO_MATCH, SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> Next.Nothing
        SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED, SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE ->
            if (onDevice) {
                noLanguagePack = true
                Next.Again(onDevice = false, waitMs = 0)
            } else Next.GiveUp(SpeechProblem.Dropped)
        // Also what comes back when the recognizer's own app may not use the microphone.
        SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS ->
            if (!allowed) Next.GiveUp(SpeechProblem.NoMic) else switch(onDevice, other, SpeechProblem.NoMicThere)
        SpeechRecognizer.ERROR_NETWORK, SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> again(onDevice, SpeechProblem.NoConnection)
        SpeechRecognizer.ERROR_AUDIO -> again(onDevice, SpeechProblem.MicInUse)
        else -> again(onDevice, SpeechProblem.Dropped)
    }

    /** The recognizer never said it was ready. The other one gets a turn, if the phone has it; then it says so. */
    fun noAnswer(onDevice: Boolean, other: Boolean): Next = switch(onDevice, other, SpeechProblem.NoAnswer)

    private fun switch(onDevice: Boolean, other: Boolean, otherwise: SpeechProblem): Next {
        val use = !onDevice
        if (switched || !other || (use && noLanguagePack)) return Next.GiveUp(otherwise)
        switched = true
        return Next.Again(onDevice = use, waitMs = 250)
    }
    private var switched = false

    private fun again(onDevice: Boolean, otherwise: SpeechProblem): Next {
        if (retries >= MAX) return Next.GiveUp(otherwise)
        retries++
        // The same recognizer gets one more chance, then the other one.
        val next = if (retries == 1) onDevice else !onDevice
        return Next.Again(onDevice = next && !noLanguagePack, waitMs = 250L * retries)
    }

    companion object {
        const val MAX = 3
    }
}

/** Why listening couldn't go on, in plain words. */
enum class SpeechProblem(val message: String) {
    NoService("Speech recognition isn't available on this phone."),
    NoMic("The microphone is off for Phone Env."),
    NoMicThere("The microphone is off for the phone's speech app, not for Phone Env."),
    NoConnection("Speech needs a connection right now."),
    MicInUse("Something else is using the microphone."),
    NoAnswer("Android's speech service isn't answering."),
    Dropped("Android's speech service keeps stopping. Give it a few seconds and try again."),
}
