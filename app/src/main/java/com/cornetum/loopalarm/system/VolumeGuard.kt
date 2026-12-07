package com.cornetum.loopalarm.system

import android.content.Context
import android.media.AudioManager
import android.util.Log
import com.cornetum.loopalarm.core.Schedule
import com.cornetum.loopalarm.core.Volume
import com.cornetum.loopalarm.data.Store
import java.time.ZoneId

/**
 * Reads and sets the phone's alarm volume (STREAM_ALARM).
 *
 * Android 17 silently ignores volume changes from apps that are in the background without a
 * foreground service. So every change here is followed by a read-back: [set] reports whether
 * the change actually stuck. The volume that truly matters is enforced by RingService while
 * the alarm rings, which always runs as a foreground service.
 */
object VolumeGuard {
    private const val TAG = "LoopAlarm.Volume"

    data class Range(val min: Int, val max: Int)

    fun range(context: Context): Range {
        val am = context.getSystemService(AudioManager::class.java)
        return Range(am.getStreamMinVolume(AudioManager.STREAM_ALARM), am.getStreamMaxVolume(AudioManager.STREAM_ALARM))
    }

    fun current(context: Context): Int =
        context.getSystemService(AudioManager::class.java).getStreamVolume(AudioManager.STREAM_ALARM)

    /** Sets the alarm volume step. Returns true if the phone now reports that step. */
    fun set(context: Context, index: Int): Boolean {
        val am = context.getSystemService(AudioManager::class.java)
        if (am.getStreamVolume(AudioManager.STREAM_ALARM) == index) return true
        try {
            am.setStreamVolume(AudioManager.STREAM_ALARM, index, 0)
        } catch (e: SecurityException) {
            // Can happen while Do Not Disturb is changing the volume policy.
            Log.w(TAG, "setStreamVolume refused", e)
        }
        return am.getStreamVolume(AudioManager.STREAM_ALARM) == index
    }

    /** The step the next ring wants, or null if the next ring doesn't enforce volume. */
    fun nextTargetIndex(context: Context): Int? {
        val st = Store.get(context)
        val next = Schedule.events(st, ZoneId.systemDefault()).firstOrNull() ?: return null
        val pct = Volume.targetPercent(st.alarm(next.alarmId), st.settings) ?: return null
        val r = range(context)
        return Volume.percentToIndex(pct, r.min, r.max)
    }

    /**
     * Periodic check: if the alarm volume was lowered (or raised) since the lock was set, put
     * it back. If the phone refuses (Android 17 background rules), warn instead. The ring
     * itself will still correct the volume.
     */
    fun checkAhead(context: Context) {
        val target = nextTargetIndex(context) ?: return
        val before = current(context)
        if (before == target) return
        if (set(context, target)) {
            Log.i(TAG, "alarm volume restored $before -> $target")
        } else {
            val r = range(context)
            Notifications.showWarning(
                context, "Alarm volume is at step $before of ${r.max}",
                "It is locked to step $target. LoopAlarm will raise it when the alarm rings, or open the app to fix it now.",
                Notifications.ID_VOLUME,
            )
        }
    }
}
