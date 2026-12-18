package dev.landen.env.todo

import java.time.Instant
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale

/** How a due date reads in the list: "Today 5:00 PM", "Tomorrow", "Fri 11:59 PM", "Dec 22", "Overdue · Dec 10". */
object TodoFormat {

    fun due(dueAt: Long?, hasTime: Boolean, now: Long, zone: ZoneId, is24h: Boolean = false, locale: Locale = Locale.US): String? {
        dueAt ?: return null
        val due = Instant.ofEpochMilli(dueAt).atZone(zone)
        val today = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
        val days = ChronoUnit.DAYS.between(today, due.toLocalDate())
        val showTime = hasTime && due.toLocalTime() != LocalTime.of(23, 59)
        val time = if (showTime) " " + due.format(DateTimeFormatter.ofPattern(if (is24h) "HH:mm" else "h:mm a", locale)) else ""
        val day = when {
            days == 0L -> "Today"
            days == 1L -> "Tomorrow"
            days in 2..6 -> due.format(DateTimeFormatter.ofPattern("EEE", locale))
            else -> due.format(DateTimeFormatter.ofPattern("MMM d", locale))
        }
        return if (dueAt < now) "Overdue · $day$time" else "$day$time"
    }

    fun isOverdue(dueAt: Long?, now: Long): Boolean = dueAt != null && dueAt < now
}
