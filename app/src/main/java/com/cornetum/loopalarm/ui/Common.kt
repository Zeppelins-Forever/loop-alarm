package com.cornetum.loopalarm.ui

import android.content.Context
import android.text.format.DateFormat
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.cornetum.loopalarm.core.AppState
import com.cornetum.loopalarm.core.Picker
import com.cornetum.loopalarm.core.Pools
import com.cornetum.loopalarm.core.Schedule
import com.cornetum.loopalarm.core.Sound
import com.cornetum.loopalarm.core.SoundChoice
import com.cornetum.loopalarm.core.SoundSource
import com.cornetum.loopalarm.core.Volume
import com.cornetum.loopalarm.system.VolumeGuard
import java.util.Calendar
import java.util.Locale

// ---------------------------------------------------------------- formatting

fun formatTime(context: Context, hour: Int, minute: Int): String {
    val cal = Calendar.getInstance().apply { set(Calendar.HOUR_OF_DAY, hour); set(Calendar.MINUTE, minute) }
    return DateFormat.getTimeFormat(context).format(cal.time)
}

fun formatDuration(ms: Long, zeroAsDash: Boolean = true): String {
    if (ms <= 0 && zeroAsDash) return "–:–"
    val s = (ms.coerceAtLeast(0) + 500) / 1000
    return if (s >= 3600) String.format(Locale.US, "%d:%02d:%02d", s / 3600, (s % 3600) / 60, s % 60)
    else String.format(Locale.US, "%d:%02d", s / 60, s % 60)
}

fun formatSize(bytes: Long): String = when {
    bytes <= 0 -> "–"
    bytes < 1024 * 1024 -> "${(bytes + 512) / 1024} KB"
    else -> String.format(Locale.US, "%.1f MB", bytes / 1048576.0)
}

fun shortFormat(mime: String): String =
    mime.substringAfter('/').substringAfter("x-").uppercase().replace("MPEG", "MP3").ifBlank { "?" }

fun poolName(st: AppState, poolId: String): String = when (poolId) {
    Pools.ALL -> "All sounds"
    Pools.SYSTEM -> "System built-in"
    else -> st.pool(poolId)?.name ?: "Missing pool"
}

fun choiceName(st: AppState, c: SoundChoice): String = when (c) {
    is SoundChoice.One -> st.sound(c.soundId)?.name ?: "Missing sound"
    is SoundChoice.FromPool -> "Pool: " + poolName(st, c.poolId)
}

fun sourceLabel(s: SoundSource) = when (s) {
    SoundSource.BUILTIN -> "BUILT-IN"
    SoundSource.IMPORTED -> "IN APP"
    SoundSource.LINKED -> "LINKED"
    SoundSource.SYSTEM -> "SYSTEM"
}

// ---------------------------------------------------------------- small pieces

@Composable
fun Badge(text: String, color: Color = MaterialTheme.colorScheme.primary) {
    Text(
        text, color = color, fontSize = 10.sp, fontWeight = FontWeight.Bold,
        modifier = Modifier.clip(RoundedCornerShape(4.dp)).background(color.copy(alpha = 0.15f)).padding(horizontal = 6.dp, vertical = 2.dp),
    )
}

@Composable
fun SourceBadge(s: SoundSource) = Badge(
    sourceLabel(s),
    when (s) {
        SoundSource.IMPORTED -> MaterialTheme.colorScheme.primary
        SoundSource.LINKED -> Warn
        SoundSource.SYSTEM -> MaterialTheme.colorScheme.secondary
        SoundSource.BUILTIN -> MaterialTheme.colorScheme.onSurfaceVariant
    },
)

@Composable
fun SectionTitle(text: String) {
    Text(text, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 20.dp, bottom = 6.dp))
}

@Composable
fun SwitchRow(title: String, checked: Boolean, subtitle: String? = null, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable { onChange(!checked) }.padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            if (subtitle != null) Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked, onChange)
    }
}

/**
 * A labelled integer slider. [onChange] fires once, when the finger lifts (so dragging doesn't
 * save to disk dozens of times); [onLive] fires continuously, e.g. to hear a gain change.
 */
