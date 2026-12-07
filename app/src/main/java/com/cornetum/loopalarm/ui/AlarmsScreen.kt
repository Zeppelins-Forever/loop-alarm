package com.cornetum.loopalarm.ui

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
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
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.cornetum.loopalarm.core.Alarm
import com.cornetum.loopalarm.core.AppState
import com.cornetum.loopalarm.core.Schedule
import com.cornetum.loopalarm.core.SoundChoice
import com.cornetum.loopalarm.data.Store
import com.cornetum.loopalarm.system.Health
import com.cornetum.loopalarm.system.RingService
import kotlinx.coroutines.delay
import java.time.ZoneId

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun AlarmsScreen(st: AppState, onEdit: (String?) -> Unit, onBulk: () -> Unit, onSetup: () -> Unit, bottomBar: @Composable () -> Unit) {
    val ctx = LocalContext.current
    var selected by remember { mutableStateOf(setOf<String>()) }
    val selecting = selected.isNotEmpty()
    var menu by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    var bulkSound by remember { mutableStateOf(false) }
    var bulkVolume by remember { mutableStateOf(false) }
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) { while (true) { delay(20_000); now = System.currentTimeMillis() } }
    val ringing by RingService.state.collectAsStateWithLifecycle()
    val problems = remember(st, now) { Health.checks(ctx).count { it.level == Health.Level.BAD } }

    val zone = ZoneId.systemDefault()
    val nextByAlarm = remember(st, now) { Schedule.events(st, zone).filter { it.kind == Schedule.Kind.ALARM }.associate { it.alarmId to it.at } }
    val next = remember(st, now) { Schedule.events(st, zone).firstOrNull { it.at > now } }
    val alarms = remember(st) { st.alarms.sortedWith(compareBy({ it.hour }, { it.minute })) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(if (selecting) "${selected.size} selected" else "Alarms") },
                colors = if (selecting) TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.primaryContainer) else TopAppBarDefaults.topAppBarColors(),
                navigationIcon = { if (selecting) IconButton({ selected = emptySet() }) { Icon(Icons.Default.Close, "Cancel selection") } },
                actions = {
                    if (selecting) {
                        IconButton({ confirmDelete = true }) { Icon(Icons.Default.Delete, "Delete") }
                        Box {
                            IconButton({ menu = true }) { Icon(Icons.Default.MoreVert, "More") }
                            DropdownMenu(menu, { menu = false }) {
                                DropdownMenuItem({ Text("Select all") }, { menu = false; selected = st.alarms.map { it.id }.toSet() })
                                DropdownMenuItem({ Text("Turn on") }, { menu = false; setEnabled(ctx, selected, true); selected = emptySet() })
                                DropdownMenuItem({ Text("Turn off") }, { menu = false; setEnabled(ctx, selected, false); selected = emptySet() })
                                DropdownMenuItem({ Text("Change sound…") }, { menu = false; bulkSound = true })
                                DropdownMenuItem({ Text("Change volume…") }, { menu = false; bulkVolume = true })
                            }
                        }
                    } else {
                        TextButton(onBulk) { Icon(Icons.AutoMirrored.Filled.List, null); Spacer(Modifier.width(6.dp)); Text("Bulk create") }
                    }
                },
            )
        },
        bottomBar = { if (!selecting) bottomBar() },
        floatingActionButton = {
            if (!selecting) ExtendedFloatingActionButton(onClick = { onEdit(null) }, icon = { Icon(Icons.Default.Add, null) }, text = { Text("Alarm") })
        },
    ) { pad ->
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(top = pad.calculateTopPadding(), bottom = pad.calculateBottomPadding() + 88.dp)) {
            ringing?.let { r ->
                item {
                    Banner("Alarm ringing: ${r.title}", "Tap to open the alarm screen", MaterialTheme.colorScheme.primaryContainer) {
                        ctx.startActivity(android.content.Intent(ctx, RingActivity::class.java))
                    }
                }
            }
            if (problems > 0) item {
                Banner("$problems setting${if (problems == 1) "" else "s"} could stop alarms ringing", "Tap to open Setup check", MaterialTheme.colorScheme.errorContainer, onSetup)
            }
            item {
                Text(
                    next?.let { "Next alarm " + Schedule.untilText(it.at, now) } ?: "No alarms on",
                    style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
                )
            }
            if (alarms.isEmpty()) item {
                Text("No alarms yet. Tap + Alarm, or Bulk create to make a run of them.",
                    color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(24.dp))
            }
            items(alarms, key = { it.id }) { a ->
                AlarmRow(
                    st, a, nextByAlarm[a.id], now, a.id in selected,
                    onClick = { if (selecting) selected = selected.toggle(a.id) else onEdit(a.id) },
                    onLongClick = { selected = selected.toggle(a.id) },
                    onToggle = { setEnabled(ctx, setOf(a.id), it) },
                )
            }
        }
    }

    if (confirmDelete) AlertDialog(
        onDismissRequest = { confirmDelete = false },
        title = { Text("Delete ${selected.size} alarm${if (selected.size == 1) "" else "s"}?") },
        confirmButton = {
            Button({
                val ids = selected
                Store.update(ctx) { s -> s.copy(alarms = s.alarms.filter { it.id !in ids }, snoozes = s.snoozes.filter { it.alarmId !in ids }) }
                selected = emptySet(); confirmDelete = false
            }) { Text("Delete") }
        },
        dismissButton = { TextButton({ confirmDelete = false }) { Text("Cancel") } },
    )
    if (bulkSound) SoundChoiceDialog(st, null, { bulkSound = false }) { choice ->
        val ids = selected
        Store.update(ctx) { s -> s.copy(alarms = s.alarms.map { if (it.id in ids) it.copy(sound = choice) else it }) }
        bulkSound = false; selected = emptySet()
    }
    if (bulkVolume) BulkVolumeDialog(st, { bulkVolume = false }) { v ->
        val ids = selected
        Store.update(ctx) { s -> s.copy(alarms = s.alarms.map { if (it.id in ids) it.copy(volumeOverride = v) else it }) }
        bulkVolume = false; selected = emptySet()
    }
}

