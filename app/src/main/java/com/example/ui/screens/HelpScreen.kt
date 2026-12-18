package com.example.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.example.ui.theme.CueGold
import com.example.ui.theme.TrajectoryCyan

@Composable
fun HelpScreen(modifier: Modifier = Modifier) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text(
            text = "Plato Pool Rules & Calibration Protocol",
            style = MaterialTheme.typography.headlineSmall
        )

        HelpSectionCard(
            title = "Shot Rule Definitions",
            body = """
                • Normal Shot: Direct cue-ball impact into an object ball, driving the object ball cleanly into one of the six pockets.
                • Kickshot: Cue ball contacts at least 1 cushion before hitting the target colored ball, then pockets it.
                • Epic Shot (3+ Cushions): Cue ball must make at least 3 actual distinct cushion contacts BEFORE touching any colored ball, then hit and pocket the target ball.
                • Trickshots: Supports Bank (target ball rebounds off cushion), Combination (ball A drives ball B), and Kiss (carom deflection) sequences.
            """.trimIndent()
        )

        HelpSectionCard(
            title = "Five Discrete Full-Strength Spins",
            body = """
                Plato Pool Helper models strictly the 5 full-strength spin presets:
                1. No Spin (NONE)
                2. 100% Left Spin (L100)
                3. 100% Right Spin (R100)
                4. 100% Top Spin (T100)
                5. 100% Backspin (B100)
                Partial percentages (20%, 40%, 60%) are intentionally omitted.
            """.trimIndent(),
            accent = CueGold
        )

        HelpSectionCard(
            title = "Plato Empirical Cushion Physics",
            body = """
                Plato cushion rebounds deviate from ideal equal-angle reflection (θ_out = θ_ideal + Δθ), often losing outgoing angle depending on incoming angle, ball speed, cushion orientation, and spin.
                Until you import screen recordings in the Video Calibration Lab, all predictions are marked "Predicted (Model)" using provisional priors—never falsely labeled verified.
            """.trimIndent(),
            accent = TrajectoryCyan
        )

        HelpSectionCard(
            title = "Controlled Recordings Needed to Calibrate",
            body = """
                To reach "Validated vs. Video" status, record and import short Plato Pool clips covering:
                1. 5+ no-spin rail rebounds at shallow (~20°), medium (~45°), and steep (~70°) angles.
                2. Same 45° rebound at low (~30%), medium (~60%), and max (~100%) power.
                3. Perpendicular cushion bounces with 100% Left and 100% Right spin (and confirm spin dial UI direction).
                4. Straight-in object-ball hits with 100% Top and 100% Backspin.
                5. Tag at least 3 separate shots as Holdout Validation to verify out-of-sample error.
            """.trimIndent()
        )
    }
}

@Composable
private fun HelpSectionCard(
    title: String,
    body: String,
    accent: androidx.compose.ui.graphics.Color? = null
) {
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                color = accent ?: MaterialTheme.colorScheme.primary
            )
            Text(
                text = body,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface
            )
        }
    }
}
