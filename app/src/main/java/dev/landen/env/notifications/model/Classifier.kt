package dev.landen.env.notifications.model

/**
 * Sorting is an ordered list of rules, so behavior changes without rewriting code.
 * First match wins: your own rules (made from the Feed's "Move to..." menu), then the built-ins,
 * then whatever the app's handler suggested.
 */
data class SectionRule(
    val packageName: String? = null,
    /** Matches the sender or the row title, case-insensitive. Null = whole app. */
    val sender: String? = null,
    /** Matches anywhere in the text, case-insensitive. */
    val keyword: Regex? = null,
    val section: Section,
    /** Only re-sort items the handler put in one of these sections (null = any). */
    val onlyFrom: Set<Section>? = null,
) {
    fun matches(packageName: String, draft: FeedDraft, text: String): Boolean {
        if (this.packageName != null && this.packageName != packageName) return false
        if (onlyFrom != null && draft.section !in onlyFrom) return false
        if (sender != null) {
            val s = sender.lowercase()
            val hit = draft.sender?.lowercase() == s || draft.title.lowercase() == s
            if (!hit) return false
        }
        if (keyword != null && !keyword.containsMatchIn(text)) return false
        return true
    }

    /** One line for storing your own rules: package \t sender \t SECTION. */
    fun encode(): String = listOf(packageName.orEmpty(), sender.orEmpty(), section.name).joinToString("\t")

    companion object {
        fun decode(line: String): SectionRule? {
            val parts = line.split('\t')
            if (parts.size != 3) return null
            val section = Section.parse(parts[2]) ?: return null
            return SectionRule(parts[0].ifBlank { null }, parts[1].ifBlank { null }, section = section)
        }
    }
}

object Classifier {

    /** Built-ins: only nudge Updates/Noise items that are clearly school mail. */
    val builtIn: List<SectionRule> = listOf(
        SectionRule(
            keyword = Regex("(?i)\\b(canvas|assignment|homework|quiz|exam|midterm|final exam|syllabus|professor|office hours|unl\\.edu|lecture)\\b"),
            section = Section.School,
            onlyFrom = setOf(Section.Updates),
        ),
    )

    fun classify(c: Captured, draft: FeedDraft, userRules: List<SectionRule>): Section {
        if (draft.passThrough) return draft.section.takeIf { it != Section.Noise } ?: Section.Updates
        val text = (listOf(draft.title, draft.preview) + c.allText()).joinToString("\n")
        val rule = (userRules + builtIn).firstOrNull { it.matches(c.packageName, draft, text) }
        return rule?.section ?: draft.section
    }
}
