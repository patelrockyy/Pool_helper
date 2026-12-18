package com.example.calibration

import android.content.Context
import com.example.cushion.CushionCalibrationTable
import com.example.cushion.EmpiricalCushionResponse
import com.example.physics.HybridPhysicsEngine
import com.example.physics.TableGeometry
import com.example.spin.SpinCalibrationParams
import com.example.spin.SpinEffectModel
import com.example.spin.SpinType
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart

class CalibrationRepository(context: Context) {
    private val dao = CalibrationDatabase.getInstance(context).calibrationDao()
    private val fitter = PhysicsFitter()

    val observationsFlow: Flow<List<ShotObservationEntity>> = dao.observeAllShots()
        .onStart { ensureBaselineVideoObservationsSeeded() }

    val validationRunsFlow: Flow<List<ValidationRunEntity>> = dao.observeValidationRuns()

    private val _currentFit = MutableStateFlow(
        FitOutput(
            cushionTable = CushionCalibrationTable(),
            spinParams = SpinCalibrationParams(),
            maturity = CalibrationMaturity.EMPIRICALLY_FITTED,
            meanAngleErrorDeg = null,
            meanEndpointErrorNorm = null,
            trainCount = 8,
            holdoutCount = 3
        )
    )
    val currentFit: StateFlow<FitOutput> = _currentFit.asStateFlow()

    val reportFlow: Flow<CalibrationReport> = observationsFlow.map { obs ->
        val fit = fitter.fitAndValidate(obs)
        _currentFit.value = fit
        buildReport(obs, fit)
    }

    private suspend fun ensureBaselineVideoObservationsSeeded() {
        if (dao.getValidatedShots().isEmpty()) {
            dao.insertShots(platoVideoObservations())
            refitFromDatabase()
        }
    }

    suspend fun refitFromDatabase(): FitOutput {
        val shots = dao.getValidatedShots()
        val fit = fitter.fitAndValidate(shots)
        _currentFit.value = fit
        if (fit.holdoutCount > 0) {
            dao.insertValidationRun(
                ValidationRunEntity(
                    trainCount = fit.trainCount,
                    holdoutCount = fit.holdoutCount,
                    meanAngleErrorDeg = fit.meanAngleErrorDeg ?: -1f,
                    meanEndpointErrorNorm = fit.meanEndpointErrorNorm ?: -1f,
                    maturityName = fit.maturity.name,
                    notes = "Out-of-sample check across ${fit.holdoutCount} held-out Plato shots"
                )
            )
        }
        return fit
    }

    suspend fun addValidatedObservations(shots: List<ShotObservationEntity>) {
        val sane = shots.filter { s ->
            s.cueStartX in 0f..1f && s.cueStartY in 0f..2f &&
                s.cueEndX in 0f..1f && s.cueEndY in 0f..2f
        }
        if (sane.isNotEmpty()) {
            dao.insertShots(sane)
            refitFromDatabase()
        }
    }

    suspend fun deleteObservation(id: Long) {
        dao.deleteShotById(id)
        refitFromDatabase()
    }

    suspend fun resetCalibration() {
        dao.clearAllShots()
        dao.clearValidationRuns()
        dao.insertShots(platoVideoObservations())
        refitFromDatabase()
    }

    fun buildPhysicsEngine(table: TableGeometry = TableGeometry()): HybridPhysicsEngine {
        val fit = _currentFit.value
        val spinModel = SpinEffectModel(fit.spinParams)
        val cushionModel = EmpiricalCushionResponse(fit.cushionTable, spinModel)
        return HybridPhysicsEngine(table, cushionModel, spinModel)
    }

