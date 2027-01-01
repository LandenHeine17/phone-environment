package dev.landen.env.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.landen.env.core.AppContainer
import dev.landen.env.core.ui.GroupDivider
import dev.landen.env.core.ui.RowGroup
import dev.landen.env.core.ui.SectionLabel
import dev.landen.env.core.ui.SettingRow
import dev.landen.env.immich.ImmichAlbum
import dev.landen.env.immich.ImmichClient
import dev.landen.env.immich.ImmichError
import dev.landen.env.immich.ImmichState
import dev.landen.env.immich.Place
import dev.landen.env.looks.Backdrop
import kotlinx.coroutines.launch

/** Connect to Immich, choose the album, then where its photos show. Picking them is a page of its own. */
@Composable
internal fun ImmichPage(c: AppContainer, nav: SettingsNav) {
    val s by c.immich.state.collectAsStateWithLifecycle()
    var changing by rememberSaveable { mutableStateOf(false) }
    var newKey by rememberSaveable { mutableStateOf(false) }
    Page(SettingsPage.Immich.title, nav::back, subtitle = "The album your wallpapers come from") {
        when {
            !s.connected -> Connect(c, "") {}
            newKey -> {
                Connect(c, s.address.orEmpty()) { newKey = false; c.appScope.launch { c.immich.sync() } }
                TextButton(onClick = { newKey = false }, Modifier.padding(horizontal = 12.dp)) { Text("Keep the one you have") }
            }
            s.albumId == null || changing -> Albums(c, s) { changing = false }
            else -> Showing(c, nav, s) { changing = true }
        }
        if (s.connected && !newKey) {
            TextButton(onClick = { newKey = true }, Modifier.padding(horizontal = 12.dp).padding(top = 8.dp)) { Text("Change the address or key") }
            Forget(c)
        }
    }
}

@Composable
private fun Connect(c: AppContainer, before: String, onDone: () -> Unit) {
    val scope = rememberCoroutineScope()
    var address by rememberSaveable { mutableStateOf(before) }
    // Not kept when Android closes the page: a key shouldn't lie around in saved state.
    var key by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var problem by remember { mutableStateOf<String?>(null) }
    PageCard {
        NumberedText(1, "In Immich, tap your picture, then Account Settings → API Keys → New API Key.")
        NumberedText(2, "Tick only these, so the key can look but never change anything: ${ImmichClient.PERMISSIONS.joinToString(", ")}.")
        NumberedText(3, "Paste the key here with your Immich address.")
        OutlinedTextField(
            address, { address = it }, Modifier.fillMaxWidth(),
            label = { Text("Immich address") },
            placeholder = { Text("https://photos.example.com") },
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, autoCorrectEnabled = false),
        )
        OutlinedTextField(
            key, { key = it }, Modifier.fillMaxWidth(),
            label = { Text("API key") },
            singleLine = true,
            visualTransformation = PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, autoCorrectEnabled = false),
        )
        Button(
            enabled = !busy && address.isNotBlank() && key.isNotBlank(),
            onClick = {
                busy = true
                problem = null
                scope.launch {
                    problem = c.immich.connect(address, key)
                    busy = false
                    if (problem == null) onDone()
                }
            },
        ) { Text(if (busy) "Looking for Immich…" else "Connect") }
        problem?.let { Small(it, MaterialTheme.colorScheme.error) }
        Small("The key is locked with your phone's own hardware and only ever sent to that address. A home or Tailscale address works too.")
    }
}

