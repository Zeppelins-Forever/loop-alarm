package com.cornetum.loopalarm.core

import kotlinx.serialization.Serializable
import kotlin.math.abs

/**
 * Backup / transfer file contents. On disk this is `loopalarm.json` inside a .zip, next to a
 * `sounds/` folder holding imported audio files (when the export includes them).
 */
@Serializable
data class BackupFile(
    val format: Int = FORMAT,
    val app: String = APP,
    val appVersion: String = "",
    val createdAt: Long = 0,
    val includesAlarms: Boolean = false,
    val includesAudio: Boolean = false,
    val alarms: List<Alarm> = emptyList(),
    val pools: List<Pool> = emptyList(),
    /** Every non-built-in sound in the library (metadata only; audio files sit beside this file). */
    val sounds: List<Sound> = emptyList(),
    val settings: Settings? = null,
) {
    companion object {
        const val FORMAT = 1
        const val APP = "LoopAlarm"
    }
}

enum class ExportKind(val label: String, val description: String) {
    ALARMS("Alarms only", "Alarms, pools and settings. Small file. Sounds are matched by name on the other phone, so import the sounds there first (or use Everything)."),
    SOUNDS("Sounds only", "Imported audio files, links to other files, and pools. No alarms."),
    EVERYTHING("Everything", "Alarms, pools, settings and imported audio files in one file. Import this one file on the other phone and it's ready."),
}

object Backup {

    fun build(state: AppState, kind: ExportKind, now: Long, appVersion: String) = BackupFile(
        appVersion = appVersion,
        createdAt = now,
        includesAlarms = kind != ExportKind.SOUNDS,
        includesAudio = kind != ExportKind.ALARMS,
        alarms = if (kind != ExportKind.SOUNDS) state.alarms else emptyList(),
        pools = state.pools,
        sounds = state.sounds.filter { it.source != SoundSource.BUILTIN },
        settings = if (kind != ExportKind.SOUNDS) state.settings else null,
    )

    data class Options(
        val importAlarms: Boolean = true,
        /** Delete the current alarms first instead of adding to them. */
        val replaceAlarms: Boolean = false,
        val applySettings: Boolean = false,
    )

    data class Report(
        val alarmsAdded: Int = 0,
        val alarmsRemoved: Int = 0,
        val alarmsAlreadyHere: Int = 0,
        /** Alarms whose sound or pool wasn't available; they now use the "All sounds" pool. */
        val alarmsSwitchedToAll: Int = 0,
        val soundsAdded: Int = 0,
        val soundsAlreadyHere: Int = 0,
        /** Sounds found on this phone under the same name (and length). */
        val soundsMatchedByName: Int = 0,
        /** Linked files added as references: they work only if the same file exists on this phone. */
        val linkedNames: List<String> = emptyList(),
        /** Sounds that couldn't be found or included at all. */
        val missingNames: List<String> = emptyList(),
        val poolsAdded: Int = 0,
        val poolsAlreadyHere: Int = 0,
        val settingsApplied: Boolean = false,
    ) {
        fun lines(): List<String> = buildList {
            if (alarmsRemoved > 0) add("Removed $alarmsRemoved existing alarm(s).")
            if (alarmsAdded > 0) add("Added $alarmsAdded alarm(s).")
            if (alarmsAlreadyHere > 0) add("$alarmsAlreadyHere alarm(s) were already here and were skipped.")
            if (soundsAdded > 0) add("Added $soundsAdded sound(s).")
            if (soundsAlreadyHere > 0) add("$soundsAlreadyHere sound(s) were already here.")
            if (soundsMatchedByName > 0) add("$soundsMatchedByName sound(s) matched sounds already on this phone by name.")
            if (poolsAdded > 0) add("Added $poolsAdded pool(s).")
            if (poolsAlreadyHere > 0) add("$poolsAlreadyHere pool(s) were already here and were kept as they are.")
            if (settingsApplied) add("Settings were replaced with the file's settings.")
            if (linkedNames.isNotEmpty()) add("⚠ ${linkedNames.size} linked file(s) were added as links only: ${linkedNames.joinToString()}. They play only if that file exists on this phone; otherwise the alarm uses a built-in sound. Use “Re-link file” on the Sounds tab to point them at a file here.")
            if (missingNames.isNotEmpty()) add("⚠ ${missingNames.size} sound(s) aren't on this phone and weren't in the file: ${missingNames.joinToString()}.")
            if (alarmsSwitchedToAll > 0) add("⚠ $alarmsSwitchedToAll alarm(s) used a missing sound or pool and now use “All sounds”.")
            if (isEmpty()) add("Nothing new to import.")
        }
    }

    /** The merged state, plus which imported audio files must be copied out of the zip. */
    data class Plan(val state: AppState, val audioToCopy: List<Sound>, val report: Report)

