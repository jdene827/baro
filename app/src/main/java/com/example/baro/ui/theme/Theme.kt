package com.example.baro.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

// --- Bento Grid & Modern Dark Design Tokens ---
val SurfaceBase = Color(0xFF090D16)     // Tier 1: Deep rich OLED background
val SurfaceCard = Color(0xFF131B2E)     // Tier 2: Bento card background
val SurfaceElevated = Color(0xFF1E293B) // Tier 3: Elevated dialog / sheet background
val AccentCyan = Color(0xFF00F0FF)      // Cyber Cyan accent
val AccentBlue = Color(0xFF0A84FF)      // System Blue accent
val AccentSky = Color(0xFF38BDF8)       // Sky blue accent
val TextPrimary = Color(0xFFFFFFFF)     // Primary white text
val TextSecondary = Color(0xFF94A3B8)   // Secondary slate text
val BorderStrokeColor = Color(0xFF334155) // Sleek border stroke

val BentoCornerCard = 16.dp
val BentoCornerButton = 12.dp
val BentoCornerChip = 8.dp
val BentoSpacing = 16.dp
val BentoHalfSpacing = 12.dp

private val BentoDarkColorScheme = darkColorScheme(
    primary = AccentCyan,
    secondary = AccentBlue,
    tertiary = AccentSky,
    background = SurfaceBase,
    surface = SurfaceCard,
    onBackground = TextPrimary,
    onSurface = TextPrimary,
    surfaceVariant = SurfaceElevated,
    onSurfaceVariant = TextSecondary,
    outline = BorderStrokeColor
)

@Composable
fun BaroTheme(
    darkTheme: Boolean = true,
    dynamicColor: Boolean = false,
    content: @Composable () -> Unit
) {
    MaterialTheme(
        colorScheme = BentoDarkColorScheme,
        typography = Typography,
        content = content
    )
}
