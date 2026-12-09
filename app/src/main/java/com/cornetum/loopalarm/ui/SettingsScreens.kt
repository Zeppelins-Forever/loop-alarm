package com.cornetum.loopalarm.ui

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.Intent
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.cornetum.loopalarm.BuildConfig
import com.cornetum.loopalarm.core.AppState
import com.cornetum.loopalarm.core.Settings
import com.cornetum.loopalarm.core.Snooze
import com.cornetum.loopalarm.core.TimeoutAction
import com.cornetum.loopalarm.core.Volume
import com.cornetum.loopalarm.core.newId
import com.cornetum.loopalarm.data.Store
import com.cornetum.loopalarm.system.Health
import com.cornetum.loopalarm.system.SoundLibrary
import com.cornetum.loopalarm.system.VolumeGuard
import kotlin.concurrent.thread

fun scheduleTestAlarm(ctx: android.content.Context, seconds: Int = 30) {
    Store.update(ctx) { it.copy(snoozes = it.snoozes + Snooze(newId(), null, System.currentTimeMillis() + seconds * 1000L)) }
    Toast.makeText(ctx, "Test alarm in $seconds seconds. Lock the phone to see the alarm screen.", Toast.LENGTH_LONG).show()
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(st: AppState, onSetup: () -> Unit, bottomBar: @Composable () -> Unit) {
    val ctx = LocalContext.current
    val s = st.settings
    fun set(change: (Settings) -> Settings) = Store.update(ctx) { it.copy(settings = change(it.settings)) }
    var volTick by remember { mutableIntStateOf(0) }
    LifecycleResumeEffect(Unit) { volTick++; onPauseOrDispose { } }

    Scaffold(topBar = { TopAppBar(title = { Text("Settings") }) }, bottomBar = bottomBar) { pad ->
        Column(Modifier.padding(pad).fillMaxSize().verticalScroll(rememberScrollState())) {
            Row(
                Modifier.padding(12.dp).fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(MaterialTheme.colorScheme.surfaceContainerHigh)
                    .clickable(onClick = onSetup).padding(16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text("Setup check", fontWeight = FontWeight.SemiBold)
                    Text("Permissions and phone settings that can stop alarms", style = MaterialTheme.typography.bodySmall)
                }
                Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null)
            }

            SectionTitle("Alarm volume")
            SwitchRow("Lock alarm volume", s.lockVolume,
                "Sets the phone's alarm volume before and while alarms ring, and puts it back if something lowers it.") { v -> set { it.copy(lockVolume = v) } }
            if (s.lockVolume) VolumeStepSlider(s.lockPercent) { p -> set { it.copy(lockPercent = p) } }
            val r = remember(volTick) { VolumeGuard.range(ctx) }
            val cur = remember(volTick, st) { VolumeGuard.current(ctx) }
            Row(Modifier.padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("Phone's alarm volume now: step $cur of ${r.max}", style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                if (s.lockVolume && cur != Volume.percentToIndex(s.lockPercent, r.min, r.max)) {
                    FilledTonalButton({ VolumeGuard.set(ctx, Volume.percentToIndex(s.lockPercent, r.min, r.max)); volTick++ }) { Text("Apply now") }
                }
            }
            Text("Alarms without their own volume follow this setting. Turn on “Custom volume” in an alarm to override it.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(16.dp, 4.dp))

            SectionTitle("Ringing")
            IntSlider("Snooze length", s.snoozeMinutes, 1..30, 1, { "$it min" }) { v -> set { it.copy(snoozeMinutes = v) } }
            IntSlider("Stop ringing after", s.autoSilenceMinutes, 0..30, 1, { if (it == 0) "Never" else "$it min" }) { v -> set { it.copy(autoSilenceMinutes = v) } }
            if (s.autoSilenceMinutes > 0) {
                Row(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("Then", style = MaterialTheme.typography.bodyMedium)
                    FilterChip(s.autoSilenceAction == TimeoutAction.DISMISS, { set { it.copy(autoSilenceAction = TimeoutAction.DISMISS) } }, { Text("Dismiss") })
                    FilterChip(s.autoSilenceAction == TimeoutAction.SNOOZE, { set { it.copy(autoSilenceAction = TimeoutAction.SNOOZE) } }, { Text("Snooze") })
                }
            }
            SwitchRow("Vibrate", s.vibrate) { v -> set { it.copy(vibrate = v) } }

            SectionTitle("Notifications")
            IntSlider("Show upcoming alarms", s.upcomingHours, 0..12, 1, { if (it == 0) "Off" else "$it h ahead" }) { v -> set { it.copy(upcomingHours = v) } }

            SectionTitle("Sounds")
            SwitchRow("Limit imported file size", s.importCapEnabled, "Bigger files ask first: import anyway, link instead, or skip.") { v -> set { it.copy(importCapEnabled = v) } }
            if (s.importCapEnabled) IntSlider("Import limit", s.importCapMb, 5..200, 5, { "$it MB" }) { v -> set { it.copy(importCapMb = v) } }
            SwitchRow("Include phone sounds in “All sounds”", s.includeSystemInAll) { v -> set { it.copy(includeSystemInAll = v) } }
            OutlinedButton({ thread { SoundLibrary.refreshSystemSounds(ctx) } }, Modifier.padding(horizontal = 16.dp)) {
                Icon(Icons.Default.Refresh, null); Spacer(Modifier.width(6.dp)); Text("Re-scan phone sounds")
            }

            SectionTitle("Backup & transfer")
            BackupSection()

            SectionTitle("About")
            Text("LoopAlarm ${BuildConfig.VERSION_NAME}", Modifier.padding(horizontal = 16.dp))
            Text("Alarms and sounds are stored on this phone only. Uninstalling the app deletes them.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(16.dp, 4.dp, 16.dp, 24.dp))
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SetupScreen(onDone: () -> Unit) {
    val ctx = LocalContext.current
    var tick by remember { mutableIntStateOf(0) }
    LifecycleResumeEffect(Unit) { tick++; onPauseOrDispose { } }
    val checks = remember(tick) { Health.checks(ctx) }
    val notifLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { tick++ }

    Scaffold(topBar = {
        TopAppBar(title = { Text("Setup check") }, navigationIcon = { IconButton(onDone) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") } })
    }) { pad ->
        Column(Modifier.padding(pad).fillMaxSize().verticalScroll(rememberScrollState())) {
            val bad = checks.count { it.level == Health.Level.BAD }
            Text(
                if (bad == 0) "Nothing is blocking alarms. Run a test alarm to be sure." else "$bad problem${if (bad == 1) "" else "s"} could stop alarms from ringing.",
                style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(16.dp),
            )
            Button({ scheduleTestAlarm(ctx) }, Modifier.fillMaxWidth().padding(horizontal = 16.dp)) { Text("Test alarm in 30 seconds") }
            Spacer(Modifier.height(8.dp))
            for (c in checks) {
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                Row(Modifier.padding(16.dp), verticalAlignment = Alignment.Top) {
                    val color = when (c.level) { Health.Level.OK -> Good; Health.Level.WARN -> Warn; Health.Level.BAD -> MaterialTheme.colorScheme.error }
                    Spacer(Modifier.padding(top = 6.dp).size(12.dp).clip(CircleShape).background(color))
                    Column(Modifier.weight(1f).padding(start = 12.dp)) {
                        Text(c.title, fontWeight = FontWeight.SemiBold)
                        Text(c.detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        if (c.level != Health.Level.OK && c.fix != null && c.fixLabel != null) {
                            OutlinedButton({
                                val needsRuntimeAsk = c.title == "Notifications" && Build.VERSION.SDK_INT >= 33 &&
                                    ctx.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED
                                if (needsRuntimeAsk) notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                                else try { ctx.startActivity(c.fix.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } catch (_: ActivityNotFoundException) {
                                    Toast.makeText(ctx, "This phone has no such settings page. Look in the app's settings.", Toast.LENGTH_LONG).show()
                                }
                            }, Modifier.padding(top = 6.dp)) { Text(c.fixLabel) }
                        }
                        if (c.title == "Alarm volume" && c.level == Health.Level.WARN) {
                            OutlinedButton({
                                VolumeGuard.nextTargetIndex(ctx)?.let { VolumeGuard.set(ctx, it) } ?: run {
                                    val st = Store.get(ctx); val r = VolumeGuard.range(ctx)
                                    if (st.settings.lockVolume) VolumeGuard.set(ctx, Volume.percentToIndex(st.settings.lockPercent, r.min, r.max))
                                }
                                tick++
                            }, Modifier.padding(top = 6.dp)) { Text("Fix now") }
                        }
                    }
                }
            }
            Text("Force-stopping LoopAlarm from Android's app settings cancels all alarms until you open it again. Android does this for every app; no app can prevent it.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(16.dp))
        }
    }
}

