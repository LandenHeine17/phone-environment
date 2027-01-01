package dev.landen.env.review

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import dev.landen.env.feed.SheetLine
import dev.landen.env.ideas.CardFacts
import dev.landen.env.ideas.IdeaKind
import dev.landen.env.ideas.Taste
import dev.landen.env.ideas.TasteParser
import dev.landen.env.ideas.Tastes
import dev.landen.env.ideas.Times
import dev.landen.env.ideas.Where
import java.util.UUID

/**
 * Hold a Review card and say in your own words what you want less or more of. It shows what it
 * understood before you save, and says so when it didn't.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ExplainSheet(facts: CardFacts, onSave: (Taste) -> Unit, onAlready: () -> Unit, onNeverChat: (() -> Unit)?, onAlwaysAsk: (() -> Unit)?, onOpenLearned: () -> Unit, onClose: () -> Unit) {
    ModalBottomSheet(onDismissRequest = onClose, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        ExplainMenu(facts, onSave, onAlready, onNeverChat, onAlwaysAsk, onOpenLearned)
    }
}

/** What's inside the sheet, on its own so it can be tested. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ExplainMenu(
    facts: CardFacts,
    onSave: (Taste) -> Unit,
    onAlready: () -> Unit = {},
    onNeverChat: (() -> Unit)? = null,
    /** Only when sure things add themselves: this chat's never do. */
    onAlwaysAsk: (() -> Unit)? = null,
    onOpenLearned: () -> Unit = {},
) {
    val scheme = MaterialTheme.colorScheme
    val id = remember { UUID.randomUUID().toString() }
    var said by rememberSaveable { mutableStateOf("") }
    /** Your tap on "This chat" or "Everywhere"; null = what the words say. */
    var wide by remember(said) { mutableStateOf<Boolean?>(null) }
    val heard = remember(said) { TasteParser.parse(said, facts, id, System.currentTimeMillis()) }
    val taste = heard.taste?.let { t ->
        when (wide) {
            true -> t.copy(where = Where.Everywhere, place = null, placeName = null)
            false -> t.copy(where = Where.Chat, place = facts.place, placeName = facts.placeName)
            null -> t
        }
    }

    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).padding(bottom = 16.dp).navigationBarsPadding().imePadding()) {
        Text("What should I suggest less or more?", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
        Text("${facts.title} · ${facts.placeName}", style = MaterialTheme.typography.bodyMedium, color = scheme.onSurfaceVariant, modifier = Modifier.padding(top = 2.dp))
        Spacer(Modifier.height(14.dp))
        OutlinedTextField(
            value = said,
            onValueChange = { said = it.take(Taste.MAX_SAID) },
            placeholder = { Text("In your own words") },
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
            shape = RoundedCornerShape(18.dp),
            maxLines = 5,
            modifier = Modifier.fillMaxWidth(),
        )
        if (said.isBlank()) {
            FlowRow(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                examples(facts).forEach { e -> SuggestionChip(onClick = { said = e }, label = { Text(e) }) }
            }
        } else {
            Column(
                Modifier.padding(top = 12.dp).fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(scheme.surfaceContainerHighest).padding(14.dp),
            ) {
                if (taste != null) {
                    Text("I'll do this", style = MaterialTheme.typography.labelMedium, color = scheme.primary)
                    Text(Tastes.describe(taste), style = MaterialTheme.typography.bodyLarge)
                } else {
                    Text(
                        when {
                            heard.hint != null -> heard.hint
                            said.trim().length < 8 -> "Keep going…"
                            heard.missed != null && Regex("early|late|night|hour|time|\\d").containsMatchIn(heard.missed) -> "I can't check “${heard.missed}”. Try a day or a time, like “nothing before 9am”."
                            heard.missed != null -> "I can't check “${heard.missed}”. Try naming the kind of thing, like “no practices”."
                            else -> "I didn't get that one. Try “don't suggest stuff like this” or “only if they ask me”."
                        },
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
                if (taste != null && heard.missed != null) {
                    Text(
                        "I left out “${heard.missed}”, since I can't check that.",
                        style = MaterialTheme.typography.bodySmall,
                        color = scheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 6.dp),
                    )
                }
                // One tap between just here and everywhere, when it says what it's about.
                if (taste != null && (taste.where == Where.Chat || taste.where == Where.Everywhere) && (taste.words.isNotEmpty() || taste.sorts.isNotEmpty() || taste.need != null || taste.times != null)) {
                    FlowRow(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(selected = taste.where == Where.Chat, onClick = { wide = false }, label = { Text("Just ${facts.placeName}") })
                        FilterChip(selected = taste.where == Where.Everywhere, onClick = { wide = true }, label = { Text("Everywhere") })
                    }
                }
            }
            Button(onClick = { taste?.let(onSave) }, enabled = taste != null, modifier = Modifier.padding(top = 12.dp).fillMaxWidth().heightIn(min = 48.dp)) { Text("Save") }
        }
        Spacer(Modifier.height(14.dp))
        HorizontalDivider(color = scheme.outlineVariant.copy(alpha = 0.4f))
        Spacer(Modifier.height(4.dp))
        SheetLine(if (facts.kind == IdeaKind.Task) "I already have this one" else "Already on my calendar", onAlready)
        if (onNeverChat != null) SheetLine("Never read ${facts.placeName} for suggestions", onNeverChat)
        if (onAlwaysAsk != null) SheetLine("Never add from ${facts.placeName} without asking", onAlwaysAsk)
        SheetLine("See everything I've learned", onOpenLearned)
    }
}

/** Ways to say it that fit this card, one tap to fill in. */
internal fun examples(f: CardFacts): List<String> = listOfNotNull(
    "Don't suggest stuff like this",
    "Only if they ask me".takeIf { !f.toYou },
    f.topic.takeIf { it.isNotBlank() && f.kind == IdeaKind.Event && it !in setOf("plans", "meet up") }?.let { "No ${plural(it)} from anyone" },
    // A time this card is at, when it's an early, late or weekend one.
    when {
        f.at == null || f.kind != IdeaKind.Event -> null
        f.hasTime && f.at.hour < 9 -> "Nothing before 9am"
        f.hasTime && f.at.hour >= 21 -> "Nothing after 9pm"
        f.at.dayOfWeek in Times.WEEKEND -> "Nothing on weekends"
        else -> null
    },
    "More like this",
)

private fun plural(w: String) = when {
    w.endsWith("y") && w.dropLast(1).lastOrNull() !in "aeiou".toList() -> w.dropLast(1) + "ies"
    w.endsWith("ch") || w.endsWith("sh") || w.endsWith("s") || w.endsWith("x") -> w + "es"
    else -> w + "s"
}
