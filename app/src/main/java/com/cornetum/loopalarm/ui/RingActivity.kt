package com.cornetum.loopalarm.ui

import android.os.Bundle
import androidx.compose.animation.core.animate
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material3.Icon
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import kotlinx.coroutines.launch
import kotlin.math.roundToInt
import android.view.KeyEvent
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.cornetum.loopalarm.core.Schedule
import com.cornetum.loopalarm.data.Store
import com.cornetum.loopalarm.system.RingService
import com.cornetum.loopalarm.system.UpcomingNotifier
import java.time.ZoneId
import kotlinx.coroutines.delay
import java.util.Calendar

/**
 * The alarm screen. Appears over the lock screen (full-screen notification) and turns the
 * screen on. Volume keys are swallowed until "Unlock volume" is tapped, so a fumbled key
 * press can't silence the alarm.
 */
class RingActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setShowWhenLocked(true)
        setTurnScreenOn(true)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        enableEdgeToEdge()
        // Back does nothing while ringing: leaving the screen must be a deliberate Snooze/Dismiss.
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) { override fun handleOnBackPressed() {} })
        setContent { LoopAlarmTheme { RingRoute(onGone = ::finish) } }
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        if (keyCode == KeyEvent.KEYCODE_VOLUME_UP || keyCode == KeyEvent.KEYCODE_VOLUME_DOWN) {
            val info = RingService.state.value ?: return super.onKeyDown(keyCode, event)
            if (info.volumeUnlocked) RingService.instance?.stepVolume(if (keyCode == KeyEvent.KEYCODE_VOLUME_UP) 1 else -1)
            return true
        }
        return super.onKeyDown(keyCode, event)
    }
}

@Composable
private fun RingRoute(onGone: () -> Unit) {
    val info by RingService.state.collectAsStateWithLifecycle()
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) { while (true) { now = System.currentTimeMillis(); delay(1_000) } }
    LaunchedEffect(info == null) { if (info == null) { delay(300); if (RingService.state.value == null) onGone() } }
    val r = info ?: return
    val st by Store.state.collectAsStateWithLifecycle()
    val hours = UpcomingNotifier.skipHours(st)
    val skipRest = remember(st, now / 60_000) { Schedule.upcoming(st, now, ZoneId.systemDefault(), hours).size to hours }
    RingScreen(
        r, now,
        onSnooze = { RingService.instance?.snooze(it) },
        onDismiss = { RingService.instance?.dismiss() },
        onUnlock = { RingService.instance?.unlockVolume() },
        onVolume = { RingService.instance?.setVolumeIndex(it) },
        skipRest = skipRest,
        onSkipRest = { RingService.instance?.dismissAndSkipRest() },
    )
}

