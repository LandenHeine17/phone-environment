package dev.landen.env.review

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import dev.landen.env.core.ui.EnvPanel

/**
 * The Review room, above To-do. M10 puts it on the map; the calendar pipeline (M12) fills it with
 * questions like "Are you going to Lunabotics – Workday, Sat at 10 AM?".
 */
@Composable
fun ReviewScreen(onBack: () -> Unit) {
    EnvPanel(title = "Review", subtitle = "Calendar and task questions", onBack = onBack) {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp)) {
            Text("Nothing to review yet.", style = MaterialTheme.typography.titleMedium)
            Text(
                "When a message mentions a plan, the question about it shows up here instead of as a notification.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 8.dp),
            )
        }
    }
}
