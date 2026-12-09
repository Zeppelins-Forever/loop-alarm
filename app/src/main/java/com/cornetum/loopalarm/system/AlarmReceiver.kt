package com.cornetum.loopalarm.system

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.cornetum.loopalarm.core.Alarm
import com.cornetum.loopalarm.core.Schedule
import com.cornetum.loopalarm.core.Snooze
import com.cornetum.loopalarm.data.Store
import java.time.ZoneId

/** Handles the app's own wake-ups and notification buttons. Not exported: only this app can send these. */
class AlarmReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            ACTION_FIRE -> onFire(context)
            ACTION_HOUSEKEEPING -> {
                VolumeGuard.checkAhead(context)
                Scheduler.sync(context)
            }
            ACTION_SKIP -> onSkip(context, intent)
            ACTION_UNDO -> onUndo(context, intent)
            ACTION_SKIP_ALL -> UpcomingNotifier.skipAll(context)
            ACTION_UNDO_ALL -> intent.getStringExtra(EXTRA_UNDO)?.let { UpcomingNotifier.undoAll(context, it) }
            ACTION_RING_SNOOZE -> RingService.instance?.snooze(null)
            ACTION_RING_DISMISS -> RingService.instance?.dismiss()
        }
    }

    private fun onFire(context: Context) {
        val now = System.currentTimeMillis()
        val st = Store.get(context)
        val due = Schedule.due(st, now, ZoneId.systemDefault())
        if (due.isNotEmpty()) {
            // Several rings can be due at once (e.g. a snooze landing on another alarm).
            // The latest one wins, matching "a new alarm replaces the ringing one".
            val chosen = due.maxBy { it.at }
            RingService.start(context, chosen.alarmId)
            Store.update(context) { Schedule.markDone(it, due) }
        } else {
            Scheduler.sync(context)
        }
    }

    private fun onSkip(context: Context, intent: Intent) {
        val event = eventFrom(intent) ?: return
        val before = Store.get(context)
        val prevAlarm = before.alarm(event.alarmId)
        val prevSnooze = before.snoozes.firstOrNull { it.id == event.snoozeId }
        Store.update(context) { Schedule.skip(it, event) }
        UpcomingNotifier.showSkipped(context, event, prevAlarm, prevSnooze)
    }

    private fun onUndo(context: Context, intent: Intent) {
        val event = eventFrom(intent) ?: return
        val prevAlarm = intent.getStringExtra(EXTRA_ALARM_ID)?.let { id ->
            Store.get(context).alarm(id)?.copy(
                anchor = intent.getLongExtra(EXTRA_PREV_ANCHOR, 0),
                enabled = intent.getBooleanExtra(EXTRA_PREV_ENABLED, true),
            )
        }
        val prevSnooze = event.snoozeId?.let { Snooze(it, event.alarmId, event.at) }
        Store.update(context) { Schedule.undoSkip(it, event, prevAlarm, prevSnooze, System.currentTimeMillis()) }
        UpcomingNotifier.cancelSkipped(context, event)
    }

    companion object {
        const val ACTION_FIRE = "com.cornetum.loopalarm.FIRE"
        const val ACTION_HOUSEKEEPING = "com.cornetum.loopalarm.HOUSEKEEPING"
        const val ACTION_SKIP = "com.cornetum.loopalarm.SKIP"
        const val ACTION_UNDO = "com.cornetum.loopalarm.UNDO"
        const val ACTION_SKIP_ALL = "com.cornetum.loopalarm.SKIP_ALL"
        const val ACTION_UNDO_ALL = "com.cornetum.loopalarm.UNDO_ALL"
        const val EXTRA_UNDO = "undo"
        const val ACTION_RING_SNOOZE = "com.cornetum.loopalarm.RING_SNOOZE"
        const val ACTION_RING_DISMISS = "com.cornetum.loopalarm.RING_DISMISS"

        const val EXTRA_KIND = "kind"
        const val EXTRA_AT = "at"
        const val EXTRA_ALARM_ID = "alarmId"
        const val EXTRA_SNOOZE_ID = "snoozeId"
        const val EXTRA_PREV_ANCHOR = "prevAnchor"
        const val EXTRA_PREV_ENABLED = "prevEnabled"

        fun pending(context: Context, action: String, requestCode: Int = 0, extras: Intent.() -> Unit = {}): PendingIntent =
            PendingIntent.getBroadcast(
                context, requestCode,
                Intent(context, AlarmReceiver::class.java).setAction(action).apply(extras),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )

        fun putEvent(intent: Intent, e: Schedule.Event, prevAlarm: Alarm? = null) {
            intent.putExtra(EXTRA_KIND, e.kind.name).putExtra(EXTRA_AT, e.at)
                .putExtra(EXTRA_ALARM_ID, e.alarmId).putExtra(EXTRA_SNOOZE_ID, e.snoozeId)
            if (prevAlarm != null) intent.putExtra(EXTRA_PREV_ANCHOR, prevAlarm.anchor).putExtra(EXTRA_PREV_ENABLED, prevAlarm.enabled)
        }

        fun eventFrom(intent: Intent): Schedule.Event? {
            val kind = intent.getStringExtra(EXTRA_KIND)?.let { runCatching { Schedule.Kind.valueOf(it) }.getOrNull() } ?: return null
            return Schedule.Event(kind, intent.getLongExtra(EXTRA_AT, 0), intent.getStringExtra(EXTRA_ALARM_ID), intent.getStringExtra(EXTRA_SNOOZE_ID))
        }
    }
}

/**
 * System events after which alarms must be re-registered: reboot (including before first
 * unlock), clock or time-zone changes, app updates, and the exact-alarm permission changing.
 * Every one of them just calls sync(), so a spoofed broadcast can do no harm.
 */
class SystemEventReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action in HANDLED) Scheduler.sync(context)
    }

    private companion object {
        val HANDLED = setOf(
            Intent.ACTION_LOCKED_BOOT_COMPLETED, Intent.ACTION_BOOT_COMPLETED, Intent.ACTION_TIME_CHANGED,
            Intent.ACTION_TIMEZONE_CHANGED, Intent.ACTION_MY_PACKAGE_REPLACED,
            android.app.AlarmManager.ACTION_SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED,
        )
    }
}
