package com.example

import android.content.Context
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ApplicationProvider
import com.example.calibration.CalibrationMaturity
import com.example.calibration.CalibrationReport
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
    fun `home screen renders primary assistant launch control and calibration status`() {
        val report = CalibrationReport(
            maturity = CalibrationMaturity.UNCALIBRATED_PRIOR,
            totalObservations = 0,
            trainingObservations = 0,
            holdoutObservations = 0,
            meanAngleErrorDeg = null,
            meanEndpointErrorNorm = null,
            parameters = emptyList(),
            missingExperiments = listOf("No recordings imported yet.")
        )

        composeTestRule.setContent {
            PlatoPoolTheme {
                HomeScreen(
                    calibrationReport = report,
                    isAssistantRunning = false,
                    hasOverlayPermission = true,
                    onStartAssistant = {},
                    onStopAssistant = {},
                    onRequestOverlayPermission = {},
                    onOpenSandbox = {},
                    onOpenCalibrationLab = {},
                    onOpenSettings = {},
                    onOpenHelp = {}
                )
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("start_assistant_button").assertIsDisplayed()
        composeTestRule.onNodeWithTag("nav_sandbox_tile").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag("nav_lab_tile").performScrollTo().assertIsDisplayed()
    }
}
