package com.example.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

private val DarkColorScheme = darkColorScheme(
    primary = EmeraldFeltBright,
    onPrimary = ObsidianSlate,
    primaryContainer = EmeraldContainer,
    onPrimaryContainer = ChalkIvory,
    secondary = CueGold,
    onSecondary = ObsidianSlate,
    secondaryContainer = CueGoldContainer,
    onSecondaryContainer = ChalkIvory,
    tertiary = TrajectoryCyan,
    onTertiary = ObsidianSlate,
    background = ObsidianSlate,
    onBackground = ChalkIvory,
    surface = SlateSurface,
    onSurface = ChalkIvory,
    surfaceVariant = SlateSurfaceHigh,
    onSurfaceVariant = MutedSlateText,
    outline = SlateOutline,
    error = TrajectoryCoral,
    onError = ObsidianSlate
)

private val LightColorScheme = lightColorScheme(
    primary = EmeraldFelt,
    onPrimary = Color.White,
    primaryContainer = Color(0xFFC4F1DF),
    onPrimaryContainer = Color(0xFF062E20),
    secondary = CueGold,
    onSecondary = ObsidianSlate,
    secondaryContainer = Color(0xFFFAE7C0),
    onSecondaryContainer = Color(0xFF2B1D04),
    tertiary = Color(0xFF0284C7),
    onTertiary = Color.White,
    background = LightBg,
    onBackground = LightOnBg,
    surface = LightSurface,
    onSurface = LightOnBg,
    surfaceVariant = LightSurfaceVar,
    onSurfaceVariant = Color(0xFF42545C),
    outline = Color(0xFFB5C4CC),
    error = Color(0xFFD93855),
    onError = Color.White
)

private val AppShapes = Shapes(
    extraSmall = RoundedCornerShape(6.dp),
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(22.dp),
    extraLarge = RoundedCornerShape(28.dp)
)

@Composable
fun PlatoPoolTheme(
    darkTheme: Boolean = true,
    content: @Composable () -> Unit
) {
    val colorScheme = if (darkTheme) DarkColorScheme else LightColorScheme
    MaterialTheme(
        colorScheme = colorScheme,
        typography = AppTypography,
        shapes = AppShapes,
        content = content
    )
}
