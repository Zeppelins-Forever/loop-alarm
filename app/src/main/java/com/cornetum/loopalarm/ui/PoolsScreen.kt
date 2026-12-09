package com.cornetum.loopalarm.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedIconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.cornetum.loopalarm.core.AppState
import com.cornetum.loopalarm.core.Picker
import com.cornetum.loopalarm.core.Pool
import com.cornetum.loopalarm.core.PoolEntry
import com.cornetum.loopalarm.core.Pools
import com.cornetum.loopalarm.core.SoundChoice
import com.cornetum.loopalarm.core.newId
import com.cornetum.loopalarm.data.Store
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PoolsScreen(st: AppState, onOpen: (String) -> Unit, bottomBar: @Composable () -> Unit) {
    val ctx = LocalContext.current
    var creating by remember { mutableStateOf(false) }
    Scaffold(
        topBar = { TopAppBar(title = { Text("Pools") }) },
        bottomBar = bottomBar,
        floatingActionButton = { ExtendedFloatingActionButton(onClick = { creating = true }, icon = { Icon(Icons.Default.Add, null) }, text = { Text("New pool") }) },
    ) { pad ->
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(top = pad.calculateTopPadding(), bottom = pad.calculateBottomPadding() + 88.dp)) {
            item {
                Text("An alarm set to a pool plays a random sound from it each time, never the same one twice in a row. Add a sound more than once (or raise its ×N) to make it come up more often.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(16.dp))
            }
            item { PoolCard("All sounds", "${Picker.allSounds(st).size} sounds · built-in, updates automatically") { onOpen(Pools.ALL) } }
            item { PoolCard("System built-in", "${Picker.systemSounds(st).size} sounds · the phone's own alarm and ringtone sounds") { onOpen(Pools.SYSTEM) } }
            items(st.pools, key = { it.id }) { p ->
                val distinct = p.entries.map { it.soundId }.toSet().size
                PoolCard(p.name, "${p.entries.size} line${if (p.entries.size == 1) "" else "s"} · $distinct sound${if (distinct == 1) "" else "s"}") { onOpen(p.id) }
            }
        }
    }
    if (creating) NameDialog("New pool", "") { name ->
        creating = false
        if (name != null) {
            val p = Pool(newId(), name.ifBlank { "Pool" })
            Store.update(ctx) { it.copy(pools = it.pools + p) }
            onOpen(p.id)
        }
    }
}

