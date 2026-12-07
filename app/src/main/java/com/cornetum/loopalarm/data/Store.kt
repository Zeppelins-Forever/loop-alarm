package com.cornetum.loopalarm.data

import android.content.Context
import android.util.AtomicFile
import android.util.Log
import com.cornetum.loopalarm.core.AppState
import com.cornetum.loopalarm.core.Sound
import com.cornetum.loopalarm.core.SoundSource
import com.cornetum.loopalarm.system.Scheduler
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.json.Json
import java.io.File

/**
 * The single source of truth: one JSON file, held in memory as [state].
 *
 * The file lives in *device-protected* storage, which Android unlocks at boot before the user
 * enters their PIN. That is what lets alarms ring after an overnight restart.
 * Writes go through AtomicFile, so a crash mid-write can never leave a half-written file.
 */
@android.annotation.SuppressLint("StaticFieldLeak")  // holds only the application's own (device-protected) context
object Store {
    private const val TAG = "LoopAlarm.Store"
    private const val FILE = "state.json"

    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true; prettyPrint = true }
    private val lock = Any()
    private val _state = MutableStateFlow(AppState())
    val state: StateFlow<AppState> = _state.asStateFlow()

    @Volatile private var storage: Context? = null

    /** Set if the state file could not be read and was set aside. Shown on the Setup screen. */
    @Volatile var loadProblem: String? = null
        private set

    fun init(context: Context) {
        if (storage != null) return
        synchronized(lock) {
            if (storage != null) return
            val dp = context.applicationContext.createDeviceProtectedStorageContext()
            storage = dp
            _state.value = ensureBuiltins(read(dp))
        }
    }

    /** Tests only: forget the loaded state so the next call re-reads from disk. */
    @androidx.annotation.VisibleForTesting
    fun resetForTests() = synchronized(lock) { storage = null; loadProblem = null; _state.value = AppState() }

    fun get(context: Context): AppState { init(context); return _state.value }

    /** Applies [change], saves, then re-syncs alarms and notifications with the OS. */
    fun update(context: Context, change: (AppState) -> AppState): AppState {
        val result = updateQuietly(context, change)
        Scheduler.sync(context.applicationContext)
        return result
    }

    /** Like [update] but without the re-sync. Only for code that is itself part of a sync. */
    fun updateQuietly(context: Context, change: (AppState) -> AppState): AppState {
        init(context)
        synchronized(lock) {
            val old = _state.value
            val new = change(old)
            if (new != old) {
                write(storage!!, new)
                _state.value = new
            }
            return new
        }
    }

    /** Folder holding imported audio files (also device-protected, so they play before first unlock). */
    fun soundsDir(context: Context): File {
        init(context)
        return File(storage!!.filesDir, "sounds").apply { mkdirs() }
    }

    private fun read(dp: Context): AppState {
        val file = AtomicFile(File(dp.filesDir, FILE))
        if (!file.baseFile.exists()) return AppState()
        return try {
            json.decodeFromString(AppState.serializer(), file.readFully().decodeToString())
        } catch (e: Exception) {
            // Never crash an alarm app over a bad file: keep a copy for diagnosis and start clean.
            Log.e(TAG, "state file unreadable", e)
            val aside = File(dp.filesDir, "state.broken-${System.currentTimeMillis()}.json")
            file.baseFile.copyTo(aside, overwrite = true)
            loadProblem = "Saved alarms could not be read and were reset. A copy was kept as ${aside.name}."
            AppState()
        }
    }

    private fun write(dp: Context, s: AppState) {
        val file = AtomicFile(File(dp.filesDir, FILE))
        val out = file.startWrite()
        try {
            out.write(json.encodeToString(AppState.serializer(), s).encodeToByteArray())
            file.finishWrite(out)
        } catch (e: Exception) {
            file.failWrite(out)
            throw e
        }
    }

    /** Makes sure the sounds shipped in the APK are in the library. */
    private fun ensureBuiltins(s: AppState): AppState {
        val missing = BuiltinSounds.all.filter { b -> s.sounds.none { it.id == b.id } }
        if (missing.isEmpty()) return s
        val next = s.copy(sounds = missing + s.sounds)
        storage?.let { write(it, next) }
        return next
    }
}

/** Sounds packaged in res/raw. The first one is the fallback that plays if anything else fails. */
object BuiltinSounds {
    const val FALLBACK_ID = "builtin-classic"

    val all = listOf(
        Sound(FALLBACK_ID, "Classic beeps (built-in)", SoundSource.BUILTIN, "builtin_classic", durationMs = 2000, mimeType = "audio/wav", sizeBytes = 88_244, playable = true),
        Sound("builtin-rising", "Rising chime (built-in)", SoundSource.BUILTIN, "builtin_rising", durationMs = 2400, mimeType = "audio/wav", sizeBytes = 105_882, playable = true),
        Sound("builtin-pulse", "Fast pulse (built-in)", SoundSource.BUILTIN, "builtin_pulse", durationMs = 1600, mimeType = "audio/wav", sizeBytes = 70_604, playable = true),
    )

    fun rawRes(location: String): Int = when (location) {
        "builtin_rising" -> com.cornetum.loopalarm.R.raw.builtin_rising
        "builtin_pulse" -> com.cornetum.loopalarm.R.raw.builtin_pulse
        else -> com.cornetum.loopalarm.R.raw.builtin_classic
    }
}
