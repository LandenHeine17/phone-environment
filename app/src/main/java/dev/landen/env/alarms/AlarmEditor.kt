package dev.landen.env.alarms

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.snapping.rememberSnapFlingBehavior
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.landen.env.alarms.challenge.MathProblems
import dev.landen.env.alarms.ring.ChallengeWords
import dev.landen.env.core.ui.Dimens
import dev.landen.env.core.ui.EnvIcons
import dev.landen.env.core.ui.GroupDivider
import dev.landen.env.core.ui.RowGroup
import dev.landen.env.core.ui.SectionLabel
import dev.landen.env.core.ui.SettingRow
import dev.landen.env.core.ui.SwitchRow
import dev.landen.env.core.ui.rememberHaptics
import java.time.ZoneId
import kotlin.math.roundToInt
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch

interface EditorEvents {
    fun change(next: Alarm)
    fun cancel()
    fun save()
    /** Plays an alarm's sound at its volume for a few seconds; null stops it. */
    fun hear(next: Alarm?)
    fun phoneSounds()
    fun fileSound()
    fun scanNew()
    fun forgetCode(id: Int)
    fun tryOut(c: Challenge)
    fun needCamera()
}

internal fun Challenge.Kind.icon(): ImageVector = when (this) {
    Challenge.Kind.Math -> EnvIcons.Math
    Challenge.Kind.Shake -> EnvIcons.Shake
    Challenge.Kind.Scan -> EnvIcons.Scan
    Challenge.Kind.PushUps -> EnvIcons.PushUps
}

private fun Challenge.Kind.about(): String = when (this) {
    Challenge.Kind.Math -> "Solve a few problems on a keypad"
    Challenge.Kind.Shake -> "Shake the phone a number of times"
    Challenge.Kind.Scan -> "Get up and scan a barcode or QR code you picked"
    Challenge.Kind.PushUps -> "The camera counts them"
}

