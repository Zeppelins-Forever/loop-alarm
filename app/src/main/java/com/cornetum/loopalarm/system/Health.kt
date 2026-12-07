package com.cornetum.loopalarm.system

import androidx.core.net.toUri
import android.Manifest
import android.app.ActivityManager
import android.app.AlarmManager
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import com.cornetum.loopalarm.core.Volume
import com.cornetum.loopalarm.data.Store

/**
 * The Setup Check screen's list: every phone setting that can stop an alarm from ringing,
 * whether it's OK, and an Intent that opens the right settings page to fix it.
 */
object Health {

    enum class Level { OK, WARN, BAD }

    data class Check(val title: String, val level: Level, val detail: String, val fixLabel: String? = null, val fix: Intent? = null)

    private fun appDetails(context: Context) =
        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, "package:${context.packageName}".toUri())

    fun checks(context: Context): List<Check> {
        val list = ArrayList<Check>()
        val pkg = context.packageName
        val nm = context.getSystemService(NotificationManager::class.java)
        val am = context.getSystemService(AlarmManager::class.java)
        val pm = context.getSystemService(PowerManager::class.java)
        val actm = context.getSystemService(ActivityManager::class.java)

        Store.loadProblem?.let { list += Check("Saved data was reset", Level.BAD, it) }

        // Notifications: without them there is no alarm screen and no upcoming list.
        val notifOk = nm.areNotificationsEnabled() &&
            (Build.VERSION.SDK_INT < 33 || context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED)
        list += Check(
            "Notifications", if (notifOk) Level.OK else Level.BAD,
            if (notifOk) "Allowed." else "Blocked. The alarm will still sound, but the alarm screen and Skip buttons can't appear.",
            "Allow", Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, pkg),
        )
        val ringChannel = nm.getNotificationChannel(Notifications.CH_RINGING)
        if (notifOk && ringChannel != null && ringChannel.importance < NotificationManager.IMPORTANCE_HIGH) {
            list += Check("“Ringing alarm” notifications", Level.BAD, "This category was turned down, so the alarm screen won't pop up.",
                "Fix", Intent(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, pkg).putExtra(Settings.EXTRA_CHANNEL_ID, Notifications.CH_RINGING))
        }

        val exact = am.canScheduleExactAlarms()
        list += Check(
            "Alarms & reminders permission", if (exact) Level.OK else Level.BAD,
            if (exact) "Allowed." else "Not allowed. Alarms cannot ring on time.",
            "Allow", Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, "package:$pkg".toUri()),
        )

        if (Build.VERSION.SDK_INT >= 34) {
            val fsi = nm.canUseFullScreenIntent()
            list += Check(
                "Full-screen alarm screen", if (fsi) Level.OK else Level.BAD,
                if (fsi) "Allowed." else "Not allowed. The alarm will only show as a notification, not over the lock screen.",
                "Allow", Intent(Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT, "package:$pkg".toUri()),
            )
        }

        val batteryOk = pm.isIgnoringBatteryOptimizations(pkg)
        list += Check(
            "Battery optimization", if (batteryOk) Level.OK else Level.WARN,
            if (batteryOk) "Unrestricted." else "Optimized. Some phones delay or block alarms from optimized apps.",
            "Allow unrestricted",
            @Suppress("BatteryLife") Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, "package:$pkg".toUri()),
        )

        if (actm.isBackgroundRestricted) {
            list += Check("Background restricted", Level.BAD, "Android is blocking this app in the background. Alarms may not ring.", "Open app settings", appDetails(context))
        }

        if (!context.packageManager.isAutoRevokeWhitelisted) {
            list += Check(
                "Pause app activity if unused", Level.WARN,
                "If you don't open LoopAlarm for a few months, Android may remove its permissions. Turn this off in app settings.",
                "Open app settings", appDetails(context),
            )
        }

        val filter = nm.currentInterruptionFilter
        if (filter == NotificationManager.INTERRUPTION_FILTER_NONE) {
            list += Check("Do Not Disturb: Total silence", Level.BAD, "Total silence blocks alarms. Switch Do Not Disturb to a mode that allows alarms.",
                "Open settings", Intent(Settings.ACTION_ZEN_MODE_PRIORITY_SETTINGS))
        } else if (filter == NotificationManager.INTERRUPTION_FILTER_PRIORITY) {
            val allowsAlarms = try {
                nm.notificationPolicy.priorityCategories and NotificationManager.Policy.PRIORITY_CATEGORY_ALARMS != 0
            } catch (_: Exception) { true }
            if (!allowsAlarms) list += Check("Do Not Disturb blocks alarms", Level.BAD, "Do Not Disturb is on and isn't allowing alarms.",
                "Open settings", Intent(Settings.ACTION_ZEN_MODE_PRIORITY_SETTINGS))
        }

        // Volume
        val st = Store.get(context)
        val r = VolumeGuard.range(context)
        val cur = VolumeGuard.current(context)
        val target = if (st.settings.lockVolume) Volume.percentToIndex(st.settings.lockPercent, r.min, r.max) else null
        list += when {
            target == null -> Check("Alarm volume", if (cur <= r.min) Level.WARN else Level.OK, "Step $cur of ${r.max}. Volume lock is off.")
            cur == target -> Check("Alarm volume", Level.OK, "Step $cur of ${r.max}, matching the lock.")
            else -> Check("Alarm volume", Level.WARN, "Step $cur of ${r.max}, but locked to step $target. It will be corrected when the alarm rings (or tap Fix now).")
        }

        oemTip()?.let { list += it }
        return list
    }

    /** Manufacturer-specific advice: some brands add their own background killers on top of Android's. */
    private fun oemTip(): Check? {
        val m = Build.MANUFACTURER.lowercase()
        val (vendor, tip) = when {
            m.contains("samsung") -> "samsung" to "Settings → Battery → Background usage limits: make sure LoopAlarm is not in “Sleeping apps” or “Deep sleeping apps”, and add it to “Never sleeping apps”."
            m.contains("xiaomi") || m.contains("redmi") || m.contains("poco") -> "xiaomi" to "Open LoopAlarm's app info: turn on Autostart, and set Battery saver to “No restrictions”. In the recent-apps screen, long-press LoopAlarm and lock it."
            m.contains("oneplus") -> "oneplus" to "App info → Battery: choose “Unrestricted” (or “Don't optimize”), and allow background activity. Turn off any “Deep optimization” or “Sleep standby optimization”."
            m.contains("oppo") || m.contains("realme") -> "oppo" to "App info → Battery: allow background activity and auto-launch, and set it to unrestricted."
            m.contains("vivo") -> "vivo" to "Battery → Background power consumption: allow high background usage for LoopAlarm, and allow Autostart."
            m.contains("huawei") || m.contains("honor") -> "huawei" to "Battery → App launch: set LoopAlarm to “Manage manually” with all three switches on."
            m.contains("motorola") -> "motorola" to "Motorola is usually fine with the steps above. If alarms are late, set Battery to “Unrestricted” in App info."
            else -> return null
        }
        return Check("Tip for your ${Build.MANUFACTURER} phone", Level.WARN, tip,
            "More help (dontkillmyapp.com)", Intent(Intent.ACTION_VIEW, "https://dontkillmyapp.com/$vendor".toUri()))
    }
}
