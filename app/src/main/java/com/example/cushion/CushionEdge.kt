package com.example.cushion

import com.example.physics.Vector2

enum class CushionEdge(
    val label: String,
    val shortCode: String,
    val inwardNormal: Vector2
) {
    TOP("Top Cushion", "T", Vector2(0f, 1f)),
    BOTTOM("Bottom Cushion", "B", Vector2(0f, -1f)),
    LEFT("Left Cushion", "L", Vector2(1f, 0f)),
    RIGHT("Right Cushion", "R", Vector2(-1f, 0f))
}