private fun Set<String>.toggle(id: String) = if (id in this) this - id else this + id

private fun setEnabled(ctx: android.content.Context, ids: Set<String>, on: Boolean) {
    val now = System.currentTimeMillis()
    Store.update(ctx) { s ->
        s.copy(
            alarms = s.alarms.map { a ->
                when {
                    a.id !in ids || a.enabled == on -> a
                    on -> Schedule.touch(a.copy(enabled = true), now)
                    else -> a.copy(enabled = false)
                }
            },
            snoozes = if (on) s.snoozes else s.snoozes.filter { it.alarmId !in ids },
        )
    }
}

@Composable
private fun Banner(title: String, sub: String, color: Color, onClick: () -> Unit) {
    Row(
        Modifier.padding(horizontal = 12.dp, vertical = 4.dp).fillMaxWidth().clip(RoundedCornerShape(16.dp))
            .background(color).clickable(onClick = onClick).padding(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Default.Warning, null)
        Spacer(Modifier.width(12.dp))
        Column {
            Text(title, fontWeight = FontWeight.SemiBold)
            Text(sub, style = MaterialTheme.typography.bodySmall)
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun AlarmRow(
    st: AppState, a: Alarm, nextAt: Long?, now: Long, selected: Boolean,
    onClick: () -> Unit, onLongClick: () -> Unit, onToggle: (Boolean) -> Unit,
) {
    val ctx = LocalContext.current
    val fg = if (a.enabled) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f)
    Row(
        Modifier.padding(horizontal = 12.dp, vertical = 4.dp).fillMaxWidth().clip(RoundedCornerShape(18.dp))
            .background(if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainer)
            .then(if (selected) Modifier.border(2.dp, MaterialTheme.colorScheme.primary, RoundedCornerShape(18.dp)) else Modifier)
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .padding(horizontal = 18.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(formatTime(ctx, a.hour, a.minute), fontSize = 36.sp, fontWeight = FontWeight.Light, color = fg)
            val line1 = listOfNotNull(a.label.takeIf { it.isNotBlank() }, Schedule.daysSummary(a.days)).joinToString(" · ")
            Text(line1, color = fg, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Badge(if (a.sound is SoundChoice.FromPool) "POOL" else "SOUND")
                Text(choiceName(st, a.sound).removePrefix("Pool: "), style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                Badge(a.volumeOverride?.let { "VOL $it%" } ?: "VOL APP", MaterialTheme.colorScheme.secondary)
            }
            if (a.enabled && nextAt != null) {
                Spacer(Modifier.height(2.dp))
                Text(Schedule.untilText(nextAt, now), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
            }
        }
        Switch(a.enabled, onToggle)
    }
}

@Composable
private fun BulkVolumeDialog(st: AppState, onDismiss: () -> Unit, onApply: (Int?) -> Unit) {
    var custom by remember { mutableStateOf<Int?>(null) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Volume for selected alarms") },
        text = { Column { AlarmVolumeEditor(st, custom) { custom = it } } },
        confirmButton = { Button({ onApply(custom) }) { Text("Apply") } },
        dismissButton = { TextButton(onDismiss) { Text("Cancel") } },
    )
}
