package com.cornetum.loopalarm.ui

import android.content.Context
import android.media.AudioManager
import android.media.audiofx.LoudnessEnhancer
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import com.cornetum.loopalarm.R
import com.cornetum.loopalarm.core.Picker
import com.cornetum.loopalarm.core.Sound
import com.cornetum.loopalarm.system.SoundUris
import kotlinx.coroutines.delay

/** One shared preview player per screen. Plays at media volume, with the same gain the alarm would use. */
@androidx.annotation.OptIn(markerClass = [UnstableApi::class])  // setAudioSessionId; see RingService.play
class PreviewPlayer(private val context: Context) {
    private val audio = context.getSystemService(AudioManager::class.java)
    private val session = audio.generateAudioSessionId()
    private var boost: LoudnessEnhancer? = null

    var soundId by mutableStateOf<String?>(null); private set
    var playing by mutableStateOf(false); private set
    var position by mutableLongStateOf(0L); private set
    var duration by mutableLongStateOf(0L); private set
    var error by mutableStateOf<String?>(null); private set


    private val exo: ExoPlayer = ExoPlayer.Builder(context)
        .setAudioAttributes(AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MUSIC).build(), true)
        .build().apply {
            setAudioSessionId(session)
            addListener(object : Player.Listener {
                override fun onIsPlayingChanged(isPlaying: Boolean) { this@PreviewPlayer.playing = isPlaying }
                override fun onPlaybackStateChanged(state: Int) {
                    if (state == Player.STATE_READY) this@PreviewPlayer.duration = this@apply.duration.coerceAtLeast(0)
                    if (state == Player.STATE_ENDED) { this@PreviewPlayer.playing = false; seekTo(0); pause() }
                }
                override fun onPlayerError(error: PlaybackException) { this@PreviewPlayer.error = "Can't play this file"; this@PreviewPlayer.playing = false }
            })
        }

    fun toggle(sound: Sound, gainPct: Int) {
        if (soundId == sound.id) {
            if (exo.isPlaying) exo.pause() else exo.play()
            applyGain(gainPct)
            return
        }
        error = null
        val uri = SoundUris.uriFor(context, sound)
        soundId = sound.id
        position = 0; duration = sound.durationMs
        if (uri == null) { error = "File can't be opened"; exo.stop(); return }
        exo.setMediaItem(MediaItem.fromUri(uri))
        exo.prepare()
        applyGain(gainPct)
        exo.play()
    }

    fun applyGain(gainPct: Int) {
        val (vol, mb) = Picker.gainSplit(gainPct)
        exo.volume = vol
        if (mb > 0) {
            if (boost == null) boost = try { LoudnessEnhancer(session) } catch (e: Exception) { null }
            boost?.setTargetGain(mb); boost?.enabled = true
        } else boost?.enabled = false
    }

    fun seek(ms: Long) { exo.seekTo(ms); position = ms }
    fun stop() { exo.stop(); soundId = null; playing = false }
    fun poll() { position = exo.currentPosition }
    fun release() { boost?.release(); exo.release() }
}

@Composable
fun rememberPreviewPlayer(): PreviewPlayer {
    val ctx = LocalContext.current
    val p = remember { PreviewPlayer(ctx) }
    DisposableEffect(p) { onDispose { p.release() } }
    LaunchedEffect(p.playing) { while (p.playing) { p.poll(); delay(200) } }
    return p
}

/** Play/pause button only, for compact rows. */
@Composable
fun PlayButton(player: PreviewPlayer, sound: Sound, gainPct: Int) {
    val active = player.soundId == sound.id && player.playing
    FilledTonalIconButton({ player.toggle(sound, gainPct) }) {
        if (active) Icon(painterResource(R.drawable.ic_pause), "Pause") else Icon(Icons.Default.PlayArrow, "Play")
    }
}

/** Play button plus a scrub bar for the sound that is loaded. */
@Composable
fun PlayerControls(player: PreviewPlayer, sound: Sound, gainPct: Int) {
    val loaded = player.soundId == sound.id
    Column(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            PlayButton(player, sound, gainPct)
            val dur = if (loaded && player.duration > 0) player.duration else sound.durationMs
            val pos = if (loaded) player.position else 0L
            Slider(
                value = if (dur > 0) (pos.toFloat() / dur).coerceIn(0f, 1f) else 0f,
                onValueChange = { if (!loaded) player.toggle(sound, gainPct); player.seek((it * dur).toLong()) },
                modifier = Modifier.weight(1f),
            )
            Text("${formatDuration(pos, zeroAsDash = false)} / ${formatDuration(dur)}", style = MaterialTheme.typography.labelSmall)
        }
        if (loaded) player.error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
    }
}
