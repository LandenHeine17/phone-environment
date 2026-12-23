package dev.landen.env.settings

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.landen.env.core.AppContainer
import dev.landen.env.core.ui.GroupDivider
import dev.landen.env.core.ui.RowGroup
import dev.landen.env.core.ui.SectionLabel
import dev.landen.env.core.ui.SettingRow
import dev.landen.env.core.ui.SwitchRow
import dev.landen.env.handle.FeedTile
import dev.landen.env.home.AppEntry
import dev.landen.env.notifications.model.Denylist
import dev.landen.env.notifications.model.Running
import dev.landen.env.notifications.model.TakeoverPolicy

/** The strip under the status bar that pulls the Feed down in any app, and the tile in Samsung's panel. */
@Composable
internal fun PullDownPage(c: AppContainer, onBack: () -> Unit) {
    val context = LocalContext.current
    val s by c.settings.state.collectAsStateWithLifecycle()
    var changed by remember { mutableIntStateOf(0) }
    val returns = rememberReturns()
    val canDraw = remember(returns) { c.edgeHandle.canDraw() }
    val tile = remember(returns, changed) { FeedTile.isAdded(context) }
    var tileProblem by remember { mutableStateOf<String?>(null) }

    Page(SettingsPage.PullDown.title, onBack) {
        PageCard {
            Text(
                "A small strip sits just under the status bar in every app. Drag it down to peek at the Feed, keep going for all of it. " +
                    "Dragging from the very top still opens Samsung's panel.",
                style = MaterialTheme.typography.bodyMedium,
            )
            Step("Let Phone Env show over other apps", done = canDraw) {
                context.startSafely(
                    Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${context.packageName}")),
                    SystemChecks.appInfoIntent(context),
                )
            }
            CardSwitch(
                "Show the strip",
                if (s.feedHandle && !canDraw) "Shows once it's allowed above" else "Hides on Home, on the lock screen and sideways. Android also hides it in its own settings",
                checked = s.feedHandle && canDraw,
                enabled = canDraw,
            ) { on -> c.settings.update { it.copy(feedHandle = on) } }
        }
        if (s.feedHandle && canDraw) {
            SectionLabel("Where it sits")
            PageCard {
                Small("It's showing now, so you can watch it move.")
                Choice("Place", listOf("Top" to true, "Side" to false), s.feedHandleTop) { top -> c.settings.update { it.copy(feedHandleTop = top) } }
                if (s.feedHandleTop) {
                    Spot("Across the top. The middle stays clear of most apps' buttons.", s.feedHandleX, 0f..1f) { x -> c.settings.update { it.copy(feedHandleX = x) } }
                } else {
                    Choice("Side", listOf("Left" to false, "Right" to true), s.feedHandleRight) { right -> c.settings.update { it.copy(feedHandleRight = right) } }
                    Spot("How far down", s.feedHandleY, 0.05f..0.7f) { y -> c.settings.update { it.copy(feedHandleY = y) } }
                }
            }
        }
        SectionLabel("Feed tile in Samsung's panel", trailing = if (tile) "Added" else null)
        PageCard {
            Text("For when you pull Samsung's panel down out of habit: the Feed is one tap away.", style = MaterialTheme.typography.bodyMedium)
            if (!tile) {
                Button(onClick = {
                    tileProblem = null
                    FeedTile.requestAdd(context) { problem -> tileProblem = problem; changed++ }
                }) { Text("Add the tile") }
                tileProblem?.let { Small(it, MaterialTheme.colorScheme.error) }
            }
            Small("To move it into the first row: pull the panel all the way down, tap the pencil, drag Feed up, tap Done.")
        }
    }
}

@Composable
private fun <T> Choice(label: String, options: List<Pair<String, T>>, selected: T, onSelect: (T) -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.width(56.dp))
        options.forEach { (name, value) -> FilterChip(selected = value == selected, onClick = { onSelect(value) }, label = { Text(name) }) }
    }
}

