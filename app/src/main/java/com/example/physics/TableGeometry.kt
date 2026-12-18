package com.example.physics

import com.example.cushion.CushionEdge

enum class PocketId(val label: String, val shortCode: String) {
    TOP_LEFT("Top-Left", "TL"),
    TOP_CENTER("Top-Center", "TC"),
    TOP_RIGHT("Top-Right", "TR"),
    BOTTOM_LEFT("Bottom-Left", "BL"),
    BOTTOM_CENTER("Bottom-Center", "BC"),
    BOTTOM_RIGHT("Bottom-Right", "BR")
}

data class Pocket(
    val id: PocketId,
    val center: Vector2,
    val captureRadius: Float,
    val isCorner: Boolean
)

/**
 * Normalized 2:1 Plato Pool table coordinate system:
 * X in [0.0 .. 2.0] (left rail = 0, right rail = 2)
 * Y in [0.0 .. 1.0] (top rail = 0, bottom rail = 1)
 */
data class TableGeometry(
    val width: Float = 2.0f,
    val height: Float = 1.0f,
    val ballRadius: Float = DEFAULT_BALL_RADIUS,
    val cornerPocketRadius: Float = 0.068f,
    val sidePocketRadius: Float = 0.062f
) {
    val pockets: List<Pocket> = listOf(
        Pocket(PocketId.TOP_LEFT, Vector2(0.015f, 0.015f), cornerPocketRadius, isCorner = true),
        Pocket(PocketId.TOP_CENTER, Vector2(width * 0.5f, -0.012f), sidePocketRadius, isCorner = false),
        Pocket(PocketId.TOP_RIGHT, Vector2(width - 0.015f, 0.015f), cornerPocketRadius, isCorner = true),
        Pocket(PocketId.BOTTOM_LEFT, Vector2(0.015f, height - 0.015f), cornerPocketRadius, isCorner = true),
        Pocket(PocketId.BOTTOM_CENTER, Vector2(width * 0.5f, height + 0.012f), sidePocketRadius, isCorner = false),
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
        const val DEFAULT_BALL_RADIUS = 0.0285f
    }
}
