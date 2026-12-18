package com.example.physics

import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

data class Vector2(val x: Float, val y: Float) {
    operator fun plus(other: Vector2) = Vector2(x + other.x, y + other.y)
    operator fun minus(other: Vector2) = Vector2(x - other.x, y - other.y)
    operator fun times(scalar: Float) = Vector2(x * scalar, y * scalar)
    operator fun div(scalar: Float) = Vector2(x / scalar, y / scalar)
    operator fun unaryMinus() = Vector2(-x, -y)

    fun dot(other: Vector2): Float = x * other.x + y * other.y
    fun cross(other: Vector2): Float = x * other.y - y * other.x
    fun lengthSq(): Float = x * x + y * y
    fun length(): Float = hypot(x, y)

    fun normalized(): Vector2 {
        val len = length()
        return if (len > 1e-6f) Vector2(x / len, y / len) else ZERO
    }

    fun distanceTo(other: Vector2): Float = hypot(x - other.x, y - other.y)

    fun rotated(radians: Float): Vector2 {
        val c = cos(radians)
        val s = sin(radians)
        return Vector2(x * c - y * s, x * s + y * c)
    }

    fun angleRad(): Float = atan2(y, x)

    companion object {
        val ZERO = Vector2(0f, 0f)
        fun fromAngle(radians: Float, magnitude: Float = 1f) =
            Vector2(cos(radians) * magnitude, sin(radians) * magnitude)
    }
}
