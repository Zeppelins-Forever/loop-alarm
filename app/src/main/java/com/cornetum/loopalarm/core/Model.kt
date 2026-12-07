package com.cornetum.loopalarm.core

// Everything in the `core` package is plain Kotlin: no android.* imports.
// That keeps it unit-testable on a PC (app/src/test) and portable if it ever needs to be.

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** Where a sound's audio comes from. */
@Serializable
enum class SoundSource {
    /** Shipped inside the APK. Always playable, even before the phone's first unlock. */
    BUILTIN,
    /** Copied into the app's own storage. Survives the original file being moved or deleted. */
    IMPORTED,
    /** A reference to a file elsewhere on the phone. Uses no extra space but can go missing. */
    LINKED,
    /** One of the phone's own ringtones, referenced in place. */
    SYSTEM,
}

@Serializable
data class Sound(
    val id: String,
    val name: String,
    val source: SoundSource,
    /** IMPORTED: file name inside the app's sounds folder. LINKED/SYSTEM: content URI. BUILTIN: resource name. */
    val location: String,
    val durationMs: Long = 0,
    val mimeType: String = "",
    val sizeBytes: Long = 0,
    /** Default loudness for this sound, 0..200 %. Pool entries can override it. */
    val gainPct: Int = 100,
    /** false if the import check found no decoder for this file. null = not checked. */
    val playable: Boolean? = null,
    val addedAt: Long = 0,
)

/**
 * One line in a pool. The same sound can appear on several lines, or one line can carry a
 * weight above 1: both raise its chance without copying any audio.
 */
@Serializable
data class PoolEntry(
    val soundId: String,
    val weight: Int = 1,
    val gainPct: Int = 100,
)

@Serializable
data class Pool(
    val id: String,
    val name: String,
    val entries: List<PoolEntry> = emptyList(),
)

/** What an alarm plays. */
@Serializable
sealed interface SoundChoice {
    @Serializable
    @SerialName("one")
    data class One(val soundId: String) : SoundChoice

    @Serializable
    @SerialName("pool")
    data class FromPool(val poolId: String) : SoundChoice
}

@Serializable
data class Alarm(
    val id: String,
    val hour: Int,
    val minute: Int,
    /** ISO day numbers 1 = Monday .. 7 = Sunday. Empty = rings once. */
    val days: Set<Int> = emptySet(),
    val enabled: Boolean = true,
    val label: String = "",
    val sound: SoundChoice = SoundChoice.FromPool(Pools.ALL),
    /** Alarm volume in % for this alarm. null = follow the app-wide locked volume. */
    val volumeOverride: Int? = null,
    /**
     * Occurrences at or before this instant (epoch ms) are finished: rung, skipped or missed.
     * The next ring is the first occurrence strictly after it. Set to "now" whenever the
     * alarm is created, enabled or its time changes.
     */
    val anchor: Long = 0,
    val createdAt: Long = 0,
) {
    val repeats: Boolean get() = days.isNotEmpty()
}

/** A one-off ring: a snooze, or the test alarm (alarmId == null). */
@Serializable
data class Snooze(
    val id: String,
    val alarmId: String?,
    val at: Long,
)

@Serializable
enum class TimeoutAction { DISMISS, SNOOZE }

@Serializable
data class Settings(
    /** When on, the app sets the phone's alarm volume to [lockPercent] before and while alarms ring. */
    val lockVolume: Boolean = true,
    val lockPercent: Int = 80,
    val snoozeMinutes: Int = 5,
    /** Stop ringing after this many minutes. 0 = never. */
    val autoSilenceMinutes: Int = 5,
    val autoSilenceAction: TimeoutAction = TimeoutAction.DISMISS,
    val vibrate: Boolean = true,
    /** Show notifications for alarms this many hours ahead. 0 = off. */
    val upcomingHours: Int = 3,
    val importCapEnabled: Boolean = true,
    val importCapMb: Int = 20,
    val includeSystemInAll: Boolean = true,
)

@Serializable
data class AppState(
    val version: Int = 1,
    val alarms: List<Alarm> = emptyList(),
    val sounds: List<Sound> = emptyList(),
    val pools: List<Pool> = emptyList(),
    val snoozes: List<Snooze> = emptyList(),
    val settings: Settings = Settings(),
    val lastPlayedSoundId: String? = null,
) {
    fun alarm(id: String?) = alarms.firstOrNull { it.id == id }
    fun sound(id: String?) = sounds.firstOrNull { it.id == id }
    fun pool(id: String?) = pools.firstOrNull { it.id == id }
}

object Pools {
    /** Built-in pools. They are computed from the library, never stored. */
    const val ALL = "all"
    const val SYSTEM = "system"
    fun isVirtual(id: String) = id == ALL || id == SYSTEM
}

/** Short random id. Collisions are not a practical concern at this scale. */
fun newId(): String = java.util.UUID.randomUUID().toString().substring(0, 12)
