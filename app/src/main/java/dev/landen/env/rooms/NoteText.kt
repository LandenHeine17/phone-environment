package dev.landen.env.rooms

/**
 * The words in a note, and lists you can tick. A list line starts with a box, so it's still plain text in
 * Google Keep, in a message or in a backup. Plain Kotlin, tested.
 */
object NoteText {
    const val OPEN = "☐ "
    const val DONE = "☑ "

    /** The text and where the cursor (or selection) is. */
    data class Edit(val text: String, val start: Int, val end: Int = start)

    fun title(text: String): String = text.lineSequence().map { bare(it).trim() }.firstOrNull { it.isNotEmpty() }.orEmpty()

    fun isList(line: String) = line.startsWith(OPEN) || line.startsWith(DONE)

    private fun bare(line: String) = if (isList(line)) line.drop(2) else line

    /** What this note is as to-dos: every line that isn't ticked if it's a list, else its first line. */
    fun todos(text: String): List<String> {
        val lines = text.lines()
        val open = lines.filter { it.startsWith(OPEN) }.map { it.drop(2).trim() }.filter { it.isNotEmpty() }
        return if (lines.any(::isList)) open else listOf(title(text)).filter { it.isNotEmpty() }
    }

    /**
     * What typing or tapping in a note turns into: a tap on a box ticks it, Enter in a list starts the next
     * line with a box (or ends the list on an empty one), and Backspace right after a box takes it away.
     */
    fun typed(old: Edit, new: Edit): Edit {
        if (new.start != new.end) return new
        val at = new.start
        if (new.text == old.text) {
            val line = lineStart(new.text, at)
            val onBox = isList(new.text.substring(line)) && at <= line + 1
            // One step at a time is the arrow keys walking past, not a tap.
            val tapped = old.start !in (line - 1)..(line + 2)
            return if (onBox && tapped) Edit(tick(new.text, line), lineEnd(new.text, at)) else new
        }
        val typedEnter = at > 0 && new.text[at - 1] == '\n' && new.text.count { it == '\n' } == old.text.count { it == '\n' } + 1 &&
            new.text.length > old.text.length && new.text.substring(at) == old.text.substring(old.end)
        if (typedEnter) {
            val before = lineStart(new.text, at - 1)
            val line = new.text.substring(before, at - 1)
            return when {
                !isList(line) -> new
                line.drop(2).isBlank() -> Edit(new.text.removeRange(before, at), before)
                else -> Edit(new.text.replaceRange(at, at, OPEN), at + 2)
            }
        }
        val line = lineStart(new.text, at)
        val lostItsSpace = new.text.length == old.text.length - 1 && old.start == old.end && at == line + 1 &&
            isList(old.text.substring(line)) && !isList(new.text.substring(line))
        return if (lostItsSpace) Edit(new.text.removeRange(line, line + 1), line) else new
    }

    /**
     * When you type fast, the keyboard's next change can come before it has seen what [typed] made of the last
     * one. [raw] is what it thinks is there, [shown] what really is: this puts [next] on top of [shown].
     */
    fun catchUp(raw: Edit, shown: Edit, next: Edit): Edit {
        if (raw.text == shown.text) return next
        val from = minOf(raw.text.commonPrefixWith(next.text).length, raw.start, next.start)
        val same = raw.text.substring(from).commonSuffixWith(next.text.substring(from)).length
        val added = next.text.substring(from, next.text.length - same)
        // From the cursor on, everything moved by as much as was put in or taken out there.
        fun there(p: Int) = (if (p < raw.start) p else p + shown.text.length - raw.text.length).coerceIn(0, shown.text.length)
        val a = there(from)
        val b = maxOf(a, there(raw.text.length - same))
        val text = shown.text.replaceRange(a, b, added)
        fun cursor(p: Int) = (if (p <= from + added.length) a + (p - from) else p + text.length - next.text.length).coerceIn(0, text.length)
        return Edit(text, cursor(next.start), cursor(next.end))
    }

    /** The list button: the lines you're on get boxes, or lose them if they all have one. */
    fun toggleList(e: Edit): Edit {
        val from = lineStart(e.text, minOf(e.start, e.end))
        val to = lineEnd(e.text, maxOf(e.start, e.end))
        val lines = e.text.substring(from, to).split('\n')
        val filled = lines.filter { it.isNotBlank() || lines.size == 1 }
        val off = filled.all(::isList)
        val next = lines.map { l -> if (l !in filled) l else if (off) l.drop(2) else if (isList(l)) l else OPEN + l }
        val text = e.text.replaceRange(from, to, next.joinToString("\n"))
        val cursor = if (lines.size == 1) (maxOf(e.start, e.end) + if (off) -2 else 2).coerceIn(from, text.length) else from + next.joinToString("\n").length
        return Edit(text, cursor)
    }

    /** Ticks or unticks the line that starts at [line]. */
    fun tick(text: String, line: Int): String = when {
        text.startsWith(OPEN, line) -> text.replaceRange(line, line + 2, DONE)
        text.startsWith(DONE, line) -> text.replaceRange(line, line + 2, OPEN)
        else -> text
    }

    private fun lineStart(text: String, at: Int): Int = if (at <= 0) 0 else text.lastIndexOf('\n', at - 1) + 1
    private fun lineEnd(text: String, at: Int): Int = text.indexOf('\n', at).let { if (it < 0) text.length else it }
}
