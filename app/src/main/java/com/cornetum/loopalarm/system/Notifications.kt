package com.cornetum.loopalarm.system

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.text.format.DateFormat
import androidx.core.app.NotificationCompat
import com.cornetum.loopalarm.R
import com.cornetum.loopalarm.core.AppState
import com.cornetum.loopalarm.core.Schedule
import com.cornetum.loopalarm.ui.MainActivity
import com.cornetum.loopalarm.ui.RingActivity
import java.util.Date

object Notifications {
    const val CH_RINGING = "ringing"
    const val CH_UPCOMING = "upcoming"
    const val CH_ALERTS = "alerts"

    const val ID_RINGING = 1
    const val ID_UPCOMING_SUMMARY = 2
    const val ID_WARNING = 3
    const val ID_MISSED = 4
    const val ID_VOLUME = 5

    fun createChannels(context: Context) {
        val nm = context.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannels(listOf(
            // The ringing service plays the sound itself, so the channel is silent.
            NotificationChannel(CH_RINGING, "Ringing alarm", NotificationManager.IMPORTANCE_HIGH).apply {
                setSound(null, null)
                enableVibration(false)
                lockscreenVisibility = Notification.VISIBILITY_PUBLIC
                description = "Shown while an alarm rings. Must stay on for the alarm screen to appear."
            },
            NotificationChannel(CH_UPCOMING, "Upcoming alarms", NotificationManager.IMPORTANCE_LOW).apply {
                setSound(null, null)
                lockscreenVisibility = Notification.VISIBILITY_PUBLIC
                description = "Alarms in the next few hours, each with a Skip button."
            },
            NotificationChannel(CH_ALERTS, "Problems and missed alarms", NotificationManager.IMPORTANCE_DEFAULT).apply {
                description = "Missed alarms, permission problems, volume warnings."
            },
        ))
    }

    fun time(context: Context, at: Long): String = DateFormat.getTimeFormat(context).format(Date(at))

    fun openApp(context: Context): PendingIntent = PendingIntent.getActivity(
        context, 1, Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    fun ringing(context: Context, title: String, text: String): Notification {
        val ringScreen = PendingIntent.getActivity(
            context, 2, Intent(context, RingActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_USER_ACTION),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        return NotificationCompat.Builder(context, CH_RINGING)
            .setSmallIcon(R.drawable.ic_stat_alarm)
            .setContentTitle(title)
            .setContentText(text)
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setOngoing(true)
            .setAutoCancel(false)
            .setFullScreenIntent(ringScreen, true)   // shows RingActivity over the lock screen
            .setContentIntent(ringScreen)
            .addAction(0, "Snooze", AlarmReceiver.pending(context, AlarmReceiver.ACTION_RING_SNOOZE, 10))
            .addAction(0, "Dismiss", AlarmReceiver.pending(context, AlarmReceiver.ACTION_RING_DISMISS, 11))
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .build()
    }

    fun showMissed(context: Context, st: AppState, missed: List<Schedule.Event>) {
        val text = missed.joinToString(", ") { e ->
            val label = st.alarm(e.alarmId)?.label?.takeIf { it.isNotBlank() }
            time(context, e.at) + (label?.let { " ($it)" } ?: "")
        }
        post(context, ID_MISSED, NotificationCompat.Builder(context, CH_ALERTS)
            .setSmallIcon(R.drawable.ic_stat_alarm)
            .setContentTitle(if (missed.size == 1) "Missed alarm" else "${missed.size} missed alarms")
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText("$text\n\nThe phone was probably off or the app was stopped at that time."))
            .setContentIntent(openApp(context))
            .setAutoCancel(true)
            .build())
    }

    fun showWarning(context: Context, title: String, text: String, id: Int = ID_WARNING) {
        post(context, id, NotificationCompat.Builder(context, CH_ALERTS)
            .setSmallIcon(R.drawable.ic_stat_alarm)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setContentIntent(openApp(context))
            .setAutoCancel(true)
            .setOnlyAlertOnce(true)
            .build())
    }

    fun post(context: Context, id: Int, n: Notification, tag: String? = null) {
        val nm = context.getSystemService(NotificationManager::class.java)
        if (!nm.areNotificationsEnabled()) return
        try { nm.notify(tag, id, n) } catch (_: SecurityException) { }
    }
}
