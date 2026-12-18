package com.example.spin

import com.example.physics.Vector2
import kotlin.math.abs
import kotlin.math.sin

/**
 * Calibrated Plato spin parameters derived from Video 1:
 * - Preset UI order verified: [Center=NONE, Top=TOP, Bottom=BACK, Left=LEFT, Right=RIGHT]
 * - Shot 6 (0° head-on, 100% Left): zero lateral deflection on perpendicular hit
 * - Shot 9 (15° oblique, 100% Right): +15.3° vs no-spin (+11.2° vs ideal)
 * - Shot 10 (38.1° oblique, 100% Right): +5.5° vs no-spin
 */
data class SpinCalibrationParams(
    val peakSideAngleShiftRad: Float = 0.27f, // ~15.5 deg peak oblique shift
    val sideCushionSpeedBoost: Float = 0.04f,
    val topspinFollowTransfer: Float = 0.48f,
    val backspinDrawTransfer: Float = 0.54f,
    val topspinCushionSpeedGain: Float = 0.07f,
    val backspinCushionSpeedLoss: Float = 0.10f,
    val collisionThrowRad: Float = 0.018f,
    val isUiMappingVerified: Boolean = true
)

class SpinEffectModel(
    private val params: SpinCalibrationParams = SpinCalibrationParams()
) {

    /**
     * Computes cushion rebound angular shift (in radians) from sidespin.
     * Matches Video 1 Shots 6, 9, 10:
     * - Near 0° perpendicular contact -> ~0 shift (Shot 6)
     * - Peaks around 15°-25° oblique contact -> ~15° shift (Shot 9)
     * - Tapers toward ~5° at 38°-45° (Shot 10)
     */
    fun cushionAngleShiftRadians(
        spinState: SpinState,
        incomingSpeed: Float,
        incomingFromNormalDeg: Float = 20f,
        bounceIndex: Int = 0
    ): Float {
        if (abs(spinState.sideIntensity) < 0.02f) return 0f

        val obliqueWeight = when {
            incomingFromNormalDeg < 2f -> 0f
            incomingFromNormalDeg < 14f -> ((incomingFromNormalDeg - 2f) / 12f).coerceIn(0f, 1f)
            incomingFromNormalDeg <= 22f -> 1.0f
            else -> (1f - ((incomingFromNormalDeg - 22f) / 24f) * 0.90f).coerceIn(0.18f, 1f)
        }
        val speedFactor = (0.70f + 0.30f * (incomingSpeed / 3.2f).coerceIn(0f, 1.2f))
        val multiBounceAttenuation = when (bounceIndex) {
            0 -> 1.0f
            1 -> 0.55f
            else -> 0.30f
        }
        return spinState.sideIntensity * params.peakSideAngleShiftRad * obliqueWeight * speedFactor * multiBounceAttenuation
    }

    fun cushionSpeedMultiplier(spinState: SpinState): Float {
        val vertical = spinState.verticalIntensity
        val verticalAdj = if (vertical > 0f) {
            vertical * params.topspinCushionSpeedGain
        } else {
            vertical * params.backspinCushionSpeedLoss
        }
        val sideAdj = abs(spinState.sideIntensity) * params.sideCushionSpeedBoost
        return (1f + verticalAdj + sideAdj).coerceIn(0.74f, 1.15f)
    }

    fun postCollisionVerticalImpulse(
        cuePreVelocity: Vector2,
        impactNormal: Vector2,
        spinState: SpinState
    ): Vector2 {
        val speed = cuePreVelocity.length()
        if (speed < 0.01f || abs(spinState.verticalIntensity) < 0.02f) return Vector2.ZERO

        val preDir = cuePreVelocity / speed
        val fullness = abs(preDir.dot(impactNormal)).coerceIn(0f, 1f)
        val scale = if (spinState.verticalIntensity > 0f) {
            spinState.verticalIntensity * params.topspinFollowTransfer * fullness
        } else {
            spinState.verticalIntensity * params.backspinDrawTransfer * fullness
        }
        return preDir * (speed * scale)
    }

    fun objectBallThrowAngleRad(spinState: SpinState): Float {
        return -spinState.sideIntensity * params.collisionThrowRad
    }
}
