package dev.landen.env.settings

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import dev.landen.env.home.AppEntry

/** A list of your apps to tick, with a search box. The ticked ones start at the top. */
@Composable
internal fun PickApps(title: String, apps: List<AppEntry>, ticked: Set<String>, onChange: (String, Boolean) -> Unit, onDone: () -> Unit) {
    var find by remember { mutableStateOf("") }
    // Sorted once, so a row doesn't jump away as you tick it.
    val sorted = remember(apps) { apps.sortedBy { it.packageName !in ticked } }
    val shown = remember(sorted, find) { sorted.filter { find.isBlank() || it.label.contains(find.trim(), ignoreCase = true) } }
    AlertDialog(
        onDismissRequest = onDone,
        confirmButton = { TextButton(onClick = onDone) { Text("Done") } },
        title = { Text(title) },
        text = {
            Column {
                OutlinedTextField(find, { find = it }, Modifier.fillMaxWidth(), label = { Text("Find an app") }, singleLine = true)
                LazyColumn(Modifier.heightIn(max = 380.dp)) {
                    items(shown, key = { it.packageName }) { app ->
                        AppCheck(app.label, null, checked = app.packageName in ticked) { on -> onChange(app.packageName, on) }
                    }
                }
            }
        },
    )
}
