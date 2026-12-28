package dev.landen.env.settings

import android.content.Intent
import android.provider.Settings
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.landen.env.BuildConfig
import dev.landen.env.MainActivity
import dev.landen.env.cards.CalendarSource
import dev.landen.env.core.AppContainer
import dev.landen.env.core.ui.EnvIcons
import dev.landen.env.core.ui.GroupDivider
import dev.landen.env.core.ui.Notice
import dev.landen.env.core.ui.RowGroup
import dev.landen.env.core.ui.SectionLabel
import dev.landen.env.core.ui.SettingRow
import dev.landen.env.core.ui.SwitchRow
import dev.landen.env.core.ui.Tone
import dev.landen.env.core.ui.rememberPermissionAsk
import dev.landen.env.handle.FeedTile
import dev.landen.env.ideas.model.ModelStore
import dev.landen.env.looks.Backdrop
import dev.landen.env.looks.ModeLooksStore
import dev.landen.env.plane.RoomLayout
import dev.landen.env.update.UpdateState
import dev.landen.env.update.settingsText
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** The first screen: what still needs you, then six places to go. */
@Composable
internal fun MainPage(c: AppContainer, nav: SettingsNav) {
    val context = LocalContext.current
    val settings by c.settings.state.collectAsStateWithLifecycle()
    val active by c.modes.active.collectAsStateWithLifecycle()
    val update by c.updates.state.collectAsStateWithLifecycle()
    val allowed by c.systemLook.allowed.collectAsStateWithLifecycle()
    val looks by c.looks.looks.collectAsStateWithLifecycle()
    val returns = rememberReturns()
    val missing = remember(returns, settings, allowed, looks) { SetupFacts.read(context, c).missing.size }

    Page("Settings", nav::back) {
        if (missing > 0) {
            Notice(
                if (missing == 1) "One thing is left to set up." else "$missing things are left to set up.",
                title = "Finish setup",
                action = "Show me",
                onAction = { nav.open(SettingsPage.Setup) },
            )
        }
        (update as? UpdateState.Available)?.let { u ->
            Notice("Version 0.1.${u.release.versionCode} is ready. You have ${BuildConfig.VERSION_NAME}.", title = "Update", tone = Tone.Success, action = "Install update") {
                c.updates.install(u.release)
            }
        }
        RowGroup(Modifier.padding(top = 8.dp)) {
            SettingRow(SettingsPage.Home.title, subtitle = "Background, modes (${active.mode.name} now), weather, rooms", icon = Icons.Filled.Home, onClick = { nav.open(SettingsPage.Home) })
            GroupDivider()
            SettingRow(SettingsPage.Feed.title, subtitle = "What shows, and pulling it down anywhere", icon = Icons.Filled.Notifications, onClick = { nav.open(SettingsPage.Feed) })
            GroupDivider()
            SettingRow(SettingsPage.Calendar.title, subtitle = "Google Calendar, plans from messages, Google Tasks", icon = Icons.Filled.DateRange, onClick = { nav.open(SettingsPage.Calendar) })
            GroupDivider()
            SettingRow(SettingsPage.Voice.title, subtitle = "Twist to open apps, shake for commands", icon = EnvIcons.Mic, onClick = { nav.open(SettingsPage.Voice) })
            GroupDivider()
            SettingRow(SettingsPage.Accounts.title, subtitle = "Gmail, the on-phone AI, Private Space", icon = Icons.Filled.Person, onClick = { nav.open(SettingsPage.Accounts) })
            GroupDivider()
            SettingRow(SettingsPage.About.title, subtitle = "Updates, backup, feedback · ${BuildConfig.VERSION_NAME}", icon = Icons.Filled.Info, onClick = { nav.open(SettingsPage.About) })
        }
    }
}

