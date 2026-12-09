package com.cornetum.loopalarm.system

import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import androidx.core.app.NotificationCompat
import com.cornetum.loopalarm.R
import com.cornetum.loopalarm.core.Alarm
import com.cornetum.loopalarm.core.AppState
import com.cornetum.loopalarm.core.Schedule
import com.cornetum.loopalarm.core.Snooze
import com.cornetum.loopalarm.data.Store
import com.cornetum.loopalarm.ui.MainActivity
import java.time.ZoneId

/**
 * One notification per alarm in the next few hours (Settings → upcoming window), each with a
 * wide Skip button. Standard notification buttons are small and sized by the system, so these
 * use a custom layout. A skipped alarm turns into a "Skipped · Undo" notification for a minute.
 */
object UpcomingNotifier {
    private const val TAG_UPCOMING = "upcoming"
    private const val TAG_SKIPPED = "skipped"
    private const val GROUP = "upcoming"
    private const val MAX_SHOWN = 20  // Android caps notifications per app; keep well under it.
    private const val UNDO_MS = 60_000L

    private fun idFor(e: Schedule.Event) = (e.snoozeId ?: e.alarmId ?: "test").hashCode()

    fun refresh(context: Context, st: AppState, events: List<Schedule.Event>, now: Long) {
        val nm = context.getSystemService(NotificationManager::class.java)
        val hours = st.settings.upcomingHours
        val end = now + hours * 3_600_000L
        val shown = if (hours <= 0) emptyList()
        else events.filter { it.at > now + Schedule.DUE_TOLERANCE_MS && it.at <= end }.take(MAX_SHOWN)
        val keep = shown.map(::idFor).toSet()

        // Remove ones that left the window (rang, were skipped, deleted, or the window shrank).
        for (sbn in nm.activeNotifications) {
            if (sbn.tag == TAG_UPCOMING && sbn.id !in keep) nm.cancel(TAG_UPCOMING, sbn.id)
        }
        if (shown.isEmpty()) { nm.cancel(Notifications.ID_UPCOMING_SUMMARY); return }

        for (e in shown) Notifications.post(context, idFor(e), build(context, st, e, now), TAG_UPCOMING)
        Notifications.post(context, Notifications.ID_UPCOMING_SUMMARY,
            NotificationCompat.Builder(context, Notifications.CH_UPCOMING)
                .setSmallIcon(R.drawable.ic_stat_alarm)
                .setContentTitle("${shown.size} upcoming alarm" + if (shown.size == 1) "" else "s")
                .setGroup(GROUP).setGroupSummary(true)
                .addAction(0, "Skip all ${shown.size}", AlarmReceiver.pending(context, AlarmReceiver.ACTION_SKIP_ALL, 4))
                .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
                .setSilent(true)
                .setContentIntent(Notifications.openApp(context))
                .build())
    }

    private fun build(context: Context, st: AppState, e: Schedule.Event, now: Long): android.app.Notification {
        val alarm = st.alarm(e.alarmId)
        val time = Notifications.time(context, e.at)
        val what = when {
            e.kind == Schedule.Kind.SNOOZE && e.alarmId == null -> "Test alarm"
            e.kind == Schedule.Kind.SNOOZE -> "Snoozed" + (alarm?.label?.takeIf { it.isNotBlank() }?.let { " · $it" } ?: "")
            else -> alarm?.label?.takeIf { it.isNotBlank() } ?: "Alarm"
        }
        val sub = Schedule.untilText(e.at, now)
        val button = if (e.kind == Schedule.Kind.SNOOZE) "Cancel" else "Skip"
        val skip = AlarmReceiver.pending(context, AlarmReceiver.ACTION_SKIP, idFor(e)) { AlarmReceiver.putEvent(this, e) }

        fun views(layout: Int) = RemoteViews(context.packageName, layout).apply {
            setTextViewText(R.id.n_time, time)
            setTextViewText(R.id.n_label, what)
            setTextViewText(R.id.n_sub, sub)
            setTextViewText(R.id.n_button, button)
            setOnClickPendingIntent(R.id.n_button, skip)
        }

        return NotificationCompat.Builder(context, Notifications.CH_UPCOMING)
            .setSmallIcon(R.drawable.ic_stat_alarm)
            .setStyle(NotificationCompat.DecoratedCustomViewStyle())
            .setCustomContentView(views(R.layout.notif_upcoming))
            .setCustomBigContentView(views(R.layout.notif_upcoming_big))
            .setContentTitle("$time · $what")       // used by watches and accessibility
            .setContentText(sub)
            .setGroup(GROUP)
            .setSortKey("%015d".format(e.at))
            .setWhen(e.at).setShowWhen(false)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setSilent(true)
            .setOngoing(false)
            .setContentIntent(openAlarm(context, e))
            .build()
    }

