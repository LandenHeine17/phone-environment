package dev.landen.env.core.ui

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.landen.env.looks.LocalScreenPicture

/**
 * The app's look in one place: spacing, shapes and the few building blocks every screen uses
 * (panel with a top bar, cards, grouped settings rows, notices). Colors come from the theme, so
 * the current mode's accent flows through everything.
 */
object Dimens {
    val ScreenPad = 16.dp
    val CardRadius = 24.dp
    val RowRadius = 20.dp
    val Gap = 8.dp
    /** Comfortable thumb target. */
    val Touch = 48.dp
}

val CardShape = RoundedCornerShape(Dimens.CardRadius)
val RowShape = RoundedCornerShape(Dimens.RowRadius)

/**
 * True for screens drawn as rooms on the Home plane. The room's bubble already draws the glass and
 * the rim, so panels inside it draw no background of their own and drop the back arrow (Back and a
 * drag both float you home); sheets stay solid with their arrow.
 */
val LocalGlassRooms = androidx.compose.runtime.staticCompositionLocalOf { false }

/** A soft glow of the accent color at the top of a panel. */
@Composable
fun panelGlow(): Brush = Brush.verticalGradient(
    0f to MaterialTheme.colorScheme.primary.copy(alpha = 0.18f),
    0.32f to Color.Transparent,
)

/**
 * Full-screen page: back arrow + big title at the top, content in the middle and an optional
 * bar pinned to the bottom (where your thumb is). Handles the status bar, nav bar and keyboard.
 */
@Composable
fun EnvPanel(
    title: String,
    onBack: (() -> Unit)?,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    actions: @Composable RowScope.() -> Unit = {},
    bottomBar: (@Composable () -> Unit)? = null,
    titleStyle: TextStyle = MaterialTheme.typography.headlineSmall,
    content: @Composable ColumnScope.() -> Unit,
) {
    val glass = LocalGlassRooms.current
    // With a picture behind the screen, whoever put it there drew it already.
    val seeThrough = glass || LocalScreenPicture.current != null
    Box(
        modifier
            .fillMaxSize()
            .then(if (seeThrough) Modifier else Modifier.background(MaterialTheme.colorScheme.surface))
            .background(panelGlow()),
    ) {
        Column(Modifier.fillMaxSize().safeDrawingPadding()) {
            EnvTopBar(title, if (glass) null else onBack, subtitle, actions, titleStyle)
            Column(Modifier.weight(1f).fillMaxWidth(), content = content)
            bottomBar?.invoke()
        }
    }
}

@Composable
fun EnvTopBar(
    title: String,
    onBack: (() -> Unit)?,
    subtitle: String? = null,
    actions: @Composable RowScope.() -> Unit = {},
    titleStyle: TextStyle = MaterialTheme.typography.headlineSmall,
) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 64.dp).padding(start = 4.dp, end = 8.dp, top = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (onBack != null) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = MaterialTheme.colorScheme.onSurface)
            }
        } else {
            Spacer(Modifier.width(16.dp))
        }
        Column(Modifier.weight(1f).padding(start = 4.dp)) {
            Text(
                title,
                style = titleStyle,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (subtitle != null) {
                Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        actions()
    }
}

/** Over a picture, a card's color lets some of it through; over black it's solid. */
@Composable
fun Color.overPicture(): Color = if (LocalScreenPicture.current != null) copy(alpha = alpha * 0.72f) else this

/** A rounded card. Tappable and long-pressable when you pass the callbacks. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun EnvCard(
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    onLongClick: (() -> Unit)? = null,
    color: Color = MaterialTheme.colorScheme.surfaceContainerHigh.overPicture(),
    shape: Shape = CardShape,
    contentPadding: PaddingValues = PaddingValues(16.dp),
    content: @Composable ColumnScope.() -> Unit,
) {
    val click = if (onClick != null || onLongClick != null) {
        Modifier.combinedClickable(onClick = onClick ?: {}, onLongClick = onLongClick)
    } else Modifier
    Column(
        modifier.fillMaxWidth().clip(shape).background(color).then(click).padding(contentPadding),
        content = content,
    )
}

/** A see-through card for Home, so the wallpaper shows behind it. */
@Composable
fun GlassCard(
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    onLongClick: (() -> Unit)? = null,
    contentPadding: PaddingValues = PaddingValues(16.dp),
    content: @Composable ColumnScope.() -> Unit,
) {
    // No borders; depth and the glass do the work.
    EnvCard(
        modifier = modifier,
        onClick = onClick,
        onLongClick = onLongClick,
        color = Color.Black.copy(alpha = 0.34f),
        contentPadding = contentPadding,
        content = content,
    )
}

/** Small colored heading above a group ("Needed", "Suggested"). */
@Composable
fun SectionLabel(text: String, modifier: Modifier = Modifier, trailing: String? = null, trailingColor: Color? = null) {
    Row(
        modifier.fillMaxWidth().padding(start = 24.dp, end = 24.dp, top = 20.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(text, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.primary)
        if (trailing != null) {
            Spacer(Modifier.width(8.dp))
            Text(trailing, style = MaterialTheme.typography.labelLarge, color = trailingColor ?: MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** A rounded block that holds a few [SettingRow]s, with [GroupDivider]s between them. */
@Composable
fun RowGroup(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Column(
        modifier
            .padding(horizontal = Dimens.ScreenPad)
            .fillMaxWidth()
            .clip(CardShape)
            .background(MaterialTheme.colorScheme.surfaceContainerHigh.overPicture()),
        content = content,
    )
}

@Composable
fun GroupDivider() {
    HorizontalDivider(Modifier.padding(start = 72.dp), color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f))
}

/** Round tinted icon used at the start of rows. */
@Composable
fun IconBadge(icon: ImageVector, tint: Color = MaterialTheme.colorScheme.primary, size: Int = 40) {
    Box(
        Modifier.size(size.dp).clip(CircleShape).background(tint.copy(alpha = 0.16f)),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size((size * 0.55f).dp))
    }
}

/** One settings line: icon, title, a line of detail, and something on the right. */
@Composable
fun SettingRow(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    icon: ImageVector? = null,
    iconTint: Color = MaterialTheme.colorScheme.primary,
    enabled: Boolean = true,
    onClick: (() -> Unit)? = null,
    trailing: (@Composable () -> Unit)? = null,
) {
    val alpha = if (enabled) 1f else 0.45f
    Row(
        modifier
            .fillMaxWidth()
            .heightIn(min = 64.dp)
            .then(if (onClick != null && enabled) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) {
            IconBadge(icon, iconTint.copy(alpha = alpha))
            Spacer(Modifier.width(16.dp))
        }
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurface.copy(alpha = alpha))
            if (subtitle != null) {
                Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = alpha))
            }
        }
        if (trailing != null) {
            Spacer(Modifier.width(12.dp))
            trailing()
        }
    }
}

