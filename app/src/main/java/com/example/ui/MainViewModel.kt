package com.example.ui

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.calibration.CalibrationMaturity
import com.example.calibration.CalibrationReport
import com.example.calibration.CalibrationRepository
import com.example.calibration.ShotObservationEntity
import com.example.calibration.ValidationRunEntity
import com.example.capture.AssistantForegroundService
import com.example.physics.BallGroup
import com.example.physics.BallState
import com.example.physics.TableGeometry
import com.example.physics.Vector2
import com.example.ranking.RankedSolution
import com.example.ranking.ShotRanker
import com.example.settings.AppSettings
import com.example.settings.SettingsRepository
import com.example.solver.ShotObjective
import com.example.solver.ShotSolver
import com.example.spin.SpinType
import com.example.videoanalysis.VideoAnalysisSummary
import com.example.videoanalysis.VideoShotAnalyzer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

enum class SandboxPreset(val label: String) {
    NORMAL("Normal Cut"),
    KICKSHOT("Blocked -> Kickshot"),
    EPIC_THREE_CUSHION("Epic 3+ Cushion"),
    BANK_TRICKSHOT("Bank Trickshot"),
    COMBO_TRICKSHOT("Combo Trickshot")
}

data class SandboxState(
    val balls: List<BallState> = presetBalls(SandboxPreset.NORMAL),
    val selectedPreset: SandboxPreset = SandboxPreset.NORMAL,
    val objectiveOverride: ShotObjective? = null,
    val solutions: List<RankedSolution> = emptyList(),
    val selectedSolutionIndex: Int = 0,
    val isSolving: Boolean = false,
    val solveDurationMs: Long = 0L
) {
    companion object {
        fun presetBalls(preset: SandboxPreset): List<BallState> = when (preset) {
            SandboxPreset.NORMAL -> listOf(
                BallState(0, Vector2(0.42f, 0.55f), group = BallGroup.CUE),
                BallState(1, Vector2(1.38f, 0.34f), group = BallGroup.TARGET),
                BallState(2, Vector2(0.95f, 0.72f), group = BallGroup.TARGET)
            )
            SandboxPreset.KICKSHOT -> listOf(
                BallState(0, Vector2(0.35f, 0.65f), group = BallGroup.CUE),
                BallState(8, Vector2(0.82f, 0.52f), group = BallGroup.EIGHT),
                BallState(3, Vector2(0.84f, 0.68f), group = BallGroup.TARGET),
                BallState(1, Vector2(1.58f, 0.25f), group = BallGroup.TARGET)
            )
            SandboxPreset.EPIC_THREE_CUSHION -> listOf(
                BallState(0, Vector2(0.36f, 0.28f), group = BallGroup.CUE),
                BallState(1, Vector2(1.66f, 0.80f), group = BallGroup.TARGET),
                BallState(8, Vector2(1.02f, 0.54f), group = BallGroup.EIGHT)
            )
            SandboxPreset.BANK_TRICKSHOT -> listOf(
                BallState(0, Vector2(0.55f, 0.55f), group = BallGroup.CUE),
                BallState(4, Vector2(1.12f, 0.32f), group = BallGroup.TARGET)
            )
            SandboxPreset.COMBO_TRICKSHOT -> listOf(
                BallState(0, Vector2(0.38f, 0.50f), group = BallGroup.CUE),
                BallState(2, Vector2(1.08f, 0.44f), group = BallGroup.TARGET),
                BallState(5, Vector2(1.56f, 0.24f), group = BallGroup.TARGET)
            )
        }
    }
}

data class VideoLabState(
    val isAnalyzing: Boolean = false,
    val progress: Float = 0f,
    val summary: VideoAnalysisSummary? = null,
    val selectedSpinTag: SpinType = SpinType.SPIN_NONE,
    val spinWasTagged: Boolean = false,
    val markAsHoldout: Boolean = false,
    val statusMessage: String? = null
)

class MainViewModel(application: Application) : AndroidViewModel(application) {
    private val settingsRepo = SettingsRepository(application)
    private val calibrationRepo = CalibrationRepository(application)
    private val videoAnalyzer = VideoShotAnalyzer(application)
    private val geometry = TableGeometry()