/** The page where an alarm is made: time wheels, days, a name, challenges, sound and snooze. */
@Composable
internal fun AlarmEditor(a: Alarm, book: AlarmBook, isNew: Boolean, now: Long, zone: ZoneId, h24: Boolean, newCode: Int, hearing: Boolean, setUp: MutableState<Pair<Int, Challenge>?>, on: EditorEvents) {
    val scheme = MaterialTheme.colorScheme
    /** The challenge being set up: its place in the list, or the list's size for a new one. */
    var editing by setUp
    var picking by remember { mutableStateOf(false) }
    var sounds by remember { mutableStateOf(false) }
    val at = remember(a.hour, a.minute, a.days, now) {
        val once = if (a.repeats) a else a.copy(onceDay = AlarmTimes.onceDay(a.hour, a.minute, now, zone))
        AlarmTimes.next(once.copy(on = true, skipDay = 0), now, zone)
    }
    // A code scanned from the challenge's sheet is picked right away.
    LaunchedEffect(newCode) { if (newCode != 0) editing = editing?.let { (i, c) -> i to c.copy(code = newCode) } ?: (a.challenges.size to Challenge(Challenge.Kind.Scan, code = newCode)) }

    Column(Modifier.fillMaxSize().safeDrawingPadding().imePadding()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = on::cancel) { Text("Cancel") }
            Text(
                at?.let { "Rings in ${AlarmTimes.until(now, it.at)}" }.orEmpty(),
                style = MaterialTheme.typography.titleSmall, color = scheme.onSurfaceVariant, textAlign = androidx.compose.ui.text.style.TextAlign.Center, modifier = Modifier.weight(1f),
            )
            Button(onClick = on::save) { Text("Save") }
        }
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(bottom = 32.dp)) {
            TimeWheels(a.hour, a.minute, h24) { h, m -> on.change(a.copy(hour = h, minute = m)) }
            Days(a.days) { on.change(a.copy(days = it)) }
            Text(
                if (a.repeats) AlarmTimes.days(a, now, zone) else "Once, ${at?.let { AlarmTimes.dayName(it.day, now, zone).replaceFirstChar { c -> c.lowercase() } }.orEmpty()}",
                style = MaterialTheme.typography.bodyMedium, color = scheme.onSurfaceVariant, modifier = Modifier.padding(start = 24.dp, top = 8.dp),
            )
            OutlinedTextField(
                a.label, onValueChange = { on.change(a.copy(label = it.take(Alarm.LABEL_MAX))) }, singleLine = true, label = { Text("Name") }, placeholder = { Text("Class, gym, flight…") },
                shape = RoundedCornerShape(18.dp), modifier = Modifier.fillMaxWidth().padding(horizontal = Dimens.ScreenPad, vertical = 12.dp),
            )

            SectionLabel("To turn it off")
            RowGroup {
                a.challenges.forEachIndexed { i, c ->
                    if (i > 0) GroupDivider()
                    SettingRow(
                        c.kind.title, subtitle = ChallengeWords.full(c, book.codes).replaceFirstChar { it.uppercase() }, icon = c.kind.icon(), onClick = { editing = i to c },
                        trailing = { IconButton(onClick = { on.change(a.copy(challenges = a.challenges.filterIndexed { j, _ -> j != i })) }) { Icon(Icons.Filled.Close, contentDescription = "Remove ${c.kind.title}", tint = scheme.onSurfaceVariant) } },
                    )
                }
                if (a.challenges.size < MOST_CHALLENGES) {
                    if (a.challenges.isNotEmpty()) GroupDivider()
                    SettingRow(if (a.challenges.isEmpty()) "Add a challenge" else "Add another", subtitle = if (a.challenges.isEmpty()) "Without one, a tap turns it off" else "They come one after the other", icon = Icons.Filled.Add, onClick = { picking = true })
                }
            }

            SectionLabel("Sound")
            RowGroup {
                SettingRow("Sound", subtitle = Sounds.name(a), icon = Icons.Filled.PlayArrow, onClick = { sounds = true })
                GroupDivider()
                Column(Modifier.padding(start = 72.dp, end = 20.dp, top = 10.dp)) {
                    Text("Volume ${a.volume}%", style = MaterialTheme.typography.bodyLarge, color = scheme.onSurface)
                    Slider(a.volume.toFloat(), onValueChange = { v -> on.change(a.copy(volume = (v / 5).roundToInt() * 5)) }, onValueChangeFinished = { on.hear(a) }, valueRange = 10f..100f, modifier = Modifier.semantics { contentDescription = "Volume" })
                }
                GroupDivider()
                SwitchRow("Start quiet", a.ramp > 0, { on.change(a.copy(ramp = if (it) 30 else 0)) }, subtitle = "Full volume after 30 seconds", icon = null)
                GroupDivider()
                SwitchRow("Vibrate", a.vibrate, { on.change(a.copy(vibrate = it)) })
            }

            SectionLabel("Snooze")
            RowGroup {
                SwitchRow("Snooze", a.snooze > 0, { on.change(a.copy(snooze = if (it) 5 else 0)) }, subtitle = if (a.snooze == 0) "Off: it rings until it's turned off" else null)
                if (a.snooze > 0) {
                    Chips("How long", listOf(1, 3, 5, 10, 15), a.snooze, { "$it min" }) { on.change(a.copy(snooze = it)) }
                    Chips("How often", listOf(1, 2, 3, 5, 0), a.snoozes, { if (it == 0) "No limit" else if (it == 1) "Once" else "$it times" }) { on.change(a.copy(snoozes = it)) }
                    Spacer(Modifier.height(8.dp))
                }
            }
            Text(
                if (isNew) "Once it's saved, hold it on the Alarms page and pick Ring it now to hear and see the whole thing." else "Hold it on the Alarms page and pick Ring it now to hear and see the whole thing.",
                style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 24.dp, vertical = 16.dp),
            )
        }
    }

    if (picking) PickChallenge(onClose = { picking = false }) { kind -> picking = false; editing = a.challenges.size to Challenge(kind, code = book.codes.lastOrNull()?.id ?: 0) }
    editing?.let { (i, c) ->
        ChallengeSheet(
            c, book.codes, on, onClose = { editing = null }, onChange = { editing = i to it },
            onDone = {
                if (c.kind == Challenge.Kind.PushUps) on.needCamera()
                on.change(a.copy(challenges = if (i < a.challenges.size) a.challenges.mapIndexed { j, o -> if (j == i) c else o } else a.challenges + c))
                editing = null
            },
        )
    }
    if (sounds) SoundSheet(a, hearing, on) { sounds = false; on.hear(null) }
}

