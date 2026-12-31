package dev.landen.env.ideas

import dev.landen.env.data.CalendarIdeaEntity
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/** What a Review card says: when it is and why it's here, worded the way you'd say it. Plain Kotlin, tested. */
object ReviewText {
    fun whenText(start: Long?, hasTime: Boolean, now: Long, zone: ZoneId = IdeaTime.phone(), is24h: Boolean = false): String? {
        start ?: return null
        val at = Instant.ofEpochMilli(start).atZone(zone)
        val today = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
        val d = IdeaTime.day(start, hasTime, zone)
        val day = when {
            d == today -> "today"
            d == today.plusDays(1) -> "tomorrow"
            d.isBefore(today.plusDays(7)) && d.isAfter(today) -> d.format(DateTimeFormatter.ofPattern("EEE", Locale.US))
            else -> d.format(DateTimeFormatter.ofPattern("EEE MMM d", Locale.US))
        }
        if (!hasTime) return day
        val time = at.format(DateTimeFormatter.ofPattern(if (is24h) "HH:mm" else "h:mm a", Locale.US)).replace(":00 ", " ")
        return "$day at $time"
    }

    /** The line under the name: when it is, or when it's due. */
    fun line(i: CalendarIdeaEntity, now: Long, zone: ZoneId = IdeaTime.phone(), is24h: Boolean = false, terms: List<Term> = Repeats.DEFAULT_TERMS): String {
        val w = whenText(i.startAt, i.hasTime, now, zone, is24h)
        val place = i.location?.takeIf { i.kind != IdeasRepository.KIND_TASK }?.let { " at $it" }.orEmpty()
        return when {
            i.kind == IdeasRepository.KIND_TASK -> if (w == null) "No due date" else "Due $w"
            w == null -> "No day given"
            i.repeats && i.hasTime && i.startAt != null -> Repeats.rule(i.startAt, terms, zone)?.let { r ->
                "Every week from ${whenText(r.firstStart, true, now, zone, is24h)}$place. ${r.describe(zone)}"
            } ?: "${w.cap()}$place. It repeats, but no school term is saved after it, so it goes in once"
            i.repeats -> "${w.cap()}$place, repeating"
            else -> w.cap() + place
        }
    }

    /** Why it's here, in a few words: who asked, or what kind of message it was. */
    fun why(i: CalendarIdeaEntity): String {
        val who = i.sender?.takeIf { it.isNotBlank() }
        val chat = i.chatName ?: who ?: i.sourceLabel
        val group = i.chatName != null && i.chatName != who
        return when {
            i.fromShare -> "You shared it"
            else -> when (Sort.parse(i.sort)) {
                Sort.Ask -> if (group && who != null) "$who asked in $chat" else "${who ?: chat} asked"
                Sort.GroupAsk -> "${who ?: "Someone"} asked everyone in $chat"
                Sort.Deadline -> "Due date from $chat"
                Sort.Invite -> if (group && who != null) "$who asked in $chat" else "${who ?: chat} asked you along"
                Sort.Notice, null -> if (group && who != null) "$who in $chat" else "From $chat"
            }
        } + " · ${i.sourceLabel}".takeUnless { i.fromShare }.orEmpty()
    }

    private fun String.cap() = replaceFirstChar { it.uppercase() }

    /** Cards for an event in the next 24 hours sit on top; then by date; no date last. */
    fun order(ideas: List<CalendarIdeaEntity>, now: Long): List<CalendarIdeaEntity> =
        ideas.sortedWith(compareBy<CalendarIdeaEntity>({ if (it.startAt != null && it.startAt - now in 0..24 * 3_600_000L) 0 else 1 }, { it.startAt ?: Long.MAX_VALUE }, { -it.createdAt }))

    fun isToday(start: Long?, hasTime: Boolean, now: Long, zone: ZoneId = IdeaTime.phone()): Boolean =
        start != null && IdeaTime.day(start, hasTime, zone) == LocalDate.ofInstant(Instant.ofEpochMilli(now), zone)
}
