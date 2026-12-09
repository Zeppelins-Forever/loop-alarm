package com.cornetum.loopalarm.system

import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.AudioAttributes as PlatformAudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.Ringtone
import android.media.RingtoneManager
import android.media.audiofx.LoudnessEnhancer
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.os.VibrationAttributes
import android.os.VibrationEffect
import android.os.VibratorManager
import android.util.Log
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import com.cornetum.loopalarm.core.Picker
import com.cornetum.loopalarm.core.Pools
import com.cornetum.loopalarm.core.Snooze
import com.cornetum.loopalarm.core.Sound
import com.cornetum.loopalarm.core.SoundChoice
import com.cornetum.loopalarm.core.TimeoutAction
import com.cornetum.loopalarm.core.Volume
import com.cornetum.loopalarm.core.newId
import com.cornetum.loopalarm.data.BuiltinSounds
import com.cornetum.loopalarm.data.Store
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Plays a ringing alarm. Runs as a foreground service (type systemExempted, which Android
 * reserves for alarm apps holding the exact-alarm permission) so it keeps running with the
 * screen off and is allowed to play audio and change the volume on Android 17+.
 *
 * Safety nets, in order: chosen sound → built-in sound → phone's default alarm tone, with
 * vibration running alongside regardless. A sound that hasn't started within a few seconds is
 * treated as failed.
 */
class RingService : Service() {

    /** What the ring screen shows. null when nothing is ringing. */
    data class RingInfo(
        val alarmId: String?,
        val title: String,
        val soundName: String,
        val startedAt: Long,
        val autoSilenceAt: Long?,
        val snoozeMinutes: Int,
        val volumeUnlocked: Boolean,
        val volumeIndex: Int,
        val volumeMin: Int,
        val volumeMax: Int,
        val usingFallback: Boolean,
    )

    private val handler = Handler(Looper.getMainLooper())
    private lateinit var audio: AudioManager

    private var player: ExoPlayer? = null
    private var loudness: LoudnessEnhancer? = null
    private var systemTone: Ringtone? = null
    private var focus: AudioFocusRequest? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private var vibrating = false

