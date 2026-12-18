package dev.landen.env.core

import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.imePadding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import dev.landen.env.core.ui.EnvPanel

/** Full-screen page with a back arrow and a title. Used by settings and debug screens. */
@Composable
fun SubScreen(title: String, onBack: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    EnvPanel(title = title, onBack = onBack, modifier = Modifier.imePadding(), content = content)
}