@Composable
internal fun HomePage(c: AppContainer, nav: SettingsNav) {
    val settings by c.settings.state.collectAsStateWithLifecycle()
    val active by c.modes.active.collectAsStateWithLifecycle()
    val allowed by c.systemLook.allowed.collectAsStateWithLifecycle()
    val looks by c.looks.looks.collectAsStateWithLifecycle()
    val screens by c.looks.screens.collectAsStateWithLifecycle()
    val lock by c.lockScreen.state.collectAsStateWithLifecycle()
    val picked by c.immich.state.collectAsStateWithLifecycle()
    val rooms = RoomLayout.decode(settings.roomLayout).rooms.size
    Page(SettingsPage.Home.title, nav::back) {
        RowGroup(Modifier.padding(top = 8.dp)) {
            SettingRow(
                "Background",
                subtitle = when (looks[ModeLooksStore.BACKGROUND]?.backdrop) {
                    Backdrop.Photo -> "Your photo"
                    Backdrop.Album -> "Photos from your album, at random"
                    Backdrop.Immich -> "Your photos from Immich, at random"
                    else -> "Your wallpaper. Pick a photo or an album"
                },
                icon = Icons.Filled.Star,
                onClick = { nav.open(SettingsPage.Background) },
            )
            GroupDivider()
            SettingRow("Lock screen", subtitle = lockLine(lock, picked), icon = Icons.Filled.Lock, onClick = { nav.open(SettingsPage.Immich) })
            GroupDivider()
            SettingRow(SettingsPage.OtherScreens.title, subtitle = otherScreensLine(screens), icon = EnvIcons.Picture, onClick = { nav.open(SettingsPage.OtherScreens) })
            GroupDivider()
            SettingRow("Modes", subtitle = "${active.mode.name} is on. Pins and cards for each, and when it turns on", icon = EnvIcons.Palette, onClick = { nav.open(SettingsPage.Modes) })
            GroupDivider()
            SettingRow("Weather", subtitle = settings.weatherCity ?: if (c.weather.hasLocationPermission()) "Where you are" else "Not set up", icon = Icons.Filled.LocationOn, onClick = { nav.open(SettingsPage.Weather) })
            GroupDivider()
            SettingRow("Rooms", subtitle = "$rooms on your map. Add or remove Notes and Apps", icon = Icons.Filled.Home, onClick = { nav.open(SettingsPage.Rooms) })
            GroupDivider()
            SettingRow(
                SettingsPage.PhoneLook.title,
                subtitle = if (allowed) "Keep the phone dark, and which modes go gray" else "Needs one command from your laptop",
                icon = EnvIcons.Bolt,
                onClick = { nav.open(SettingsPage.PhoneLook) },
            )
        }
        SectionLabel("Look and feel")
        RowGroup {
            SwitchRow(
                "Color everything by mode",
                checked = settings.modeTint,
                onCheckedChange = { on -> c.settings.update { it.copy(modeTint = on) } },
                subtitle = "Buttons and highlights take the mode's color",
            )
            GroupDivider()
            SwitchRow(
                "Vibration",
                checked = settings.haptics,
                onCheckedChange = { on -> c.settings.update { it.copy(haptics = on) } },
                subtitle = "Small taps for swipes and confirmations",
            )
        }
    }
}

@Composable
internal fun FeedPage(c: AppContainer, nav: SettingsNav) {
    val context = LocalContext.current
    val s by c.settings.state.collectAsStateWithLifecycle()
    val hits by c.learnedStats.hits.collectAsStateWithLifecycle()
    val returns = rememberReturns()
    val canDraw = remember(returns) { c.edgeHandle.canDraw() }
    val tile = remember(returns) { FeedTile.isAdded(context) }
    val promos = hits[dev.landen.env.notifications.model.Pipeline.PROMO_RULE]?.count ?: 0
    Page(SettingsPage.Feed.title, nav::back) {
        RowGroup(Modifier.padding(top = 8.dp)) {
            SettingRow(
                "Pull the Feed down",
                subtitle = when {
                    s.feedHandle && canDraw -> "On, in any app" + if (tile) ", plus a tile in Samsung's panel" else ""
                    s.feedHandle -> "Needs a permission"
                    else -> "Off"
                },
                icon = EnvIcons.Swipe,
                onClick = { nav.open(SettingsPage.PullDown) },
            )
            GroupDivider()
            SettingRow("What I've learned", subtitle = if (s.learnedRules.isEmpty()) "Hold anything in the Feed to teach it" else "${s.learnedRules.size} things you taught it", icon = EnvIcons.Inbox, onClick = { nav.open(SettingsPage.Learned) })
            GroupDivider()
            SettingRow("Quiet and skipped apps", subtitle = "${s.quietApps.size} quiet. Banks and passwords are never read", icon = Icons.Filled.Notifications, onClick = { nav.open(SettingsPage.QuietApps) })
            GroupDivider()
            SettingRow(
                "Hide from Samsung's panel",
                subtitle = when {
                    !s.takeoverEnabled -> "Always-on ones like Tailscale, or everything"
                    s.takeoverAllApps -> "Every app"
                    else -> "${s.takeoverApps.size} apps"
                },
                icon = Icons.Filled.Lock,
                onClick = { nav.open(SettingsPage.HidePanel) },
            )
        }
        SectionLabel("What shows")
        RowGroup {
            SwitchRow(
                "Hide ads and promotions",
                checked = s.hidePromos,
                onCheckedChange = { on -> c.settings.update { it.copy(hidePromos = on) } },
                subtitle = "Deals, rewards and newsletters stay out. Texts from people always show." + if (promos > 0) " Kept out so far: $promos." else "",
            )
            GroupDivider()
            SwitchRow(
                "Hide previews",
                checked = s.hidePreviews,
                onCheckedChange = { on -> c.settings.update { it.copy(hidePreviews = on) } },
                subtitle = "Only the app and sender until you tap",
            )
            GroupDivider()
            SwitchRow(
                "Stay in sync with Samsung's panel",
                checked = s.shadeSync,
                onCheckedChange = { on -> c.settings.update { it.copy(shadeSync = on) } },
                subtitle = "Clear or open it in one and it leaves the other",
            )
        }
    }
}

