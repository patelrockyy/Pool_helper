package com.example.settings

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.solver.ShotObjective
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.settingsDataStore: DataStore<Preferences> by preferencesDataStore(name = "plato_pool_settings")

class SettingsRepository(private val context: Context) {

    private object Keys {
        val AUTO_TABLE = booleanPreferencesKey("auto_table_detection")
        val AUTO_SHOT = booleanPreferencesKey("auto_shot_detection")
        val AUTO_CALC = booleanPreferencesKey("auto_trajectory_calculation")
        val EXTENDED_GUIDELINES = booleanPreferencesKey("extended_guidelines")
        val SPIN_RECS = booleanPreferencesKey("spin_recommendations")
        val POWER_RECS = booleanPreferencesKey("power_recommendations")
        val ALT_TRAJECTORIES = booleanPreferencesKey("alternative_trajectories")
        val TRICKSHOT_REC = booleanPreferencesKey("trickshot_recognition")
        val KICKSHOT_MODE = booleanPreferencesKey("kickshot_mode")
        val EPIC_SHOT_MODE = booleanPreferencesKey("epic_shot_mode")
        val NORMAL_SHOTS = booleanPreferencesKey("normal_shots")
        val PANEL_TRANSPARENCY = floatPreferencesKey("floating_panel_transparency")
        val COMPACT_MODE = booleanPreferencesKey("compact_mode")
        val PREFERRED_OBJECTIVE = stringPreferencesKey("preferred_objective")
    }

    val settingsFlow: Flow<AppSettings> = context.settingsDataStore.data.map { prefs ->
        val objName = prefs[Keys.PREFERRED_OBJECTIVE]
        val objective = ShotObjective.entries.firstOrNull { it.name == objName }
            ?: ShotObjective.AUTOMATIC

        AppSettings(
            autoTableDetection = prefs[Keys.AUTO_TABLE] ?: true,
            autoShotDetection = prefs[Keys.AUTO_SHOT] ?: true,
            autoTrajectoryCalculation = prefs[Keys.AUTO_CALC] ?: true,
            extendedGuidelines = prefs[Keys.EXTENDED_GUIDELINES] ?: true,
            spinRecommendations = prefs[Keys.SPIN_RECS] ?: true,
            powerRecommendations = prefs[Keys.POWER_RECS] ?: true,
            alternativeTrajectories = prefs[Keys.ALT_TRAJECTORIES] ?: true,
            trickshotRecognition = prefs[Keys.TRICKSHOT_REC] ?: true,
            kickshotMode = prefs[Keys.KICKSHOT_MODE] ?: true,
            epicShotMode = prefs[Keys.EPIC_SHOT_MODE] ?: true,
            normalShots = prefs[Keys.NORMAL_SHOTS] ?: true,
            floatingPanelTransparency = (prefs[Keys.PANEL_TRANSPARENCY] ?: 0.88f).coerceIn(0.35f, 1.0f),
            compactMode = prefs[Keys.COMPACT_MODE] ?: false,
            preferredObjective = objective
        )
    }

    suspend fun updateSettings(transform: (AppSettings) -> AppSettings) {
        context.settingsDataStore.edit { prefs ->
            val current = AppSettings(
                autoTableDetection = prefs[Keys.AUTO_TABLE] ?: true,
                autoShotDetection = prefs[Keys.AUTO_SHOT] ?: true,
                autoTrajectoryCalculation = prefs[Keys.AUTO_CALC] ?: true,
                extendedGuidelines = prefs[Keys.EXTENDED_GUIDELINES] ?: true,
                spinRecommendations = prefs[Keys.SPIN_RECS] ?: true,
                powerRecommendations = prefs[Keys.POWER_RECS] ?: true,
                alternativeTrajectories = prefs[Keys.ALT_TRAJECTORIES] ?: true,
                trickshotRecognition = prefs[Keys.TRICKSHOT_REC] ?: true,
                kickshotMode = prefs[Keys.KICKSHOT_MODE] ?: true,
                epicShotMode = prefs[Keys.EPIC_SHOT_MODE] ?: true,
                normalShots = prefs[Keys.NORMAL_SHOTS] ?: true,
                floatingPanelTransparency = prefs[Keys.PANEL_TRANSPARENCY] ?: 0.88f,
                compactMode = prefs[Keys.COMPACT_MODE] ?: false,
                preferredObjective = ShotObjective.entries.firstOrNull {
                    it.name == prefs[Keys.PREFERRED_OBJECTIVE]
                } ?: ShotObjective.AUTOMATIC
            )
            val next = transform(current)
            prefs[Keys.AUTO_TABLE] = next.autoTableDetection
            prefs[Keys.AUTO_SHOT] = next.autoShotDetection
            prefs[Keys.AUTO_CALC] = next.autoTrajectoryCalculation
            prefs[Keys.EXTENDED_GUIDELINES] = next.extendedGuidelines
            prefs[Keys.SPIN_RECS] = next.spinRecommendations
            prefs[Keys.POWER_RECS] = next.powerRecommendations
            prefs[Keys.ALT_TRAJECTORIES] = next.alternativeTrajectories
            prefs[Keys.TRICKSHOT_REC] = next.trickshotRecognition
            prefs[Keys.KICKSHOT_MODE] = next.kickshotMode
            prefs[Keys.EPIC_SHOT_MODE] = next.epicShotMode
            prefs[Keys.NORMAL_SHOTS] = next.normalShots
            prefs[Keys.PANEL_TRANSPARENCY] = next.floatingPanelTransparency.coerceIn(0.35f, 1.0f)
            prefs[Keys.COMPACT_MODE] = next.compactMode
            prefs[Keys.PREFERRED_OBJECTIVE] = next.preferredObjective.name
        }
    }
}
