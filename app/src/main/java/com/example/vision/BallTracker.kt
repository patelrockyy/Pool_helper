package com.example.vision

import android.graphics.Bitmap
import com.example.physics.BallGroup
import com.example.physics.BallState
import com.example.physics.TableGeometry
import com.example.physics.Vector2
import com.example.solver.GameMode
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

enum class ShotPhase(val label: String) {
    UNKNOWN("Waiting for Table"),
    STATIONARY("Balls Stationary"),
    AIMING("Shot Being Aimed"),
    IN_PROGRESS("Balls Moving"),
    CUSHION_COLLISION("Cushion Impact"),
    BALL_COLLISION("Ball Collision"),
    POCKETED("Ball Pocketed"),
    NEW_SHOT_READY("Ready")
}

/**
 * Rich ball detection metadata for UI target-selection chips and overlay rings.
 */
data class DetectedBallInfo(
    val id: Int,
    val label: String,
    val position: Vector2,
    val radiusNorm: Float,
    val group: BallGroup,
    val colorArgb: Int,
    val isStripe: Boolean
) {
    fun toBallState(): BallState = BallState(
        id = id,
        position = position,
        radius = radiusNorm,
        group = group
    )
}

data class FrameTrackingResult(
    val balls: List<BallState>,
    val detectedInfo: List<DetectedBallInfo>,
    val shotPhase: ShotPhase,
    val maxBallDisplacement: Float,
    val isAimingGuidelineVisible: Boolean
)

