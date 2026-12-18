package com.example.cushion

import com.example.physics.Vector2
import com.example.spin.SpinEffectModel
import com.example.spin.SpinState
import com.example.spin.SpinType
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin

/**
 * Piecewise calibration knot for θ_out = θ_ideal + Δθ(θ_in, speed, spin, cushion).
 */
data class CushionAngleKnot(
    val incomingAngleDeg: Float,
    val deltaAngleDeg: Float,
    val speedRetention: Float
)

data class CushionCalibrationTable(
    val baseRestitution: Float = 0.83f,
    val speedCompressionBias: Float = 0.035f,
    val repeatedBounceLossRate: Float = 0.025f,
    /**
     * Empirical angle-loss curve: Plato rebounds frequently lose angle toward the normal
     * (negative delta from grazing angle, i.e., steeper rebound than ideal mirror)
     * or compress at higher power. Initialized with provisional priors until video calibration.
     */
    val knotsBySpin: Map<SpinType, List<CushionAngleKnot>> = defaultPriorKnots(),
    val edgeBiasDeg: Map<CushionEdge, Float> = CushionEdge.entries.associateWith { 0f }
) {
    companion object {
        fun defaultPriorKnots(): Map<SpinType, List<CushionAngleKnot>> {
            val noSpinKnots = listOf(
                CushionAngleKnot(10f, -1.2f, 0.88f),
                CushionAngleKnot(25f, -2.4f, 0.86f),
                CushionAngleKnot(45f, -3.6f, 0.83f),
                CushionAngleKnot(65f, -3.1f, 0.80f),
                CushionAngleKnot(80f, -1.5f, 0.78f)
            )
            return mapOf(
                SpinType.SPIN_NONE to noSpinKnots,
                SpinType.SPIN_LEFT to noSpinKnots.map { it.copy(speedRetention = it.speedRetention + 0.01f) },
                SpinType.SPIN_RIGHT to noSpinKnots.map { it.copy(speedRetention = it.speedRetention + 0.01f) },
                SpinType.SPIN_TOP to noSpinKnots.map { it.copy(deltaAngleDeg = it.deltaAngleDeg - 0.8f, speedRetention = it.speedRetention + 0.03f) },
                SpinType.SPIN_BACK to noSpinKnots.map { it.copy(deltaAngleDeg = it.deltaAngleDeg + 1.1f, speedRetention = it.speedRetention - 0.05f) }
            )
        }
    }
}

data class CushionBounceResult(
    val outgoingVelocity: Vector2,
    val incomingAngleDeg: Float,
    val idealOutgoingAngleDeg: Float,
    val actualOutgoingAngleDeg: Float,
    val deltaAngleDeg: Float
)

/**
 * Empirical Plato cushion-response model:
 * θ_out = θ_ideal + Δθ(θ_in, velocity, spin, cushion, bounceCount)
 */
