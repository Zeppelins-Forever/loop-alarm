package com.cornetum.loopalarm.ui

import androidx.core.net.toUri
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.cornetum.loopalarm.core.AppState
import com.cornetum.loopalarm.core.Sound
import com.cornetum.loopalarm.core.SoundSource
import com.cornetum.loopalarm.data.Store
import com.cornetum.loopalarm.system.SoundLibrary
import com.cornetum.loopalarm.system.SoundUris
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private enum class SoundFilter(val label: String) { ALL("All"), IMPORTED("In app"), LINKED("Linked"), SYSTEM("System"), BUILTIN("Built-in") }

/** A file waiting for a decision because it's over the import size cap. */
private data class Oversize(val uri: Uri, val info: SoundLibrary.Info)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SoundsScreen(st: AppState, bottomBar: @Composable () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val player = rememberPreviewPlayer()
    var query by remember { mutableStateOf("") }
    var filter by remember { mutableStateOf(SoundFilter.ALL) }
    var expanded by remember { mutableStateOf<String?>(null) }
    var addMenu by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    val oversize = remember { mutableStateListOf<Oversize>() }

    fun add(uris: List<Uri>, link: Boolean) {
        if (uris.isEmpty()) return
        busy = true
        scope.launch {
            val added = ArrayList<Sound>()
            var unplayable = 0
            withContext(Dispatchers.IO) {
                for (u in uris) {
                    try {
                        val info = SoundLibrary.inspect(ctx, u)
                        if (!info.playable) unplayable++
                        val cap = st.settings.importCapMb * 1024L * 1024L
                        if (!link && st.settings.importCapEnabled && info.sizeBytes > cap) {
                            withContext(Dispatchers.Main) { oversize += Oversize(u, info) }
                            continue
                        }
                        added += if (link) SoundLibrary.link(ctx, u, info) else SoundLibrary.import(ctx, u, info)
                    } catch (e: Exception) {
                        unplayable++
                    }
                }
            }
            if (added.isNotEmpty()) Store.update(ctx) { it.copy(sounds = it.sounds + added) }
            busy = false
            val msg = buildString {
                if (added.isNotEmpty()) append("Added ${added.size}. ")
                if (unplayable > 0) append("$unplayable file(s) can't be played on this phone and won't be picked for alarms.")
            }
            if (msg.isNotBlank()) Toast.makeText(ctx, msg.trim(), Toast.LENGTH_LONG).show()
        }
    }

    fun resolveOversize(o: Oversize, action: String) {
        oversize.remove(o)
        if (action == "skip") return
        scope.launch {
            val s = withContext(Dispatchers.IO) {
                runCatching { if (action == "link") SoundLibrary.link(ctx, o.uri, o.info) else SoundLibrary.import(ctx, o.uri, o.info) }.getOrNull()
            }
            if (s != null) Store.update(ctx) { it.copy(sounds = it.sounds + s) }
        }
    }

    val importLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { add(it, link = false) }
    val linkLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { add(it, link = true) }

    val list = remember(st.sounds, query, filter) {
        st.sounds.filter { s ->
            (query.isBlank() || s.name.contains(query, true)) && when (filter) {
                SoundFilter.ALL -> true
                SoundFilter.IMPORTED -> s.source == SoundSource.IMPORTED
                SoundFilter.LINKED -> s.source == SoundSource.LINKED
                SoundFilter.SYSTEM -> s.source == SoundSource.SYSTEM
                SoundFilter.BUILTIN -> s.source == SoundSource.BUILTIN
            }
        }.sortedWith(compareBy({ it.source.ordinal }, { it.name.lowercase() }))
    }

    Scaffold(
        topBar = { TopAppBar(title = { Text("Sounds") }) },
        bottomBar = bottomBar,
        floatingActionButton = {
            Box {
                ExtendedFloatingActionButton(onClick = { addMenu = true }, icon = { Icon(Icons.Default.Add, null) }, text = { Text("Add sounds") })
                DropdownMenu(addMenu, { addMenu = false }) {
                    DropdownMenuItem(
                        { Column { Text("Import (copy into app)"); Text("Safest. Works even if the original is moved or deleted.", style = MaterialTheme.typography.bodySmall) } },
                        { addMenu = false; importLauncher.launch(arrayOf("audio/*")) },
                    )
                    DropdownMenuItem(
                        { Column { Text("Link (keep in place)"); Text("No extra space, but breaks if the file moves.", style = MaterialTheme.typography.bodySmall) } },
                        { addMenu = false; linkLauncher.launch(arrayOf("audio/*")) },
                    )
                }
            }
        },
    ) { pad ->
        Column(Modifier.padding(top = pad.calculateTopPadding()).fillMaxSize()) {
            if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            SearchField(query, { query = it }, "Search ${st.sounds.size} sounds")
            Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for (f in SoundFilter.entries) FilterChip(filter == f, { filter = f }, { Text(f.label) })
            }
            LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(bottom = pad.calculateBottomPadding() + 88.dp)) {
                items(list, key = { it.id }) { s ->
                    SoundRow(st, s, expanded == s.id, player) { expanded = if (expanded == s.id) null else s.id }
                }
                if (list.isEmpty()) item { Text("No sounds match.", Modifier.padding(24.dp), color = MaterialTheme.colorScheme.onSurfaceVariant) }
            }
        }
    }

    oversize.firstOrNull()?.let { o ->
        AlertDialog(
            onDismissRequest = { resolveOversize(o, "skip") },
            title = { Text("Large file") },
            text = { Text("“${o.info.name}” is ${formatSize(o.info.sizeBytes)}, over the ${st.settings.importCapMb} MB import limit. You can import it anyway, link it instead (no extra space), or skip it. The limit can be changed in Settings.") },
            confirmButton = { Button({ resolveOversize(o, "import") }) { Text("Import anyway") } },
            dismissButton = {
                Row {
                    TextButton({ resolveOversize(o, "skip") }) { Text("Skip") }
                    TextButton({ resolveOversize(o, "link") }) { Text("Link instead") }
                }
            },
        )
    }
}

