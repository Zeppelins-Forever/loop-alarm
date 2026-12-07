package com.cornetum.loopalarm.system

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.util.Log
import com.cornetum.loopalarm.core.Schedule
import com.cornetum.loopalarm.core.Volume
import com.cornetum.loopalarm.data.Store
import com.cornetum.loopalarm.ui.MainActivity
import java.time.ZoneId

/**
 * Turns the stored state into OS wake-ups. [sync] is the only scheduling entry point and is
 * safe to call any number of times: it always recomputes everything from scratch.
 *
 * At most two wake-ups are registered:
 *  1. the next ring, with setAlarmClock() (exact, wakes the phone from Doze, shows the alarm icon);
 *  2. a "housekeeping" wake-up for upcoming-notification changes and volume checks.
 */
object Scheduler {
    private const val TAG = "LoopAlarm.Scheduler"
    private const val VOLUME_CHECK_INTERVAL_MS = 30 * 60_000L
    private const val VOLUME_PRECHECK_MS = 2 * 60_000L

    @Synchronized
    fun sync(context: Context) {
        val now = System.currentTimeMillis()
        val zone = ZoneId.systemDefault()
        var st = Store.get(context)

        // Rings missed by more than the late window (phone was off, etc.): report and move on.
        val stale = Schedule.stale(st, now, zone)
        if (stale.isNotEmpty()) {
            Notifications.showMissed(context, st, stale)
            st = Store.updateQuietly(context) { Schedule.markDone(it, stale) }
        }

        val events = Schedule.events(st, zone)
        val am = context.getSystemService(AlarmManager::class.java)
        val fire = AlarmReceiver.pending(context, AlarmReceiver.ACTION_FIRE)
        val next = events.firstOrNull()
        if (next == null) {
            am.cancel(fire)
        } else {
            // An overdue ring that is still inside the late window rings almost immediately.
            val at = maxOf(next.at, now + 1_000)
            val show = PendingIntent.getActivity(
                context, 0, Intent(context, MainActivity::class.java),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
            try {
                am.setAlarmClock(AlarmManager.AlarmClockInfo(at, show), fire)
            } catch (e: SecurityException) {
                Log.e(TAG, "exact alarm permission missing", e)
                Notifications.showWarning(context, "Alarms can't be scheduled", "LoopAlarm needs the Alarms & reminders permission. Open the app's Setup screen.")
            }
        }

        UpcomingNotifier.refresh(context, st, events, now)
        scheduleHousekeeping(context, st, events, now)
    }

    private fun scheduleHousekeeping(context: Context, st: com.cornetum.loopalarm.core.AppState, events: List<Schedule.Event>, now: Long) {
        val am = context.getSystemService(AlarmManager::class.java)
        val pi = AlarmReceiver.pending(context, AlarmReceiver.ACTION_HOUSEKEEPING)
        val candidates = ArrayList<Long>()

        // When the next ring enters the upcoming-notification window.
        val window = st.settings.upcomingHours * 3_600_000L
        if (window > 0) events.firstOrNull { it.at > now + window }?.let { candidates += it.at - window }

        // Volume checks: every 30 minutes while a volume-enforced ring is within a day, and 2 minutes before it.
        val nextEnforced = events.firstOrNull { Volume.targetPercent(st.alarm(it.alarmId), st.settings) != null }
        if (nextEnforced != null && nextEnforced.at - now < 24 * 3_600_000L) {
            candidates += now + VOLUME_CHECK_INTERVAL_MS
            if (nextEnforced.at - VOLUME_PRECHECK_MS > now) candidates += nextEnforced.at - VOLUME_PRECHECK_MS
        }

        val at = candidates.filter { it > now }.minOrNull()
        if (at == null) { am.cancel(pi); return }
        try {
            if (am.canScheduleExactAlarms()) am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
            else am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
        } catch (e: SecurityException) {
            Log.w(TAG, "housekeeping not scheduled", e)
        }
    }
}
