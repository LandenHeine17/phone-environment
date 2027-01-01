package dev.landen.env.settings

import android.Manifest
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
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
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.landen.env.MainActivity
import dev.landen.env.core.AppContainer
import dev.landen.env.core.ui.Dimens
import dev.landen.env.core.ui.EnvIcons
import dev.landen.env.core.ui.GroupDivider
import dev.landen.env.core.ui.RowGroup
import dev.landen.env.core.ui.SectionLabel
import dev.landen.env.core.ui.SettingRow
import dev.landen.env.core.ui.SwitchRow
import dev.landen.env.core.ui.rememberPermissionAsk
import dev.landen.env.data.AppRef
import dev.landen.env.ideas.CalendarRule
import dev.landen.env.ideas.CalendarRules
import dev.landen.env.ideas.Repeats
import dev.landen.env.ideas.SkipRule
import dev.landen.env.tasks.TasksClient
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.text.DateFormat
import java.util.Date

/** To-dos and plans suggested from messages: on or off, how much it does by itself, and which apps and chats it reads. */
@Composable
internal fun PlansPage(c: AppContainer, nav: SettingsNav) {
    val s by c.settings.state.collectAsStateWithLifecycle()
    val returns = rememberReturns()
    var answers by remember { mutableIntStateOf(0) }
    val askCalendar = rememberPermissionAsk { answers++ }
    val askNotes = rememberPermissionAsk { ok -> if (!ok) c.settings.update { it.copy(ideasTodayNote = false) } }
    val canWrite = remember(returns, answers) { c.calendarWriter.canWrite() }
    val missing by produceState<List<String>>(emptyList(), returns, answers) {
        value = if (canWrite) withContext(Dispatchers.IO) { c.calendarWriter.missingCalendars() } else emptyList()
    }
    val apps by produceState<List<AppRef>>(emptyList(), returns) {
        value = withContext(Dispatchers.IO) { runCatching { c.database().feed().apps() }.getOrDefault(emptyList()) }
    }
    val chats by produceState<List<Pair<String, String>>>(emptyList(), s.ideasSkipChats) {
        value = withContext(Dispatchers.IO) {
            s.ideasSkipChats.map { key -> key to (runCatching { c.database().feed().titleForThread(key) }.getOrNull() ?: chatName(key)) }
        }
    }

    Page(SettingsPage.Plans.title, nav::back) {
        RowGroup(Modifier.padding(top = 8.dp)) {
            SwitchRow(
                "Look for to-dos and plans in messages",
                checked = s.ideasOn,
                onCheckedChange = { on -> c.settings.update { it.copy(ideasOn = on) } },
                subtitle = "Read on the phone. They wait in Review until you answer",
            )
            GroupDivider()
            SettingRow("Open Review", icon = EnvIcons.Inbox, onClick = { nav.room(MainActivity.SCREEN_REVIEW) })
            GroupDivider()
            SettingRow("What I've learned", subtitle = "What your Noes quieted, and what you explained", icon = Icons.Filled.Star, onClick = { nav.open(SettingsPage.Learned) })
        }
        if (!s.ideasOn) return@Page

        SectionLabel("Adding to Google Calendar")
        PageCard {
            when {
                !canWrite -> {
                    Text("Phone Env needs calendar access to add what you say yes to.", style = MaterialTheme.typography.bodyMedium)
                    Button(onClick = { askCalendar(listOf(Manifest.permission.READ_CALENDAR, Manifest.permission.WRITE_CALENDAR)) }) { Text("Allow calendar") }
                }
                missing.isEmpty() -> Text("Ready. All five of your calendars are on this phone.", style = MaterialTheme.typography.bodyMedium)
                else -> {
                    Text("Not on this phone yet: ${missing.joinToString(", ")}.", style = MaterialTheme.typography.bodyMedium)
                    Small("In Google Calendar: Settings → each calendar → turn on Sync.")
                }
            }
            CardSwitch(
                "Add sure things by themselves",
                if (s.ideasAutoAdd) "On. Home shows \"Added\" with Undo for 12 hours" else "Off. Everything waits in Review",
                checked = s.ideasAutoAdd,
            ) { on -> c.settings.update { it.copy(ideasAutoAdd = on) } }
            if (s.ideasAutoAdd) {
                Small(
                    "Only events with a clear date and time, no clash and nothing that repeats, from a school or club email or a chat where " +
                        "you've added 3 plans as they were. Tasks always wait for you.",
                )
                TextButton(onClick = { c.ideaTrust.clear() }) { Text("Forget which chats have earned it") }
            }
            CardSwitch(
                "Put the message in the event",
                if (s.ideasIncludeLine) "On. Its first line goes to Google with the event" else "Off. Only says where it came from, like \"From GroupMe\"",
                checked = s.ideasIncludeLine,
            ) { on -> c.settings.update { it.copy(ideasIncludeLine = on) } }
            CardSwitch("Tell me about plans for today", "One silent notification when a new suggestion is for today", checked = s.ideasTodayNote) { on ->
                c.settings.update { it.copy(ideasTodayNote = on) }
                if (on) askNotes(listOf(Manifest.permission.POST_NOTIFICATIONS))
            }
            Small("Only ever adds to ${CalendarRules.ALLOWED.joinToString(", ")}. Never adds guests.")
        }

        SectionLabel("Apps to read", trailing = if (apps.isEmpty()) null else "${apps.count { it.packageName !in s.ideasSkipApps }} of ${apps.size}")
        if (apps.isEmpty()) PageText("Apps show up here once they've posted in the Feed.")
        apps.forEach { app ->
            AppCheck(app.appLabel, null, checked = app.packageName !in s.ideasSkipApps) { on ->
                c.settings.update { it.copy(ideasSkipApps = if (on) it.ideasSkipApps - app.packageName else it.ideasSkipApps + app.packageName) }
            }
        }
        if (chats.isNotEmpty()) {
            SectionLabel("Chats not read")
            chats.forEach { (key, name) -> ChatLine(name, "Read again") { c.settings.update { it.copy(ideasSkipChats = it.ideasSkipChats - key) } } }
        }
        if (s.ideasAlwaysAsk.isNotEmpty()) {
            SectionLabel("Chats that always ask")
            s.ideasAlwaysAsk.forEach { key -> ChatLine(chatName(key), "Remove") { c.settings.update { it.copy(ideasAlwaysAsk = it.ideasAlwaysAsk - key) } } }
        }
    }
}

