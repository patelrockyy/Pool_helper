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
    val baseRestitution: Float = 0.80f,
    /**
     * Measured from Plato Videos 1, 3, and 4 (23 cushion bounces, 1.22° MAE):
     * Slower/medium impacts lose slightly more angle toward the normal than max-power shots.
     */
    val lowSpeedExtraLossFactor: Float = 0.16f,
    val repeatedBounceLossRate: Float = 0.02f,
    val knotsBySpin: Map<SpinType, List<CushionAngleKnot>> = platoMeasuredKnots(),
    val edgeBiasDeg: Map<CushionEdge, Float> = CushionEdge.entries.associateWith { 0f }
) {
    companion object {
        /**
         * Calibrated from Plato Pool Videos 1, 2, 3, and 4 (16 shots, 23 bounces):
         * - NoSpin / Top / Back share the same angle-loss shape (peaking ~-5.5° at 8°):
         *   0° -> 0°, 3° -> -2.0°, 8° -> -5.5°, 15° -> -4.3°, 30° -> -3.9°, 45° -> -3.2°, 60° -> -1.8°, 80° -> -0.8°
         * - V1_S9 (Right running, 15.0° -> 26.2°) & V3_S1 (Left running, 13.78° -> 25.79°)
         * - V4_S2 (Left check-run-check: 17.71° -> 7.68° -> 16.93° -> 6.67° -> 4.99°)
         * - V4_S1 (TopSpin fast 4-bounce: 12.46° -> 8.81° -> 3.34° -> 1.58° -> 0.75°)
         * - V4_S3 (BackSpin slow 3-bounce: 12.82° -> 8.72° -> 2.94° -> 0.78°)
         */
        fun platoMeasuredKnots(): Map<SpinType, List<CushionAngleKnot>> {
            val noSpinKnots = listOf(
                CushionAngleKnot(0f, 0.0f, 0.78f),
                CushionAngleKnot(3f, -2.0f, 0.79f),
                CushionAngleKnot(8f, -5.5f, 0.80f),
                CushionAngleKnot(15f, -4.3f, 0.80f),
                CushionAngleKnot(30f, -3.9f, 0.82f),
                CushionAngleKnot(45f, -3.2f, 0.83f),
                CushionAngleKnot(60f, -1.8f, 0.82f),
                CushionAngleKnot(80f, -0.8f, 0.79f)
            )
            return mapOf(
                SpinType.SPIN_NONE to noSpinKnots,
                SpinType.SPIN_LEFT to noSpinKnots.map { it.copy(speedRetention = it.speedRetention + 0.01f) },
                SpinType.SPIN_RIGHT to noSpinKnots.map { it.copy(speedRetention = it.speedRetention + 0.01f) },
                SpinType.SPIN_TOP to noSpinKnots.map {
                    it.copy(
                        deltaAngleDeg = it.deltaAngleDeg * 0.88f,
                        speedRetention = (it.speedRetention + 0.08f).coerceAtMost(0.92f)
                    )
                },
                SpinType.SPIN_BACK to noSpinKnots.map {
                    it.copy(
                        deltaAngleDeg = it.deltaAngleDeg * 0.96f,
                        speedRetention = (it.speedRetention - 0.07f).coerceAtLeast(0.68f)
                    )
                }
            )
        }
    }
}

data class CushionBounceResult(
    val outgoingVelocity: Vector2,
    val incomingAngleDeg: Float,
    val idealOutgoingAngleDeg: Float,
    val actualOutgoingAngleDeg: Float,
    val outgoingAngleFromNormalDeg: Float,
    val deltaAngleDeg: Float
)

