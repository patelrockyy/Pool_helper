package com.example.settings

import com.example.solver.ShotObjective
import com.example.solver.SolverConfig

data class AppSettings(
    val autoTableDetection: Boolean = true,
    val autoShotDetection: Boolean = true,
    val autoTrajectoryCalculation: Boolean = true,
    val extendedGuidelines: Boolean = true,
    val spinRecommendations: Boolean = true,
    val powerRecommendations: Boolean = true,
    val alternativeTrajectories: Boolean = true,
    val trickshotRecognition: Boolean = true,
    val kickshotMode: Boolean = true,
    val epicShotMode: Boolean = true,
    val normalShots: Boolean = true,
    val floatingPanelTransparency: Float = 0.88f,
    val compactMode: Boolean = false,
    val preferredObjective: ShotObjective = ShotObjective.AUTOMATIC
) {
    fun toSolverConfig(preferredTargetBallId: Int? = null): SolverConfig = SolverConfig(
        objective = preferredObjective,
        enableNormal = normalShots,
        enableKickshot = kickshotMode,
        enableEpicShot = epicShotMode,
        enableTrickshot = trickshotRecognition,
        enableSpinRecommendations = spinRecommendations,
        enablePowerRecommendations = powerRecommendations,
        preferredTargetBallId = preferredTargetBallId
    )
}