@Composable
fun IntSlider(
    title: String, value: Int, range: IntRange, step: Int = 1, valueText: (Int) -> String = { "$it" },
    onLive: ((Int) -> Unit)? = null, onChange: (Int) -> Unit,
) {
    var v by remember(value) { mutableIntStateOf(value) }
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp)) {
        Row {
            Text(title, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
            Text(valueText(v), style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.primary)
        }
        val steps = ((range.last - range.first) / step - 1).coerceAtLeast(0)
        Slider(
            value = v.toFloat(),
            onValueChange = { v = (Math.round(it / step) * step).coerceIn(range.first, range.last); onLive?.invoke(v) },
            onValueChangeFinished = { if (v != value) onChange(v) },
            valueRange = range.first.toFloat()..range.last.toFloat(), steps = steps,
        )
    }
}

/** Alarm-volume slider that snaps to the phone's real volume steps. Stores a percentage. */
@Composable
fun VolumeStepSlider(percent: Int, onChange: (Int) -> Unit) {
    val ctx = LocalContext.current
    val r = remember { VolumeGuard.range(ctx) }
    var idx by remember(percent) { mutableIntStateOf(Volume.percentToIndex(percent, r.min, r.max)) }
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)) {
        Text("Step $idx of ${r.max} (${Volume.indexToPercent(idx, r.max)}%)", color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.bodyMedium)
        Slider(
            value = idx.toFloat(),
            onValueChange = { idx = Math.round(it) },
            onValueChangeFinished = { onChange(Volume.indexToPercent(idx, r.max)) },
            valueRange = r.min.toFloat()..r.max.toFloat(),
            steps = (r.max - r.min - 1).coerceAtLeast(0),
        )
    }
}

/** "Use app volume" vs a custom volume for one alarm. null = follow the app. */
@Composable
fun AlarmVolumeEditor(st: AppState, override: Int?, onChange: (Int?) -> Unit) {
    val ctx = LocalContext.current
    val r = remember { VolumeGuard.range(ctx) }
    val appText = if (st.settings.lockVolume) "App volume lock: " + Volume.describe(st.settings.lockPercent, r.min, r.max)
    else "App volume lock is off: the phone's alarm volume is used as is"
    SwitchRow("Custom volume for this alarm", override != null, if (override == null) appText else null) {
        onChange(if (it) st.settings.lockPercent else null)
    }
    if (override != null) VolumeStepSlider(override) { onChange(it) }
}

