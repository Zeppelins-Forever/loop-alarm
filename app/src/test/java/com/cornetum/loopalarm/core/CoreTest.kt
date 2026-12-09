package com.cornetum.loopalarm.core

import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneId
import kotlin.random.Random

class CoreTest {
    private val zone = ZoneId.of("America/Chicago")
    private fun t(s: String) = LocalDateTime.parse(s).atZone(zone).toInstant().toEpochMilli()
    private fun alarm(h: Int, m: Int, days: Set<Int> = emptySet(), anchor: Long = 0) =
        Alarm(id = newId(), hour = h, minute = m, days = days, anchor = anchor)

    // ---------- next occurrence ----------

    @Test fun oneShotLaterToday() {
        assertEquals(t("2026-12-07T06:00"), Schedule.nextOccurrence(alarm(6, 0), t("2026-12-07T05:00"), zone))
    }

    @Test fun oneShotRollsToTomorrow() {
        assertEquals(t("2026-12-08T06:00"), Schedule.nextOccurrence(alarm(6, 0), t("2026-12-07T06:00"), zone))
    }

    @Test fun weekdaysSkipWeekend() {
        // 2026-12-11 is a Friday. After Friday 06:00, next weekday 06:00 is Monday the 14th.
        val a = alarm(6, 0, setOf(1, 2, 3, 4, 5))
        assertEquals(t("2026-12-14T06:00"), Schedule.nextOccurrence(a, t("2026-12-11T06:00"), zone))
    }

    @Test fun springForwardGapMovesLater() {
        // 2027-03-14 02:30 doesn't exist in Chicago; java.time moves it to 03:30.
        val at = Schedule.nextOccurrence(alarm(2, 30), t("2027-03-14T00:00"), zone)
        assertEquals(t("2027-03-14T03:30"), at)
    }

    @Test fun fallBackRingsOnce() {
        // 2026-11-01 01:30 happens twice; we ring at the first one, then tomorrow.
        val first = Schedule.nextOccurrence(alarm(1, 30, (1..7).toSet()), t("2026-11-01T00:00"), zone)
        val second = Schedule.nextOccurrence(alarm(1, 30, (1..7).toSet()), first, zone)
        assertEquals(t("2026-11-02T01:30"), second)
    }

    // ---------- events, due, markDone ----------

    @Test fun dueAndMarkDoneRepeating() {
        val a = alarm(6, 0, (1..7).toSet(), anchor = t("2026-12-07T00:00"))
        var s = AppState(alarms = listOf(a))
        val due = Schedule.due(s, t("2026-12-07T06:00"), zone)
        assertEquals(1, due.size)
        s = Schedule.markDone(s, due)
        assertTrue(s.alarms[0].enabled)
        assertEquals(t("2026-12-08T06:00"), Schedule.events(s, zone).first().at)
    }

    @Test fun oneShotDisablesAfterRinging() {
        val a = alarm(6, 0, anchor = t("2026-12-07T00:00"))
        val s = Schedule.markDone(AppState(alarms = listOf(a)), Schedule.due(AppState(alarms = listOf(a)), t("2026-12-07T06:00"), zone))
        assertFalse(s.alarms[0].enabled)
    }

    @Test fun lateWithinWindowStillDue_olderIsStale() {
        val a = alarm(6, 0, anchor = t("2026-12-07T00:00"))
        val s = AppState(alarms = listOf(a))
        assertEquals(1, Schedule.due(s, t("2026-12-07T06:09"), zone).size)
        assertEquals(0, Schedule.due(s, t("2026-12-07T06:11"), zone).size)
        assertEquals(1, Schedule.stale(s, t("2026-12-07T06:11"), zone).size)
    }

    @Test fun snoozeIsAnEventAndIsRemoved() {
        val sn = Snooze(newId(), null, t("2026-12-07T06:05"))
        var s = AppState(snoozes = listOf(sn))
        val due = Schedule.due(s, t("2026-12-07T06:05"), zone)
        assertEquals(1, due.size)
        s = Schedule.markDone(s, due)
        assertTrue(s.snoozes.isEmpty())
    }

    @Test fun skipThenUndo() {
        val now = t("2026-12-07T04:00")
        val a = alarm(6, 0, (1..7).toSet(), anchor = now)
        var s = AppState(alarms = listOf(a))
        val e = Schedule.upcoming(s, now, zone, 3).single()
        s = Schedule.skip(s, e)
        assertTrue(Schedule.upcoming(s, now, zone, 3).isEmpty())
        s = Schedule.undoSkip(s, e, a, null, now)
        assertEquals(e.at, Schedule.upcoming(s, now, zone, 3).single().at)
    }

    @Test fun upcomingWindow() {
        val now = t("2026-12-07T04:00")
        val s = AppState(alarms = listOf(alarm(5, 0, anchor = now), alarm(7, 30, anchor = now)))
        assertEquals(1, Schedule.upcoming(s, now, zone, 3).size)
    }

    // ---------- picker ----------

    private fun sound(id: String, src: SoundSource = SoundSource.IMPORTED) = Sound(id, id, src, id)

    @Test fun weightsChangeOdds() {
        val st = AppState(
            sounds = listOf(sound("a"), sound("b")),
            pools = listOf(Pool("p", "p", listOf(PoolEntry("a", 3), PoolEntry("b", 1)))),
        )
        val c = Picker.poolCandidates(st, "p")
        val rnd = Random(42)
        val counts = mutableMapOf<String, Int>()
        repeat(40_000) { counts.merge(Picker.pick(c, null, rnd)!!.sound.id, 1, Int::plus) }
        val ratio = counts["a"]!!.toDouble() / counts["b"]!!
        assertTrue("ratio was $ratio", ratio in 2.8..3.2)
    }