    val settings: StateFlow<AppSettings> = settingsRepo.settingsFlow.stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(5000),
        AppSettings()
    )

    val calibrationReport: StateFlow<CalibrationReport> = calibrationRepo.reportFlow.stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(5000),
        CalibrationReport(
            maturity = CalibrationMaturity.UNCALIBRATED_PRIOR,
            totalObservations = 0,
            trainingObservations = 0,
            holdoutObservations = 0,
            meanAngleErrorDeg = null,
            meanEndpointErrorNorm = null,
            parameters = emptyList(),
            missingExperiments = listOf("No Plato gameplay videos imported yet.")
        )
    )

    val observations: StateFlow<List<ShotObservationEntity>> = calibrationRepo.observationsFlow.stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(5000),
        emptyList()
    )

    val validationRuns: StateFlow<List<ValidationRunEntity>> = calibrationRepo.validationRunsFlow.stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(5000),
        emptyList()
    )

    val isAssistantRunning: StateFlow<Boolean> = AssistantForegroundService.isRunning

    private val _sandbox = MutableStateFlow(SandboxState())
    val sandbox: StateFlow<SandboxState> = _sandbox.asStateFlow()

    private val _videoLab = MutableStateFlow(VideoLabState())
    val videoLab: StateFlow<VideoLabState> = _videoLab.asStateFlow()

    init {
        solveSandbox()
    }

    fun updateSettings(transform: (AppSettings) -> AppSettings) {
        viewModelScope.launch {
            settingsRepo.updateSettings(transform)
        }
    }

    fun loadSandboxPreset(preset: SandboxPreset) {
        val objective = when (preset) {
            SandboxPreset.NORMAL -> ShotObjective.NORMAL
            SandboxPreset.KICKSHOT -> ShotObjective.KICKSHOT
            SandboxPreset.EPIC_THREE_CUSHION -> ShotObjective.EPIC_SHOT
            SandboxPreset.BANK_TRICKSHOT -> ShotObjective.TRICKSHOT_BANK
            SandboxPreset.COMBO_TRICKSHOT -> ShotObjective.TRICKSHOT_COMBO
        }
        _sandbox.value = SandboxState(
            balls = SandboxState.presetBalls(preset),
            selectedPreset = preset,
            objectiveOverride = objective
        )
        solveSandbox()
    }

    fun setSandboxObjective(objective: ShotObjective?) {
        _sandbox.value = _sandbox.value.copy(objectiveOverride = objective)
        solveSandbox()
    }

    fun moveSandboxBall(ballId: Int, newNormPos: Vector2) {
        val clamped = geometry.clampInsideTable(newNormPos)
        val updated = _sandbox.value.balls.map {
            if (it.id == ballId) it.copy(position = clamped) else it
        }
        _sandbox.value = _sandbox.value.copy(balls = updated)
    }

    fun selectSandboxSolution(index: Int) {
        val maxIdx = (_sandbox.value.solutions.size - 1).coerceAtLeast(0)
        _sandbox.value = _sandbox.value.copy(selectedSolutionIndex = index.coerceIn(0, maxIdx))
    }

    fun solveSandbox() {
        val current = _sandbox.value
        val activeSettings = settings.value
        val effectiveObjective = current.objectiveOverride ?: activeSettings.preferredObjective
        val solverConfig = activeSettings.toSolverConfig().copy(objective = effectiveObjective)

        _sandbox.value = current.copy(isSolving = true)
        viewModelScope.launch {
            val startMs = System.currentTimeMillis()
            val ranked = withContext(Dispatchers.Default) {
                val engine = calibrationRepo.buildPhysicsEngine(geometry)
                val solver = ShotSolver(geometry, engine)
                val ranker = ShotRanker(engine)
                val candidates = solver.solve(current.balls, solverConfig)
                val maturity = calibrationRepo.currentFit.value.maturity
                val limit = if (activeSettings.alternativeTrajectories) 6 else 1
                ranker.rank(candidates, current.balls, maturity, maxResults = limit)
            }
            val elapsed = System.currentTimeMillis() - startMs
            _sandbox.value = _sandbox.value.copy(
                solutions = ranked,
                selectedSolutionIndex = 0,
                isSolving = false,
                solveDurationMs = elapsed
            )
        }
    }

    fun updateVideoTagOptions(spin: SpinType, spinKnown: Boolean, holdout: Boolean) {
        _videoLab.value = _videoLab.value.copy(
            selectedSpinTag = spin,
            spinWasTagged = spinKnown,
            markAsHoldout = holdout
        )
    }

    fun analyzeVideoUri(uri: Uri, displayName: String) {
        val opts = _videoLab.value
        _videoLab.value = opts.copy(
            isAnalyzing = true,
            progress = 0f,
            statusMessage = "Scanning frames on-device..."
        )
        viewModelScope.launch {
            val summary = videoAnalyzer.analyzeVideo(
                videoUri = uri,
                videoDisplayName = displayName,
                defaultSpinTag = opts.selectedSpinTag,
                spinWasExplicitlyTagged = opts.spinWasTagged,
                markAsHoldout = opts.markAsHoldout,
                onProgress = { p ->
                    _videoLab.value = _videoLab.value.copy(progress = p)
                }
            )
            _videoLab.value = _videoLab.value.copy(
                isAnalyzing = false,
                progress = 1f,
                summary = summary,
                statusMessage = if (summary.extractedShots.isEmpty()) {
                    "Processed ${summary.framesProcessed} frames (${summary.activeTableFrames} table frames); no complete shots segmented."
                } else {
                    "Extracted ${summary.extractedShots.size} shot(s) from ${summary.activeTableFrames} table frames."
                }
            )
        }
    }

    fun commitExtractedShots() {
        val shots = _videoLab.value.summary?.extractedShots.orEmpty()
        if (shots.isEmpty()) return
        viewModelScope.launch {
            calibrationRepo.addValidatedObservations(shots)
            _videoLab.value = _videoLab.value.copy(
                summary = null,
                statusMessage = "Committed ${shots.size} observation(s) and refitted Plato physics."
            )
            solveSandbox()
        }
    }

    fun deleteObservation(id: Long) {
        viewModelScope.launch {
            calibrationRepo.deleteObservation(id)
        }
    }

    fun runCrossValidation() {
        viewModelScope.launch {
            val fit = calibrationRepo.refitFromDatabase()
            _videoLab.value = _videoLab.value.copy(
                statusMessage = if (fit.holdoutCount == 0) {
                    "Add at least 1 shot tagged as Holdout Validation to measure out-of-sample error."
                } else {
                    "Holdout error: ${fit.meanAngleErrorDeg?.let { "%.2f°".format(it) } ?: "N/A"} across ${fit.holdoutCount} shot(s)."
                }
            )
        }
    }

    fun resetCalibration() {
        viewModelScope.launch {
            calibrationRepo.resetCalibration()
            _videoLab.value = _videoLab.value.copy(
                summary = null,
                statusMessage = "Calibration reset to unverified baseline priors."
            )
            solveSandbox()
        }
    }
}
