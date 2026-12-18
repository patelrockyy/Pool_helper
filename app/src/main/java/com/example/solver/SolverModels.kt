package com.example.solver

import com.example.cushion.CushionEdge
import com.example.physics.BallState
import com.example.physics.PocketId
import com.example.physics.SimulationResult
import com.example.physics.TableGeometry
import com.example.physics.Vector2
import com.example.spin.SpinType
import kotlin.math.abs
import kotlin.math.acos

enum class ShotObjective(val label: String, val shortLabel: String) {
    AUTOMATIC("Automatic", "Auto"),
    NORMAL("Normal Direct", "Normal"),
    KICKSHOT("Kickshot (1+ Cushion)", "Kick"),
    EPIC_SHOT("Epic Shot (3+ Cushions)", "Epic 3+"),
    TRICKSHOT_BANK("Trickshot: Bank", "Bank"),
    TRICKSHOT_KICK("Trickshot: Kick", "Trick Kick"),
    TRICKSHOT_COMBO("Trickshot: Combo", "Combo"),
    TRICKSHOT_KISS("Trickshot: Kiss", "Kiss")
}

enum class DetectedShotCategory(val label: String) {
    NORMAL("Normal Shot"),
    KICKSHOT("Kickshot"),
    EPIC_SHOT("Epic Shot (3+ Cushions)"),
    BANK_SHOT("Bank Trickshot"),
    COMBINATION_SHOT("Combo Trickshot"),
    KISS_SHOT("Kiss Trickshot")
}

data class GhostBallSolution(
    val ghostCenter: Vector2,
    val cueToGhostDir: Vector2,
    val targetToPocketDir: Vector2,
    val cutAngleDeg: Float,
    val isPathClear: Boolean
)

data class TrajectoryCandidate(
    val category: DetectedShotCategory,
    val targetBallId: Int,
    val targetPocket: PocketId,
    val cueAimDirection: Vector2,
    val recommendedPower: Float,
    val recommendedSpin: SpinType,
    val cushionSequence: List<CushionEdge>,
    val ghostBallPosition: Vector2?,
    val cutAngleDeg: Float,
    val simulation: SimulationResult
)

/**
 * Geometric ghost-ball & path-blocking helper.
 */
object GhostBallCalculator {

    fun calculate(
        cuePos: Vector2,
        targetPos: Vector2,
        pocketPos: Vector2,
        otherBalls: List<BallState>,
        table: TableGeometry
    ): GhostBallSolution? {
        val targetToPocket = (pocketPos - targetPos).normalized()
        if (targetToPocket == Vector2.ZERO) return null

        val radius = table.ballRadius
        val ghostCenter = targetPos - targetToPocket * (2f * radius)

        // Ghost ball center must fit within the playable felt boundary
        if (ghostCenter.x < radius * 0.9f || ghostCenter.x > table.width - radius * 0.9f ||
            ghostCenter.y < radius * 0.9f || ghostCenter.y > table.height - radius * 0.9f
        ) {
            return null
        }

        val cueToGhost = (ghostCenter - cuePos).normalized()
        if (cueToGhost == Vector2.ZERO) return null

        val cosCut = cueToGhost.dot(targetToPocket).coerceIn(-1f, 1f)
        val cutAngleDeg = Math.toDegrees(acos(cosCut.toDouble())).toFloat()
        if (cutAngleDeg > 80f) return null

        val cueClear = isSegmentClear(cuePos, ghostCenter, otherBalls, radius * 2f)
        val targetClear = isSegmentClear(targetPos, pocketPos, otherBalls, radius * 2f)

        return GhostBallSolution(
            ghostCenter = ghostCenter,
            cueToGhostDir = cueToGhost,
            targetToPocketDir = targetToPocket,
            cutAngleDeg = cutAngleDeg,
            isPathClear = cueClear && targetClear
        )
    }

    fun isSegmentClear(
        start: Vector2,
        end: Vector2,
        obstacles: List<BallState>,
        clearance: Float
    ): Boolean {
        val seg = end - start
        val lenSq = seg.lengthSq()
        if (lenSq < 1e-6f) return true

        for (ball in obstacles) {
            if (ball.isPocketed) continue
            val t = ((ball.position - start).dot(seg) / lenSq).coerceIn(0f, 1f)
            if (t <= 0.02f || t >= 0.98f) continue
            val closest = start + seg * t
            val dist = closest.distanceTo(ball.position)
            if (dist < clearance * 0.98f) {
                return false
            }
        }
        return true
    }

    /**
     * Reflects a point across a table cushion line adjusted for ball radius.
     */
    fun reflectPointAcrossCushion(point: Vector2, edge: CushionEdge, table: TableGeometry): Vector2 {
        val r = table.ballRadius
        return when (edge) {
            CushionEdge.TOP -> Vector2(point.x, 2f * r - point.y)
            CushionEdge.BOTTOM -> Vector2(point.x, 2f * (table.height - r) - point.y)
            CushionEdge.LEFT -> Vector2(2f * r - point.x, point.y)
            CushionEdge.RIGHT -> Vector2(2f * (table.width - r) - point.x, point.y)
        }
    }

    fun reflectPointThroughSequence(
        point: Vector2,
        sequence: List<CushionEdge>,
        table: TableGeometry
    ): Vector2 {
        var current = point
        for (i in sequence.indices.reversed()) {
            current = reflectPointAcrossCushion(current, sequence[i], table)
        }
        return current
    }

    fun isDirectionValidForCut(cueDir: Vector2, targetToPocket: Vector2): Boolean {
        return abs(cueDir.angleRad() - targetToPocket.angleRad()) >= 0f && cueDir.dot(targetToPocket) > 0.12f
    }
}
