package dev.landen.env.debug

import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.os.PersistableBundle
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.landen.env.core.AppContainer
import dev.landen.env.core.SubScreen
import dev.landen.env.data.RawNotificationEntity
import dev.landen.env.feed.shortTime
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.emitAll
import org.json.JSONObject

/**
 * Every capture, newest first (redacted, kept 7 days). Tap one for every field.
 * "Copy as sample" gives you JSON for the sample injector: change names, numbers and text first.
 */
@Composable
fun RawLogScreen(container: AppContainer, onBack: () -> Unit) {
    val flow = remember { kotlinx.coroutines.flow.flow { emitAll(container.database().raw().observeRecent()) }.catch { emit(emptyList()) } }
    val items by flow.collectAsStateWithLifecycle(emptyList())
    var selected by remember { mutableStateOf<RawNotificationEntity?>(null) }

    val open = selected
    if (open != null) {
        RawDetail(open, onBack = { selected = null })
        return
    }
    SubScreen("Raw log (${items.size})", onBack) {
        if (items.isEmpty()) Text("Nothing captured yet. Is notification access on?", modifier = Modifier.padding(20.dp))
        LazyColumn {
            items(items, key = { it.id }) { raw ->
                Column(
                    Modifier
                        .fillMaxWidth()
                        .clickable { selected = raw }
                        .padding(horizontal = 20.dp, vertical = 8.dp),
                ) {
                    val flags = buildList {
                        if (raw.hadCode) add(if (raw.codeRedactedBySystem) "code hidden by Android" else "code redacted")
                        if (raw.skippedFromFeed) add("not in Feed")
                        if (raw.handlerError != null) add("handler error")
                        if (raw.source != "listener") add(raw.source)
                    }.joinToString(" · ")
                    Text("${shortTime(raw.receivedAt)} · ${raw.appLabel ?: raw.packageName}", style = MaterialTheme.typography.bodySmall)
                    Text(raw.title ?: "(no title)", style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (flags.isNotEmpty()) Text(flags, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                }
            }
        }
    }
}

@Composable
private fun RawDetail(raw: RawNotificationEntity, onBack: () -> Unit) {
    val context = LocalContext.current
    val pretty = remember(raw.id) { runCatching { JSONObject(raw.json).toString(2) }.getOrDefault(raw.json) }
    SubScreen(raw.appLabel ?: raw.packageName, onBack) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(20.dp)) {
            Text("package: ${raw.packageName}", fontFamily = FontFamily.Monospace, fontSize = 12.sp)
            Text("handler: ${raw.handler ?: "-"}${raw.handlerError?.let { "  (error: $it)" } ?: ""}", fontFamily = FontFamily.Monospace, fontSize = 12.sp)
            Text("source: ${raw.source}", fontFamily = FontFamily.Monospace, fontSize = 12.sp)
            OutlinedButton(
                onClick = {
                    val cm = context.getSystemService(ClipboardManager::class.java)
                    val clip = ClipData.newPlainText("sample", pretty).apply {
                        description.extras = PersistableBundle().apply { putBoolean(ClipDescription.EXTRA_IS_SENSITIVE, true) }
                    }
                    runCatching { cm?.setPrimaryClip(clip) }
                },
                modifier = Modifier.padding(vertical = 10.dp),
            ) { Text("Copy as sample JSON") }
            Text("Anonymize names, numbers and message text before saving it anywhere.", style = MaterialTheme.typography.bodySmall)
            Text(pretty, fontFamily = FontFamily.Monospace, fontSize = 12.sp, modifier = Modifier.padding(top = 10.dp))
        }
    }
}
