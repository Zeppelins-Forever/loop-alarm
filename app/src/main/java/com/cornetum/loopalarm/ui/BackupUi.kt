package com.cornetum.loopalarm.ui

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.cornetum.loopalarm.core.Backup
import com.cornetum.loopalarm.core.ExportKind
import com.cornetum.loopalarm.core.SoundSource
import com.cornetum.loopalarm.system.BackupIO
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.DateFormat
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Settings → Backup & transfer: export to one .zip, import from one. */
@Composable
fun BackupSection() {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var chooseKind by remember { mutableStateOf(false) }
    var kind by remember { mutableStateOf(ExportKind.EVERYTHING) }
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<Pair<String, List<String>>?>(null) }
    var preview by remember { mutableStateOf<Pair<Uri, BackupIO.Preview>?>(null) }

    val exportLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        busy = true
        scope.launch {
            val result = withContext(Dispatchers.IO) { runCatching { BackupIO.export(ctx, uri, kind) } }
            busy = false
            message = result.fold(
                { r ->
                    "Exported" to buildList {
                        if (kind != ExportKind.SOUNDS) add("${r.alarms} alarm(s), with pools and settings.")
                        add("${r.sounds} sound(s) described" + if (kind != ExportKind.ALARMS) ", ${r.audioFiles} audio file(s) included." else " (no audio files in an alarms-only export).")
                        if (r.linked > 0) add("⚠ ${r.linked} linked file(s) are saved as links only. The files themselves aren't in the backup; they must exist on the phone you import to (or be re-linked there).")
                    }
                },
                { "Export failed" to listOf(it.message ?: it.toString()) },
            )
        }
    }
    val importLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        busy = true
        scope.launch {
            val result = withContext(Dispatchers.IO) { runCatching { BackupIO.read(ctx, uri) } }
            busy = false
            result.fold({ preview = uri to it }, { message = "Can't import this file" to listOf(it.message ?: it.toString()) })
        }
    }

    Text(
        "Copy your alarms, sounds, or both to another phone (or keep a backup). One .zip file holds everything you choose.",
        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = 16.dp),
    )
    Row(Modifier.padding(16.dp, 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedButton({ chooseKind = true }, enabled = !busy) { Text("Export…") }
        OutlinedButton({ importLauncher.launch(arrayOf("application/zip", "application/x-zip-compressed", "application/octet-stream")) }, enabled = !busy) { Text("Import…") }
    }
    if (busy) LinearProgressIndicator(Modifier.fillMaxWidth().padding(horizontal = 16.dp))

    if (chooseKind) AlertDialog(
        onDismissRequest = { chooseKind = false },
        title = { Text("Export") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                for (k in ExportKind.entries) {
                    Row(Modifier.fillMaxWidth().clickable { kind = k }.padding(vertical = 6.dp), verticalAlignment = Alignment.Top) {
                        RadioButton(kind == k, { kind = k })
                        Column(Modifier.padding(top = 12.dp)) {
                            Text(k.label, fontWeight = FontWeight.SemiBold)
                            Text(k.description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
                Text("Linked files are saved as links only, not copied. Phone sounds are matched by name on the other phone.",
                    style = MaterialTheme.typography.bodySmall, color = Warn, modifier = Modifier.padding(top = 8.dp))
            }
        },
        confirmButton = {
            Button({
                chooseKind = false
                val date = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
                val what = when (kind) { ExportKind.ALARMS -> "alarms"; ExportKind.SOUNDS -> "sounds"; ExportKind.EVERYTHING -> "everything" }
                exportLauncher.launch("LoopAlarm-$what-$date.zip")
            }) { Text("Choose where to save") }
        },
        dismissButton = { TextButton({ chooseKind = false }) { Text("Cancel") } },
    )

    preview?.let { (uri, p) -> ImportDialog(p, onCancel = { preview = null }) { opts ->
        preview = null; busy = true
        scope.launch {
            val r = withContext(Dispatchers.IO) { runCatching { BackupIO.import(ctx, uri, p, opts) } }
            busy = false
            message = r.fold({ "Import finished" to it.lines() }, { "Import failed" to listOf(it.message ?: it.toString()) })
        }
    } }

    message?.let { (title, lines) ->
        AlertDialog(
            onDismissRequest = { message = null },
            title = { Text(title) },
            text = { Column(Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) { lines.forEach { Text(it) } } },
            confirmButton = { Button({ message = null }) { Text("OK") } },
        )
    }
}

@Composable
private fun ImportDialog(p: BackupIO.Preview, onCancel: () -> Unit, onImport: (Backup.Options) -> Unit) {
    val f = p.file
    var importAlarms by remember { mutableStateOf(f.includesAlarms) }
    var replace by remember { mutableStateOf(false) }
    var settings by remember { mutableStateOf(false) }
    val audio = f.sounds.count { it.source == SoundSource.IMPORTED && it.location in p.audioNames }
    val linked = f.sounds.count { it.source == SoundSource.LINKED }
    AlertDialog(
        onDismissRequest = onCancel,
        title = { Text("Import backup") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Made " + DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(f.createdAt)) + " by LoopAlarm ${f.appVersion}",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(buildString {
                    if (f.includesAlarms) append("${f.alarms.size} alarm(s), ")
                    append("${f.sounds.size} sound(s) ($audio audio file(s) included")
                    if (linked > 0) append(", $linked linked")
                    append("), ${f.pools.size} pool(s).")
                })
                if (linked > 0) Text("⚠ Linked files are only links: they'll play only if the same file exists on this phone. You can re-link them on the Sounds tab afterwards.",
                    style = MaterialTheme.typography.bodySmall, color = Warn)
                if (f.includesAlarms) {
                    CheckRow("Import alarms", importAlarms) { importAlarms = it }
                    if (importAlarms) CheckRow("Replace my current alarms (instead of adding)", replace) { replace = it }
                    if (f.settings != null) CheckRow("Also use its settings (volume lock, snooze, …)", settings) { settings = it }
                }
                Text("Sounds and pools are added; anything already on this phone is kept as it is.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        },
        confirmButton = { Button({ onImport(Backup.Options(importAlarms, replace && importAlarms, settings)) }) { Text("Import") } },
        dismissButton = { TextButton(onCancel) { Text("Cancel") } },
    )
}

@Composable
private fun CheckRow(text: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().clickable { onChange(!checked) }, verticalAlignment = Alignment.CenterVertically) {
        Checkbox(checked, onChange)
        Text(text)
    }
}
