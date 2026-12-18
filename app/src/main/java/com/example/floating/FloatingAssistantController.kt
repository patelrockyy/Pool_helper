package com.example.floating

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import com.example.overlay.GuidelineOverlayView
import com.example.ranking.RankedSolution
import com.example.settings.AppSettings
import com.example.solver.ShotObjective
import com.example.vision.ShotPhase
import com.example.vision.TableScreenBounds
import kotlin.math.abs

/**
 * Controls the three floating WindowManager layers:
 * 1. Touch-passthrough GuidelineOverlayView
 * 2. Movable translucent circular floating button (tap=analyze, long-press=controls)
 * 3. Compact collapsible trajectory panel with alternative solution cycling
 */
class FloatingAssistantController(
    private val context: Context,
    private val onAnalyzeRequested: () -> Unit,
    private val onNextSolution: () -> Unit,
    private val onPrevSolution: () -> Unit,
    private val onCycleObjective: () -> Unit,
    private val onToggleGuidelines: () -> Unit,
    private val onStopRequested: () -> Unit
) {
    private val windowManager = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager

    private var guidelineView: GuidelineOverlayView? = null
    private var puckView: View? = null
    private var panelView: View? = null
    private var panelVisible: Boolean = true
    private var currentAlpha: Float = 0.88f

    // Panel text references
    private var titleLabel: TextView? = null
    private var statusBadge: TextView? = null
    private var detailsLabel: TextView? = null
    private var spinPowerLabel: TextView? = null
    private var objectiveButton: Button? = null
    private var guidelineToggleButton: Button? = null

    private fun overlayWindowType(): Int =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("DEPRECATION")
            WindowManager.LayoutParams.TYPE_PHONE
        }

    fun show() {
        if (guidelineView != null) return

        // 1. Fullscreen touch-passthrough guideline layer
        val overlay = GuidelineOverlayView(context)
        val overlayParams = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            overlayWindowType(),
            WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        )
        windowManager.addView(overlay, overlayParams)
        guidelineView = overlay

        // 2. Draggable circular floating button
        val puckSizePx = dp(54)
        val puckParams = WindowManager.LayoutParams(
            puckSizePx,
            puckSizePx,
            overlayWindowType(),
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = dp(18)
            y = dp(180)
        }
        val puck = buildFloatingPuck(puckParams)
        windowManager.addView(puck, puckParams)
        puckView = puck

        // 3. Compact trajectory panel
        val panelParams = WindowManager.LayoutParams(
            dp(260),
            WindowManager.LayoutParams.WRAP_CONTENT,
            overlayWindowType(),
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.END
            x = dp(14)
            y = dp(100)
        }
        val panel = buildTrajectoryPanel(panelParams)
        windowManager.addView(panel, panelParams)
        panelView = panel
    }

    fun hide() {
        guidelineView?.let { safeRemove(it) }
        puckView?.let { safeRemove(it) }
        panelView?.let { safeRemove(it) }
        guidelineView = null
        puckView = null
        panelView = null
    }

    fun applySettings(settings: AppSettings) {
        currentAlpha = settings.floatingPanelTransparency
        puckView?.alpha = currentAlpha
        panelView?.alpha = currentAlpha
        objectiveButton?.text = "Mode: ${settings.preferredObjective.shortLabel}"
        guidelineToggleButton?.text = if (settings.extendedGuidelines) "Lines: ON" else "Lines: OFF"
        detailsLabel?.visibility = if (settings.compactMode) View.GONE else View.VISIBLE
    }

    fun renderState(
        bounds: TableScreenBounds?,
        phase: ShotPhase,
        solutions: List<RankedSolution>,
        selectedIndex: Int,
        settings: AppSettings
    ) {
        val selected = solutions.getOrNull(selectedIndex)
        guidelineView?.updateOverlay(bounds, selected, settings.extendedGuidelines)

        if (selected == null) {
            titleLabel?.text = "Plato Pool Helper"
            statusBadge?.text = "${phase.label} • Tap puck to scan"
            detailsLabel?.text = "No pocketable line locked yet."
            spinPowerLabel?.text = "Spin: --  |  Power: --"
            return
        }

        val c = selected.candidate
        val cushionText = if (c.cushionSequence.isEmpty()) "0 cushions" else {
            "${c.simulation.cushionsBeforeFirstHit}c (${c.cushionSequence.joinToString("-") { it.shortCode }})"
        }
        titleLabel?.text = "${c.category.label} [${selectedIndex + 1}/${solutions.size}]"
        statusBadge?.text = "${selected.confidencePercent}% • ${selected.truthStatus.badgeText}"
        detailsLabel?.text = "Ball #${c.targetBallId} -> ${c.targetPocket.label} • $cushionText"
        val powerText = if (settings.powerRecommendations) "${(c.recommendedPower * 100).toInt()}%" else "Manual"
        val spinText = if (settings.spinRecommendations) c.recommendedSpin.shortCode else "NONE"
        spinPowerLabel?.text = "Spin: $spinText  |  Power: $powerText"
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun buildFloatingPuck(params: WindowManager.LayoutParams): View {
        val container = FrameLayout(context).apply {
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Color.parseColor("#E00D1418"))
                setStroke(dp(2), Color.parseColor("#26C48E"))
            }
            contentDescription = "Analyze Plato Pool table"
            alpha = currentAlpha
        }
        val innerText = TextView(context).apply {
            text = "AIM"
            setTextColor(Color.parseColor("#E6A83A"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            setTypeface(null, android.graphics.Typeface.BOLD)
            gravity = Gravity.CENTER
        }
        container.addView(
            innerText,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        )

        var initX = 0
        var initY = 0
        var touchX = 0f
        var touchY = 0f
        var downTime = 0L
        var moved = false

        container.setOnTouchListener { _, event ->
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    initX = params.x
                    initY = params.y
                    touchX = event.rawX
                    touchY = event.rawY
                    downTime = System.currentTimeMillis()
                    moved = false
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = (event.rawX - touchX).toInt()
                    val dy = (event.rawY - touchY).toInt()
                    if (abs(dx) > 10 || abs(dy) > 10) moved = true
                    params.x = initX + dx
                    params.y = initY + dy
                    windowManager.updateViewLayout(container, params)
                    true
                }
                MotionEvent.ACTION_UP -> {
                    val heldMs = System.currentTimeMillis() - downTime
                    if (!moved) {
                        if (heldMs >= 450L) {
                            // Long press toggles compact controls panel visibility
                            panelVisible = !panelVisible
                            panelView?.visibility = if (panelVisible) View.VISIBLE else View.GONE
                        } else {
                            onAnalyzeRequested()
                        }
                    }
                    true
                }
                else -> false
            }
        }
        return container
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun buildTrajectoryPanel(params: WindowManager.LayoutParams): View {
        val root = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), dp(10), dp(12), dp(10))
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(14).toFloat()
                setColor(Color.parseColor("#E6141E24"))
                setStroke(dp(1), Color.parseColor("#2E424D"))
            }
            alpha = currentAlpha
        }

        val headerRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        titleLabel = TextView(context).apply {
            text = "Plato Pool Helper"
            setTextColor(Color.parseColor("#F1F5F3"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            setTypeface(null, android.graphics.Typeface.BOLD)
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        val hideBtn = Button(context).apply {
            text = "Hide"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
            minWidth = dp(48)
            minHeight = dp(48)
            setOnClickListener {
                panelVisible = false
                root.visibility = View.GONE
            }
        }
        headerRow.addView(titleLabel)
        headerRow.addView(hideBtn)
        root.addView(headerRow)

        statusBadge = TextView(context).apply {
            text = "Tap AIM puck to analyze"
            setTextColor(Color.parseColor("#38BDF8"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
        }
        root.addView(statusBadge)

        detailsLabel = TextView(context).apply {
            text = "Waiting for Plato table..."
            setTextColor(Color.parseColor("#9FB0B9"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
            setPadding(0, dp(4), 0, dp(2))
        }
        root.addView(detailsLabel)

        spinPowerLabel = TextView(context).apply {
            text = "Spin: NONE  |  Power: --"
            setTextColor(Color.parseColor("#E6A83A"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            setTypeface(null, android.graphics.Typeface.BOLD)
            setPadding(0, dp(2), 0, dp(6))
        }
        root.addView(spinPowerLabel)

        val controlsRow1 = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
        val prevBtn = Button(context).apply {
            text = "< Alt"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
            minHeight = dp(48)
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            setOnClickListener { onPrevSolution() }
        }
        val nextBtn = Button(context).apply {
            text = "Alt >"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
            minHeight = dp(48)
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            setOnClickListener { onNextSolution() }
        }
        controlsRow1.addView(prevBtn)
        controlsRow1.addView(nextBtn)
        root.addView(controlsRow1)

        val controlsRow2 = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
        objectiveButton = Button(context).apply {
            text = "Mode: ${ShotObjective.AUTOMATIC.shortLabel}"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
            minHeight = dp(48)
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            setOnClickListener { onCycleObjective() }
        }
        guidelineToggleButton = Button(context).apply {
            text = "Lines: ON"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
            minHeight = dp(48)
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            setOnClickListener { onToggleGuidelines() }
        }
        val stopBtn = Button(context).apply {
            text = "Stop"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
            minHeight = dp(48)
            setOnClickListener { onStopRequested() }
        }
        controlsRow2.addView(objectiveButton)
        controlsRow2.addView(guidelineToggleButton)
        controlsRow2.addView(stopBtn)
        root.addView(controlsRow2)

        // Allow dragging the panel by its header
        var initX = 0
        var initY = 0
        var touchX = 0f
        var touchY = 0f
        root.setOnTouchListener { _, event ->
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    initX = params.x
                    initY = params.y
                    touchX = event.rawX
                    touchY = event.rawY
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    params.x = initX - (event.rawX - touchX).toInt()
                    params.y = initY + (event.rawY - touchY).toInt()
                    windowManager.updateViewLayout(root, params)
                    true
                }
                else -> false
            }
        }

        return root
    }

    private fun safeRemove(view: View) {
        try {
            windowManager.removeView(view)
        } catch (_: Exception) {
        }
    }

    private fun dp(value: Int): Int =
        TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP,
            value.toFloat(),
            context.resources.displayMetrics
        ).toInt()
}
