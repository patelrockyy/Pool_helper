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

class CalibrationRepository(context: Context) {
    private val dao = CalibrationDatabase.getInstance(context).calibrationDao()
    private val fitter = PhysicsFitter()

    val observationsFlow: Flow<List<ShotObservationEntity>> = dao.observeAllShots()
    val validationRunsFlow: Flow<List<ValidationRunEntity>> = dao.observeValidationRuns()

    private val _currentFit = MutableStateFlow(
        FitOutput(
            cushionTable = CushionCalibrationTable(),
            spinParams = SpinCalibrationParams(),
            maturity = CalibrationMaturity.UNCALIBRATED_PRIOR,
            meanAngleErrorDeg = null,
            meanEndpointErrorNorm = null,
            trainCount = 0,
            holdoutCount = 0
        )
    )
    val currentFit: StateFlow<FitOutput> = _currentFit.asStateFlow()

    val reportFlow: Flow<CalibrationReport> = observationsFlow.map { obs ->
        val fit = fitter.fitAndValidate(obs)
        _currentFit.value = fit
        buildReport(obs, fit)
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
                    notes = "Out-of-sample check across ${fit.holdoutCount} held-out shots"
                )
            )
        }
        return fit
    }

    suspend fun addValidatedObservations(shots: List<ShotObservationEntity>) {
        // Basic sanity validation before writing to calibration store
        val sane = shots.filter { s ->
            s.cueStartX in 0f..2f && s.cueStartY in 0f..1f &&
                s.cueEndX in 0f..2f && s.cueEndY in 0f..1f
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
                name = "Cushion Δθ(θ_in) — No Spin",
                valueDisplay = if (noSpinCount == 0) "Prior: -1.2° to -3.6°" else "Fitted ($noSpinCount shots)",
                status = statusFor(noSpinCount),
                confidence = if (noSpinCount == 0) 0f else (noSpinCount / 10f).coerceIn(0.25f, 0.92f),
                sampleCount = noSpinCount,
                neededExperiment = "Record 5+ straight & angled cushion shots with no spin at medium power."
            ),
            ParameterReportItem(
                name = "Velocity Compression Bias",
                valueDisplay = if (valid.size < 4) "Prior: ${fit.cushionTable.speedCompressionBias}" else "${fit.cushionTable.speedCompressionBias}",
                status = statusFor(if (valid.size >= 4) valid.size else 0),
                confidence = (valid.size / 12f).coerceIn(0f, 0.85f),
                sampleCount = valid.size,
                neededExperiment = "Record same 45° cushion shot at 30%, 60%, and 100% power."
            ),
            ParameterReportItem(
                name = "100% Left / Right Spin Cushion Shift",
                valueDisplay = if (leftSpinCount + rightSpinCount == 0) "Unknown (Prior ±9.2°)" else "L:$leftSpinCount / R:$rightSpinCount",
                status = statusFor(leftSpinCount + rightSpinCount),
                confidence = ((leftSpinCount + rightSpinCount) / 8f).coerceIn(0f, 0.9f),
                sampleCount = leftSpinCount + rightSpinCount,
                neededExperiment = "Record perpendicular rail shots with 100% Left and 100% Right spin."
            ),
            ParameterReportItem(
                name = "100% Top / Backspin Post-Hit Follow/Draw",
                valueDisplay = if (topSpinCount + backSpinCount == 0) "Unknown (Prior 0.48 / 0.54)" else "T:$topSpinCount / B:$backSpinCount",
                status = statusFor(topSpinCount + backSpinCount),
                confidence = ((topSpinCount + backSpinCount) / 8f).coerceIn(0f, 0.9f),
                sampleCount = topSpinCount + backSpinCount,
                neededExperiment = "Record straight-in object-ball hits using 100% Top and 100% Backspin."
            ),
            ParameterReportItem(
                name = "Plato Spin-Control UI Direction Mapping",
                valueDisplay = if (fit.spinParams.isUiMappingVerified) "Verified" else "Unverified (No Video)",
                status = if (fit.spinParams.isUiMappingVerified) ParameterStatus.VALIDATED else ParameterStatus.UNKNOWN,
                confidence = if (fit.spinParams.isUiMappingVerified) 0.95f else 0f,
                sampleCount = if (fit.spinParams.isUiMappingVerified) 1 else 0,
                neededExperiment = "Import a recording showing the Plato spin dial adjustment + cue rebound."
            )
        )

        val missing = buildList {
            if (valid.isEmpty()) add("No Plato Pool recordings imported yet; all physics parameters currently run on unverified priors.")
            if (leftSpinCount == 0 || rightSpinCount == 0) add("Missing controlled 100% Left and 100% Right sidespin rail tests.")
            if (topSpinCount == 0 || backSpinCount == 0) add("Missing 100% Top and 100% Backspin collision follow/draw tests.")
            if (fit.holdoutCount < 3) add("Need at least 3 held-out validation shots to verify out-of-sample error.")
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
}
