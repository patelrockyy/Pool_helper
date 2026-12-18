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
import com.example.calibration.CalibrationMaturity
import com.example.calibration.CalibrationRepository
import com.example.floating.FloatingAssistantController
import com.example.physics.TableGeometry
import com.example.ranking.RankedSolution
import com.example.ranking.ShotRanker
import com.example.settings.AppSettings
import com.example.settings.SettingsRepository
import com.example.solver.ShotObjective
import com.example.solver.ShotSolver
import com.example.vision.BallTracker
import com.example.vision.HudDetector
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
 * Foreground service (mediaProjection) running offline table capture,
 * trajectory solving, and the floating assistant overlay over Plato Pool.
 */
class AssistantForegroundService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private lateinit var settingsRepo: SettingsRepository
    private lateinit var calibrationRepo: CalibrationRepository
    private lateinit var screenCapture: ScreenCaptureManager
    private lateinit var floatingController: FloatingAssistantController

    private val geometry = TableGeometry()
    private val tableDetector = TableDetector()
    private val ballTracker = BallTracker(geometry)
    private val hudDetector = HudDetector(geometry)

    private var currentSettings = AppSettings()
    private var currentSolutions: List<RankedSolution> = emptyList()
    private var selectedSolutionIdx = 0
    private var lastBounds: TableScreenBounds? = null
    private var lastPhase: ShotPhase = ShotPhase.UNKNOWN
    private var pollingJob: Job? = null

    override fun onCreate() {
        super.onCreate()
        settingsRepo = SettingsRepository(applicationContext)
        calibrationRepo = CalibrationRepository(applicationContext)
        screenCapture = ScreenCaptureManager(applicationContext)

        floatingController = FloatingAssistantController(
            context = applicationContext,
            onAnalyzeRequested = { triggerFrameAnalysis(forceRedetect = true) },
            onNextSolution = { cycleSolution(+1) },
            onPrevSolution = { cycleSolution(-1) },
            onCycleObjective = { cycleObjective() },
            onToggleGuidelines = { toggleGuidelines() },
            onStopRequested = { stopSelf() }
        )

        serviceScope.launch {
            settingsRepo.settingsFlow.collect { settings ->
                currentSettings = settings
                floatingController.applySettings(settings)
                floatingController.renderState(
                    lastBounds,
                    lastPhase,
                    currentSolutions,
                    selectedSolutionIdx,
                    currentSettings
                )
            }
        }

        serviceScope.launch {
            calibrationRepo.reportFlow.collect { /* keeps fit output warm */ }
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

        val started = screenCapture.start(resultCode, data)
        if (!started) {
            stopSelf()
            return START_NOT_STICKY
        }

        floatingController.show()
        _isRunning.value = true
        startAutoPollingLoop()
        return START_STICKY
    }

    private fun startAutoPollingLoop() {
        pollingJob?.cancel()
        pollingJob = serviceScope.launch {
            while (true) {
                delay(1100L)
                if (currentSettings.autoShotDetection || currentSettings.autoTableDetection) {
                    triggerFrameAnalysis(forceRedetect = false)
                }
            }
        }
    }

    private fun triggerFrameAnalysis(forceRedetect: Boolean) {
        serviceScope.launch {
            val bitmap = screenCapture.captureLatestBitmap() ?: return@launch
            try {
                val (bounds, tracking, ranked) = withContext(Dispatchers.Default) {
                    val b = if (currentSettings.autoTableDetection || forceRedetect) {
                        tableDetector.getCachedOrDetect(bitmap, forceRedetect = forceRedetect)
                    } else lastBounds

                    if (b == null) {
                        return@withContext Triple(null, null, emptyList<RankedSolution>())
                    }

                    val cueGuess = ballTracker.processBitmap(bitmap, b)
                    val hud = hudDetector.analyzeBitmap(
                        bitmap,
                        b,
                        cueGuess.balls.firstOrNull { it.id == 0 }
                    )
                    val updatedTracking = if (hud.aimingGuidelineDetected) {
                        cueGuess.copy(
                            shotPhase = if (cueGuess.shotPhase == ShotPhase.STATIONARY) {
                                ShotPhase.AIMING
                            } else cueGuess.shotPhase,
                            isAimingGuidelineVisible = true
                        )
                    } else cueGuess

                    // Avoid computing trajectories while balls are still moving
                    val shouldSolve = updatedTracking.shotPhase != ShotPhase.IN_PROGRESS &&
                        updatedTracking.shotPhase != ShotPhase.CUSHION_COLLISION &&
                        (currentSettings.autoTrajectoryCalculation || forceRedetect)

                    val solutions = if (shouldSolve && updatedTracking.balls.size >= 2) {
                        val engine = calibrationRepo.buildPhysicsEngine(geometry)
                        val solver = ShotSolver(geometry, engine)
                        val ranker = ShotRanker(engine)
                        val candidates = solver.solve(
                            balls = updatedTracking.balls,
                            config = currentSettings.toSolverConfig()
                        )
                        val maturity = calibrationRepo.currentFit.value.maturity
                        val maxCount = if (currentSettings.alternativeTrajectories) 6 else 1
                        ranker.rank(candidates, updatedTracking.balls, maturity, maxResults = maxCount)
                    } else {
                        currentSolutions
                    }

                    Triple(b, updatedTracking, solutions)
                }

                lastBounds = bounds
                if (tracking != null) {
                    lastPhase = tracking.shotPhase
                }
                if (ranked.isNotEmpty() || forceRedetect) {
                    currentSolutions = ranked
                    selectedSolutionIdx = 0
                }
                floatingController.renderState(
                    lastBounds,
                    lastPhase,
                    currentSolutions,
                    selectedSolutionIdx,
                    currentSettings
                )
            } finally {
                bitmap.recycle()
            }
        }
    }

    private fun cycleSolution(delta: Int) {
        if (currentSolutions.isEmpty()) return
        selectedSolutionIdx = (selectedSolutionIdx + delta + currentSolutions.size) % currentSolutions.size
        floatingController.renderState(
            lastBounds,
            lastPhase,
            currentSolutions,
            selectedSolutionIdx,
            currentSettings
        )
    }

    private fun cycleObjective() {
        val options = listOf(
            ShotObjective.AUTOMATIC,
            ShotObjective.NORMAL,
            ShotObjective.KICKSHOT,
            ShotObjective.EPIC_SHOT,
            ShotObjective.TRICKSHOT_BANK,
            ShotObjective.TRICKSHOT_COMBO
        )
        val idx = options.indexOf(currentSettings.preferredObjective)
        val next = options[(idx + 1) % options.size]
        serviceScope.launch {
            settingsRepo.updateSettings { it.copy(preferredObjective = next) }
            triggerFrameAnalysis(forceRedetect = false)
        }
    }

    private fun toggleGuidelines() {
        serviceScope.launch {
            settingsRepo.updateSettings { it.copy(extendedGuidelines = !it.extendedGuidelines) }
        }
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
            val nm = getSystemService(NotificationManager::class.java)
            nm.createNotificationChannel(channel)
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