private const val MOST_CHALLENGES = 5

// --- Time ---

private val WHEEL_ROW = 60.dp

@Composable
private fun TimeWheels(hour: Int, minute: Int, h24: Boolean, onTime: (Int, Int) -> Unit) {
    val h by rememberUpdatedState(hour)
    val m by rememberUpdatedState(minute)
    val set by rememberUpdatedState(onTime)
    Box(Modifier.fillMaxWidth().padding(vertical = 8.dp), contentAlignment = Alignment.Center) {
        Box(Modifier.fillMaxWidth().padding(horizontal = 32.dp).height(WHEEL_ROW).clip(RoundedCornerShape(20.dp)).background(MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.6f)))
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (h24) Wheel("Hour", 24, hour, { "$it" }, 92.dp) { set(it, m) }
            else Wheel("Hour", 12, hour % 12, { if (it == 0) "12" else "$it" }, 92.dp) { set(it + if (h >= 12) 12 else 0, m) }
            Text(":", style = MaterialTheme.typography.displaySmall, color = MaterialTheme.colorScheme.onSurface)
            Wheel("Minute", 60, minute, { "%02d".format(it) }, 92.dp) { set(h, it) }
            if (!h24) Wheel("AM or PM", 2, if (hour >= 12) 1 else 0, { if (it == 0) "AM" else "PM" }, 84.dp, loops = false) { set(h % 12 + it * 12, m) }
        }
    }
}

/** A column of numbers you spin; the one in the middle counts. A tap on another brings it there. */
@Composable
private fun Wheel(name: String, count: Int, value: Int, text: (Int) -> String, width: Dp, loops: Boolean = true, onValue: (Int) -> Unit) {
    val haptics = rememberHaptics()
    val scope = rememberCoroutineScope()
    val turns = if (loops) 400 else 1
    val list = rememberLazyListState(initialFirstVisibleItemIndex = count * (turns / 2) + value)
    val row = with(androidx.compose.ui.platform.LocalDensity.current) { WHEEL_ROW.roundToPx() }
    val middle by remember { derivedStateOf { list.firstVisibleItemIndex + if (list.firstVisibleItemScrollOffset > row / 2) 1 else 0 } }
    val tell by rememberUpdatedState(onValue)
    val current by rememberUpdatedState(value)
    LaunchedEffect(list) {
        snapshotFlow { middle % count }.distinctUntilChanged().collect { if (it != current) { haptics.tick(); tell(it) } }
    }
    LazyColumn(
        state = list,
        flingBehavior = rememberSnapFlingBehavior(list),
        contentPadding = PaddingValues(vertical = WHEEL_ROW),
        modifier = Modifier.width(width).height(WHEEL_ROW * 3).semantics { contentDescription = name; stateDescription = text(value) },
    ) {
        items(count * turns) { i ->
            val on = i == middle
            Box(Modifier.fillMaxWidth().height(WHEEL_ROW).clickable(interactionSource = null, indication = null) { scope.launch { list.animateScrollToItem(i) } }, contentAlignment = Alignment.Center) {
                Text(text(i % count), style = if (count == 2) MaterialTheme.typography.headlineMedium else MaterialTheme.typography.displaySmall, fontWeight = if (on) FontWeight.SemiBold else FontWeight.Normal, color = MaterialTheme.colorScheme.onSurface.copy(alpha = if (on) 1f else 0.35f))
            }
        }
    }
}

