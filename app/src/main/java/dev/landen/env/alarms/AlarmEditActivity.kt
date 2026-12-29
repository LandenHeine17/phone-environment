package dev.landen.env.alarms

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.media.RingtoneManager
import android.net.Uri
import android.os.Bundle
import android.text.format.DateFormat
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.landen.env.EnvApp
import dev.landen.env.alarms.challenge.CodeCamera
import dev.landen.env.alarms.ring.RingActivity
import dev.landen.env.alarms.ring.Ringer
import dev.landen.env.core.theme.EnvTheme
import dev.landen.env.core.ui.LocalHapticsOn
import dev.landen.env.core.ui.rememberPermissionAsk
import java.time.ZoneId
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject

/** Makes or changes one alarm. Its own screen, because the time wheels and sliders need drags that would move Home's map. */
class AlarmEditActivity : ComponentActivity() {
    private val container get() = (application as EnvApp).container
    private val store get() = container.alarms

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
        )
        val id = intent.getIntExtra(ID, 0)
        val old = store.book.value.alarm(id)
        setContent {
            val settings by container.settings.state.collectAsStateWithLifecycle()
            val active by container.modes.active.collectAsStateWithLifecycle()
            EnvTheme(accent = if (settings.modeTint) Color(active.mode.accent) else null) {
                CompositionLocalProvider(LocalHapticsOn provides settings.haptics) {
                    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface)) { Editor(old) }
                }
            }
        }
    }

    @Composable
    private fun Editor(old: Alarm?) {
        val scope = rememberCoroutineScope()
        val book by store.book.collectAsStateWithLifecycle()
        val start = remember { old ?: Alarm(id = 0, hour = 7, minute = 0) }
        var a by rememberSaveable(stateSaver = Saver<Alarm, String>({ it.copy(id = it.id + 1).toJson().toString() }, { s -> Alarm.fromJson(JSONObject(s))?.let { it.copy(id = it.id - 1) } })) { mutableStateOf(start) }
        var leaving by remember { mutableStateOf(false) }
        var scanning by remember { mutableStateOf(false) }
        /** Codes the camera just saw, waiting for a name. */
        var scanned by remember { mutableStateOf<String?>(null) }
        var newCode by remember { mutableStateOf(0) }
        /** The challenge whose sheet is open. Kept here, so it's still there after scanning a code. */
        val setUp = remember { mutableStateOf<Pair<Int, Challenge>?>(null) }

        fun leave() { if (a != start) leaving = true else finish() }
        BackHandler { if (scanning) scanning = false else leave() }

        fun save() {
            store.now { now, zone -> save(a.copy(id = if (a.id == 0) nextId() else a.id, on = true, label = a.label.trim()), now, zone) }
            store.book.value.let { b -> (if (a.id == 0) b.alarms.lastOrNull() else b.alarm(a.id))?.let { b.armed[it.id] } }?.let {
                Toast.makeText(this, "Rings in ${AlarmTimes.until(System.currentTimeMillis(), it.at)}", Toast.LENGTH_SHORT).show()
            }
            scope.launch(Dispatchers.IO) { runCatching { Sounds.tidy(store) } }
            finish()
        }
        // Saved whatever the answer is; the Alarms page says what's missing.
        val askNotify = rememberPermissionAsk { save() }
        val askCamera = rememberPermissionAsk { ok -> if (ok) scanning = true else Toast.makeText(this, "Scanning needs the camera", Toast.LENGTH_SHORT).show() }
        var afterCamera by remember { mutableStateOf<Challenge?>(null) }
        val askCameraToTry = rememberPermissionAsk { ok -> val c = afterCamera; afterCamera = null; if (ok && c != null) RingActivity.tryOut(this, c) }

        val ringer = remember { Ringer(this, store) }
        DisposableEffect(Unit) { onDispose { ringer.stop() } }
        var hearing by remember { mutableStateOf<Alarm?>(null) }
        LaunchedEffect(hearing) {
            val h = hearing
            ringer.stop()
            if (h != null) {
                ringer.start(h.copy(ramp = 0, vibrate = false))
                delay(6_000)
                ringer.stop()
                hearing = null
            }
        }
        fun copied(uri: Uri, title: String?) {
            scope.launch {
                val got = withContext(Dispatchers.IO) { Sounds.copy(this@AlarmEditActivity, store, uri, title) }
                if (got == null) Toast.makeText(this@AlarmEditActivity, "Couldn't use that sound", Toast.LENGTH_SHORT).show()
                else {
                    a = a.copy(sound = got.first, soundName = got.second)
                    hearing = a
                }
            }
        }
        val phoneSounds = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
            @Suppress("DEPRECATION")
            val uri = r.data?.takeIf { r.resultCode == Activity.RESULT_OK }?.getParcelableExtra<Uri>(RingtoneManager.EXTRA_RINGTONE_PICKED_URI)
            if (uri != null) copied(uri, runCatching { RingtoneManager.getRingtone(this, uri)?.getTitle(this) }.getOrNull())
        }
        val files = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> if (uri != null) copied(uri, null) }

        if (scanning) Box(Modifier.fillMaxSize().safeDrawingPadding()) {
            CodeCamera(
                title = "Scan the code to use",
                body = "Any barcode or QR code: shampoo, cereal, a book. Pick one that's away from your bed.",
                onStuck = { why -> Toast.makeText(this@AlarmEditActivity, why, Toast.LENGTH_SHORT).show(); scanning = false },
            ) { raw -> if (scanned == null) scanned = raw.first() }
        } else AlarmEditor(
            a, book, isNew = old == null, now = System.currentTimeMillis(), zone = ZoneId.systemDefault(), h24 = DateFormat.is24HourFormat(this),
            newCode = newCode,
            hearing = hearing != null,
            setUp = setUp,
            on = object : EditorEvents {
                override fun change(next: Alarm) { a = next }
                override fun cancel() = leave()
                override fun save() = askNotify(listOf(Manifest.permission.POST_NOTIFICATIONS))
                override fun hear(next: Alarm?) { hearing = next }
                override fun phoneSounds() {
                    hearing = null
                    runCatching {
                        phoneSounds.launch(Intent(RingtoneManager.ACTION_RINGTONE_PICKER).putExtra(RingtoneManager.EXTRA_RINGTONE_TYPE, RingtoneManager.TYPE_ALARM).putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_SILENT, false).putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_DEFAULT, false))
                    }
                }
                override fun fileSound() { hearing = null; runCatching { files.launch(arrayOf("audio/*")) } }
                override fun scanNew() = askCamera(listOf(Manifest.permission.CAMERA))
                override fun forgetCode(id: Int) { store.change { b -> b.copy(codes = b.codes.filter { it.id != id }) } }
                override fun tryOut(c: Challenge) {
                    hearing = null
                    if (c.kind.needsCamera) { afterCamera = c; askCameraToTry(listOf(Manifest.permission.CAMERA)) } else RingActivity.tryOut(this@AlarmEditActivity, c)
                }
                override fun needCamera() = askCameraToTry(listOf(Manifest.permission.CAMERA))
            },
        )

        scanned?.let { raw ->
            var name by remember(raw) { mutableStateOf(store.book.value.codes.firstOrNull { it.print == SavedCode.print(raw) }?.name.orEmpty()) }
            AlertDialog(
                onDismissRequest = { scanned = null },
                title = { Text("Got it") },
                text = { OutlinedTextField(name, onValueChange = { name = it.take(40) }, singleLine = true, label = { Text("What is it?") }, placeholder = { Text("Shampoo") }) },
                confirmButton = {
                    TextButton(onClick = {
                        val print = SavedCode.print(raw)
                        store.change { b ->
                            val same = b.codes.firstOrNull { it.print == print }
                            val code = SavedCode(same?.id ?: ((b.codes.maxOfOrNull { it.id } ?: 0) + 1), name.trim().ifBlank { "My code" }, print)
                            newCode = code.id
                            b.copy(codes = b.codes.filter { it.id != code.id } + code)
                        }
                        scanned = null
                        scanning = false
                    }) { Text("Use this one") }
                },
                dismissButton = { TextButton(onClick = { scanned = null }) { Text("Scan again") } },
            )
        }
        if (leaving) AlertDialog(
            onDismissRequest = { leaving = false },
            title = { Text(if (old == null) "Leave without this alarm?" else "Leave without saving?") },
            confirmButton = { TextButton(onClick = { leaving = false; save() }) { Text("Save") } },
            dismissButton = { TextButton(onClick = { finish() }) { Text("Don't save") } },
        )
    }

    companion object {
        private const val ID = "id"

        fun open(context: Context, id: Int) {
            runCatching { context.startActivity(Intent(context, AlarmEditActivity::class.java).putExtra(ID, id).apply { if (context !is Activity) addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) }) }
        }
    }
}
