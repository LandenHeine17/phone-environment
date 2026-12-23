package dev.landen.env.rooms

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import dev.landen.env.core.AppContainer
import dev.landen.env.core.ui.Dimens
import dev.landen.env.core.ui.overPicture
import dev.landen.env.core.ui.rememberHaptics

/** The two halves of Plans. */
enum class PlansSide(val title: String) { Todo("To-do"), Calendar("Calendar") }

/**
 * Plans: what you have to do and what's on your calendar, one room with a switch at the top.
 * [todo] is the To-do screen; it's handed the switch to put under its title.
 */
@Composable
fun PlansRoom(
    container: AppContainer,
    side: PlansSide,
    onSide: (PlansSide) -> Unit,
    onOpenSettings: () -> Unit,
    todo: @Composable (header: @Composable () -> Unit) -> Unit,
) {
    // Half a to-do you've typed is still there after a look at the calendar.
    val kept = rememberSaveableStateHolder()
    AnimatedContent(
        targetState = side,
        transitionSpec = { fadeIn(tween(160)) togetherWith fadeOut(tween(120)) },
        label = "plans",
    ) { shown ->
        val header = @Composable { SideSwitch(side, onSide) }
        kept.SaveableStateProvider(shown) {
            when (shown) {
                PlansSide.Todo -> todo(header)
                PlansSide.Calendar -> CalendarSide(container, onOpenSettings, header)
            }
        }
    }
}

@Composable
internal fun SideSwitch(side: PlansSide, onSide: (PlansSide) -> Unit) = SwitchBar(PlansSide.entries, side, { it.title }, onSide)

/** A row of choices, one of them on. */
@Composable
internal fun <T> SwitchBar(options: List<T>, on: T, title: (T) -> String, onPick: (T) -> Unit) {
    val haptics = rememberHaptics()
    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().padding(horizontal = Dimens.ScreenPad, vertical = 4.dp)) {
        options.forEachIndexed { i, o ->
            SegmentedButton(
                selected = o == on,
                onClick = { if (o != on) { haptics.tick(); onPick(o) } },
                shape = SegmentedButtonDefaults.itemShape(i, options.size),
                colors = SegmentedButtonDefaults.colors(inactiveContainerColor = MaterialTheme.colorScheme.surface.overPicture()),
                // With more than two, the check mark would push the words out.
                icon = { if (options.size <= 2) SegmentedButtonDefaults.Icon(o == on) },
            ) { Text(title(o), maxLines = 1, softWrap = false) }
        }
    }
}
