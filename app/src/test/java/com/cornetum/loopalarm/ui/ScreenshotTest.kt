package com.cornetum.loopalarm.ui

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import android.widget.FrameLayout
import android.widget.RemoteViews
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import com.cornetum.loopalarm.R
import com.cornetum.loopalarm.core.Alarm
import com.cornetum.loopalarm.core.AppState
import com.cornetum.loopalarm.core.Bulk
import com.cornetum.loopalarm.core.Pool
import com.cornetum.loopalarm.core.PoolEntry
import com.cornetum.loopalarm.core.Pools
import com.cornetum.loopalarm.core.Sound
import com.cornetum.loopalarm.core.SoundChoice
import com.cornetum.loopalarm.core.SoundSource
import com.cornetum.loopalarm.data.BuiltinSounds
import com.cornetum.loopalarm.data.Store
import com.cornetum.loopalarm.system.RingService
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/**
 * Renders each screen to build/screenshots/<name>.png using Robolectric's real graphics.
 * Not a pass/fail test: it's for looking at layouts without a phone. Run with
 * `./gradlew testDebugUnitTest --tests '*ScreenshotTest*'`.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "w411dp-h891dp-xxhdpi")
class ScreenshotTest {
    @get:Rule val compose = createComposeRule()
    private lateinit var app: Application

    private val outDir = File("build/screenshots").apply { mkdirs() }

    private val sample: AppState by lazy {
        val now = System.currentTimeMillis()
        val sounds = BuiltinSounds.all + listOf(
            Sound("s1", "Ocean Foghorn", SoundSource.IMPORTED, "s1.mp3", 34_000, "audio/mpeg", 812_000, gainPct = 140, playable = true),
            Sound("s2", "Rooster (field recording)", SoundSource.IMPORTED, "s2.ogg", 12_000, "audio/ogg", 240_000, playable = true),
            Sound("s3", "Drum Loop 128bpm", SoundSource.LINKED, "content://x/drum.flac", 95_000, "audio/flac", 9_800_000, playable = true),
            Sound("s4", "Old ringtone.wma", SoundSource.LINKED, "content://x/old.wma", 8_000, "audio/x-ms-wma", 120_000, playable = false),
            Sound("sys-Argon.ogg", "Argon", SoundSource.SYSTEM, "content://media/internal/audio/media/1", 6_000, "audio/ogg", 40_000, playable = true),
            Sound("sys-Helium.ogg", "Helium", SoundSource.SYSTEM, "content://media/internal/audio/media/2", 5_000, "audio/ogg", 38_000, playable = true),
        )
        val pool = Pool("p1", "Weekday mix", listOf(PoolEntry("s1", 3, 140), PoolEntry("s2"), PoolEntry("builtin-rising", 2, 120), PoolEntry("s2", 1, 80)))
        val bulk = Bulk.create(5 * 60, 6 * 60, 15, setOf(1, 2, 3, 4, 5), "Get up", SoundChoice.FromPool("p1"), null, now)
        val extra = listOf(
            Alarm("a1", 7, 30, setOf(6, 7), label = "Weekend", sound = SoundChoice.One("s1"), volumeOverride = 60, anchor = now),
            Alarm("a2", 13, 0, emptySet(), enabled = false, label = "Nap", sound = SoundChoice.FromPool(Pools.SYSTEM), anchor = now),
        )
        AppState(alarms = bulk + extra, sounds = sounds, pools = listOf(pool))
    }

    @Before fun setUp() {
        app = ApplicationProvider.getApplicationContext()
        Store.resetForTests()
        Store.init(app)
        Store.updateQuietly(app) { sample }
    }

    private fun shot(name: String, content: @Composable () -> Unit) {
        compose.setContent { LoopAlarmTheme { content() } }
        compose.waitForIdle()
        save(name, compose.onRoot().captureToImage().asAndroidBitmap())
    }

    /** Dialogs live in their own window, so capture that window instead of the screen root. */
    private fun dialogShot(name: String) {
        compose.waitForIdle()
        save(name, compose.onNode(isDialog()).captureToImage().asAndroidBitmap())
    }

    private fun save(name: String, bmp: Bitmap) =
        File(outDir, "$name.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }

    private val noBar: @Composable () -> Unit = {}

    @Test fun alarms() = shot("01-alarms") { AlarmsScreen(sample, {}, {}, {}, noBar) }
    @Test fun editor() = shot("02-alarm-editor") { AlarmEditor(sample, "a1") {} }
    @Test fun bulk() = shot("03-bulk-creator") { BulkCreator(sample) {} }
    @Test fun sounds() = shot("04-sounds") { SoundsScreen(sample, noBar) }
    @Test fun pools() = shot("05-pools") { PoolsScreen(sample, {}, noBar) }
    @Test fun poolEditor() = shot("06-pool-editor") { PoolEditor(sample, "p1") {} }
    @Test fun settings() = shot("07-settings") { SettingsScreen(sample, {}, noBar) }
    @Test fun setup() = shot("08-setup-check") { SetupScreen {} }

    @Test fun ring() = shot("09-ring-screen") {
        val now = System.currentTimeMillis()
        RingScreen(
            RingService.RingInfo("a1", "Get up", "Ocean Foghorn", now, now + 4 * 60_000 + 12_000, 5, false, 6, 1, 7, false),
            now, {}, {}, {}, {}, skipRest = 4 to 3,
        )
    }

    @Test fun ringUnlocked() = shot("10-ring-screen-volume-unlocked") {
        val now = System.currentTimeMillis()
        RingScreen(
            RingService.RingInfo("a1", "Get up", "Rooster (field recording)", now, now + 3 * 60_000, 5, true, 4, 1, 7, true),
            now, {}, {}, {}, {},
        )
    }

    @Test fun exportDialog() {
        compose.setContent { LoopAlarmTheme { androidx.compose.foundation.layout.Column { BackupSection() } } }
        compose.onNodeWithText("Export…").performClick()
        dialogShot("13-export-dialog")
    }

    /** The upcoming-alarm notification's expanded layout, drawn on a notification-coloured card. */
    @Test fun upcomingNotification() {
        val d = app.resources.displayMetrics.density
        val rv = RemoteViews(app.packageName, R.layout.notif_upcoming_big).apply {
            setTextViewText(R.id.n_time, "5:15 AM"); setTextViewText(R.id.n_label, "Get up")
            setTextViewText(R.id.n_sub, "in 1 h 42 min"); setTextViewText(R.id.n_button, "Skip")
        }
        val parent = FrameLayout(app).apply { setBackgroundColor(0xFF2B2B33.toInt()); setPadding((16 * d).toInt(), (12 * d).toInt(), (16 * d).toInt(), (16 * d).toInt()) }
        parent.addView(rv.apply(app, parent))
        val w = (380 * d).toInt()
        parent.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
        parent.layout(0, 0, parent.measuredWidth, parent.measuredHeight)
        val bmp = Bitmap.createBitmap(parent.measuredWidth, parent.measuredHeight, Bitmap.Config.ARGB_8888)
        parent.draw(Canvas(bmp))
        File(outDir, "11-upcoming-notification.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }
}
