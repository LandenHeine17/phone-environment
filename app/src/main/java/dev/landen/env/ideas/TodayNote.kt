package dev.landen.env.ideas

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.app.Notification
import dev.landen.env.MainActivity
import dev.landen.env.R
import dev.landen.env.data.CalendarIdeaEntity

/**
 * The one optional ping from Review (Settings → Suggestions from messages, off by default): a quiet
 * notification when a new Review card is for today. No sound, no buzz; tapping it opens Review.
 * It shows the card's name and time, never the message itself.
 */
object TodayNote {
    private const val CHANNEL = "review_today"
    private const val ID = 4201

    fun maybePost(context: Context, idea: CalendarIdeaEntity, on: Boolean, now: Long = System.currentTimeMillis()) {
        if (!on || idea.status != IdeaStatus.REVIEW || !ReviewText.isToday(idea.startAt, idea.hasTime, now)) return
        if (context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
        val nm = context.getSystemService(NotificationManager::class.java) ?: return
        runCatching {
            nm.createNotificationChannel(
                NotificationChannel(CHANNEL, "Review cards for today", NotificationManager.IMPORTANCE_LOW).apply {
                    description = "A quiet note when something for today is waiting in Review"
                    setShowBadge(true)
                },
            )
            val open = PendingIntent.getActivity(
                context, ID,
                Intent(context, MainActivity::class.java).putExtra(MainActivity.EXTRA_SCREEN, MainActivity.SCREEN_REVIEW).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
            val n = Notification.Builder(context, CHANNEL)
                .setSmallIcon(R.drawable.ic_feed_tile)
                .setContentTitle("In Review for today")
                .setContentText("${idea.title}, ${ReviewText.line(idea, now).replaceFirstChar { it.lowercase() }}")
                .setContentIntent(open)
                .setAutoCancel(true)
                .setOnlyAlertOnce(true)
                .build()
            nm.notify(ID, n)
        }
    }
}
