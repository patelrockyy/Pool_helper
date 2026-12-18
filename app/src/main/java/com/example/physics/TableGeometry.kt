package com.example.physics

import com.example.cushion.CushionEdge

enum class PocketId(val label: String, val shortCode: String) {
    TOP_LEFT("Top-Left", "TL"),
    TOP_RIGHT("Top-Right", "TR"),
    MIDDLE_LEFT("Middle-Left", "ML"),
    MIDDLE_RIGHT("Middle-Right", "MR"),
    BOTTOM_LEFT("Bottom-Left", "BL"),
    BOTTOM_RIGHT("Bottom-Right", "BR")
}

data class Pocket(
    val id: PocketId,
    val center: Vector2,
    val captureRadius: Float,
    val isCorner: Boolean
)

/**
 * Calibrated Plato Pool portrait table coordinate system (measured 373x740 px -> 1:2 vertical):
 * X in [0.0 .. 1.0] (left rail = 0, right rail = 1)
 * Y in [0.0 .. 2.0] (top rail = 0, bottom rail = 2)
 */
data class TableGeometry(
    val width: Float = 1.0f,
    val height: Float = 2.0f,
    val ballRadius: Float = DEFAULT_BALL_RADIUS,
    val cornerPocketRadius: Float = 0.072f,
    val sidePocketRadius: Float = 0.066f
) {
    val pockets: List<Pocket> = listOf(
        Pocket(PocketId.TOP_LEFT, Vector2(0.015f, 0.015f), cornerPocketRadius, isCorner = true),
        Pocket(PocketId.TOP_RIGHT, Vector2(width - 0.015f, 0.015f), cornerPocketRadius, isCorner = true),
        Pocket(PocketId.MIDDLE_LEFT, Vector2(-0.012f, height * 0.5f), sidePocketRadius, isCorner = false),
        Pocket(PocketId.MIDDLE_RIGHT, Vector2(width + 0.012f, height * 0.5f), sidePocketRadius, isCorner = false),
        Pocket(PocketId.BOTTOM_LEFT, Vector2(0.015f, height - 0.015f), cornerPocketRadius, isCorner = true),
        Pocket(PocketId.BOTTOM_RIGHT, Vector2(width - 0.015f, height - 0.015f), cornerPocketRadius, isCorner = true)
    )

    fun pocketById(id: PocketId): Pocket = pockets.first { it.id == id }

    /**
     * Checks if a ball center is near a pocket mouth opening so it should not bounce off a cushion.
     */
    fun isNearPocketMouth(pos: Vector2): Pocket? {
        for (pocket in pockets) {
            val mouthRadius = pocket.captureRadius * 1.18f
            if (pos.distanceTo(pocket.center) <= mouthRadius) {
                return pocket
            }
        }
        return null
    }

    fun clampInsideTable(pos: Vector2, radius: Float = ballRadius): Vector2 = Vector2(
        pos.x.coerceIn(radius, width - radius),
        pos.y.coerceIn(radius, height - radius)
    )

    fun cushionCoordinate(edge: CushionEdge): Float = when (edge) {
        CushionEdge.TOP -> 0f
        CushionEdge.BOTTOM -> height
        CushionEdge.LEFT -> 0f
        CushionEdge.RIGHT -> width
    }

    companion object {
        /** Measured from 720x1280 Plato video: cue ball radius ~12.5px / 373px table width. */
        const val DEFAULT_BALL_RADIUS = 0.0335f
    }
}
