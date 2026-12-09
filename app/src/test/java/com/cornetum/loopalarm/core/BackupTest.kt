package com.cornetum.loopalarm.core

import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BackupTest {
    private val now = 1_000_000L
    private fun snd(id: String, src: SoundSource, name: String = id, dur: Long = 5_000) = Sound(id, name, src, "$id.mp3", dur)

    private val phoneA = AppState(
        sounds = listOf(
            Sound("builtin-classic", "Classic", SoundSource.BUILTIN, "builtin_classic"),
            snd("imp1", SoundSource.IMPORTED, "Foghorn"),
            snd("lnk1", SoundSource.LINKED, "Drums"),
            snd("sys-Argon.ogg", SoundSource.SYSTEM, "Argon"),
        ),
        pools = listOf(Pool("p1", "Mix", listOf(PoolEntry("imp1", 3), PoolEntry("lnk1"), PoolEntry("sys-Argon.ogg"), PoolEntry("builtin-classic")))),
        alarms = listOf(
            Alarm("a1", 6, 0, sound = SoundChoice.FromPool("p1")),
            Alarm("a2", 6, 15, sound = SoundChoice.One("imp1")),
            Alarm("a3", 6, 30, sound = SoundChoice.One("sys-Argon.ogg"), volumeOverride = 40),
        ),
        settings = Settings(lockPercent = 55),
    )
    private val everyAudio: (Sound) -> Boolean = { true }

    @Test fun builtinsNeverExported() {
        val f = Backup.build(phoneA, ExportKind.EVERYTHING, now, "x")
        assertTrue(f.sounds.none { it.source == SoundSource.BUILTIN })
        assertTrue(f.includesAudio && f.includesAlarms)
        assertFalse(Backup.build(phoneA, ExportKind.ALARMS, now, "x").includesAudio)
        assertTrue(Backup.build(phoneA, ExportKind.SOUNDS, now, "x").alarms.isEmpty())
    }

    @Test fun everythingOntoEmptyPhone() {
        val f = Backup.build(phoneA, ExportKind.EVERYTHING, now, "x")
        val empty = AppState(sounds = listOf(phoneA.sounds[0]))   // new phone: built-ins only, no Argon
        val p = Backup.merge(empty, f, Backup.Options(), everyAudio, now)
        assertEquals(listOf("imp1"), p.audioToCopy.map { it.id })
        assertEquals(3, p.report.alarmsAdded)
        assertEquals(listOf("Drums"), p.report.linkedNames)
        assertEquals(listOf("Argon"), p.report.missingNames)
        // Pool keeps the imported, linked and built-in lines; drops the missing phone sound.
        assertEquals(listOf("imp1", "lnk1", "builtin-classic"), p.state.pool("p1")!!.entries.map { it.soundId })
        // a3's phone sound is missing → All pool; its custom volume is kept.
        val a3 = p.state.alarm("a3")!!
        assertEquals(SoundChoice.FromPool(Pools.ALL), a3.sound)
        assertEquals(40, a3.volumeOverride)
        assertEquals(1, p.report.alarmsSwitchedToAll)
        assertTrue(p.state.alarms.all { it.anchor == now })
        assertEquals(Settings(), p.state.settings)   // settings untouched unless asked
    }

    @Test fun alarmsOnlyMatchesSoundsByName() {
        val f = Backup.build(phoneA, ExportKind.ALARMS, now, "x")
        // Phone B already has the foghorn (imported earlier, different id) and the same phone sound.
        val b = AppState(sounds = listOf(snd("other-id", SoundSource.IMPORTED, "foghorn", 5_400), snd("sys-Argon.ogg", SoundSource.SYSTEM, "Argon")))
        val p = Backup.merge(b, f, Backup.Options(), everyAudio, now)
        assertTrue(p.audioToCopy.isEmpty())   // no audio in an alarms-only file
        assertEquals(SoundChoice.One("other-id"), p.state.alarm("a2")!!.sound)
        assertEquals(SoundChoice.One("sys-Argon.ogg"), p.state.alarm("a3")!!.sound)
        assertEquals(0, p.report.alarmsSwitchedToAll)
    }

    @Test fun reImportIsIdempotent() {
        val f = Backup.build(phoneA, ExportKind.EVERYTHING, now, "x")
        val p = Backup.merge(phoneA, f, Backup.Options(), everyAudio, now)
        assertEquals(phoneA.alarms.size, p.state.alarms.size)
        assertEquals(phoneA.sounds.size, p.state.sounds.size)
        assertEquals(3, p.report.alarmsAlreadyHere)
        assertTrue(p.audioToCopy.isEmpty())
    }

    @Test fun replaceAndApplySettings() {
        val f = Backup.build(phoneA, ExportKind.ALARMS, now, "x")
        val b = AppState(alarms = listOf(Alarm("old", 9, 0)), snoozes = listOf(Snooze("s", "old", 5), Snooze("t", null, 6)))
        val p = Backup.merge(b, f, Backup.Options(replaceAlarms = true, applySettings = true), everyAudio, now)
        assertEquals(listOf("a1", "a2", "a3"), p.state.alarms.map { it.id })
        assertEquals(listOf("t"), p.state.snoozes.map { it.id })   // the old alarm's snooze is gone
        assertEquals(55, p.state.settings.lockPercent)
        assertEquals(1, p.report.alarmsRemoved)
    }

    @Test fun missingAudioEntryIsReportedNotCopied() {
        val f = Backup.build(phoneA, ExportKind.SOUNDS, now, "x")
        val p = Backup.merge(AppState(), f, Backup.Options(), { false }, now)
        assertTrue(p.audioToCopy.isEmpty())
        assertTrue("Foghorn" in p.report.missingNames)
    }

    @Test fun unsafeNamesRejected() {
        assertTrue(Backup.isSafeFileName("a1b2c3.mp3"))
        assertFalse(Backup.isSafeFileName("../state.json"))
        assertFalse(Backup.isSafeFileName("sub/x.mp3"))
        assertFalse(Backup.isSafeFileName(".."))
    }

    @Test fun fileFormatRoundTrips() {
        val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
        val f = Backup.build(phoneA, ExportKind.EVERYTHING, now, "0.2.0")
        assertEquals(f, json.decodeFromString(BackupFile.serializer(), json.encodeToString(BackupFile.serializer(), f)))
    }
}