@Composable
private fun SoundRow(st: AppState, s: Sound, expanded: Boolean, player: PreviewPlayer, onClick: () -> Unit) {
    val ctx = LocalContext.current
    var rename by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    // Linked and phone sounds can disappear (file moved, other phone): check quietly in the background.
    val found by produceState<Boolean?>(null, s.location) {
        value = if (s.source == SoundSource.LINKED || s.source == SoundSource.SYSTEM) withContext(Dispatchers.IO) { SoundUris.uriFor(ctx, s) != null } else true
    }
    val relinkLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            val ok = withContext(Dispatchers.IO) { runCatching { SoundLibrary.relink(ctx, s, uri) }.isSuccess }
            if (!ok) Toast.makeText(ctx, "Couldn't link that file", Toast.LENGTH_LONG).show()
        }
    }
    Column(
        Modifier.padding(horizontal = 12.dp, vertical = 3.dp).fillMaxWidth().clip(RoundedCornerShape(14.dp))
            .background(if (expanded) MaterialTheme.colorScheme.surfaceContainerHigh else MaterialTheme.colorScheme.surfaceContainer)
            .clickable(onClick = onClick).padding(horizontal = 12.dp, vertical = 8.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            PlayButton(player, s, s.gainPct)
            Column(Modifier.weight(1f).padding(start = 8.dp)) {
                Text(s.name, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    SourceBadge(s.source)
                    if (s.playable == false) Badge("CAN'T PLAY", MaterialTheme.colorScheme.error)
                    if (found == false) Badge("NOT FOUND", MaterialTheme.colorScheme.error)
                    Text("${formatDuration(s.durationMs)} · ${shortFormat(s.mimeType)} · ${formatSize(s.sizeBytes)}",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
        if (expanded) {
            PlayerControls(player, s, s.gainPct)
            IntSlider("Default loudness", s.gainPct, 0..200, 5, { "$it%" }, onLive = { if (player.soundId == s.id) player.applyGain(it) }) { g ->
                Store.update(ctx) { st2 -> st2.copy(sounds = st2.sounds.map { if (it.id == s.id) it.copy(gainPct = g) else it }) }
            }
            Text(
                "Used when this sound plays on its own or from the All/System pools. Pools can set their own loudness per sound. Above 100% boosts quiet files (loud files may distort).",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 16.dp),
            )
            val where = when (s.source) {
                SoundSource.IMPORTED -> "Stored in the app (${s.location})"
                SoundSource.LINKED -> "Linked file: " + s.location.toUri().lastPathSegment
                SoundSource.SYSTEM -> "Phone's built-in sound"
                SoundSource.BUILTIN -> "Packaged with LoopAlarm; always available"
            }
            Text(where, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(16.dp, 8.dp))
            val usedIn = st.pools.filter { p -> p.entries.any { it.soundId == s.id } }.map { it.name }
            if (usedIn.isNotEmpty()) Text("In pools: " + usedIn.joinToString(), style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(horizontal = 16.dp))
            FlowRow(Modifier.padding(8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton({ rename = true }) { Text("Rename") }
                if (s.source == SoundSource.LINKED) OutlinedButton({ relinkLauncher.launch(arrayOf("audio/*")) }) { Text("Re-link file") }
                if (s.source == SoundSource.IMPORTED || s.source == SoundSource.LINKED) {
                    OutlinedButton({ confirmDelete = true }) { Text("Remove", color = MaterialTheme.colorScheme.error) }
                }
            }
        }
    }
    if (rename) {
        var name by remember { mutableStateOf(s.name) }
        AlertDialog(
            onDismissRequest = { rename = false },
            title = { Text("Rename") },
            text = { OutlinedTextField(name, { name = it }, singleLine = true) },
            confirmButton = {
                Button({
                    Store.update(ctx) { st2 -> st2.copy(sounds = st2.sounds.map { if (it.id == s.id) it.copy(name = name.ifBlank { s.name }) else it }) }
                    rename = false
                }) { Text("Save") }
            },
            dismissButton = { TextButton({ rename = false }) { Text("Cancel") } },
        )
    }
    if (confirmDelete) AlertDialog(
        onDismissRequest = { confirmDelete = false },
        title = { Text("Remove “${s.name}”?") },
        text = { Text(if (s.source == SoundSource.IMPORTED) "The app's copy is deleted. Your original file is not touched." else "Only the link is removed. Your file is not touched.") },
        confirmButton = { Button({ if (player.soundId == s.id) player.stop(); SoundLibrary.delete(ctx, s); confirmDelete = false }) { Text("Remove") } },
        dismissButton = { TextButton({ confirmDelete = false }) { Text("Cancel") } },
    )
}
