package dev.landen.env.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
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
import dev.landen.env.core.ui.SwitchRow
import dev.landen.env.immich.ImmichAlbum
import dev.landen.env.immich.ImmichClient
import dev.landen.env.immich.ImmichError
import dev.landen.env.immich.ImmichState
import dev.landen.env.immich.LockScreen
import dev.landen.env.immich.LockState
import dev.landen.env.immich.Place
import dev.landen.env.looks.Backdrop
import dev.landen.env.looks.ModeLook
import dev.landen.env.looks.ModeLooksStore
import kotlinx.coroutines.launch

/** Connect to Immich, choose the album, then where its photos show. Picking them is a page of its own. */
@Composable
internal fun ImmichPage(c: AppContainer, nav: SettingsNav) {
    val s by c.immich.state.collectAsStateWithLifecycle()
    var changing by rememberSaveable { mutableStateOf(false) }
    var newKey by rememberSaveable { mutableStateOf(false) }
    Page(SettingsPage.Immich.title, nav::back, subtitle = "Only the ones you pick, at random") {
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
    val looks by c.looks.looks.collectAsStateWithLifecycle()
    val lock by c.lockScreen.state.collectAsStateWithLifecycle()
    val look = looks[ModeLooksStore.BACKGROUND] ?: ModeLook()
    val onHome = look.backdrop == Backdrop.Immich
    val home = s.showing(Place.Home).size
    val locked = s.showing(Place.Lock).size
    LaunchedEffect(Unit) { c.appScope.launch { c.immich.sync(maxAgeMs = 60_000) } }

    PageCard {
        Text(s.albumName ?: "Your album", style = MaterialTheme.typography.titleMedium)
        Small(syncLine(s))
        s.problem?.let { Small(it, MaterialTheme.colorScheme.error) }
        if (s.soft) Small("Your key can't download full photos, so these are Immich's smaller copies and look softer. Make a key with asset.download ticked and use it under Change the address or key.")
        Button(onClick = { nav.open(SettingsPage.ImmichPick) }, enabled = s.photos.isNotEmpty(), modifier = Modifier.fillMaxWidth()) { Text("Pick photos") }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = { c.appScope.launch { c.immich.sync() } }, enabled = !s.syncing) { Text("Sync now") }
            TextButton(onClick = onChange) { Text("Change album") }
        }
    }

    SectionLabel("Home")
    RowGroup {
        SwitchRow(
            "Show them on Home",
            checked = onHome,
            onCheckedChange = { on -> useOnHome(c, on) },
            subtitle = pickedLine(home),
        )
    }
    if (onHome) PageCard {
        Text("Next photo", style = MaterialTheme.typography.bodyLarge)
        EveryChips(look) { m -> c.looks.setBackground(c.looks.background.copy(albumEvery = m)) }
    }

    SectionLabel("Lock screen")
    RowGroup {
        SwitchRow(
            "Show them on the lock screen",
            checked = lock.on,
            onCheckedChange = { on -> c.lockScreen.turn(on) },
            subtitle = pickedLine(locked),
        )
    }
    PageCard {
        lock.problem?.let { Small(it, MaterialTheme.colorScheme.error) }
        if (lock.on) {
            Text("Next photo", style = MaterialTheme.typography.bodyLarge)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                LockScreen.EVERY.forEach { m ->
                    FilterChip(selected = lock.every == m, onClick = { c.lockScreen.every(m) }, label = { Text(when (m) { 0 -> "Each time it locks"; 60 -> "1 hour"; else -> "1 day" }) })
                }
            }
            if (locked > 1) TextButton(onClick = { c.appScope.launch { c.lockScreen.change() } }) { Text("Change it now") }
            Small("It changes just after the screen turns off. If you still see Samsung's own picture, turn off Dynamic Lock screen in Samsung's Settings → Wallpaper and style.")
        }
        Small(if (lock.on) "When you turn this off, the last photo stays until you choose another in Samsung's settings." else LOCK_WARNING)
    }
}

internal const val LOCK_WARNING = "This replaces the picture on your lock screen now. Phone Env can't bring that one back, so make sure you still have it."

internal fun useOnHome(c: AppContainer, on: Boolean) = c.looks.setBackground(c.looks.background.copy(backdrop = if (on) Backdrop.Immich else Backdrop.Tinted))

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
                if (c.looks.background.backdrop == Backdrop.Immich) useOnHome(c, false)
                c.lockScreen.turn(false)
                c.appScope.launch { c.immich.disconnect() }
            }) { Text("Disconnect") }
        },
        dismissButton = { TextButton(onClick = { asking = false }) { Text("Cancel") } },
    )
}

private fun photos(n: Int) = if (n == 1) "1 photo" else "$n photos"

private fun pickedLine(n: Int) = when (n) { 0 -> "None picked yet"; 1 -> "1 photo picked"; else -> "$n photos picked, one at random" }

internal fun syncLine(s: ImmichState): String = when {
    s.syncing && s.photos.isEmpty() -> "Reading the album…"
    s.getting > 0 -> "${photos(s.photos.size)}. Copying ${s.getting} to your phone…"
    s.syncing -> "${photos(s.photos.size)}. Syncing…"
    s.syncedAt == 0L -> "Not read yet"
    else -> "${photos(s.photos.size)}. Synced ${ago(s.syncedAt)}, and by itself a few times a day"
}

/** One line about the lock screen, for the row that leads here. */
internal fun lockLine(lock: LockState, s: ImmichState): String {
    val n = s.showing(Place.Lock).size
    return when {
        lock.on && n > 0 -> if (n == 1) "Your photo from Immich" else "$n photos from Immich, at random"
        lock.on -> "On, but no photos are picked"
        else -> "Pick photos for it from Immich"
    }
}