@Composable
fun SwitchRow(
    title: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    icon: ImageVector? = null,
    enabled: Boolean = true,
) {
    SettingRow(
        title = title,
        modifier = modifier,
        subtitle = subtitle,
        icon = icon,
        enabled = enabled,
        onClick = { onCheckedChange(!checked) },
        trailing = { Switch(checked = checked, onCheckedChange = onCheckedChange, enabled = enabled) },
    )
}

enum class Tone { Info, Warning, Error, Success }

/** A colored card with a message and an optional button. */
@Composable
fun Notice(
    text: String,
    modifier: Modifier = Modifier,
    tone: Tone = Tone.Info,
    title: String? = null,
    action: String? = null,
    onAction: () -> Unit = {},
    onDismiss: (() -> Unit)? = null,
) {
    val scheme = MaterialTheme.colorScheme
    val (bg, fg) = when (tone) {
        Tone.Info -> scheme.secondaryContainer to scheme.onSecondaryContainer
        Tone.Warning -> scheme.tertiaryContainer to scheme.onTertiaryContainer
        Tone.Error -> scheme.errorContainer to scheme.onErrorContainer
        Tone.Success -> scheme.primaryContainer to scheme.onPrimaryContainer
    }
    EnvCard(modifier = modifier.padding(horizontal = Dimens.ScreenPad, vertical = 6.dp), color = bg) {
        if (title != null) Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, color = fg)
        Text(text, style = MaterialTheme.typography.bodyMedium, color = fg)
        if (action != null) {
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilledTonalButton(onClick = onAction) { Text(action) }
                if (onDismiss != null) TextButton(onClick = onDismiss) { Text("Not now", color = fg) }
            }
        }
    }
}

/** Big friendly message when a list is empty. */
@Composable
fun EmptyState(icon: ImageVector, title: String, body: String, modifier: Modifier = Modifier) {
    Column(
        modifier.fillMaxWidth().padding(horizontal = 32.dp, vertical = 40.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        IconBadge(icon, size = 64)
        Text(title, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface)
        Text(body, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
    }
}

/** Small rounded number, for unread counts. */
@Composable
fun CountBadge(count: Int, modifier: Modifier = Modifier) {
    Box(
        modifier
            .heightIn(min = 22.dp)
            .clip(CircleShape)
            .background(MaterialTheme.colorScheme.primary)
            .padding(horizontal = 8.dp, vertical = 2.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(if (count > 99) "99+" else "$count", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onPrimary)
    }
}

/** Little rounded label ("Private", "Picked"). */
@Composable
fun Pill(text: String, modifier: Modifier = Modifier, color: Color = MaterialTheme.colorScheme.secondaryContainer, contentColor: Color = MaterialTheme.colorScheme.onSecondaryContainer) {
    Text(
        text,
        style = MaterialTheme.typography.labelMedium,
        color = contentColor,
        modifier = modifier.clip(CircleShape).background(color).padding(horizontal = 10.dp, vertical = 3.dp),
    )
}
