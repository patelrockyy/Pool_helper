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
            title = "Plato Empirical Cushion Physics (4 Videos Validated)",
            body = """
                Analysis of all 4 Plato Pool recordings (16 shots, 23+ cushion bounces):
                • Vertical 1:2 portrait table (H/W = 1.976–1.984, side pockets on Left/Right rails, ball radius 0.0335).
                • Spin UI presets verified in exact order: [Center=None, Top=100% Top, Bottom=100% Back, Left=100% Left, Right=100% Right].
                • No-spin / Top / Back angle loss shares the same shape: peaks ~-5.5° at 8°, -4.3° at 15°, -3.2° at 45°; Top Spin preserves speed longest (4 bounces), Backspin scrubs fastest.
                • Symmetric Left/Right sidespin: 0° head-on shows ~0 kick; oblique running side kicks +11.2° to +12.0° past ideal (V1_S9 & V3_S1).
                • Multi-bounce check/run persistence: sidespin retains ~90% per bounce and alternates check (46% shift, speed scrub) vs running (100% shift, speed preserve) across 3–4 rails (V4_S2 & V3_S2).
            """.trimIndent(),
            accent = TrajectoryCyan
        )

        HelpSectionCard(
            title = "Optional Future Refinements",
            body = """
                All primary cushion and spin regimes are now calibrated out-of-sample. To refine object-ball follow/draw further, you can optionally record straight-in 9-ball collisions with 100% Top Spin and 100% Backspin.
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
