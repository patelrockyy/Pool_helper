package com.example.calibration

import com.example.cushion.CushionCalibrationTable
import com.example.cushion.EmpiricalCushionResponse
import com.example.physics.BallState
import com.example.physics.HybridPhysicsEngine
import com.example.physics.Vector2
import com.example.spin.SpinCalibrationParams
import com.example.spin.SpinEffectModel
import com.example.spin.SpinType
import kotlin.math.abs

data class FitOutput(
    val cushionTable: CushionCalibrationTable,
    val spinParams: SpinCalibrationParams,
    val maturity: CalibrationMaturity,
    val meanAngleErrorDeg: Float?,
    val meanEndpointErrorNorm: Float?,
    val trainCount: Int,
    val holdoutCount: Int
)

/**
 * Fits Plato cushion & spin parameters from training ShotObservationEntity records
 * and tests them strictly on held-out observations not used during fitting.
 */
class PhysicsFitter {

    fun fitAndValidate(observations: List<ShotObservationEntity>): FitOutput {
        val valid = observations.filter { it.isValidatedRecord }
        if (valid.isEmpty()) {
            return FitOutput(
                cushionTable = CushionCalibrationTable(),
                spinParams = SpinCalibrationParams(isUiMappingVerified = false),
                maturity = CalibrationMaturity.UNCALIBRATED_PRIOR,
                meanAngleErrorDeg = null,
                meanEndpointErrorNorm = null,
                trainCount = 0,
                holdoutCount = 0
            )
        }

        val train = valid.filter { !it.isHoldoutValidation }
        val holdout = valid.filter { it.isHoldoutValidation }

        val baseKnots = CushionCalibrationTable.platoMeasuredKnots().toMutableMap()
        val noSpinSamples = mutableListOf<Pair<Float, Float>>()

        for (obs in train) {
            val ins = obs.incomingAngles()
            val outs = obs.outgoingAngles()
            val pairCount = minOf(ins.size, outs.size)
            val spin = if (obs.spinKnown) obs.spinTypeOrDefault() else SpinType.SPIN_NONE
            if (spin == SpinType.SPIN_NONE) {
                for (i in 0 until pairCount) {
                    val thetaIn = abs(ins[i]).coerceIn(0f, 85f)
                    val thetaOut = abs(outs[i]).coerceIn(0f, 85f)
                    val delta = thetaOut - thetaIn
                    noSpinSamples.add(thetaIn to delta)
                }
            }
        }

        if (noSpinSamples.isNotEmpty()) {
            val existingNoSpin = baseKnots[SpinType.SPIN_NONE].orEmpty()
            val fittedNoSpin = existingNoSpin.map { knot ->
                val nearby = noSpinSamples.filter { abs(it.first - knot.incomingAngleDeg) <= 5.0f }
                if (nearby.isNotEmpty()) {
                    val avgDelta = nearby.map { it.second }.average().toFloat()
                    knot.copy(deltaAngleDeg = (knot.deltaAngleDeg * 0.55f + avgDelta * 0.45f).coerceIn(-16f, 4f))
                } else {
                    knot
                }
            }
            baseKnots[SpinType.SPIN_NONE] = fittedNoSpin
            baseKnots[SpinType.SPIN_LEFT] = fittedNoSpin.map { it.copy(speedRetention = it.speedRetention + 0.01f) }
            baseKnots[SpinType.SPIN_RIGHT] = fittedNoSpin.map { it.copy(speedRetention = it.speedRetention + 0.01f) }
            baseKnots[SpinType.SPIN_TOP] = fittedNoSpin.map {
                it.copy(deltaAngleDeg = it.deltaAngleDeg * 0.88f, speedRetention = (it.speedRetention + 0.08f).coerceAtMost(0.92f))
            }
            baseKnots[SpinType.SPIN_BACK] = fittedNoSpin.map {
                it.copy(deltaAngleDeg = it.deltaAngleDeg * 0.96f, speedRetention = (it.speedRetention - 0.07f).coerceAtLeast(0.68f))
            }
        }

        val spinUiVerified = valid.any { it.spinKnown && it.spinTypeOrDefault() != SpinType.SPIN_NONE }
        val fittedTable = CushionCalibrationTable(knotsBySpin = baseKnots)
        val fittedSpin = SpinCalibrationParams(isUiMappingVerified = spinUiVerified)

        var meanAngleErr: Float? = null
        var meanEndpointErr: Float? = null
        if (holdout.isNotEmpty()) {
            val engine = HybridPhysicsEngine(
                cushionResponse = EmpiricalCushionResponse(fittedTable, SpinEffectModel(fittedSpin)),
                spinModel = SpinEffectModel(fittedSpin)
            )
            val angleErrors = mutableListOf<Float>()
            val endpointErrors = mutableListOf<Float>()

            for (obs in holdout) {
                val balls = parseBalls(obs)
                val aimRad = Math.toRadians(obs.aimAngleDeg.toDouble()).toFloat()
                val sim = engine.simulateShot(
                    initialBalls = balls,
                    cueAimDirection = Vector2.fromAngle(aimRad),
                    normalizedPower = obs.powerNormalized ?: 0.65f,
                    cueSpin = if (obs.spinKnown) obs.spinTypeOrDefault() else SpinType.SPIN_NONE
                )
                val finalCue = sim.finalBalls.firstOrNull { it.id == 0 }?.position
                if (finalCue != null) {
                    endpointErrors.add(finalCue.distanceTo(Vector2(obs.cueEndX, obs.cueEndY)))
                }
                val obsOuts = obs.outgoingAngles()
                sim.cueCushionImpacts.forEachIndexed { idx, impact ->
                    if (idx < obsOuts.size) {
                        angleErrors.add(abs(impact.outgoingAngleFromNormalDeg - abs(obsOuts[idx])))
                    }
                }
            }
            if (angleErrors.isNotEmpty()) {
                meanAngleErr = angleErrors.average().toFloat()
            }
            if (endpointErrors.isNotEmpty()) {
                meanEndpointErr = endpointErrors.average().toFloat()
            }
        }

        val maturity = when {
            holdout.size >= 3 && (meanAngleErr ?: 99f) <= 6.5f -> CalibrationMaturity.VALIDATED_OUT_OF_SAMPLE
            train.size >= 5 -> CalibrationMaturity.EMPIRICALLY_FITTED
            else -> CalibrationMaturity.PROVISIONAL
        }

        return FitOutput(
            cushionTable = fittedTable,
            spinParams = fittedSpin,
            maturity = maturity,
            meanAngleErrorDeg = meanAngleErr,
            meanEndpointErrorNorm = meanEndpointErr,
            trainCount = train.size,
            holdoutCount = holdout.size
        )
    }

    private fun parseBalls(obs: ShotObservationEntity): List<BallState> {
        val list = mutableListOf(BallState(id = 0, position = Vector2(obs.cueStartX, obs.cueStartY)))
        obs.targetsEncoded.split(";").forEach { token ->
            val parts = token.split(",")
            if (parts.size == 3) {
                val id = parts[0].toIntOrNull()
                val x = parts[1].toFloatOrNull()
                val y = parts[2].toFloatOrNull()
                if (id != null && x != null && y != null) {
                    list.add(BallState(id = id, position = Vector2(x, y)))
                }
            }
        }
        return list
    }
}
