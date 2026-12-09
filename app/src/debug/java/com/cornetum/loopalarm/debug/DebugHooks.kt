package com.cornetum.loopalarm.debug

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import com.cornetum.loopalarm.core.Alarm
import com.cornetum.loopalarm.core.Snooze
import com.cornetum.loopalarm.core.newId
import com.cornetum.loopalarm.data.Store
import com.cornetum.loopalarm.system.UpcomingNotifier
import java.time.Instant
import java.time.ZoneId

/**
 * adb test hooks, debug builds only. Examples (package is com.cornetum.loopalarm.debug):
 *
 *   adb shell am broadcast -n com.cornetum.loopalarm.debug/com.cornetum.loopalarm.debug.DebugHooks -a test_alarm --ei seconds 20
 *   adb shell am broadcast -n …/…DebugHooks -a add_alarm --ei minutes 30 --es label "Gym"
 *   adb shell am broadcast -n …/…DebugHooks -a skip_all
 *   adb shell am broadcast -n …/…DebugHooks -a clear
 *   adb shell am broadcast -n …/…DebugHooks -a set_lock --ei percent 100   (0 = lock off)
 */
class DebugHooks : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val now = System.currentTimeMillis()
        when (intent.action) {
            "test_alarm" -> {
                val s = intent.getIntExtra("seconds", 20)
                Store.update(context) { it.copy(snoozes = it.snoozes + Snooze(newId(), null, now + s * 1000L)) }
            }
            "add_alarm" -> {
                val t = Instant.ofEpochMilli(now + intent.getIntExtra("minutes", 30) * 60_000L).atZone(ZoneId.systemDefault())
                val a = Alarm(newId(), t.hour, t.minute, label = intent.getStringExtra("label") ?: "Test", anchor = now, createdAt = now)
                Store.update(context) { it.copy(alarms = it.alarms + a) }
            }
            "skip_all" -> UpcomingNotifier.skipAll(context)
            "set_lock" -> {
                val p = intent.getIntExtra("percent", 100)
                Store.update(context) { it.copy(settings = it.settings.copy(lockVolume = p > 0, lockPercent = if (p > 0) p else it.settings.lockPercent)) }
            }
            "clear" -> Store.update(context) { it.copy(alarms = emptyList(), snoozes = emptyList()) }
        }
        Log.i("LoopAlarm.Debug", "${intent.action}: ${Store.get(context).alarms.size} alarms, ${Store.get(context).snoozes.size} snoozes")
    }
}
