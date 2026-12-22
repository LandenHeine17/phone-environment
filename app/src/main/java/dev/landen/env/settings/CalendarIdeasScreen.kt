package dev.landen.env.settings

import android.Manifest
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.landen.env.core.AppContainer
import dev.landen.env.core.SubScreen
import dev.landen.env.core.ui.Dimens
import dev.landen.env.core.ui.EnvCard
import dev.landen.env.core.ui.SectionLabel
import dev.landen.env.data.AppRef
import dev.landen.env.ideas.CalendarRule
import dev.landen.env.ideas.CalendarRules
import dev.landen.env.ideas.SkipRule
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Settings → Calendar ideas: what gets read, which calendars, and the rules table copied from your
 * calendar-update skill. An app or chat that's off never reaches the prefilter, so it costs nothing.
 */
@Composable
fun CalendarIdeasScreen(container: AppContainer, onBack: () -> Unit, extra: @Composable () -> Unit = {}) {
    val settings by container.settings.state.collectAsStateWithLifecycle()
    var tick by remember { mutableIntStateOf(0) }
    LifecycleResumeEffect(Unit) { tick++; onPauseOrDispose { } }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { tick++ }
    val notifyPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (!granted) container.settings.update { it.copy(ideasTodayNote = false) }
    }
    val apps by produceState<List<AppRef>>(emptyList(), tick) {
        value = withContext(Dispatchers.IO) { runCatching { container.database().feed().apps() }.getOrDefault(emptyList()) }
    }
    val chats by produceState<List<Pair<String, String>>>(emptyList(), settings.ideasSkipChats) {
        value = withContext(Dispatchers.IO) {
            settings.ideasSkipChats.map { key ->
                key to (runCatching { container.database().feed().titleForThread(key) }.getOrNull() ?: key.substringAfter('|').ifBlank { key })
            }
        }
    }
    @Suppress("UNUSED_EXPRESSION") tick
    val canWrite = container.calendarWriter.canWrite()
    val missing = remember(tick, canWrite) { if (canWrite) container.calendarWriter.missingCalendars() else emptyList() }

    SubScreen("Calendar ideas", onBack) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom = 32.dp)) {
            EnvCard(modifier = Modifier.padding(horizontal = Dimens.ScreenPad, vertical = 4.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                    Column(Modifier.weight(1f)) {
                        Text("Look for plans in messages", style = MaterialTheme.typography.titleMedium)
                        Text(
                            "Texts, GroupMe, Outlook, Slack and Gmail notifications are read on the phone. Questions go to Review; nothing is added until you say so.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Switch(checked = settings.ideasOn, onCheckedChange = { on -> container.settings.update { it.copy(ideasOn = on) } })
                }
            }

            // --- M14: auto-add ---
            EnvCard(modifier = Modifier.padding(horizontal = Dimens.ScreenPad, vertical = 4.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                    Column(Modifier.weight(1f)) {
                        Text("Add sure things on their own", style = MaterialTheme.typography.titleMedium)
                        Text(
                            if (settings.ideasAutoAdd) "On. Home shows \"Added … · Undo\" each time, for 12 hours."
                            else "Off: watch-only, everything waits in Review.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Switch(checked = settings.ideasAutoAdd, onCheckedChange = { on -> container.settings.update { it.copy(ideasAutoAdd = on) } })
                }
                Spacer(Modifier.height(6.dp))
                Text(
                    "Only events, only when everything lines up: a clear date and time, you're going, no clash, nothing that repeats, not Abby's classes, " +
                        "and from a school or club email or a chat where you've added 3 plans from Review as they were. Tasks and anything shared always wait for you. " +
                        "Long-press a card in Review for \"Always ask for this chat\".",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                TextButton(onClick = { container.ideaTrust.clear() }) { Text("Forget which chats have earned it") }
            }

            extra()

            // --- What goes in the event, and the one optional ping ---
            EnvCard(modifier = Modifier.padding(horizontal = Dimens.ScreenPad, vertical = 4.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                    Column(Modifier.weight(1f)) {
                        Text("Include the message line", style = MaterialTheme.typography.titleMedium)
                        Text(
                            if (settings.ideasIncludeLine) "On: the event's notes get the first line of the message (it goes to Google with the event)."
                            else "Off: the notes only say where it came from, like \"From GroupMe: Lunabotics\".",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Switch(checked = settings.ideasIncludeLine, onCheckedChange = { on -> container.settings.update { it.copy(ideasIncludeLine = on) } })
                }
                Spacer(Modifier.height(8.dp))
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                    Column(Modifier.weight(1f)) {
                        Text("Quiet note for today's cards", style = MaterialTheme.typography.titleMedium)
                        Text(
                            "One silent notification when a new Review card is for today. Off: Review only shows its count on Home.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Switch(checked = settings.ideasTodayNote, onCheckedChange = { on ->
                        container.settings.update { it.copy(ideasTodayNote = on) }
                        if (on) notifyPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
                    })
                }
            }

            TermsEditor(container, settings.ideasTerms)

            SectionLabel("Calendar access")
            EnvCard(modifier = Modifier.padding(horizontal = Dimens.ScreenPad, vertical = 4.dp)) {
                if (!canWrite) {
                    Text("Phone Env needs calendar access to add events from Review.", style = MaterialTheme.typography.bodyMedium)
                    Spacer(Modifier.height(8.dp))
                    Button(onClick = { permission.launch(arrayOf(Manifest.permission.READ_CALENDAR, Manifest.permission.WRITE_CALENDAR)) }) { Text("Allow calendar") }
                } else if (missing.isEmpty()) {
                    Text("All five calendars are on this phone and ready.", style = MaterialTheme.typography.bodyMedium)
                } else {
                    Text("Not on this phone yet: ${missing.joinToString(", ")}.", style = MaterialTheme.typography.bodyMedium)
                    Text(
                        "In the Google Calendar app: Settings → your account → open each one → turn on Sync. Also check Android Settings → Accounts → Google → Calendar sync.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Spacer(Modifier.height(8.dp))
                Text(
                    "Written only to: ${CalendarRules.ALLOWED.joinToString(", ")}. Never: ${CalendarRules.NEVER_WRITE.joinToString(", ")}, or anyone else's. No guests are ever added.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            SectionLabel("Apps to read", trailing = "${apps.count { it.packageName !in settings.ideasSkipApps }} of ${apps.size} on")
            if (apps.isEmpty()) {
                Text(
                    "Apps show up here once they've posted in the Feed.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 24.dp),
                )
            }
            apps.forEach { app ->
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp).padding(horizontal = 24.dp),
                ) {
                    Text(app.appLabel, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Switch(
                        checked = app.packageName !in settings.ideasSkipApps,
                        onCheckedChange = { on ->
                            container.settings.update { s -> s.copy(ideasSkipApps = if (on) s.ideasSkipApps - app.packageName else s.ideasSkipApps + app.packageName) }
                        },
                    )
                }
            }

            if (chats.isNotEmpty()) {
                SectionLabel("Chats not read")
                chats.forEach { (key, name) ->
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp)) {
                        Text(name, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        TextButton(onClick = { container.settings.update { s -> s.copy(ideasSkipChats = s.ideasSkipChats - key) } }) { Text("Read again") }
                    }
                }
            }

            if (settings.ideasAlwaysAsk.isNotEmpty()) {
                SectionLabel("Chats that always ask")
                settings.ideasAlwaysAsk.forEach { key ->
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp)) {
                        Text(key.substringAfter('|').ifBlank { key }, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        TextButton(onClick = { container.settings.update { s -> s.copy(ideasAlwaysAsk = s.ideasAlwaysAsk - key) } }) { Text("Remove") }
                    }
                }
            }

            RulesEditor(container, settings.ideasRules)
        }
    }
}

/** The rules table: one box of words per calendar, the skip list and the org names. */
@Composable
private fun RulesEditor(container: AppContainer, saved: String) {
    val rules = remember(saved) { CalendarRules.decode(saved) }
    var words by remember(saved) { mutableStateOf(rules.rules.associate { it.calendar to it.words.joinToString(", ") }) }
    var skipAlways by remember(saved) { mutableStateOf(rules.skips.filter { !it.weekdaysOnly }.flatMap { it.words }.joinToString(", ")) }
    var skipWeekdays by remember(saved) { mutableStateOf(rules.skips.filter { it.weekdaysOnly }.flatMap { it.words }.joinToString(", ")) }
    var orgs by remember(saved) { mutableStateOf(rules.orgs.joinToString(", ")) }
    var savedNote by remember { mutableStateOf(false) }
    fun split(s: String) = s.split(',').map { it.trim() }.filter { it.isNotEmpty() }

    SectionLabel("Which calendar")
    Text(
        "Any of these words sends a plan to that calendar. Course codes like MATH 314 go to Landen's Classes; chats with friends default to Personal.",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = 24.dp),
    )
    Column(Modifier.padding(horizontal = Dimens.ScreenPad), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        CalendarRules.ALLOWED.forEach { cal ->
            OutlinedTextField(
                value = words[cal].orEmpty(),
                onValueChange = { v -> words = words + (cal to v); savedNote = false },
                label = { Text(cal) },
                modifier = Modifier.fillMaxWidth(),
            )
        }
        OutlinedTextField(value = skipAlways, onValueChange = { skipAlways = it; savedNote = false }, label = { Text("Never add (you don't go)") }, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(value = skipWeekdays, onValueChange = { skipWeekdays = it; savedNote = false }, label = { Text("Never add on weekdays") }, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(value = orgs, onValueChange = { orgs = it; savedNote = false }, label = { Text("Org names for titles") }, modifier = Modifier.fillMaxWidth())
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Button(onClick = {
                val next = CalendarRules(
                    rules = CalendarRules.ALLOWED.map { CalendarRule(it, split(words[it].orEmpty())) },
                    skips = listOf(SkipRule(split(skipAlways), false), SkipRule(split(skipWeekdays), true)).filter { it.words.isNotEmpty() },
                    orgs = split(orgs),
                    alreadyThere = rules.alreadyThere,
                )
                container.settings.update { it.copy(ideasRules = CalendarRules.encode(next)) }
                savedNote = true
            }) { Text("Save rules") }
            OutlinedButton(onClick = { container.settings.update { it.copy(ideasRules = "") }; savedNote = true }) { Text("Reset") }
            if (savedNote) Text("Saved", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary)
        }
        Text(
            "PROTO meetings are never added: their invites already land on your calendar.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/** School terms for repeating plans: one line each, "Spring 2027 | start | last day of classes | days off". */
@Composable
private fun TermsEditor(container: AppContainer, saved: String) {
    val terms = remember(saved) { dev.landen.env.ideas.Repeats.decode(saved) }
    var text by remember(saved) { mutableStateOf(dev.landen.env.ideas.Repeats.encode(terms)) }
    var savedNote by remember { mutableStateOf(false) }
    SectionLabel("School terms")
    Text(
        "Repeating plans (\"every Thursday at 7\") go in weekly until the last day of classes and skip these days off. " +
            "One term per line: name | first day | last day of classes | days off (a date, or first..last). These are UNL's dates from the registrar.",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = 24.dp),
    )
    Column(Modifier.padding(horizontal = Dimens.ScreenPad, vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(
            value = text,
            onValueChange = { text = it.take(2_000); savedNote = false },
            textStyle = MaterialTheme.typography.bodySmall,
            modifier = Modifier.fillMaxWidth(),
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Button(onClick = {
                val read = dev.landen.env.ideas.Repeats.decode(text)
                container.settings.update { it.copy(ideasTerms = dev.landen.env.ideas.Repeats.encode(read)) }
                text = dev.landen.env.ideas.Repeats.encode(read)
                savedNote = true
            }) { Text("Save terms") }
            OutlinedButton(onClick = { container.settings.update { it.copy(ideasTerms = "") }; savedNote = true }) { Text("Reset") }
            if (savedNote) Text("Saved ${dev.landen.env.ideas.Repeats.decode(text).size} terms", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary)
        }
    }
}