/** The alarm screen's layout. Takes plain values so it can be previewed and screenshot-tested. */
@Composable
internal fun RingScreen(
    r: RingService.RingInfo, now: Long,
    onSnooze: (Int) -> Unit, onDismiss: () -> Unit, onUnlock: () -> Unit, onVolume: (Int) -> Unit,
    /** (number of alarms coming up, hours) for the "skip the rest" button; count 0 hides it. */
    skipRest: Pair<Int, Int> = 0 to 3, onSkipRest: () -> Unit = {},
) {
    val ctx = LocalContext.current
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(Modifier.fillMaxSize().safeDrawingPadding().padding(20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Spacer(Modifier.height(32.dp))
            val cal = Calendar.getInstance().apply { timeInMillis = now }
            Text(formatTime(ctx, cal.get(Calendar.HOUR_OF_DAY), cal.get(Calendar.MINUTE)), fontSize = 72.sp, fontWeight = FontWeight.Light)
            Text(r.title, style = MaterialTheme.typography.headlineSmall, textAlign = TextAlign.Center)
            Text(r.soundName, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
            if (r.usingFallback) Text("Chosen sound couldn't play; using a backup sound.", color = Warn, style = MaterialTheme.typography.bodySmall)
            r.autoSilenceAt?.let {
                val left = ((it - now) / 1000).coerceAtLeast(0)
                Text("Stops by itself in ${left / 60}:${"%02d".format(left % 60)}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }

            Spacer(Modifier.weight(1f))

            // "I'm awake" sits in the empty middle, away from Snooze/Dismiss, and needs a full
            // slide to work, so a stray tap can't cancel the rest of the morning's alarms.
            if (skipRest.first > 0) {
                SlideToConfirm(
                    "I'm awake: slide to dismiss and skip the ${skipRest.first} alarm${if (skipRest.first == 1) "" else "s"} in the next ${skipRest.second} h",
                    onSkipRest,
                )
                Spacer(Modifier.weight(1f))
            }

            // Volume: hidden behind a small button so it isn't changed by accident.
            if (!r.volumeUnlocked) {
                TextButton(onUnlock) { Text("Unlock volume") }
            } else {
                Text("Volume step ${r.volumeIndex} of ${r.volumeMax} · volume keys work now", style = MaterialTheme.typography.bodySmall)
                Slider(
                    value = r.volumeIndex.toFloat(), onValueChange = { onVolume(Math.round(it)) },
                    valueRange = r.volumeMin.toFloat()..r.volumeMax.toFloat(), steps = (r.volumeMax - r.volumeMin - 1).coerceAtLeast(0),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            Spacer(Modifier.height(16.dp))

            FilledTonalButton(
                { onSnooze(r.snoozeMinutes) },
                Modifier.fillMaxWidth().height(88.dp), shape = RoundedCornerShape(24.dp),
            ) { Text("Snooze ${r.snoozeMinutes} min", fontSize = 24.sp) }
            Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for (m in listOf(1, 5, 10, 15, 30).filter { it != r.snoozeMinutes }.take(4)) {
                    FilledTonalButton(
                        { onSnooze(m) }, Modifier.weight(1f).height(52.dp),
                        // Narrow buttons: drop the default side padding so "15 min" fits on one centred line.
                        contentPadding = PaddingValues(horizontal = 2.dp),
                    ) { Text("$m min", maxLines = 1, softWrap = false, textAlign = TextAlign.Center) }
                }
            }
            Spacer(Modifier.height(8.dp))
            Button(
                onDismiss,
                Modifier.fillMaxWidth().height(110.dp), shape = RoundedCornerShape(28.dp),
                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary),
            ) { Text("Dismiss", fontSize = 30.sp, fontWeight = FontWeight.SemiBold) }
            Spacer(Modifier.height(12.dp))
        }
    }
}

/**
 * A track with a round handle that must be dragged (almost) all the way to the right before
 * [onConfirmed] runs. Taps do nothing; a short or slow drag springs back. Screen readers get a
 * plain "activate" action instead, which already needs a deliberate double-tap.
 */
@Composable
internal fun SlideToConfirm(text: String, onConfirmed: () -> Unit, modifier: Modifier = Modifier) {
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    val handle = 56.dp
    val inset = 4.dp
    var x by remember { mutableFloatStateOf(0f) }
    var done by remember { mutableStateOf(false) }
    BoxWithConstraints(
        modifier.fillMaxWidth().height(handle + inset * 2).clip(RoundedCornerShape(50))
            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .semantics(mergeDescendants = true) {
                contentDescription = text
                onClick(label = "Confirm") { if (!done) { done = true; onConfirmed() }; true }
            },
    ) {
        val maxX = with(density) { (maxWidth - handle - inset * 2).toPx() }.coerceAtLeast(1f)
        val progress = x / maxX
        Text(
            text, style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center, maxLines = 2,
            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = (1f - progress * 1.5f).coerceIn(0f, 1f)),
            modifier = Modifier.align(Alignment.Center).padding(start = handle + inset * 3, end = 16.dp),
        )
        Box(
            Modifier.align(Alignment.CenterStart)
                .offset { IntOffset(x.roundToInt() + with(density) { inset.roundToPx() }, 0) }
                .size(handle).clip(CircleShape).background(MaterialTheme.colorScheme.secondary)
                .testTag("slideHandle")
                .draggable(
                    orientation = Orientation.Horizontal,
                    enabled = !done,
                    state = rememberDraggableState { delta -> x = (x + delta).coerceIn(0f, maxX) },
                    onDragStopped = {
                        if (x >= maxX * 0.9f) {
                            done = true; x = maxX; onConfirmed()
                        } else scope.launch { animate(x, 0f) { v, _ -> x = v } }
                    },
                ),
            contentAlignment = Alignment.Center,
        ) {
            Icon(Icons.AutoMirrored.Filled.ArrowForward, null, tint = MaterialTheme.colorScheme.onSecondary)
        }
    }
}
