package com.example.solver

import com.example.cushion.CushionEdge
import com.example.physics.BallGroup
import com.example.physics.BallState
import com.example.physics.HybridPhysicsEngine
import com.example.physics.PocketId
import com.example.physics.TableGeometry
import com.example.physics.Vector2
import com.example.spin.SpinType
import kotlin.math.abs

data class SolverConfig(
    val objective: ShotObjective = ShotObjective.AUTOMATIC,
    val enableNormal: Boolean = true,
    val enableKickshot: Boolean = true,
    val enableEpicShot: Boolean = true,
    val enableTrickshot: Boolean = true,
    val enableSpinRecommendations: Boolean = true,
    val enablePowerRecommendations: Boolean = true,
    val preferredTargetBallId: Int? = null
)

/**
 * Geometric + Hybrid Physics shot solver for Plato Pool.
 * Uses geometric ghost-ball and mirror-unfolding candidate generation, then
 * optimizes and verifies every candidate through HybridPhysicsEngine.
 */
class ShotSolver(
    private val table: TableGeometry = TableGeometry(),
    private val physicsEngine: HybridPhysicsEngine = HybridPhysicsEngine(table)
) {

    fun solve(
        balls: List<BallState>,
        config: SolverConfig = SolverConfig()
    ): List<TrajectoryCandidate> {
        val cueBall = balls.firstOrNull { it.id == 0 && !it.isPocketed } ?: return emptyList()
        val activeTargets = balls.filter {
            it.id != 0 && !it.isPocketed &&
                (config.preferredTargetBallId == null || it.id == config.preferredTargetBallId)
        }
        if (activeTargets.isEmpty()) return emptyList()

        val spinsToTest = if (config.enableSpinRecommendations) {
            SpinType.entries
        } else {
            listOf(SpinType.SPIN_NONE)
        }

        val results = mutableListOf<TrajectoryCandidate>()

        val runNormal = when (config.objective) {
            ShotObjective.NORMAL -> true
            ShotObjective.AUTOMATIC -> config.enableNormal
            else -> false
        }
        val runKick = when (config.objective) {
            ShotObjective.KICKSHOT, ShotObjective.TRICKSHOT_KICK -> true
            ShotObjective.AUTOMATIC -> config.enableKickshot
            else -> false
        }
        val runEpic = when (config.objective) {
            ShotObjective.EPIC_SHOT -> true
            ShotObjective.AUTOMATIC -> config.enableEpicShot
            else -> false
        }
        val runBank = when (config.objective) {
            ShotObjective.TRICKSHOT_BANK -> true
            ShotObjective.AUTOMATIC -> config.enableTrickshot
            else -> false
        }
        val runCombo = when (config.objective) {
            ShotObjective.TRICKSHOT_COMBO -> true
            ShotObjective.AUTOMATIC -> config.enableTrickshot
            else -> false
        }
        val runKiss = when (config.objective) {
            ShotObjective.TRICKSHOT_KISS -> true
            ShotObjective.AUTOMATIC -> config.enableTrickshot
            else -> false
        }

        if (runNormal) {
            results += solveNormalShots(cueBall, activeTargets, balls, spinsToTest, config.enablePowerRecommendations)
        }
        if (runKick) {
            results += solveKickshots(cueBall, activeTargets, balls, spinsToTest, config.enablePowerRecommendations)
        }
        if (runEpic) {
            results += solveEpicShots(cueBall, activeTargets, balls, spinsToTest, config.enablePowerRecommendations)
        }
        if (runBank) {
            results += solveBankShots(cueBall, activeTargets, balls, spinsToTest, config.enablePowerRecommendations)
        }
        if (runCombo) {
            results += solveComboShots(cueBall, activeTargets, balls, config.enablePowerRecommendations)
        }
        if (runKiss) {
            results += solveKissShots(cueBall, activeTargets, balls, config.enablePowerRecommendations)
        }

        return results
    }

    private fun solveNormalShots(
        cue: BallState,
        targets: List<BallState>,
        allBalls: List<BallState>,
        spins: List<SpinType>,
        optimizePower: Boolean
    ): List<TrajectoryCandidate> {
        val out = mutableListOf<TrajectoryCandidate>()
        val powers = if (optimizePower) listOf(0.55f, 0.72f) else listOf(0.65f)

        for (target in targets) {
            val obstacles = allBalls.filter { it.id != cue.id && it.id != target.id }
            for (pocket in table.pockets) {
                val ghost = GhostBallCalculator.calculate(
                    cuePos = cue.position,
                    targetPos = target.position,
                    pocketPos = pocket.center,
                    otherBalls = obstacles,
                    table = table
                ) ?: continue

                if (!ghost.isPathClear) continue

                for (spin in spins) {
                    for (power in powers) {
                        val refined = refineAngleLocally(
                            initialBalls = allBalls,
                            baseDir = ghost.cueToGhostDir,
                            power = power,
                            spin = spin,
                            targetBallId = target.id,
                            targetPocket = pocket.id,
                            minCushionsBeforeHit = 0,
                            maxSearchDeg = 2.0f,
                            stepDeg = 0.5f
                        ) ?: continue

                        if (refined.sim.firstBallHitId == target.id &&
                            refined.sim.cushionsBeforeFirstHit == 0
                        ) {
                            out.add(
                                TrajectoryCandidate(
                                    category = DetectedShotCategory.NORMAL,
                                    targetBallId = target.id,
                                    targetPocket = pocket.id,
                                    cueAimDirection = refined.dir,
                                    recommendedPower = power,
                                    recommendedSpin = spin,
                                    cushionSequence = emptyList(),
                                    ghostBallPosition = ghost.ghostCenter,
                                    cutAngleDeg = ghost.cutAngleDeg,
                                    simulation = refined.sim
                                )
                            )
                            break // found working power for this spin
                        }
                    }
                }
            }
        }
        return out
    }

    private fun solveKickshots(
        cue: BallState,
        targets: List<BallState>,
        allBalls: List<BallState>,
        spins: List<SpinType>,
        optimizePower: Boolean
    ): List<TrajectoryCandidate> {
        val out = mutableListOf<TrajectoryCandidate>()
        val powers = if (optimizePower) listOf(0.68f, 0.84f) else listOf(0.75f)

        for (target in targets) {
            val obstacles = allBalls.filter { it.id != cue.id && it.id != target.id }
            for (pocket in table.pockets) {
                val ghost = GhostBallCalculator.calculate(
                    cuePos = cue.position,
                    targetPos = target.position,
                    pocketPos = pocket.center,
                    otherBalls = obstacles,
                    table = table
                ) ?: continue

                for (edge in CushionEdge.entries) {
                    val mirroredGhost = GhostBallCalculator.reflectPointAcrossCushion(
                        ghost.ghostCenter,
                        edge,
                        table
                    )
                    val baseDir = (mirroredGhost - cue.position).normalized()
                    if (baseDir == Vector2.ZERO) continue

                    for (spin in spins) {
                        for (power in powers) {
                            val refined = refineAngleLocally(
                                initialBalls = allBalls,
                                baseDir = baseDir,
                                power = power,
                                spin = spin,
                                targetBallId = target.id,
                                targetPocket = pocket.id,
                                minCushionsBeforeHit = 1,
                                maxSearchDeg = 6.5f,
                                stepDeg = 0.65f
                            ) ?: continue

                            out.add(
                                TrajectoryCandidate(
                                    category = DetectedShotCategory.KICKSHOT,
                                    targetBallId = target.id,
                                    targetPocket = pocket.id,
                                    cueAimDirection = refined.dir,
                                    recommendedPower = power,
                                    recommendedSpin = spin,
                                    cushionSequence = refined.sim.distinctCushionEdgesBeforeHit,
                                    ghostBallPosition = ghost.ghostCenter,
                                    cutAngleDeg = refined.sim.ballCollisions.firstOrNull()?.cutAngleDeg ?: ghost.cutAngleDeg,
                                    simulation = refined.sim
                                )
                            )
                            break
                        }
                    }
                }
            }
        }
        return out
    }

    /**
     * Epic Shot Solver:
     * Enforces >= 3 actual cushion contacts by the cue ball BEFORE touching any colored ball,
     * followed by pocketing the target ball.
     */
    private fun solveEpicShots(
        cue: BallState,
        targets: List<BallState>,
        allBalls: List<BallState>,
        spins: List<SpinType>,
        optimizePower: Boolean
    ): List<TrajectoryCandidate> {
        val out = mutableListOf<TrajectoryCandidate>()
        val powers = if (optimizePower) listOf(0.80f, 0.94f) else listOf(0.86f)
        val sequences = generateEpicCushionSequences()

        for (target in targets.take(4)) {
            val obstacles = allBalls.filter { it.id != cue.id && it.id != target.id }
            for (pocket in table.pockets) {
                val ghost = GhostBallCalculator.calculate(
                    cuePos = cue.position,
                    targetPos = target.position,
                    pocketPos = pocket.center,
                    otherBalls = obstacles,
                    table = table
                ) ?: continue

                for (seq in sequences) {
                    val unfoldedGhost = GhostBallCalculator.reflectPointThroughSequence(
                        ghost.ghostCenter,
                        seq,
                        table
                    )
                    val baseDir = (unfoldedGhost - cue.position).normalized()
                    if (baseDir == Vector2.ZERO) continue

                    // Quick geometric pre-filter: avoid aiming straight into the target before cushions
                    if (isAimingDirectlyAtAnyBall(cue.position, baseDir, allBalls, maxDist = 0.35f)) {
                        continue
                    }

                    // Test spin set: prioritize SPIN_NONE, SPIN_LEFT, SPIN_RIGHT first
                    val orderedSpins = if (spins.size > 1) {
                        listOf(SpinType.SPIN_NONE, SpinType.SPIN_LEFT, SpinType.SPIN_RIGHT, SpinType.SPIN_TOP, SpinType.SPIN_BACK)
                    } else spins

                    for (spin in orderedSpins) {
                        for (power in powers) {
                            val refined = refineAngleLocally(
                                initialBalls = allBalls,
                                baseDir = baseDir,
                                power = power,
                                spin = spin,
                                targetBallId = target.id,
                                targetPocket = pocket.id,
                                minCushionsBeforeHit = 3,
                                maxSearchDeg = 10.5f,
                                stepDeg = 1.0f,
                                fineStepDeg = 0.25f
                            ) ?: continue

                            // Strict Epic Shot rule check: >=3 actual cushion contacts BEFORE first ball hit
                            if (refined.sim.cushionsBeforeFirstHit >= 3 &&
                                refined.sim.firstBallHitId == target.id
                            ) {
                                out.add(
                                    TrajectoryCandidate(
                                        category = DetectedShotCategory.EPIC_SHOT,
                                        targetBallId = target.id,
                                        targetPocket = pocket.id,
                                        cueAimDirection = refined.dir,
                                        recommendedPower = power,
                                        recommendedSpin = spin,
                                        cushionSequence = refined.sim.distinctCushionEdgesBeforeHit,
                                        ghostBallPosition = ghost.ghostCenter,
                                        cutAngleDeg = refined.sim.ballCollisions.firstOrNull()?.cutAngleDeg ?: ghost.cutAngleDeg,
                                        simulation = refined.sim
                                    )
                                )
                                if (out.size >= 8) return out
                                break
                            }
                        }
                    }
                }
            }
        }
        return out
    }

    private fun solveBankShots(
        cue: BallState,
        targets: List<BallState>,
        allBalls: List<BallState>,
        spins: List<SpinType>,
        optimizePower: Boolean
    ): List<TrajectoryCandidate> {
        val out = mutableListOf<TrajectoryCandidate>()
        val powers = if (optimizePower) listOf(0.68f, 0.85f) else listOf(0.76f)

        for (target in targets) {
            for (pocket in table.pockets) {
                for (edge in CushionEdge.entries) {
                    val mirroredPocket = GhostBallCalculator.reflectPointAcrossCushion(pocket.center, edge, table)
                    val targetToBankDir = (mirroredPocket - target.position).normalized()
                    if (targetToBankDir == Vector2.ZERO) continue

                    val ghostCenter = target.position - targetToBankDir * (2f * table.ballRadius)
                    val cueToGhost = (ghostCenter - cue.position).normalized()
                    if (cueToGhost == Vector2.ZERO) continue
                    if (cueToGhost.dot(targetToBankDir) <= 0.15f) continue

                    for (spin in spins.take(3)) {
                        for (power in powers) {
                            val refined = refineAngleLocally(
                                initialBalls = allBalls,
                                baseDir = cueToGhost,
                                power = power,
                                spin = spin,
                                targetBallId = target.id,
                                targetPocket = pocket.id,
                                minCushionsBeforeHit = 0,
                                maxSearchDeg = 4.5f,
                                stepDeg = 0.5f
                            ) ?: continue

                            if (refined.sim.cushionsBeforeFirstHit == 0 &&
                                refined.sim.firstBallHitId == target.id
                            ) {
                                // Ensure target traveled substantially (banked)
                                val targetPath = refined.sim.ballTrajectories[target.id].orEmpty()
                                val directDist = target.position.distanceTo(table.pocketById(pocket.id).center)
                                val pathLen = polylineLength(targetPath)
                                if (pathLen > directDist + 0.14f) {
                                    out.add(
                                        TrajectoryCandidate(
                                            category = DetectedShotCategory.BANK_SHOT,
                                            targetBallId = target.id,
                                            targetPocket = pocket.id,
                                            cueAimDirection = refined.dir,
                                            recommendedPower = power,
                                            recommendedSpin = spin,
                                            cushionSequence = listOf(edge),
                                            ghostBallPosition = ghostCenter,
                                            cutAngleDeg = refined.sim.ballCollisions.firstOrNull()?.cutAngleDeg ?: 20f,
                                            simulation = refined.sim
                                        )
                                    )
                                    break
                                }
                            }
                        }
                    }
                }
            }
        }
        return out
    }

    private fun solveComboShots(
        cue: BallState,
        targets: List<BallState>,
        allBalls: List<BallState>,
        optimizePower: Boolean
    ): List<TrajectoryCandidate> {
        val out = mutableListOf<TrajectoryCandidate>()
        val otherBalls = allBalls.filter { it.id != cue.id && !it.isPocketed }
        if (otherBalls.size < 2) return out
        val power = if (optimizePower) 0.78f else 0.75f

        for (finalTarget in targets) {
            for (pocket in table.pockets) {
                val targetToPocket = (pocket.center - finalTarget.position).normalized()
                val secondGhost = finalTarget.position - targetToPocket * (2f * table.ballRadius)

                for (firstBall in otherBalls) {
                    if (firstBall.id == finalTarget.id) continue
                    val firstToSecondGhost = (secondGhost - firstBall.position).normalized()
                    if (firstToSecondGhost.dot(targetToPocket) <= 0.2f) continue

                    val firstGhost = firstBall.position - firstToSecondGhost * (2f * table.ballRadius)
                    val cueToFirstGhost = (firstGhost - cue.position).normalized()
                    if (cueToFirstGhost.dot(firstToSecondGhost) <= 0.2f) continue

                    val refined = refineAngleLocally(
                        initialBalls = allBalls,
                        baseDir = cueToFirstGhost,
                        power = power,
                        spin = SpinType.SPIN_NONE,
                        targetBallId = finalTarget.id,
                        targetPocket = pocket.id,
                        minCushionsBeforeHit = 0,
                        maxSearchDeg = 3.0f,
                        stepDeg = 0.5f
                    ) ?: continue

                    if (refined.sim.firstBallHitId == firstBall.id) {
                        out.add(
                            TrajectoryCandidate(
                                category = DetectedShotCategory.COMBINATION_SHOT,
                                targetBallId = finalTarget.id,
                                targetPocket = pocket.id,
                                cueAimDirection = refined.dir,
                                recommendedPower = power,
                                recommendedSpin = SpinType.SPIN_NONE,
                                cushionSequence = emptyList(),
                                ghostBallPosition = firstGhost,
                                cutAngleDeg = refined.sim.ballCollisions.firstOrNull()?.cutAngleDeg ?: 15f,
                                simulation = refined.sim
                            )
                        )
                    }
                }
            }
        }
        return out
    }

    private fun solveKissShots(
        cue: BallState,
        targets: List<BallState>,
        allBalls: List<BallState>,
        optimizePower: Boolean
    ): List<TrajectoryCandidate> {
        val out = mutableListOf<TrajectoryCandidate>()
        val blockers = allBalls.filter { it.id != cue.id && !it.isPocketed }
        if (blockers.size < 2) return out
        val power = if (optimizePower) 0.74f else 0.72f

        for (target in targets) {
            for (kissBall in blockers) {
                if (kissBall.id == target.id) continue
                for (pocket in table.pockets) {
                    val kissToPocket = (pocket.center - kissBall.position).normalized()
                    val ghostOnKiss = kissBall.position - kissToPocket * (2f * table.ballRadius)
                    val targetToKiss = (ghostOnKiss - target.position).normalized()
                    val ghostOnTarget = target.position - targetToKiss * (2f * table.ballRadius)
                    val cueDir = (ghostOnTarget - cue.position).normalized()
                    if (cueDir.dot(targetToKiss) <= 0.1f) continue

                    val refined = refineAngleLocally(
                        initialBalls = allBalls,
                        baseDir = cueDir,
                        power = power,
                        spin = SpinType.SPIN_NONE,
                        targetBallId = kissBall.id,
                        targetPocket = pocket.id,
                        minCushionsBeforeHit = 0,
                        maxSearchDeg = 3.0f,
                        stepDeg = 0.5f
                    ) ?: continue

                    if (refined.sim.firstBallHitId == target.id) {
                        out.add(
                            TrajectoryCandidate(
                                category = DetectedShotCategory.KISS_SHOT,
                                targetBallId = kissBall.id,
                                targetPocket = pocket.id,
                                cueAimDirection = refined.dir,
                                recommendedPower = power,
                                recommendedSpin = SpinType.SPIN_NONE,
                                cushionSequence = emptyList(),
                                ghostBallPosition = ghostOnTarget,
                                cutAngleDeg = refined.sim.ballCollisions.firstOrNull()?.cutAngleDeg ?: 18f,
                                simulation = refined.sim
                            )
                        )
                    }
                }
            }
        }
        return out
    }

    private data class RefinedAttempt(
        val dir: Vector2,
        val sim: com.example.physics.SimulationResult
    )

    private fun refineAngleLocally(
        initialBalls: List<BallState>,
        baseDir: Vector2,
        power: Float,
        spin: SpinType,
        targetBallId: Int,
        targetPocket: PocketId,
        minCushionsBeforeHit: Int,
        maxSearchDeg: Float,
        stepDeg: Float,
        fineStepDeg: Float? = null
    ): RefinedAttempt? {
        var bestAttempt: RefinedAttempt? = null
        var bestOffsetRatio = Float.MAX_VALUE

        val steps = (maxSearchDeg / stepDeg).toInt()
        for (k in -steps..steps) {
            val deg = k * stepDeg
            val dir = baseDir.rotated(Math.toRadians(deg.toDouble()).toFloat())
            val sim = physicsEngine.simulateShot(initialBalls, dir, power, spin)
            if (isValidAttempt(sim, targetBallId, targetPocket, minCushionsBeforeHit)) {
                val entry = sim.pocketEntries.first { it.ballId == targetBallId }
                if (entry.centerOffsetRatio < bestOffsetRatio) {
                    bestOffsetRatio = entry.centerOffsetRatio
                    bestAttempt = RefinedAttempt(dir, sim)
                }
            }
        }

        if (bestAttempt != null && fineStepDeg != null) {
            val fineBase = bestAttempt.dir
            val fineSteps = (stepDeg / fineStepDeg).toInt().coerceAtLeast(2)
            for (k in -fineSteps..fineSteps) {
                val deg = k * fineStepDeg
                val dir = fineBase.rotated(Math.toRadians(deg.toDouble()).toFloat())
                val sim = physicsEngine.simulateShot(initialBalls, dir, power, spin)
                if (isValidAttempt(sim, targetBallId, targetPocket, minCushionsBeforeHit)) {
                    val entry = sim.pocketEntries.first { it.ballId == targetBallId }
                    if (entry.centerOffsetRatio < bestOffsetRatio) {
                        bestOffsetRatio = entry.centerOffsetRatio
                        bestAttempt = RefinedAttempt(dir, sim)
                    }
                }
            }
        }

        return bestAttempt
    }

    private fun isValidAttempt(
        sim: com.example.physics.SimulationResult,
        targetBallId: Int,
        targetPocket: PocketId,
        minCushionsBeforeHit: Int
    ): Boolean {
        if (sim.cueScratched) return false
        if (sim.cushionsBeforeFirstHit < minCushionsBeforeHit) return false
        if (minCushionsBeforeHit > 0 && sim.firstBallHitId != targetBallId) return false
        return sim.pocketEntries.any { it.ballId == targetBallId && it.pocketId == targetPocket }
    }

    private fun isAimingDirectlyAtAnyBall(
        cuePos: Vector2,
        dir: Vector2,
        balls: List<BallState>,
        maxDist: Float
    ): Boolean {
        val end = cuePos + dir * maxDist
        val others = balls.filter { it.id != 0 && !it.isPocketed }
        return !GhostBallCalculator.isSegmentClear(cuePos, end, others, table.ballRadius * 2f)
    }

    private fun polylineLength(points: List<Vector2>): Float {
        if (points.size < 2) return 0f
        var sum = 0f
        for (i in 0 until points.size - 1) {
            sum += points[i].distanceTo(points[i + 1])
        }
        return sum
    }

    private fun generateEpicCushionSequences(): List<List<CushionEdge>> {
        val edges = CushionEdge.entries
        val sequences = mutableListOf<List<CushionEdge>>()
        // Prioritize classic 3-cushion around-the-table routes first for speed & reliability
        val priority = listOf(
            listOf(CushionEdge.TOP, CushionEdge.RIGHT, CushionEdge.BOTTOM),
            listOf(CushionEdge.TOP, CushionEdge.LEFT, CushionEdge.BOTTOM),
            listOf(CushionEdge.BOTTOM, CushionEdge.RIGHT, CushionEdge.TOP),
            listOf(CushionEdge.BOTTOM, CushionEdge.LEFT, CushionEdge.TOP),
            listOf(CushionEdge.LEFT, CushionEdge.TOP, CushionEdge.RIGHT),
            listOf(CushionEdge.RIGHT, CushionEdge.TOP, CushionEdge.LEFT),
            listOf(CushionEdge.LEFT, CushionEdge.BOTTOM, CushionEdge.RIGHT),
            listOf(CushionEdge.RIGHT, CushionEdge.BOTTOM, CushionEdge.LEFT),
            listOf(CushionEdge.TOP, CushionEdge.BOTTOM, CushionEdge.TOP),
            listOf(CushionEdge.BOTTOM, CushionEdge.TOP, CushionEdge.BOTTOM),
            listOf(CushionEdge.LEFT, CushionEdge.RIGHT, CushionEdge.LEFT),
            listOf(CushionEdge.RIGHT, CushionEdge.LEFT, CushionEdge.RIGHT)
        )
        sequences.addAll(priority)

        // Add remaining non-repeating 3-cushion sequences
        for (a in edges) {
            for (b in edges) {
                if (b == a) continue
                for (c in edges) {
                    if (c == b) continue
                    val seq = listOf(a, b, c)
                    if (seq !in sequences) {
                        sequences.add(seq)
                    }
                }
            }
        }
        return sequences
    }
}