/** A slider that saves when you let go. */
@Composable
private fun Spot(label: String, saved: Float, range: ClosedFloatingPointRange<Float>, onSave: (Float) -> Unit) {
    var at by remember(saved) { mutableFloatStateOf(saved) }
    Text(label, style = MaterialTheme.typography.bodyMedium)
    Slider(value = at, onValueChange = { at = it }, onValueChangeFinished = { onSave(at) }, valueRange = range)
}

/** Clearing notifications from Samsung's panel once the Feed has them. Off unless you turn it on. */
@Composable
internal fun HidePanelPage(c: AppContainer, onBack: () -> Unit) {
    val context = LocalContext.current
    val s by c.settings.state.collectAsStateWithLifecycle()
    val apps by c.apps.apps.collectAsStateWithLifecycle()
    val choices = remember(apps) { apps.choices() }
    val lockParty = c.lockPartyPackage()
    val version by c.live.version.collectAsStateWithLifecycle()
    // What's running now, plus anything already switched on.
    val running = remember(version, s.learnedRules) {
        c.live.all().values.mapNotNull { e -> e.prepared?.let { runCatching { c.pipeline.running(it) }.getOrNull() } }
            .filter { it.shown || it.packageName in s.panelHidden }.distinctBy { it.packageName }.associateBy { it.packageName }
    }
    val alwaysOn = (running.keys + s.panelHidden).mapNotNull { pkg ->
        val name = running[pkg]?.appLabel ?: choices.firstOrNull { it.packageName == pkg }?.label ?: return@mapNotNull null
        pkg to name
    }.sortedBy { it.second.lowercase() }

    Page(SettingsPage.HidePanel.title, onBack) {
        SectionLabel("Things that stay up while they run")
        PageText("They're in the Running row at the top of the Feed. Switch one on here and it also leaves Samsung's bar. The app keeps running, and if you ever remove Phone Env they come back by themselves within the hour.")
        if (alwaysOn.isEmpty()) PageText("Nothing is running right now. Apps show up here once they do.")
        else RowGroup {
            alwaysOn.forEachIndexed { i, (pkg, name) ->
                if (i > 0) GroupDivider()
                val note = running[pkg]
                SwitchRow(
                    name,
                    checked = pkg in s.panelHidden && note?.stuck == null,
                    onCheckedChange = { on -> c.settings.update { it.copy(panelHidden = if (on) it.panelHidden + pkg else it.panelHidden - pkg) } },
                    subtitle = when {
                        note == null -> "Not running now"
                        note.stuck != null -> note.stuck
                        else -> Running.hideCost(note.kind)
                    },
                    enabled = note?.stuck == null,
                )
            }
        }
        SectionLabel("Everything else")
        PageCard {
            CardSwitch(
                "Hide what the Feed already has",
                "Clears a notification from Samsung's panel right after the Feed saves it",
                checked = s.takeoverEnabled,
            ) { on -> c.settings.update { it.copy(takeoverEnabled = on, takeoverOffReason = null) } }
            s.takeoverOffReason?.let { Small("It turned itself off: $it.", MaterialTheme.colorScheme.error) }
            Small("The sound and pop-up still happen first, and your lock screen will show almost nothing from these apps. If Phone Env stops working this turns itself off, but what it already cleared is only in the Feed.")
            Small("Never calls, alarms, timers, music, emergency alerts, sign-in codes, system or Samsung apps, or Lock Party.")
        }
        if (!s.takeoverEnabled) return@Page
        RowGroup(Modifier.padding(top = 8.dp)) {
            SwitchRow("Every app", checked = s.takeoverAllApps, onCheckedChange = { on -> c.settings.update { it.copy(takeoverAllApps = on) } }, subtitle = "Off: only the ones you tick below")
        }
        if (s.takeoverAllApps) return@Page
        SectionLabel("Only these", trailing = "${s.takeoverApps.size} ticked")
        choices.forEach { app ->
            val blocked = TakeoverPolicy.blockedReason(app.packageName, lockParty, context.packageName)
            AppCheck(app.label, blocked, checked = app.packageName in s.takeoverApps, enabled = blocked == null) { on ->
                c.settings.update { it.copy(takeoverApps = if (on) it.takeoverApps + app.packageName else it.takeoverApps - app.packageName) }
            }
        }
    }
}

