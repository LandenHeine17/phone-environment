package dev.landen.env.modes

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.landen.env.core.AppContainer
import dev.landen.env.core.SubScreen
import dev.landen.env.home.AppEntry
import dev.landen.env.looks.Backdrop
import dev.landen.env.looks.ModeLook
import dev.landen.env.notifications.model.Section
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/** Color swatches for modes. Placeholders (your call). */
val MODE_COLORS = listOf(
    0xFF8AB4F8, 0xFFF28B82, 0xFFFDD663, 0xFF81C995, 0xFFC58AF9, 0xFFFF8BCB, 0xFF78D9EC, 0xFFFCAD70,
)

/** Edit one mode (null id = new). Changes save when you tap Save. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ModeEditScreen(container: AppContainer, modeId: Long?, onBack: () -> Unit) {
    val scope = rememberCoroutineScope()
    val apps by container.apps.apps.collectAsStateWithLifecycle()
    var loaded by remember { mutableStateOf(false) }
    var original by remember { mutableStateOf<Mode?>(null) }
    var name by remember { mutableStateOf("") }
    var accent by remember { mutableStateOf(MODE_COLORS.first()) }
    var priority by remember { mutableStateOf(30) }
    var ownPins by remember { mutableStateOf(false) }
    val pins = remember { mutableStateListOf<String>() }
    val hidden = remember { mutableStateListOf<String>() }
    val sections = remember { mutableStateListOf<Section>() }
    val cards = remember { mutableStateListOf<HomeCard>() }
    val rules = remember { mutableStateListOf<Rule>() }
    val deletedRules = remember { mutableStateListOf<Long>() }
    var error by remember { mutableStateOf<String?>(null) }
    var picker by remember { mutableStateOf<String?>(null) } // "pins" | "hidden"
    var ruleDialog by remember { mutableStateOf<Rule?>(null) }
    var addRuleMenu by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    var tempId by remember { mutableStateOf(-1L) }
    var look by remember { mutableStateOf(ModeLook()) }
    var photoUri by remember { mutableStateOf<android.net.Uri?>(null) }
    var removePhoto by remember { mutableStateOf(false) }
    // Album: a folder (Samsung Gallery albums are folders) or photos picked one by one.
    var albumTree by remember { mutableStateOf<android.net.Uri?>(null) }
    var albumPicks by remember { mutableStateOf<List<android.net.Uri>>(emptyList()) }
    var removeAlbum by remember { mutableStateOf(false) }
    var albumChoice by remember { mutableStateOf(false) }
    val resolver = LocalContext.current.contentResolver
    val folderPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) {
            albumTree = uri
            albumPicks = emptyList()
            removeAlbum = false
            look = look.copy(backdrop = Backdrop.Album)
        }
    }
    val photosPicker = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(dev.landen.env.looks.ModeLooksStore.MAX_ALBUM)) { uris ->
        if (uris.isNotEmpty()) {
            albumPicks = uris
            albumTree = null
            removeAlbum = false
            look = look.copy(backdrop = Backdrop.Album)
        }
    }
    val photoPicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) {
            photoUri = uri
            removePhoto = false
            look = look.copy(backdrop = Backdrop.Photo)
        }
    }

    // Lives here (not in the rule dialog) so the answer still lands after the dialog closes.
    val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
        if (result.values.any { !it }) error = "Without that permission the rule can't tell when to turn on. You can allow it later in Android settings → Apps → Phone Env → Permissions."
        container.modes.refreshSoon()
    }

    LaunchedEffect(modeId) {
        runCatching {
            val m = modeId?.let { id -> container.modeRepository.modes().firstOrNull { it.id == id } }
            original = m
            if (m != null) {
                name = m.name
                accent = m.accent
                priority = m.priority
                ownPins = m.pinnedApps != null
                pins.addAll(m.pinnedApps.orEmpty())
                hidden.addAll(m.hiddenApps)
                sections.addAll(m.breakthrough)
                cards.addAll(m.cards)
                rules.addAll(container.modeRepository.rules().filter { it.modeId == m.id })
                look = container.looks.get(m.id)
            } else {
                name = "New mode"
                sections.addAll(listOf(Section.People))
                cards.addAll(HomeCard.DEFAULT_ORDER)
            }
        }.onFailure { error = "Couldn't load this mode (storage problem)." }
        loaded = true
    }

    fun save() {
        scope.launch {
            runCatching {
                val base = original
                val mode = Mode(
                    id = base?.id ?: 0,
                    name = name.trim().ifEmpty { "Mode" },
                    accent = accent,
                    priority = if (base?.isDefault == true) 0 else priority,
                    pinnedApps = if (ownPins) pins.toList() else null,
                    hiddenApps = hidden.toSet(),
                    breakthrough = sections.toSet(),
                    cards = cards.toList(),
                    isDefault = base?.isDefault ?: false,
                    sortOrder = base?.sortOrder ?: 0,
                )
                val id = container.modeRepository.saveMode(mode)
                // From here on it's the saved mode, so saving again after a bad picture can't make a second one.
                original = mode.copy(id = id)
                deletedRules.forEach { container.modeRepository.deleteRule(it) }
                deletedRules.clear()
                if (!mode.isDefault) rules.toList().forEachIndexed { i, r ->
                    val rule = r.copy(id = if (r.id < 0) 0 else r.id, modeId = id)
                    rules[i] = rule.copy(id = container.modeRepository.saveRule(rule))
                }
                var problem: String? = null
                val pickedPhoto = photoUri
                if (pickedPhoto != null) {
                    if (!container.looks.savePhoto(id, pickedPhoto, resolver)) problem = "Couldn't use that picture."
                    photoUri = null
                } else if (removePhoto) {
                    container.looks.deletePhoto(id)
                }
                val tree = albumTree
                when {
                    tree != null -> container.looks.setAlbumFolder(id, tree, resolver)
                    albumPicks.isNotEmpty() -> if (container.looks.saveAlbumPhotos(id, albumPicks, resolver) == 0) {
                        problem = "Couldn't use those photos."
                        albumPicks = emptyList()
                    }
                    removeAlbum -> container.looks.deleteAlbum(id, resolver)
                }
                look = container.looks.withoutMissingPicture(id, look)
                container.looks.set(id, look)
                container.modes.refreshSoon()
                problem
            }.onSuccess { problem ->
                // Stay here when the picture didn't work, so the message can be read.
                if (problem == null) onBack() else error = "$problem Everything else is saved."
            }.onFailure { error = "Couldn't save (storage problem)." }
        }
    }

    SubScreen(if (modeId == null) "New mode" else "Edit mode", onBack) {
        if (!loaded) return@SubScreen
        val isDefault = original?.isDefault == true
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).padding(bottom = 40.dp)) {
            error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            OutlinedTextField(value = name, onValueChange = { name = it.take(30) }, label = { Text("Name") }, singleLine = true, modifier = Modifier.fillMaxWidth())

            Heading("Color")
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                MODE_COLORS.forEach { c ->
                    Box(
                        Modifier
                            .size(32.dp)
                            .clip(CircleShape)
                            .background(Color(c))
                            .then(if (c == accent) Modifier.border(3.dp, Color.White, CircleShape) else Modifier)
                            .clickable { accent = c },
                    )
                }
            }

            LookSection(
                look = look,
                accent = Color(accent),
                hasPhoto = photoUri != null || (!removePhoto && original?.let { container.looks.photoFile(it.id).exists() } == true),
                container = container,
                onLook = { look = it },
                onPickPhoto = { runCatching { photoPicker.launch("image/*") } },
                onRemovePhoto = {
                    photoUri = null
                    removePhoto = true
                    if (look.backdrop == Backdrop.Photo) look = look.copy(backdrop = Backdrop.Tinted)
                },
                hasAlbum = albumTree != null || albumPicks.isNotEmpty() || (!removeAlbum && original?.let { container.looks.hasAlbum(it.id) } == true),
                albumNote = when {
                    albumTree != null -> "Album folder picked. New photos you add to it show up too."
                    albumPicks.isNotEmpty() -> "${albumPicks.size} photos picked."
                    else -> null
                },
                onPickAlbum = { albumChoice = true },
                onRemoveAlbum = {
                    albumTree = null
                    albumPicks = emptyList()
                    removeAlbum = true
                    if (look.backdrop == Backdrop.Album) look = look.copy(backdrop = Backdrop.Tinted)
                },
            )
            if (albumChoice) {
                AlertDialog(
                    onDismissRequest = { albumChoice = false },
                    title = { Text("Pick an album") },
                    text = { Text("Pick a folder to use a whole album (in Samsung Gallery each album is a folder, like Pictures or DCIM/Camera), or pick up to ${dev.landen.env.looks.ModeLooksStore.MAX_ALBUM} photos one by one.") },
                    confirmButton = {
                        TextButton(onClick = { albumChoice = false; runCatching { folderPicker.launch(null) } }) { Text("Pick a folder") }
                    },
                    dismissButton = {
                        TextButton(onClick = {
                            albumChoice = false
                            runCatching { photosPicker.launch(androidx.activity.result.PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }
                        }) { Text("Pick photos") }
                    },
                )
            }

            if (!isDefault) {
                Heading("Priority: $priority")
                Text("When two modes match, the higher number wins.", style = MaterialTheme.typography.bodySmall)
                Slider(value = priority.toFloat(), onValueChange = { priority = it.roundToInt() }, valueRange = 1f..100f)
            }

            Heading("Pinned apps on Home")
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.clickable { ownPins = false }) {
                RadioButton(selected = !ownPins, onClick = { ownPins = false })
                Text("Use my main pinned apps")
            }
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.clickable {
                if (!ownPins && pins.isEmpty()) scope.launch { runCatching { pins.addAll(container.pins.pinned.first()) } }
                ownPins = true
            }) {
                RadioButton(selected = ownPins, onClick = null)
                Text("Its own pins")
            }
            if (ownPins) {
                AppChips(pins, apps, onRemove = { pins.remove(it) })
                TextButton(onClick = { picker = "pins" }) { Text("Choose apps") }
                Text("Long-pressing an app on Home while this mode is on also pins or unpins it here.", style = MaterialTheme.typography.bodySmall)
            }

            Heading("Hidden apps")
            Text("Hidden from Home while this mode is on (still in search).", style = MaterialTheme.typography.bodySmall)
            AppChips(hidden, apps, onRemove = { hidden.remove(it) })
            TextButton(onClick = { picker = "hidden" }) { Text("Choose apps") }

            Heading("Feed sections shown")
            Text("Unticked sections are tucked into \"Held for later\" at the bottom of the Feed.", style = MaterialTheme.typography.bodySmall)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Section.entries.filter { it != Section.Noise }.forEach { s ->
                    FilterChip(selected = s in sections, onClick = { if (s in sections) sections.remove(s) else sections.add(s) }, label = { Text(s.title) })
                }
            }

            Heading("Home cards")
            HomeCard.entries.forEach { card ->
                val on = card in cards
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                    Checkbox(checked = on, onCheckedChange = { if (it) cards.add(card) else cards.remove(card) })
                    Text(card.title, modifier = Modifier.weight(1f))
                    if (on) {
                        val i = cards.indexOf(card)
                        TextButton(onClick = { if (i > 0) { cards.removeAt(i); cards.add(i - 1, card) } }, enabled = i > 0) { Text("Up") }
                        TextButton(onClick = { if (i < cards.lastIndex) { cards.removeAt(i); cards.add(i + 1, card) } }, enabled = i < cards.lastIndex) { Text("Down") }
                    }
                }
            }

            if (!isDefault) {
                Heading("Turns on when")
                Text("Any one rule matching is enough.", style = MaterialTheme.typography.bodySmall)
                if (rules.isEmpty()) Text("No rules: this mode only turns on when you pick it from the mode chip.", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 6.dp))
                rules.forEach { r ->
                    Row(
                        Modifier.fillMaxWidth().padding(vertical = 4.dp).clip(RoundedCornerShape(12.dp))
                            .background(MaterialTheme.colorScheme.surfaceVariant).clickable { ruleDialog = r }.padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(r.type.title, style = MaterialTheme.typography.labelMedium)
                            Text(ModeEngine.describe(r), style = MaterialTheme.typography.bodyMedium)
                        }
                        Switch(checked = r.enabled, onCheckedChange = { on ->
                            val i = rules.indexOf(r)
                            if (i >= 0) rules[i] = r.copy(enabled = on)
                        })
                    }
                }
                TextButton(onClick = { addRuleMenu = true }) { Text("Add a rule") }
            }

            Spacer(Modifier.height(20.dp))
            androidx.compose.material3.Button(onClick = { save() }, modifier = Modifier.fillMaxWidth()) { Text("Save") }
            if (original != null && !isDefault) {
                TextButton(onClick = { confirmDelete = true }, modifier = Modifier.fillMaxWidth()) {
                    Text("Delete mode", color = MaterialTheme.colorScheme.error)
                }
            }
        }
    }

    picker?.let { which ->
        val target = if (which == "pins") pins else hidden
        AppPickerDialog(
            apps = apps,
            initial = target.toSet(),
            onDone = { chosen ->
                // Keep existing order, add new ones at the end.
                val keep = target.filter { it in chosen }
                target.clear()
                target.addAll(keep + chosen.filter { it !in keep })
                picker = null
            },
            onDismiss = { picker = null },
        )
    }

    if (addRuleMenu) {
        AlertDialog(
            onDismissRequest = { addRuleMenu = false },
            title = { Text("Add a rule") },
            text = {
                Column {
                    RuleType.entries.forEach { t ->
                        Text(
                            t.title,
                            style = MaterialTheme.typography.bodyLarge,
                            modifier = Modifier.fillMaxWidth().clickable {
                                addRuleMenu = false
                                ruleDialog = Rule(id = tempId--, modeId = original?.id ?: 0, type = t,
                                    days = if (t == RuleType.Time) setOf(1, 2, 3, 4, 5) else emptySet(),
                                    startMinute = if (t == RuleType.Time) 9 * 60 else 0,
                                    endMinute = if (t == RuleType.Time) 17 * 60 else 0)
                            }.padding(vertical = 12.dp),
                        )
                    }
                }
            },
            confirmButton = { TextButton(onClick = { addRuleMenu = false }) { Text("Cancel") } },
        )
    }

    ruleDialog?.let { r ->
        RuleDialog(
            container = container,
            rule = r,
            requestPermissions = { perms -> runCatching { permissionLauncher.launch(perms) } },
            canRemove = rules.any { it.id == r.id },
            onSave = { updated ->
                val i = rules.indexOfFirst { it.id == updated.id }
                if (i >= 0) rules[i] = updated else rules.add(updated)
                ruleDialog = null
            },
            onDelete = {
                rules.removeAll { it.id == r.id }
                if (r.id > 0) deletedRules.add(r.id)
                ruleDialog = null
            },
            onDismiss = { ruleDialog = null },
        )
    }

    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("Delete ${original?.name}?") },
            text = { Text("Its rules go too. Your apps and the Feed aren't touched.") },
            confirmButton = {
                TextButton(onClick = {
                    confirmDelete = false
                    val id = original?.id ?: return@TextButton
                    scope.launch {
                        runCatching {
                            container.modeRepository.deleteMode(id)
                            container.looks.forget(id, resolver)
                        }
                            .onSuccess { container.modes.choose(null); onBack() }
                            .onFailure { error = "Couldn't delete (storage problem)." }
                    }
                }) { Text("Delete") }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Cancel") } },
        )
    }
}

@Composable
internal fun Heading(text: String) {
    Text(text, style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 20.dp, bottom = 4.dp))
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AppChips(keys: List<String>, apps: List<AppEntry>, onRemove: (String) -> Unit) {
    if (keys.isEmpty()) {
        Text("None", style = MaterialTheme.typography.bodyMedium)
        return
    }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        keys.forEach { key ->
            val label = apps.firstOrNull { it.key == key }?.label ?: "Missing app"
            Text(
                "$label  ✕",
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.clip(RoundedCornerShape(50)).background(MaterialTheme.colorScheme.surfaceVariant)
                    .clickable { onRemove(key) }.padding(horizontal = 12.dp, vertical = 6.dp),
            )
        }
    }
}

@Composable
private fun AppPickerDialog(apps: List<AppEntry>, initial: Set<String>, onDone: (List<String>) -> Unit, onDismiss: () -> Unit) {
    val chosen = remember { mutableStateListOf<String>().apply { addAll(initial) } }
    var query by remember { mutableStateOf("") }
    val shown = apps.filter { query.isBlank() || it.label.contains(query.trim(), ignoreCase = true) }.sortedBy { it.label.lowercase() }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Choose apps") },
        text = {
            Column {
                OutlinedTextField(value = query, onValueChange = { query = it }, singleLine = true, placeholder = { Text("Search") }, modifier = Modifier.fillMaxWidth())
                LazyColumn(Modifier.heightIn(max = 360.dp)) {
                    items(shown, key = { it.key }) { app ->
                        Row(
                            Modifier.fillMaxWidth().clickable { if (app.key in chosen) chosen.remove(app.key) else chosen.add(app.key) },
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Checkbox(checked = app.key in chosen, onCheckedChange = null)
                            Spacer(Modifier.width(8.dp))
                            Text(app.label + if (app.isWorkProfile) " (work)" else "", maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = { onDone(chosen.toList()) }) { Text("Done") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
