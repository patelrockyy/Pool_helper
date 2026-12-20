package com.example.floating

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import android.widget.FrameLayout
import com.example.overlay.GuidelineOverlayView
import com.example.physics.BallGroup
import com.example.physics.PocketId
import com.example.settings.AppSettings
import com.example.solver.SimpleShotType
import com.example.solver.SimpleSolveResult
import com.example.spin.SpinType
import com.example.vision.DetectedBallInfo
import com.example.vision.TableScreenBounds
import kotlin.math.abs

/**
 * Floating assistant WindowManager controller:
 * 1. Fullscreen touch-passthrough GuidelineOverlayView aligned 1:1 with the real Plato Pool table.
 * 2. Draggable circular AIM puck (tap = scan/refresh table, long-press = show/hide panel).
 * 3. Compact, draggable, resizable, transparency-adjustable control panel with:
 *    - Manual target ball picker (colored dots, solid/stripe & 8-ball markers)
 *    - Manual 6-pocket picker (TL, TR, ML, MR, BL, BR)
 *    - 3-shot picker (Normal, Kick, Bank)
 *    - 5 discrete full-strength spin picker (N, L, R, T, B)
 *    - Instant solve status (solve time in ms, pocket fallback notice, or IMPOSSIBLE warning)
 */
class FloatingAssistantController(
    private val context: Context,
    private val onScanRequested: () -> Unit,
    private val onSelectBall: (Int) -> Unit,
    private val onSelectPocket: (PocketId) -> Unit,
    private val onSelectShotType: (SimpleShotType) -> Unit,
    private val onSelectSpin: (SpinType) -> Unit,
    private val onOpacityChanged: (Float) -> Unit,
    private val onWidthChanged: (Int) -> Unit,
    private val onStopRequested: () -> Unit
) {
    private val windowManager = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager

    private var guidelineView: GuidelineOverlayView? = null
    private var puckView: View? = null
    private var panelView: View? = null
    private var panelParams: WindowManager.LayoutParams? = null
    private var panelVisible: Boolean = true
    private var currentAlpha: Float = 0.88f
    private var currentWidthDp: Int = 276

    // Dynamic UI handles
    private var headerTitle: TextView? = null
    private var statusBanner: TextView? = null
    private var ballChipsRow: LinearLayout? = null
    private val pocketButtons = mutableMapOf<PocketId, TextView>()
    private val shotButtons = mutableMapOf<SimpleShotType, TextView>()
    private val spinButtons = mutableMapOf<SpinType, TextView>()
    private var lastBallsSignature: String = ""

    private fun overlayWindowType(): Int =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("DEPRECATION")
            WindowManager.LayoutParams.TYPE_PHONE
        }

    fun show(initialSettings: AppSettings) {
        if (guidelineView != null) return
        currentAlpha = initialSettings.floatingPanelTransparency
        currentWidthDp = initialSettings.floatingPanelWidthDp

        // 1. Fullscreen touch-passthrough guideline overlay aligned with physical screen (including cutouts)
        val overlay = GuidelineOverlayView(context)
        val overlayParams = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            overlayWindowType(),
            WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        ).apply {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                layoutInDisplayCutoutMode =
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
        }
        windowManager.addView(overlay, overlayParams)
        guidelineView = overlay

        // 2. Draggable circular AIM puck
        val puckSize = dp(52)
        val puckParams = WindowManager.LayoutParams(
            puckSize,
            puckSize,
            overlayWindowType(),
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = dp(12)
            y = dp(140)
        }
        val puck = buildFloatingPuck(puckParams)
        windowManager.addView(puck, puckParams)
        puckView = puck

        // 3. Compact, draggable, resizable control panel
        val pParams = WindowManager.LayoutParams(
            dp(currentWidthDp),
            WindowManager.LayoutParams.WRAP_CONTENT,
            overlayWindowType(),
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.END
            x = dp(8)
            y = dp(84)
        }
        panelParams = pParams
        val panel = buildControlPanel(pParams, initialSettings)
        windowManager.addView(panel, pParams)
        panelView = panel
    }

    fun hide() {
        guidelineView?.let { safeRemove(it) }
        puckView?.let { safeRemove(it) }
        panelView?.let { safeRemove(it) }
        guidelineView = null
        puckView = null
        panelView = null
        panelParams = null
        pocketButtons.clear()
        shotButtons.clear()
        spinButtons.clear()
        lastBallsSignature = ""
    }

    fun renderState(
        bounds: TableScreenBounds?,
        balls: List<DetectedBallInfo>,
        selectedBallId: Int?,
        requestedPocket: PocketId,
        result: SimpleSolveResult?,
        settings: AppSettings
    ) {
        currentAlpha = settings.floatingPanelTransparency
        currentWidthDp = settings.floatingPanelWidthDp
        panelView?.alpha = currentAlpha
        puckView?.alpha = currentAlpha.coerceAtLeast(0.65f)
        panelParams?.let { params ->
            val targetPx = dp(currentWidthDp)
            if (params.width != targetPx && panelView != null) {
                params.width = targetPx
                try {
                    windowManager.updateViewLayout(panelView, params)
                } catch (_: Exception) {
                }
            }
        }

        // Update fullscreen guideline overlay directly over Plato table
        guidelineView?.updateOverlay(
            bounds = bounds,
            balls = balls,
            selectedBallId = selectedBallId,
            requestedPocketId = requestedPocket,
            result = result,
            enabled = settings.extendedGuidelines,
            drawBallIds = settings.showBallIds,
            drawPocketRings = settings.showPocketRings
        )

        val coloredBalls = balls.filter { it.id != 0 }
        headerTitle?.text = "${settings.gameMode.shortLabel} • ${coloredBalls.size} balls"

        // Refresh ball picker chips only when detected balls or selection actually change
        val sig = coloredBalls.joinToString("|") { "${it.id}:${it.isStripe}:${it.colorArgb}" } + "@$selectedBallId"
        if (sig != lastBallsSignature) {
            lastBallsSignature = sig
            rebuildBallChips(coloredBalls, selectedBallId)
        }

        // Highlight pocket buttons (amber when auto-switched away from requested pocket)
        val activeSol = (result as? SimpleSolveResult.Success)?.solution
        pocketButtons.forEach { (pocketId, btn) ->
            val isRequested = pocketId == requestedPocket
            val isActiveAlt = activeSol != null && activeSol.switchedFromRequestedPocket && activeSol.activePocket == pocketId
            val isActive = activeSol != null && !activeSol.switchedFromRequestedPocket && activeSol.activePocket == pocketId
            stylePillButton(
                btn,
                bgHex = when {
                    isActiveAlt -> "#D97706" // Amber auto-fallback
                    isActive || isRequested -> "#15803D" // Emerald active
                    else -> "#1E293B"
                },
                borderHex = when {
                    isActiveAlt -> "#FBBF24"
                    isActive || isRequested -> "#4ADE80"
                    else -> "#334155"
                },
                textHex = if (isActive || isActiveAlt || isRequested) "#FFFFFF" else "#CBD5E1"
            )
        }

        // Highlight 3 shot buttons
        shotButtons.forEach { (type, btn) ->
            val sel = type == settings.selectedShotType
            stylePillButton(
                btn,
                bgHex = if (sel) "#0284C7" else "#1E293B",
                borderHex = if (sel) "#38BDF8" else "#334155",
                textHex = if (sel) "#FFFFFF" else "#CBD5E1"
            )
        }

        // Highlight 5 discrete spin buttons
        spinButtons.forEach { (spin, btn) ->
            val sel = spin == settings.selectedSpin
            stylePillButton(
                btn,
                bgHex = if (sel) "#B45309" else "#1E293B",
                borderHex = if (sel) "#FBBF24" else "#334155",
                textHex = if (sel) "#FFFFFF" else "#CBD5E1"
            )
        }

        // Update fast status banner
        when {
            bounds == null -> {
                setBanner("Open Plato table & tap Scan", "#94A3B8", "#0F172A")
            }
            coloredBalls.isEmpty() -> {
                setBanner("Table found • No balls detected", "#FBBF24", "#1C1917")
            }
            selectedBallId == null -> {
                setBanner("Tap a ball chip below to aim", "#38BDF8", "#0C2233")
            }
            result is SimpleSolveResult.Impossible -> {
                setBanner("IMPOSSIBLE in any pocket (${result.solveTimeUs / 1000f}ms)", "#FDA4AF", "#3F121D")
            }
            result is SimpleSolveResult.Success -> {
                val s = result.solution
                val msText = "%.1fms".format(s.solveTimeUs / 1000f)
                if (s.switchedFromRequestedPocket) {
                    setBanner(
                        "${s.requestedPocket.shortCode} blocked → Using ${s.activePocket.shortCode} ($msText)",
                        "#FCD34D",
                        "#2D1E07"
                    )
                } else {
                    val cut = "%.0f°".format(s.cutAngleDeg)
                    val extra = s.cushionEdge?.let { " via ${it.shortCode}" } ?: ""
                    setBanner(
                        "#${s.targetBallId} → ${s.activePocket.shortCode}$extra • $cut ($msText)",
                        "#4ADE80",
                        "#0B2618"
                    )
                }
            }
            else -> {
                setBanner("Ready • Tap pocket or Scan", "#38BDF8", "#0C2233")
            }
        }
    }

    private fun setBanner(text: String, textColorHex: String, bgHex: String) {
        statusBanner?.apply {
            this.text = text
            setTextColor(Color.parseColor(textColorHex))
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(6).toFloat()
                setColor(Color.parseColor(bgHex))
            }
        }
    }

    private fun rebuildBallChips(balls: List<DetectedBallInfo>, selectedId: Int?) {
        val row = ballChipsRow ?: return
        row.removeAllViews()
        if (balls.isEmpty()) {
            val empty = TextView(context).apply {
                text = "Tap Scan to detect balls"
                setTextColor(Color.parseColor("#94A3B8"))
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
                setPadding(dp(4), dp(8), dp(4), dp(8))
            }
            row.addView(empty)
            return
        }

        for (ball in balls) {
            val selected = ball.id == selectedId
            val chip = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(8), dp(6), dp(8), dp(6))
                minimumHeight = dp(38)
                background = GradientDrawable().apply {
                    shape = GradientDrawable.RECTANGLE
                    cornerRadius = dp(10).toFloat()
                    setColor(if (selected) Color.parseColor("#3B2F08") else Color.parseColor("#1E293B"))
                    setStroke(dp(if (selected) 2 else 1), if (selected) Color.parseColor("#FACC15") else Color.parseColor("#475569"))
                }
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply {
                    marginEnd = dp(5)
                }
                setOnClickListener { onSelectBall(ball.id) }
            }

            // Color dot with white stripe ring if striped
            val dot = View(context).apply {
                layoutParams = LinearLayout.LayoutParams(dp(14), dp(14)).apply { marginEnd = dp(4) }
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(ball.colorArgb)
                    setStroke(dp(if (ball.isStripe) 3 else 1), if (ball.isStripe) Color.WHITE else Color.parseColor("#64748B"))
                }
            }
            val groupTag = when {
                ball.group == BallGroup.EIGHT -> "8"
                ball.isStripe -> "${ball.id}S"
                else -> "${ball.id}"
            }
            val lbl = TextView(context).apply {
                text = groupTag
                setTextColor(if (selected) Color.parseColor("#FDE047") else Color.WHITE)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
                setTypeface(null, Typeface.BOLD)
            }
            chip.addView(dot)
            chip.addView(lbl)
            row.addView(chip)
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun buildFloatingPuck(params: WindowManager.LayoutParams): View {
        val container = FrameLayout(context).apply {
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Color.parseColor("#E60D1418"))
                setStroke(dp(2), Color.parseColor("#26C48E"))
            }
            contentDescription = "Scan Plato Pool table"
            alpha = currentAlpha.coerceAtLeast(0.65f)
        }
        val text = TextView(context).apply {
            this.text = "AIM"
            setTextColor(Color.parseColor("#FACC15"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            setTypeface(null, Typeface.BOLD)
            gravity = Gravity.CENTER
        }
        container.addView(text, FrameLayout.LayoutParams(-1, -1))

        var initX = 0
        var initY = 0
        var tx = 0f
        var ty = 0f
        var downMs = 0L
        var moved = false

        container.setOnTouchListener { _, e ->
            when (e.action) {
                MotionEvent.ACTION_DOWN -> {
                    initX = params.x; initY = params.y
                    tx = e.rawX; ty = e.rawY
                    downMs = System.currentTimeMillis()
                    moved = false
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = (e.rawX - tx).toInt()
                    val dy = (e.rawY - ty).toInt()
                    if (abs(dx) > 10 || abs(dy) > 10) moved = true
                    params.x = initX + dx
                    params.y = initY + dy
                    windowManager.updateViewLayout(container, params)
                    true
                }
                MotionEvent.ACTION_UP -> {
                    if (!moved) {
                        if (System.currentTimeMillis() - downMs >= 420L) {
                            panelVisible = !panelVisible
                            panelView?.visibility = if (panelVisible) View.VISIBLE else View.GONE
                        } else {
                            onScanRequested()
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
    private fun buildControlPanel(
        params: WindowManager.LayoutParams,
        initial: AppSettings
    ): View {
        val root = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(8), dp(6), dp(8), dp(8))
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(12).toFloat()
                setColor(Color.parseColor("#EC0F172A"))
                setStroke(dp(1), Color.parseColor("#334155"))
            }
            alpha = currentAlpha
        }

        // Row 1: Drag handle header + Scan + Hide + Stop
        val header = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(2), dp(2), dp(2), dp(4))
        }
        headerTitle = TextView(context).apply {
            text = "${initial.gameMode.shortLabel} • 0 balls"
            setTextColor(Color.parseColor("#F8FAFC"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            setTypeface(null, Typeface.BOLD)
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        val scanBtn = makeMiniBtn("Scan", "#14532D", "#4ADE80") { onScanRequested() }
        val hideBtn = makeMiniBtn("–", "#1E293B", "#64748B") {
            panelVisible = false
            root.visibility = View.GONE
        }
        val stopBtn = makeMiniBtn("✕", "#4C0519", "#FB7185") { onStopRequested() }
        header.addView(headerTitle)
        header.addView(scanBtn)
        header.addView(hideBtn)
        header.addView(stopBtn)
        attachDragListener(header, root, params)
        root.addView(header)

        // Status banner
        statusBanner = TextView(context).apply {
            text = "Open Plato table & tap Scan"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
            setTypeface(null, Typeface.BOLD)
            setPadding(dp(8), dp(5), dp(8), dp(5))
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(5) }
        }
        root.addView(statusBanner)

        // Ball selector row (horizontal scroll)
        val ballScroll = HorizontalScrollView(context).apply {
            isHorizontalScrollBarEnabled = false
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(5) }
        }
        ballChipsRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        ballScroll.addView(ballChipsRow)
        root.addView(ballScroll)

        // 6-Pocket grid (2 rows x 3)
        val pRow1 = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(3) }
        }
        val pRow2 = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(5) }
        }
        listOf(PocketId.TOP_LEFT, PocketId.MIDDLE_LEFT, PocketId.BOTTOM_LEFT).forEach { id ->
            val b = makeEqualPill(id.shortCode) { onSelectPocket(id) }
            pocketButtons[id] = b
            pRow1.addView(b)
        }
        listOf(PocketId.TOP_RIGHT, PocketId.MIDDLE_RIGHT, PocketId.BOTTOM_RIGHT).forEach { id ->
            val b = makeEqualPill(id.shortCode) { onSelectPocket(id) }
            pocketButtons[id] = b
            pRow2.addView(b)
        }
        root.addView(pRow1)
        root.addView(pRow2)

        // 3-Shot row: Normal / Kick / Bank
        val shotRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(5) }
        }
        SimpleShotType.entries.forEach { st ->
            val b = makeEqualPill(st.shortLabel) { onSelectShotType(st) }
            shotButtons[st] = b
            shotRow.addView(b)
        }
        root.addView(shotRow)

        // 5-Spin discrete row: N / L / R / T / B
        val spinRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(5) }
        }
        val spinLabels = mapOf(
            SpinType.SPIN_NONE to "N",
            SpinType.SPIN_LEFT to "L",
            SpinType.SPIN_RIGHT to "R",
            SpinType.SPIN_TOP to "T",
            SpinType.SPIN_BACK to "B"
        )
        SpinType.entries.forEach { sp ->
            val b = makeEqualPill(spinLabels[sp] ?: sp.shortCode) { onSelectSpin(sp) }
            spinButtons[sp] = b
            spinRow.addView(b)
        }
        root.addView(spinRow)

        // Compact footer: Opacity SeekBar + Resize (- / +)
        val footer = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val alphaLabel = TextView(context).apply {
            text = "α"
            setTextColor(Color.parseColor("#94A3B8"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
            setPadding(dp(2), 0, dp(4), 0)
        }
        val alphaBar = SeekBar(context).apply {
            max = 55 // 0.45 .. 1.00
            progress = ((currentAlpha - 0.45f) * 100f).toInt().coerceIn(0, 55)
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                    if (fromUser) {
                        val next = (0.45f + progress / 100f).coerceIn(0.45f, 1.0f)
                        currentAlpha = next
                        root.alpha = next
                        puckView?.alpha = next.coerceAtLeast(0.65f)
                        onOpacityChanged(next)
                    }
                }
                override fun onStartTrackingTouch(seekBar: SeekBar?) {}
                override fun onStopTrackingTouch(seekBar: SeekBar?) {}
            })
        }
        val shrinkBtn = makeMiniBtn("S-", "#1E293B", "#475569") {
            val next = (currentWidthDp - 24).coerceIn(228, 360)
            currentWidthDp = next
            params.width = dp(next)
            windowManager.updateViewLayout(root, params)
            onWidthChanged(next)
        }
        val growBtn = makeMiniBtn("S+", "#1E293B", "#475569") {
            val next = (currentWidthDp + 24).coerceIn(228, 360)
            currentWidthDp = next
            params.width = dp(next)
            windowManager.updateViewLayout(root, params)
            onWidthChanged(next)
        }
        footer.addView(alphaLabel)
        footer.addView(alphaBar)
        footer.addView(shrinkBtn)
        footer.addView(growBtn)
        root.addView(footer)

        return root
    }

    private fun makeMiniBtn(label: String, bgHex: String, borderHex: String, onClick: () -> Unit): TextView =
        TextView(context).apply {
            text = label
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f)
            setTypeface(null, Typeface.BOLD)
            gravity = Gravity.CENTER
            setPadding(dp(7), dp(4), dp(7), dp(4))
            minWidth = dp(32)
            minHeight = dp(30)
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(6).toFloat()
                setColor(Color.parseColor(bgHex))
                setStroke(dp(1), Color.parseColor(borderHex))
            }
            layoutParams = LinearLayout.LayoutParams(-2, -2).apply { marginStart = dp(4) }
            setOnClickListener { onClick() }
        }

    private fun makeEqualPill(label: String, onClick: () -> Unit): TextView =
        TextView(context).apply {
            text = label
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
            setTypeface(null, Typeface.BOLD)
            gravity = Gravity.CENTER
            setPadding(dp(4), dp(6), dp(4), dp(6))
            minHeight = dp(34)
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginEnd = dp(3)
            }
            stylePillButton(this, "#1E293B", "#334155", "#CBD5E1")
            setOnClickListener { onClick() }
        }

    private fun stylePillButton(btn: TextView, bgHex: String, borderHex: String, textHex: String) {
        btn.setTextColor(Color.parseColor(textHex))
        btn.background = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(6).toFloat()
            setColor(Color.parseColor(bgHex))
            setStroke(dp(1), Color.parseColor(borderHex))
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun attachDragListener(handle: View, target: View, params: WindowManager.LayoutParams) {
        var initX = 0
        var initY = 0
        var tx = 0f
        var ty = 0f
        handle.setOnTouchListener { _, e ->
            when (e.action) {
                MotionEvent.ACTION_DOWN -> {
                    initX = params.x; initY = params.y
                    tx = e.rawX; ty = e.rawY
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    params.x = initX - (e.rawX - tx).toInt()
                    params.y = initY + (e.rawY - ty).toInt()
                    windowManager.updateViewLayout(target, params)
                    true
                }
                else -> false
            }
        }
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
