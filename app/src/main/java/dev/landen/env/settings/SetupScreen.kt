package dev.landen.env.settings

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.landen.env.core.AppContainer
import dev.landen.env.core.SubScreen
import dev.landen.env.core.ui.Dimens
import dev.landen.env.core.ui.EnvCard
import dev.landen.env.core.ui.EnvIcons
import dev.landen.env.core.ui.IconBadge
import dev.landen.env.core.ui.SectionLabel
import dev.landen.env.extras.ExtrasStatus
import dev.landen.env.extras.ShizukuExtras.Companion.SHIZUKU_PACKAGE
import dev.landen.env.gmail.GmailAuth
import kotlinx.coroutines.launch

/**
 * What the phone needs to allow (top), then the optional extras, each off until you turn it on
 * and each with its own steps. Re-checks everything when you come back from Android settings.
 */
@Composable
fun SetupScreen(container: AppContainer, onBack: () -> Unit, onOpenCardSettings: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var tick by remember { mutableIntStateOf(0) }
    LifecycleResumeEffect(Unit) {
        tick++
        container.extras.refresh()
        container.apps.refresh()
        onPauseOrDispose { }
    }
    val homeLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { tick++ }
    val permLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { tick++ }

    val settings by container.settings.state.collectAsStateWithLifecycle()
    val extras by container.extras.status.collectAsStateWithLifecycle()
    val extrasMessage by container.extras.message.collectAsStateWithLifecycle()
    val fastAnimations by container.extras.fastAnimations.collectAsStateWithLifecycle()
    val gmail by container.gmail.state.collectAsStateWithLifecycle()
    val privateSpace by container.apps.privateSpace.collectAsStateWithLifecycle()
    var gmailMessage by remember { mutableStateOf<String?>(null) }

    @Suppress("UNUSED_EXPRESSION") tick // re-read everything below on each tick
    val isHome = SystemChecks.isDefaultHome(context)
    val access = SystemChecks.hasNotificationAccess(context)
    val battery = SystemChecks.isIgnoringBatteryOptimizations(context)
    val calendar = container.calendar.hasPermission()
    val weather = container.weather.isConfigured()
    val overlay = container.edgeHandle.canDraw()
    val snoozed = container.edgeHandle.snoozedUntil > System.currentTimeMillis()

    val gmailLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { result ->
        when (val auth = container.gmail.finish(context, result.data)) {
            is GmailAuth.Token -> { gmailMessage = null; container.gmail.connected(auth.token) }
            is GmailAuth.Failed -> gmailMessage = auth.why
            is GmailAuth.NeedsYou -> gmailMessage = "Google didn't finish signing in. Try again."
        }
    }
    fun connectGmail() {
        gmailMessage = null
        scope.launch {
            when (val auth = container.gmail.authorize(context)) {
                is GmailAuth.Token -> container.gmail.connected(auth.token)
                is GmailAuth.NeedsYou -> runCatching {
                    gmailLauncher.launch(IntentSenderRequest.Builder(auth.intent.intentSender).build())
                }.onFailure { gmailMessage = "Couldn't open Google's sign-in." }
                is GmailAuth.Failed -> gmailMessage = auth.why
            }
        }
    }
    fun copy(label: String, text: String) {
        context.getSystemService(ClipboardManager::class.java)?.setPrimaryClip(ClipData.newPlainText(label, text))
        Toast.makeText(context, "Copied", Toast.LENGTH_SHORT).show()
    }

    val needed = listOf(isHome, access, battery, calendar, weather)
    SubScreen("Setup", onBack) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom = 32.dp)) {
            SectionLabel("The basics", trailing = "${needed.count { it }} of ${needed.size} done")
            Item(
                done = isHome,
                title = "Default Home app",
                body = "So the Home button and swipe-up-to-go-home land here instead of One UI Home.",
                button = "Set as default",
            ) {
                val req = SystemChecks.requestDefaultHomeIntent(context)
                if (req != null) runCatching { homeLauncher.launch(req) }.onFailure { context.startSafely(SystemChecks.homeSettingsIntent()) }
                else context.startSafely(SystemChecks.homeSettingsIntent())
            }
            Item(
                done = access,
                title = "Notification access",
                body = "Lets the Feed read notifications. Nothing leaves the phone. If the switch is greyed out " +
                    "(\"Restricted setting\"), tap App info, then ⋮ (top right) → Allow restricted settings, then try again.",
                button = "Open notification access",
                secondButton = "App info",
                onSecond = { context.startSafely(SystemChecks.appInfoIntent(context)) },
            ) { context.startSafely(SystemChecks.notificationAccessIntent(context), SystemChecks.notificationAccessListIntent()) }
            Item(
                done = battery,
                title = "Battery: don't put this app to sleep",
                body = "Samsung kills background apps. Allow this, then also: Settings → Battery → Background usage limits → " +
                    "Never sleeping apps → add this app, and turn off \"Put unused apps to sleep\".",
                button = "Allow",
            ) { context.startSafely(SystemChecks.batteryExemptionIntent(context), SystemChecks.appInfoIntent(context)) }
            Item(
                done = calendar,
                title = "Calendar",
                body = "Shows what's next on Home and powers calendar keywords in modes. Pick which calendars in Home cards settings.",
                button = "Allow calendar",
            ) { permLauncher.launch(Manifest.permission.READ_CALENDAR) }
            Item(
                done = weather,
                title = "Weather location",
                body = "Use your rough location, or type a city instead in Home cards settings.",
                button = "Allow rough location",
                secondButton = "Type a city",
                onSecond = onOpenCardSettings,
            ) { permLauncher.launch(Manifest.permission.ACCESS_COARSE_LOCATION) }

            SectionLabel("Optional extras")
            Text(
                "All off until you turn them on. If one stops working, Home keeps working without it.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 24.dp, vertical = 4.dp),
            )

            // --- Feed handle ---
            Extra(
                icon = EnvIcons.Swipe,
                title = "Feed handle over any app",
                status = when {
                    !settings.feedHandle -> "Off"
                    !overlay -> "Needs a permission"
                    snoozed -> "Snoozed"
                    else -> "On"
                },
                on = settings.feedHandle && overlay,
            ) {
                Text(
                    "A thin handle on the edge of the screen. Pull it down from inside any app to see your Feed, then tap outside to go back. " +
                        "Long-press it to hide it for an hour. It hides on the lock screen and inside Phone Env.",
                    style = MaterialTheme.typography.bodyMedium,
                )
                Step(1, "Allow \"Display over other apps\" for Phone Env.", done = overlay) {
                    context.startSafely(
                        Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${context.packageName}")),
                        SystemChecks.appInfoIntent(context),
                    )
                }
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                    Text("2. Turn the handle on", style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
                    Switch(
                        checked = settings.feedHandle,
                        onCheckedChange = { on -> container.settings.update { it.copy(feedHandle = on) }; container.edgeHandle.sync() },
                        enabled = overlay || settings.feedHandle,
                    )
                }
                if (settings.feedHandle) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text("Side", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.width(64.dp))
                        FilterChip(selected = !settings.feedHandleRight, onClick = { container.settings.update { it.copy(feedHandleRight = false) } }, label = { Text("Left") })
                        FilterChip(selected = settings.feedHandleRight, onClick = { container.settings.update { it.copy(feedHandleRight = true) } }, label = { Text("Right") })
                    }
                    Text("Height on the screen", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 4.dp))
                    var y by remember(settings.feedHandleY) { mutableStateOf(settings.feedHandleY) }
                    Slider(
                        value = y,
                        onValueChange = { y = it },
                        onValueChangeFinished = { container.settings.update { s -> s.copy(feedHandleY = y) } },
                        valueRange = 0.05f..0.7f,
                    )
                    if (snoozed) TextButton(onClick = { container.edgeHandle.unsnooze(); tick++ }) { Text("Show it again now") }
                }
            }

            // --- Gmail ---
            val sha1 = remember { container.gmail.signingSha1() }
            Extra(
                icon = EnvIcons.Inbox,
                title = "Personal Gmail in the Feed",
                status = when {
                    gmail.on && gmail.needsReconnect -> "Needs reconnecting"
                    gmail.on -> gmail.email ?: "On"
                    else -> "Off"
                },
                on = gmail.on && !gmail.needsReconnect,
            ) {
                Text(
                    "Shows unread mail from your personal Gmail inbox at the top of the Feed (read-only; Phone Env can't send or delete). " +
                        "Your school Outlook stays as plain notifications. Google needs a free one-time setup first, about 10 minutes on a computer:",
                    style = MaterialTheme.typography.bodyMedium,
                )
                NumberedText(1, "Go to console.cloud.google.com and create a project (any name, like Phone Env).")
                NumberedText(2, "APIs & Services → Library → search \"Gmail API\" → Enable.")
                NumberedText(3, "OAuth consent screen: External, app name Phone Env, your email. Leave it in Testing and add your Gmail under Test users.")
                NumberedText(4, "Credentials → Create credentials → OAuth client ID → Android. Paste the package name and SHA-1 below.")
                CopyLine("Package name", container.gmail.packageName) { copy("Package name", container.gmail.packageName) }
                if (sha1 != null) CopyLine("SHA-1", sha1) { copy("SHA-1", sha1) }
                Text(
                    "The dev build has a different package name and SHA-1, so it needs its own Android client if you use it.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                NumberedText(5, "Back here, tap Connect and pick your Gmail. Google warns the app isn't verified: that's your own project, so tap Continue.")
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (!gmail.on || gmail.needsReconnect) {
                        Button(onClick = { connectGmail() }) { Text(if (gmail.needsReconnect) "Reconnect" else "Connect Gmail") }
                    } else {
                        OutlinedButton(onClick = { container.gmail.refresh(0) }) { Text("Refresh now") }
                    }
                    if (gmail.on) OutlinedButton(onClick = { container.gmail.disconnect() }) { Text("Disconnect") }
                }
                (gmailMessage ?: gmail.error)?.let {
                    Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(top = 6.dp))
                }
            }

            // --- Shizuku ---
            Extra(
                icon = EnvIcons.Bolt,
                title = "Shizuku extras",
                status = when (extras) {
                    ExtrasStatus.On -> "On"
                    ExtrasStatus.NoShizuku -> "Off"
                    else -> "Setting up"
                },
                on = extras == ExtrasStatus.On,
            ) {
                Text(
                    "Unlocks a gray screen and a quieter status bar per mode (in each mode's Look settings), and faster animations. " +
                        "Shizuku is only needed once: it gives Phone Env one permission, and after that it works even after a reboot.",
                    style = MaterialTheme.typography.bodyMedium,
                )
                val order = ExtrasStatus.entries
                fun past(s: ExtrasStatus) = order.indexOf(extras) > order.indexOf(s)
                Step(1, "Install Shizuku from the Play Store.", done = past(ExtrasStatus.NoShizuku), button = "Open Play Store") {
                    context.startSafely(
                        Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=$SHIZUKU_PACKAGE")),
                        Intent(Intent.ACTION_VIEW, Uri.parse("https://play.google.com/store/apps/details?id=$SHIZUKU_PACKAGE")),
                    )
                }
                Step(
                    2,
                    "Start Shizuku: open it, tap \"Start\" under Wireless debugging and follow its pairing steps.",
                    done = past(ExtrasStatus.ShizukuStopped),
                    button = "Open Shizuku",
                    enabled = extras != ExtrasStatus.NoShizuku,
                ) {
                    context.packageManager.getLaunchIntentForPackage(SHIZUKU_PACKAGE)?.let { context.startSafely(it) }
                }
                Step(3, "Let Phone Env use Shizuku.", done = past(ExtrasStatus.NeedsShizukuOk), button = "Allow", enabled = extras == ExtrasStatus.NeedsShizukuOk) {
                    container.extras.requestShizukuOk()
                }
                Step(4, "Give Phone Env the settings permission.", done = extras == ExtrasStatus.On, button = "Grant", enabled = extras == ExtrasStatus.ReadyToGrant) {
                    container.extras.grant()
                }
                extrasMessage?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error) }
                if (extras == ExtrasStatus.On) {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                        Column(Modifier.weight(1f)) {
                            Text("Faster animations", style = MaterialTheme.typography.bodyLarge)
                            Text("Opening and closing apps feels snappier everywhere.", style = MaterialTheme.typography.bodySmall)
                        }
                        Switch(checked = fastAnimations, onCheckedChange = { container.extras.setFastAnimations(it) })
                    }
                    TextButton(onClick = { container.extras.undoAll() }) { Text("Put every setting back the way it was") }
                }
            }

            // --- Private Space ---
            Extra(
                icon = Icons.Filled.Lock,
                title = "Private Space apps",
                status = when {
                    !privateSpace.exists -> "No Private Space"
                    !settings.showPrivateSpace -> "Hidden"
                    privateSpace.locked -> "Locked"
                    else -> "Unlocked"
                },
                on = privateSpace.exists && settings.showPrivateSpace,
            ) {
                Text(
                    "Apps in your Samsung Private Space can show up in search here, marked Private. They still need your lock to open. " +
                        "Lock Party rules work the same on them.",
                    style = MaterialTheme.typography.bodyMedium,
                )
                if (!privateSpace.exists) {
                    Text(
                        "No Private Space found. You can make one in Android Settings → Security and privacy → Private Space.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 6.dp),
                    )
                } else {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                        Text("Show Private Space apps in search", style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
                        Switch(checked = settings.showPrivateSpace, onCheckedChange = { on -> container.settings.update { it.copy(showPrivateSpace = on) } })
                    }
                    if (settings.showPrivateSpace) {
                        if (privateSpace.locked) {
                            OutlinedButton(onClick = { container.apps.unlockPrivateSpace() }) { Text("Unlock Private Space") }
                        } else {
                            OutlinedButton(onClick = { container.apps.lockPrivateSpace() }) { Text("Lock it again") }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun Item(
    done: Boolean,
    title: String,
    body: String,
    button: String,
    secondButton: String? = null,
    onSecond: () -> Unit = {},
    onClick: () -> Unit,
) {
    EnvCard(modifier = Modifier.padding(horizontal = Dimens.ScreenPad, vertical = 4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            DoneDot(done)
            Spacer(Modifier.width(12.dp))
            Text(title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
        }
        if (!done) {
            Text(body, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 6.dp))
            Row(Modifier.padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = onClick) { Text(button) }
                if (secondButton != null) OutlinedButton(onClick = onSecond) { Text(secondButton) }
            }
        }
    }
}

@Composable
private fun DoneDot(done: Boolean) {
    Box(
        Modifier
            .size(28.dp)
            .clip(CircleShape)
            .background(if (done) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainerHighest),
        contentAlignment = Alignment.Center,
    ) {
        if (done) Icon(Icons.Filled.Check, contentDescription = "Done", tint = MaterialTheme.colorScheme.onPrimary, modifier = Modifier.size(18.dp))
    }
}

/** A folding card for one optional extra. Starts open only when it's half set up. */
@Composable
private fun Extra(icon: ImageVector, title: String, status: String, on: Boolean, content: @Composable ColumnScope.() -> Unit) {
    var open by remember { mutableStateOf(false) }
    EnvCard(modifier = Modifier.padding(horizontal = Dimens.ScreenPad, vertical = 4.dp), contentPadding = androidx.compose.foundation.layout.PaddingValues(0.dp)) {
        Row(
            Modifier.fillMaxWidth().clickable { open = !open }.heightIn(min = 64.dp).padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconBadge(icon, if (on) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleMedium)
                Text(status, style = MaterialTheme.typography.bodyMedium, color = if (on) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Icon(if (open) Icons.Filled.KeyboardArrowUp else Icons.Filled.KeyboardArrowDown, contentDescription = if (open) "Close" else "Open")
        }
        AnimatedVisibility(visible = open) {
            Column(Modifier.padding(start = 16.dp, end = 16.dp, bottom = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp), content = content)
        }
    }
}

@Composable
private fun Step(n: Int, text: String, done: Boolean, button: String = "Open", enabled: Boolean = true, onClick: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
        DoneDot(done)
        Spacer(Modifier.width(12.dp))
        Text("$n. $text", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
        if (!done) {
            Spacer(Modifier.width(8.dp))
            OutlinedButton(onClick = onClick, enabled = enabled) { Text(button) }
        }
    }
}

@Composable
private fun NumberedText(n: Int, text: String) {
    Row {
        Text("$n.", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold, modifier = Modifier.width(24.dp))
        Text(text, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
    }
}

@Composable
private fun CopyLine(label: String, value: String, onCopy: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerHighest)
            .clickable(onClick = onCopy)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(value, style = MaterialTheme.typography.bodyMedium, fontFamily = FontFamily.Monospace)
        }
        Icon(EnvIcons.Copy, contentDescription = "Copy $label")
    }
}
