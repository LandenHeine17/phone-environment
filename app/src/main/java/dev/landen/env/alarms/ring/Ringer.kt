package dev.landen.env.alarms.ring

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaPlayer
import android.media.ToneGenerator
import android.os.SystemClock
import android.os.VibrationAttributes
import android.os.VibrationEffect
import android.os.VibratorManager
import android.util.Log
import dev.landen.env.alarms.Alarm
import dev.landen.env.alarms.AlarmStore
import dev.landen.env.alarms.Sounds
import kotlin.math.pow
import kotlin.math.roundToInt

/**
 * The noise. It plays as an alarm, so silent and vibrate mode don't touch it, always on the phone's own
 * speaker (also with headphones or a Bluetooth speaker connected), at the volume the alarm asks for: the
 * phone's alarm volume is set to that while it rings and put back afterwards.
 */
class Ringer(private val context: Context, private val store: AlarmStore) {
    private val audio = context.getSystemService(AudioManager::class.java)
    private val vibrator = context.getSystemService(VibratorManager::class.java)?.defaultVibrator
    private val saved = AlarmPrefs.of(context)
    private var player: MediaPlayer? = null
    private var tone: ToneGenerator? = null
    private var focus: AudioFocusRequest? = null
    private var alarm: Alarm? = null
    private var startedAt = 0L
    private var buzzing = false
    private var usage = AudioAttributes.USAGE_ALARM
    private var loudness = -1f
    /** Silent on purpose. */
    private var hushed = false

    val playing: Boolean get() = runCatching { player?.isPlaying == true }.getOrDefault(false) || tone != null

