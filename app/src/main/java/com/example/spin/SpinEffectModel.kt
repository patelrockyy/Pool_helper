package com.example.spin

import com.example.physics.Vector2
import kotlin.math.abs
import kotlin.math.sin

/**
 * Calibrated Plato spin parameters derived from Videos 1, 3, and 4 (16 shots, 23+ bounces):
 * - Preset UI order verified: [Center=NONE, Top=TOP, Bottom=BACK, Left=LEFT, Right=RIGHT]
 * - Shot 6 (0° head-on, 100% Left): zero lateral deflection on perpendicular hit
 * - V1_S9 (+15.0° running Right) & V3_S1 (-13.78° running Left): symmetric +11.2° / +12.0° past ideal
 * - V4_S2 (+17.71° Left check -> +7.68° run -> +16.93° check): running side ~15.5° shift + speed preserve;
 *   check side ~46% shift ratio + speed scrub; sidespin persists across 3-4 bounces via SpinState decay.
 * - V4_S1 (Top) & V4_S3 (Back): match no-spin angle loss closely, diverging primarily in speed retention.
 */
data class SpinCalibrationParams(
    val peakSideAngleShiftRad: Float = 0.270f, // ~15.5 deg peak oblique running-side shift
    val checkSideShiftRatio: Float = 0.46f,    // check-side shift vs running-side (measured in V4_S2)
    val runningSideSpeedBoost: Float = 0.06f,
    val checkSideSpeedLoss: Float = 0.08f,
    val topspinFollowTransfer: Float = 0.48f,
    val backspinDrawTransfer: Float = 0.54f,
    val topspinCushionSpeedGain: Float = 0.08f,
    val backspinCushionSpeedLoss: Float = 0.08f,
    val collisionThrowRad: Float = 0.018f,
    val isUiMappingVerified: Boolean = true
)

class SpinEffectModel(
    private val params: SpinCalibrationParams = SpinCalibrationParams()
) {

    /**
     * Computes cushion rebound angular shift (in radians) from sidespin.
     * Note: tangent = (-normal.y, normal.x) points to player's LEFT when facing the wall,
     * while sideIntensity = -1 for SPIN_LEFT and +1 for SPIN_RIGHT.
     * Therefore (-sideIntensity * tangentialVelocity) > 0 means RUNNING side.
     */
    fun cushionAngleShiftRadians(
        spinState: SpinState,
        incomingSpeed: Float,
        incomingFromNormalDeg: Float = 20f,
        tangentialVelocity: Float = 0f
    ): Float {
        if (abs(spinState.sideIntensity) < 0.02f) return 0f

        val obliqueWeight = when {
            incomingFromNormalDeg < 2f -> 0f
            incomingFromNormalDeg < 7f -> ((incomingFromNormalDeg - 2f) / 5f).coerceIn(0f, 1f)
            incomingFromNormalDeg <= 20f -> 1.0f
            else -> (1f - ((incomingFromNormalDeg - 20f) / 28f) * 0.65f).coerceIn(0.28f, 1f)
        }
        val speedFactor = (0.35f + 0.65f * (incomingSpeed / 2.6f).coerceIn(0f, 1.15f))
        val isRunning = (-spinState.sideIntensity * tangentialVelocity) >= 0f
        val sideModeRatio = if (abs(tangentialVelocity) < 0.02f || isRunning) {
            1.0f
        } else {
            params.checkSideShiftRatio
        }
        return spinState.sideIntensity * params.peakSideAngleShiftRad * obliqueWeight * speedFactor * sideModeRatio
    }

    fun cushionSpeedMultiplier(
        spinState: SpinState,
        tangentialVelocity: Float = 0f
    ): Float {
        val vertical = spinState.verticalIntensity
        val verticalAdj = if (vertical > 0f) {
            vertical * params.topspinCushionSpeedGain
        } else {
            vertical * params.backspinCushionSpeedLoss
        }
        val sideMag = abs(spinState.sideIntensity)
        val sideAdj = if (sideMag < 0.02f || abs(tangentialVelocity) < 0.02f) {
            0f
        } else if ((-spinState.sideIntensity * tangentialVelocity) >= 0f) {
            sideMag * params.runningSideSpeedBoost
        } else {
            -sideMag * params.checkSideSpeedLoss
        }
        return (1f + verticalAdj + sideAdj).coerceIn(0.72f, 1.16f)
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
