package com.example.physics

import com.example.spin.SpinState

enum class BallGroup {
    CUE,
    SOLID,
    STRIPE,
    EIGHT,
    TARGET
}

data class BallState(
    val id: Int,
    val position: Vector2,
    val radius: Float = TableGeometry.DEFAULT_BALL_RADIUS,
    val velocity: Vector2 = Vector2.ZERO,
    val spinState: SpinState = SpinState(),
    val isPocketed: Boolean = false,
    val group: BallGroup = if (id == 0) BallGroup.CUE else if (id == 8) BallGroup.EIGHT else BallGroup.TARGET
)