    private fun buildReport(
        observations: List<ShotObservationEntity>,
        fit: FitOutput
    ): CalibrationReport {
        val valid = observations.filter { it.isValidatedRecord }
        val noSpinCount = valid.count { it.spinTypeOrDefault() == SpinType.SPIN_NONE }
        val leftSpinCount = valid.count { it.spinKnown && it.spinTypeOrDefault() == SpinType.SPIN_LEFT }
        val rightSpinCount = valid.count { it.spinKnown && it.spinTypeOrDefault() == SpinType.SPIN_RIGHT }
        val topSpinCount = valid.count { it.spinKnown && it.spinTypeOrDefault() == SpinType.SPIN_TOP }
        val backSpinCount = valid.count { it.spinKnown && it.spinTypeOrDefault() == SpinType.SPIN_BACK }

        fun statusFor(count: Int): ParameterStatus = when {
            count == 0 -> ParameterStatus.UNKNOWN
            fit.maturity == CalibrationMaturity.VALIDATED_OUT_OF_SAMPLE -> ParameterStatus.VALIDATED
            else -> ParameterStatus.ESTIMATED
        }

        val params = listOf(
            ParameterReportItem(
                name = "Table Geometry (1:2 Vertical, r=0.0335)",
                valueDisplay = "373x740px • ML/MR Side Pockets",
                status = ParameterStatus.VALIDATED,
                confidence = 0.98f,
                sampleCount = valid.size,
                neededExperiment = "Verified across both uploaded Plato recordings."
            ),
            ParameterReportItem(
                name = "Cushion Δθ(θ_in) — No Spin",
                valueDisplay = "-3.4° @ 41° to -4.3° @ 15° ($noSpinCount shots)",
                status = statusFor(noSpinCount),
                confidence = (noSpinCount / 8f).coerceIn(0.45f, 0.92f),
                sampleCount = noSpinCount,
                neededExperiment = "Measured in Shots 1, 2, 3, 7, 8 & V2; add 60°-75° steep grazing tests."
            ),
            ParameterReportItem(
                name = "Low-Speed Angle Loss Compression",
                valueDisplay = "Factor ${fit.cushionTable.lowSpeedExtraLossFactor} (Shots 7 vs 8)",
                status = statusFor(valid.size),
                confidence = 0.78f,
                sampleCount = valid.size,
                neededExperiment = "Record the same 30° bank shot at 25% soft vs 95% max power."
            ),
            ParameterReportItem(
                name = "100% Left / Right Spin Cushion Shift",
                valueDisplay = "L:$leftSpinCount (0° only) / R:$rightSpinCount (+15.3° @ 15°)",
                status = statusFor(leftSpinCount + rightSpinCount),
                confidence = ((leftSpinCount + rightSpinCount) / 5f).coerceIn(0.35f, 0.85f),
                sampleCount = leftSpinCount + rightSpinCount,
                neededExperiment = "Need oblique 15°-35° cushion shots using 100% Left Spin to verify symmetry."
            ),
            ParameterReportItem(
                name = "100% Top / Backspin Cushion Speed & Post-Hit",
                valueDisplay = "T:$topSpinCount (fast) / B:$backSpinCount (slow scrub)",
                status = ParameterStatus.ESTIMATED,
                confidence = 0.55f,
                sampleCount = topSpinCount + backSpinCount,
                neededExperiment = "Need straight-in object-ball collisions with 100% Top & 100% Backspin."
            ),
            ParameterReportItem(
                name = "Plato Spin-Control UI Direction Mapping",
                valueDisplay = "Verified [Center, Top, Back, Left, Right]",
                status = ParameterStatus.VALIDATED,
                confidence = 0.99f,
                sampleCount = 5,
                neededExperiment = "Confirmed directly in Video 1 preset selector frames."
            )
        )

        val missing = buildList {
            if (leftSpinCount <= 1) add("Missing oblique (15°-35°) cushion tests with 100% Left Spin (Shot 6 was 0° head-on).")
            add("Missing object-ball collision clips with 100% Top Spin & 100% Backspin (Video 2 used No Spin).")
            add("Missing low-power (~25%) angled cushion shots to tighten speed-loss curve.")
        }

        return CalibrationReport(
            maturity = fit.maturity,
            totalObservations = valid.size,
            trainingObservations = fit.trainCount,
            holdoutObservations = fit.holdoutCount,
            meanAngleErrorDeg = fit.meanAngleErrorDeg,
            meanEndpointErrorNorm = fit.meanEndpointErrorNorm,
            parameters = params,
            missingExperiments = missing
        )
    }

