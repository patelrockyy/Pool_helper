package com.example.vision

import android.graphics.Bitmap
import android.graphics.Color
import com.example.physics.BallGroup
import com.example.physics.BallState
import com.example.physics.TableGeometry
import com.example.physics.Vector2
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

enum class ShotPhase(val label: String) {
    UNKNOWN("Waiting for Table"),
    STATIONARY("Balls Stationary"),
    AIMING("Shot Being Aimed"),
    IN_PROGRESS("Shot In Progress"),
    CUSHION_COLLISION("Cushion Impact"),
    BALL_COLLISION("Ball Collision"),
    POCKETED("Ball Pocketed"),
    NEW_SHOT_READY("New Shot Ready")
}

data class FrameTrackingResult(
    val balls: List<BallState>,
    val shotPhase: ShotPhase,
    val maxBallDisplacement: Float,
    val isAimingGuidelineVisible: Boolean
)

/**
 * Detects white cue ball and colored object balls inside TableScreenBounds
 * and tracks motion across frames to drive the shot-state machine.
 */
class BallTracker(
    private val geometry: TableGeometry = TableGeometry()
) {
    private var previousBalls: List<BallState> = emptyList()
    private var previousPhase: ShotPhase = ShotPhase.UNKNOWN
    private var stationaryFrameCount = 0

    fun reset() {
        previousBalls = emptyList()
        previousPhase = ShotPhase.UNKNOWN
        stationaryFrameCount = 0
    }

    fun processBitmap(
        bitmap: Bitmap,
        bounds: TableScreenBounds,
        aimingVisible: Boolean = false
    ): FrameTrackingResult {
        val pixels = IntArray(bitmap.width * bitmap.height)
        bitmap.getPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
        return processPixels(pixels, bitmap.width, bitmap.height, bounds, aimingVisible)
    }

    fun processPixels(
        pixels: IntArray,
        width: Int,
        height: Int,
        bounds: TableScreenBounds,
        aimingVisible: Boolean = false
    ): FrameTrackingResult {
        val detected = detectBallsInPixels(pixels, width, height, bounds)
        val maxDisp = computeMaxDisplacement(previousBalls, detected)

        val nextPhase = when {
            detected.isEmpty() -> ShotPhase.UNKNOWN
            maxDisp > 0.018f -> {
                stationaryFrameCount = 0
                val nearRail = detected.firstOrNull { it.id == 0 }?.let { cue ->
                    cue.position.x < 0.06f || cue.position.x > geometry.width - 0.06f ||
                        cue.position.y < 0.06f || cue.position.y > geometry.height - 0.06f
                } ?: false
                when {
                    previousBalls.size > detected.size && previousPhase == ShotPhase.IN_PROGRESS -> ShotPhase.POCKETED
                    nearRail -> ShotPhase.CUSHION_COLLISION
                    else -> ShotPhase.IN_PROGRESS
                }
            }
            else -> {
                stationaryFrameCount++
                when {
                    previousPhase == ShotPhase.IN_PROGRESS ||
                        previousPhase == ShotPhase.CUSHION_COLLISION ||
                        previousPhase == ShotPhase.POCKETED -> ShotPhase.NEW_SHOT_READY
                    aimingVisible -> ShotPhase.AIMING
                    stationaryFrameCount >= 2 && previousPhase == ShotPhase.NEW_SHOT_READY -> ShotPhase.NEW_SHOT_READY
                    else -> ShotPhase.STATIONARY
                }
            }
        }

        previousBalls = detected
        previousPhase = nextPhase

        return FrameTrackingResult(
            balls = detected,
            shotPhase = nextPhase,
            maxBallDisplacement = maxDisp,
            isAimingGuidelineVisible = aimingVisible
        )
    }

    fun detectBallsInPixels(
        pixels: IntArray,
        width: Int,
        height: Int,
        bounds: TableScreenBounds
    ): List<BallState> {
        val x0 = bounds.leftPx.toInt().coerceIn(0, width - 1)
        val x1 = bounds.rightPx.toInt().coerceIn(x0 + 1, width - 1)
        val y0 = bounds.topPx.toInt().coerceIn(0, height - 1)
        val y1 = bounds.bottomPx.toInt().coerceIn(y0 + 1, height - 1)

        // Expected ball radius in pixels (width = 1.0f in vertical 1:2 Plato coordinates)
        val expectedRadiusPx = (bounds.widthPx * geometry.ballRadius).coerceAtLeast(3f)
        val step = max(1, (expectedRadiusPx / 3.2f).toInt())

        val gridW = ((x1 - x0) / step) + 1
        val gridH = ((y1 - y0) / step) + 1
        val visited = BooleanArray(gridW * gridH)
        val nonFelt = BooleanArray(gridW * gridH)
        val hsv = FloatArray(3)

        for (gy in 0 until gridH) {
            val py = (y0 + gy * step).coerceAtMost(height - 1)
            for (gx in 0 until gridW) {
                val px = (x0 + gx * step).coerceAtMost(width - 1)
                val c = pixels[py * width + px]
                nonFelt[gy * gridW + gx] = !TableDetector.isPoolFeltColor(c, hsv)
            }
        }

        data class Blob(
            val cxPx: Float,
            val cyPx: Float,
            val areaPx: Float,
            val isWhiteCue: Boolean,
            val isDarkEight: Boolean
        )

        val blobs = mutableListOf<Blob>()
        val queue = IntArray(gridW * gridH)
        val minArea = (expectedRadiusPx * expectedRadiusPx * 1.0f)
        val maxArea = (expectedRadiusPx * expectedRadiusPx * 9.5f)

        for (gy in 0 until gridH) {
            for (gx in 0 until gridW) {
                val startIdx = gy * gridW + gx
                if (!nonFelt[startIdx] || visited[startIdx]) continue

                var head = 0
                var tail = 0
                queue[tail++] = startIdx
                visited[startIdx] = true

                var sumX = 0f
                var sumY = 0f
                var count = 0
                var minGx = gx
                var maxGx = gx
                var minGy = gy
                var maxGy = gy
                var whiteVotes = 0
                var darkVotes = 0

                while (head < tail) {
                    val idx = queue[head++]
                    val cx = idx % gridW
                    val cy = idx / gridW
                    val px = (x0 + cx * step).coerceAtMost(width - 1)
                    val py = (y0 + cy * step).coerceAtMost(height - 1)

                    sumX += px
                    sumY += py
                    count++
                    minGx = min(minGx, cx)
                    maxGx = max(maxGx, cx)
                    minGy = min(minGy, cy)
                    maxGy = max(maxGy, cy)

                    val c = pixels[py * width + px]
                    TableDetector.rgbToHsv(c, hsv)
                    if (hsv[1] < 0.24f && hsv[2] > 0.72f) whiteVotes++
                    if (hsv[2] < 0.22f) darkVotes++

                    val neighbors = intArrayOf(
                        if (cx > 0) idx - 1 else -1,
                        if (cx + 1 < gridW) idx + 1 else -1,
                        if (cy > 0) idx - gridW else -1,
                        if (cy + 1 < gridH) idx + gridW else -1
                    )
                    for (n in neighbors) {
                        if (n >= 0 && nonFelt[n] && !visited[n]) {
                            visited[n] = true
                            queue[tail++] = n
                        }
                    }
                }

                val areaPx = count * step * step.toFloat()
                val boxW = (maxGx - minGx + 1) * step.toFloat()
                val boxH = (maxGy - minGy + 1) * step.toFloat()
                val aspect = if (boxH > 0f) boxW / boxH else 99f

                // Filter out thin aiming lines and pocket corner noise by area & circular aspect ratio
                if (areaPx in minArea..maxArea && aspect in 0.55f..1.75f && count >= 4) {
                    val centerPxX = sumX / count
                    val centerPxY = sumY / count
                    val norm = bounds.screenToTable(centerPxX, centerPxY, geometry)
                    // Exclude pocket corner cutouts
                    if (geometry.isNearPocketMouth(norm) == null || count >= 6) {
                        blobs.add(
                            Blob(
                                cxPx = centerPxX,
                                cyPx = centerPxY,
                                areaPx = areaPx,
                                isWhiteCue = whiteVotes > count * 0.45f,
                                isDarkEight = darkVotes > count * 0.55f
                            )
                        )
                    }
                }
            }
        }

        if (blobs.isEmpty()) return emptyList()

        // Assign ball identities: cue ball (id = 0) to strongest white blob
        val cueBlob = blobs.firstOrNull { it.isWhiteCue }
        val result = mutableListOf<BallState>()
        var nextObjId = 1

        for (blob in blobs) {
            val pos = bounds.screenToTable(blob.cxPx, blob.cyPx, geometry)
            if (blob === cueBlob) {
                result.add(BallState(id = 0, position = pos, group = BallGroup.CUE))
            } else {
                val id = if (blob.isDarkEight && result.none { it.id == 8 }) 8 else {
                    if (nextObjId == 8) nextObjId++
                    nextObjId++
                }
                val group = if (id == 8) BallGroup.EIGHT else BallGroup.TARGET
                result.add(BallState(id = id, position = pos, group = group))
            }
        }
        return result
    }

    private fun computeMaxDisplacement(prev: List<BallState>, curr: List<BallState>): Float {
        if (prev.isEmpty() || curr.isEmpty()) return 0f
        var maxDist = 0f
        for (b in curr) {
            val nearest = prev.minOfOrNull { it.position.distanceTo(b.position) } ?: 0f
            if (nearest < 0.35f) { // ignore newly appeared/disappeared outliers
                maxDist = max(maxDist, nearest)
            }
        }
        return maxDist
    }
}
