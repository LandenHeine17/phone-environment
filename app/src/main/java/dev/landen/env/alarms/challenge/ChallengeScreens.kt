package dev.landen.env.alarms.challenge

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.media.AudioManager
import android.media.ToneGenerator
import android.util.Log
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import dev.landen.env.alarms.Challenge
import dev.landen.env.alarms.SavedCode
import dev.landen.env.core.ui.EnvIcons
import dev.landen.env.core.ui.rememberHaptics
import kotlinx.coroutines.delay

/**
 * One challenge on the whole screen. [onBusy] says you just did something for it (the alarm stays silent),
 * [onStuck] that it can't work here, with why; whoever shows this then offers something else.
 */
@Composable
fun ChallengeScreen(c: Challenge, codes: List<SavedCode>, onBusy: () -> Unit, onStuck: (String) -> Unit, onDone: () -> Unit) {
    when (c.kind) {
        Challenge.Kind.Math -> MathScreen(c, onBusy, onDone)
        Challenge.Kind.Shake -> ShakeScreen(c, onBusy, onStuck, onDone)
        Challenge.Kind.Scan -> ScanScreen(codes.firstOrNull { it.id == c.code }, onBusy, onStuck, onDone)
        Challenge.Kind.PushUps -> PushUpScreen(c, onBusy, onStuck, onDone)
    }
}

// --- Math ---

@Composable
fun MathScreen(c: Challenge, onBusy: () -> Unit, onDone: () -> Unit) {
    val haptics = rememberHaptics()
    var solved by remember { mutableIntStateOf(0) }
    var problem by remember { mutableStateOf(MathProblems.next(c.level)) }
    var typed by remember { mutableStateOf("") }
    var wrong by remember { mutableStateOf(false) }
    LaunchedEffect(wrong) { if (wrong) { delay(900); wrong = false; typed = "" } }
    fun check() {
        if (typed.isEmpty() || wrong) return
        if (typed.toIntOrNull() != problem.answer) { haptics.reject(); wrong = true; return }
        haptics.confirm()
        solved++
        typed = ""
        if (solved >= c.count) onDone() else problem = MathProblems.next(c.level, last = problem)
    }
    Column(Modifier.fillMaxSize().padding(horizontal = 24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        if (c.count > 1) Steps(solved, c.count)
        Spacer(Modifier.weight(1f))
        Text("${problem.question} =", style = MaterialTheme.typography.displayMedium, color = MaterialTheme.colorScheme.onSurface, textAlign = TextAlign.Center)
        Spacer(Modifier.height(12.dp))
        Text(
            if (wrong) "Not $typed" else typed.ifEmpty { "?" },
            style = MaterialTheme.typography.displayLarge,
            fontWeight = FontWeight.SemiBold,
            color = when { wrong -> MaterialTheme.colorScheme.error; typed.isEmpty() -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f); else -> MaterialTheme.colorScheme.primary },
        )
        Spacer(Modifier.weight(1f))
        Column(Modifier.widthIn(max = 420.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("123", "456", "789", "<0>").forEach { row ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    row.forEach { k ->
                        Key(k, Modifier.weight(1f)) {
                            onBusy()
                            when (k) {
                                '<' -> if (!wrong) typed = typed.dropLast(1)
                                '>' -> check()
                                else -> { haptics.tick(); if (!wrong && typed.length < 5) typed += k }
                            }
                        }
                    }
                }
            }
        }
        Spacer(Modifier.height(8.dp))
    }
}

@Composable
private fun Key(k: Char, modifier: Modifier, onClick: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val ok = k == '>'
    Box(
        modifier.heightIn(min = 64.dp).clip(RoundedCornerShape(22.dp)).background(if (ok) scheme.primary else scheme.surfaceContainerHighest).clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        when (k) {
            '<' -> Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Delete", tint = scheme.onSurface)
            '>' -> Icon(Icons.Filled.Check, contentDescription = "Check", tint = scheme.onPrimary)
            else -> Text("$k", style = MaterialTheme.typography.headlineSmall, color = scheme.onSurface)
        }
    }
}