    @Test fun neverRepeatsLastWhenThereIsAChoice() {
        val st = AppState(sounds = listOf(sound("a"), sound("b")))
        val c = Picker.poolCandidates(st, Pools.ALL)
        repeat(200) { assertNotEquals("a", Picker.pick(c, "a")!!.sound.id) }
    }

    @Test fun singleSoundCanRepeat() {
        val st = AppState(sounds = listOf(sound("a")))
        assertEquals("a", Picker.pick(Picker.poolCandidates(st, Pools.ALL), "a")!!.sound.id)
    }

    @Test fun unplayableAndMissingAreSkipped() {
        val st = AppState(
            sounds = listOf(sound("a").copy(playable = false)),
            pools = listOf(Pool("p", "p", listOf(PoolEntry("a"), PoolEntry("gone")))),
        )
        assertNull(Picker.pick(Picker.poolCandidates(st, "p"), null))
    }

    @Test fun systemPoolAndAllToggle() {
        val st = AppState(sounds = listOf(sound("a"), sound("s", SoundSource.SYSTEM)))
        assertEquals(2, Picker.allSounds(st).size)
        assertEquals(1, Picker.systemSounds(st).size)
        assertEquals(1, Picker.allSounds(st.copy(settings = Settings(includeSystemInAll = false))).size)
    }

    @Test fun gainSplit() {
        assertEquals(0.5f to 0, Picker.gainSplit(50))
        assertEquals(1f to 0, Picker.gainSplit(100))
        assertEquals(1f to 602, Picker.gainSplit(200))
    }

    // ---------- bulk ----------

    @Test fun bulkInclusiveRange() {
        val ts = Bulk.times(5 * 60, 8 * 60, 15)
        assertEquals(13, ts.size)
        assertEquals(300, ts.first()); assertEquals(480, ts.last())
    }

    @Test fun bulkAcrossMidnight() {
        assertEquals(listOf(23 * 60 + 30, 23 * 60 + 50, 10, 30), Bulk.times(23 * 60 + 30, 30, 20))
    }

    @Test(expected = IllegalArgumentException::class) fun bulkLimit() {
        Bulk.times(0, 1439, 1)
    }

    @Test fun bulkAlarmsAreIndependent() {
        val list = Bulk.create(300, 330, 15, emptySet(), "x", SoundChoice.FromPool(Pools.ALL), null, 0)
        assertEquals(3, list.map { it.id }.toSet().size)
    }

    // ---------- volume ----------

    @Test fun volumeTargets() {
        val s = Settings(lockVolume = true, lockPercent = 70)
        assertEquals(70, Volume.targetPercent(alarm(6, 0), s))
        assertEquals(30, Volume.targetPercent(alarm(6, 0).copy(volumeOverride = 30), s))
        assertNull(Volume.targetPercent(alarm(6, 0), s.copy(lockVolume = false)))
        assertEquals(30, Volume.targetPercent(alarm(6, 0).copy(volumeOverride = 30), s.copy(lockVolume = false)))
    }

    @Test fun volumeSteps() {
        assertEquals(1, Volume.percentToIndex(0, 1, 7))   // can't go below the phone's minimum
        assertEquals(7, Volume.percentToIndex(100, 1, 7))
        assertEquals(6, Volume.percentToIndex(80, 1, 7))
    }

    // ---------- storage format ----------

    @Test fun jsonRoundTripAndForwardCompatible() {
        val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
        val st = AppState(
            alarms = listOf(alarm(6, 0).copy(sound = SoundChoice.One("a"))),
            pools = listOf(Pool("p", "p", listOf(PoolEntry("a", 2, 150)))),
        )
        val text = json.encodeToString(AppState.serializer(), st)
        assertEquals(st, json.decodeFromString(AppState.serializer(), text))
        // A newer app version may add fields; an older one must still load the file.
        val withExtra = text.replaceFirst("{", "{\"someFutureField\":1,")
        assertEquals(st, json.decodeFromString(AppState.serializer(), withExtra))
    }

    @Test fun untilText() {
        assertEquals("in 1 h 30 min", Schedule.untilText(90 * 60_000L, 0))
        assertEquals("in 5 min", Schedule.untilText(5 * 60_000L, 0))
    }

    @Test fun skipWindowAndUndo() {
        val now = t("2026-12-07T05:00")
        val daily = (1..7).toSet()
        val st = AppState(
            alarms = listOf(alarm(5, 15, daily, now), alarm(5, 30, anchor = now), alarm(9, 0, daily, now)),
            snoozes = listOf(Snooze("z", null, t("2026-12-07T05:05"))),
        )
        val (skipped, undo) = Schedule.skipWindow(st, now, zone, 3)
        assertTrue(Schedule.upcoming(skipped, now, zone, 3).isEmpty())
        assertFalse(skipped.alarms[1].enabled)               // one-time alarm turned off
        assertTrue(skipped.alarms[2].enabled)                // 9:00 is outside the window
        assertEquals(Schedule.upcoming(st, now, zone, 3), Schedule.upcoming(Schedule.undoSkipWindow(skipped, undo), now, zone, 3))
    }
}