/** Apps the Feed keeps short, apps it never reads, and where Lock Party is. */
@Composable
internal fun QuietAppsPage(c: AppContainer, onBack: () -> Unit) {
    val s by c.settings.state.collectAsStateWithLifecycle()
    val apps by c.apps.apps.collectAsStateWithLifecycle()
    val choices = remember(apps) { apps.choices() }
    val lockParty = c.lockPartyPackage()
    var picking by remember { mutableStateOf<Picking?>(null) }
    var lockPartyField by remember { mutableStateOf(s.lockPartyPackage.orEmpty()) }
    fun name(pkg: String) = choices.firstOrNull { it.packageName == pkg }?.label ?: pkg

    Page(SettingsPage.QuietApps.title, onBack) {
        SectionLabel("Quiet", trailing = "${s.quietApps.size}")
        PageText("Stays folded in the Feed: no preview, no reply box. Opening it still goes through any app blocker.")
        RowGroup {
            s.quietApps.sortedBy(::name).forEach { pkg ->
                Removable(name(pkg)) { c.settings.update { it.copy(quietApps = it.quietApps - pkg) } }
                GroupDivider()
            }
            SettingRow("Pick apps", onClick = { picking = Picking.Quiet })
        }
        val (here, notHere) = s.denylist.partition { pkg -> choices.any { it.packageName == pkg } }
        SectionLabel("Never read", trailing = "${here.size}")
        PageText(
            "Dropped before anything is saved." +
                if (notHere.isEmpty()) "" else " ${notHere.size} more are on the list in case you install them: banks, password managers and sign-in apps.",
        )
        RowGroup {
            here.sortedBy(::name).forEach { pkg ->
                Removable(name(pkg)) { c.settings.update { it.copy(denylist = it.denylist - pkg) } }
                GroupDivider()
            }
            SettingRow("Pick apps", onClick = { picking = Picking.NeverRead })
            if (s.denylist != Denylist.DEFAULT) {
                GroupDivider()
                SettingRow("Back to the usual list", onClick = { c.settings.update { it.copy(denylist = Denylist.DEFAULT) } })
            }
        }
        if (s.userRules.isNotEmpty()) {
            SectionLabel("Where you moved things")
            RowGroup {
                s.userRules.forEachIndexed { i, r ->
                    if (i > 0) GroupDivider()
                    Removable("${r.packageName?.let(::name) ?: "Any app"}${r.sender?.let { " · $it" } ?: ""} → ${r.section.title}") {
                        c.settings.update { it.copy(userRules = it.userRules - r) }
                    }
                }
            }
        }
        SectionLabel("Lock Party")
        PageCard {
            Text(
                if (lockParty != null) "Found: ${name(lockParty)}. Its notifications are never touched."
                else "Not found by name. If you have it, type its package name so it's never touched.",
                style = MaterialTheme.typography.bodyMedium,
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(lockPartyField, { lockPartyField = it.trim() }, Modifier.weight(1f), label = { Text("Package name (optional)") }, singleLine = true)
                TextButton(onClick = { c.settings.update { it.copy(lockPartyPackage = lockPartyField.ifBlank { null }) } }) { Text("Save") }
            }
        }
    }
    picking?.let { list ->
        val ticked = if (list == Picking.Quiet) s.quietApps else s.denylist
        PickApps(
            title = if (list == Picking.Quiet) "Quiet apps" else "Never read",
            apps = choices,
            ticked = ticked,
            onChange = { pkg, on ->
                c.settings.update {
                    if (list == Picking.Quiet) it.copy(quietApps = if (on) it.quietApps + pkg else it.quietApps - pkg)
                    else it.copy(denylist = if (on) it.denylist + pkg else it.denylist - pkg)
                }
            },
            onDone = { picking = null },
        )
    }
}

private enum class Picking { Quiet, NeverRead }

@Composable
private fun Removable(name: String, onRemove: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(name, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
        TextButton(onClick = onRemove) { Text("Remove") }
    }
}

private fun List<AppEntry>.choices(): List<AppEntry> = filter { !it.isWorkProfile }.distinctBy { it.packageName }.sortedBy { it.label.lowercase() }
