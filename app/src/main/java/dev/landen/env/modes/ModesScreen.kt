package dev.landen.env.modes

import android.Manifest
import android.app.TimePickerDialog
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Icon
import dev.landen.env.core.ui.rememberHaptics
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.landen.env.core.AppContainer
import dev.landen.env.core.SubScreen
import dev.landen.env.extras.ExtrasStatus
import dev.landen.env.home.AppEntry
import dev.landen.env.looks.Backdrop
import dev.landen.env.looks.ModeLook
import dev.landen.env.notifications.model.Section
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/** Color swatches for modes. Placeholders (your call). */
val MODE_COLORS = listOf(
    0xFF8AB4F8, 0xFFF28B82, 0xFFFDD663, 0xFF81C995, 0xFFC58AF9, 0xFFFF8BCB, 0xFF78D9EC, 0xFFFCAD70,
)

/** The mode chip on Home opens this: pick a mode by hand, or go back to automatic. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ModePickerSheet(container: AppContainer, onDismiss: () -> Unit, onEditModes: () -> Unit) {
    val active by container.modes.active.collectAsStateWithLifecycle()
    val modes by remember { container.modeRepository.observeModes().catch { emit(emptyList()) } }.collectAsStateWithLifecycle(emptyList())
    val safe by container.safeMode.on.collectAsStateWithLifecycle()
    val haptics = rememberHaptics()
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 24.dp)) {
            Text("Pick a mode", style = MaterialTheme.typography.headlineSmall, modifier = Modifier.padding(horizontal = 8.dp))
            Text(
                if (safe) "Safe mode is on, so modes are paused." else "${active.mode.name} is on now (${active.reason}).",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
            )
            Spacer(Modifier.height(12.dp))
            PickRow(
                name = "Automatic",
                detail = "Switches by your rules (time, calendar, Wi-Fi, place)",
                color = null,
                selected = !active.manual,
                enabled = !safe,
            ) {
                haptics.confirm()
                container.modes.choose(null)
                onDismiss()
            }
            modes.sortedWith(compareByDescending<Mode> { it.priority }.thenBy { it.sortOrder }).forEach { m ->
                PickRow(
                    name = m.name,
                    detail = ModeSummary.oneLine(m),
                    color = Color(m.accent),
                    selected = active.manual && active.mode.id == m.id,
                    enabled = !safe,
                ) {
                    haptics.confirm()
                    container.modes.choose(m)
                    onDismiss()
                }
            }
            Text(
                "A mode you pick stays until what's matching changes, like a class ending or leaving a Wi-Fi network.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 8.dp),
            )
            OutlinedButton(onClick = onEditModes, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text("Edit modes") }
        }
    }
}

@Composable
private fun PickRow(name: String, detail: String, color: Color?, selected: Boolean, enabled: Boolean, onClick: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val tint = color ?: scheme.primary
    Row(
        Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp)
            .clip(RoundedCornerShape(20.dp))
            .background(if (selected) tint.copy(alpha = 0.18f) else scheme.surfaceContainerHigh)
            .border(if (selected) 2.dp else 0.dp, if (selected) tint else Color.Transparent, RoundedCornerShape(20.dp))
            .clickable(enabled = enabled, onClick = onClick)
            .heightIn(min = 64.dp)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier.size(36.dp).clip(CircleShape).background(if (color != null) color else scheme.secondaryContainer),
            contentAlignment = Alignment.Center,
        ) {
            if (selected) {
                Icon(Icons.Filled.Check, contentDescription = "On", tint = if (color != null) Color(dev.landen.env.core.theme.Contrast.onColor(color.toArgb())) else scheme.onSecondaryContainer, modifier = Modifier.size(20.dp))
            } else if (color == null) {
                Icon(Icons.Filled.Refresh, contentDescription = null, tint = scheme.onSecondaryContainer, modifier = Modifier.size(20.dp))
            }
        }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(name, style = MaterialTheme.typography.titleMedium, color = scheme.onSurface)
            Text(detail, style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** List of modes. Higher priority wins when two match. */