    private var alarmId: String? = null
    private var targetIndex: Int? = null
    private var fallbackLevel = 0   // 0 = chosen sound, 1 = built-in, 2 = phone default tone

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        audio = getSystemService(AudioManager::class.java)
        instance = this
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // Every startForegroundService() must be answered with startForeground() quickly.
        goForeground("Alarm", "Ringing")
        if (intent?.action == ACTION_RING) {
            beginRing(intent.getStringExtra(EXTRA_ALARM_ID))
        } else if (_state.value == null) {
            stopSelf()
        }
        // If Android kills the service mid-ring, it restarts it with the same intent.
        return START_REDELIVER_INTENT
    }

    override fun onDestroy() {
        stopAudio()
        handler.removeCallbacksAndMessages(null)
        wakeLock?.let { if (it.isHeld) it.release() }
        _state.value = null
        if (instance === this) instance = null
        super.onDestroy()
    }

    private fun goForeground(title: String, text: String) {
        val n = Notifications.ringing(this, title, text)
        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(Notifications.ID_RINGING, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SYSTEM_EXEMPTED)
        } else {
            startForeground(Notifications.ID_RINGING, n)
        }
    }

    // ------------------------------------------------------------------ ringing

    private fun beginRing(id: String?) {
        // A new alarm replaces whatever is ringing now.
        if (_state.value != null) stopAudio()
        handler.removeCallbacksAndMessages(null)

        val st = Store.get(this)
        val alarm = st.alarm(id)
        val settings = st.settings
        alarmId = id
        fallbackLevel = 0

        val title = when {
            id == null -> "Test alarm"
            alarm == null -> "Alarm"
            alarm.label.isNotBlank() -> alarm.label
            else -> "Alarm"
        }

        val autoSilenceMs = settings.autoSilenceMinutes * 60_000L
        acquireWakeLock(if (autoSilenceMs > 0) autoSilenceMs + 60_000 else 60 * 60_000L)

        // Volume: lock it before the first sample plays.
        val range = VolumeGuard.range(this)
        targetIndex = Volume.targetPercent(alarm, settings)?.let { Volume.percentToIndex(it, range.min, range.max) }
        targetIndex?.let { VolumeGuard.set(this, it) }

        // Pick a sound (never the same as last time when there's a choice).
        val choice = if (id == null) SoundChoice.FromPool(Pools.ALL) else alarm?.sound ?: SoundChoice.FromPool(Pools.ALL)
        val pick = Picker.pick(Picker.candidates(st, choice), st.lastPlayedSoundId)
        val sound = pick?.sound ?: BuiltinSounds.all.first()
        val gain = pick?.gainPct ?: 100

        requestFocus()
        play(sound, gain)
        if (settings.vibrate) startVibration()

        val now = System.currentTimeMillis()
        _state.value = RingInfo(
            alarmId = id, title = title, soundName = sound.name, startedAt = now,
            autoSilenceAt = if (autoSilenceMs > 0) now + autoSilenceMs else null,
            snoozeMinutes = settings.snoozeMinutes, volumeUnlocked = false,
            volumeIndex = VolumeGuard.current(this), volumeMin = range.min, volumeMax = range.max,
            usingFallback = fallbackLevel > 0,
        )
        goForeground(title, Notifications.time(this, now) + " · " + sound.name)
        if (sound.id != st.lastPlayedSoundId) Store.updateQuietly(this) { it.copy(lastPlayedSoundId = sound.id) }

        handler.post(tick)
    }

    /** Runs once a second while ringing: re-asserts the locked volume and handles auto-silence. */
    private val tick = object : Runnable {
        override fun run() {
            val info = _state.value ?: return
            val target = targetIndex
            if (!info.volumeUnlocked && target != null && VolumeGuard.current(this@RingService) != target) {
                VolumeGuard.set(this@RingService, target)
            }
            val cur = VolumeGuard.current(this@RingService)
            if (cur != info.volumeIndex) _state.value = info.copy(volumeIndex = cur)

            if (info.autoSilenceAt != null && System.currentTimeMillis() >= info.autoSilenceAt) {
                val action = Store.get(this@RingService).settings.autoSilenceAction
                if (action == TimeoutAction.SNOOZE) snooze(null) else dismiss()
                return
            }
            handler.postDelayed(this, 1_000)
        }
    }

    // setAudioSessionId is marked "unstable" in Media3 (it may change between versions). It is
    // needed so LoudnessEnhancer can boost above 100%. If a Media3 upgrade breaks it, see BUILDING.md.
    @androidx.annotation.OptIn(markerClass = [UnstableApi::class])
    private fun play(sound: Sound, gainPct: Int) {
        val uri = SoundUris.uriFor(this, sound)
        if (uri == null) { Log.w(TAG, "can't open ${sound.name}"); fallback(); return }
        try {
            val sessionId = audio.generateAudioSessionId()
            val p = ExoPlayer.Builder(this)
                .setAudioAttributes(
                    AudioAttributes.Builder().setUsage(C.USAGE_ALARM).setContentType(C.AUDIO_CONTENT_TYPE_SONIFICATION).build(),
                    /* handleAudioFocus = */ false,
                )
                .setWakeMode(C.WAKE_MODE_LOCAL)
                .build()
            p.setAudioSessionId(sessionId)
            val (vol, boostMb) = Picker.gainSplit(gainPct)
            p.volume = vol
            if (boostMb > 0) {
                loudness = try { LoudnessEnhancer(sessionId).apply { setTargetGain(boostMb); enabled = true } } catch (e: Exception) { null }
            }
            p.repeatMode = Player.REPEAT_MODE_ONE
            p.addListener(object : Player.Listener {
                override fun onPlayerError(error: PlaybackException) {
                    Log.w(TAG, "playback failed: ${sound.name}", error)
                    // Don't release the player from inside its own callback.
                    handler.post { if (player === p) fallback() }
                }
            })
            p.setMediaItem(MediaItem.fromUri(uri))
            p.prepare()
            p.play()
            player = p
            // If nothing is actually playing after 4 s (bad file, stuck decoder), fall back.
            val level = fallbackLevel
            handler.postDelayed({ if (fallbackLevel == level && player?.isPlaying != true && _state.value != null) fallback() }, 4_000)
        } catch (e: Exception) {
            Log.w(TAG, "player setup failed", e)
            fallback()
        }
    }

    private fun fallback() {
        releasePlayer()
        fallbackLevel++
        _state.value = _state.value?.copy(usingFallback = true)
        if (fallbackLevel == 1) {
            play(BuiltinSounds.all.first(), 100)
        } else if (fallbackLevel == 2) {
            try {
                val uri = RingtoneManager.getActualDefaultRingtoneUri(this, RingtoneManager.TYPE_ALARM)
                    ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
                systemTone = RingtoneManager.getRingtone(this, uri)?.apply {
                    audioAttributes = PlatformAudioAttributes.Builder()
                        .setUsage(PlatformAudioAttributes.USAGE_ALARM)
                        .setContentType(PlatformAudioAttributes.CONTENT_TYPE_SONIFICATION).build()
                    isLooping = true
                    play()
                }
            } catch (e: Exception) {
                Log.e(TAG, "even the default tone failed; vibration only", e)
            }
        }
    }

    private fun requestFocus() {
        val req = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
            .setAudioAttributes(PlatformAudioAttributes.Builder().setUsage(PlatformAudioAttributes.USAGE_ALARM).build())
            .build()
        focus = req
        audio.requestAudioFocus(req)  // result ignored: an alarm plays regardless
    }

    private fun startVibration() {
        val vib = getSystemService(VibratorManager::class.java)?.defaultVibrator ?: return
        if (!vib.hasVibrator()) return
        val effect = VibrationEffect.createWaveform(longArrayOf(0, 700, 500), 0)
        if (Build.VERSION.SDK_INT >= 33) {
            vib.vibrate(effect, VibrationAttributes.createForUsage(VibrationAttributes.USAGE_ALARM))
        } else {
            @Suppress("DEPRECATION")
            vib.vibrate(effect, PlatformAudioAttributes.Builder().setUsage(PlatformAudioAttributes.USAGE_ALARM).build())
        }
        vibrating = true
    }

    private fun releasePlayer() {
        player?.release(); player = null
        loudness?.release(); loudness = null
    }

    private fun stopAudio() {
        releasePlayer()
        systemTone?.stop(); systemTone = null
        if (vibrating) { getSystemService(VibratorManager::class.java)?.defaultVibrator?.cancel(); vibrating = false }
        focus?.let { audio.abandonAudioFocusRequest(it) }; focus = null
    }

    private fun acquireWakeLock(timeoutMs: Long) {
        wakeLock?.let { if (it.isHeld) it.release() }
        wakeLock = getSystemService(PowerManager::class.java)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "LoopAlarm:ring")
            .apply { acquire(timeoutMs) }
    }

    private fun finish() {
        stopAudio()
        handler.removeCallbacksAndMessages(null)
        _state.value = null
        wakeLock?.let { if (it.isHeld) it.release() }
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
        Scheduler.sync(this)
    }

    // ------------------------------------------------------------------ controls (ring screen, notification)

    fun dismiss() = finish()

    /** "I'm awake": stop this alarm and skip every alarm in the next few hours (with an Undo notification). */
    fun dismissAndSkipRest() {
        UpcomingNotifier.skipAll(this)
        finish()
    }

    /** Snoozes for [minutes], or the default snooze length when null. */
    fun snooze(minutes: Int?) {
        val m = minutes ?: Store.get(this).settings.snoozeMinutes
        val id = alarmId
        Store.updateQuietly(this) { it.copy(snoozes = it.snoozes + Snooze(newId(), id, System.currentTimeMillis() + m * 60_000L)) }
        finish()
    }

    /** "Unlock volume": stop enforcing the locked level for this ring; volume keys and slider now work. */
    fun unlockVolume() {
        _state.value = _state.value?.copy(volumeUnlocked = true)
    }

    fun setVolumeIndex(index: Int) {
        val info = _state.value ?: return
        if (!info.volumeUnlocked) return
        val i = index.coerceIn(info.volumeMin, info.volumeMax)
        VolumeGuard.set(this, i)
        _state.value = info.copy(volumeIndex = VolumeGuard.current(this))
    }

    fun stepVolume(delta: Int) {
        val info = _state.value ?: return
        setVolumeIndex(info.volumeIndex + delta)
    }

    companion object {
        private const val TAG = "LoopAlarm.Ring"
        const val ACTION_RING = "com.cornetum.loopalarm.RING"
        const val EXTRA_ALARM_ID = "alarmId"

        @Volatile var instance: RingService? = null
            private set

        private val _state = MutableStateFlow<RingInfo?>(null)
        val state: StateFlow<RingInfo?> = _state.asStateFlow()

        /** [alarmId] null = test alarm. */
        fun start(context: Context, alarmId: String?) {
            val i = Intent(context, RingService::class.java).setAction(ACTION_RING).putExtra(EXTRA_ALARM_ID, alarmId)
            context.startForegroundService(i)
        }
    }
}
