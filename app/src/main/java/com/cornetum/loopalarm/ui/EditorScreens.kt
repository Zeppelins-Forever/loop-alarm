package com.cornetum.loopalarm.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.cornetum.loopalarm.core.Alarm
import com.cornetum.loopalarm.core.AppState
import com.cornetum.loopalarm.core.Bulk
import com.cornetum.loopalarm.core.Pools
import com.cornetum.loopalarm.core.Schedule
import com.cornetum.loopalarm.core.SoundChoice
import com.cornetum.loopalarm.core.newId
import com.cornetum.loopalarm.data.Store

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AlarmEditor(st: AppState, alarmId: String?, onDone: () -> Unit) {
    val ctx = LocalContext.current
    val existing = st.alarm(alarmId)
    var a by remember {
        mutableStateOf(existing ?: Alarm(id = newId(), hour = 7, minute = 0, sound = SoundChoice.FromPool(Pools.ALL), createdAt = System.currentTimeMillis()))
    }
    var confirmDelete by remember { mutableStateOf(false) }

    fun save() {
        val now = System.currentTimeMillis()
        // Saving always (re)arms the alarm from now, like a regular alarm clock.
        val saved = Schedule.touch(a.copy(enabled = true), now)
        Store.update(ctx) { s ->
            if (s.alarm(saved.id) != null) s.copy(alarms = s.alarms.map { if (it.id == saved.id) saved else it })
            else s.copy(alarms = s.alarms + saved)
        }
        onDone()
    }

    Scaffold(topBar = {
        TopAppBar(
            title = { Text(if (existing == null) "New alarm" else "Edit alarm") },
            navigationIcon = { IconButton(onDone) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") } },
            actions = { TextButton(::save) { Text("Save") } },
        )
    }) { pad ->
        Column(Modifier.padding(pad).fillMaxSize().verticalScroll(rememberScrollState())) {
            Row(Modifier.fillMaxWidth().padding(16.dp), horizontalArrangement = Arrangement.Center) {
                TimeField("Time", a.hour, a.minute) { h, m -> a = a.copy(hour = h, minute = m) }
            }
            SectionTitle("Repeat")
            DaysSelector(a.days) { a = a.copy(days = it) }
            SectionTitle("Label")
            OutlinedTextField(a.label, { a = a.copy(label = it) }, singleLine = true, placeholder = { Text("Optional") },
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp))
            SectionTitle("Sound")
            SoundChoiceRow(st, a.sound) { a = a.copy(sound = it) }
            HorizontalDivider()
            SectionTitle("Volume")
            AlarmVolumeEditor(st, a.volumeOverride) { a = a.copy(volumeOverride = it) }
            if (existing != null) {
                OutlinedButton({ confirmDelete = true }, Modifier.padding(16.dp)) { Text("Delete alarm", color = MaterialTheme.colorScheme.error) }
            }
            Button(::save, Modifier.fillMaxWidth().padding(16.dp)) { Text("Save") }
        }
    }

    if (confirmDelete) AlertDialog(
        onDismissRequest = { confirmDelete = false },
        title = { Text("Delete this alarm?") },
        confirmButton = {
            Button({
                Store.update(ctx) { s -> s.copy(alarms = s.alarms.filter { it.id != a.id }, snoozes = s.snoozes.filter { it.alarmId != a.id }) }
                confirmDelete = false; onDone()
            }) { Text("Delete") }
        },
        dismissButton = { TextButton({ confirmDelete = false }) { Text("Cancel") } },
    )
}

/** Creates a run of independent alarms, e.g. 5:00 to 8:00 every 15 minutes. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BulkCreator(st: AppState, onDone: () -> Unit) {
    val ctx = LocalContext.current
    var start by remember { mutableIntStateOf(5 * 60) }
    var end by remember { mutableIntStateOf(8 * 60) }
    var stepText by remember { mutableStateOf("15") }
    var days by remember { mutableStateOf(setOf<Int>()) }
    var label by remember { mutableStateOf("") }
    var sound by remember { mutableStateOf<SoundChoice>(SoundChoice.FromPool(Pools.ALL)) }
    var volume by remember { mutableStateOf<Int?>(null) }

    val step = stepText.toIntOrNull() ?: 0
    val result = remember(start, end, step) { runCatching { Bulk.times(start, end, step) } }
    val times = result.getOrNull()

    Scaffold(topBar = {
        TopAppBar(
            title = { Text("Bulk create alarms") },
            navigationIcon = { IconButton(onDone) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") } },
        )
    }) { pad ->
        Column(Modifier.padding(pad).fillMaxSize().verticalScroll(rememberScrollState())) {
            Text("Each alarm is created separately; you can edit or delete any of them later, or select several to change them together.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(16.dp))
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                TimeField("From", start / 60, start % 60, Modifier.weight(1f)) { h, m -> start = h * 60 + m }
                TimeField("To (included)", end / 60, end % 60, Modifier.weight(1f)) { h, m -> end = h * 60 + m }
            }
            SectionTitle("Every")
            Row(Modifier.padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(stepText, { stepText = it.filter(Char::isDigit).take(4) }, singleLine = true, suffix = { Text("min") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.weight(1f))
                for (q in listOf(5, 10, 15, 30)) FilterChip(step == q, { stepText = "$q" }, { Text("$q") })
            }
            SectionTitle("Repeat")
            DaysSelector(days) { days = it }
            SectionTitle("Label")
            OutlinedTextField(label, { label = it }, singleLine = true, placeholder = { Text("Optional, applied to all") },
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp))
            SectionTitle("Sound")
            SoundChoiceRow(st, sound) { sound = it }
            SectionTitle("Volume")
            AlarmVolumeEditor(st, volume) { volume = it }

            SectionTitle("Preview")
            val previewText = if (times != null) {
                val shown = times.take(6).joinToString(", ") { formatTime(ctx, it / 60, it % 60) }
                "${times.size} alarm${if (times.size == 1) "" else "s"}: $shown" + if (times.size > 6) ", … " + formatTime(ctx, times.last() / 60, times.last() % 60) else ""
            } else result.exceptionOrNull()?.message ?: "Check the values"
            Text(previewText, color = if (times != null) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.error,
                modifier = Modifier.padding(horizontal = 16.dp))
            Button(
                onClick = {
                    val created = Bulk.create(start, end, step, days, label, sound, volume, System.currentTimeMillis())
                    Store.update(ctx) { it.copy(alarms = it.alarms + created) }
                    onDone()
                },
                enabled = times != null,
                modifier = Modifier.fillMaxWidth().padding(16.dp),
            ) { Text(if (times != null) "Create ${times.size} alarms" else "Create") }
        }
    }
}
