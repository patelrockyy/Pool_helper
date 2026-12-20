package com.example

import android.content.Context
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ApplicationProvider
import com.example.solver.GameMode
import com.example.solver.SimpleShotType
import com.example.ui.screens.HomeScreen
import com.example.ui.theme.PlatoPoolTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ExampleRobolectricTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    fun `app name matches short launcher branding`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val appName = context.getString(R.string.app_name)
        assertEquals("Plato Pool", appName)
    }

    @Test
    fun `home screen renders game mode, 3 shot types, and start assistant button`() {
        composeTestRule.setContent {
            PlatoPoolTheme {
                HomeScreen(
                    gameMode = GameMode.EIGHT_BALL,
                    selectedShotType = SimpleShotType.NORMAL,
                    isAssistantRunning = false,
                    hasOverlayPermission = true,
                    onSelectGameMode = {},
                    onSelectShotType = {},
                    onStartAssistant = {},
                    onStopAssistant = {},
                    onRequestOverlayPermission = {}
                )
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("mode_eight_ball_chip").assertIsDisplayed()
        composeTestRule.onNodeWithTag("mode_nine_ball_chip").assertIsDisplayed()
        composeTestRule.onNodeWithTag("shot_normal_chip").assertIsDisplayed()
        composeTestRule.onNodeWithTag("shot_kickshot_chip").assertIsDisplayed()
        composeTestRule.onNodeWithTag("shot_bank_chip").assertIsDisplayed()
        composeTestRule.onNodeWithTag("start_assistant_button").performScrollTo().assertIsDisplayed()
    }
}
