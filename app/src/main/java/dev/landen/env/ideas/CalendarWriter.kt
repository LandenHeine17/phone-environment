package dev.landen.env.ideas

import android.Manifest
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.provider.CalendarContract
import android.util.Log

/**
 * Reads and writes Android's own calendar (the same place the Now card reads). Your Google account
 * syncs whatever is written here to Google Calendar, so no Google Cloud setup is needed.
 *
 * Every write goes through [CalendarRules.canWrite]: only the five allowed calendars, never
 * Deadlines, Family, IP Group 14, Holidays or anyone else's. No guests are ever added.
 */
class CalendarWriter(private val context: Context) : CalendarAccess {

    fun canRead(): Boolean = granted(Manifest.permission.READ_CALENDAR)
    override fun canWrite(): Boolean = granted(Manifest.permission.WRITE_CALENDAR) && canRead()

    private fun granted(p: String) = context.checkSelfPermission(p) == PackageManager.PERMISSION_GRANTED

    /** Calendar id by display name, among calendars this phone can write to. */
    fun calendarId(name: String): Long? {
        if (!canRead()) return null
        return runCatching {
            context.contentResolver.query(
                CalendarContract.Calendars.CONTENT_URI,
                arrayOf(CalendarContract.Calendars._ID, CalendarContract.Calendars.CALENDAR_DISPLAY_NAME, CalendarContract.Calendars.CALENDAR_ACCESS_LEVEL, CalendarContract.Calendars.SYNC_EVENTS),
                null, null, null,
            )?.use { c ->
                var found: Long? = null
                while (c.moveToNext()) {
                    val display = c.getString(1) ?: continue
                    val access = c.getInt(2)
                    if (CalendarRules.sameName(display, name) && access >= CalendarContract.Calendars.CAL_ACCESS_CONTRIBUTOR) {
                        found = c.getLong(0)
                        if (c.getInt(3) == 1) break
                    }
                }
                found
            }
        }.getOrNull()
    }

    /** Which of the five allowed calendars aren't on this phone (or aren't syncing), so Setup can say so. */
    fun missingCalendars(): List<String> = CalendarRules.ALLOWED.filter { calendarId(it) == null }

    /** Events from [from] to [to] across every calendar on the phone, your main one included. */
    override fun around(from: Long, to: Long): List<ExistingEvent> {
        if (!canRead()) return emptyList()
        val uri = CalendarContract.Instances.CONTENT_URI.buildUpon().also {
            ContentUris.appendId(it, from)
            ContentUris.appendId(it, to)
        }.build()
        val out = ArrayList<ExistingEvent>()
        runCatching {
            context.contentResolver.query(
                uri,
                arrayOf(
                    CalendarContract.Instances.EVENT_ID,
                    CalendarContract.Instances.TITLE,
                    CalendarContract.Instances.BEGIN,
                    CalendarContract.Instances.END,
                    CalendarContract.Instances.ALL_DAY,
                    CalendarContract.Instances.CALENDAR_DISPLAY_NAME,
                    CalendarContract.Instances.EVENT_LOCATION,
                ),
                "${CalendarContract.Instances.SELF_ATTENDEE_STATUS} != ${CalendarContract.Attendees.ATTENDEE_STATUS_DECLINED}",
                null,
                "${CalendarContract.Instances.BEGIN} ASC",
            )?.use { c ->
                while (c.moveToNext()) {
                    out += ExistingEvent(
                        id = c.getLong(0),
                        title = c.getString(1).orEmpty(),
                        begin = c.getLong(2),
                        end = c.getLong(3),
                        allDay = c.getInt(4) == 1,
                        calendar = c.getString(5),
                        location = c.getString(6),
                    )
                }
            }
        }.onFailure { Log.w(TAG, "read failed: ${it.javaClass.simpleName}") }
        return out
    }