/**
 * Fast on-device Plato Pool ball detector supporting both 8-ball (solid / stripe / 8-ball)
 * and 9-ball (numbered 1–9 by hue + stripe ratio).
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
        gameMode: GameMode = GameMode.EIGHT_BALL,
        aimingVisible: Boolean = false
    ): FrameTrackingResult {
        val pixels = IntArray(bitmap.width * bitmap.height)
        bitmap.getPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
        return processPixels(pixels, bitmap.width, bitmap.height, bounds, gameMode, aimingVisible)
    }

    fun processPixels(
        pixels: IntArray,
        width: Int,
        height: Int,
        bounds: TableScreenBounds,
        gameMode: GameMode = GameMode.EIGHT_BALL,
        aimingVisible: Boolean = false
    ): FrameTrackingResult {
        val infos = detectBallInfos(pixels, width, height, bounds, gameMode)
        val detected = infos.map { it.toBallState() }
        val maxDisp = computeMaxDisplacement(previousBalls, detected)

        val nextPhase = when {
            detected.isEmpty() -> ShotPhase.UNKNOWN
            maxDisp > 0.020f -> {
                stationaryFrameCount = 0
                if (previousBalls.size > detected.size && previousPhase == ShotPhase.IN_PROGRESS) {
                    ShotPhase.POCKETED
                } else {
                    ShotPhase.IN_PROGRESS
                }
            }
            else -> {
                stationaryFrameCount++
                when {
                    previousPhase == ShotPhase.IN_PROGRESS ||
                        previousPhase == ShotPhase.POCKETED -> ShotPhase.NEW_SHOT_READY
                    aimingVisible -> ShotPhase.AIMING
                    else -> ShotPhase.STATIONARY
                }
            }
        }

        previousBalls = detected
        previousPhase = nextPhase

        return FrameTrackingResult(
            balls = detected,
            detectedInfo = infos,
            shotPhase = nextPhase,
            maxBallDisplacement = maxDisp,
            isAimingGuidelineVisible = aimingVisible
        )
    }

    fun detectBallInfos(
        pixels: IntArray,
        width: Int,
        height: Int,
        bounds: TableScreenBounds,
        gameMode: GameMode = GameMode.EIGHT_BALL
    ): List<DetectedBallInfo> {
        val x0 = bounds.leftPx.toInt().coerceIn(0, width - 1)
        val x1 = bounds.rightPx.toInt().coerceIn(x0 + 1, width - 1)
        val y0 = bounds.topPx.toInt().coerceIn(0, height - 1)
        val y1 = bounds.bottomPx.toInt().coerceIn(y0 + 1, height - 1)

        val expectedRadiusPx = (bounds.widthPx * geometry.ballRadius).coerceAtLeast(3f)
        val step = max(1, (expectedRadiusPx / 3.4f).toInt())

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
            val radiusPx: Float,
            val whiteRatio: Float,
            val darkRatio: Float,
            val cueScore: Float,
            val dominantColorArgb: Int,
            val dominantHue: Float,
            val dominantSat: Float,
            val avgVal: Float
        )

        val blobs = mutableListOf<Blob>()
        val queue = IntArray(gridW * gridH)
        val minArea = expectedRadiusPx * expectedRadiusPx * 0.95f
        val maxArea = expectedRadiusPx * expectedRadiusPx * 9.5f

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
                var valSum = 0f

                // Track dominant chromatic color (excluding white specular highlights & black shadows)
                var colR = 0L
                var colG = 0L
                var colB = 0L
                var colCnt = 0L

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
                    valSum += hsv[2]
                    if (hsv[1] < 0.24f && hsv[2] > 0.72f) whiteVotes++
                    if (hsv[2] < 0.24f) darkVotes++
                    if (hsv[1] >= 0.30f && hsv[2] >= 0.22f) {
                        colR += (c ushr 16) and 0xFF
                        colG += (c ushr 8) and 0xFF
                        colB += c and 0xFF
                        colCnt++
                    }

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

                // Compact circularity filter rejects Plato aiming lines & rail shadows
                val fillRatio = areaPx / max(1f, boxW * boxH)
                if (areaPx in minArea..maxArea && aspect in 0.55f..1.75f && fillRatio >= 0.36f && count >= 4) {
                    val centerPxX = sumX / count
                    val centerPxY = sumY / count
                    val norm = bounds.screenToTable(centerPxX, centerPxY, geometry)
                    // Exclude dark pocket cutouts sitting directly inside the 6 pockets
                    val nearPocket = geometry.pockets.any { it.center.distanceTo(norm) < geometry.ballRadius * 1.45f }
                    val whiteRatio = whiteVotes.toFloat() / count
                    val darkRatio = darkVotes.toFloat() / count
                    if (nearPocket && darkRatio > 0.45f) continue

                    val avgR = if (colCnt > 0) (colR / colCnt).toInt().coerceIn(0, 255) else if (whiteRatio > 0.5f) 245 else 35
                    val avgG = if (colCnt > 0) (colG / colCnt).toInt().coerceIn(0, 255) else if (whiteRatio > 0.5f) 245 else 35
                    val avgB = if (colCnt > 0) (colB / colCnt).toInt().coerceIn(0, 255) else if (whiteRatio > 0.5f) 245 else 40
                    val domArgb = packArgb(255, avgR, avgG, avgB)
                    val domHsv = FloatArray(3)
                    TableDetector.rgbToHsv(domArgb, domHsv)

                    val approxRadiusPx = ((boxW + boxH) * 0.25f).coerceIn(expectedRadiusPx * 0.72f, expectedRadiusPx * 1.28f)
                    val cueScore = whiteRatio - darkRatio * 0.5f

                    blobs.add(
                        Blob(
                            cxPx = centerPxX,
                            cyPx = centerPxY,
                            radiusPx = approxRadiusPx,
                            whiteRatio = whiteRatio,
                            darkRatio = darkRatio,
                            cueScore = cueScore,
                            dominantColorArgb = domArgb,
                            dominantHue = domHsv[0],
                            dominantSat = domHsv[1],
                            avgVal = valSum / count
                        )
                    )
                }
            }
        }

        if (blobs.isEmpty()) return emptyList()

        // Strongest high-white blob is the cue ball (id = 0)
        val cueBlob = blobs.filter { it.whiteRatio >= 0.42f }.maxByOrNull { it.cueScore }
        val result = mutableListOf<DetectedBallInfo>()
        val usedIds = mutableSetOf<Int>()

        // Put cue ball first
        if (cueBlob != null) {
            result.add(
                DetectedBallInfo(
                    id = 0,
                    label = "Cue",
                    position = bounds.screenToTable(cueBlob.cxPx, cueBlob.cyPx, geometry),
                    radiusNorm = geometry.ballRadius,
                    group = BallGroup.CUE,
                    colorArgb = packArgb(255, 245, 245, 242),
                    isStripe = false
                )
            )
            usedIds.add(0)
        }

        var nextSolid = 1
        var nextStripe = 9
        var nextGeneric = 1

        for (blob in blobs) {
            if (blob === cueBlob) continue
            val pos = bounds.screenToTable(blob.cxPx, blob.cyPx, geometry)
            val isDarkEight = blob.darkRatio > 0.52f || (blob.avgVal < 0.28f && blob.dominantSat < 0.35f)
            val isStripe = !isDarkEight && blob.whiteRatio in 0.19f..0.60f

            val (id, group, label) = when {
                isDarkEight && !usedIds.contains(8) -> Triple(8, BallGroup.EIGHT, "8")
                gameMode == GameMode.NINE_BALL -> {
                    val guessed = guessNineBallNumber(blob.dominantHue, blob.dominantSat, isStripe, usedIds)
                    val grp = if (isStripe || guessed == 9) BallGroup.STRIPE else BallGroup.SOLID
                    Triple(guessed, grp, "$guessed")
                }
                isStripe -> {
                    while (usedIds.contains(nextStripe)) nextStripe++
                    val sId = nextStripe++
                    Triple(sId, BallGroup.STRIPE, "$sId")
                }
                else -> {
                    while (nextSolid == 8 || usedIds.contains(nextSolid)) nextSolid++
                    val sId = nextSolid++
                    Triple(sId, BallGroup.SOLID, "$sId")
                }
            }
            usedIds.add(id)

            // Guard against odd duplicates if hue matching overflows
            val finalId = if (result.any { it.id == id }) {
                while (usedIds.contains(nextGeneric)) nextGeneric++
                usedIds.add(nextGeneric)
                nextGeneric++
            } else id

            result.add(
                DetectedBallInfo(
                    id = finalId,
                    label = if (group == BallGroup.EIGHT) "8" else label,
                    position = pos,
                    radiusNorm = geometry.ballRadius,
                    group = group,
                    colorArgb = if (group == BallGroup.EIGHT) packArgb(255, 22, 24, 28) else blob.dominantColorArgb,
                    isStripe = isStripe
                )
            )
        }

        return result.sortedWith(compareBy({ if (it.id == 0) -1 else it.id }))
    }

    private fun guessNineBallNumber(
        hue: Float,
        sat: Float,
        isStripe: Boolean,
        usedIds: Set<Int>
    ): Int {
        val preferred = when {
            sat < 0.25f -> 9
            hue in 38f..72f -> if (isStripe) 9 else 1
            hue in 18f..38f -> 5
            hue in 72f..170f -> 6
            hue in 170f..255f -> 2
            hue in 255f..315f -> 4
            hue in 315f..360f || hue in 0f..18f -> 3
            else -> 7
        }
        if (!usedIds.contains(preferred)) return preferred
        // Fallback to first unused 1..9
        for (n in 9 downTo 1) {
            if (!usedIds.contains(n)) return n
        }
        return (usedIds.maxOrNull() ?: 9) + 1
    }

    private fun computeMaxDisplacement(prev: List<BallState>, curr: List<BallState>): Float {
        if (prev.isEmpty() || curr.isEmpty()) return 0f
        var maxDist = 0f
        for (b in curr) {
            val nearest = prev.minOfOrNull { it.position.distanceTo(b.position) } ?: 0f
            if (nearest < 0.35f) {
                maxDist = max(maxDist, nearest)
            }
        }
        return maxDist
    }

    private fun packArgb(a: Int, r: Int, g: Int, b: Int): Int {
        return ((a and 0xFF) shl 24) or ((r and 0xFF) shl 16) or ((g and 0xFF) shl 8) or (b and 0xFF)
    }
}
