package dev.landen.env.settings

import android.content.ComponentName
import android.content.Context
import android.content.Intent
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
import dev.landen.env.core.AppContainer
import dev.landen.env.core.ui.Dimens
import dev.landen.env.core.ui.EnvPanel
import dev.landen.env.share.ShareActivity
import dev.landen.env.status.StatusReport
import dev.landen.env.status.Used

/** The whole report, word for word as it's shared, with Share under it. Nothing leaves the phone until you pick where it goes. */
@Composable
internal fun StatusPage(c: AppContainer, onBack: () -> Unit) {
    val context = LocalContext.current
    val returns = rememberReturns()
    var text by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(returns) {
        // You may have just fixed something in Android's settings, so coming back reads it again.
        val report = StatusReport(context.applicationContext, c)
        if (text == null) report.freshen()
        text = report.write()
    }
    EnvPanel(
        title = SettingsPage.Status.title,
        onBack = onBack,
        bottomBar = {
            Row(Modifier.fillMaxWidth().padding(horizontal = Dimens.ScreenPad, vertical = 12.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                val t = text
                OutlinedButton(onClick = { t?.let { context.copy("Phone Env status", it) } }, enabled = t != null, modifier = Modifier.heightIn(min = 52.dp)) { Text("Copy") }
                Button(onClick = { if (t != null && context.shareStatus(t)) c.uses.add(Used.Status) }, enabled = t != null, modifier = Modifier.weight(1f).heightIn(min = 52.dp)) { Text("Share") }
            }
        },
    ) {
        Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(bottom = 16.dp)) {
            PageText("Tap Share and pick Claude Duet. If it isn't there, tap Copy and paste it in the chat.")
            PageText("This is all of it. Your messages, people, notes, to-dos and places aren't in here.")
            PageCard {
                val t = text
                if (t == null) Small("Checking…")
                else SelectionContainer { Text(t, style = MaterialTheme.typography.bodySmall) }
            }
        }
    }
}

/** Android's own share sheet, without Phone Env in it. */
internal fun Context.shareStatus(text: String): Boolean = runCatching { startActivity(statusIntent(text)) }.isSuccess

internal fun Context.statusIntent(text: String): Intent = Intent.createChooser(
    Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text).putExtra(Intent.EXTRA_TITLE, "Phone Env status"),
    null,
).putExtra(Intent.EXTRA_EXCLUDE_COMPONENTS, arrayOf(ComponentName(this, ShareActivity::class.java)))
