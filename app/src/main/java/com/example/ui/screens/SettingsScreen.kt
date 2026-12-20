package com.example.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.settings.AppSettings
import com.example.solver.GameMode
import com.example.solver.SimpleShotType
import com.example.spin.SpinType
import com.example.ui.theme.CueGold
import kotlin.math.roundToInt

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
            text = "Overlay & Physics Settings",
            style = MaterialTheme.typography.headlineSmall
        )

        // Default Mode, Shot Type & Discrete Spin
        SettingsGroupCard(title = "Defaults") {
            Text(
                text = "Game Mode",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                GameMode.entries.forEach { mode ->
                    FilterChip(
                        selected = settings.gameMode == mode,
                        onClick = { onUpdate { it.copy(gameMode = mode) } },
                        label = { Text(mode.label) },
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("settings_mode_${mode.name.lowercase()}")
                    )
                }
            }

            Text(
                text = "Default Shot Type",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 4.dp)
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                SimpleShotType.entries.forEach { type ->
                    FilterChip(
                        selected = settings.selectedShotType == type,
                        onClick = { onUpdate { it.copy(selectedShotType = type) } },
                        label = { Text(type.shortLabel) },
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("settings_shot_${type.name.lowercase()}")
                    )
                }
            }

            Text(
                text = "Default Spin (Full-Strength Preset)",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 4.dp)
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                val spinShort = mapOf(
                    SpinType.SPIN_NONE to "N",
                    SpinType.SPIN_LEFT to "L",
                    SpinType.SPIN_RIGHT to "R",
                    SpinType.SPIN_TOP to "T",
                    SpinType.SPIN_BACK to "B"
                )
                SpinType.entries.forEach { spin ->
                    FilterChip(
                        selected = settings.selectedSpin == spin,
                        onClick = { onUpdate { it.copy(selectedSpin = spin) } },
                        label = { Text(spinShort[spin] ?: spin.shortCode) },
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("settings_spin_${spin.name.lowercase()}")
                    )
                }
            }
        }

        // Overlay & Detection
        SettingsGroupCard(title = "Overlay & Detection") {
            SettingToggleRow(
                label = "Auto-update ball positions",
                checked = settings.autoDetectTable,
                testTag = "toggle_auto_detect",
                onCheckedChange = { v -> onUpdate { it.copy(autoDetectTable = v) } }
            )
            SettingToggleRow(
                label = "Extended aiming guidelines",
                checked = settings.extendedGuidelines,
                testTag = "toggle_extended_guidelines",
                onCheckedChange = { v -> onUpdate { it.copy(extendedGuidelines = v) } }
            )
            SettingToggleRow(
                label = "Show ball numbers on table",
                checked = settings.showBallIds,
                testTag = "toggle_show_ball_ids",
                onCheckedChange = { v -> onUpdate { it.copy(showBallIds = v) } }
            )
            SettingToggleRow(
                label = "Show 6 pocket target rings",
                checked = settings.showPocketRings,
                testTag = "toggle_show_pocket_rings",
                onCheckedChange = { v -> onUpdate { it.copy(showPocketRings = v) } }
            )
        }

        // Floating Panel Size & Transparency
        SettingsGroupCard(title = "Floating Panel") {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = "Panel opacity: ${(settings.floatingPanelTransparency * 100).roundToInt()}%",
                    style = MaterialTheme.typography.bodyMedium
                )
                Slider(
                    value = settings.floatingPanelTransparency,
                    onValueChange = { v -> onUpdate { it.copy(floatingPanelTransparency = v) } },
                    valueRange = 0.35f..1.0f,
                    modifier = Modifier.testTag("slider_panel_opacity")
                )
            }
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = "Panel width: ${settings.floatingPanelWidthDp} dp",
                    style = MaterialTheme.typography.bodyMedium
                )
                Slider(
                    value = settings.floatingPanelWidthDp.toFloat(),
                    onValueChange = { v -> onUpdate { it.copy(floatingPanelWidthDp = v.roundToInt()) } },
                    valueRange = 220f..340f,
                    modifier = Modifier.testTag("slider_panel_width")
                )
            }
        }

        // Adjustable Plato Cushion & Spin Multipliers
        SettingsGroupCard(title = "Plato Physics Tuning") {
            Text(
                text = "Pre-calibrated from your 4 Plato Pool recordings (1.00×). Fine-tune if a table update shifts rebound behavior.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Column(modifier = Modifier.padding(top = 6.dp)) {
                Text(
                    text = "Cushion angle loss: ${"%.2f".format(settings.cushionAngleLossScale)}×",
                    style = MaterialTheme.typography.bodyMedium,
                    color = CueGold
                )
                Slider(
                    value = settings.cushionAngleLossScale,
                    onValueChange = { v -> onUpdate { it.copy(cushionAngleLossScale = v) } },
                    valueRange = 0.50f..1.50f,
                    modifier = Modifier.testTag("slider_angle_loss")
                )
            }
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = "Sidespin kick strength: ${"%.2f".format(settings.sidespinScale)}×",
                    style = MaterialTheme.typography.bodyMedium,
                    color = CueGold
                )
                Slider(
                    value = settings.sidespinScale,
                    onValueChange = { v -> onUpdate { it.copy(sidespinScale = v) } },
                    valueRange = 0.50f..1.50f,
                    modifier = Modifier.testTag("slider_sidespin_scale")
                )
            }
            OutlinedButton(
                onClick = {
                    onUpdate {
                        it.copy(
                            cushionAngleLossScale = 1.0f,
                            sidespinScale = 1.0f
                        )
                    }
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .padding(top = 4.dp)
                    .testTag("reset_physics_button")
            ) {
                Text("Reset to Calibrated Plato Defaults (1.00×)")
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