/** M T W T F S S. None = once. */
@Composable
private fun Days(days: Set<Int>, onDays: (Set<Int>) -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val haptics = rememberHaptics()
    Row(Modifier.fillMaxWidth().padding(horizontal = Dimens.ScreenPad), horizontalArrangement = Arrangement.SpaceBetween) {
        for (d in listOf(7, 1, 2, 3, 4, 5, 6)) {
            val on = d in days
            Box(
                Modifier.size(44.dp).clip(CircleShape).background(if (on) scheme.primary else scheme.surfaceContainerHigh).clickable { haptics.tick(); onDays(if (on) days - d else days + d) }
                    .semantics { contentDescription = java.time.DayOfWeek.of(d).getDisplayName(java.time.format.TextStyle.FULL, java.util.Locale.US); selected = on },
                contentAlignment = Alignment.Center,
            ) { Text(AlarmTimes.short(d).take(1), style = MaterialTheme.typography.titleMedium, color = if (on) scheme.onPrimary else scheme.onSurfaceVariant) }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Chips(title: String, options: List<Int>, picked: Int, text: (Int) -> String, onPick: (Int) -> Unit) {
    Column(Modifier.padding(start = 16.dp, end = 16.dp, top = 4.dp)) {
        Text(title, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            (if (picked in options) options else (options + picked)).forEach { o -> FilterChip(selected = o == picked, onClick = { onPick(o) }, label = { Text(text(o)) }) }
        }
    }
}

// --- Challenges ---

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PickChallenge(onClose: () -> Unit, onPick: (Challenge.Kind) -> Unit) {
    ModalBottomSheet(onDismissRequest = onClose, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.padding(bottom = 24.dp)) {
            Text("Before it stops, you have to", style = MaterialTheme.typography.headlineSmall, modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp))
            RowGroup {
                Challenge.Kind.entries.forEachIndexed { i, k ->
                    if (i > 0) GroupDivider()
                    SettingRow(k.title, subtitle = k.about(), icon = k.icon(), onClick = { onPick(k) })
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ChallengeSheet(c: Challenge, codes: List<SavedCode>, on: EditorEvents, onClose: () -> Unit, onChange: (Challenge) -> Unit, onDone: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    ModalBottomSheet(onDismissRequest = onClose, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 24.dp).padding(bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(c.kind.title, style = MaterialTheme.typography.headlineSmall)
            when (c.kind) {
                Challenge.Kind.Math -> {
                    HowMany(c, "problems", 1f..20f, 1, onChange)
                    Levels(c, listOf("Easy", "Medium", "Hard"), onChange)
                    Text("Like ${MathProblems.example(c.level)}", style = MaterialTheme.typography.bodyLarge, color = scheme.primary)
                }
                Challenge.Kind.Shake -> {
                    HowMany(c, "shakes", 10f..200f, 10, onChange)
                    Levels(c, listOf("Light", "Normal", "Hard"), onChange)
                }
                Challenge.Kind.PushUps -> {
                    HowMany(c, "push-ups", 1f..50f, 1, onChange)
                    Text(
                        "Lean the phone against something near the floor, screen facing you, so it sees your head and both hands. From the front or the side both work. The room needs some light. Knee push-ups count.",
                        style = MaterialTheme.typography.bodyMedium, color = scheme.onSurfaceVariant,
                    )
                    Text("The picture is only looked at on the phone, and never saved.", style = MaterialTheme.typography.bodyMedium, color = scheme.onSurfaceVariant)
                }
                Challenge.Kind.Scan -> {
                    Text("Use something away from your bed, like the shampoo in the bathroom.", style = MaterialTheme.typography.bodyMedium, color = scheme.onSurfaceVariant)
                    codes.forEach { code ->
                        Row(
                            Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(if (code.id == c.code) scheme.secondaryContainer else scheme.surfaceContainerHighest).clickable { onChange(c.copy(code = code.id)) }.heightIn(min = 56.dp).padding(start = 16.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(if (code.id == c.code) Icons.Filled.Check else EnvIcons.Scan, contentDescription = null, modifier = Modifier.size(22.dp))
                            Text(code.name, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f).padding(start = 14.dp))
                            IconButton(onClick = { on.forgetCode(code.id); if (code.id == c.code) onChange(c.copy(code = 0)) }) { Icon(Icons.Filled.Delete, contentDescription = "Forget ${code.name}", tint = scheme.onSurfaceVariant) }
                        }
                    }
                    OutlinedButton(onClick = on::scanNew, modifier = Modifier.fillMaxWidth()) { Text(if (codes.isEmpty()) "Scan the code to use" else "Scan another one") }
                }
            }
            val ready = c.kind != Challenge.Kind.Scan || codes.any { it.id == c.code }
            if (c.kind != Challenge.Kind.Math) Text("If it can't work one morning (no light, a sore wrist), you can do ${Challenge.INSTEAD.count} math problems instead.", style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedButton(onClick = { on.tryOut(c) }, enabled = ready, modifier = Modifier.weight(1f)) { Text("Try it") }
                Button(onClick = onDone, enabled = ready, modifier = Modifier.weight(1f)) { Text("Done") }
            }
        }
    }
}

@Composable
private fun HowMany(c: Challenge, what: String, range: ClosedFloatingPointRange<Float>, step: Int, onChange: (Challenge) -> Unit) {
    Column {
        Text("${c.count} ${if (c.count == 1) what.removeSuffix("s") else what}", style = MaterialTheme.typography.titleLarge)
        Slider(c.count.toFloat(), onValueChange = { v -> onChange(c.copy(count = ((v / step).roundToInt() * step).coerceIn(range.start.toInt(), range.endInclusive.toInt()))) }, valueRange = range, modifier = Modifier.semantics { contentDescription = "How many $what" })
    }
}

@Composable
private fun Levels(c: Challenge, names: List<String>, onChange: (Challenge) -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        names.forEachIndexed { i, n -> FilterChip(selected = c.level == i, onClick = { onChange(c.copy(level = i)) }, label = { Text(n) }) }
    }
}

// --- Sound ---

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SoundSheet(a: Alarm, hearing: Boolean, on: EditorEvents, onClose: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    ModalBottomSheet(onDismissRequest = onClose, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom = 24.dp)) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("Sound", style = MaterialTheme.typography.headlineSmall, modifier = Modifier.weight(1f))
                if (hearing) TextButton(onClick = { on.hear(null) }) { Text("Stop") }
            }
            @Composable
            fun Pick(name: String, about: String?, chosen: Boolean, onPick: () -> Unit) = SettingRow(
                name, subtitle = about, onClick = onPick, modifier = Modifier.background(if (chosen) scheme.secondaryContainer else Color.Transparent),
                trailing = { if (chosen) Icon(Icons.Filled.Check, contentDescription = "Picked", tint = scheme.primary) },
            )
            RowGroup {
                if (a.sound.startsWith(Sounds.OWN)) Pick(Sounds.name(a), "Yours", true) { on.hear(a) }
                Sounds.BUILT_IN.forEach { s -> Pick(s.name, s.about, a.sound == s.id) { val next = a.copy(sound = s.id, soundName = ""); on.change(next); on.hear(next) } }
            }
            Spacer(Modifier.height(12.dp))
            RowGroup {
                SettingRow("One of the phone's sounds", icon = EnvIcons.Phone, onClick = on::phoneSounds)
                GroupDivider()
                SettingRow("A song or sound file", icon = Icons.Filled.Add, onClick = on::fileSound)
            }
        }
    }
}