    private fun sameSound(a: Sound, b: Sound) =
        a.name.equals(b.name, ignoreCase = true) &&
            (a.durationMs == 0L || b.durationMs == 0L || abs(a.durationMs - b.durationMs) <= 1_000)

    /**
     * Merges [file] into [current]. Pure: nothing is written; the caller copies [Plan.audioToCopy]
     * and then saves [Plan.state].
     *
     * Sounds are matched by id (same phone, or a previous import), then by name and length.
     * Imported audio in the file is added under its original id, so its pools and alarms keep
     * pointing at it. Things that can't be resolved fall back safely: missing pool lines are
     * dropped, and alarms switch to the "All sounds" pool.
     *
     * [audioInFile] says whether an imported sound's audio file is actually present in the zip.
     */
    fun merge(current: AppState, file: BackupFile, opts: Options, audioInFile: (Sound) -> Boolean, now: Long): Plan {
        var r = Report()
        val sounds = current.sounds.toMutableList()
        val audioToCopy = ArrayList<Sound>()
        val linked = ArrayList<String>()
        val missing = ArrayList<String>()
        val map = HashMap<String, String>()   // file sound id -> id on this phone

        for (s in file.sounds) {
            val byId = sounds.firstOrNull { it.id == s.id }
            if (byId != null) { map[s.id] = s.id; r = r.copy(soundsAlreadyHere = r.soundsAlreadyHere + 1); continue }
            val canCopy = s.source == SoundSource.IMPORTED && file.includesAudio && audioInFile(s)
            if (canCopy) {
                val added = s.copy(addedAt = now)
                sounds += added; audioToCopy += added; map[s.id] = s.id
                r = r.copy(soundsAdded = r.soundsAdded + 1)
                continue
            }
            val byName = sounds.firstOrNull { sameSound(it, s) }
            if (byName != null) { map[s.id] = byName.id; r = r.copy(soundsMatchedByName = r.soundsMatchedByName + 1); continue }
            if (s.source == SoundSource.LINKED) {
                sounds += s.copy(addedAt = now); map[s.id] = s.id; linked += s.name
                continue
            }
            // A phone sound from another model, or an imported sound without its audio.
            missing += s.name
        }

        val pools = current.pools.toMutableList()
        for (p in file.pools) {
            if (pools.any { it.id == p.id }) { r = r.copy(poolsAlreadyHere = r.poolsAlreadyHere + 1); continue }
            pools += p.copy(entries = p.entries.mapNotNull { e -> map[e.soundId]?.let { e.copy(soundId = it) } ?: soundIfHere(e, sounds) })
            r = r.copy(poolsAdded = r.poolsAdded + 1)
        }

        var alarms = current.alarms
        var snoozes = current.snoozes
        if (opts.importAlarms && file.includesAlarms) {
            if (opts.replaceAlarms) {
                r = r.copy(alarmsRemoved = alarms.size)
                alarms = emptyList(); snoozes = snoozes.filter { it.alarmId == null }
            }
            val added = ArrayList<Alarm>()
            for (a in file.alarms) {
                if (alarms.any { it.id == a.id }) { r = r.copy(alarmsAlreadyHere = r.alarmsAlreadyHere + 1); continue }
                val choice = when (val c = a.sound) {
                    is SoundChoice.One -> (map[c.soundId] ?: c.soundId.takeIf { id -> sounds.any { it.id == id } })?.let { SoundChoice.One(it) }
                    is SoundChoice.FromPool -> c.takeIf { Pools.isVirtual(it.poolId) || pools.any { p -> p.id == it.poolId } }
                }
                if (choice == null) r = r.copy(alarmsSwitchedToAll = r.alarmsSwitchedToAll + 1)
                // Imported alarms count from now: no surprise rings for times already past.
                added += a.copy(sound = choice ?: SoundChoice.FromPool(Pools.ALL), anchor = now)
            }
            alarms = alarms + added
            r = r.copy(alarmsAdded = added.size)
        }

        val settings = if (opts.applySettings && file.settings != null) file.settings else current.settings
        r = r.copy(linkedNames = linked, missingNames = missing, settingsApplied = settings !== current.settings)
        return Plan(current.copy(sounds = sounds, pools = pools, alarms = alarms, snoozes = snoozes, settings = settings), audioToCopy, r)
    }

    /** A pool line pointing at a sound that the file didn't describe but this phone has (e.g. built-in). */
    private fun soundIfHere(e: PoolEntry, sounds: List<Sound>) = e.takeIf { sounds.any { it.id == e.soundId } }

    /** File names inside the zip come from other phones: allow only plain names, never paths. */
    fun isSafeFileName(name: String) = name.matches(Regex("[A-Za-z0-9._-]{1,80}")) && name != "." && name != ".."
}
