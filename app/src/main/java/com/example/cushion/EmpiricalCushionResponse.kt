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
    val baseRestitution: Float = 0.78f,
    /**
     * Measured from Plato Video 1 (Shots 7 vs 8):
     * Slower/medium impacts lose MORE angle toward the normal than max-power shots.
     */
    val lowSpeedExtraLossFactor: Float = 0.42f,
    val repeatedBounceLossRate: Float = 0.03f,
    val knotsBySpin: Map<SpinType, List<CushionAngleKnot>> = platoMeasuredKnots(),
    val edgeBiasDeg: Map<CushionEdge, Float> = CushionEdge.entries.associateWith { 0f }
) {
    companion object {
        /**
         * Calibrated from Plato Pool Video 1 (Shots 1..10):
         * - Shot 1 (0°, NoSpin): 0° -> 0°, ~0.76 speed retention
         * - Shot 8 (15°, NoSpin): 15.2° -> 10.9° (Δθ ≈ -4.3°) -> 3.7° -> 1.5°
         * - Shot 7 (41.4°, NoSpin, max power): 41.4° -> 38.0° (Δθ ≈ -3.4°)
         * - Shot 6 (0°, 100% Left): 0° -> 0° (zero lateral kick on head-on hit)
         * - Shot 9 (15°, 100% Right): 15.0° -> 26.2° (+11.2° past ideal)
         * - Shot 10 (38.1°, 100% Right): 38.1° -> 39.8° (+1.7° past ideal / +5.5° vs NoSpin)
         */
        fun platoMeasuredKnots(): Map<SpinType, List<CushionAngleKnot>> {
            val noSpinKnots = listOf(
                CushionAngleKnot(0f, 0.0f, 0.76f),
                CushionAngleKnot(15f, -4.3f, 0.78f),
                CushionAngleKnot(30f, -3.9f, 0.80f),
                CushionAngleKnot(45f, -3.4f, 0.82f),
                CushionAngleKnot(65f, -2.5f, 0.81f),
                CushionAngleKnot(80f, -1.2f, 0.78f)
            )
            return mapOf(
                SpinType.SPIN_NONE to noSpinKnots,
                SpinType.SPIN_LEFT to noSpinKnots.map { it.copy(speedRetention = it.speedRetention + 0.02f) },
                SpinType.SPIN_RIGHT to noSpinKnots.map { it.copy(speedRetention = it.speedRetention + 0.02f) },
                SpinType.SPIN_TOP to noSpinKnots.map { it.copy(deltaAngleDeg = it.deltaAngleDeg * 0.85f, speedRetention = (it.speedRetention + 0.07f).coerceAtMost(0.90f)) },
                SpinType.SPIN_BACK to noSpinKnots.map { it.copy(deltaAngleDeg = it.deltaAngleDeg * 1.15f, speedRetention = (it.speedRetention - 0.09f).coerceAtLeast(0.62f)) }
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
            bounceIndex = bounceIndex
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

        val spinSpeedMult = spinModel.cushionSpeedMultiplier(spinState)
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
