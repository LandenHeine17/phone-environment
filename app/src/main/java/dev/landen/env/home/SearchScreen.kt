package dev.landen.env.home

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * Search: every app, filtered as you type. Enter opens the top result.
 * Long-press any app to pin or unpin it.
 */
@Composable
fun SearchScreen(
    state: HomeUiState,
    onQueryChange: (String) -> Unit,
    onLaunch: (String) -> Unit,
    onTogglePin: (String) -> Unit,
    onAppInfo: (String) -> Unit,
    onShortcut: (SearchShortcut) -> Unit = {},
    privateLocked: Boolean = false,
    /** On the plane, Search is built while you drag toward it; the keyboard only opens once you've arrived. */
    active: Boolean = true,
) {
    val focus = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    val listState = rememberLazyListState()

    LaunchedEffect(active) {
        if (active) {
            runCatching { focus.requestFocus() }
        } else {
            keyboard?.hide()
            onQueryChange("")
        }
    }
    DisposableEffect(Unit) {
        onDispose {
            keyboard?.hide()
            onQueryChange("")
        }
    }
    LaunchedEffect(state.query) { listState.scrollToItem(0) }

    Column(
        Modifier
            .fillMaxSize()
            .then(if (dev.landen.env.core.ui.LocalGlassRooms.current) Modifier else Modifier.background(Color.Black.copy(alpha = 0.72f)))
            .safeDrawingPadding()
            .imePadding()
            .padding(horizontal = 16.dp),
    ) {
        Spacer(Modifier.height(12.dp))
        OutlinedTextField(
            value = state.query,
            onValueChange = onQueryChange,
            singleLine = true,
            placeholder = { Text("Search apps") },
            keyboardOptions = KeyboardOptions(
                capitalization = KeyboardCapitalization.None,
                autoCorrectEnabled = false,
                imeAction = ImeAction.Go,
            ),
            keyboardActions = KeyboardActions(onGo = {
                val top = state.results.firstOrNull()
                val shortcut = SearchShortcut.forQuery(state.query, privateLocked).firstOrNull()
                when {
                    shortcut is SearchShortcut.AddTodo || shortcut is SearchShortcut.AddNote -> onShortcut(shortcut)
                    top != null -> onLaunch(top.key)
                    shortcut != null -> onShortcut(shortcut)
                }
            }),
            shape = RoundedCornerShape(28.dp),
            textStyle = androidx.compose.ui.text.TextStyle(fontSize = 18.sp),
            colors = OutlinedTextFieldDefaults.colors(
                focusedTextColor = Color.White,
                unfocusedTextColor = Color.White,
                focusedBorderColor = Color.White.copy(alpha = 0.6f),
                unfocusedBorderColor = Color.White.copy(alpha = 0.3f),
                cursorColor = Color.White,
                focusedPlaceholderColor = Color.White.copy(alpha = 0.5f),
                unfocusedPlaceholderColor = Color.White.copy(alpha = 0.5f),
            ),
            modifier = Modifier
                .fillMaxWidth()
                .focusRequester(focus),
        )
        Spacer(Modifier.height(8.dp))

        val shortcuts = remember(state.query, privateLocked) { SearchShortcut.forQuery(state.query, privateLocked) }
        shortcuts.forEach { sc ->
            Text(
                sc.label,
                color = Color.White,
                fontSize = 16.sp,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 3.dp)
                    .clip(RoundedCornerShape(20.dp))
                    .background(Color.White.copy(alpha = 0.12f))
                    .clickable { onShortcut(sc) }
                    .padding(horizontal = 18.dp, vertical = 15.dp),
            )
        }

        if (state.query.isNotEmpty() && state.results.isEmpty() && shortcuts.isEmpty()) {
            Text("No apps match \"${state.query}\"", color = Color.White.copy(alpha = 0.7f), fontSize = 15.sp, modifier = Modifier.padding(8.dp))
        }

        LazyColumn(state = listState, modifier = Modifier.fillMaxSize()) {
            items(state.results, key = { it.key }) { app ->
                AppRow(
                    app = app,
                    isPinned = app.key in state.pinnedKeys,
                    onOpen = { onLaunch(app.key) },
                    onTogglePin = { onTogglePin(app.key) },
                    onAppInfo = { onAppInfo(app.key) },
                )
            }
        }
    }
}

/** Extra rows above the apps: open settings, or add a to-do or a note straight from search. */
sealed class SearchShortcut(val label: String) {
    data object OpenSettings : SearchShortcut("Phone Env settings")
    data object OpenModes : SearchShortcut("Phone Env modes")
    data class AddTodo(val text: String) : SearchShortcut("Add to-do: $text")
    data class AddNote(val text: String) : SearchShortcut("Add a note: $text")
    data object OpenFeedback : SearchShortcut("Send feedback about Phone Env")
    data object OpenAlarms : SearchShortcut("Alarms")
    data object UnlockPrivateSpace : SearchShortcut("Private space is locked · tap to unlock")

    companion object {
        private val SETTINGS_WORDS = listOf("settings", "phone env", "phoneenv", "developer", "setup")
        private val MODE_WORDS = listOf("modes", "mode")
        private val FEEDBACK_WORDS = listOf("feedback", "bug", "idea")
        private val ALARM_WORDS = listOf("alarm", "alarms", "wake up")
        private val PRIVATE_WORDS = listOf("private", "private space")
        private val TODO_PREFIX = Regex("^(todo|to-do|add|remind me to)[:\\s]+(.+)$", RegexOption.IGNORE_CASE)

        private val NOTE_PREFIX = Regex("^note[:\\s]+(.+)$", RegexOption.IGNORE_CASE)

        fun forQuery(raw: String, privateLocked: Boolean = false): List<SearchShortcut> {
            val q = raw.trim()
            if (q.length < 2) return emptyList()
            TODO_PREFIX.find(q)?.let { m ->
                val text = m.groupValues[2].trim()
                if (text.isNotEmpty()) return listOf(AddTodo(text))
            }
            NOTE_PREFIX.find(q)?.let { m ->
                val text = m.groupValues[1].trim()
                if (text.isNotEmpty()) return listOf(AddNote(text))
            }
            val lower = q.lowercase()
            return buildList {
                if (SETTINGS_WORDS.any { it.startsWith(lower) || lower.startsWith(it) }) add(OpenSettings)
                if (MODE_WORDS.any { it.startsWith(lower) && lower.length >= 3 || lower == it }) add(OpenModes)
                if (FEEDBACK_WORDS.any { it.startsWith(lower) && lower.length >= 3 || lower == it }) add(OpenFeedback)
                if (ALARM_WORDS.any { it.startsWith(lower) && lower.length >= 3 || lower == it }) add(OpenAlarms)
                if (privateLocked && PRIVATE_WORDS.any { it.startsWith(lower) && lower.length >= 3 }) add(UnlockPrivateSpace)
            }
        }
    }
}
