package com.example.spin

/**
 * Discrete full-strength spin configurations supported in Plato Pool.
 * Partial percentages (20%, 40%, 60%, etc.) are intentionally excluded per Plato gameplay.
 */
enum class SpinType(val label: String, val shortCode: String) {
    SPIN_NONE("No Spin", "NONE"),
    SPIN_LEFT("100% Left Spin", "L100"),
    SPIN_RIGHT("100% Right Spin", "R100"),
    SPIN_TOP("100% Top Spin", "T100"),
    SPIN_BACK("100% Backspin", "B100")
}

data class SpinState(
    val type: SpinType = SpinType.SPIN_NONE,
    /** Remaining spin intensity [0f..1f] after cushion bounces and rolling decay. */
    val sideIntensity: Float = when (type) {
        SpinType.SPIN_LEFT -> -1f
        SpinType.SPIN_RIGHT -> 1f
        else -> 0f
    },
    val verticalIntensity: Float = when (type) {
        SpinType.SPIN_TOP -> 1f
        SpinType.SPIN_BACK -> -1f
        else -> 0f
    }
) {
    fun decayAfterCushion(retention: Float = 0.90f): SpinState = copy(
        sideIntensity = sideIntensity * retention,
        verticalIntensity = verticalIntensity * (retention - 0.05f).coerceIn(0.6f, 0.92f)
    )

    fun decayOverTime(dt: Float, decayRate: Float = 0.10f): SpinState {
        val factor = (1f - decayRate * dt).coerceIn(0f, 1f)
        return copy(
            sideIntensity = sideIntensity * factor,
            verticalIntensity = verticalIntensity * factor
        )
    }

    companion object {
        fun fromType(type: SpinType): SpinState = SpinState(type = type)
    }
}
