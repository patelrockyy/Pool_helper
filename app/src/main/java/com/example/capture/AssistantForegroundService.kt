package com.example.capture

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import com.example.MainActivity
import com.example.R
import com.example.floating.FloatingAssistantController
import com.example.physics.PocketId
import com.example.physics.TableGeometry
import com.example.settings.AppSettings
import com.example.settings.SettingsRepository
import com.example.solver.SimpleShotSolver
import com.example.solver.SimpleShotType
import com.example.solver.SimpleSolveResult
import com.example.spin.SpinType
import com.example.vision.BallTracker
import com.example.vision.DetectedBallInfo
import com.example.vision.ShotPhase
import com.example.vision.TableDetector
import com.example.vision.TableScreenBounds
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Foreground mediaProjection service driving live Plato Pool table detection,
 * instant (< 2ms) Normal / Kickshot / Bank Shot calculation, and the 1:1 aligned floating overlay.
 */
class AssistantForegroundService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private lateinit var settingsRepo: SettingsRepository
    private lateinit var screenCapture: ScreenCaptureManager
    private lateinit var floatingController: FloatingAssistantController

    private val geometry = TableGeometry()
    private val tableDetector = TableDetector()
    private val ballTracker = BallTracker(geometry)

    private var currentSettings = AppSettings()
    private var lastScreenBounds: TableScreenBounds? = null
    private var lastBalls: List<DetectedBallInfo> = emptyList()
    private var selectedTargetBallId: Int? = null
    private var selectedPocket: PocketId = PocketId.TOP_RIGHT
    private var lastSolveResult: SimpleSolveResult? = null
    private var pollingJob: Job? = null

    override fun onCreate() {
        super.onCreate()
        settingsRepo = SettingsRepository(applicationContext)
        screenCapture = ScreenCaptureManager(applicationContext)

        floatingController = FloatingAssistantController(
            context = applicationContext,
            onScanRequested = { triggerFrameScan(forceRedetect = true) },
            onSelectBall = { ballId ->
                selectedTargetBallId = ballId
                recomputeInstant()
            },
            onSelectPocket = { pocketId ->
                selectedPocket = pocketId
                recomputeInstant()
            },
            onSelectShotType = { shotType ->
                currentSettings = currentSettings.copy(selectedShotType = shotType)
                serviceScope.launch { settingsRepo.updateSettings { it.copy(selectedShotType = shotType) } }
                recomputeInstant()
            },
            onSelectSpin = { spin ->
                currentSettings = currentSettings.copy(selectedSpin = spin)
                serviceScope.launch { settingsRepo.updateSettings { it.copy(selectedSpin = spin) } }
                recomputeInstant()
            },
            onOpacityChanged = { alpha ->
                serviceScope.launch { settingsRepo.updateSettings { it.copy(floatingPanelTransparency = alpha) } }
            },
            onWidthChanged = { widthDp ->
                serviceScope.launch { settingsRepo.updateSettings { it.copy(floatingPanelWidthDp = widthDp) } }
            },
            onStopRequested = { stopSelf() }
        )

        serviceScope.launch {
            settingsRepo.settingsFlow.collect { settings ->
                val physicsChanged = settings.cushionAngleLossScale != currentSettings.cushionAngleLossScale ||
                    settings.sidespinScale != currentSettings.sidespinScale
                currentSettings = settings
                if (physicsChanged) {
                    recomputeInstant()
                } else {
                    pushUi()
                }
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopSelf()
            return START_NOT_STICKY
        }

        createNotificationChannel()
        startForeground(NOTIFICATION_ID, buildNotification())

        val resultCode = MediaProjectionPermissionHolder.resultCode
        val data = MediaProjectionPermissionHolder.resultData
        if (resultCode == null || data == null) {
            stopSelf()
            return START_NOT_STICKY
        }

        if (!screenCapture.start(resultCode, data)) {
            stopSelf()
            return START_NOT_STICKY
        }

        floatingController.show(currentSettings)
        _isRunning.value = true
        startLiveWatchLoop()
        return START_STICKY
    }

    private fun startLiveWatchLoop() {
        pollingJob?.cancel()
        pollingJob = serviceScope.launch {
            delay(300L)
            while (true) {
                if (currentSettings.autoDetectTable) {
                    triggerFrameScan(forceRedetect = false)
                }
                delay(750L)
            }
        }
    }

    private fun triggerFrameScan(forceRedetect: Boolean) {
        serviceScope.launch {
            val bitmap = screenCapture.captureLatestBitmap() ?: return@launch
            try {
                val (screenBounds, tracking) = withContext(Dispatchers.Default) {
                    val rawBounds = tableDetector.getCachedOrDetect(bitmap, forceRedetect = forceRedetect)
                        ?: return@withContext (null to null)

                    val track = ballTracker.processBitmap(
                        bitmap = bitmap,
                        bounds = rawBounds,
                        gameMode = currentSettings.gameMode
                    )
                    // Scale coordinates from downscaled CV bitmap -> real physical screen pixels for 1:1 overlay!
                    val fullBounds = rawBounds.scaleToScreen(
                        screenCapture.realWidthPx,
                        screenCapture.realHeightPx
                    )
                    fullBounds to track
                }

                if (screenBounds != null) {
                    lastScreenBounds = screenBounds
                }
                if (tracking != null && tracking.shotPhase != ShotPhase.IN_PROGRESS) {
                    val previousSelectedPos = selectedTargetBallId?.let { id ->
                        lastBalls.firstOrNull { it.id == id }?.position
                    }
                    lastBalls = tracking.detectedInfo

                    // Keep user's manually chosen ball locked if it still exists near its old spot;
                    // NEVER auto-select a new target ball on the user's behalf.
                    val selId = selectedTargetBallId
                    if (selId != null && lastBalls.none { it.id == selId }) {
                        val rematch = if (previousSelectedPos != null) {
                            lastBalls.filter { it.id != 0 }
                                .minByOrNull { it.position.distanceTo(previousSelectedPos) }
                                ?.takeIf { it.position.distanceTo(previousSelectedPos) < 0.16f }
                        } else null
                        selectedTargetBallId = rematch?.id
                    }
                    recomputeInstant()
                } else if (screenBounds == null && forceRedetect) {
                    lastScreenBounds = null
                    lastSolveResult = null
                    pushUi()
                }
            } finally {
                bitmap.recycle()
            }
        }
    }

    private fun recomputeInstant() {
        val targetId = selectedTargetBallId
        if (targetId == null || lastBalls.none { it.id == 0 } || lastBalls.none { it.id == targetId }) {
            lastSolveResult = null
            pushUi()
            return
        }
        val solver = SimpleShotSolver(
            geometry = geometry,
            angleLossScale = currentSettings.cushionAngleLossScale,
            sidespinScale = currentSettings.sidespinScale
        )
        lastSolveResult = solver.solve(
            balls = lastBalls.map { it.toBallState() },
            targetBallId = targetId,
            requestedPocket = selectedPocket,
            shotType = currentSettings.selectedShotType,
            spin = currentSettings.selectedSpin
        )
        pushUi()
    }

    private fun pushUi() {
        floatingController.renderState(
            bounds = lastScreenBounds,
            balls = lastBalls,
            selectedBallId = selectedTargetBallId,
            requestedPocket = selectedPocket,
            result = lastSolveResult,
            settings = currentSettings
        )
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                getString(R.string.notification_channel_name),
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = getString(R.string.notification_channel_desc)
            }
            getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        }
    }

    private fun buildNotification(): Notification {
        val openIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE
        )
        val stopIntent = PendingIntent.getService(
            this,
            1,
            Intent(this, AssistantForegroundService::class.java).apply { action = ACTION_STOP },
            PendingIntent.FLAG_IMMUTABLE
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(getString(R.string.notification_title))
            .setContentText(getString(R.string.notification_text))
            .setContentIntent(openIntent)
            .addAction(0, "Stop", stopIntent)
            .setOngoing(true)
            .build()
    }

    override fun onDestroy() {
        pollingJob?.cancel()
        floatingController.hide()
        screenCapture.stop()
        _isRunning.value = false
        serviceScope.cancel()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        private const val CHANNEL_ID = "plato_pool_assistant_channel"
        private const val NOTIFICATION_ID = 4107
        const val ACTION_STOP = "com.example.capture.STOP_ASSISTANT"

        private val _isRunning = MutableStateFlow(false)
        val isRunning = _isRunning.asStateFlow()

        fun start(context: Context) {
            val intent = Intent(context, AssistantForegroundService::class.java)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }

        fun stop(context: Context) {
            val intent = Intent(context, AssistantForegroundService::class.java).apply {
                action = ACTION_STOP
            }
            context.startService(intent)
        }
    }
}
