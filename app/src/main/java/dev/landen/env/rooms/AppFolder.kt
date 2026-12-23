package dev.landen.env.rooms

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import dev.landen.env.home.AppIcon

/** A folder in the grid: its first four apps, small, on a glass tile. */
@Composable
internal fun FolderCell(folder: GridThing.Folder, modifier: Modifier) {
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        Column(
            Modifier
                .size(52.dp)
                .clip(RoundedCornerShape(16.dp))
                .background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.14f))
                .padding(6.dp),
            verticalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            folder.apps.take(4).chunked(2).forEach { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) { row.forEach { AppIcon(it, 18.dp) } }
            }
        }
        Spacer(Modifier.height(6.dp))
        CellLabel(folder.name)
    }
}

@Composable
internal fun CellLabel(text: String) = Text(
    text,
    style = MaterialTheme.typography.labelMedium,
    color = MaterialTheme.colorScheme.onSurface,
    maxLines = 1,
    overflow = TextOverflow.Ellipsis,
    textAlign = TextAlign.Center,
)

/** An open folder. While you're arranging, its name can change and apps can come out or go in. */
@Composable
internal fun FolderDialog(
    folder: GridThing.Folder,
    labels: Map<String, String>,
    editing: Boolean,
    onOpen: (String) -> Unit,
    onEdit: () -> Unit,
    onRename: (String) -> Unit,
    onTakeOut: (String) -> Unit,
    onAddApps: () -> Unit,
    onClose: () -> Unit,
) {
    var name by remember(folder.id) { mutableStateOf(folder.name) }
    fun close() {
        if (editing && name != folder.name) onRename(name)
        onClose()
    }
    Dialog(onDismissRequest = ::close) {
        Column(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(32.dp))
                .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                .padding(16.dp),
        ) {
            if (editing) OutlinedTextField(name, { name = it.take(24) }, Modifier.fillMaxWidth(), label = { Text("Folder name") }, singleLine = true)
            else Text(folder.name, style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp))
            Spacer(Modifier.height(8.dp))
            LazyVerticalGrid(GridCells.Fixed(4), Modifier.heightIn(max = 420.dp)) {
                items(folder.apps, key = { it }) { key ->
                    Box(Modifier.height(96.dp), contentAlignment = Alignment.Center) {
                        AppCell(key, labels[key].orEmpty(), Modifier.fillMaxWidth().clickable(enabled = !editing) { onOpen(key) }.padding(4.dp))
                        if (editing) {
                            Box(
                                Modifier.align(Alignment.TopStart).size(26.dp).clip(CircleShape).background(MaterialTheme.colorScheme.errorContainer).clickable { onTakeOut(key) },
                                contentAlignment = Alignment.Center,
                            ) { Icon(Icons.Filled.Close, contentDescription = "Take ${labels[key].orEmpty()} out", tint = MaterialTheme.colorScheme.onErrorContainer, modifier = Modifier.size(16.dp)) }
                        }
                    }
                }
            }
            if (folder.apps.isEmpty()) Text("Nothing in here yet.", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(8.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                if (editing) TextButton(onClick = onAddApps) { Text("Add apps") } else TextButton(onClick = onEdit) { Text("Edit") }
                TextButton(onClick = ::close) { Text("Done") }
            }
        }
    }
}
