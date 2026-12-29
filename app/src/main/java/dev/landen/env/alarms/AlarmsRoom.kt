package dev.landen.env.alarms

import android.content.Context
import android.text.format.DateFormat
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.edit
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.landen.env.alarms.ring.ChallengeWords
import dev.landen.env.alarms.ring.RingActivity
import dev.landen.env.alarms.ring.RingService
import dev.landen.env.core.ui.EmptyState
import dev.landen.env.core.ui.EnvCard
import dev.landen.env.core.ui.EnvIcons
import dev.landen.env.core.ui.EnvPanel
import dev.landen.env.core.ui.Notice
import dev.landen.env.core.ui.Tone
import dev.landen.env.core.ui.WhileVisible
import dev.landen.env.core.ui.rememberHaptics
import dev.landen.env.core.ui.rememberPermissionAsk
import dev.landen.env.rooms.Strip
import dev.landen.env.settings.rememberReturns
import dev.landen.env.settings.startSafely
import java.time.ZoneId
import kotlinx.coroutines.delay

/** Your alarms: a card each with its time, days and challenges, a switch, and + for a new one. */
@Composable
fun AlarmsRoom(store: AlarmStore) {
    val context = LocalContext.current
    val book by store.book.collectAsStateWithLifecycle()
    val returns = rememberReturns()
    var asked by remember { mutableStateOf(0) }
    val problems = remember(returns, book.alarms, asked) { if (book.alarms.isEmpty()) emptyList() else AlarmHealth.check(context, book) }
    val ask = rememberPermissionAsk { asked++ }
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    WhileVisible { while (true) { now = System.currentTimeMillis(); delay(5_000) } }
    // Looks after itself: whatever happened to what Android was asked, opening this asks again.
    LaunchedEffect(returns) { RingService.follow(context, store.now { at, zone -> plan(at, zone) }) }
    AlarmsPage(
        book, now, ZoneId.systemDefault(), DateFormat.is24HourFormat(context), problems.firstOrNull(),
        onFix = { p -> if (p.permission != null) ask(listOf(p.permission)) else p.page?.let { context.startSafely(it, fallback = android.content.Intent(android.provider.Settings.ACTION_SETTINGS)) } },
        act = remember(store) { AlarmActions(context, store) },
    )
}

/** What the page's buttons do. */
open class AlarmActions(private val context: Context, private val store: AlarmStore) {
    open fun edit(id: Int) = AlarmEditActivity.open(context, id)
    open fun openRinging(nap: Int = 0) { runCatching { context.startActivity(RingActivity.intent(context, nap)) } }
    open fun turn(id: Int, on: Boolean) { store.now { at, zone -> turn(id, on, at, zone) } }
    open fun skip(id: Int) { store.now { at, zone -> skipNext(id, at, zone) } }
    open fun ringNow(id: Int) = RingService.follow(context, store.now { at, _ -> test(id, at) })
    open fun duplicate(a: Alarm) { store.now { at, zone -> save(a.copy(id = nextId()), at, zone) } }
    open fun delete(id: Int) { store.now { at, zone -> delete(id, at, zone) } }
    open fun putBack(a: Alarm) { store.now { at, zone -> save(a, at, zone) } }
}

@Composable
internal fun AlarmsPage(book: AlarmBook, now: Long, zone: ZoneId, h24: Boolean, problem: AlarmProblem?, onFix: (AlarmProblem) -> Unit, act: AlarmActions) {
    val context = LocalContext.current
    val next = book.next()
    var limits by remember { mutableStateOf(false) }
    var gone by remember { mutableStateOf<Alarm?>(null) }
    LaunchedEffect(gone) { if (gone != null) { delay(8_000); gone = null } }
    val seen = remember { context.getSharedPreferences("env_alarms_page", Context.MODE_PRIVATE) }
    var tip by remember { mutableStateOf(!seen.getBoolean("backup_tip", false)) }

    EnvPanel(
        title = "Alarms",
        subtitle = when {
            book.ringing.isNotEmpty() -> "Ringing now"
            next != null -> "Rings in ${AlarmTimes.until(now, next.second)}"
            book.alarms.isNotEmpty() -> "All off"
            else -> null
        },
        onBack = null,
        actions = {
            var menu by remember { mutableStateOf(false) }
            Box {
                IconButton(onClick = { menu = true }) { Icon(Icons.Filled.MoreVert, contentDescription = "More") }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    DropdownMenuItem(text = { Text("How alarms ring here") }, onClick = { menu = false; limits = true })
                }
            }
        },
        bottomBar = { gone?.let { a -> Strip("Alarm deleted", onUndo = { act.putBack(a); gone = null }, onHide = { gone = null }) } },
    ) {
        Box(Modifier.weight(1f).fillMaxWidth()) {
            if (book.alarms.isEmpty()) EmptyState(EnvIcons.Alarm, "No alarms yet", "Tap + for one. It can make you do math, shake the phone, scan a code or do push-ups before it stops.")
            else LazyColumn(Modifier.fillMaxWidth(), contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 4.dp, bottom = 96.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                problem?.let { p -> item(key = "problem") { Notice(p.text, tone = Tone.Warning, action = p.button, onAction = { onFix(p) }) } }
                if (tip && problem == null) item(key = "tip") {
                    Notice(
                        "Keep your old alarm app on as a backup until these have rung on your phone a few mornings.",
                        action = "Got it", onAction = { tip = false; seen.edit { putBoolean("backup_tip", true) } },
                    )
                }
                items(book.alarms.sortedWith(compareBy({ it.hour }, { it.minute }, { it.id })), key = { it.id }) { a ->
                    AlarmCard(a, book, now, zone, h24, act, Modifier.animateItem()) { gone = a; act.delete(a.id) }
                }
            }
            FloatingActionButton(onClick = { act.edit(0) }, modifier = Modifier.align(Alignment.BottomEnd).padding(20.dp), shape = RoundedCornerShape(22.dp)) {
                Icon(Icons.Filled.Add, contentDescription = "New alarm", modifier = Modifier.size(28.dp))
            }
        }
    }
    if (limits) AlertDialog(
        onDismissRequest = { limits = false },
        title = { Text("How alarms ring here") },
        text = { LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) { items(AlarmHealth.LIMITS) { Text(it) } } },
        confirmButton = { TextButton(onClick = { limits = false }) { Text("OK") } },
    )
}