@Composable
internal fun CalendarPage(c: AppContainer, nav: SettingsNav) {
    val s by c.settings.state.collectAsStateWithLifecycle()
    val tasks by c.tasksSync.state.collectAsStateWithLifecycle()
    var asked by remember { mutableStateOf(0) }
    val returns = rememberReturns()
    val ask = rememberPermissionAsk { asked++ }
    val allowed = remember(returns, asked) { c.calendar.hasPermission() }
    var calendars by remember { mutableStateOf<List<CalendarSource.CalendarInfo>>(emptyList()) }
    LaunchedEffect(returns, asked) { calendars = withContext(Dispatchers.IO) { c.calendar.calendars() } }

    Page(SettingsPage.Calendar.title, nav::back) {
        RowGroup(Modifier.padding(top = 8.dp)) {
            SettingRow("Plans from messages", subtitle = if (s.ideasOn) "On. Questions wait in Review" else "Off", icon = EnvIcons.Inbox, onClick = { nav.open(SettingsPage.Plans) })
            GroupDivider()
            SettingRow("Which calendar gets what", subtitle = "Words that send a plan to a calendar, and school terms", icon = Icons.Filled.DateRange, onClick = { nav.open(SettingsPage.PlanRules) })
            GroupDivider()
            SettingRow(
                "Google Tasks",
                subtitle = when {
                    tasks.on && tasks.needsReconnect -> "Needs reconnecting"
                    tasks.on -> "To-do is synced"
                    else -> "Off. To-dos stay on the phone"
                },
                icon = Icons.Filled.Check,
                onClick = { nav.open(SettingsPage.Tasks) },
            )
        }
        SectionLabel("Google Calendar")
        if (!allowed) {
            PageCard {
                Text("Phone Env reads and adds to the Google calendars that sync to this phone. No other sign-in needed.", style = MaterialTheme.typography.bodyMedium)
                Button(onClick = { ask(listOf(android.Manifest.permission.READ_CALENDAR)) }) { Text("Allow calendar") }
            }
        } else {
            PageText(
                if (s.calendarIds.isEmpty()) "Every calendar shows on Home and in Plans. Tick some to show only those."
                else "Only the ticked ones show on Home, in Plans and in mode rules.",
            )
            calendars.forEach { cal ->
                AppCheck(cal.name, cal.account, checked = cal.id in s.calendarIds) { on ->
                    c.settings.update { it.copy(calendarIds = if (on) it.calendarIds + cal.id else it.calendarIds - cal.id) }
                }
            }
        }
    }
}

@Composable
internal fun VoicePage(c: AppContainer, nav: SettingsNav) {
    val s by c.settings.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val returns = rememberReturns()
    val mic = remember(returns) { SetupFacts.read(context, c).microphone }
    Page(SettingsPage.Voice.title, nav::back) {
        RowGroup(Modifier.padding(top = 8.dp)) {
            SettingRow(
                "Open apps by voice",
                subtitle = when {
                    !mic -> "Needs the microphone"
                    s.voiceTwist -> "Twist your wrist twice, or the side key"
                    else -> "Side key only"
                },
                icon = EnvIcons.Mic,
                onClick = { nav.open(SettingsPage.VoiceLaunch) },
            )
            GroupDivider()
            SettingRow(
                "Shake commands",
                subtitle = when {
                    !s.voiceShake -> "Off"
                    !mic -> "Needs the microphone"
                    else -> "Chop twice for to-dos, timers, calls and texts"
                },
                icon = EnvIcons.Bolt,
                onClick = { nav.open(SettingsPage.ShakeCommands) },
            )
        }
    }
}