private fun chatName(key: String) = key.substringAfter('|').removePrefix("from|").ifBlank { key }

@Composable
private fun ChatLine(name: String, button: String, onClick: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp)) {
        Text(name, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
        TextButton(onClick = onClick) { Text(button) }
    }
}

@Composable
internal fun PlanRulesPage(c: AppContainer, onBack: () -> Unit) {
    val s by c.settings.state.collectAsStateWithLifecycle()
    Page(SettingsPage.PlanRules.title, onBack) {
        RulesEditor(c, s.ideasRules)
        TermsEditor(c, s.ideasTerms)
    }
}

/** One box of words per calendar, the skip list and the org names. */
@Composable
private fun RulesEditor(c: AppContainer, saved: String) {
    val rules = remember(saved) { CalendarRules.decode(saved) }
    var words by remember(saved) { mutableStateOf(rules.rules.associate { it.calendar to it.words.joinToString(", ") }) }
    var skipAlways by remember(saved) { mutableStateOf(rules.skips.filter { !it.weekdaysOnly }.flatMap { it.words }.joinToString(", ")) }
    var skipWeekdays by remember(saved) { mutableStateOf(rules.skips.filter { it.weekdaysOnly }.flatMap { it.words }.joinToString(", ")) }
    var orgs by remember(saved) { mutableStateOf(rules.orgs.joinToString(", ")) }
    var note by remember { mutableStateOf<String?>(null) }
    fun split(s: String) = s.split(',').map { it.trim() }.filter { it.isNotEmpty() }

    PageText("Any of these words sends a plan to that calendar. Course codes like MATH 314 go to Landen's Classes, and chats with friends go to Personal.")
    Column(Modifier.padding(horizontal = Dimens.ScreenPad), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        CalendarRules.ALLOWED.forEach { cal -> Words(cal, words[cal].orEmpty()) { words = words + (cal to it); note = null } }
        Words("Never add (you don't go)", skipAlways) { skipAlways = it; note = null }
        Words("Never add on weekdays", skipWeekdays) { skipWeekdays = it; note = null }
        Words("Org names for titles", orgs) { orgs = it; note = null }
        SaveOrReset(
            note,
            onSave = {
                val next = CalendarRules(
                    rules = CalendarRules.ALLOWED.map { CalendarRule(it, split(words[it].orEmpty())) },
                    skips = listOf(SkipRule(split(skipAlways), false), SkipRule(split(skipWeekdays), true)).filter { it.words.isNotEmpty() },
                    orgs = split(orgs),
                    alreadyThere = rules.alreadyThere,
                )
                c.settings.update { it.copy(ideasRules = CalendarRules.encode(next)) }
                note = "Saved"
            },
            onReset = { c.settings.update { it.copy(ideasRules = "") }; note = "Reset" },
        )
        Small("PROTO meetings are never added, because their invites already land on your calendar.")
    }
}

