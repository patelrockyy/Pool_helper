package com.example.solver

import com.example.cushion.CushionCalibrationTable
import com.example.cushion.CushionEdge
import com.example.cushion.EmpiricalCushionResponse
import com.example.physics.BallState
import com.example.physics.PocketId
import com.example.physics.TableGeometry
import com.example.physics.Vector2
import com.example.spin.SpinCalibrationParams
import com.example.spin.SpinEffectModel
import com.example.spin.SpinState
import com.example.spin.SpinType
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin

/**
 * Fast analytical + Plato-empirical 3-shot solver (< 2ms typical).
 * Supports strictly: Normal shot, 1-cushion Kickshot, and 1-cushion Bank Shot.
 *
 * Pocket rule: solves for the requested pocket first; if blocked/impossible there,
 * searches the remaining 5 pockets and flags [SimpleShotSolution.switchedFromRequestedPocket] = true.
 * If impossible in all 6 pockets, returns [SimpleSolveResult.Impossible].
 */
class SimpleShotSolver(
    private val geometry: TableGeometry = TableGeometry(),
    private val angleLossScale: Float = 1.0f,
    private val sidespinScale: Float = 1.0f
) {
    private val cushionResponse: EmpiricalCushionResponse = run {
        val baseKnots = CushionCalibrationTable.platoMeasuredKnots().mapValues { (_, list) ->
            list.map { it.copy(deltaAngleDeg = it.deltaAngleDeg * angleLossScale.coerceIn(0f, 2f)) }
        }
        val baseSpin = SpinCalibrationParams()
        val spinModel = SpinEffectModel(
            baseSpin.copy(
                peakSideAngleShiftRad = baseSpin.peakSideAngleShiftRad * sidespinScale.coerceIn(0f, 2f)
            )
        )
        EmpiricalCushionResponse(
            table = CushionCalibrationTable(knotsBySpin = baseKnots),
            spinModel = spinModel
        )
    }

    fun solve(
        balls: List<BallState>,
        targetBallId: Int,
        requestedPocket: PocketId,
        shotType: SimpleShotType,
        spin: SpinType
    ): SimpleSolveResult {
        val startNs = System.nanoTime()
        val cue = balls.firstOrNull { it.id == 0 }
            ?: return SimpleSolveResult.Impossible(
                shotType, targetBallId, requestedPocket, "Cue ball not detected", elapsedUs(startNs)
            )
        val target = balls.firstOrNull { it.id == targetBallId }
            ?: return SimpleSolveResult.Impossible(
                shotType, targetBallId, requestedPocket, "Target ball not detected", elapsedUs(startNs)
            )

        val obstacles = balls.filter { it.id != 0 && it.id != targetBallId }

        // 1. Try the user's requested pocket first
        val primary = solveForPocket(cue, target, obstacles, requestedPocket, requestedPocket, shotType, spin, startNs)
        if (primary != null) {
            return SimpleSolveResult.Success(primary)
        }

        // 2. Requested pocket impossible -> search remaining 5 pockets and pick cleanest valid line
        val alternates = PocketId.entries
            .filter { it != requestedPocket }
            .mapNotNull { alt ->
                solveForPocket(cue, target, obstacles, requestedPocket, alt, shotType, spin, startNs)
            }

        val bestAlt = alternates.minByOrNull { it.cutAngleDeg * 1.4f + it.totalLength * 18f }
        return if (bestAlt != null) {
            SimpleSolveResult.Success(bestAlt.copy(solveTimeUs = elapsedUs(startNs)))
        } else {
            SimpleSolveResult.Impossible(
                shotType = shotType,
                targetBallId = targetBallId,
                requestedPocket = requestedPocket,
                reason = "No clear ${shotType.label.lowercase()} path to any pocket",
                solveTimeUs = elapsedUs(startNs)
            )
        }
    }

    private fun solveForPocket(
        cue: BallState,
        target: BallState,
        obstacles: List<BallState>,
        requestedPocket: PocketId,
        pocketId: PocketId,
        shotType: SimpleShotType,
        spin: SpinType,
        startNs: Long
    ): SimpleShotSolution? {
        val pocket = geometry.pocketById(pocketId).center
        val minDist = cue.radius + target.radius
        val switched = pocketId != requestedPocket

        return when (shotType) {
            SimpleShotType.NORMAL -> solveNormal(cue, target, obstacles, pocket, minDist, requestedPocket, pocketId, switched, spin, startNs)
            SimpleShotType.KICKSHOT -> solveKick(cue, target, obstacles, pocket, minDist, requestedPocket, pocketId, switched, spin, startNs)
            SimpleShotType.BANK -> solveBank(cue, target, obstacles, pocket, minDist, requestedPocket, pocketId, switched, spin, startNs)
        }
    }

    private fun solveNormal(
        cue: BallState,
        target: BallState,
        obstacles: List<BallState>,
        pocket: Vector2,
        minDist: Float,
        requestedPocket: PocketId,
        pocketId: PocketId,
        switched: Boolean,
        spin: SpinType,
        startNs: Long
    ): SimpleShotSolution? {
        val targetToPocket = pocket - target.position
        val tpLen = targetToPocket.length()
        if (tpLen < 0.03f) return null
        val tpDir = targetToPocket / tpLen

        val ghost = target.position - tpDir * minDist
        if (!isInsidePlayable(ghost, cue.radius)) return null

        val cueToGhost = ghost - cue.position
        val cgLen = cueToGhost.length()
        if (cgLen < 0.02f) return null
        val cgDir = cueToGhost / cgLen

        val dot = cgDir.dot(tpDir)
        if (dot <= 0.14f) return null // impossible / > ~82° cut

        // Check path obstructions
        if (isBlocked(cue.position, ghost, obstacles, cue.radius + geometry.ballRadius)) return null
        if (isBlocked(target.position, pocket, obstacles, target.radius + geometry.ballRadius)) return null
        // Make sure target itself doesn't block cue on the way to ghost
        if (isBlockedBySingle(cue.position, ghost, target.position, minDist * 0.92f)) return null

        val cutDeg = Math.toDegrees(acos(dot.coerceIn(-1f, 1f).toDouble())).toFloat()
        val extEnd = clipRayToTable(ghost, cgDir)

        return SimpleShotSolution(
            shotType = SimpleShotType.NORMAL,
            targetBallId = target.id,
            requestedPocket = requestedPocket,
            activePocket = pocketId,
            switchedFromRequestedPocket = switched,
            spin = spin,
            cueStart = cue.position,
            ghostBall = ghost,
            targetStart = target.position,
            pocketCenter = pocket,
            cuePath = listOf(cue.position, ghost),
            targetPath = listOf(target.position, pocket),
            extendedCueEnd = extEnd,
            cutAngleDeg = cutDeg,
            totalLength = cgLen + tpLen,
            solveTimeUs = elapsedUs(startNs)
        )
    }

    private fun solveKick(
        cue: BallState,
        target: BallState,
        obstacles: List<BallState>,
        pocket: Vector2,
        minDist: Float,
        requestedPocket: PocketId,
        pocketId: PocketId,
        switched: Boolean,
        spin: SpinType,
        startNs: Long
    ): SimpleShotSolution? {
        val targetToPocket = pocket - target.position
        val tpLen = targetToPocket.length()
        if (tpLen < 0.03f) return null
        val tpDir = targetToPocket / tpLen
        val ghost = target.position - tpDir * minDist
        if (!isInsidePlayable(ghost, cue.radius)) return null
        if (isBlocked(target.position, pocket, obstacles, target.radius + geometry.ballRadius)) return null

        val candidates = mutableListOf<SimpleShotSolution>()
        val spinState = SpinState.fromType(spin)
        val approxSpeed = 2.65f

        for (edge in CushionEdge.entries) {
            val hit = solvePlatoCushionBounce(
                start = cue.position,
                end = ghost,
                edge = edge,
                ballRadius = cue.radius,
                spinState = spinState,
                incomingSpeed = approxSpeed
            ) ?: continue

            // Exclude pocket mouth hits (ball would scratch instead of bouncing)
            if (geometry.isNearPocketMouth(hit) != null) continue
            if (isBlocked(cue.position, hit, obstacles + target, cue.radius + geometry.ballRadius)) continue
            if (isBlocked(hit, ghost, obstacles, cue.radius + geometry.ballRadius)) continue
            if (isBlockedBySingle(hit, ghost, target.position, minDist * 0.90f)) continue

            val reboundDir = (ghost - hit).normalized()
            val dot = reboundDir.dot(tpDir)
            if (dot <= 0.14f) continue
            val cutDeg = Math.toDegrees(acos(dot.coerceIn(-1f, 1f).toDouble())).toFloat()
            val len = cue.position.distanceTo(hit) + hit.distanceTo(ghost) + tpLen

            candidates.add(
                SimpleShotSolution(
                    shotType = SimpleShotType.KICKSHOT,
                    targetBallId = target.id,
                    requestedPocket = requestedPocket,
                    activePocket = pocketId,
                    switchedFromRequestedPocket = switched,
                    spin = spin,
                    cueStart = cue.position,
                    ghostBall = ghost,
                    targetStart = target.position,
                    pocketCenter = pocket,
                    cuePath = listOf(cue.position, hit, ghost),
                    targetPath = listOf(target.position, pocket),
                    cushionHitPoint = hit,
                    cushionEdge = edge,
                    extendedCueEnd = clipRayToTable(ghost, reboundDir),
                    cutAngleDeg = cutDeg,
                    totalLength = len,
                    solveTimeUs = elapsedUs(startNs)
                )
            )
        }
        return candidates.minByOrNull { it.cutAngleDeg * 1.3f + it.totalLength * 15f }
    }

    private fun solveBank(
        cue: BallState,
        target: BallState,
        obstacles: List<BallState>,
        pocket: Vector2,
        minDist: Float,
        requestedPocket: PocketId,
        pocketId: PocketId,
        switched: Boolean,
        spin: SpinType,
        startNs: Long
    ): SimpleShotSolution? {
        val candidates = mutableListOf<SimpleShotSolution>()
        // Object ball has no cue-ball sidespin in Plato banks (near-zero throw)
        val objectSpin = SpinState.fromType(SpinType.SPIN_NONE)

        for (edge in CushionEdge.entries) {
            val bankHit = solvePlatoCushionBounce(
                start = target.position,
                end = pocket,
                edge = edge,
                ballRadius = target.radius,
                spinState = objectSpin,
                incomingSpeed = 2.2f
            ) ?: continue

            if (geometry.isNearPocketMouth(bankHit) != null) continue
            val tbVec = bankHit - target.position
            val tbLen = tbVec.length()
            if (tbLen < 0.04f) continue
            val tbDir = tbVec / tbLen

            val ghost = target.position - tbDir * minDist
            if (!isInsidePlayable(ghost, cue.radius)) continue

            val cgVec = ghost - cue.position
            val cgLen = cgVec.length()
            if (cgLen < 0.02f) continue
            val cgDir = cgVec / cgLen

            val dot = cgDir.dot(tbDir)
            if (dot <= 0.14f) continue

            if (isBlocked(cue.position, ghost, obstacles, cue.radius + geometry.ballRadius)) continue
            if (isBlockedBySingle(cue.position, ghost, target.position, minDist * 0.90f)) continue
            if (isBlocked(target.position, bankHit, obstacles + cue, target.radius + geometry.ballRadius)) continue
            if (isBlocked(bankHit, pocket, obstacles + cue, target.radius + geometry.ballRadius)) continue

            val cutDeg = Math.toDegrees(acos(dot.coerceIn(-1f, 1f).toDouble())).toFloat()
            val len = cgLen + tbLen + bankHit.distanceTo(pocket)

            candidates.add(
                SimpleShotSolution(
                    shotType = SimpleShotType.BANK,
                    targetBallId = target.id,
                    requestedPocket = requestedPocket,
                    activePocket = pocketId,
                    switchedFromRequestedPocket = switched,
                    spin = spin,
                    cueStart = cue.position,
                    ghostBall = ghost,
                    targetStart = target.position,
                    pocketCenter = pocket,
                    cuePath = listOf(cue.position, ghost),
                    targetPath = listOf(target.position, bankHit, pocket),
                    cushionHitPoint = bankHit,
                    cushionEdge = edge,
                    extendedCueEnd = clipRayToTable(ghost, cgDir),
                    cutAngleDeg = cutDeg,
                    totalLength = len,
                    solveTimeUs = elapsedUs(startNs)
                )
            )
        }
        return candidates.minByOrNull { it.cutAngleDeg * 1.3f + it.totalLength * 15f }
    }

    /**
     * Finds the exact cushion contact point on [edge] such that a ball leaving [start]
     * rebounds according to Plato's [EmpiricalCushionResponse] directly through [end].
     * Uses mirror reflection initialization + fast secant/fixed-point refinement (<= 8 iterations).
     */
    private fun solvePlatoCushionBounce(
        start: Vector2,
        end: Vector2,
        edge: CushionEdge,
        ballRadius: Float,
        spinState: SpinState,
        incomingSpeed: Float
    ): Vector2? {
        val railCoord = when (edge) {
            CushionEdge.LEFT -> ballRadius
            CushionEdge.RIGHT -> geometry.width - ballRadius
            CushionEdge.TOP -> ballRadius
            CushionEdge.BOTTOM -> geometry.height - ballRadius
        }
        val isVertical = edge == CushionEdge.LEFT || edge == CushionEdge.RIGHT
        val sN = if (isVertical) start.x else start.y
        val eN = if (isVertical) end.x else end.y
        val sT = if (isVertical) start.y else start.x
        val eT = if (isVertical) end.y else end.x

        val d1 = abs(sN - railCoord)
        val d2 = abs(eN - railCoord)
        if (d1 < 0.025f || d2 < 0.025f) return null

        // Verify start & end are on the interior side of the rail
        val normal = edge.inwardNormal
        val nDotS = if (isVertical) (start.x - railCoord) * normal.x else (start.y - railCoord) * normal.y
        val nDotE = if (isVertical) (end.x - railCoord) * normal.x else (end.y - railCoord) * normal.y
        if (nDotS <= 0f || nDotE <= 0f) return null

        val minT = ballRadius * 1.05f
        val maxT = (if (isVertical) geometry.height else geometry.width) - ballRadius * 1.05f

        // Mirror-point initial guess
        var tGuess = (sT * d2 + eT * d1) / (d1 + d2)

        val tangent = Vector2(-normal.y, normal.x)
        var bestT = tGuess
        var bestErr = Float.MAX_VALUE

        for (iter in 0 until 8) {
            val clampedT = tGuess.coerceIn(minT, maxT)
            val hit = if (isVertical) Vector2(railCoord, clampedT) else Vector2(clampedT, railCoord)
            val inVec = hit - start
            val inLen = inVec.length()
            if (inLen < 0.01f) return null

            val rebound = cushionResponse.computeRebound(
                incomingVelocity = (inVec / inLen) * incomingSpeed,
                edge = edge,
                spinState = spinState,
                bounceIndex = 0
            )
            val outDir = rebound.outgoingVelocity.normalized()
            val outN = outDir.dot(normal)
            if (outN <= 0.05f) break

            // Compute where outgoing ray crosses end's normal plane
            val distToEndPlane = d2 / outN
            val reached = hit + outDir * distToEndPlane
            val reachedT = if (isVertical) reached.y else reached.x
            val err = reachedT - eT
            if (abs(err) < bestErr) {
                bestErr = abs(err)
                bestT = clampedT
            }
            if (abs(err) < 0.004f) break

            // Shift cushion hit point opposite to error with gentle damping for Plato nonlinearities
            tGuess = (clampedT - err * 0.58f).coerceIn(minT, maxT)
        }

        if (bestErr > 0.032f) return null
        return if (isVertical) Vector2(railCoord, bestT) else Vector2(bestT, railCoord)
    }

    private fun isInsidePlayable(p: Vector2, r: Float): Boolean {
        return p.x in r..(geometry.width - r) && p.y in r..(geometry.height - r)
    }

    private fun isBlocked(
        a: Vector2,
        b: Vector2,
        obstacles: List<BallState>,
        clearance: Float
    ): Boolean {
        for (obs in obstacles) {
            if (isBlockedBySingle(a, b, obs.position, clearance)) return true
        }
        return false
    }

    private fun isBlockedBySingle(a: Vector2, b: Vector2, center: Vector2, clearance: Float): Boolean {
        val ab = b - a
        val abLenSq = ab.lengthSq()
        if (abLenSq < 1e-6f) return false
        val t = ((center - a).dot(ab) / abLenSq).coerceIn(0f, 1f)
        // Allow brushing near start/end endpoints slightly
        if (t < 0.06f || t > 0.94f) return false
        val closest = a + ab * t
        return closest.distanceTo(center) < clearance
    }

    private fun clipRayToTable(start: Vector2, dir: Vector2): Vector2 {
        val r = geometry.ballRadius
        var tMin = 2.5f
        if (dir.x > 1e-5f) tMin = minOf(tMin, (geometry.width - r - start.x) / dir.x)
        if (dir.x < -1e-5f) tMin = minOf(tMin, (r - start.x) / dir.x)
        if (dir.y > 1e-5f) tMin = minOf(tMin, (geometry.height - r - start.y) / dir.y)
        if (dir.y < -1e-5f) tMin = minOf(tMin, (r - start.y) / dir.y)
        return start + dir * tMin.coerceIn(0.05f, 0.70f)
    }

    private fun elapsedUs(startNs: Long): Long = ((System.nanoTime() - startNs) / 1_000L).coerceAtLeast(1L)
}