@Composable
internal fun AccountsPage(c: AppContainer, nav: SettingsNav) {
    val s by c.settings.state.collectAsStateWithLifecycle()
    val gmail by c.gmail.state.collectAsStateWithLifecycle()
    val github by c.github.login.collectAsStateWithLifecycle()
    val model by c.modelStore.state.collectAsStateWithLifecycle()
    val private by c.apps.privateSpace.collectAsStateWithLifecycle()
    Page(SettingsPage.Accounts.title, nav::back) {
        RowGroup(Modifier.padding(top = 8.dp)) {
            SettingRow(
                "Gmail",
                subtitle = when {
                    gmail.on && gmail.needsReconnect -> "Needs reconnecting"
                    gmail.on -> gmail.email ?: "On"
                    else -> "Off. Unread mail can come into the Feed"
                },
                icon = EnvIcons.Inbox,
                onClick = { nav.open(SettingsPage.Gmail) },
            )
            GroupDivider()
            SettingRow(
                "GitHub",
                subtitle = github?.let { "Feedback goes straight in, as $it" } ?: "Off. Lets feedback notes take pictures along",
                icon = EnvIcons.Feedback,
                onClick = { nav.open(SettingsPage.GitHub) },
            )
            GroupDivider()
            SettingRow(
                "On-phone AI",
                subtitle = when (val m = model) {
                    is ModelStore.State.Ready -> if (s.modelOn) "On" else "Imported, turned off"
                    is ModelStore.State.Importing -> "Importing, ${m.copiedMb} MB so far"
                    is ModelStore.State.Problem -> "Needs attention"
                    ModelStore.State.None -> "Not imported. Everything works without it"
                },
                icon = EnvIcons.Bolt,
                onClick = { nav.open(SettingsPage.AiModel) },
            )
            GroupDivider()
            SettingRow(
                "Private Space",
                subtitle = when {
                    !private.exists -> "None on this phone"
                    !s.showPrivateSpace -> "Hidden from search"
                    private.locked -> "In search, locked"
                    else -> "In search, unlocked"
                },
                icon = Icons.Filled.Lock,
                onClick = { nav.open(SettingsPage.PrivateSpace) },
            )
        }
        PageText("Google Tasks is under Calendar and to-dos.")
    }
}

@Composable
internal fun AboutPage(c: AppContainer, nav: SettingsNav) {
    val context = LocalContext.current
    val update by c.updates.state.collectAsStateWithLifecycle()
    Page(SettingsPage.About.title, nav::back) {
        PageCard {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Phone Env ${BuildConfig.VERSION_NAME}", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                Small(if (BuildConfig.DEBUG) "dev build" else "stable build")
            }
            val ready = update as? UpdateState.Available
            Button(
                onClick = { if (ready != null) c.updates.install(ready.release) else c.updates.check() },
                modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
            ) { Text(if (ready != null) "Install update" else "Check for updates") }
            update.settingsText().takeIf { it.isNotEmpty() }?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
        }
        RowGroup(Modifier.padding(top = 12.dp)) {
            SettingRow("Back up and restore", subtitle = "Modes, to-dos, notes and what the Feed learned", icon = Icons.Filled.Refresh, onClick = { nav.open(SettingsPage.Backup) })
            GroupDivider()
            SettingRow("Send feedback", subtitle = "Or swipe left on Home", icon = EnvIcons.Feedback, onClick = { nav.room(MainActivity.SCREEN_FEEDBACK) })
            GroupDivider()
            SettingRow("Developer tools", subtitle = "Samples, problem log, tests", icon = Icons.Filled.Info, onClick = { nav.open(SettingsPage.Developer) })
            GroupDivider()
            SettingRow("Switch Home app", subtitle = "Go back to One UI Home", icon = Icons.Filled.Home, iconTint = MaterialTheme.colorScheme.error, onClick = {
                context.startSafely(SystemChecks.homeSettingsIntent(), Intent(Settings.ACTION_SETTINGS))
            })
        }
    }
}
