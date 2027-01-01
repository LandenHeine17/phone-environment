package dev.landen.env.settings

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.SystemClock
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import dev.landen.env.core.AppContainer
import dev.landen.env.core.ui.Dimens
import dev.landen.env.core.ui.EnvPanel
import dev.landen.env.share.ShareActivity
import dev.landen.env.status.StatusReport
import dev.landen.env.status.Used
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * The whole report, word for word as it's shared, with Share under it. Nothing leaves the phone until you pick where it goes.
 * Copy and Share read everything again first, so what you hand over is never older than the tap, however long the page was open.
 */
@Composable
internal fun StatusPage(c: AppContainer, onBack: () -> Unit) {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val returns = rememberReturns()
    val fresh = remember { FreshStatus(context.applicationContext, c) }
    // Which button is waiting for the new report, and whether that takes long enough to say so.
    var waiting by remember { mutableStateOf<String?>(null) }
    var slow by remember { mutableStateOf(false) }
    // You may have just fixed something in Android's settings, so coming back reads it again.
    LaunchedEffect(returns) { fresh.read() }
    LaunchedEffect(waiting) { slow = false; if (waiting != null) { delay(400); slow = true } }
    // Not tied to the page: a copy you asked for still gets made when you're already on your way to the chat.
    fun hand(button: String, over: (String) -> Unit) {
        waiting = button
        c.uses.add(Used.Status)
        c.appScope.launch(Dispatchers.Main) { try { over(fresh.read()) } finally { waiting = null } }
    }
    fun label(button: String) = if (slow && waiting == button) "Checking…" else button
    EnvPanel(
        title = SettingsPage.Status.title,
        onBack = onBack,
        bottomBar = {
            Row(Modifier.fillMaxWidth().padding(horizontal = Dimens.ScreenPad, vertical = 12.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                val ready = fresh.text != null && waiting == null
                OutlinedButton(onClick = { hand("Copy") { context.applicationContext.copy("Phone Env status", it) } }, enabled = ready, modifier = Modifier.heightIn(min = 52.dp)) { Text(label("Copy")) }
                Button(onClick = { hand("Share") { if (lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) context.shareStatus(it) } }, enabled = ready, modifier = Modifier.weight(1f).heightIn(min = 52.dp)) { Text(label("Share")) }
            }
        },
    ) {
        Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(bottom = 16.dp)) {
            PageText("Tap Share and pick Claude Duet. If it isn't there, tap Copy and paste it in the chat. Both check everything again first, so it's always up to date.")
            PageText("This is all of it. Your messages, people, notes, to-dos and places aren't in here.")
            PageCard {
                val t = fresh.text
                if (t == null) Small("Checking…")
                else SelectionContainer { Text(t, style = MaterialTheme.typography.bodySmall) }
            }
        }
    }
}

/** The report on the page. One reading at a time, so what's handed over is also what the page shows. */
private class FreshStatus(private val context: Context, private val c: AppContainer) {
    var text by mutableStateOf<String?>(null)
        private set
    private val turn = Mutex()
    private var askedAt: Long? = null

    suspend fun read(): String = turn.withLock {
        val report = StatusReport(context, c)
        // Everything on the phone is read every time. Gmail and Google Tasks are asked once a minute at most.
        val asked = askedAt
        if (asked == null || SystemClock.elapsedRealtime() - asked > 60_000) { report.freshen(); askedAt = SystemClock.elapsedRealtime() }
        report.write().also { text = it }
    }
}

/** Android's own share sheet, without Phone Env in it. */
internal fun Context.shareStatus(text: String): Boolean = runCatching { startActivity(statusIntent(text)) }.isSuccess

internal fun Context.statusIntent(text: String): Intent = Intent.createChooser(
    Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text).putExtra(Intent.EXTRA_TITLE, "Phone Env status"),
    null,
).putExtra(Intent.EXTRA_EXCLUDE_COMPONENTS, arrayOf(ComponentName(this, ShareActivity::class.java)))
