package com.cornetum.loopalarm.system

import android.app.AlarmManager
import android.app.Application
import android.app.NotificationManager
import android.content.Intent
import androidx.test.core.app.ApplicationProvider
import com.cornetum.loopalarm.core.Alarm
import com.cornetum.loopalarm.core.Schedule
import com.cornetum.loopalarm.core.newId
import com.cornetum.loopalarm.data.BuiltinSounds
import com.cornetum.loopalarm.data.Store
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLooper
import java.time.Instant
import java.time.ZoneId

/**
 * Exercises the Android side (scheduling, receivers, notifications, the ringing service) in
 * Robolectric's simulated Android. These run on a PC with `./gradlew test`; they don't replace
 * testing on a real phone (lock screen, real audio, OEM battery behaviour).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class SystemTest {
    private lateinit var app: Application
    private val zone = ZoneId.systemDefault()
    private val am get() = app.getSystemService(AlarmManager::class.java)
    private val nm get() = app.getSystemService(NotificationManager::class.java)

    @Before fun setUp() {
        app = ApplicationProvider.getApplicationContext()
        Store.resetForTests()
        Store.init(app)
    }

    @After fun tearDown() { RingService.instance?.dismiss() }

    private fun now() = System.currentTimeMillis()

    /** A one-time alarm at the minute [minutesFromNow] from now. */
    private fun alarmAt(minutesFromNow: Long, anchor: Long = now()): Alarm {
        val t = Instant.ofEpochMilli(now() + minutesFromNow * 60_000).atZone(zone)
        return Alarm(id = newId(), hour = t.hour, minute = t.minute, anchor = anchor)
    }

    private fun upcomingCount() = nm.activeNotifications.count { it.tag == "upcoming" }

    @Test fun builtinSoundsAreSeeded() {
        val st = Store.get(app)
        assertTrue(st.sounds.any { it.id == BuiltinSounds.FALLBACK_ID })
        assertEquals(3, st.sounds.size)
    }

    @Test fun savedStateSurvivesReload() {
        val a = alarmAt(90)
        Store.update(app) { it.copy(alarms = it.alarms + a) }
        Store.resetForTests()
        assertEquals(a, Store.get(app).alarm(a.id))
    }

    @Test fun corruptFileIsSetAsideNotFatal() {
        Store.update(app) { it.copy(alarms = listOf(alarmAt(90))) }
        val dir = app.createDeviceProtectedStorageContext().filesDir
        java.io.File(dir, "state.json").writeText("{ this is not json")
        Store.resetForTests()
        val st = Store.get(app)
        assertTrue(st.alarms.isEmpty())
        assertNotNull(Store.loadProblem)
        assertTrue(dir.listFiles()!!.any { it.name.startsWith("state.broken-") })
    }

    @Test fun syncSetsAlarmClockForNextRing() {
        val a = alarmAt(90)
        Store.update(app) { it.copy(alarms = listOf(a)) }
        val expected = Schedule.nextOccurrence(a, a.anchor, zone)
        assertEquals(expected, am.nextAlarmClock!!.triggerTime)
    }

    @Test fun noAlarmsMeansNothingScheduled() {
        Store.update(app) { it.copy(alarms = listOf(alarmAt(90))) }
        Store.update(app) { it.copy(alarms = emptyList()) }
        assertNull(am.nextAlarmClock)
    }

    @Test fun firingStartsRingServiceAndRetiresOneShot() {
        // An alarm whose time was a minute ago (within the late window) is due now.
        val a = alarmAt(-1, anchor = now() - 10 * 60_000)
        Store.updateQuietly(app) { it.copy(alarms = listOf(a)) }
        AlarmReceiver().onReceive(app, Intent(AlarmReceiver.ACTION_FIRE))

        val started = shadowOf(app).nextStartedService
        assertEquals(RingService::class.java.name, started.component!!.className)
        assertEquals(a.id, started.getStringExtra(RingService.EXTRA_ALARM_ID))
        assertFalse(Store.get(app).alarm(a.id)!!.enabled)
    }

    @Test fun laterRingWinsWhenTwoAreDue() {
        val older = alarmAt(-3, anchor = now() - 10 * 60_000)
        val newer = alarmAt(-1, anchor = now() - 10 * 60_000)
        Store.updateQuietly(app) { it.copy(alarms = listOf(older, newer)) }
        AlarmReceiver().onReceive(app, Intent(AlarmReceiver.ACTION_FIRE))
        assertEquals(newer.id, shadowOf(app).nextStartedService.getStringExtra(RingService.EXTRA_ALARM_ID))
        // Both are retired, so the older one doesn't ring afterwards.
        assertTrue(Store.get(app).alarms.none { it.enabled })
    }

    @Test fun missedAlarmIsReportedNotRung() {
        val a = alarmAt(-30, anchor = now() - 2 * 3_600_000)
        Store.update(app) { it.copy(alarms = listOf(a)) }
        assertFalse(Store.get(app).alarm(a.id)!!.enabled)
        assertTrue(nm.activeNotifications.any { it.id == Notifications.ID_MISSED })
        assertNull(shadowOf(app).nextStartedService)
    }

    @Test fun upcomingNotificationsCoverOnlyTheWindow() {
        Store.update(app) { it.copy(alarms = listOf(alarmAt(30), alarmAt(90), alarmAt(240))) }
        assertEquals(2, upcomingCount())   // default window is 3 hours
        Store.update(app) { it.copy(settings = it.settings.copy(upcomingHours = 0)) }
        assertEquals(0, upcomingCount())
    }

    @Test fun skipAndUndoFromNotification() {
        val a = alarmAt(60).copy(days = (1..7).toSet())
        Store.update(app) { it.copy(alarms = listOf(a)) }
        val event = Schedule.upcoming(Store.get(app), now(), zone, 3).single()

        val skip = Intent(AlarmReceiver.ACTION_SKIP).also { AlarmReceiver.putEvent(it, event) }
        AlarmReceiver().onReceive(app, skip)
        assertEquals(0, upcomingCount())
        assertTrue(nm.activeNotifications.any { it.tag == "skipped" })
        assertTrue(am.nextAlarmClock!!.triggerTime > event.at)   // moved to tomorrow

        val undo = Intent(AlarmReceiver.ACTION_UNDO).also { AlarmReceiver.putEvent(it, event, a) }
        AlarmReceiver().onReceive(app, undo)
        assertEquals(1, upcomingCount())
        assertEquals(event.at, am.nextAlarmClock!!.triggerTime)
    }

    @Test fun bootReceiverReschedules() {
        Store.updateQuietly(app) { it.copy(alarms = listOf(alarmAt(90))) }
        assertNull(am.nextAlarmClock)
        SystemEventReceiver().onReceive(app, Intent(Intent.ACTION_BOOT_COMPLETED))
        assertNotNull(am.nextAlarmClock)
    }

    @Test fun spoofedBroadcastIsIgnored() {
        Store.updateQuietly(app) { it.copy(alarms = listOf(alarmAt(90))) }
        SystemEventReceiver().onReceive(app, Intent("not.a.real.action"))
        assertNull(am.nextAlarmClock)
    }

    @Test fun ringServiceRingsThenSnoozes() {
        // Started directly (not via AlarmReceiver), so use a future alarm: an overdue one would
        // still be pending and would be the next thing scheduled.
        val a = alarmAt(120).copy(label = "Wake up")
        Store.updateQuietly(app) { it.copy(alarms = listOf(a)) }
        val intent = Intent(app, RingService::class.java).setAction(RingService.ACTION_RING).putExtra(RingService.EXTRA_ALARM_ID, a.id)
        val controller = Robolectric.buildService(RingService::class.java, intent).create().startCommand(0, 1)
        ShadowLooper.idleMainLooper()

        val info = RingService.state.value
        assertNotNull(info)
        assertEquals("Wake up", info!!.title)
        assertNotNull(shadowOf(controller.get()).lastForegroundNotification)

        val before = now()
        controller.get().snooze(5)
        assertNull(RingService.state.value)
        val sn = Store.get(app).snoozes.single()
        assertEquals(a.id, sn.alarmId)
        assertTrue(sn.at in before + 5 * 60_000 - 1000..before + 5 * 60_000 + 5000)
        assertEquals(sn.at, am.nextAlarmClock!!.triggerTime)
    }

    @Test fun ringServiceSurvivesUnplayableSound() {
        // A linked file that no longer exists must fall back, not crash or go silent.
        val bad = com.cornetum.loopalarm.core.Sound("bad", "Gone", com.cornetum.loopalarm.core.SoundSource.LINKED, "content://nowhere/1")
        val a = alarmAt(120).copy(sound = com.cornetum.loopalarm.core.SoundChoice.One("bad"))
        Store.updateQuietly(app) { it.copy(sounds = it.sounds + bad, alarms = listOf(a)) }
        val intent = Intent(app, RingService::class.java).setAction(RingService.ACTION_RING).putExtra(RingService.EXTRA_ALARM_ID, a.id)
        Robolectric.buildService(RingService::class.java, intent).create().startCommand(0, 1)
        ShadowLooper.idleMainLooper()
        assertTrue(RingService.state.value!!.usingFallback)
    }

    @Test fun testAlarmFromSetupScreenIsScheduled() {
        Store.update(app) { it.copy(snoozes = it.snoozes + com.cornetum.loopalarm.core.Snooze(newId(), null, now() + 30_000)) }
        val t = am.nextAlarmClock!!.triggerTime
        assertTrue(t - now() in 25_000..31_000)
    }
}
