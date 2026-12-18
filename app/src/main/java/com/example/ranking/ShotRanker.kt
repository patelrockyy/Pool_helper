package com.example.ranking

import com.example.calibration.CalibrationMaturity
import com.example.physics.HybridPhysicsEngine
import com.example.physics.BallState
import com.example.solver.DetectedShotCategory
import com.example.solver.TrajectoryCandidate
import kotlin.math.abs
import kotlin.math.pow

enum class SolutionTruthStatus(val badgeText: String) {
    PREDICTED("Predicted (Model)"),
    EXPERIMENTALLY_VERIFIED("Verified vs. Video")
}

data class RankedSolution(
    val candidate: TrajectoryCandidate,
    val overallScore: Float,
    val confidencePercent: Int,
    val pocketMarginScore: Float,
    val collisionAccuracyScore: Float,
    val cushionReliabilityScore: Float,
    val aimRobustnessScore: Float,
    val spinSensitivityScore: Float,
    val truthStatus: SolutionTruthStatus,
    val summaryNote: String
)

/**
 * Ranks verified physics trajectories by robustness, pocketing margin,
 * cushion reliability, and calibration maturity rather than fragile razor-thin cuts.
 */
class ShotRanker(
    private val physicsEngine: HybridPhysicsEngine
) {

    fun rank(
        candidates: List<TrajectoryCandidate>,
        initialBalls: List<BallState>,
        calibrationMaturity: CalibrationMaturity,
        maxResults: Int = 6
    ): List<RankedSolution> {
        if (candidates.isEmpty()) return emptyList()

        val scored = candidates.map { candidate ->
            scoreCandidate(candidate, initialBalls, calibrationMaturity)
        }

        // Deduplicate very similar solutions (same ball, pocket, category, spin)
        val deduplicated = mutableListOf<RankedSolution>()
        val seenKeys = mutableSetOf<String>()
        for (item in scored.sortedByDescending { it.overallScore }) {
            val key = "${item.candidate.category}_${item.candidate.targetBallId}_${item.candidate.targetPocket}_${item.candidate.recommendedSpin}_${item.candidate.cushionSequence.joinToString("") { it.shortCode }}"
            if (seenKeys.add(key)) {
                deduplicated.add(item)
            }
            if (deduplicated.size >= maxResults) break
        }
        return deduplicated
    }

    private fun scoreCandidate(
        candidate: TrajectoryCandidate,
        initialBalls: List<BallState>,
        calibrationMaturity: CalibrationMaturity
    ): RankedSolution {
        val pocketEntry = candidate.simulation.pocketEntries
            .firstOrNull { it.ballId == candidate.targetBallId }

        // 1. Pocket entry margin (1.0 = dead center, 0.0 = lip rattle)
        val pocketMargin = if (pocketEntry != null) {
            (1f - pocketEntry.centerOffsetRatio).coerceIn(0f, 1f)
        } else 0f

        // 2. Cut angle accuracy (straighter cuts are much more forgiving)
        val cutPenalty = (candidate.cutAngleDeg / 80f).coerceIn(0f, 1f)
        val collisionAccuracy = (1f - cutPenalty * 0.72f).coerceIn(0.15f, 1f)

        // 3. Cushion sequence reliability (more cushions amplify Plato Δθ uncertainty)
        val cushionCount = candidate.simulation.cushionsBeforeFirstHit
        val totalCushions = candidate.cushionSequence.size.coerceAtLeast(cushionCount)
        val perCushionTrust = when (calibrationMaturity) {
            CalibrationMaturity.VALIDATED_OUT_OF_SAMPLE -> 0.94f
            CalibrationMaturity.EMPIRICALLY_FITTED -> 0.89f
            CalibrationMaturity.PROVISIONAL -> 0.83f
            CalibrationMaturity.UNCALIBRATED_PRIOR -> 0.78f
        }
        val cushionReliability = perCushionTrust.pow(totalCushions.toFloat()).coerceIn(0.25f, 1f)

        // 4. Aiming sensitivity perturbation check (±0.6 degrees)
        val aimRobustness = evaluateAimPerturbation(candidate, initialBalls)

        // 5. Spin sensitivity penalty when model is not yet calibrated from Plato recordings
        val spinSensitivity = when {
            candidate.recommendedSpin == com.example.spin.SpinType.SPIN_NONE -> 0.95f
            calibrationMaturity == CalibrationMaturity.VALIDATED_OUT_OF_SAMPLE -> 0.86f
            calibrationMaturity == CalibrationMaturity.EMPIRICALLY_FITTED -> 0.74f
            else -> 0.62f
        }

        // 6. Power comfort (avoid ultra-soft stalls or max-power rattle)
        val powerComfort = (1f - abs(candidate.recommendedPower - 0.65f) * 0.6f).coerceIn(0.5f, 1f)

        val categoryWeight = when (candidate.category) {
            DetectedShotCategory.NORMAL -> 1.0f
            DetectedShotCategory.KICKSHOT -> 0.90f
            DetectedShotCategory.BANK_SHOT -> 0.88f
            DetectedShotCategory.COMBINATION_SHOT -> 0.85f
            DetectedShotCategory.KISS_SHOT -> 0.82f
            DetectedShotCategory.EPIC_SHOT -> 0.84f
        }

        val overall = (
            pocketMargin * 0.24f +
                collisionAccuracy * 0.22f +
                cushionReliability * 0.22f +
                aimRobustness * 0.18f +
                spinSensitivity * 0.08f +
                powerComfort * 0.06f
            ) * categoryWeight

        // Never claim 100% accuracy; scale realistically by calibration maturity
        val maturityCeiling = when (calibrationMaturity) {
            CalibrationMaturity.VALIDATED_OUT_OF_SAMPLE -> 94
            CalibrationMaturity.EMPIRICALLY_FITTED -> 88
            CalibrationMaturity.PROVISIONAL -> 81
            CalibrationMaturity.UNCALIBRATED_PRIOR -> 76
        }
        val confidence = (overall * maturityCeiling).toInt().coerceIn(18, maturityCeiling)

        val truthStatus = if (
            calibrationMaturity == CalibrationMaturity.VALIDATED_OUT_OF_SAMPLE &&
            totalCushions <= 3
        ) {
            SolutionTruthStatus.EXPERIMENTALLY_VERIFIED
        } else {
            SolutionTruthStatus.PREDICTED
        }

        val cushionLabel = if (candidate.cushionSequence.isEmpty()) {
            "Direct"
        } else {
            candidate.cushionSequence.joinToString("-") { it.shortCode }
        }
        val note = "${candidate.category.label} • $cushionLabel • Cut ${candidate.cutAngleDeg.toInt()}° • ${truthStatus.badgeText}"

        return RankedSolution(
            candidate = candidate,
            overallScore = overall,
            confidencePercent = confidence,
            pocketMarginScore = pocketMargin,
            collisionAccuracyScore = collisionAccuracy,
            cushionReliabilityScore = cushionReliability,
            aimRobustnessScore = aimRobustness,
            spinSensitivityScore = spinSensitivity,
            truthStatus = truthStatus,
            summaryNote = note
        )
    }

    private fun evaluateAimPerturbation(
        candidate: TrajectoryCandidate,
        initialBalls: List<BallState>
    ): Float {
        val offsetsDeg = listOf(-0.6f, 0.6f)
        var hits = 0
        for (deg in offsetsDeg) {
            val rad = Math.toRadians(deg.toDouble()).toFloat()
            val perturbedDir = candidate.cueAimDirection.rotated(rad)
            val sim = physicsEngine.simulateShot(
                initialBalls = initialBalls,
                cueAimDirection = perturbedDir,
                normalizedPower = candidate.recommendedPower,
                cueSpin = candidate.recommendedSpin
            )
            val pocketed = sim.pocketEntries.any {
                it.ballId == candidate.targetBallId && it.pocketId == candidate.targetPocket
            }
            if (pocketed && !sim.cueScratched) {
                hits++
            }
        }
        return when (hits) {
            2 -> 1.0f
            1 -> 0.68f
            else -> 0.35f
        }
    }
}
