package com.example.ui.screens

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.HelpOutline
import androidx.compose.material.icons.filled.Analytics
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Science
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.calibration.CalibrationMaturity
import com.example.calibration.CalibrationReport
import com.example.ui.theme.CueGold
import com.example.ui.theme.EmeraldFeltBright
import com.example.ui.theme.ObsidianSlate
import com.example.ui.theme.StatusAmber
import com.example.ui.theme.StatusVerifiedGreen
import com.example.ui.theme.TrajectoryCoral

@Composable
fun HomeScreen(
    calibrationReport: CalibrationReport,
    isAssistantRunning: Boolean,
    hasOverlayPermission: Boolean,
    onStartAssistant: () -> Unit,
    onStopAssistant: () -> Unit,
    onRequestOverlayPermission: () -> Unit,
    onOpenSandbox: () -> Unit,
    onOpenCalibrationLab: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenHelp: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // Branded Hero Card with generated tournament blueprint banner
        ElevatedCard(
            shape = MaterialTheme.shapes.large,
            colors = CardDefaults.elevatedCardColors(
                containerColor = MaterialTheme.colorScheme.surface
            )
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(176.dp)
            ) {
                Image(
                    painter = painterResource(id = R.drawable.img_table_hero),
                    contentDescription = stringResource(id = R.string.cd_hero_banner),
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            Brush.verticalGradient(
                                colors = listOf(
                                    Color.Transparent,
                                    ObsidianSlate.copy(alpha = 0.88f)
                                )
                            )
                        )
                )
                Column(
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .padding(16.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            modifier = Modifier
                                .size(12.dp)
                                .clip(CircleShape)
                                .background(EmeraldFeltBright)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "PLATO-SPECIFIC PHYSICS ENGINE",
                            style = MaterialTheme.typography.labelSmall,
                            color = CueGold
                        )
                    }
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = stringResource(id = R.string.app_full_title),
                        style = MaterialTheme.typography.headlineMedium,
                        color = MaterialTheme.colorScheme.onBackground
                    )
                    Text(
                        text = "Offline trajectory solver, 5-spin engine & MediaProjection overlay",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        // Primary Floating Assistant Launch Card
        Card(
            shape = MaterialTheme.shapes.medium,
            colors = CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.surfaceVariant
            )
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Floating Overlay Assistant",
                        style = MaterialTheme.typography.titleMedium
                    )
                    Surface(
                        shape = RoundedCornerShape(50),
                        color = if (hasOverlayPermission) {
                            StatusVerifiedGreen.copy(alpha = 0.18f)
                        } else {
                            StatusAmber.copy(alpha = 0.18f)
                        }
                    ) {
                        Text(
                            text = if (hasOverlayPermission) "Overlay Ready" else "Overlay Needed",
                            style = MaterialTheme.typography.labelSmall,
                            color = if (hasOverlayPermission) StatusVerifiedGreen else StatusAmber,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                        )
                    }
                }

                Text(
                    text = if (isAssistantRunning) {
                        "Active over screen. Tap the floating AIM puck over Plato to solve, or long-press to toggle panel."
                    } else {
                        "Captures frames locally via MediaProjection and draws non-blocking trajectories over Plato Pool."
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                if (!hasOverlayPermission) {
                    OutlinedButton(
                        onClick = onRequestOverlayPermission,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("grant_overlay_button")
                    ) {
                        Text("GRANT FLOATING OVERLAY PERMISSION")
                    }
                }

                Button(
                    onClick = if (isAssistantRunning) onStopAssistant else onStartAssistant,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (isAssistantRunning) TrajectoryCoral else MaterialTheme.colorScheme.primary
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(52.dp)
                        .testTag("start_assistant_button")
                ) {
                    Icon(
                        imageVector = if (isAssistantRunning) Icons.Default.Stop else Icons.Default.PlayArrow,
                        contentDescription = null
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = stringResource(
                            if (isAssistantRunning) R.string.action_stop_assistant
                            else R.string.action_start_assistant
                        ),
                        style = MaterialTheme.typography.labelLarge
                    )
                }
            }
        }

        // Physics Calibration Status Card
        val maturityColor = when (calibrationReport.maturity) {
            CalibrationMaturity.VALIDATED_OUT_OF_SAMPLE -> StatusVerifiedGreen
            CalibrationMaturity.EMPIRICALLY_FITTED -> EmeraldFeltBright
            CalibrationMaturity.PROVISIONAL -> CueGold
            CalibrationMaturity.UNCALIBRATED_PRIOR -> StatusAmber
        }

        Card(
            shape = MaterialTheme.shapes.medium,
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            modifier = Modifier
                .fillMaxWidth()
                .border(1.dp, MaterialTheme.colorScheme.outline, MaterialTheme.shapes.medium)
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = if (calibrationReport.maturity == CalibrationMaturity.VALIDATED_OUT_OF_SAMPLE) {
                            Icons.Default.CheckCircle
                        } else {
                            Icons.Default.WarningAmber
                        },
                        contentDescription = null,
                        tint = maturityColor
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "Physics Calibration Status",
                        style = MaterialTheme.typography.titleMedium
                    )
                }
                Text(
                    text = calibrationReport.maturity.label,
                    style = MaterialTheme.typography.labelLarge,
                    color = maturityColor
                )
                Text(
                    text = calibrationReport.maturity.description,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    TelemetryMiniStat(
                        label = "OBSERVED",
                        value = "${calibrationReport.totalObservations}",
                        modifier = Modifier.weight(1f)
                    )
                    TelemetryMiniStat(
                        label = "HOLDOUT",
                        value = "${calibrationReport.holdoutObservations}",
                        modifier = Modifier.weight(1f)
                    )
                    TelemetryMiniStat(
                        label = "ANGLE MAE",
                        value = calibrationReport.meanAngleErrorDeg?.let { "%.1f°".format(it) } ?: "N/A",
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }

        // Quick Navigation Grid (Sandbox, Calibration Lab, Settings, Help)
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            QuickActionTile(
                title = "Shot Sandbox",
                subtitle = "Test Epic 3+ & Kick",
                icon = Icons.Default.Analytics,
                onClick = onOpenSandbox,
                modifier = Modifier
                    .weight(1f)
                    .testTag("nav_sandbox_tile")
            )
            QuickActionTile(
                title = "Video Lab",
                subtitle = "Calibrate from Clips",
                icon = Icons.Default.Science,
                onClick = onOpenCalibrationLab,
                modifier = Modifier
                    .weight(1f)
                    .testTag("nav_lab_tile")
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            QuickActionTile(
                title = "Settings",
                subtitle = "13 Modes & Overlay",
                icon = Icons.Default.Settings,
                onClick = onOpenSettings,
                modifier = Modifier
                    .weight(1f)
                    .testTag("nav_settings_tile")
            )
            QuickActionTile(
                title = "Help & Protocol",
                subtitle = "Tests & Spin Rules",
                icon = Icons.AutoMirrored.Filled.HelpOutline,
                onClick = onOpenHelp,
                modifier = Modifier
                    .weight(1f)
                    .testTag("nav_help_tile")
            )
        }
    }
}

@Composable
private fun TelemetryMiniStat(
    label: String,
    value: String,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = MaterialTheme.shapes.small,
        color = MaterialTheme.colorScheme.surfaceVariant,
        modifier = modifier
    ) {
        Column(modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                text = value,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface
            )
        }
    }
}

@Composable
private fun QuickActionTile(
    title: String,
    subtitle: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    ElevatedCard(
        onClick = onClick,
        shape = MaterialTheme.shapes.medium,
        colors = CardDefaults.elevatedCardColors(
            containerColor = MaterialTheme.colorScheme.surface
        ),
        modifier = modifier
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = title,
                tint = MaterialTheme.colorScheme.primary
            )
            Text(text = title, style = MaterialTheme.typography.titleMedium)
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}
