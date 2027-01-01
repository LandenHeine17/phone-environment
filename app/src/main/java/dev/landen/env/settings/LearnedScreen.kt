package dev.landen.env.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.landen.env.core.AppContainer
import dev.landen.env.core.SubScreen
import dev.landen.env.core.ui.EmptyState
import dev.landen.env.core.ui.EnvCard
import dev.landen.env.core.ui.EnvIcons
import dev.landen.env.core.ui.IconBadge
import dev.landen.env.core.ui.SectionLabel
import dev.landen.env.feed.MessageBar
import dev.landen.env.ideas.Tastes
import dev.landen.env.feed.UndoBar
import dev.landen.env.feed.LearnUndo
import dev.landen.env.feed.detail
import dev.landen.env.feed.icon
import dev.landen.env.feed.label
import dev.landen.env.feed.shortTime
import dev.landen.env.feed.tint
import dev.landen.env.feed.title
import dev.landen.env.notifications.LearnedStats
import dev.landen.env.notifications.model.LearnAction
import dev.landen.env.notifications.model.LearnScope
import dev.landen.env.notifications.model.LearnedRule
import dev.landen.env.notifications.model.LearnedRules
import kotlinx.coroutines.delay

/**
 * Settings → What I've learned: what you explained in Review, what your Noes quieted there, and every
 * rule you taught by long-pressing a Feed card. Forget any of it, with Undo.
 */
@Composable
fun LearnedScreen(container: AppContainer, onBack: () -> Unit) {
    val s by container.settings.state.collectAsStateWithLifecycle()
    val hits by container.learnedStats.hits.collectAsStateWithLifecycle()
    var editing by remember { mutableStateOf<LearnedRule?>(null) }
    var forgotten by remember { mutableStateOf<Pair<LearnedRule, Int>?>(null) }
    val tastes by container.tastes.all.collectAsStateWithLifecycle()
    val counts by container.tastes.counts.collectAsStateWithLifecycle()
    val quieted = remember(counts) { Tastes.quieted(counts) }
    /** Something from Review was forgotten: what to say, and how to put it back. */
    var dropped by remember { mutableStateOf<Pair<String, () -> Unit>?>(null) }
    LaunchedEffect(dropped) { if (dropped != null) { delay(7_000); dropped = null } }

    LaunchedEffect(forgotten) {
        if (forgotten != null) {
            delay(7_000)
            forgotten = null
        }
    }

    Box(Modifier.fillMaxSize()) {
        SubScreen("What I've learned", onBack) {
            LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 96.dp)) {
                item("intro") {
                    Text(
                        "Hold anything in the Feed or Review to teach it, and it shows up here. Calls, alarms, sign-in codes and Lock Party are never affected.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(start = 4.dp, end = 4.dp, bottom = 12.dp),
                    )
                }
                if (s.learnedRules.isEmpty() && tastes.isEmpty() && quieted.isEmpty()) {
                    item("empty") {
                        EmptyState(
                            icon = EnvIcons.Inbox,
                            title = "Nothing learned yet",
                            body = "Hold a notification in the Feed, or a card in Review and say what you want less of.",
                        )
                    }
                }
                if (tastes.isNotEmpty() || quieted.isNotEmpty()) item("review-label") { SectionLabel("Review") }
                items(tastes, key = { "t-${it.id}" }) { t ->
                    TaughtCard(Tastes.describe(t), "You said “${t.said}”") { container.tastes.forget(t.id); forgotten = null; dropped = "Forgot that." to { container.tastes.restore(listOf(t)) } }
                }
                items(quieted, key = { "q-${it.key}" }) { q ->
                    val who = container.tastes.placeName(q.key)
                    TaughtCard("No ${q.kind} from $who.", if (q.no == 1) "You said no once" else if (q.no == 2) "You said no twice" else "You said no ${q.no} times") {
                        val was = container.tastes.forgetCount(q.key)
                        forgotten = null
                        dropped = "Forgot that." to { was?.let { container.tastes.putBack(q.key, it) } }
                    }
                }
                if (s.learnedRules.isNotEmpty() && (tastes.isNotEmpty() || quieted.isNotEmpty())) item("feed-label") { SectionLabel("Feed") }
                items(s.learnedRules, key = { it.id }) { r ->
                    RuleCard(
                        r,
                        hits[r.id],
                        onChange = { editing = r },
                        onForget = {
                            val index = container.settings.current.learnedRules.indexOfFirst { it.id == r.id }
                            container.settings.update { st -> st.copy(learnedRules = st.learnedRules.filterNot { it.id == r.id }) }
                            dropped = null
                            forgotten = r to index.coerceAtLeast(0)
                        },
                    )
                    Spacer(Modifier.height(10.dp))
                }
            }
        }
        val f = forgotten
        UndoBar(
            undo = f?.let { LearnUndo(it.first, null, "Forgot: ${LearnedRules.describeTarget(it.first)}.", emptyList()) },
            onUndo = {
                val (rule, index) = f ?: return@UndoBar
                container.settings.update { st ->
                    val list = st.learnedRules.filterNot { it.id == rule.id }.toMutableList()
                    list.add(index.coerceIn(0, list.size), rule)
                    st.copy(learnedRules = list)
                }
                forgotten = null
            },
            onClose = {
                f?.let { container.learnedStats.forget(it.first.id) }
                forgotten = null
            },
            modifier = Modifier.align(Alignment.BottomCenter),
        )
        MessageBar(dropped?.first, onUndo = { dropped?.second?.invoke(); dropped = null }, onClose = { dropped = null }, modifier = Modifier.align(Alignment.BottomCenter))
    }

    editing?.let { r ->
        EditRuleSheet(
            rule = r,
            onClose = { editing = null },
            onSave = { updated ->
                container.settings.update { st -> st.copy(learnedRules = st.learnedRules.map { if (it.id == r.id) updated else it }) }
                editing = null
            },
        )
    }
}

