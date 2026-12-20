package com.example.vision

import android.graphics.Bitmap
import android.graphics.Color
import com.example.physics.PocketId
import com.example.physics.TableGeometry
import com.example.physics.Vector2
import kotlin.math.max
import kotlin.math.min

data class TableScreenBounds(
    val leftPx: Float,
    val topPx: Float,
    val rightPx: Float,
    val bottomPx: Float,
    val frameWidth: Int,
    val frameHeight: Int,
    val confidence: Float
) {
    val widthPx: Float get() = (rightPx - leftPx).coerceAtLeast(1f)
    val heightPx: Float get() = (bottomPx - topPx).coerceAtLeast(1f)

    fun screenToTable(px: Float, py: Float, geometry: TableGeometry = TableGeometry()): Vector2 {
        val nx = ((px - leftPx) / widthPx) * geometry.width
        val ny = ((py - topPx) / heightPx) * geometry.height
        return Vector2(nx, ny)
    }

    fun tableToScreen(pos: Vector2, geometry: TableGeometry = TableGeometry()): Vector2 {
        val px = leftPx + (pos.x / geometry.width) * widthPx
        val py = topPx + (pos.y / geometry.height) * heightPx
        return Vector2(px, py)
    }

    fun pocketScreenCenters(geometry: TableGeometry = TableGeometry()): Map<PocketId, Vector2> {
        return geometry.pockets.associate { it.id to tableToScreen(it.center, geometry) }
    }

    /**
     * Converts bounds detected on a downscaled capture bitmap into full physical screen pixels.
     */
    fun scaleToScreen(screenWidth: Int, screenHeight: Int): TableScreenBounds {
        if (frameWidth <= 0 || frameHeight <= 0) return this
        val sx = screenWidth.toFloat() / frameWidth.toFloat()
        val sy = screenHeight.toFloat() / frameHeight.toFloat()
        return copy(
            leftPx = leftPx * sx,
            topPx = topPx * sy,
            rightPx = rightPx * sx,
            bottomPx = bottomPx * sy,
            frameWidth = screenWidth,
            frameHeight = screenHeight
        )
    }
}

/**
 * On-device Plato pool table detector using HSV felt color segmentation
 * and rail edge projection. Caches bounds across frames for real-time speed.
 */
class TableDetector {
    private var cachedBounds: TableScreenBounds? = null

    fun clearCache() {
        cachedBounds = null
    }

    fun getCachedOrDetect(bitmap: Bitmap, forceRedetect: Boolean = false): TableScreenBounds? {
        val cached = cachedBounds
        if (!forceRedetect && cached != null &&
            cached.frameWidth == bitmap.width && cached.frameHeight == bitmap.height &&
            cached.confidence >= 0.45f
        ) {
            return cached
        }
        val pixels = IntArray(bitmap.width * bitmap.height)
        bitmap.getPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
        val detected = detectFromPixels(pixels, bitmap.width, bitmap.height)
        if (detected != null && detected.confidence >= 0.40f) {
            cachedBounds = detected
        }
        return detected
    }

    /**
     * Pure pixel-buffer detection (also directly testable on JVM without Bitmap hardware).
     */
    fun detectFromPixels(pixels: IntArray, width: Int, height: Int): TableScreenBounds? {
        if (width < 40 || height < 40 || pixels.size < width * height) return null

        val stride = max(2, min(width, height) / 140)
        val rowFeltCounts = IntArray(height)
        val colFeltCounts = IntArray(width)
        var totalSamples = 0
        var totalFelt = 0
        val hsv = FloatArray(3)

        var y = 0
        while (y < height) {
            var x = 0
            while (x < width) {
                totalSamples++
                val c = pixels[y * width + x]
                if (isPoolFeltColor(c, hsv)) {
                    totalFelt++
                    rowFeltCounts[y]++
                    colFeltCounts[x]++
                }
                x += stride
            }
            y += stride
        }

        if (totalSamples == 0 || totalFelt < 12) return null
        val feltFraction = totalFelt.toFloat() / totalSamples.toFloat()
        if (feltFraction < 0.08f) return null

        val rowPeak = rowFeltCounts.maxOrNull() ?: 0
        val colPeak = colFeltCounts.maxOrNull() ?: 0
        if (rowPeak < 3 || colPeak < 3) return null

        val rowThresh = max(2, (rowPeak * 0.50f).toInt())
        val colThresh = max(2, (colPeak * 0.50f).toInt())

        var top = 0
        while (top < height && rowFeltCounts[top] < rowThresh) top++
        var bottom = height - 1
        while (bottom > top && rowFeltCounts[bottom] < rowThresh) bottom--

        var left = 0
        while (left < width && colFeltCounts[left] < colThresh) left++
        var right = width - 1
        while (right > left && colFeltCounts[right] < colThresh) right--

        val spanW = right - left
        val spanH = bottom - top
        if (spanW < width * 0.28f || spanH < height * 0.28f) return null

        val verticalAspect = spanH.toFloat() / spanW.toFloat()
        val aspectScore = if (verticalAspect in 1.70f..2.28f) 1.0f else 0.65f
        val confidence = ((feltFraction * 2.4f).coerceIn(0.25f, 0.98f) * aspectScore).coerceIn(0f, 1f)

        return TableScreenBounds(
            leftPx = left.toFloat(),
            topPx = top.toFloat(),
            rightPx = right.toFloat(),
            bottomPx = bottom.toFloat(),
            frameWidth = width,
            frameHeight = height,
            confidence = confidence
        )
    }

    companion object {
        /**
         * Matches typical Plato Pool emerald, classic green, and tournament blue/teal felts.
         */
        fun isPoolFeltColor(argb: Int, hsvOut: FloatArray = FloatArray(3)): Boolean {
            rgbToHsv(argb, hsvOut)
            val h = hsvOut[0] // 0..360
            val s = hsvOut[1] // 0..1
            val v = hsvOut[2] // 0..1
            return h in 105f..215f && s >= 0.28f && v in 0.16f..0.78f
        }

        fun rgbToHsv(argb: Int, out: FloatArray) {
            val r = ((argb ushr 16) and 0xFF) / 255f
            val g = ((argb ushr 8) and 0xFF) / 255f
            val b = (argb and 0xFF) / 255f
            val maxC = max(r, max(g, b))
            val minC = min(r, min(g, b))
            val delta = maxC - minC

            val h = when {
                delta < 1e-5f -> 0f
                maxC == r -> 60f * (((g - b) / delta) % 6f)
                maxC == g -> 60f * (((b - r) / delta) + 2f)
                else -> 60f * (((r - g) / delta) + 4f)
            }.let { if (it < 0f) it + 360f else it }

            val s = if (maxC < 1e-5f) 0f else delta / maxC
            out[0] = h
            out[1] = s
            out[2] = maxC
        }
    }
}
