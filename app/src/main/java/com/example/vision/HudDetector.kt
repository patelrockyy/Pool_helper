package com.example.vision

import android.graphics.Bitmap
import android.graphics.Color
import com.example.physics.BallState
import com.example.physics.TableGeometry
import com.example.physics.Vector2
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin

data class HudDetectionResult(
    val aimingDirection: Vector2?,
    val estimatedPower: Float?,
    val aimingGuidelineDetected: Boolean
)

/**
 * Estimates Plato HUD indicators locally from pixels:
 * - Aiming guideline ray radiating from the cue ball
 * - Power slider fill ratio [0..1] along the right/bottom HUD strip
 */
class HudDetector(
    private val geometry: TableGeometry = TableGeometry()
) {
    fun analyzeBitmap(
        bitmap: Bitmap,
        bounds: TableScreenBounds,
        cueBall: BallState?
    ): HudDetectionResult {
        val pixels = IntArray(bitmap.width * bitmap.height)
        bitmap.getPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
        return analyzePixels(pixels, bitmap.width, bitmap.height, bounds, cueBall)
    }

    fun analyzePixels(
        pixels: IntArray,
        width: Int,
        height: Int,
        bounds: TableScreenBounds,
        cueBall: BallState?
    ): HudDetectionResult {
        val aimDir = if (cueBall != null) {
            detectAimRay(pixels, width, height, bounds, cueBall)
        } else null

        val power = detectPowerBarRatio(pixels, width, height, bounds)
        return HudDetectionResult(
            aimingDirection = aimDir,
            estimatedPower = power,
            aimingGuidelineDetected = aimDir != null
        )
    }

    private fun detectAimRay(
        pixels: IntArray,
        width: Int,
        height: Int,
        bounds: TableScreenBounds,
        cueBall: BallState
    ): Vector2? {
        val cuePx = bounds.tableToScreen(cueBall.position, geometry)
        val radiusPx = bounds.widthPx * geometry.ballRadius
        val hsv = FloatArray(3)
        var bestAngle = 0f
        var bestScore = 0

        // Sample 72 radial directions (5° increments) just outside the cue ball
        for (degIdx in 0 until 72) {
            val rad = Math.toRadians((degIdx * 5).toDouble()).toFloat()
            val dx = cos(rad)
            val dy = sin(rad)
            var brightHits = 0
            for (step in 2..14) {
                val dist = radiusPx * 1.4f + step * (radiusPx * 0.45f)
                val sx = (cuePx.x + dx * dist).toInt()
                val sy = (cuePx.y + dy * dist).toInt()
                if (sx !in bounds.leftPx.toInt()..bounds.rightPx.toInt() ||
                    sy !in bounds.topPx.toInt()..bounds.bottomPx.toInt()
                ) break
                val c = pixels[sy.coerceIn(0, height - 1) * width + sx.coerceIn(0, width - 1)]
                TableDetector.rgbToHsv(c, hsv)
                if (hsv[1] < 0.25f && hsv[2] > 0.80f) {
                    brightHits++
                }
            }
            if (brightHits > bestScore) {
                bestScore = brightHits
                bestAngle = rad
            }
        }

        return if (bestScore >= 6) Vector2.fromAngle(bestAngle) else null
    }

    private fun detectPowerBarRatio(
        pixels: IntArray,
        width: Int,
        height: Int,
        bounds: TableScreenBounds
    ): Float? {
        // Plato Pool places the vertical power slider on the LEFT side outside the felt
        val scanX = (bounds.leftPx * 0.36f).toInt().coerceIn(0, width - 1)
        if (bounds.leftPx < 24f) return null

        val yStart = (bounds.topPx + bounds.heightPx * 0.14f).toInt().coerceIn(0, height - 1)
        val yEnd = (bounds.bottomPx - bounds.heightPx * 0.16f).toInt().coerceIn(yStart + 1, height - 1)
        val hsv = FloatArray(3)
        var activeRows = 0
        var totalRows = 0

        for (y in yStart..yEnd step 2) {
            totalRows++
            val c = pixels[y * width + scanX]
            TableDetector.rgbToHsv(c, hsv)
            // Plato green -> yellow -> orange -> red power fill
            if ((hsv[0] <= 135f || hsv[0] >= 340f) && hsv[1] > 0.50f && hsv[2] > 0.55f) {
                activeRows++
            }
        }

        if (totalRows == 0 || activeRows < 4) return null
        return (activeRows.toFloat() / totalRows.toFloat()).coerceIn(0.05f, 1.0f)
    }
}
