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
import androidx.compose.ui.graphics.Color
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
            text = "How to Use Plato Pool Helper",
            style = MaterialTheme.typography.headlineSmall
        )

        HelpSectionCard(
            title = "Three Supported Shot Types",
            body = """
                • Normal Shot: Direct cue ball into your selected target ball, driving it cleanly into the pocket.
                • Kickshot: Cue ball rebounds off 1 cushion before hitting your selected target ball into the pocket.
                • Bank Shot: Cue ball hits your selected target ball, which rebounds off 1 cushion into the pocket.
            """.trimIndent()
        )

        HelpSectionCard(
            title = "Manual Ball & Pocket Selection",
            body = """
                • Pick 8-Ball (solids, stripes & black 8-ball separated) or 9-Ball (numbered 1–9) on Home or in Settings.
                • The assistant never auto-selects a target ball for you — tap the colored ball chip on the floating panel that you want to pot.
                • Choose any of the 6 pockets (TL, TR, ML, MR, BL, BR). If your chosen pocket is blocked or impossible, the solver automatically falls back to a valid pocket and alerts you on the panel. If no pocket works, it shows IMPOSSIBLE.
            """.trimIndent(),
            accent = TrajectoryCyan
        )

        HelpSectionCard(
            title = "Five Discrete Full-Strength Spins",
            body = """
                Match the spin button in the floating panel to the spin set on Plato Pool:
                • N — No Spin
                • L — 100% Left Spin
                • R — 100% Right Spin
                • T — 100% Top Spin
                • B — 100% Backspin
            """.trimIndent(),
            accent = CueGold
        )

        HelpSectionCard(
            title = "Floating Panel Controls & Tuning",
            body = """
                • Drag the panel header to reposition it anywhere out of the way.
                • Use S- / S+ to resize the panel and the slider to adjust transparency.
                • Tap Scan to force an immediate re-detection, – to minimize to the AIM puck, or ✕ to close.
                • Cushion angle loss and sidespin kick are pre-calibrated from your 4 Plato Pool recordings (1.00×). You can fine-tune both multipliers in Settings at any time.
            """.trimIndent()
        )
    }
}

@Composable
private fun HelpSectionCard(
    title: String,
    body: String,
    accent: Color? = null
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