@Composable
private fun Steps(done: Int, of: Int) {
    Column(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        LinearProgressIndicator(progress = { done / of.toFloat() }, modifier = Modifier.fillMaxWidth().height(6.dp).clip(CircleShape))
        Spacer(Modifier.height(8.dp))
        Text("${done + 1} of $of", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

// --- Shake ---

@Composable
fun ShakeScreen(c: Challenge, onBusy: () -> Unit, onStuck: (String) -> Unit, onDone: () -> Unit) {
    val context = LocalContext.current
    val haptics = rememberHaptics()
    var count by remember { mutableIntStateOf(0) }
    val busy by rememberUpdatedState(onBusy)
    val done by rememberUpdatedState(onDone)
    DisposableEffect(c) {
        val sensors = context.getSystemService(SensorManager::class.java)
        val plain = sensors?.getDefaultSensor(Sensor.TYPE_LINEAR_ACCELERATION)
        val sensor = plain ?: sensors?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
        val counter = ShakeCounter(c.level, gravityIncluded = plain == null)
        var over = false
        val listener = object : SensorEventListener {
            override fun onSensorChanged(e: SensorEvent) {
                if (over || e.values.size < 3 || !counter.onReading(e.timestamp, e.values[0], e.values[1], e.values[2])) return
                count = counter.count
                busy()
                if (count >= c.count) { over = true; haptics.confirm(); done() } else haptics.tick()
            }
            override fun onAccuracyChanged(s: Sensor?, a: Int) = Unit
        }
        val on = sensor != null && runCatching { sensors.registerListener(listener, sensor, SensorManager.SENSOR_DELAY_GAME) }.getOrDefault(false)
        if (!on) onStuck("This phone's motion sensor isn't answering.")
        onDispose { runCatching { sensors?.unregisterListener(listener) } }
    }
    Counter(count, c.count, "Shake it", listOf("A light shake counts.", "Shake it like you mean it.", "Hard. As hard as you can.")[c.level])
}

/** A ring that fills up around the number that's left. */
@Composable
private fun Counter(count: Int, of: Int, title: String, body: String) {
    val part by animateFloatAsState(count / of.toFloat(), label = "count")
    Column(Modifier.fillMaxSize().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        Box(contentAlignment = Alignment.Center) {
            CircularProgressIndicator(progress = { part }, modifier = Modifier.size(260.dp), strokeWidth = 14.dp, trackColor = MaterialTheme.colorScheme.surfaceContainerHighest)
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text("${(of - count).coerceAtLeast(0)}", style = MaterialTheme.typography.displayLarge, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurface)
                Text("to go", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        Spacer(Modifier.height(32.dp))
        Text(title, style = MaterialTheme.typography.headlineMedium, color = MaterialTheme.colorScheme.onSurface)
        Spacer(Modifier.height(6.dp))
        Text(body, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
    }
}

// --- Scan ---

@Composable
fun ScanScreen(code: SavedCode?, onBusy: () -> Unit, onStuck: (String) -> Unit, onDone: () -> Unit) {
    val haptics = rememberHaptics()
    var other by remember { mutableStateOf(false) }
    var over by remember { mutableStateOf(false) }
    if (code == null) {
        LaunchedEffect(Unit) { onStuck("The code for this alarm was removed.") }
        return
    }
    LaunchedEffect(other) { if (other) { delay(2_000); other = false } }
    CodeCamera(
        title = "Scan ${code.name}",
        body = if (other) "That's a different code." else "Hold the code you saved in front of the camera.",
        onStuck = onStuck,
    ) { raw ->
        if (over) return@CodeCamera
        if (raw.any { SavedCode.print(it) == code.print }) { over = true; haptics.confirm(); onDone() } else { onBusy(); other = true }
    }
}

/** The back camera with a light, looking for codes. Also used to save one. */
@Composable
fun CodeCamera(title: String, body: String, onStuck: (String) -> Unit, onCodes: (List<String>) -> Unit) {
    val context = LocalContext.current
    val eyes = remember { CodeEyes(context) }
    DisposableEffect(eyes) { onDispose { eyes.close() } }
    var torch by remember { mutableStateOf(false) }
    var hasTorch by remember { mutableStateOf(false) }
    var light by remember { mutableFloatStateOf(1f) }
    Column(Modifier.fillMaxSize().padding(horizontal = 20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Text(title, style = MaterialTheme.typography.headlineSmall, color = MaterialTheme.colorScheme.onSurface, textAlign = TextAlign.Center)
        Spacer(Modifier.height(4.dp))
        Text(
            if (!torch && hasTorch && light < DARK) "It's dark. Turn on the light." else body,
            style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(16.dp))
        Box(Modifier.weight(1f).fillMaxWidth().clip(RoundedCornerShape(28.dp)).background(Color.Black), contentAlignment = Alignment.Center) {
            CameraPane(eyes, front = false, torch = torch, sharp = true, modifier = Modifier.fillMaxSize(), onTorchThere = { hasTorch = it }, onLight = { light = it.brightness }, onProblem = onStuck) { _, raw -> if (raw.isNotEmpty()) onCodes(raw) }
            Canvas(Modifier.fillMaxWidth(0.72f).aspectRatio(1f)) {
                val s = size.minDimension
                val l = s * 0.16f
                for (x in listOf(0f, 1f)) for (y in listOf(0f, 1f)) {
                    val at = Offset(size.width * x, size.height * y)
                    val dx = if (x == 0f) l else -l
                    val dy = if (y == 0f) l else -l
                    drawLine(Color.White, at, at.copy(x = at.x + dx), 4.dp.toPx(), StrokeCap.Round)
                    drawLine(Color.White, at, at.copy(y = at.y + dy), 4.dp.toPx(), StrokeCap.Round)
                }
            }
            if (hasTorch) FilledTonalButton(onClick = { torch = !torch }, modifier = Modifier.align(Alignment.BottomCenter).padding(16.dp)) {
                Icon(EnvIcons.Bolt, contentDescription = null, modifier = Modifier.size(20.dp))
                Text(if (torch) "Light off" else "Light on", modifier = Modifier.padding(start = 8.dp))
            }
        }
        Spacer(Modifier.height(12.dp))
    }
}

/** Darker than this and the camera sees next to nothing. */
internal const val DARK = 0.10f

// --- Push-ups ---

@Composable
fun PushUpScreen(c: Challenge, onBusy: () -> Unit, onStuck: (String) -> Unit, onDone: () -> Unit) {
    val context = LocalContext.current
    val haptics = rememberHaptics()
    val eyes = remember { BodyEyes(context) }
    val counter = remember { PushUpCounter() }
    val beep = remember { runCatching { ToneGenerator(AudioManager.STREAM_ALARM, 70) }.getOrNull() }
    DisposableEffect(eyes) { onDispose { eyes.close(); runCatching { beep?.release() } } }
    var front by remember { mutableStateOf(true) }
    var count by remember { mutableIntStateOf(0) }
    var hint by remember { mutableStateOf(PushUpCounter.Hint.NoBody) }
    var body by remember { mutableStateOf<Body?>(null) }
    var light by remember { mutableStateOf(Light(1f, 1, 1)) }
    var over by remember { mutableStateOf(false) }
    val scheme = MaterialTheme.colorScheme
    Column(Modifier.fillMaxSize().padding(horizontal = 20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("$count of ${c.count}", style = MaterialTheme.typography.displaySmall, fontWeight = FontWeight.SemiBold, color = scheme.onSurface)
                Text(
                    when {
                        light.brightness < DARK -> "Too dark to see you. Turn a light on."
                        hint == PushUpCounter.Hint.NoBody -> "Lean the phone on something, low, and step back until your head and both hands are in the picture."
                        hint == PushUpCounter.Hint.GetReady -> "Arms straight to start."
                        hint == PushUpCounter.Hint.Down -> "Down"
                        else -> "Up"
                    },
                    style = MaterialTheme.typography.titleMedium, color = scheme.primary,
                )
            }
            IconButton(onClick = { front = !front }) { Icon(Icons.Filled.Refresh, contentDescription = "Other camera", tint = scheme.onSurface) }
        }
        Spacer(Modifier.height(12.dp))
        Box(Modifier.weight(1f).fillMaxWidth().clip(RoundedCornerShape(28.dp)).background(Color.Black)) {
            CameraPane(eyes, front = front, torch = false, sharp = false, modifier = Modifier.fillMaxSize(), onLight = { light = it }, onProblem = onStuck) { at, b ->
                if (over) return@CameraPane
                body = b
                if (Log.isLoggable("EnvArms", Log.DEBUG)) Log.d("EnvArms", "arms $at ${light.width} ${light.height} ${spots(b.left)} ${spots(b.right)}")
                if (counter.onArms(at, b.left, b.right)) {
                    count = counter.count
                    Log.i("EnvAlarms", "push-up $count")
                    haptics.confirm()
                    runCatching { beep?.startTone(ToneGenerator.TONE_PROP_BEEP, 120) }
                    if (count >= c.count) { over = true; onDone() }
                }
                // Going down and coming up count as doing something. Only lying in front of the camera doesn't.
                if (counter.hint != hint && counter.hint in setOf(PushUpCounter.Hint.Down, PushUpCounter.Hint.Up)) onBusy()
                hint = counter.hint
            }
            // What the tracker sees, on top of you, so you know it has you.
            Canvas(Modifier.fillMaxSize()) {
                val b = body ?: return@Canvas
                if (hint == PushUpCounter.Hint.NoBody) return@Canvas
                val scale = maxOf(size.width / light.width, size.height / light.height)
                val ox = (size.width - light.width * scale) / 2f
                val oy = (size.height - light.height * scale) / 2f
                fun at(s: Spot) = Offset((ox + s.x * scale).let { if (front) size.width - it else it }, oy + s.y * scale)
                b.lines.forEach { (p, q) -> drawLine(scheme.primary, at(p), at(q), 5.dp.toPx(), StrokeCap.Round) }
            }
        }
        Spacer(Modifier.height(12.dp))
    }
}

/** For tuning the counter with a test video: only written when `adb shell setprop log.tag.EnvArms DEBUG` asks for it. */
private fun spots(a: Arm?): String = if (a == null) "-" else listOf(a.shoulder.x, a.shoulder.y, a.elbow.x, a.elbow.y, a.wrist.x, a.wrist.y, a.sure * 100).joinToString(",") { "${it.toInt()}" }

/** The button row under a challenge. */
@Composable
fun CantDoThis(text: String, onClick: () -> Unit) {
    TextButton(onClick = onClick, modifier = Modifier.padding(vertical = 4.dp)) { Text(text, color = MaterialTheme.colorScheme.onSurfaceVariant) }
}

/** Filled button used on the ringing screen. */
@Composable
fun BigButton(text: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Button(onClick = onClick, modifier = modifier.fillMaxWidth().heightIn(min = 64.dp), shape = RoundedCornerShape(26.dp)) { Text(text, style = MaterialTheme.typography.titleLarge) }
}

/** Challenges that can't run on this phone right now, and why. Null = go ahead. */
fun whyNot(context: Context, c: Challenge): String? = when {
    !c.kind.needsCamera -> null
    context.getSystemService(android.os.UserManager::class.java)?.isUserUnlocked == false -> "The phone restarted and hasn't been unlocked since, so the camera part can't run yet."
    context.checkSelfPermission(android.Manifest.permission.CAMERA) != android.content.pm.PackageManager.PERMISSION_GRANTED -> "Phone Env isn't allowed to use the camera."
    !context.packageManager.hasSystemFeature(android.content.pm.PackageManager.FEATURE_CAMERA_ANY) -> "This phone has no camera."
    else -> null
}