@Composable
fun ModesScreen(container: AppContainer, onBack: () -> Unit, onEdit: (Long?) -> Unit) {
    val modes by remember { container.modeRepository.observeModes().catch { emit(emptyList()) } }.collectAsStateWithLifecycle(emptyList())
    val rules by remember { container.modeRepository.observeRules().catch { emit(emptyList()) } }.collectAsStateWithLifecycle(emptyList())
    val active by container.modes.active.collectAsStateWithLifecycle()
    val dbDown by container.dbHolder.unavailable.collectAsStateWithLifecycle()

    SubScreen("Modes", onBack) {
        LazyColumn(Modifier.fillMaxWidth().padding(horizontal = 20.dp)) {
            item {
                Text(
                    "Modes change your pinned apps, Home cards and which Feed sections show. The highest priority mode with a matching rule wins; Free is the fallback. Tap one to edit its rules.",
                    style = MaterialTheme.typography.bodySmall,
                )
                if (dbDown) Text("Modes can't load right now (storage problem). Home still works.", color = MaterialTheme.colorScheme.error)
                Spacer(Modifier.height(12.dp))
            }
            items(modes.sortedWith(compareByDescending<Mode> { it.priority }.thenBy { it.sortOrder }), key = { it.id }) { m ->
                val mine = rules.filter { it.modeId == m.id }
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(vertical = 4.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant)
                        .clickable { onEdit(m.id) }
                        .padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(Modifier.size(14.dp).clip(CircleShape).background(Color(m.accent)))
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(m.name + if (active.mode.id == m.id) "  · on now" else "", style = MaterialTheme.typography.titleMedium)
                        val summary = when {
                            m.isDefault -> "Fallback when nothing else matches"
                            mine.isEmpty() -> "No rules yet, so it only turns on when you pick it"
                            else -> mine.joinToString(" · ") { ModeEngine.describe(it) + if (it.enabled) "" else " (off)" }
                        }
                        Text(summary, style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                    if (!m.isDefault) Text("P${m.priority}", style = MaterialTheme.typography.labelMedium)
                }
            }
            item {
                Spacer(Modifier.height(12.dp))
                OutlinedButton(onClick = { onEdit(null) }, modifier = Modifier.fillMaxWidth(), enabled = !dbDown) { Text("New mode") }
                Spacer(Modifier.height(32.dp))
            }
        }
    }
}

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
    val extrasStatus by container.extras.status.collectAsStateWithLifecycle()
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
                deletedRules.forEach { container.modeRepository.deleteRule(it) }
                if (!mode.isDefault) rules.forEach { r ->
                    container.modeRepository.saveRule(r.copy(id = if (r.id < 0) 0 else r.id, modeId = id))
                }
                val pickedPhoto = photoUri
                if (pickedPhoto != null) {
                    if (!container.looks.savePhoto(id, pickedPhoto, resolver)) error = "Couldn't use that picture."
                } else if (removePhoto) {
                    container.looks.deletePhoto(id)
                }
                val tree = albumTree
                when {
                    tree != null -> container.looks.setAlbumFolder(id, tree, resolver)
                    albumPicks.isNotEmpty() -> if (container.looks.saveAlbumPhotos(id, albumPicks, resolver) == 0) error = "Couldn't use those photos."
                    removeAlbum -> container.looks.deleteAlbum(id, resolver)
                }
                val hasPhoto = container.looks.photoFile(id).exists()
                val hasAlbum = container.looks.hasAlbum(id)
                container.looks.set(
                    id,
                    when {
                        look.backdrop == Backdrop.Photo && !hasPhoto -> look.copy(backdrop = Backdrop.Tinted)
                        look.backdrop == Backdrop.Album && !hasAlbum -> look.copy(backdrop = Backdrop.Tinted)
                        else -> look
                    },
                )
                container.modes.refreshSoon()
            }.onSuccess { onBack() }.onFailure { error = "Couldn't save (storage problem). Nothing changed." }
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
                extrasOn = extrasStatus == ExtrasStatus.On,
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
                        runCatching { container.modeRepository.deleteMode(id) }
                            .onSuccess { container.modes.choose(null); onBack() }
                            .onFailure { error = "Couldn't delete (storage problem)." }
                    }
                }) { Text("Delete") }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Cancel") } },
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun LookSection(
    look: ModeLook,
    accent: Color,
    hasPhoto: Boolean,
    extrasOn: Boolean,
    onLook: (ModeLook) -> Unit,
    onPickPhoto: () -> Unit,
    onRemovePhoto: () -> Unit,
    hasAlbum: Boolean = false,
    albumNote: String? = null,
    onPickAlbum: () -> Unit = {},
    onRemoveAlbum: () -> Unit = {},
) {
    Heading("Look on Home")
    Text("Home always shows your wallpaper, or a picture you pick. The color choices tint the space around the other rooms.", style = MaterialTheme.typography.bodySmall)
    Spacer(Modifier.height(8.dp))
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Backdrop.entries.forEach { b ->
            FilterChip(
                selected = look.backdrop == b,
                onClick = {
                    when {
                        b == Backdrop.Photo && !hasPhoto -> onPickPhoto()
                        b == Backdrop.Album && !hasAlbum -> onPickAlbum()
                        else -> onLook(look.copy(backdrop = b))
                    }
                },
                label = { Text(b.title) },
            )
        }
    }
    Text(look.backdrop.blurb, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 4.dp))
    if (look.backdrop == Backdrop.Photo || hasPhoto) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TextButton(onClick = onPickPhoto) { Text(if (hasPhoto) "Change picture" else "Pick a picture") }
            if (hasPhoto) TextButton(onClick = onRemovePhoto) { Text("Remove picture") }
        }
    }
    if (look.backdrop == Backdrop.Album || hasAlbum) {
        albumNote?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 4.dp)) }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TextButton(onClick = onPickAlbum) { Text(if (hasAlbum) "Change album" else "Pick an album") }
            if (hasAlbum) TextButton(onClick = onRemoveAlbum) { Text("Remove album") }
        }
        if (look.backdrop == Backdrop.Album) {
            Text("Next photo", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 4.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                dev.landen.env.looks.ModeLook.ALBUM_EVERY.forEach { m ->
                    FilterChip(
                        selected = look.albumEvery == m,
                        onClick = { onLook(look.copy(albumEvery = m)) },
                        label = { Text(when (m) { 0 -> "Each visit"; 1 -> "1 min"; 60 -> "1 hour"; else -> "$m min" }) },
                    )
                }
            }
        }
    }
    // Small preview of the shade.
    Box(
        Modifier
            .padding(top = 8.dp)
            .fillMaxWidth()
            .height(56.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(
                androidx.compose.ui.graphics.Brush.verticalGradient(
                    listOf(accent.copy(alpha = if (look.backdrop == Backdrop.Wallpaper) 0.15f else 0.6f), Color.Black.copy(alpha = 0.5f + look.dim / 2f)),
                ),
            ),
        contentAlignment = Alignment.Center,
    ) {
        Text("Shade ${(look.dim * 100).roundToInt()}%", color = Color.White, style = MaterialTheme.typography.labelLarge)
    }
    Slider(value = look.dim, onValueChange = { onLook(look.copy(dim = (it * 20).roundToInt() / 20f)) }, valueRange = 0f..0.8f)

    Spacer(Modifier.height(4.dp))
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
        Column(Modifier.weight(1f)) {
            Text("Gray screen", style = MaterialTheme.typography.bodyLarge)
            Text("Turns the whole phone gray while this mode is on. Less tempting to scroll.", style = MaterialTheme.typography.bodySmall)
        }
        Switch(checked = look.grayscale && extrasOn, onCheckedChange = { onLook(look.copy(grayscale = it)) }, enabled = extrasOn)
    }
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
        Column(Modifier.weight(1f)) {
            Text("Quiet status bar", style = MaterialTheme.typography.bodyLarge)
            Text("Hides most status bar icons. Some Samsung builds ignore this.", style = MaterialTheme.typography.bodySmall)
        }
        Switch(checked = look.quietStatusBar && extrasOn, onCheckedChange = { onLook(look.copy(quietStatusBar = it)) }, enabled = extrasOn)
    }
    if (!extrasOn) {
        Text(
            "These two need the Shizuku extras. Turn them on in Settings → Setup → Optional extras.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.primary,
        )
    }
}

