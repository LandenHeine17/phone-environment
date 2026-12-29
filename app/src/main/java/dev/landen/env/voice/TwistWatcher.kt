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
 * Watches for two quick wrist twists (opens the voice launcher) and two quick chops (opens shake
 * commands). One watcher and one service for both, so they can't both fire for the same motion.
 *
 * Battery: the gyroscope (and, for the shake, the movement sensor) is only read while the screen is on, the setting is on and safe mode is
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

    /** Movement without gravity; phones without that sensor get gravity filtered out here. */
    private val movement: Sensor? = sensors?.getDefaultSensor(Sensor.TYPE_LINEAR_ACCELERATION) ?: sensors?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
    private val shake = ShakeDetector()
    private val gravity = FloatArray(3)
    private var gravityKnown = false
    private var movementRegistered = false
    /** Read on the sensor thread. */
    @Volatile private var twistOn = true
    @Volatile private var shakeOn = true
    private var thread: HandlerThread? = null
    private var registered = false
    private var receiverOn = false

    /** True while the gyroscope is being read (for Settings). */
    private val _listening = MutableStateFlow(false)
    val listening: StateFlow<Boolean> = _listening.asStateFlow()

    /** When a double twist last opened the voice launcher (for Settings). */
    private val _lastTwist = MutableStateFlow(0L)
    val lastTwist: StateFlow<Long> = _lastTwist.asStateFlow()

    /** Set by the voice launcher while it's on screen. */
    @Volatile
    var voiceShowing = false
        set(value) {
            field = value
            sync()
        }

    /** Set by the shake screen while it's up. */
    @Volatile
    var commandShowing = false
        set(value) {
            field = value
            sync()
        }

    /** Set while an alarm's screen is up: shaking the phone is for turning it off then. */
    @Volatile
    var alarmShowing = false
        set(value) {
            field = value
            sync()
        }

    val hasGyroscope: Boolean get() = gyro != null
    val canShake: Boolean get() = gyro != null && movement != null

    /** When a shake last opened the command screen (for Settings). */
    private val _lastShake = MutableStateFlow(0L)
    val lastShake: StateFlow<Long> = _lastShake.asStateFlow()

    /** True while shakes are being watched for (for Settings). */
    private val _shakeListening = MutableStateFlow(false)
    val shakeListening: StateFlow<Boolean> = _shakeListening.asStateFlow()

    private val screenReceiver = object : BroadcastReceiver() {
        override fun onReceive(c: Context?, intent: Intent?) = sync()
    }

    private val listener = object : SensorEventListener {
        override fun onSensorChanged(e: SensorEvent) {
            if (e.values.size < 3) return
            if (e.sensor.type != Sensor.TYPE_GYROSCOPE) {
                onMovement(e)
                return
            }
            if (shakeOn) shake.onTurn(e.timestamp, e.values[0], e.values[1], e.values[2])
            if (twistOn && detector.onReading(e.timestamp, e.values[0], e.values[1], e.values[2])) {
                shake.reset()
                main.post { fire() }
            }
        }

        private fun onMovement(e: SensorEvent) {
            if (!shakeOn) return
            var x = e.values[0]
            var y = e.values[1]
            var z = e.values[2]
            if (e.sensor.type == Sensor.TYPE_ACCELEROMETER) {
                val keep = if (gravityKnown) 0.96f else 0f
                gravityKnown = true
                gravity[0] = keep * gravity[0] + (1 - keep) * x
                gravity[1] = keep * gravity[1] + (1 - keep) * y
                gravity[2] = keep * gravity[2] + (1 - keep) * z
                x -= gravity[0]; y -= gravity[1]; z -= gravity[2]
            }
            if (shake.onMove(e.timestamp, x, y, z)) {
                detector.reset()
                main.post { fire(shaken = true) }
            }
        }

        override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}
    }

    /** True while the keep-alive service is up (for Settings). */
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
            combine(settings.state, safeMode.on) { s, safe ->
                listOf(s.voiceTwist, s.voiceTwistSensitivity, s.voiceShake, s.voiceShakeSensitivity, safe)
            }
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
            settingOn = s.voiceTwist || (s.voiceShake && canShake),
            safeMode = safeMode.isOn,
            hasGyro = gyro != null,
            screenOn = screenOn,
            voiceShowing = voiceShowing || commandShowing || alarmShowing,
        )
        twistOn = s.voiceTwist
        shakeOn = s.voiceShake && canShake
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
        val hard = ShakeDetector.Sensitivity.of(s.voiceShakeSensitivity)
        if (shake.sensitivity != hard) shake.sensitivity = hard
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
        val readMovement = registered && shakeOn
        if (readMovement && !movementRegistered) {
            shake.reset()
            gravityKnown = false
            movementRegistered = runCatching {
                sensors.registerListener(listener, movement, SensorManager.SENSOR_DELAY_GAME, Handler(thread!!.looper))
            }.getOrDefault(false)
        } else if (!readMovement && movementRegistered) {
            runCatching { sensors.unregisterListener(listener, movement) }
            movementRegistered = false
        }
        _listening.value = registered && twistOn
        _shakeListening.value = movementRegistered
    }

    private fun fire(shaken: Boolean = false) {
        if (voiceShowing || commandShowing || alarmShowing || !power.isInteractive) return
        // The mic is busy during a call.
        val mode = runCatching { audio.mode }.getOrDefault(AudioManager.MODE_NORMAL)
        if (mode == AudioManager.MODE_IN_CALL || mode == AudioManager.MODE_IN_COMMUNICATION || mode == AudioManager.MODE_RINGTONE) return
        if (shaken) _lastShake.value = System.currentTimeMillis() else _lastTwist.value = System.currentTimeMillis()
        if (settings.current.haptics) {
            runCatching {
                app.getSystemService(Vibrator::class.java)?.vibrate(VibrationEffect.createPredefined(VibrationEffect.EFFECT_HEAVY_CLICK))
            }
        }
        if (shaken) CommandActivity.open(app) else VoiceLaunchActivity.open(app, from = "twist")
    }

    companion object {
        private const val TAG = "EnvTwist"
    }
}
