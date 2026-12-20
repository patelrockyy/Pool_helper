package com.example.settings

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.solver.GameMode
import com.example.solver.SimpleShotType
import com.example.spin.SpinType
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.platoSettingsDataStore by preferencesDataStore(name = "plato_pool_settings")

class SettingsRepository(private val context: Context) {

    private object Keys {
        val GAME_MODE = stringPreferencesKey("game_mode")
        val SHOT_TYPE = stringPreferencesKey("shot_type")
        val SPIN_TYPE = stringPreferencesKey("spin_type")
        val AUTO_DETECT_TABLE = booleanPreferencesKey("auto_detect_table")
        val EXTENDED_GUIDELINES = booleanPreferencesKey("extended_guidelines")
        val SHOW_BALL_IDS = booleanPreferencesKey("show_ball_ids")
        val SHOW_POCKET_RINGS = booleanPreferencesKey("show_pocket_rings")
        val PANEL_TRANSPARENCY = floatPreferencesKey("panel_transparency")
        val PANEL_WIDTH_DP = intPreferencesKey("panel_width_dp")
        val ANGLE_LOSS_SCALE = floatPreferencesKey("angle_loss_scale")
        val SIDESPIN_SCALE = floatPreferencesKey("sidespin_scale")
    }

    val settingsFlow: Flow<AppSettings> = context.platoSettingsDataStore.data.map { prefs ->
        AppSettings(
            gameMode = prefs[Keys.GAME_MODE]?.let { runCatching { GameMode.valueOf(it) }.getOrNull() }
                ?: GameMode.EIGHT_BALL,
            selectedShotType = prefs[Keys.SHOT_TYPE]?.let { runCatching { SimpleShotType.valueOf(it) }.getOrNull() }
                ?: SimpleShotType.NORMAL,
            selectedSpin = prefs[Keys.SPIN_TYPE]?.let { runCatching { SpinType.valueOf(it) }.getOrNull() }
                ?: SpinType.SPIN_NONE,
            autoDetectTable = prefs[Keys.AUTO_DETECT_TABLE] ?: true,
            extendedGuidelines = prefs[Keys.EXTENDED_GUIDELINES] ?: true,
            showBallIds = prefs[Keys.SHOW_BALL_IDS] ?: true,
            showPocketRings = prefs[Keys.SHOW_POCKET_RINGS] ?: true,
            floatingPanelTransparency = prefs[Keys.PANEL_TRANSPARENCY] ?: 0.88f,
            floatingPanelWidthDp = prefs[Keys.PANEL_WIDTH_DP] ?: 276,
            cushionAngleLossScale = prefs[Keys.ANGLE_LOSS_SCALE] ?: 1.0f,
            sidespinScale = prefs[Keys.SIDESPIN_SCALE] ?: 1.0f
        )
    }

    suspend fun updateSettings(transform: (AppSettings) -> AppSettings) {
        context.platoSettingsDataStore.edit { prefs ->
            val current = AppSettings(
                gameMode = prefs[Keys.GAME_MODE]?.let { runCatching { GameMode.valueOf(it) }.getOrNull() }
                    ?: GameMode.EIGHT_BALL,
                selectedShotType = prefs[Keys.SHOT_TYPE]?.let { runCatching { SimpleShotType.valueOf(it) }.getOrNull() }
                    ?: SimpleShotType.NORMAL,
                selectedSpin = prefs[Keys.SPIN_TYPE]?.let { runCatching { SpinType.valueOf(it) }.getOrNull() }
                    ?: SpinType.SPIN_NONE,
                autoDetectTable = prefs[Keys.AUTO_DETECT_TABLE] ?: true,
                extendedGuidelines = prefs[Keys.EXTENDED_GUIDELINES] ?: true,
                showBallIds = prefs[Keys.SHOW_BALL_IDS] ?: true,
                showPocketRings = prefs[Keys.SHOW_POCKET_RINGS] ?: true,
                floatingPanelTransparency = prefs[Keys.PANEL_TRANSPARENCY] ?: 0.88f,
                floatingPanelWidthDp = prefs[Keys.PANEL_WIDTH_DP] ?: 276,
                cushionAngleLossScale = prefs[Keys.ANGLE_LOSS_SCALE] ?: 1.0f,
                sidespinScale = prefs[Keys.SIDESPIN_SCALE] ?: 1.0f
            )
            val updated = transform(current)
            prefs[Keys.GAME_MODE] = updated.gameMode.name
            prefs[Keys.SHOT_TYPE] = updated.selectedShotType.name
            prefs[Keys.SPIN_TYPE] = updated.selectedSpin.name
            prefs[Keys.AUTO_DETECT_TABLE] = updated.autoDetectTable
            prefs[Keys.EXTENDED_GUIDELINES] = updated.extendedGuidelines
            prefs[Keys.SHOW_BALL_IDS] = updated.showBallIds
            prefs[Keys.SHOW_POCKET_RINGS] = updated.showPocketRings
            prefs[Keys.PANEL_TRANSPARENCY] = updated.floatingPanelTransparency.coerceIn(0.45f, 1.0f)
            prefs[Keys.PANEL_WIDTH_DP] = updated.floatingPanelWidthDp.coerceIn(228, 360)
            prefs[Keys.ANGLE_LOSS_SCALE] = updated.cushionAngleLossScale.coerceIn(0.0f, 1.8f)
            prefs[Keys.SIDESPIN_SCALE] = updated.sidespinScale.coerceIn(0.0f, 1.8f)
        }
    }
}
