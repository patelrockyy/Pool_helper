package com.example

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.HelpOutline
import androidx.compose.material.icons.filled.Analytics
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Science
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.example.capture.AssistantForegroundService
import com.example.capture.MediaProjectionPermissionHolder
import com.example.ui.MainViewModel
import com.example.ui.screens.CalibrationLabScreen
import com.example.ui.screens.HelpScreen
import com.example.ui.screens.HomeScreen
import com.example.ui.screens.SandboxScreen
import com.example.ui.screens.SettingsScreen
import com.example.ui.theme.PlatoPoolTheme

object Routes {
    const val HOME = "home"
    const val SANDBOX = "sandbox"
    const val CALIBRATION = "calibration"
    const val SETTINGS = "settings"
    const val HELP = "help"
}

private data class NavTab(
    val route: String,
    val label: String,
    val icon: ImageVector
)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            PlatoPoolTheme(darkTheme = true) {
                PlatoPoolApp()
            }
        }
    }
}

@Composable
fun PlatoPoolApp(viewModel: MainViewModel = viewModel()) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val navController = rememberNavController()

    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val calibrationReport by viewModel.calibrationReport.collectAsStateWithLifecycle()
    val observations by viewModel.observations.collectAsStateWithLifecycle()
    val sandbox by viewModel.sandbox.collectAsStateWithLifecycle()
    val videoLab by viewModel.videoLab.collectAsStateWithLifecycle()
    val isAssistantRunning by viewModel.isAssistantRunning.collectAsStateWithLifecycle()

    var hasOverlayPermission by remember {
        mutableStateOf(Settings.canDrawOverlays(context))
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                hasOverlayPermission = Settings.canDrawOverlays(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val mediaProjectionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK && result.data != null) {
            MediaProjectionPermissionHolder.resultCode = result.resultCode
            MediaProjectionPermissionHolder.resultData = result.data
            AssistantForegroundService.start(context)
        }
    }

    val notificationLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { _ ->
        val mgr = context.getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        mediaProjectionLauncher.launch(mgr.createScreenCaptureIntent())
    }

    fun requestOverlaySettings() {
        val intent = Intent(
            Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
            Uri.parse("package:${context.packageName}")
        )
        context.startActivity(intent)
    }

    fun startFloatingAssistantFlow() {
        if (!Settings.canDrawOverlays(context)) {
            requestOverlaySettings()
            return
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS)
            != PackageManager.PERMISSION_GRANTED
        ) {
            notificationLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            return
        }
        val mgr = context.getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        mediaProjectionLauncher.launch(mgr.createScreenCaptureIntent())
    }

    val tabs = listOf(
        NavTab(Routes.HOME, "Home", Icons.Default.Home),
        NavTab(Routes.SANDBOX, "Sandbox", Icons.Default.Analytics),
        NavTab(Routes.CALIBRATION, "Lab", Icons.Default.Science),
        NavTab(Routes.SETTINGS, "Settings", Icons.Default.Settings),
        NavTab(Routes.HELP, "Help", Icons.AutoMirrored.Filled.HelpOutline)
    )

    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route ?: Routes.HOME

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        contentWindowInsets = WindowInsets.safeDrawing,
        bottomBar = {
            NavigationBar(windowInsets = WindowInsets.navigationBars) {
                tabs.forEach { tab ->
                    NavigationBarItem(
                        selected = currentRoute == tab.route,
                        onClick = {
                            navController.navigate(tab.route) {
                                popUpTo(Routes.HOME) { saveState = true }
                                launchSingleTop = true
                                restoreState = true
                            }
                        },
                        icon = { Icon(tab.icon, contentDescription = tab.label) },
                        label = { Text(tab.label) }
                    )
                }
            }
        }
    ) { innerPadding ->
        NavHost(
            navController = navController,
            startDestination = Routes.HOME,
            modifier = Modifier.padding(innerPadding)
        ) {
            composable(Routes.HOME) {
                HomeScreen(
                    calibrationReport = calibrationReport,
                    isAssistantRunning = isAssistantRunning,
                    hasOverlayPermission = hasOverlayPermission,
                    onStartAssistant = ::startFloatingAssistantFlow,
                    onStopAssistant = { AssistantForegroundService.stop(context) },
                    onRequestOverlayPermission = ::requestOverlaySettings,
                    onOpenSandbox = { navController.navigate(Routes.SANDBOX) },
                    onOpenCalibrationLab = { navController.navigate(Routes.CALIBRATION) },
                    onOpenSettings = { navController.navigate(Routes.SETTINGS) },
                    onOpenHelp = { navController.navigate(Routes.HELP) }
                )
            }
            composable(Routes.SANDBOX) {
                SandboxScreen(
                    sandbox = sandbox,
                    onSelectPreset = viewModel::loadSandboxPreset,
                    onSelectObjective = viewModel::setSandboxObjective,
                    onMoveBall = viewModel::moveSandboxBall,
                    onSolve = viewModel::solveSandbox,
                    onSelectSolution = viewModel::selectSandboxSolution
                )
            }
            composable(Routes.CALIBRATION) {
                CalibrationLabScreen(
                    report = calibrationReport,
                    videoLab = videoLab,
                    observations = observations,
                    onUpdateVideoOptions = viewModel::updateVideoTagOptions,
                    onVideoPicked = viewModel::analyzeVideoUri,
                    onCommitExtractedShots = viewModel::commitExtractedShots,
                    onRunCrossValidation = viewModel::runCrossValidation,
                    onDeleteObservation = viewModel::deleteObservation,
                    onResetCalibration = viewModel::resetCalibration
                )
            }
            composable(Routes.SETTINGS) {
                SettingsScreen(
                    settings = settings,
                    onUpdate = viewModel::updateSettings
                )
            }
            composable(Routes.HELP) {
                HelpScreen()
            }
        }
    }
}