class EmpiricalCushionResponse(
    private val table: CushionCalibrationTable = CushionCalibrationTable(),
    private val spinModel: SpinEffectModel = SpinEffectModel()
) {

    fun computeRebound(
        incomingVelocity: Vector2,
        edge: CushionEdge,
        spinState: SpinState,
        bounceIndex: Int
    ): CushionBounceResult {
        val speed = incomingVelocity.length()
        if (speed < 1e-5f) {
            return CushionBounceResult(Vector2.ZERO, 0f, 0f, 0f, 0f)
        }

        val normal = edge.inwardNormal
        // Tangent along cushion oriented so normal x tangent is consistent
        val tangent = Vector2(-normal.y, normal.x)

        val vN = incomingVelocity.dot(normal) // negative when heading into cushion
        val vT = incomingVelocity.dot(tangent)

        // Ideal geometric reflection flips normal component
        val idealOut = (tangent * vT) - (normal * vN)

        // Incoming angle measured from cushion normal [0° = head-on, 90° = grazing]
        val incomingFromNormalRad = atan2(abs(vT), abs(vN).coerceAtLeast(1e-5f))
        val incomingFromNormalDeg = (incomingFromNormalRad * 180.0 / PI).toFloat()

        // Interpolate baseline Δθ and speed retention from knots
        val knots = table.knotsBySpin[spinState.type]
            ?: table.knotsBySpin[SpinType.SPIN_NONE].orEmpty()
        val (baseDeltaDeg, baseRetention) = interpolateKnot(knots, incomingFromNormalDeg)

        // Velocity-dependent compression: higher speeds compress cushion more -> slightly more angle loss
        val normalizedSpeed = (speed / 3.0f).coerceIn(0f, 1.5f)
        val speedDeltaDeg = -table.speedCompressionBias * normalizedSpeed * 18f * (incomingFromNormalDeg / 45f).coerceAtMost(1.2f)

        // Edge bias and repeated cushion loss
        val edgeBias = table.edgeBiasDeg[edge] ?: 0f
        val bounceDecay = (1f - table.repeatedBounceLossRate * bounceIndex).coerceIn(0.85f, 1f)

        // Sidespin directional shift relative to cushion travel direction
        val spinShiftRad = spinModel.cushionAngleShiftRadians(spinState, speed, bounceIndex)
        val spinShiftDeg = (spinShiftRad * 180.0 / PI).toFloat()

        // Angle loss pulls outgoing angle closer to cushion normal when moving along tangent
        val tangentSign = if (vT >= 0f) 1f else -1f
        val signedAngleLossDeg = (baseDeltaDeg + speedDeltaDeg) * tangentSign
        val totalDeltaDeg = signedAngleLossDeg + spinShiftDeg + edgeBias

        val idealAngleRad = atan2(idealOut.y, idealOut.x)
        // Compute outgoing angle relative to normal to guarantee ball stays inside table
        val idealOutFromNormalRad = atan2(vT, abs(vN).coerceAtLeast(1e-5f))
        val clampedOutFromNormalRad = (idealOutFromNormalRad + Math.toRadians(totalDeltaDeg.toDouble()).toFloat())
            .coerceIn(-1.46f, 1.46f) // stay strictly inside (-83.6° .. +83.6° from normal)

        val spinSpeedMult = spinModel.cushionSpeedMultiplier(spinState)
        val outSpeed = speed * (baseRetention * bounceDecay * spinSpeedMult).coerceIn(0.55f, 0.96f)

        val outDir = (normal * cos(clampedOutFromNormalRad)) + (tangent * sin(clampedOutFromNormalRad))
        val outVelocity = outDir.normalized() * outSpeed

        val actualAngleRad = atan2(outVelocity.y, outVelocity.x)
        val idealDeg = Math.toDegrees(idealAngleRad.toDouble()).toFloat()
        val actualDeg = Math.toDegrees(actualAngleRad.toDouble()).toFloat()

        return CushionBounceResult(
            outgoingVelocity = outVelocity,
            incomingAngleDeg = incomingFromNormalDeg,
            idealOutgoingAngleDeg = idealDeg,
            actualOutgoingAngleDeg = actualDeg,
            deltaAngleDeg = totalDeltaDeg
        )
    }

    private fun interpolateKnot(
        knots: List<CushionAngleKnot>,
        angleDeg: Float
    ): Pair<Float, Float> {
        if (knots.isEmpty()) return 0f to table.baseRestitution
        if (angleDeg <= knots.first().incomingAngleDeg) {
            return knots.first().deltaAngleDeg to knots.first().speedRetention
        }
        if (angleDeg >= knots.last().incomingAngleDeg) {
            return knots.last().deltaAngleDeg to knots.last().speedRetention
        }
        for (i in 0 until knots.size - 1) {
            val a = knots[i]
            val b = knots[i + 1]
            if (angleDeg in a.incomingAngleDeg..b.incomingAngleDeg) {
                val span = (b.incomingAngleDeg - a.incomingAngleDeg).coerceAtLeast(1e-4f)
                val t = (angleDeg - a.incomingAngleDeg) / span
                val delta = a.deltaAngleDeg + (b.deltaAngleDeg - a.deltaAngleDeg) * t
                val ret = a.speedRetention + (b.speedRetention - a.speedRetention) * t
                return delta to ret
            }
        }
        return knots.last().deltaAngleDeg to knots.last().speedRetention
    }
}