@Composable
private fun Heading(text: String) {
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

/** Edit one rule. Asks for the Android permission that rule type needs, only when you save it. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun RuleDialog(
    container: AppContainer,
    rule: Rule,
    requestPermissions: (Array<String>) -> Unit,
    canRemove: Boolean,
    onSave: (Rule) -> Unit,
    onDelete: () -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var r by remember(rule.id) { mutableStateOf(rule) }
    var hint by remember { mutableStateOf<String?>(null) }
    val sensors = container.modeSensors

    fun neededPermissions(t: RuleType): List<String> = when (t) {
        RuleType.Wifi, RuleType.Location -> listOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)
        RuleType.Bluetooth -> listOf(Manifest.permission.BLUETOOTH_CONNECT)
        RuleType.Calendar -> listOf(Manifest.permission.READ_CALENDAR)
        RuleType.Time -> emptyList()
    }.filter { !sensors.has(it) }

    fun askIfNeeded(t: RuleType): Boolean {
        val need = neededPermissions(t)
        if (need.isEmpty()) return false
        requestPermissions(need.toTypedArray())
        return true
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(r.type.title) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                when (r.type) {
                    RuleType.Time -> {
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            listOf("M", "T", "W", "T", "F", "S", "S").forEachIndexed { i, label ->
                                val d = i + 1
                                FilterChip(selected = d in r.days, onClick = { r = r.copy(days = if (d in r.days) r.days - d else r.days + d) }, label = { Text(label) })
                            }
                        }
                        Text("No days ticked = every day.", style = MaterialTheme.typography.bodySmall)
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("From", modifier = Modifier.width(56.dp))
                            TextButton(onClick = {
                                TimePickerDialog(context, { _, h, m -> r = r.copy(startMinute = h * 60 + m) }, r.startMinute / 60, r.startMinute % 60, false).show()
                            }) { Text(ModeEngine.clock(r.startMinute)) }
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("Until", modifier = Modifier.width(56.dp))
                            TextButton(onClick = {
                                TimePickerDialog(context, { _, h, m -> r = r.copy(endMinute = h * 60 + m) }, (r.endMinute % 1440) / 60, r.endMinute % 60, false).show()
                            }) { Text(ModeEngine.clock(r.endMinute)) }
                        }
                        Text("An end before the start runs past midnight. Same start and end = all day.", style = MaterialTheme.typography.bodySmall)
                    }
                    RuleType.Calendar -> {
                        Text(
                            "This mode turns on while you're in a calendar event whose name contains one of these keywords.",
                            style = MaterialTheme.typography.bodyMedium,
                        )
                        Spacer(Modifier.height(8.dp))
                        OutlinedTextField(
                            value = r.text.orEmpty(),
                            onValueChange = { r = r.copy(text = it) },
                            label = { Text("Calendar keywords") },
                            placeholder = { Text("CSCE, Lecture, Lab") },
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Text(
                            "Example: with \"CSCE, Lecture, Lab\", an event named \"CSCE 156 Lecture\" turns this mode on for as long as it runs. " +
                                "Separate keywords with commas; capital letters don't matter. All-day events don't count. " +
                                "Only the calendars ticked in Settings → Home cards are checked (all of them if none are ticked).",
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.padding(top = 6.dp),
                        )
                        TextButton(onClick = {
                            if (askIfNeeded(RuleType.Calendar)) return@TextButton
                            scope.launch {
                                val words = r.text.orEmpty().split(",").map { it.trim() }.filter { it.isNotEmpty() }
                                val now = runCatching {
                                    kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { sensors.currentEvents(System.currentTimeMillis()) }
                                }.getOrNull()
                                hint = when {
                                    now == null -> "Couldn't read your calendar just now."
                                    now.isEmpty() -> "You have no timed event happening right now."
                                    else -> {
                                        val hit = now.firstOrNull { (title, _) -> words.isEmpty() || words.any { title.contains(it, ignoreCase = true) } }
                                        if (hit != null) "Yes: \"${hit.first}\" is happening now, so this rule matches."
                                        else "Happening now: " + now.joinToString(", ") { "\"${it.first}\"" } + ". None of them contain these keywords."
                                    }
                                }
                            }
                        }) { Text("Check what's happening now") }
                    }
                    RuleType.Wifi -> {
                        OutlinedTextField(value = r.text.orEmpty(), onValueChange = { r = r.copy(text = it) }, label = { Text("Wi-Fi network names") }, modifier = Modifier.fillMaxWidth())
                        Text("Separate with commas. Needs precise location (Android's rule for reading Wi-Fi names).", style = MaterialTheme.typography.bodySmall)
                        TextButton(onClick = {
                            if (askIfNeeded(RuleType.Wifi)) return@TextButton
                            scope.launch {
                                val name = runCatching { sensors.wifiName() }.getOrNull()
                                if (name == null) hint = "Couldn't read the current Wi-Fi name. Is Wi-Fi and location on?"
                                else r = r.copy(text = listOfNotNull(r.text?.takeIf { it.isNotBlank() }, name).joinToString(", "))
                            }
                        }) { Text("Add the network I'm on") }
                    }
                    RuleType.Location -> {
                        OutlinedTextField(value = r.text.orEmpty(), onValueChange = { r = r.copy(text = it) }, label = { Text("Label (like Library)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                        Text(
                            if (r.lat != null && r.lon != null) "Saved spot: %.4f, %.4f".format(r.lat, r.lon) else "No spot saved yet.",
                            style = MaterialTheme.typography.bodyMedium,
                        )
                        TextButton(onClick = {
                            if (askIfNeeded(RuleType.Location)) return@TextButton
                            val here = runCatching { sensors.lastLocation() }.getOrNull()
                            if (here == null) hint = "No recent location. Open Maps for a second, then try again."
                            else r = r.copy(lat = here.first, lon = here.second)
                        }) { Text("Use where I am now") }
                        Text("Within ${r.radiusMeters} m", style = MaterialTheme.typography.bodyMedium)
                        Slider(value = r.radiusMeters.toFloat(), onValueChange = { r = r.copy(radiusMeters = (it / 50).roundToInt() * 50) }, valueRange = 100f..1000f)
                        Text("Uses the phone's last known location while Phone Env is open, so no extra battery use.", style = MaterialTheme.typography.bodySmall)
                    }
                    RuleType.Bluetooth -> {
                        OutlinedTextField(value = r.text.orEmpty(), onValueChange = { r = r.copy(text = it) }, label = { Text("Device names") }, modifier = Modifier.fillMaxWidth())
                        Text("Separate with commas. Matches headphones or a car that's connected for audio or calls.", style = MaterialTheme.typography.bodySmall)
                        TextButton(onClick = {
                            if (askIfNeeded(RuleType.Bluetooth)) return@TextButton
                            scope.launch {
                                val names = runCatching { sensors.bluetoothNames() }.getOrDefault(emptySet())
                                if (names.isEmpty()) hint = "Nothing connected right now."
                                else r = r.copy(text = (ModeEngine.alternatives(r.text) + names).distinct().joinToString(", "))
                            }
                        }) { Text("Add what's connected now") }
                    }
                }
                hint?.let { Text(it, color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 8.dp)) }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                askIfNeeded(r.type)
                onSave(r)
            }) { Text("Keep") }
        },
        dismissButton = {
            Row {
                if (canRemove) TextButton(onClick = onDelete) { Text("Remove") }
                TextButton(onClick = onDismiss) { Text("Cancel") }
            }
        },
    )
}