    /**
     * Writes one event. [allDay] events (no time given, added from Review) go on that date only.
     * Time zone is always America/Chicago. No guests, so nobody gets an invite.
     */
    override fun add(
        calendar: String,
        title: String,
        start: Long,
        end: Long?,
        allDay: Boolean,
        location: String?,
        description: String?,
        repeat: RepeatRule?,
    ): WriteResult {
        if (!CalendarRules.canWrite(calendar)) return WriteResult.Failed("Phone Env never writes to $calendar.")
        if (!canWrite()) return WriteResult.Failed("Calendar permission is off.")
        val id = calendarId(calendar) ?: return WriteResult.Failed(
            "$calendar isn't on this phone. In the Google Calendar app, open Settings, tap your account, open $calendar and turn on Sync.",
        )
        val values = ContentValues().apply {
            put(CalendarContract.Events.CALENDAR_ID, id)
            put(CalendarContract.Events.TITLE, title.take(200))
            if (allDay) {
                val dayStart = java.time.Instant.ofEpochMilli(start).atZone(java.time.ZoneId.of(CalendarRules.ZONE)).toLocalDate()
                    .atStartOfDay(java.time.ZoneOffset.UTC).toInstant().toEpochMilli()
                put(CalendarContract.Events.DTSTART, dayStart)
                put(CalendarContract.Events.DTEND, dayStart + 24 * 60 * 60_000L)
                put(CalendarContract.Events.ALL_DAY, 1)
                put(CalendarContract.Events.EVENT_TIMEZONE, "UTC")
            } else if (repeat != null) {
                // A weekly series: Android wants a duration instead of an end, plus the rule and the skipped weeks.
                put(CalendarContract.Events.DTSTART, repeat.firstStart)
                put(CalendarContract.Events.DURATION, "P${((end ?: (start + Resolve.HOUR)) - start).coerceAtLeast(60_000L) / 1000}S")
                put(CalendarContract.Events.RRULE, repeat.rrule())
                repeat.exdate()?.let { put(CalendarContract.Events.EXDATE, it) }
                put(CalendarContract.Events.EVENT_TIMEZONE, CalendarRules.ZONE)
            } else {
                put(CalendarContract.Events.DTSTART, start)
                put(CalendarContract.Events.DTEND, end ?: (start + Resolve.HOUR))
                put(CalendarContract.Events.EVENT_TIMEZONE, CalendarRules.ZONE)
            }
            location?.takeIf { it.isNotBlank() }?.let { put(CalendarContract.Events.EVENT_LOCATION, it.take(200)) }
            description?.takeIf { it.isNotBlank() }?.let { put(CalendarContract.Events.DESCRIPTION, it.take(500)) }
            put(
                CalendarContract.Events.AVAILABILITY,
                if (CalendarRules.FREE.any { CalendarRules.sameName(it, calendar) }) CalendarContract.Events.AVAILABILITY_FREE
                else CalendarContract.Events.AVAILABILITY_BUSY,
            )
            put(CalendarContract.Events.HAS_ATTENDEE_DATA, 0)
        }
        return runCatching {
            val uri = context.contentResolver.insert(CalendarContract.Events.CONTENT_URI, values)
            val eventId = uri?.lastPathSegment?.toLongOrNull() ?: return WriteResult.Failed("The calendar didn't take it. Try again.")
            WriteResult.Added(eventId)
        }.getOrElse {
            Log.w(TAG, "write failed: ${it.javaClass.simpleName}")
            WriteResult.Failed("Couldn't write to the calendar (${it.javaClass.simpleName}).")
        }
    }

    /** Updates the place on an event this phone matched ("Update it" in Review). Only allowed calendars. */
    override fun updateLocation(eventId: Long, calendarName: String?, location: String): Boolean {
        if (calendarName == null || !CalendarRules.canWrite(calendarName) || !canWrite()) return false
        return runCatching {
            val values = ContentValues().apply { put(CalendarContract.Events.EVENT_LOCATION, location.take(200)) }
            context.contentResolver.update(ContentUris.withAppendedId(CalendarContract.Events.CONTENT_URI, eventId), values, null, null) > 0
        }.getOrDefault(false)
    }

    /**
     * Undo for an event this app added, and only those: the caller passes an id it saved itself, and
     * the event must still be on one of the five calendars and carry "Added by Phone Env" in its notes.
     * Anything else (your own event, an invite) is never deleted.
     */
    override fun delete(eventId: Long): Boolean = runCatching {
        if (!canWrite()) return@runCatching false
        val uri = ContentUris.withAppendedId(CalendarContract.Events.CONTENT_URI, eventId)
        val ours = context.contentResolver.query(
            uri,
            arrayOf(CalendarContract.Events.DESCRIPTION, CalendarContract.Events.CALENDAR_DISPLAY_NAME),
            null, null, null,
        )?.use { c ->
            c.moveToFirst() && (c.getString(0) ?: "").contains(MARK) && CalendarRules.canWrite(c.getString(1) ?: "")
        } ?: false
        ours && context.contentResolver.delete(uri, null, null) > 0
    }.getOrDefault(false)

    private companion object {
        const val TAG = "EnvCalendarWrite"
        const val MARK = "Added by Phone Env"
    }
}