@Composable
fun DaysSelector(days: Set<Int>, onChange: (Set<Int>) -> Unit) {
    Column(Modifier.padding(horizontal = 16.dp, vertical = 6.dp)) {
        Row(horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
            for (d in 1..7) {
                val on = d in days
                Box(
                    Modifier.size(42.dp).clip(CircleShape)
                        .background(if (on) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainerHigh)
                        .clickable { onChange(if (on) days - d else days + d) },
                    contentAlignment = Alignment.Center,
                ) {
                    Text(Schedule.dayName(d).take(2), color = if (on) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
                        fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 6.dp)) {
            FilterChip(days.isEmpty(), { onChange(emptySet()) }, { Text("Once") })
            FilterChip(days == setOf(1, 2, 3, 4, 5), { onChange(setOf(1, 2, 3, 4, 5)) }, { Text("Weekdays") })
            FilterChip(days.size == 7, { onChange((1..7).toSet()) }, { Text("Every day") })
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TimePickerDialog(hour: Int, minute: Int, onDismiss: () -> Unit, onConfirm: (Int, Int) -> Unit) {
    val ctx = LocalContext.current
    val state = rememberTimePickerState(hour, minute, DateFormat.is24HourFormat(ctx))
    AlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = { TextButton({ onConfirm(state.hour, state.minute) }) { Text("OK") } },
        dismissButton = { TextButton(onDismiss) { Text("Cancel") } },
        text = { TimePicker(state) },
    )
}

/** Big tappable time, used by the alarm editor and bulk creator. */
@Composable
fun TimeField(label: String, hour: Int, minute: Int, modifier: Modifier = Modifier, onChange: (Int, Int) -> Unit) {
    val ctx = LocalContext.current
    var open by remember { mutableStateOf(false) }
    Column(modifier.clip(RoundedCornerShape(16.dp)).background(MaterialTheme.colorScheme.surfaceContainer)
        .clickable { open = true }.padding(horizontal = 20.dp, vertical = 12.dp)) {
        Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(formatTime(ctx, hour, minute), fontSize = 34.sp, fontWeight = FontWeight.Light)
    }
    if (open) TimePickerDialog(hour, minute, { open = false }) { h, m -> open = false; onChange(h, m) }
}

@Composable
fun SearchField(query: String, onChange: (String) -> Unit, placeholder: String = "Search") {
    OutlinedTextField(
        query, onChange, singleLine = true, placeholder = { Text(placeholder) },
        leadingIcon = { Icon(Icons.Default.Search, null) },
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
        shape = RoundedCornerShape(24.dp),
    )
}

/** Picks what an alarm plays: a pool, or one sound. */
@Composable
fun SoundChoiceDialog(st: AppState, current: SoundChoice?, onDismiss: () -> Unit, onPick: (SoundChoice) -> Unit) {
    var tab by remember { mutableIntStateOf(if (current is SoundChoice.One) 1 else 0) }
    var query by remember { mutableStateOf("") }
    val player = rememberPreviewPlayer()   // released when the dialog closes
    AlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = {},
        dismissButton = { TextButton(onDismiss) { Text("Cancel") } },
        title = { Text("What should it play?") },
        text = {
            Column {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(tab == 0, { tab = 0 }, { Text("A pool (random)") })
                    FilterChip(tab == 1, { tab = 1 }, { Text("One sound") })
                }
                if (tab == 1) SearchField(query, { query = it })
                LazyColumn(Modifier.heightIn(max = 380.dp)) {
                    if (tab == 0) {
                        val pools = listOf(Pools.ALL to Picker.allSounds(st).size, Pools.SYSTEM to Picker.systemSounds(st).size) +
                            st.pools.map { it.id to it.entries.size }
                        items(pools, key = { it.first }) { (id, n) ->
                            ChoiceRow(poolName(st, id), "$n sounds", (current as? SoundChoice.FromPool)?.poolId == id) { onPick(SoundChoice.FromPool(id)) }
                        }
                    } else {
                        val list = st.sounds.filter { query.isBlank() || it.name.contains(query, true) }.sortedBy { it.name.lowercase() }
                        items(list, key = { it.id }) { s ->
                            ChoiceRow(s.name, sourceLabel(s.source) + " · " + formatDuration(s.durationMs), (current as? SoundChoice.One)?.soundId == s.id,
                                trailing = { PlayButton(player, s, s.gainPct) }) {
                                onPick(SoundChoice.One(s.id))
                            }
                        }
                    }
                }
            }
        },
    )
}

@Composable
private fun ChoiceRow(title: String, sub: String, selected: Boolean, trailing: (@Composable () -> Unit)? = null, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp))
            .background(if (selected) MaterialTheme.colorScheme.primaryContainer else Color.Transparent)
            .clickable(onClick = onClick).padding(start = 12.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f).padding(vertical = 4.dp)) {
            Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(sub, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        trailing?.invoke()
    }
    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
}

/** Row that opens [SoundChoiceDialog]. */
@Composable
fun SoundChoiceRow(st: AppState, choice: SoundChoice, onChange: (SoundChoice) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth().clickable { open = true }.padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text("Sound", style = MaterialTheme.typography.bodyLarge)
            Text(choiceName(st, choice), color = MaterialTheme.colorScheme.primary, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Spacer(Modifier.width(8.dp))
        Text("Change", color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    if (open) SoundChoiceDialog(st, choice, { open = false }) { open = false; onChange(it) }
}

/** Sounds list for pickers, used where the pool editor adds sounds. */
fun searchSounds(st: AppState, query: String): List<Sound> =
    st.sounds.filter { query.isBlank() || it.name.contains(query, true) }.sortedBy { it.name.lowercase() }