/** School terms for repeating plans: one line each, "Spring 2027 | start | last day of classes | days off". */
@Composable
private fun TermsEditor(c: AppContainer, saved: String) {
    var text by remember(saved) { mutableStateOf(Repeats.encode(Repeats.decode(saved))) }
    var note by remember { mutableStateOf<String?>(null) }
    SectionLabel("School terms")
    PageText(
        "\"Every Thursday at 7\" goes in weekly until the last day of classes and skips days off. " +
            "One term per line: name | first day | last day of classes | days off (a date, or first..last).",
    )
    Column(Modifier.padding(horizontal = Dimens.ScreenPad), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(
            value = text,
            onValueChange = { text = it.take(2_000); note = null },
            textStyle = MaterialTheme.typography.bodySmall,
            modifier = Modifier.fillMaxWidth(),
        )
        SaveOrReset(
            note,
            onSave = {
                val read = Repeats.decode(text)
                c.settings.update { it.copy(ideasTerms = Repeats.encode(read)) }
                text = Repeats.encode(read)
                note = "Saved ${read.size} terms"
            },
            onReset = { c.settings.update { it.copy(ideasTerms = "") }; note = "Reset" },
        )
    }
}

@Composable
private fun Words(label: String, value: String, onChange: (String) -> Unit) =
    OutlinedTextField(value = value, onValueChange = onChange, label = { Text(label) }, modifier = Modifier.fillMaxWidth())

@Composable
private fun SaveOrReset(note: String?, onSave: () -> Unit, onReset: () -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        Button(onClick = onSave) { Text("Save") }
        OutlinedButton(onClick = onReset) { Text("Reset") }
        if (note != null) Text(note, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary)
    }
}

/** To-do as a Google Tasks list. Optional: without it To-do stays on the phone. */
@Composable
internal fun TasksPage(c: AppContainer, onBack: () -> Unit) {
    val state by c.tasksSync.state.collectAsStateWithLifecycle()
    val connect = rememberGoogleConnect(c.tasksClient.access, onToken = c.tasksSync::connected)
    Page(SettingsPage.Tasks.title, onBack) {
        PageCard {
            Text(
                when {
                    state.on && state.needsReconnect -> "Needs reconnecting"
                    state.on && state.syncing -> "Syncing…"
                    state.on && state.syncedAt > 0 -> "Synced at ${DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(state.syncedAt))}"
                    state.on -> "On"
                    else -> "Off"
                },
                style = MaterialTheme.typography.titleMedium,
            )
            Text(
                "To-do becomes a Google Tasks list called \"${TasksClient.LIST_TITLE}\", so it's on your laptop and in Google Calendar too. " +
                    "It still works with no signal, and Phone Env only touches that one list.",
                style = MaterialTheme.typography.bodyMedium,
            )
            ConnectButtons(
                on = state.on,
                needsReconnect = state.needsReconnect,
                name = "Google Tasks",
                refresh = "Sync now",
                busy = state.syncing,
                onConnect = connect.start,
                onRefresh = { c.tasksSync.refresh(0) },
                onDisconnect = { c.tasksSync.disconnect() },
            )
            (connect.problem ?: state.error)?.let { Small(it, MaterialTheme.colorScheme.error) }
            Small("To-dos already on the phone go up on the first sync. Disconnecting keeps them here and leaves the list in Google Tasks.")
        }
        if (!state.on) GoogleSetupSteps(api = "Google Tasks API")
    }
}