    /** Tapping an upcoming notification opens that alarm in the app. */
    private fun openAlarm(context: Context, e: Schedule.Event): PendingIntent {
        val i = Intent(context, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            .putExtra(MainActivity.EXTRA_OPEN_ALARM, e.alarmId)
        // A distinct request code per alarm, or Android would reuse one intent for all of them.
        return PendingIntent.getActivity(context, idFor(e), i, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    }

    /** Hours that "skip the rest" covers: the upcoming window, or 3 h if those notifications are off. */
    fun skipHours(st: AppState) = if (st.settings.upcomingHours > 0) st.settings.upcomingHours else 3

    /** "I'm awake": skips every ring in the next few hours and offers an Undo. Returns how many were skipped. */
    fun skipAll(context: Context): Int {
        var undo: Schedule.SkipUndo? = null
        var count = 0
        Store.update(context) { st ->
            val now = System.currentTimeMillis()
            count = Schedule.upcoming(st, now, ZoneId.systemDefault(), skipHours(st)).size
            val (next, u) = Schedule.skipWindow(st, now, ZoneId.systemDefault(), skipHours(st))
            undo = u
            next
        }
        val u = undo ?: return 0
        if (count == 0) return 0
        val undoIntent = AlarmReceiver.pending(context, AlarmReceiver.ACTION_UNDO_ALL, 3) {
            putExtra(AlarmReceiver.EXTRA_UNDO, undoJson.encodeToString(Schedule.SkipUndo.serializer(), u))
        }
        fun views(layout: Int) = RemoteViews(context.packageName, layout).apply {
            setTextViewText(R.id.n_time, "Skipped $count")
            setTextViewText(R.id.n_label, "All alarms in the next ${skipHours(Store.get(context))} h")
            setTextViewText(R.id.n_sub, "Tap Undo to bring them back")
            setTextViewText(R.id.n_button, "Undo")
            setOnClickPendingIntent(R.id.n_button, undoIntent)
        }
        Notifications.post(context, ID_SKIPPED_ALL, NotificationCompat.Builder(context, Notifications.CH_UPCOMING)
            .setSmallIcon(R.drawable.ic_stat_alarm)
            .setStyle(NotificationCompat.DecoratedCustomViewStyle())
            .setCustomContentView(views(R.layout.notif_upcoming))
            .setCustomBigContentView(views(R.layout.notif_upcoming_big))
            .setContentTitle("Skipped $count alarms")
            .setTimeoutAfter(10 * 60_000L)
            .setSilent(true)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .build(), TAG_SKIPPED)
        return count
    }

    fun undoAll(context: Context, json: String) {
        val u = runCatching { undoJson.decodeFromString(Schedule.SkipUndo.serializer(), json) }.getOrNull() ?: return
        Store.update(context) { Schedule.undoSkipWindow(it, u) }
        context.getSystemService(NotificationManager::class.java).cancel(TAG_SKIPPED, ID_SKIPPED_ALL)
    }

    private const val ID_SKIPPED_ALL = 6
    private val undoJson = kotlinx.serialization.json.Json { ignoreUnknownKeys = true }

    fun showSkipped(context: Context, e: Schedule.Event, prevAlarm: Alarm?, prevSnooze: Snooze?) {
        val time = Notifications.time(context, e.at)
        val undo = AlarmReceiver.pending(context, AlarmReceiver.ACTION_UNDO, idFor(e) + 1) {
            AlarmReceiver.putEvent(this, e, prevAlarm)
        }
        fun views(layout: Int) = RemoteViews(context.packageName, layout).apply {
            setTextViewText(R.id.n_time, time)
            setTextViewText(R.id.n_label, if (prevSnooze != null) "Snooze cancelled" else "Skipped")
            setTextViewText(R.id.n_sub, "Tap Undo to bring it back")
            setTextViewText(R.id.n_button, "Undo")
            setOnClickPendingIntent(R.id.n_button, undo)
        }
        Notifications.post(context, idFor(e), NotificationCompat.Builder(context, Notifications.CH_UPCOMING)
            .setSmallIcon(R.drawable.ic_stat_alarm)
            .setStyle(NotificationCompat.DecoratedCustomViewStyle())
            .setCustomContentView(views(R.layout.notif_upcoming))
            .setCustomBigContentView(views(R.layout.notif_upcoming_big))
            .setContentTitle("Skipped $time")
            .setTimeoutAfter(UNDO_MS)
            .setSilent(true)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .build(), TAG_SKIPPED)
    }

    fun cancelSkipped(context: Context, e: Schedule.Event) {
        context.getSystemService(NotificationManager::class.java).cancel(TAG_SKIPPED, idFor(e))
    }
}