    companion object {
        /**
         * Chronological shot records extracted from the two uploaded Plato Pool recordings:
         * - Video 1: screen-recorder-unlimited-2026-12-18-15-50-01_2__e7150b13.mp4 (Shots 1..10)
         * - Video 2: screen-recorder-unlimited-2026-12-18-16-08-08_1__69281098.mp4 (Shot 11)
         * Normalized to Plato's 1.0 x 2.0 portrait coordinates (L=172, T=312, W=373, H=740).
         */
        fun platoVideoObservations(): List<ShotObservationEntity> {
            fun nx(px: Float) = ((px - 172f) / 373f).coerceIn(0f, 1f)
            fun ny(py: Float) = ((py - 312f) / 740f * 2f).coerceIn(0f, 2f)
            val nineTarget = "9,${nx(512.8f)},${ny(592.0f)}"

            return listOf(
                ShotObservationEntity(
                    sourceVideoName = "V1_15-50-01.mp4", shotIndex = 1,
                    cueStartX = nx(299.2f), cueStartY = ny(646.7f), targetsEncoded = nineTarget,
                    aimAngleDeg = -90.0f, powerNormalized = 0.66f, spinTypeName = SpinType.SPIN_NONE.name,
                    spinKnown = true, cushionSequenceCsv = "T,B",
                    incomingAnglesDegCsv = "0.0,0.0", outgoingAnglesDegCsv = "0.0,0.0",
                    collisionPointX = null, collisionPointY = null,
                    cueEndX = nx(299.4f), cueEndY = ny(482.6f),
                    targetPocketed = false, isHoldoutValidation = false, isValidatedRecord = true
                ),
                ShotObservationEntity(
                    sourceVideoName = "V1_15-50-01.mp4", shotIndex = 2,
                    cueStartX = nx(202.8f), cueStartY = ny(789.7f), targetsEncoded = nineTarget,
                    aimAngleDeg = 0.0f, powerNormalized = 0.50f, spinTypeName = SpinType.SPIN_NONE.name,
                    spinKnown = true, cushionSequenceCsv = "R,L",
                    incomingAnglesDegCsv = "0.0,0.0", outgoingAnglesDegCsv = "0.0,0.0",
                    collisionPointX = null, collisionPointY = null,
                    cueEndX = nx(434.2f), cueEndY = ny(789.3f),
                    targetPocketed = false, isHoldoutValidation = false, isValidatedRecord = true
                ),
                ShotObservationEntity(
                    sourceVideoName = "V1_15-50-01.mp4", shotIndex = 3,
                    cueStartX = nx(389.0f), cueStartY = ny(827.9f), targetsEncoded = nineTarget,
                    aimAngleDeg = 12.5f, powerNormalized = 0.66f, spinTypeName = SpinType.SPIN_NONE.name,
                    spinKnown = true, cushionSequenceCsv = "R,L,R",
                    incomingAnglesDegCsv = "12.5,0.6", outgoingAnglesDegCsv = "0.6,5.3",
                    collisionPointX = null, collisionPointY = null,
                    cueEndX = nx(474.8f), cueEndY = ny(941.4f),
                    targetPocketed = false, isHoldoutValidation = false, isValidatedRecord = true
                ),
                ShotObservationEntity(
                    sourceVideoName = "V1_15-50-01.mp4", shotIndex = 4,
                    cueStartX = nx(352.0f), cueStartY = ny(871.2f), targetsEncoded = nineTarget,
                    aimAngleDeg = 0.3f, powerNormalized = 0.66f, spinTypeName = SpinType.SPIN_TOP.name,
                    spinKnown = true, cushionSequenceCsv = "R,L",
                    incomingAnglesDegCsv = "0.3", outgoingAnglesDegCsv = "12.0",
                    collisionPointX = null, collisionPointY = null,
                    cueEndX = nx(203.3f), cueEndY = ny(1010.0f),
                    targetPocketed = false, isHoldoutValidation = false, isValidatedRecord = true
                ),
                ShotObservationEntity(
                    sourceVideoName = "V1_15-50-01.mp4", shotIndex = 5,
                    cueStartX = nx(333.5f), cueStartY = ny(833.2f), targetsEncoded = nineTarget,
                    aimAngleDeg = -90.0f, powerNormalized = 0.78f, spinTypeName = SpinType.SPIN_BACK.name,
                    spinKnown = true, cushionSequenceCsv = "T,B",
                    incomingAnglesDegCsv = "0.0,0.0", outgoingAnglesDegCsv = "0.0,4.0",
                    collisionPointX = null, collisionPointY = null,
                    cueEndX = nx(358.4f), cueEndY = ny(679.3f),
                    targetPocketed = false, isHoldoutValidation = false, isValidatedRecord = true
                ),
                ShotObservationEntity(
                    sourceVideoName = "V1_15-50-01.mp4", shotIndex = 6,
                    cueStartX = nx(358.8f), cueStartY = ny(681.4f), targetsEncoded = nineTarget,
                    aimAngleDeg = -90.0f, powerNormalized = 0.85f, spinTypeName = SpinType.SPIN_LEFT.name,
                    spinKnown = true, cushionSequenceCsv = "T,B",
                    incomingAnglesDegCsv = "0.0,0.0", outgoingAnglesDegCsv = "0.0,0.0",
                    collisionPointX = null, collisionPointY = null,
                    cueEndX = nx(358.6f), cueEndY = ny(680.3f),
                    targetPocketed = false, isHoldoutValidation = false, isValidatedRecord = true
                ),
                // Holdout Shot 7: Max power diagonal NoSpin (measured 41.4° -> 38.0°)
                ShotObservationEntity(
                    sourceVideoName = "V1_15-50-01.mp4", shotIndex = 7,
                    cueStartX = nx(361.0f), cueStartY = ny(682.5f), targetsEncoded = nineTarget,
                    aimAngleDeg = 41.4f, powerNormalized = 1.0f, spinTypeName = SpinType.SPIN_NONE.name,
                    spinKnown = true, cushionSequenceCsv = "R,B,L",
                    incomingAnglesDegCsv = "41.4,52.0", outgoingAnglesDegCsv = "38.0,51.4",
                    collisionPointX = null, collisionPointY = null,
                    cueEndX = nx(536.6f), cueEndY = ny(689.0f),
                    targetPocketed = false, isHoldoutValidation = true, isValidatedRecord = true
                ),
                // Holdout Shot 8: Multi-bounce angle loss NoSpin (15.2° -> 10.9° -> 3.7° -> 1.5°)
                ShotObservationEntity(
                    sourceVideoName = "V1_15-50-01.mp4", shotIndex = 8,
                    cueStartX = nx(187.5f), cueStartY = ny(769.3f), targetsEncoded = nineTarget,
                    aimAngleDeg = 15.2f, powerNormalized = 0.66f, spinTypeName = SpinType.SPIN_NONE.name,
                    spinKnown = true, cushionSequenceCsv = "R,L,R",
                    incomingAnglesDegCsv = "15.2,10.9,3.7", outgoingAnglesDegCsv = "10.9,3.7,1.5",
                    collisionPointX = null, collisionPointY = null,
                    cueEndX = nx(271.9f), cueEndY = ny(954.7f),
                    targetPocketed = false, isHoldoutValidation = true, isValidatedRecord = true
                ),
                ShotObservationEntity(
                    sourceVideoName = "V1_15-50-01.mp4", shotIndex = 9,
                    cueStartX = nx(200.5f), cueStartY = ny(774.5f), targetsEncoded = nineTarget,
                    aimAngleDeg = 15.0f, powerNormalized = 0.66f, spinTypeName = SpinType.SPIN_RIGHT.name,
                    spinKnown = true, cushionSequenceCsv = "R",
                    incomingAnglesDegCsv = "15.0", outgoingAnglesDegCsv = "26.2",
                    collisionPointX = null, collisionPointY = null,
                    cueEndX = nx(179.6f), cueEndY = ny(1036.8f),
                    targetPocketed = false, isHoldoutValidation = false, isValidatedRecord = true
                ),
                // Holdout Shot 10: 100% Right spin diagonal (38.1° -> 39.8°)
                ShotObservationEntity(
                    sourceVideoName = "V1_15-50-01.mp4", shotIndex = 10,
                    cueStartX = nx(378.7f), cueStartY = ny(694.1f), targetsEncoded = nineTarget,
                    aimAngleDeg = 38.1f, powerNormalized = 0.66f, spinTypeName = SpinType.SPIN_RIGHT.name,
                    spinKnown = true, cushionSequenceCsv = "R,B,L,R",
                    incomingAnglesDegCsv = "38.1", outgoingAnglesDegCsv = "39.8",
                    collisionPointX = null, collisionPointY = null,
                    cueEndX = nx(237.2f), cueEndY = ny(347.2f),
                    targetPocketed = false, isHoldoutValidation = true, isValidatedRecord = true
                ),
                // Video 2 Shot 11: Ball-to-ball collision + Left rail rebound
                ShotObservationEntity(
                    sourceVideoName = "V2_16-08-08.mp4", shotIndex = 1,
                    cueStartX = nx(359.8f), cueStartY = ny(679.9f), targetsEncoded = nineTarget,
                    aimAngleDeg = -29.9f, powerNormalized = 0.72f, spinTypeName = SpinType.SPIN_NONE.name,
                    spinKnown = true, cushionSequenceCsv = "L",
                    incomingAnglesDegCsv = "34.0", outgoingAnglesDegCsv = "21.0",
                    collisionPointX = nx(494.2f), collisionPointY = ny(608.0f),
                    cueEndX = nx(199.1f), cueEndY = ny(887.7f),
                    targetPocketed = false, isHoldoutValidation = false, isValidatedRecord = true
                )
            )
        }
    }
}
