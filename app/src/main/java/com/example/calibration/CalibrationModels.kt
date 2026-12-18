package com.example.calibration

enum class CalibrationMaturity(val label: String, val description: String) {
    UNCALIBRATED_PRIOR(
        label = "Uncalibrated (Priors Only)",
        description = "No Plato recordings analyzed yet. Parameters use unverified prior estimates."
    ),
    PROVISIONAL(
        label = "Provisional Fit",
        description = "Initial observations logged, but not yet validated on held-out shots."
    ),
    EMPIRICALLY_FITTED(
        label = "Empirically Fitted",
        description = "Fitted on Plato recordings; awaiting out-of-sample cross-validation."
    ),
    VALIDATED_OUT_OF_SAMPLE(
        label = "Validated vs. Video",
        description = "Tested against held-out Plato shots not used during parameter fitting."
    )
}

enum class ParameterStatus(val label: String) {
    UNKNOWN("Unknown (Needs Video)"),
    ESTIMATED("Estimated (Training Fit)"),
    VALIDATED("Validated (Holdout Tested)")
}

data class ParameterReportItem(
    val name: String,
    val valueDisplay: String,
    val status: ParameterStatus,
    val confidence: Float,
    val sampleCount: Int,
    val neededExperiment: String
)

data class CalibrationReport(
    val maturity: CalibrationMaturity,
    val totalObservations: Int,
    val trainingObservations: Int,
    val holdoutObservations: Int,
    val meanAngleErrorDeg: Float?,
    val meanEndpointErrorNorm: Float?,
    val parameters: List<ParameterReportItem>,
    val missingExperiments: List<String>
)