    fun start(a: Alarm) {
        stop()
        alarm = a
        startedAt = SystemClock.elapsedRealtime()
        takeVolume(a)
        usage = audibleUsage()
        focus = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT).setAudioAttributes(attributes()).build().also { runCatching { audio.requestAudioFocus(it) } }
        player = open(a.sound) ?: open(Sounds.DEFAULT)
        if (player == null) beep()
    }

    private fun attributes() = AudioAttributes.Builder().setUsage(usage).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build()

    /**
     * Do Not Disturb can be set to silence alarms too. You set this alarm on purpose, so then it plays as
     * media, or as the kind of sound screen readers make, whichever still gets through.
     */
    private fun audibleUsage(): Int {
        fun muted(stream: Int) = runCatching { audio.isStreamMute(stream) }.getOrDefault(false)
        return when {
            !muted(AudioManager.STREAM_ALARM) -> AudioAttributes.USAGE_ALARM
            !muted(AudioManager.STREAM_MUSIC) && audio.getStreamVolume(AudioManager.STREAM_MUSIC) > 0 -> AudioAttributes.USAGE_MEDIA
            else -> AudioAttributes.USAGE_ASSISTANCE_ACCESSIBILITY
        }.also { if (it != AudioAttributes.USAGE_ALARM) Log.w(TAG, "alarm sounds are silenced on this phone, playing as usage $it") }
    }

    private fun open(sound: String): MediaPlayer? {
        val p = MediaPlayer()
        return try {
            p.setAudioAttributes(attributes())
            val own = Sounds.file(store, sound)
            if (own != null) p.setDataSource(own.path)
            else context.resources.openRawResourceFd(Sounds.builtIn(sound).raw).use { p.setDataSource(it.fileDescriptor, it.startOffset, it.length) }
            p.isLooping = true
            p.setOnErrorListener { _, kind, extra ->
                Log.w(TAG, "the sound broke off ($kind, $extra)")
                if (player === p) { p.release(); player = if (sound != Sounds.DEFAULT) open(Sounds.DEFAULT) else null; loudness = -1f }
                true
            }
            p.prepare()
            audio.getDevices(AudioManager.GET_DEVICES_OUTPUTS).firstOrNull { it.type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER }?.let { p.setPreferredDevice(it) }
            p.setVolume(0f, 0f)
            p.start()
            p
        } catch (e: Exception) {
            Log.w(TAG, "a sound wouldn't open: ${e.javaClass.simpleName}")
            p.release()
            null
        }
    }

    /**
     * Called twice a second. [share] turns it down on a call; 0 is silent, while you're doing a challenge.
     * Also puts the volume back up if it was turned down, and starts the sound again if something stopped it.
     */
    fun level(share: Float, buzz: Boolean = true) {
        val a = alarm ?: return
        if (usage == AudioAttributes.USAGE_ALARM) {
            val want = target(a)
            if (audio.getStreamVolume(AudioManager.STREAM_ALARM) < want) runCatching { audio.setStreamVolume(AudioManager.STREAM_ALARM, want, 0) }
        }
        val v = (Loudness.at((SystemClock.elapsedRealtime() - startedAt) / 1000f, a.ramp) * share).coerceIn(0f, 1f)
        if (v != loudness) {
            loudness = v
            runCatching { player?.setVolume(v, v) }
        }
        if (share <= 0f) {
            if (!hushed) {
                hushed = true
                runCatching { player?.pause() }
                runCatching { tone?.stopTone() }
            }
        } else {
            val back = hushed
            hushed = false
            // Anything can have happened to a player that was waiting: one that won't go on is replaced.
            player?.let { p -> if (!goes(p)) { runCatching { p.release() }; player = open(a.sound) ?: open(Sounds.DEFAULT); runCatching { player?.setVolume(v, v) } } }
            if (player == null && (tone == null || back)) beep()
        }
        buzz(a.vibrate && buzz)
    }

    private fun goes(p: MediaPlayer): Boolean = runCatching { if (!p.isPlaying) p.start(); p.isPlaying }.getOrDefault(false)

    /** Not even our own sound plays: the phone's plainest beep, which needs no file and no decoder. */
    private fun beep() {
        Log.w(TAG, "no sound file plays, using a tone")
        runCatching { tone?.release() }
        tone = runCatching { ToneGenerator(AudioManager.STREAM_ALARM, ToneGenerator.MAX_VOLUME).also { it.startTone(ToneGenerator.TONE_CDMA_ALERT_CALL_GUARD) } }.getOrNull()
    }

    private fun buzz(on: Boolean) {
        if (on == buzzing) return
        buzzing = on
        runCatching {
            if (on) vibrator?.vibrate(
                VibrationEffect.createWaveform(longArrayOf(0, 600, 400, 600, 900), 0),
                VibrationAttributes.createForUsage(VibrationAttributes.USAGE_ALARM),
            ) else vibrator?.cancel()
        }
    }

    fun stop() {
        buzz(false)
        runCatching { player?.stop() }
        runCatching { player?.release() }
        player = null
        runCatching { tone?.stopTone(); tone?.release() }
        tone = null
        focus?.let { runCatching { audio.abandonAudioFocusRequest(it) } }
        focus = null
        alarm = null
        loudness = -1f
        hushed = false
        giveVolumeBack()
    }

    private fun target(a: Alarm): Int = (audio.getStreamMaxVolume(AudioManager.STREAM_ALARM) * a.volume / 100f).roundToInt().coerceAtLeast(1)

    private fun takeVolume(a: Alarm) {
        // Kept in a file: if the process ends while it rings, the next one still knows what to put back.
        if (!saved.contains(VOLUME)) saved.edit().putInt(VOLUME, audio.getStreamVolume(AudioManager.STREAM_ALARM)).apply()
        runCatching { audio.setStreamVolume(AudioManager.STREAM_ALARM, target(a), 0) }
    }

    fun giveVolumeBack() {
        if (!saved.contains(VOLUME)) return
        runCatching { audio.setStreamVolume(AudioManager.STREAM_ALARM, saved.getInt(VOLUME, 1).coerceAtLeast(1), 0) }
        saved.edit().remove(VOLUME).apply()
    }

    private companion object {
        const val TAG = "EnvAlarms"
        const val VOLUME = "volume_before"
    }
}

/** How loud, 0 to 1. Pure, tested. */
object Loudness {
    /** Starts where you can just hear it and climbs evenly to the ear. */
    fun at(seconds: Float, ramp: Int): Float {
        if (ramp <= 0 || seconds >= ramp) return 1f
        val t = (seconds / ramp).coerceIn(0f, 1f)
        return 10f.pow((-26f * (1f - t)) / 20f)
    }

    /** Back after a silence: up over a few seconds, so it doesn't make you drop the phone. */
    fun back(ms: Long): Float = (0.2f + 0.8f * ms / BACK_MS).coerceIn(0.2f, 1f)
    const val BACK_MS = 4_000L
    /** During a call, for the first [CALL_QUIET_MS]; a call you fell asleep on shouldn't keep it quiet. */
    const val CALL = 0.08f
    const val CALL_QUIET_MS = 60_000L
}