@Composable
private fun PoolCard(title: String, sub: String, onClick: () -> Unit) {
    Column(
        Modifier.padding(horizontal = 12.dp, vertical = 4.dp).fillMaxWidth().clip(RoundedCornerShape(16.dp))
            .background(MaterialTheme.colorScheme.surfaceContainer).clickable(onClick = onClick).padding(16.dp),
    ) {
        Text(title, fontWeight = FontWeight.SemiBold, fontSize = 17.sp)
        Text(sub, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
fun NameDialog(title: String, initial: String, onResult: (String?) -> Unit) {
    var name by remember { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = { onResult(null) },
        title = { Text(title) },
        text = { OutlinedTextField(name, { name = it }, singleLine = true, placeholder = { Text("Name") }) },
        confirmButton = { Button({ onResult(name.trim()) }) { Text("OK") } },
        dismissButton = { TextButton({ onResult(null) }) { Text("Cancel") } },
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PoolEditor(st: AppState, poolId: String, onDone: () -> Unit) {
    val ctx = LocalContext.current
    val player = rememberPreviewPlayer()
    val virtual = Pools.isVirtual(poolId)
    val pool = st.pool(poolId)
    if (!virtual && pool == null) {
        // The pool was deleted (e.g. from another screen): leave.
        androidx.compose.runtime.LaunchedEffect(Unit) { onDone() }
        return
    }
    var adding by remember { mutableStateOf(false) }
    var renaming by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }

    fun edit(change: (List<PoolEntry>) -> List<PoolEntry>) {
        Store.update(ctx) { s -> s.copy(pools = s.pools.map { if (it.id == poolId) it.copy(entries = change(it.entries)) else it }) }
    }

    Scaffold(topBar = {
        TopAppBar(
            title = { Text(poolName(st, poolId), maxLines = 1, overflow = TextOverflow.Ellipsis) },
            navigationIcon = { IconButton(onDone) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") } },
            actions = {
                if (!virtual) {
                    IconButton({ renaming = true }) { Icon(Icons.Default.Edit, "Rename") }
                    IconButton({ confirmDelete = true }) { Icon(Icons.Default.Delete, "Delete pool") }
                }
            },
        )
    }, floatingActionButton = {
        if (!virtual) ExtendedFloatingActionButton(onClick = { adding = true }, icon = { Icon(Icons.Default.Add, null) }, text = { Text("Add sounds") })
    }) { pad ->
        if (virtual) {
            val sounds = if (poolId == Pools.ALL) Picker.allSounds(st) else Picker.systemSounds(st)
            LazyColumn(Modifier.padding(pad).fillMaxSize()) {
                item {
                    Text("This pool is built in and always contains every ${if (poolId == Pools.ALL) "playable sound in your library" else "built-in phone sound"}. Each has an equal chance. To weight sounds, make your own pool.",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(16.dp))
                }
                items(sounds, key = { it.id }) { s ->
                    Row(Modifier.padding(horizontal = 12.dp, vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                        PlayButton(player, s, s.gainPct)
                        Text(s.name, Modifier.weight(1f).padding(start = 8.dp), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        SourceBadge(s.source)
                    }
                }
            }
            return@Scaffold
        }
        val entries = pool!!.entries
        val chances = Picker.chances(entries)
        LazyColumn(Modifier.padding(pad).fillMaxSize(), contentPadding = PaddingValues(bottom = 96.dp)) {
            if (entries.isEmpty()) item {
                Text("Empty pool. Tap Add sounds. An alarm using an empty pool plays the built-in sound.",
                    Modifier.padding(24.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            itemsIndexed(entries) { i, e ->
                val s = st.sound(e.soundId)
                Column(
                    Modifier.padding(horizontal = 12.dp, vertical = 4.dp).fillMaxWidth().clip(RoundedCornerShape(14.dp))
                        .background(MaterialTheme.colorScheme.surfaceContainer).padding(10.dp),
                ) {
                    // Row 1: play, full name, remove
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (s != null) PlayButton(player, s, e.gainPct)
                        Text(s?.name ?: "Missing sound", Modifier.weight(1f).padding(start = 8.dp), maxLines = 2,
                            overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.Medium)
                        IconButton({ edit { l -> l.filterIndexed { j, _ -> j != i } } }) { Icon(Icons.Default.Close, "Remove from pool") }
                    }
                    // Row 2: chance and ×N weight
                    Row(Modifier.padding(start = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(String.format(Locale.US, "%.0f%% chance", chances[i]), color = MaterialTheme.colorScheme.primary, modifier = Modifier.weight(1f))
                        OutlinedIconButton({ edit { l -> l.mapIndexed { j, x -> if (j == i) x.copy(weight = (x.weight - 1).coerceAtLeast(1)) else x } } }) { Text("−", fontSize = 20.sp) }
                        Text("×${e.weight}", Modifier.width(48.dp), fontWeight = FontWeight.Bold, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                        OutlinedIconButton({ edit { l -> l.mapIndexed { j, x -> if (j == i) x.copy(weight = (x.weight + 1).coerceAtMost(99)) else x } } }) { Text("+", fontSize = 20.sp) }
                    }
                    IntSlider("Loudness", e.gainPct, 0..200, 5, { "$it%" }, onLive = { if (s != null && player.soundId == s.id) player.applyGain(it) }) { g ->
                        edit { l -> l.mapIndexed { j, x -> if (j == i) x.copy(gainPct = g) else x } }
                    }
                }
            }
        }
    }

    if (adding) AddSoundsDialog(st, pool?.entries.orEmpty().map { it.soundId }.toSet(), { adding = false }) { ids ->
        adding = false
        edit { l -> l + ids.map { id -> PoolEntry(id, 1, st.sound(id)?.gainPct ?: 100) } }
    }
    if (renaming) NameDialog("Rename pool", pool?.name ?: "") { name ->
        renaming = false
        if (!name.isNullOrBlank()) Store.update(ctx) { s -> s.copy(pools = s.pools.map { if (it.id == poolId) it.copy(name = name) else it }) }
    }
    if (confirmDelete) AlertDialog(
        onDismissRequest = { confirmDelete = false },
        title = { Text("Delete pool “${pool?.name}”?") },
        text = { Text("Alarms using it will switch to All sounds. The sounds themselves stay in your library.") },
        confirmButton = {
            Button({
                Store.update(ctx) { s ->
                    s.copy(
                        pools = s.pools.filter { it.id != poolId },
                        alarms = s.alarms.map { a -> if ((a.sound as? SoundChoice.FromPool)?.poolId == poolId) a.copy(sound = SoundChoice.FromPool(Pools.ALL)) else a },
                    )
                }
                confirmDelete = false; onDone()
            }) { Text("Delete") }
        },
        dismissButton = { TextButton({ confirmDelete = false }) { Text("Cancel") } },
    )
}

@Composable
private fun AddSoundsDialog(st: AppState, inPool: Set<String>, onDismiss: () -> Unit, onAdd: (List<String>) -> Unit) {
    var query by remember { mutableStateOf("") }
    var picked by remember { mutableStateOf(listOf<String>()) }
    val player = rememberPreviewPlayer()
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Add sounds") },
        text = {
            Column {
                SearchField(query, { query = it })
                Text("Already in the pool? Adding it again gives it another line (more chances).",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                LazyColumn(Modifier.heightIn(max = 360.dp)) {
                    items(searchSounds(st, query), key = { it.id }) { s ->
                        Row(Modifier.fillMaxWidth().clickable { picked = if (s.id in picked) picked - s.id else picked + s.id },
                            verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(s.id in picked, { picked = if (s.id in picked) picked - s.id else picked + s.id })
                            Column(Modifier.weight(1f)) {
                                Text(s.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    SourceBadge(s.source)
                                    if (s.id in inPool) Badge("IN POOL", MaterialTheme.colorScheme.secondary)
                                }
                            }
                            PlayButton(player, s, s.gainPct)
                        }
                    }
                }
            }
        },
        confirmButton = { FilledTonalButton({ onAdd(picked) }, enabled = picked.isNotEmpty()) { Text("Add ${picked.size}") } },
        dismissButton = { TextButton(onDismiss) { Text("Cancel") } },
    )
}
