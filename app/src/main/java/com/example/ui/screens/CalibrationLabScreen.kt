package com.example.ui.screens

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Science
import androidx.compose.material.icons.filled.VideoFile
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.calibration.CalibrationReport
import com.example.calibration.ParameterStatus
import com.example.calibration.ShotObservationEntity
import com.example.spin.SpinType
import com.example.ui.VideoLabState
import com.example.ui.theme.CueGold
import com.example.ui.theme.StatusAmber
import com.example.ui.theme.StatusVerifiedGreen
import com.example.ui.theme.TrajectoryCyan

@Composable
fun CalibrationLabScreen(
    report: CalibrationReport,
    videoLab: VideoLabState,
    observations: List<ShotObservationEntity>,
    onUpdateVideoOptions: (SpinType, Boolean, Boolean) -> Unit,
    onVideoPicked: (Uri, String) -> Unit,
    onCommitExtractedShots: () -> Unit,
    onRunCrossValidation: () -> Unit,
    onDeleteObservation: (Long) -> Unit,
    onResetCalibration: () -> Unit,
    modifier: Modifier = Modifier
) {
    val videoPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
        onResult = { uri ->
            if (uri != null) {
                val name = uri.lastPathSegment?.substringAfterLast('/') ?: "PlatoClip.mp4"
                onVideoPicked(uri, name)
            }
        }
    )

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text(
            text = "Video Calibration Lab",
            style = MaterialTheme.typography.headlineSmall
        )
        Text(
            text = "Import Plato Pool screen recordings on-device to extract cushion angles, fit Δθ curves, and run out-of-sample validation.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        // Video Import & Tagging Card
        Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = "1. Tag & Import Gameplay Recording",
                    style = MaterialTheme.typography.titleMedium
                )
                Text(
                    text = "Spin used in clip (5 discrete Plato settings):",
                    style = MaterialTheme.typography.bodyMedium
                )

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    FilterChip(
                        selected = !videoLab.spinWasTagged,
                        onClick = { onUpdateVideoOptions(SpinType.SPIN_NONE, false, videoLab.markAsHoldout) },
                        label = { Text("Unknown") }
                    )
                    SpinType.entries.forEach { spin ->
                        FilterChip(
                            selected = videoLab.spinWasTagged && videoLab.selectedSpinTag == spin,
                            onClick = { onUpdateVideoOptions(spin, true, videoLab.markAsHoldout) },
                            label = { Text(spin.shortCode) }
                        )
                    }
                }

                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(
                        checked = videoLab.markAsHoldout,
                        onCheckedChange = { checked ->
                            onUpdateVideoOptions(videoLab.selectedSpinTag, videoLab.spinWasTagged, checked)
                        }
                    )
                    Text(
                        text = "Reserve as Holdout Validation Set (never used for fitting)",
                        style = MaterialTheme.typography.bodyMedium
                    )
                }

                Button(
                    onClick = { videoPicker.launch(arrayOf("video/*")) },
                    enabled = !videoLab.isAnalyzing,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag("import_video_button")
                ) {
                    Icon(Icons.Default.VideoFile, contentDescription = null)
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("PICK PLATO RECORDING (.MP4 / .MOV)")
                }

                if (videoLab.isAnalyzing) {
                    LinearProgressIndicator(
                        progress = { videoLab.progress },
                        modifier = Modifier.fillMaxWidth()
                    )
                }

                videoLab.statusMessage?.let { msg ->
                    Text(
                        text = msg,
                        style = MaterialTheme.typography.bodyMedium,
                        color = TrajectoryCyan
                    )
                }

                val summary = videoLab.summary
                if (summary != null && summary.extractedShots.isNotEmpty()) {
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        shape = MaterialTheme.shapes.small,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(10.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(
                                text = "Extracted ${summary.extractedShots.size} Shot(s) from ${summary.videoName}",
                                style = MaterialTheme.typography.labelLarge
                            )
                            summary.extractedShots.take(5).forEach { shot ->
                                Text(
                                    text = "Shot #${shot.shotIndex}: Aim ${shot.aimAngleDeg.toInt()}° | Cushions: ${shot.cushionSequenceCsv.ifEmpty { "0" }} | In:${shot.incomingAnglesDegCsv.ifEmpty { "-" }} -> Out:${shot.outgoingAnglesDegCsv.ifEmpty { "-" }}",
                                    style = MaterialTheme.typography.labelSmall
                                )
                            }
                            Button(
                                onClick = onCommitExtractedShots,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(48.dp)
                                    .testTag("commit_shots_button")
                            ) {
                                Text("VALIDATE & SAVE TO CALIBRATION DB")
                            }
                        }
                    }
                }
            }
        }

        // Calibration Report Parameters
        Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = "2. Physics Parameter Provenance",
                    style = MaterialTheme.typography.titleMedium
                )
                Text(
                    text = "Status: ${report.maturity.label}",
                    style = MaterialTheme.typography.labelLarge,
                    color = CueGold
                )

                report.parameters.forEach { param ->
                    val statusColor = when (param.status) {
                        ParameterStatus.VALIDATED -> StatusVerifiedGreen
                        ParameterStatus.ESTIMATED -> TrajectoryCyan
                        ParameterStatus.UNKNOWN -> StatusAmber
                    }
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        shape = MaterialTheme.shapes.small,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(10.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = param.name,
                                    style = MaterialTheme.typography.labelLarge,
                                    modifier = Modifier.weight(1f)
                                )
                                Icon(
                                    imageVector = if (param.status == ParameterStatus.VALIDATED) {
                                        Icons.Default.CheckCircle
                                    } else {
                                        Icons.Default.WarningAmber
                                    },
                                    contentDescription = param.status.label,
                                    tint = statusColor
                                )
                            }
                            Text(
                                text = "${param.status.label} • ${param.valueDisplay}",
                                style = MaterialTheme.typography.labelMedium,
                                color = statusColor
                            )
                            Text(
                                text = param.neededExperiment,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = onRunCrossValidation,
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                    ) {
                        Icon(Icons.Default.Science, contentDescription = null)
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Validate")
                    }
                    OutlinedButton(
                        onClick = onResetCalibration,
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                    ) {
                        Text("Reset Priors")
                    }
                }
            }
        }

        // Stored Observations List
        Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = "3. Recorded Observations (${observations.size})",
                    style = MaterialTheme.typography.titleMedium
                )
                if (observations.isEmpty()) {
                    Text(
                        text = "No experimental Plato shots stored yet. Import a video recording above to populate the dataset.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    observations.take(15).forEach { obs ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "${obs.sourceVideoName} #${obs.shotIndex} (${if (obs.isHoldoutValidation) "Holdout" else "Train"})",
                                    style = MaterialTheme.typography.labelLarge
                                )
                                Text(
                                    text = "Spin: ${if (obs.spinKnown) obs.spinTypeName else "UNKNOWN"} | Cushions: ${obs.cushionSequenceCsv.ifEmpty { "0" }}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            IconButton(onClick = { onDeleteObservation(obs.id) }) {
                                Icon(Icons.Default.Delete, contentDescription = "Delete observation")
                            }
                        }
                    }
                }
            }
        }
    }
}
