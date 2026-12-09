package com.cornetum.loopalarm.ui

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.cornetum.loopalarm.R
import com.cornetum.loopalarm.data.Store
import com.cornetum.loopalarm.system.Scheduler
import com.cornetum.loopalarm.system.SoundLibrary
import com.cornetum.loopalarm.system.VolumeGuard
import kotlinx.coroutines.flow.MutableStateFlow
import kotlin.concurrent.thread

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        thread(name = "system-sounds") { SoundLibrary.refreshSystemSounds(applicationContext) }
        handleOpen(intent)
        setContent { LoopAlarmTheme { App() } }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleOpen(intent)
    }

    /** An upcoming-alarm notification was tapped: show that alarm. */
    private fun handleOpen(intent: Intent?) {
        intent?.getStringExtra(EXTRA_OPEN_ALARM)?.let { openRequest.value = it }
        intent?.removeExtra(EXTRA_OPEN_ALARM)
    }

    companion object {
        const val EXTRA_OPEN_ALARM = "openAlarm"
        val openRequest = MutableStateFlow<String?>(null)
    }

    override fun onResume() {
        super.onResume()
        // Cheap and idempotent: re-register alarms, and fix the alarm volume while we're
        // visible (Android always allows that from a visible app).
        Scheduler.sync(applicationContext)
        VolumeGuard.checkAhead(applicationContext)
    }
}

/** Screens above the tab bar. Kept as a simple stack: no navigation library needed. */
private sealed interface Screen {
    data class EditAlarm(val id: String?) : Screen
    data object Bulk : Screen
    data class EditPool(val id: String) : Screen
    data object Setup : Screen
}

@Composable
private fun App() {
    val ctx = LocalContext.current
    val st by Store.state.collectAsStateWithLifecycle()
    var stack by remember { mutableStateOf(listOf<Screen>()) }
    var tab by rememberSaveable { mutableIntStateOf(0) }
    fun push(s: Screen) { stack = stack + s }
    fun pop() { stack = stack.dropLast(1) }
    BackHandler(stack.isNotEmpty()) { pop() }

    val open by MainActivity.openRequest.collectAsStateWithLifecycle()
    LaunchedEffect(open, st) {
        val id = open ?: return@LaunchedEffect
        MainActivity.openRequest.value = null
        if (st.alarm(id) != null) { tab = 0; stack = listOf(Screen.EditAlarm(id)) }
    }

    // Ask for notification permission once (Android 13+). Without it there's no alarm screen.
    val askNotif = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
    LaunchedEffect(Unit) {
        if (Build.VERSION.SDK_INT >= 33 && ctx.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            askNotif.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    val bottomBar: @Composable () -> Unit = {
        NavigationBar {
            NavigationBarItem(tab == 0, { tab = 0 }, { Icon(painterResource(R.drawable.ic_alarm), null) }, label = { Text("Alarms") })
            NavigationBarItem(tab == 1, { tab = 1 }, { Icon(painterResource(R.drawable.ic_music), null) }, label = { Text("Sounds") })
            NavigationBarItem(tab == 2, { tab = 2 }, { Icon(painterResource(R.drawable.ic_layers), null) }, label = { Text("Pools") })
            NavigationBarItem(tab == 3, { tab = 3 }, { Icon(Icons.Default.Settings, null) }, label = { Text("Settings") })
        }
    }

    when (val top = stack.lastOrNull()) {
        is Screen.EditAlarm -> AlarmEditor(st, top.id, ::pop)
        Screen.Bulk -> BulkCreator(st, ::pop)
        is Screen.EditPool -> PoolEditor(st, top.id, ::pop)
        Screen.Setup -> SetupScreen(::pop)
        null -> when (tab) {
            0 -> AlarmsScreen(st, { push(Screen.EditAlarm(it)) }, { push(Screen.Bulk) }, { push(Screen.Setup) }, bottomBar)
            1 -> SoundsScreen(st, bottomBar)
            2 -> PoolsScreen(st, { push(Screen.EditPool(it)) }, bottomBar)
            else -> SettingsScreen(st, { push(Screen.Setup) }, bottomBar)
        }
    }
}
