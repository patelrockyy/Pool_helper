package com.example.overlay

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.view.View
import com.example.physics.BallGroup
import com.example.physics.PocketId
import com.example.physics.TableGeometry
import com.example.physics.Vector2
import com.example.solver.SimpleShotSolution
import com.example.solver.SimpleShotType
import com.example.solver.SimpleSolveResult
import com.example.vision.DetectedBallInfo
import com.example.vision.TableScreenBounds

/**
 * Fullscreen touch-passthrough overlay drawn directly over the live Plato Pool table.
 * Corrects for any status-bar/cutout offset via getLocationOnScreen() so guidelines
 * align 1:1 with the real physical table coordinates.
 */
class GuidelineOverlayView(
    context: Context,
    private val geometry: TableGeometry = TableGeometry()
) : View(context) {

    private var tableBounds: TableScreenBounds? = null
    private var detectedBalls: List<DetectedBallInfo> = emptyList()
    private var selectedTargetId: Int? = null
    private var requestedPocket: PocketId = PocketId.TOP_RIGHT
    private var solveResult: SimpleSolveResult? = null
    private var showGuidelines: Boolean = true
    private var showBallIds: Boolean = true
    private var showPocketRings: Boolean = true
    private val screenLoc = IntArray(2)

    private val tableFramePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 2.5f
        color = Color.argb(120, 38, 196, 142)
    }

    private val cueLinePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 7f
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
        color = Color.argb(245, 56, 189, 248) // Bright Cyan
    }

    private val cueExtendPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 3.5f
        pathEffect = DashPathEffect(floatArrayOf(12f, 12f), 0f)
        color = Color.argb(150, 56, 189, 248)
    }

    private val targetLinePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 6.5f
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
        color = Color.argb(245, 250, 204, 21) // Bright Gold
    }

    private val bankReboundPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 6.5f
        strokeCap = Paint.Cap.ROUND
        pathEffect = DashPathEffect(floatArrayOf(18f, 10f), 0f)
        color = Color.argb(245, 34, 197, 94) // Emerald
    }

    private val ghostRingPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 4.5f
        pathEffect = DashPathEffect(floatArrayOf(10f, 7f), 0f)
        color = Color.argb(245, 255, 255, 255)
    }

    private val bounceDotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.argb(250, 251, 113, 133) // Coral
    }

    private val bounceRingPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 3.5f
        color = Color.WHITE
    }

    private val ballRingPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 3f
        color = Color.argb(190, 226, 232, 240)
    }

    private val cueRingPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 4f
        color = Color.argb(235, 56, 189, 248)
    }

    private val selectedTargetPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 6f
        color = Color.argb(250, 250, 204, 21)
    }

    private val pocketIdlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 2.5f
        color = Color.argb(120, 255, 255, 255)
    }

    private val pocketActivePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 6.5f
        color = Color.argb(245, 34, 197, 94)
    }

    private val pocketFallbackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 6.5f
        color = Color.argb(245, 251, 146, 60) // Amber when auto-switched
    }

    private val badgeBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.argb(215, 13, 20, 24)
    }

    private val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textSize = 24f
        textAlign = Paint.Align.CENTER
        setTypeface(android.graphics.Typeface.create(android.graphics.Typeface.DEFAULT, android.graphics.Typeface.BOLD))
    }

    private val pocketLabelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(235, 241, 245, 249)
        textSize = 20f
        textAlign = Paint.Align.CENTER
        setTypeface(android.graphics.Typeface.create(android.graphics.Typeface.DEFAULT, android.graphics.Typeface.BOLD))
    }

    fun updateOverlay(
        bounds: TableScreenBounds?,
        balls: List<DetectedBallInfo>,
        selectedBallId: Int?,
        requestedPocketId: PocketId,
        result: SimpleSolveResult?,
        enabled: Boolean,
        drawBallIds: Boolean,
        drawPocketRings: Boolean
    ) {
        tableBounds = bounds
        detectedBalls = balls
        selectedTargetId = selectedBallId
        requestedPocket = requestedPocketId
        solveResult = result
        showGuidelines = enabled
        showBallIds = drawBallIds
        showPocketRings = drawPocketRings
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (!showGuidelines) return
        val bounds = tableBounds ?: return

        getLocationOnScreen(screenLoc)
        val offX = screenLoc[0].toFloat()
        val offY = screenLoc[1].toFloat()

        canvas.save()
        canvas.translate(-offX, -offY)

        val ballRadiusPx = bounds.widthPx * geometry.ballRadius

        // 1. Subtle detected table frame
        canvas.drawRect(bounds.leftPx, bounds.topPx, bounds.rightPx, bounds.bottomPx, tableFramePaint)

        // 2. All 6 selectable pockets
        val activeSol = (solveResult as? SimpleSolveResult.Success)?.solution
        if (showPocketRings) {
            for (pocket in geometry.pockets) {
                val p = bounds.tableToScreen(pocket.center, geometry)
                val paint = when {
                    activeSol != null && activeSol.activePocket == pocket.id ->
                        if (activeSol.switchedFromRequestedPocket) pocketFallbackPaint else pocketActivePaint
                    pocket.id == requestedPocket && activeSol == null -> pocketActivePaint
                    else -> pocketIdlePaint
                }
                val r = if (paint !== pocketIdlePaint) ballRadiusPx * 1.85f else ballRadiusPx * 1.35f
                canvas.drawCircle(p.x, p.y, r, paint)
                if (paint !== pocketIdlePaint) {
                    canvas.drawText(pocket.id.shortCode, p.x, p.y - r - 8f, pocketLabelPaint)
                }
            }
        }

        // 3. All detected balls & selected target highlight
        for (ball in detectedBalls) {
            val bp = bounds.tableToScreen(ball.position, geometry)
            val isSelected = ball.id == selectedTargetId
            when {
                ball.group == BallGroup.CUE -> {
                    canvas.drawCircle(bp.x, bp.y, ballRadiusPx * 1.2f, cueRingPaint)
                }
                isSelected -> {
                    canvas.drawCircle(bp.x, bp.y, ballRadiusPx * 1.45f, selectedTargetPaint)
                }
                else -> {
                    canvas.drawCircle(bp.x, bp.y, ballRadiusPx * 1.1f, ballRingPaint)
                }
            }
            if (showBallIds && ball.id != 0) {
                val tag = if (ball.isStripe) "${ball.id}*" else ball.label
                val by = bp.y - ballRadiusPx - 14f
                canvas.drawCircle(bp.x, by - 8f, 16f, badgeBgPaint)
                canvas.drawText(tag, bp.x, by, labelPaint)
            }
        }

        // 4. Extended predicted trajectory lines
        if (activeSol != null) {
            drawSolution(canvas, bounds, activeSol, ballRadiusPx)
        }

        canvas.restore()
    }

    private fun drawSolution(
        canvas: Canvas,
        bounds: TableScreenBounds,
        sol: SimpleShotSolution,
        ballRadiusPx: Float
    ) {
        // Cue trajectory (Cyan solid)
        drawPolyline(canvas, bounds, sol.cuePath, cueLinePaint)

        // Extended faint cue direction past ghost ball for easier manual alignment
        sol.extendedCueEnd?.let { ext ->
            val gp = bounds.tableToScreen(sol.ghostBall, geometry)
            val ep = bounds.tableToScreen(ext, geometry)
            canvas.drawLine(gp.x, gp.y, ep.x, ep.y, cueExtendPaint)
        }

        // Target trajectory: for Normal/Kick draw solid gold; for Bank draw gold -> bounce -> emerald dashed
        if (sol.shotType == SimpleShotType.BANK && sol.targetPath.size >= 3) {
            val t0 = bounds.tableToScreen(sol.targetPath[0], geometry)
            val b1 = bounds.tableToScreen(sol.targetPath[1], geometry)
            val p2 = bounds.tableToScreen(sol.targetPath[2], geometry)
            canvas.drawLine(t0.x, t0.y, b1.x, b1.y, targetLinePaint)
            canvas.drawLine(b1.x, b1.y, p2.x, p2.y, bankReboundPaint)
        } else {
            drawPolyline(canvas, bounds, sol.targetPath, targetLinePaint)
        }

        // Cushion contact dot (for Kickshot or Bank Shot)
        sol.cushionHitPoint?.let { hit ->
            val hp = bounds.tableToScreen(hit, geometry)
            canvas.drawCircle(hp.x, hp.y, 12f, bounceDotPaint)
            canvas.drawCircle(hp.x, hp.y, 12f, bounceRingPaint)
            val tag = if (sol.shotType == SimpleShotType.BANK) "B1" else "C1"
            canvas.drawText(tag, hp.x, hp.y - 20f, labelPaint)
        }

        // Ghost-ball contact ring
        val gp = bounds.tableToScreen(sol.ghostBall, geometry)
        canvas.drawCircle(gp.x, gp.y, ballRadiusPx, ghostRingPaint)
        canvas.drawCircle(gp.x, gp.y, 5f, bounceRingPaint)
    }

    private fun drawPolyline(
        canvas: Canvas,
        bounds: TableScreenBounds,
        points: List<Vector2>,
        paint: Paint
    ) {
        if (points.size < 2) return
        val path = Path()
        val first = bounds.tableToScreen(points.first(), geometry)
        path.moveTo(first.x, first.y)
        for (i in 1 until points.size) {
            val pt = bounds.tableToScreen(points[i], geometry)
            path.lineTo(pt.x, pt.y)
        }
        canvas.drawPath(path, paint)
    }
}