@Composable
private fun AlarmCard(a: Alarm, book: AlarmBook, now: Long, zone: ZoneId, h24: Boolean, act: AlarmActions, modifier: Modifier, onDelete: () -> Unit) {
    val haptics = rememberHaptics()
    val scheme = MaterialTheme.colorScheme
    val nap = book.nap(a.id)
    val ringing = book.isRinging(a.id)
    val busy = ringing || nap != null
    var menu by remember { mutableStateOf(false) }
    val alpha = if (a.on || busy) 1f else 0.5f
    val time = AlarmTimes.clock(a.hour, a.minute, h24)
    // While it rings or is snoozed, its own screen is where it's turned off (and where its challenges are).
    fun open() = if (busy) act.openRinging(if (ringing) 0 else a.id) else act.edit(a.id)
    Box(modifier) {
        EnvCard(onClick = ::open, onLongClick = { haptics.longPress(); menu = true }, contentPadding = PaddingValues(start = 20.dp, end = 16.dp, top = 14.dp, bottom = 14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    if (a.label.isNotBlank()) Text(a.label, style = MaterialTheme.typography.titleSmall, color = scheme.primary.copy(alpha = alpha), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(
                        buildAnnotatedString {
                            append(time.substringBefore(' '))
                            if (!h24) withStyle(SpanStyle(fontSize = 18.sp)) { append(" ${time.substringAfter(' ')}") }
                        },
                        style = MaterialTheme.typography.displaySmall, fontWeight = FontWeight.SemiBold, color = scheme.onSurface.copy(alpha = alpha),
                    )
                    val skipping = a.on && a.skipDay >= AlarmTimes.day(now, zone)
                    Text(
                        when {
                            ringing -> "Ringing now. Tap to turn it off"
                            nap != null -> "Snoozed until ${AlarmTimes.clock(nap.until, h24, zone)}. Tap to turn it off"
                            skipping -> "${AlarmTimes.days(a, now, zone)} · skipping ${AlarmTimes.dayName(a.skipDay, now, zone)}"
                            else -> AlarmTimes.days(a, now, zone)
                        },
                        style = MaterialTheme.typography.bodyMedium, color = (if (busy) scheme.primary else scheme.onSurfaceVariant).copy(alpha = alpha),
                    )
                    if (a.challenges.isNotEmpty()) {
                        Spacer(Modifier.height(2.dp))
                        Text(a.challenges.joinToString(", then ") { ChallengeWords.short(it) }.replaceFirstChar { it.uppercase() }, style = MaterialTheme.typography.bodyMedium, color = scheme.onSurfaceVariant.copy(alpha = alpha), maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                }
                Switch(
                    checked = a.on || busy,
                    onCheckedChange = { on -> if (busy) open() else { haptics.tick(); act.turn(a.id, on) } },
                    modifier = Modifier.semantics { contentDescription = "Alarm at $time" },
                )
            }
        }
        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
            fun pick(block: () -> Unit): () -> Unit = { menu = false; block() }
            if (busy) DropdownMenuItem(text = { Text("Turn it off") }, onClick = pick(::open))
            else {
                DropdownMenuItem(text = { Text("Edit") }, onClick = pick { act.edit(a.id) })
                if (a.repeats && a.on) DropdownMenuItem(text = { Text(if (a.skipDay >= AlarmTimes.day(now, zone)) "Don't skip" else "Skip the next one") }, onClick = pick { act.skip(a.id) })
                DropdownMenuItem(text = { Text("Ring it now") }, onClick = pick { act.ringNow(a.id) })
                DropdownMenuItem(text = { Text("Duplicate") }, onClick = pick { act.duplicate(a) })
                DropdownMenuItem(text = { Text("Delete") }, onClick = pick(onDelete))
            }
        }
    }
}
