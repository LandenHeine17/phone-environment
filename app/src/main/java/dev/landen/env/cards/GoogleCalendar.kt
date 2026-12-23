package dev.landen.env.cards

import android.content.ContentUris
import android.content.Context
import android.content.Intent
import android.provider.CalendarContract

/** Opens Google Calendar on an event or a day. If it isn't installed, whatever calendar app is there opens instead. */
object GoogleCalendar {
    const val PACKAGE = "com.google.android.calendar"

    fun eventIntent(id: Long, begin: Long, end: Long): Intent =
        Intent(Intent.ACTION_VIEW, ContentUris.withAppendedId(CalendarContract.Events.CONTENT_URI, id))
            .putExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME, begin)
            .putExtra(CalendarContract.EXTRA_EVENT_END_TIME, end)
            .setPackage(PACKAGE)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    fun dayIntent(at: Long): Intent =
        Intent(Intent.ACTION_VIEW, CalendarContract.CONTENT_URI.buildUpon().appendPath("time").also { ContentUris.appendId(it, at) }.build())
            .setPackage(PACKAGE)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    fun open(context: Context, event: CalendarEvent) = start(context, eventIntent(event.id, event.begin, event.end))

    fun openDay(context: Context, at: Long = System.currentTimeMillis()) = start(context, dayIntent(at))

    private fun start(context: Context, intent: Intent) {
        runCatching { context.startActivity(intent) }
            .recoverCatching { context.startActivity(intent.setPackage(null)) }
    }
}
