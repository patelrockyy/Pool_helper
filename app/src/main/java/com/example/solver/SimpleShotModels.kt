package com.example.solver

import com.example.cushion.CushionEdge
import com.example.physics.PocketId
import com.example.physics.Vector2
import com.example.spin.SpinType

enum class GameMode(val label: String, val shortLabel: String) {
    EIGHT_BALL("8-Ball", "8B"),
    NINE_BALL("9-Ball", "9B")
}

enum class SimpleShotType(val label: String, val shortLabel: String) {
    NORMAL("Normal", "Normal"),
    KICKSHOT("Kickshot", "Kick"),
    BANK("Bank Shot", "Bank")
}

/**
 * Geometric solution with extended trajectories for direct overlay rendering over Plato Pool.
 */
data class SimpleShotSolution(
    val shotType: SimpleShotType,
    val targetBallId: Int,
    val requestedPocket: PocketId,
    val activePocket: PocketId,
    val switchedFromRequestedPocket: Boolean,
    val spin: SpinType,
    val cueStart: Vector2,
    val ghostBall: Vector2,
    val targetStart: Vector2,
    val pocketCenter: Vector2,
    /** Cue path segments: [cueStart, ghostBall] for Normal/Bank, or [cueStart, cushionHit, ghostBall] for Kick. */
    val cuePath: List<Vector2>,
    /** Target path segments: [targetStart, pocketCenter] for Normal/Kick, or [targetStart, bankHit, pocketCenter] for Bank. */
    val targetPath: List<Vector2>,
    /** Optional cushion bounce point (cue bounce for Kickshot, target bounce for Bank Shot). */
    val cushionHitPoint: Vector2? = null,
    val cushionEdge: CushionEdge? = null,
    /** Extended faint direction past ghost ball so cue-ball deflection/aim stays readable. */
    val extendedCueEnd: Vector2? = null,
    val cutAngleDeg: Float,
    val totalLength: Float,
    val solveTimeUs: Long
)

sealed class SimpleSolveResult {
    data class Success(val solution: SimpleShotSolution) : SimpleSolveResult()
    data class Impossible(
        val shotType: SimpleShotType,
        val targetBallId: Int,
        val requestedPocket: PocketId,
        val reason: String,
        val solveTimeUs: Long
    ) : SimpleSolveResult()
}