/** One thing Review learned. */
@Composable
private fun TaughtCard(what: String, why: String, onForget: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    EnvCard(Modifier.padding(bottom = 10.dp)) {
        Text(what, style = MaterialTheme.typography.bodyLarge, color = scheme.onSurface)
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(why, style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant, modifier = Modifier.weight(1f))
            TextButton(onClick = onForget) { Text("Forget", color = scheme.error) }
        }
    }
}

@Composable
private fun RuleCard(r: LearnedRule, hit: LearnedStats.Hit?, onChange: () -> Unit, onForget: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    EnvCard(onClick = onChange) {
        Row(verticalAlignment = Alignment.Top) {
            IconBadge(r.action.icon(), tint = r.action.tint())
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(r.action.title(), style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold, color = r.action.tint())
                Text(LearnedRules.describeTarget(r), style = MaterialTheme.typography.bodyLarge, color = scheme.onSurface)
                val caught = when {
                    // Things that are still running post all the time, so a count would say nothing.
                    r.action == LearnAction.Persistent || r.scope == LearnScope.Ongoing -> "On whenever it's running"
                    r.catchesMessages -> "Every message has these words, so this hides real messages too. Forget it if you miss some."
                    hit == null || hit.count == 0 -> "Hasn't caught anything new yet"
                    hit.count == 1 -> "Caught 1 · ${shortTime(hit.lastAt)}"
                    else -> "Caught ${hit.count} · last ${shortTime(hit.lastAt)}"
                }
                Text(caught, style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant, modifier = Modifier.padding(top = 2.dp))
            }
        }
        Row(Modifier.fillMaxWidth().padding(top = 6.dp), horizontalArrangement = Arrangement.End) {
            TextButton(onClick = onChange) { Text("Change") }
            TextButton(onClick = onForget) { Text("Forget", color = scheme.error) }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun EditRuleSheet(rule: LearnedRule, onClose: () -> Unit, onSave: (LearnedRule) -> Unit) {
    var action by remember(rule.id) { mutableStateOf(rule.action) }
    var scope by remember(rule.id) { mutableStateOf(rule.scope) }
    var words by remember(rule.id) { mutableStateOf(rule.keywords.toSet()) }
    val kept = rule.keywords.filter { it in words }
    val ok = scope != LearnScope.Kind || kept.isNotEmpty()

    ModalBottomSheet(onDismissRequest = onClose, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).padding(bottom = 24.dp)) {
            Text("Change what it learned", style = MaterialTheme.typography.headlineSmall)
            Spacer(Modifier.height(16.dp))
            Text("What to do", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.primary)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                val fits = if (rule.notMessages || rule.scope == LearnScope.Status || rule.scope == LearnScope.Ongoing) listOf(LearnAction.Hide, LearnAction.Persistent) else LearnAction.entries
                fits.forEach { a -> FilterChip(selected = action == a, onClick = { action = a }, label = { Text(a.title()) }) }
            }
            Text(action.detail(), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(16.dp))
            Text("Which ones", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.primary)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                rule.possibleScopes.forEach { sc -> FilterChip(selected = scope == sc, onClick = { scope = sc }, label = { Text(sc.label(rule.appLabel, rule.sender)) }) }
            }
            if (scope == LearnScope.Kind) {
                Text("Has all of these words (tap to leave one out):", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    rule.keywords.forEach { w ->
                        val on = w in words
                        FilterChip(selected = on, onClick = { words = if (on) words - w else words + w }, label = { Text(w) })
                    }
                }
            }
            Spacer(Modifier.height(16.dp))
            Text(
                if (ok) LearnedRules.describeTarget(rule.appLabel, scope, rule.sender, kept, rule.notMessages) + " " + LearnedRules.describeAction(action) + "."
                else "Keep at least one word, or pick another option.",
                style = MaterialTheme.typography.bodyLarge,
                color = if (ok) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.error,
            )
            Spacer(Modifier.height(16.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = onClose, modifier = Modifier.weight(1f)) { Text("Cancel") }
                Button(
                    onClick = {
                        // Words you left out are dropped for good, so the rule says exactly what it matches.
                        onSave(rule.copy(action = action, scope = scope, keywords = if (kept.isNotEmpty()) kept else rule.keywords))
                    },
                    enabled = ok,
                    modifier = Modifier.weight(1f),
                ) { Text("Save") }
            }
        }
    }
}
