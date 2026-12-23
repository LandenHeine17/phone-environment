package dev.landen.env.cards

import android.Manifest
import android.content.ContentUris
import android.content.Context
import android.content.pm.PackageManager
import android.provider.CalendarContract
import android.util.Log

/** Reads calendar instances (needs READ_CALENDAR). Your Canvas sync calendar shows up like any other. */
class CalendarSource(private val context: Context) {

    data class CalendarInfo(val id: Long, val name: String, val account: String?, val color: Int)

    fun hasPermission(): Boolean =
        context.checkSelfPermission(Manifest.permission.READ_CALENDAR) == PackageManager.PERMISSION_GRANTED

    fun calendars(): List<CalendarInfo> {
        if (!hasPermission()) return emptyList()
        val out = ArrayList<CalendarInfo>()
        runCatching {
            context.contentResolver.query(
                CalendarContract.Calendars.CONTENT_URI,
                arrayOf(
                    CalendarContract.Calendars._ID,
                    CalendarContract.Calendars.CALENDAR_DISPLAY_NAME,
                    CalendarContract.Calendars.ACCOUNT_NAME,
                    CalendarContract.Calendars.CALENDAR_COLOR,
                ),
                "${CalendarContract.Calendars.VISIBLE} = 1",
                null,
                "${CalendarContract.Calendars.CALENDAR_DISPLAY_NAME} ASC",
            )?.use { c ->
                while (c.moveToNext()) {
                    out += CalendarInfo(c.getLong(0), c.getString(1) ?: "Calendar", c.getString(2), c.getInt(3))
                }
            }
        }.onFailure { Log.w(TAG, "calendars failed: ${it.javaClass.simpleName}") }
        return out
    }

    /** Events from 12 hours ago to [days] days ahead. Empty [calendarIds] = all visible calendars. */
    fun upcoming(calendarIds: Set<Long>, now: Long = System.currentTimeMillis(), days: Int = 4): List<CalendarEvent> =
        between(calendarIds, now - 12 * HOUR, now + days * 24 * HOUR)

    /** Everything that touches the time from [begin] to [end], repeats written out. Empty [calendarIds] = all visible calendars. */
    fun between(calendarIds: Set<Long>, begin: Long, end: Long): List<CalendarEvent> {
        if (!hasPermission()) return emptyList()
        val uri = CalendarContract.Instances.CONTENT_URI.buildUpon().also {
            ContentUris.appendId(it, begin)
            ContentUris.appendId(it, end)
        }.build()
        val selection = buildString {
            append("${CalendarContract.Instances.VISIBLE} = 1")
            append(" AND ${CalendarContract.Instances.SELF_ATTENDEE_STATUS} != ${CalendarContract.Attendees.ATTENDEE_STATUS_DECLINED}")
            if (calendarIds.isNotEmpty()) append(" AND ${CalendarContract.Instances.CALENDAR_ID} IN (${calendarIds.joinToString(",")})")
        }
        val out = ArrayList<CalendarEvent>()
        runCatching {
            context.contentResolver.query(
                uri,
                arrayOf(
                    CalendarContract.Instances.EVENT_ID,
                    CalendarContract.Instances.TITLE,
                    CalendarContract.Instances.BEGIN,
                    CalendarContract.Instances.END,
                    CalendarContract.Instances.ALL_DAY,
                    CalendarContract.Instances.CALENDAR_ID,
                    CalendarContract.Instances.CALENDAR_DISPLAY_NAME,
                    CalendarContract.Instances.EVENT_LOCATION,
                    CalendarContract.Instances.DISPLAY_COLOR,
                ),
                selection,
                null,
                "${CalendarContract.Instances.BEGIN} ASC",
            )?.use { c ->
                while (c.moveToNext()) {
                    out += CalendarEvent(
                        id = c.getLong(0),
                        title = c.getString(1)?.takeIf { it.isNotBlank() } ?: "(no title)",
                        begin = c.getLong(2),
                        end = c.getLong(3),
                        allDay = c.getInt(4) == 1,
                        calendarId = c.getLong(5),
                        calendarName = c.getString(6),
                        location = c.getString(7)?.takeIf { it.isNotBlank() },
                        color = if (c.isNull(8)) null else c.getInt(8) or (0xFF shl 24),
                    )
                }
            }
        }.onFailure { Log.w(TAG, "instances failed: ${it.javaClass.simpleName}") }
        return out
    }

    private companion object {
        const val TAG = "EnvCalendar"
        const val HOUR = 60 * 60_000L
    }
}
