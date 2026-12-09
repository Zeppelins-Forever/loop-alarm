package com.cornetum.loopalarm.ui

import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeRight
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** "I'm awake" must never fire from a tap or a half-hearted drag. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w411dp-h891dp-xxhdpi")
class SlideToConfirmTest {
    @get:Rule val compose = createComposeRule()
    private var confirmed = 0

    private fun show() = compose.setContent { LoopAlarmTheme { SlideToConfirm("Slide to confirm", { confirmed++ }) } }

    @Test fun tapDoesNothing() {
        show()
        compose.onNodeWithTag("slideHandle", useUnmergedTree = true).performClick()
        compose.waitForIdle()
        assertEquals(0, confirmed)
    }

    @Test fun halfwaySlideSpringsBack() {
        show()
        compose.onNodeWithTag("slideHandle", useUnmergedTree = true).performTouchInput { swipeRight(startX = centerX, endX = centerX + 150f) }
        compose.waitForIdle()
        assertEquals(0, confirmed)
    }

    @Test fun fullSlideConfirmsOnce() {
        show()
        compose.onNodeWithTag("slideHandle", useUnmergedTree = true).performTouchInput { swipeRight(startX = centerX, endX = centerX + 2_000f) }
        compose.waitForIdle()
        assertEquals(1, confirmed)
        // A second slide after confirming must not fire again.
        compose.onNodeWithTag("slideHandle", useUnmergedTree = true).performTouchInput { swipeRight(startX = centerX, endX = centerX + 2_000f) }
        compose.waitForIdle()
        assertEquals(1, confirmed)
    }
}