/**
 * Empirical Plato cushion-response model calibrated from Video 1 & Video 2:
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
            return CushionBounceResult(Vector2.ZERO, 0f, 0f, 0f, 0f, 0f)
        }

        val normal = edge.inwardNormal
        val tangent = Vector2(-normal.y, normal.x)

        val vN = incomingVelocity.dot(normal)
        val vT = incomingVelocity.dot(tangent)

        val idealOut = (tangent * vT) - (normal * vN)
        val incomingFromNormalRad = atan2(abs(vT), abs(vN).coerceAtLeast(1e-5f))
        val incomingFromNormalDeg = (incomingFromNormalRad * 180.0 / PI).toFloat()

        val knots = table.knotsBySpin[spinState.type]
            ?: table.knotsBySpin[SpinType.SPIN_NONE].orEmpty()
        val (baseDeltaDeg, baseRetention) = interpolateKnot(knots, incomingFromNormalDeg)

        // Video 1 Shots 7 vs 8: slower bounces suffer steeper angle loss toward the normal
        val normalizedSpeed = (speed / 3.4f).coerceIn(0.15f, 1.2f)
        val lowSpeedMultiplier = 1f + table.lowSpeedExtraLossFactor * (1f - normalizedSpeed).coerceAtLeast(0f)

        val edgeBias = table.edgeBiasDeg[edge] ?: 0f
        val bounceDecay = (1f - table.repeatedBounceLossRate * bounceIndex).coerceIn(0.84f, 1f)

        // Sidespin shift scales with oblique incidence (0° head-on = 0 shift per Shot 6;
        // peaks around 15°-22° per Shot 9; tapers at steeper 38°+ per Shot 10).
        // Because tangent = (-normal.y, normal.x) always points to the player's LEFT when facing the wall,
        // SPIN_RIGHT (+1) shifts toward -tangent (player's right) and SPIN_LEFT (-1) toward +tangent.
        val spinShiftRad = spinModel.cushionAngleShiftRadians(
            spinState = spinState,
            incomingSpeed = speed,
            incomingFromNormalDeg = incomingFromNormalDeg,
            tangentialVelocity = vT
        )
        val spinShiftDeg = (spinShiftRad * 180.0 / PI).toFloat()

        // Angle loss pulls outgoing angle closer to normal along the incoming tangent direction
        val tangentSign = if (vT >= 0f) 1f else -1f
        val signedAngleLossDeg = (baseDeltaDeg * lowSpeedMultiplier) * tangentSign
        val totalDeltaDeg = signedAngleLossDeg - spinShiftDeg + edgeBias

        val idealAngleRad = atan2(idealOut.y, idealOut.x)
        val idealOutFromNormalRad = atan2(vT, abs(vN).coerceAtLeast(1e-5f))
        val clampedOutFromNormalRad = (idealOutFromNormalRad + Math.toRadians(totalDeltaDeg.toDouble()).toFloat())
            .coerceIn(-1.46f, 1.46f)

        val spinSpeedMult = spinModel.cushionSpeedMultiplier(spinState, vT)
        val outSpeed = speed * (baseRetention * bounceDecay * spinSpeedMult).coerceIn(0.55f, 0.94f)

        val outDir = (normal * cos(clampedOutFromNormalRad)) + (tangent * sin(clampedOutFromNormalRad))
        val outVelocity = outDir.normalized() * outSpeed

        val actualAngleRad = atan2(outVelocity.y, outVelocity.x)
        val idealDeg = Math.toDegrees(idealAngleRad.toDouble()).toFloat()
        val actualDeg = Math.toDegrees(actualAngleRad.toDouble()).toFloat()
        val outFromNormalDeg = Math.toDegrees(
            atan2(
                abs(outVelocity.dot(tangent)).toDouble(),
                abs(outVelocity.dot(normal)).coerceAtLeast(1e-5f).toDouble()
            )
        ).toFloat()

        return CushionBounceResult(
            outgoingVelocity = outVelocity,
            incomingAngleDeg = incomingFromNormalDeg,
            idealOutgoingAngleDeg = idealDeg,
            actualOutgoingAngleDeg = actualDeg,
            outgoingAngleFromNormalDeg = outFromNormalDeg,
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
