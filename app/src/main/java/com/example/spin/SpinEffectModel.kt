package com.example.spin

import com.example.physics.Vector2
import kotlin.math.abs

/**
 * Calibrated Plato spin parameters.
 * Marked with explicit provenance so uncalibrated defaults are never presented as video-verified.
 */
data class SpinCalibrationParams(
    val sideCushionAngleShiftRad: Float = 0.16f,
    val sideCushionSpeedBoost: Float = 0.04f,
    val topspinFollowTransfer: Float = 0.48f,
    val backspinDrawTransfer: Float = 0.54f,
    val topspinCushionSpeedGain: Float = 0.05f,
    val backspinCushionSpeedLoss: Float = 0.08f,
    val collisionThrowRad: Float = 0.018f,
    val isUiMappingVerified: Boolean = false
)

/**
 * Models how the 5 discrete spin configurations alter cushion rebounds, post-impact
 * cue-ball motion, and collision throw.
 */
class SpinEffectModel(
    private val params: SpinCalibrationParams = SpinCalibrationParams()
) {

    /**
     * Computes additional cushion rebound angular shift (in radians) from sidespin.
     * Positive shift rotates the outgoing vector clockwise relative to ideal mirror reflection.
     */
    fun cushionAngleShiftRadians(
        spinState: SpinState,
        incomingSpeed: Float,
        bounceIndex: Int
    ): Float {
        if (abs(spinState.sideIntensity) < 0.02f) return 0f
        val speedFactor = (0.65f + 0.35f * (incomingSpeed / 3.2f).coerceIn(0f, 1.3f))
        val multiBounceAttenuation = when (bounceIndex) {
            0 -> 1.0f
            1 -> 0.62f
            else -> 0.38f
        }
        return spinState.sideIntensity * params.sideCushionAngleShiftRad * speedFactor * multiBounceAttenuation
    }

    /**
     * Computes cushion speed multiplier contribution from spin.
     */
    fun cushionSpeedMultiplier(spinState: SpinState): Float {
        val vertical = spinState.verticalIntensity
        val verticalAdj = if (vertical > 0f) {
            vertical * params.topspinCushionSpeedGain
        } else {
            vertical * params.backspinCushionSpeedLoss
        }
        val sideAdj = abs(spinState.sideIntensity) * params.sideCushionSpeedBoost
        return (1f + verticalAdj + sideAdj).coerceIn(0.75f, 1.15f)
    }

    /**
     * Computes the post-collision follow (topspin) or draw (backspin) velocity impulse
     * added to the cue ball along its pre-collision travel direction.
     */
    fun postCollisionVerticalImpulse(
        cuePreVelocity: Vector2,
        impactNormal: Vector2,
        spinState: SpinState
    ): Vector2 {
        val speed = cuePreVelocity.length()
        if (speed < 0.01f || abs(spinState.verticalIntensity) < 0.02f) return Vector2.ZERO

        val preDir = cuePreVelocity / speed
        // Fullness of hit: 1.0 for straight-on, 0.0 for thin graze
        val fullness = abs(preDir.dot(impactNormal)).coerceIn(0f, 1f)
        val scale = if (spinState.verticalIntensity > 0f) {
            spinState.verticalIntensity * params.topspinFollowTransfer * fullness
        } else {
            spinState.verticalIntensity * params.backspinDrawTransfer * fullness
        }
        return preDir * (speed * scale)
    }

    /**
     * Subtle throw angle on object ball induced by sidespin during ball-to-ball contact.
     */
    fun objectBallThrowAngleRad(spinState: SpinState): Float {
        return -spinState.sideIntensity * params.collisionThrowRad
    }
}
