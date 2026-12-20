package com.example.settings

import com.example.solver.GameMode
import com.example.solver.SimpleShotType
import com.example.spin.SpinType

data class AppSettings(
    val gameMode: GameMode = GameMode.EIGHT_BALL,
    val selectedShotType: SimpleShotType = SimpleShotType.NORMAL,
    val selectedSpin: SpinType = SpinType.SPIN_NONE,
    val autoDetectTable: Boolean = true,
    val extendedGuidelines: Boolean = true,
    val showBallIds: Boolean = true,
    val showPocketRings: Boolean = true,
    val floatingPanelTransparency: Float = 0.88f,
    val floatingPanelWidthDp: Int = 276,
    /** Adjustable Plato cushion angle-loss multiplier (1.0 = calibrated from your 4 videos). */
    val cushionAngleLossScale: Float = 1.0f,
    /** Adjustable Plato sidespin shift multiplier (1.0 = calibrated from your 4 videos). */
    val sidespinScale: Float = 1.0f
)
