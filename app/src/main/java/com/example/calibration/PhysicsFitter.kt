package com.example.calibration

import com.example.cushion.CushionAngleKnot
import com.example.cushion.CushionCalibrationTable
import com.example.cushion.CushionEdge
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
                spinParams = SpinCalibrationParams(),
                maturity = CalibrationMaturity.UNCALIBRATED_PRIOR,
                meanAngleErrorDeg = null,
                meanEndpointErrorNorm = null,
                trainCount = 0,
                holdoutCount = 0
            )
        }

        val train = valid.filter { !it.isHoldoutValidation }
        val holdout = valid.filter { it.isHoldoutValidation }

        // Start from baseline priors and adjust knots using observed Δθ = θ_out - θ_in
        val baseKnots = CushionCalibrationTable.defaultPriorKnots().toMutableMap()
        val angleSamplesBySpin = SpinType.entries.associateWith { mutableListOf<Pair<Float, Float>>() }

        for (obs in train) {
            val ins = obs.incomingAngles()
            val outs = obs.outgoingAngles()
            val pairCount = minOf(ins.size, outs.size)
            val spin = if (obs.spinKnown) obs.spinTypeOrDefault() else SpinType.SPIN_NONE
            for (i in 0 until pairCount) {
                val thetaIn = abs(ins[i]).coerceIn(5f, 85f)
                val delta = outs[i] - ins[i]
                angleSamplesBySpin[spin]?.add(thetaIn to delta)
            }
        }

        for (spin in SpinType.entries) {
            val samples = angleSamplesBySpin[spin].orEmpty()
            if (samples.isNotEmpty()) {
                val existing = baseKnots[spin] ?: continue
                val updated = existing.map { knot ->
                    val nearby = samples.filter { abs(it.first - knot.incomingAngleDeg) <= 14f }
                    if (nearby.isNotEmpty()) {
                        val avgDelta = nearby.map { it.second }.average().toFloat()
                        knot.copy(deltaAngleDeg = (knot.deltaAngleDeg * 0.25f + avgDelta * 0.75f).coerceIn(-18f, 18f))
                    } else {
                        knot
                    }
                }
                baseKnots[spin] = updated
            }
        }

        val spinUiVerified = valid.any { it.spinKnown && it.spinTypeOrDefault() != SpinType.SPIN_NONE }
        val fittedTable = CushionCalibrationTable(knotsBySpin = baseKnots)
        val fittedSpin = SpinCalibrationParams(isUiMappingVerified = spinUiVerified)

        // Evaluate strictly on holdout shots if available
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
                        angleErrors.add(abs(impact.actualOutgoingAngleDeg - obsOuts[idx]))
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
            holdout.size >= 3 && (meanAngleErr ?: 99f) <= 4.0f -> CalibrationMaturity.VALIDATED_OUT_OF_SAMPLE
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
