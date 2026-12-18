package com.example.overlay

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.view.View
import com.example.physics.TableGeometry
import com.example.physics.Vector2
import com.example.ranking.RankedSolution
import com.example.vision.TableScreenBounds

/**
 * Touch-passthrough transparent overlay Canvas drawn directly over Plato Pool.
 * Uses distinct line styles for cue-ball path (solid glowing cyan/gold),
 * cushion bounce markers, ghost-ball contact ring, and object-ball path (dashed coral).
 */
class GuidelineOverlayView(
    context: Context,
    private val geometry: TableGeometry = TableGeometry()
) : View(context) {

    private var tableBounds: TableScreenBounds? = null
    private var solution: RankedSolution? = null
    private var showGuidelines: Boolean = true

    private val tableFramePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 2.5f
        color = Color.argb(110, 38, 196, 142)
    }

    private val cueLinePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 6f
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
        color = Color.argb(235, 56, 189, 248) // TrajectoryCyan
    }

    private val objectLinePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 5.5f
        strokeCap = Paint.Cap.ROUND
        pathEffect = DashPathEffect(floatArrayOf(18f, 12f), 0f)
        color = Color.argb(240, 230, 168, 58) // CueGold
    }

    private val ghostRingPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 4f
        pathEffect = DashPathEffect(floatArrayOf(10f, 8f), 0f)
        color = Color.argb(240, 241, 245, 243)
    }

    private val cushionMarkerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.argb(245, 251, 113, 133) // TrajectoryCoral
    }

    private val pocketHighlightPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 6f
        color = Color.argb(245, 34, 197, 94)
    }

    private val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textSize = 26f
        isFakeBoldText = true
    }

    fun updateOverlay(
        bounds: TableScreenBounds?,
        rankedSolution: RankedSolution?,
        enabled: Boolean
    ) {
        tableBounds = bounds
        solution = rankedSolution
        showGuidelines = enabled
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (!showGuidelines) return
        val bounds = tableBounds ?: return

        // Subtle detected table alignment outline
        canvas.drawRect(bounds.leftPx, bounds.topPx, bounds.rightPx, bounds.bottomPx, tableFramePaint)

        val sol = solution ?: return
        val cand = sol.candidate
        val sim = cand.simulation
        val ballRadiusPx = bounds.heightPx * geometry.ballRadius

        // 1. Cue ball trajectory polyline
        val cuePoints = sim.ballTrajectories[0].orEmpty()
        drawPolyline(canvas, bounds, cuePoints, cueLinePaint)

        // 2. Object ball trajectory polyline (dashed)
        val objPoints = sim.ballTrajectories[cand.targetBallId].orEmpty()
        drawPolyline(canvas, bounds, objPoints, objectLinePaint)

        // 3. Cushion impact markers
        sim.cueCushionImpacts.forEachIndexed { idx, impact ->
            val pt = bounds.tableToScreen(impact.position, geometry)
            canvas.drawCircle(pt.x, pt.y, 9f, cushionMarkerPaint)
            canvas.drawText("C${idx + 1}", pt.x + 12f, pt.y - 10f, labelPaint)
        }

        // 4. Ghost-ball contact point
        cand.ghostBallPosition?.let { ghost ->
            val gp = bounds.tableToScreen(ghost, geometry)
            canvas.drawCircle(gp.x, gp.y, ballRadiusPx, ghostRingPaint)
        }

        // 5. Target pocket halo
        val pocket = geometry.pocketById(cand.targetPocket)
        val pocketPx = bounds.tableToScreen(pocket.center, geometry)
        canvas.drawCircle(pocketPx.x, pocketPx.y, ballRadiusPx * 1.65f, pocketHighlightPaint)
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
