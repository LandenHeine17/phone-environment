package dev.landen.env.voice

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.media.AudioManager
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.os.PowerManager
import android.os.VibrationEffect
import android.os.Vibrator
import android.util.Log
import dev.landen.env.core.SafeModeStore
import dev.landen.env.core.SettingsStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * Watches for two quick wrist twists and opens the voice launcher.
 *
 * Battery: the gyroscope is only read while the screen is on, the setting is on and safe mode is
 * off. Screen off unregisters it right away. A small foreground service ([TwistService]) keeps the
 * process counted as running, so readings keep coming over other apps and on the lock screen
 * (screen on). Not during a call, and not while the voice launcher is already up.
 */
class TwistWatcher(
    context: Context,
    private val settings: SettingsStore,
    private val safeMode: SafeModeStore,
    scope: CoroutineScope,
) {
    private val app = context.applicationContext
    private val main = Handler(Looper.getMainLooper())
    private val sensors = app.getSystemService(SensorManager::class.java)
    private val gyro: Sensor? = sensors?.getDefaultSensor(Sensor.TYPE_GYROSCOPE)
    private val power = app.getSystemService(PowerManager::class.java)
    private val audio = app.getSystemService(AudioManager::class.java)
    private val detector = TwistDetector()
    private var thread: HandlerThread? = null
    private var registered = false
    private var receiverOn = false

    /** True while the gyroscope is being read (for Setup). */
    private val _listening = MutableStateFlow(false)
    val listening: StateFlow<Boolean> = _listening.asStateFlow()

    /** When a double twist last opened the voice launcher (for Setup). */
    private val _lastTwist = MutableStateFlow(0L)
    val lastTwist: StateFlow<Long> = _lastTwist.asStateFlow()

    /** Set by the voice launcher while it's on screen. */
    @Volatile
    var voiceShowing = false
        set(value) {
            field = value
            sync()
        }

    val hasGyroscope: Boolean get() = gyro != null

    private val screenReceiver = object : BroadcastReceiver() {
        override fun onReceive(c: Context?, intent: Intent?) = sync()
    }

    private val listener = object : SensorEventListener {
        override fun onSensorChanged(e: SensorEvent) {
            if (e.values.size < 3) return
            if (detector.onReading(e.timestamp, e.values[0], e.values[1], e.values[2])) main.post { fire() }
        }
        override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}
    }

    /** True while the keep-alive service is up (for Setup). */
    private val _keptAlive = MutableStateFlow(false)
    val keptAlive: StateFlow<Boolean> = _keptAlive.asStateFlow()
    private var serviceAsked = false

    /** Called by [TwistService] when it starts or stops. */
    fun serviceRunning(running: Boolean) {
        _keptAlive.value = running
        if (!running) serviceAsked = false
    }

    init {
        scope.launch {
            combine(settings.state, safeMode.on) { s, safe -> Triple(s.voiceTwist, s.voiceTwistSensitivity, safe) }
                .distinctUntilChanged()
                .collect { sync() }
        }
    }

    fun sync() {
        main.post { syncNow() }
    }

    private fun syncNow() {
        val s = settings.current
        val screenOn = runCatching { power.isInteractive }.getOrDefault(false)
        val plan = TwistPlan.decide(
            settingOn = s.voiceTwist,
            safeMode = safeMode.isOn,
            hasGyro = gyro != null,
            screenOn = screenOn,
            voiceShowing = voiceShowing,
        )
        // The screen on/off receiver lives as long as the feature is on.
        if (plan.keepAlive && !receiverOn) {
            runCatching {
                val f = IntentFilter().apply {
                    addAction(Intent.ACTION_SCREEN_ON)
                    addAction(Intent.ACTION_SCREEN_OFF)
                    addAction(Intent.ACTION_USER_PRESENT)
                }
                app.registerReceiver(screenReceiver, f, Context.RECEIVER_NOT_EXPORTED)
                receiverOn = true
            }.onFailure { Log.w(TAG, "screen receiver failed", it) }
        } else if (!plan.keepAlive && receiverOn) {
            runCatching { app.unregisterReceiver(screenReceiver) }
            receiverOn = false
        }
        // Keep the process counted as running, or Android stops the gyroscope readings once
        // Phone Env isn't on screen (build 49's "works once" bug). Android only lets this start
        // while Phone Env is on screen or exempt from battery limits, so every sync retries.
        if (plan.keepAlive && !_keptAlive.value && !serviceAsked) {
            serviceAsked = TwistService.start(app)
        } else if (!plan.keepAlive && (_keptAlive.value || serviceAsked)) {
            TwistService.stop(app)
            serviceAsked = false
        }
        val sens = TwistDetector.Sensitivity.of(s.voiceTwistSensitivity)
        if (detector.sensitivity != sens) detector.sensitivity = sens
        if (plan.readSensor && !registered) {
            val t = thread ?: HandlerThread("twist").also { it.start(); thread = it }
            registered = runCatching {
                sensors.registerListener(listener, gyro, SensorManager.SENSOR_DELAY_GAME, Handler(t.looper))
            }.getOrDefault(false)
            detector.reset()
        } else if (!plan.readSensor && registered) {
            runCatching { sensors.unregisterListener(listener) }
            registered = false
        }
        _listening.value = registered
    }

    private fun fire() {
        if (voiceShowing || !power.isInteractive) return
        // The mic is busy during a call.
        val mode = runCatching { audio.mode }.getOrDefault(AudioManager.MODE_NORMAL)
        if (mode == AudioManager.MODE_IN_CALL || mode == AudioManager.MODE_IN_COMMUNICATION || mode == AudioManager.MODE_RINGTONE) return
        _lastTwist.value = System.currentTimeMillis()
        if (settings.current.haptics) {
            runCatching {
                app.getSystemService(Vibrator::class.java)?.vibrate(VibrationEffect.createPredefined(VibrationEffect.EFFECT_HEAVY_CLICK))
            }
        }
        VoiceLaunchActivity.open(app, from = "twist")
    }

    companion object {
        private const val TAG = "EnvTwist"
    }
}
