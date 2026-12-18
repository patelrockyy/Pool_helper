package com.example.ui.screens

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.settings.AppSettings
import com.example.solver.ShotObjective

@Composable
fun SettingsScreen(
    settings: AppSettings,
    onUpdate: ((AppSettings) -> AppSettings) -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text(
            text = "Assistant & Solver Settings",
            style = MaterialTheme.typography.headlineSmall
        )

        // Preferred Shot Objective
        Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = "Preferred Shot Objective",
                    style = MaterialTheme.typography.titleMedium
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    ShotObjective.entries.forEach { obj ->
                        FilterChip(
                            selected = settings.preferredObjective == obj,
                            onClick = { onUpdate { it.copy(preferredObjective = obj) } },
                            label = { Text(obj.label) }
                        )
                    }
                }
            }
        }

        // Computer Vision & Automation
        SettingsGroupCard(title = "Detection & Overlay") {
            SettingToggleRow(
                label = "Automatic table detection",
                checked = settings.autoTableDetection,
                testTag = "toggle_auto_table",
                onCheckedChange = { v -> onUpdate { it.copy(autoTableDetection = v) } }
            )
            SettingToggleRow(
                label = "Automatic shot detection",
                checked = settings.autoShotDetection,
                testTag = "toggle_auto_shot",
                onCheckedChange = { v -> onUpdate { it.copy(autoShotDetection = v) } }
            )
            SettingToggleRow(
                label = "Automatic trajectory calculation",
                checked = settings.autoTrajectoryCalculation,
                testTag = "toggle_auto_calc",
                onCheckedChange = { v -> onUpdate { it.copy(autoTrajectoryCalculation = v) } }
            )
            SettingToggleRow(
                label = "Extended guidelines",
                checked = settings.extendedGuidelines,
                testTag = "toggle_extended_guidelines",
                onCheckedChange = { v -> onUpdate { it.copy(extendedGuidelines = v) } }
            )
        }

        // Solver Recommendations
        SettingsGroupCard(title = "Solver Recommendations") {
            SettingToggleRow(
                label = "Spin recommendations (5 discrete full-strength)",
                checked = settings.spinRecommendations,
                testTag = "toggle_spin_recs",
                onCheckedChange = { v -> onUpdate { it.copy(spinRecommendations = v) } }
            )
            SettingToggleRow(
                label = "Power recommendations",
                checked = settings.powerRecommendations,
                testTag = "toggle_power_recs",
                onCheckedChange = { v -> onUpdate { it.copy(powerRecommendations = v) } }
            )
            SettingToggleRow(
                label = "Alternative trajectories",
                checked = settings.alternativeTrajectories,
                testTag = "toggle_alt_trajectories",
                onCheckedChange = { v -> onUpdate { it.copy(alternativeTrajectories = v) } }
            )
        }

        // Shot Modes
        SettingsGroupCard(title = "Enabled Shot Modes") {
            SettingToggleRow(
                label = "Normal shots",
                checked = settings.normalShots,
                testTag = "toggle_normal_shots",
                onCheckedChange = { v -> onUpdate { it.copy(normalShots = v) } }
            )
            SettingToggleRow(
                label = "Kickshot mode (1+ cushion before hit)",
                checked = settings.kickshotMode,
                testTag = "toggle_kickshot",
                onCheckedChange = { v -> onUpdate { it.copy(kickshotMode = v) } }
            )
            SettingToggleRow(
                label = "Epic Shot mode (3+ cushions before hit)",
                checked = settings.epicShotMode,
                testTag = "toggle_epic_shot",
                onCheckedChange = { v -> onUpdate { it.copy(epicShotMode = v) } }
            )
            SettingToggleRow(
                label = "Trickshot recognition (Bank / Combo / Kiss)",
                checked = settings.trickshotRecognition,
                testTag = "toggle_trickshot",
                onCheckedChange = { v -> onUpdate { it.copy(trickshotRecognition = v) } }
            )
        }

        // Floating UI Appearance
        SettingsGroupCard(title = "Floating Interface") {
            SettingToggleRow(
                label = "Compact mode",
                checked = settings.compactMode,
                testTag = "toggle_compact_mode",
                onCheckedChange = { v -> onUpdate { it.copy(compactMode = v) } }
            )
            Column(modifier = Modifier.padding(top = 6.dp)) {
                Text(
                    text = "Floating panel transparency: ${(settings.floatingPanelTransparency * 100).toInt()}%",
                    style = MaterialTheme.typography.bodyMedium
                )
                Slider(
                    value = settings.floatingPanelTransparency,
                    onValueChange = { v -> onUpdate { it.copy(floatingPanelTransparency = v) } },
                    valueRange = 0.35f..1.0f
                )
            }
        }
    }
}

@Composable
private fun SettingsGroupCard(
    title: String,
    content: @Composable () -> Unit
) {
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Text(text = title, style = MaterialTheme.typography.titleMedium)
            content()
        }
    }
}

@Composable
private fun SettingToggleRow(
    label: String,
    checked: Boolean,
    testTag: String,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyLarge,
            modifier = Modifier
                .weight(1f)
                .padding(end = 12.dp)
        )
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            modifier = Modifier.testTag(testTag)
        )
    }
}
