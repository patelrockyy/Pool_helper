package com.example.calibration

import androidx.room.Entity
import androidx.room.PrimaryKey
import com.example.spin.SpinType

@Entity(tableName = "shot_observations")
data class ShotObservationEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val sourceVideoName: String,
    val shotIndex: Int,
    val cueStartX: Float,
    val cueStartY: Float,
    /** Encoded as "id,x,y;id,x,y" in normalized [0..2]x[0..1] table coords. */
    val targetsEncoded: String,
    val aimAngleDeg: Float,
    val powerNormalized: Float?,
    val spinTypeName: String,
    val spinKnown: Boolean,
    val cushionSequenceCsv: String,
    val incomingAnglesDegCsv: String,
    val outgoingAnglesDegCsv: String,
    val collisionPointX: Float?,
    val collisionPointY: Float?,
    val cueEndX: Float,
    val cueEndY: Float,
    val targetPocketed: Boolean,
    val isHoldoutValidation: Boolean,
    val isValidatedRecord: Boolean,
    val createdAtMs: Long = System.currentTimeMillis()
) {
    fun spinTypeOrDefault(): SpinType =
        SpinType.entries.firstOrNull { it.name == spinTypeName } ?: SpinType.SPIN_NONE

    fun incomingAngles(): List<Float> =
        incomingAnglesDegCsv.split(",").mapNotNull { it.trim().toFloatOrNull() }

    fun outgoingAngles(): List<Float> =
        outgoingAnglesDegCsv.split(",").mapNotNull { it.trim().toFloatOrNull() }
}

@Entity(tableName = "validation_runs")
data class ValidationRunEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val timestampMs: Long = System.currentTimeMillis(),
    val trainCount: Int,
    val holdoutCount: Int,
    val meanAngleErrorDeg: Float,
    val meanEndpointErrorNorm: Float,
    val maturityName: String,
    val notes: String
)