@Composable
private fun Albums(c: AppContainer, s: ImmichState, onDone: () -> Unit) {
    var tries by remember { mutableIntStateOf(0) }
    var found by remember { mutableStateOf<Result<List<ImmichAlbum>>?>(null) }
    LaunchedEffect(tries) {
        found = null
        found = c.immich.albums()
    }
    SectionLabel("Which album")
    val albums = found?.getOrNull()
    when {
        found == null -> PageText("Reading your albums…")
        albums == null -> {
            PageText((found?.exceptionOrNull() as? ImmichError)?.text ?: "Couldn't read your albums.", MaterialTheme.colorScheme.error)
            TextButton(onClick = { tries++ }, Modifier.padding(horizontal = 12.dp)) { Text("Try again") }
        }
        albums.isEmpty() -> PageText("There are no albums in your Immich yet. Make one there, then come back.")
        else -> RowGroup {
            albums.forEachIndexed { i, a ->
                if (i > 0) GroupDivider()
                Choice(a.name, photos(a.count), selected = a.id == s.albumId) {
                    // It's read in the background, also if you leave this page.
                    c.appScope.launch { c.immich.useAlbum(a) }
                    onDone()
                }
            }
        }
    }
    if (s.albumId != null) TextButton(onClick = onDone, Modifier.padding(horizontal = 12.dp)) { Text("Keep ${s.albumName ?: "the one you have"}") }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Showing(c: AppContainer, nav: SettingsNav, s: ImmichState, onChange: () -> Unit) {
    PageCard {
        Text(s.albumName ?: "Your album", style = MaterialTheme.typography.titleMedium)
        Small(syncLine(s))
        s.problem?.let { Small(it, MaterialTheme.colorScheme.error) }
        if (s.soft) Small("Your key can't download full photos, so these are Immich's smaller copies and look softer. Make a key with asset.download ticked and use it under Change the address or key.")
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            SyncNow(c, s)
            TextButton(onClick = onChange) { Text("Change album") }
        }
    }
    SectionLabel("Pick photos for")
    RowGroup {
        Place.entries.forEachIndexed { i, p ->
            if (i > 0) GroupDivider()
            SettingRow(p.title, subtitle = pickedLine(s.showing(p).size), icon = if (p == Place.Home) Icons.Filled.Home else Icons.Filled.Lock, enabled = s.photos.isNotEmpty(), onClick = { nav.pickPhotos(p) })
        }
    }
}

/** Said before the first photo goes up. */
internal const val LOCK_WARNING = "This replaces the picture on your lock screen now. Phone Env can't bring that one back, so make sure you still have it."

@Composable
private fun Forget(c: AppContainer) {
    var asking by remember { mutableStateOf(false) }
    TextButton(onClick = { asking = true }, Modifier.padding(horizontal = 12.dp)) { Text("Disconnect Immich") }
    if (asking) AlertDialog(
        onDismissRequest = { asking = false },
        title = { Text("Disconnect Immich?") },
        text = { Text("Phone Env forgets the address, the key and which photos you picked. Nothing changes in Immich.") },
        confirmButton = {
            TextButton(onClick = {
                asking = false
                if (c.looks.background.backdrop == Backdrop.Immich) c.looks.setBackground(c.looks.background.copy(backdrop = Backdrop.Tinted))
                if (c.lockScreen.state.value.source == Backdrop.Immich) c.lockScreen.use(null)
                c.appScope.launch { c.immich.disconnect() }
            }) { Text("Disconnect") }
        },
        dismissButton = { TextButton(onClick = { asking = false }) { Text("Cancel") } },
    )
}

/** The only thing that looks for new photos. It goes on if you leave the page. */
@Composable
internal fun SyncNow(c: AppContainer, s: ImmichState) {
    OutlinedButton(onClick = { c.appScope.launch { c.immich.sync() } }, enabled = s.albumId != null && !s.syncing) { Text(if (s.syncing) "Syncing…" else "Sync now") }
}

internal fun photos(n: Int) = if (n == 1) "1 photo" else "$n photos"

private fun pickedLine(n: Int) = when (n) { 0 -> "None picked yet"; 1 -> "1 photo picked"; else -> "$n photos picked" }

internal fun syncLine(s: ImmichState): String = when {
    s.syncing && s.photos.isEmpty() -> "Reading the album…"
    s.getting > 0 -> "${photos(s.photos.size)}. Copying ${s.getting} to your phone…"
    s.syncing -> "${photos(s.photos.size)}. Syncing…"
    s.syncedAt == 0L -> "Not read yet"
    s.waiting > 0 -> "${photos(s.waiting)} you picked ${if (s.waiting == 1) "isn't" else "aren't"} on your phone yet. Tap Sync now to get ${if (s.waiting == 1) "it" else "them"}."
    else -> "${photos(s.photos.size)}. Synced ${ago(s.syncedAt)}"
}
