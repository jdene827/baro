package com.example.baro.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp

// --- C안 (Deep Navy x Violet Gradient x Mint Accent) Design Tokens ---
// 색 토큰은 Color.kt에 정의돼 있고, 여기서는 기존 화면 코드가 쓰던 이름을 그대로 유지한다.
val SurfaceBase = NavyBackground
val SurfaceCard = NavySurface
val SurfaceElevated = NavySurfaceElevated
val AccentCyan = MintAccent
val AccentBlue = VioletPrimary
val AccentSky = VioletDeep
val TextPrimary = TextSoftWhite
val TextSecondary = TextMutedBlue
val BorderStrokeColor = NavyBorder

// 큰 둥근 카드(18~20dp), 한 손으로 누르기 쉬운 큰 버튼(48~52dp)을 위한 형태 토큰
val BentoCornerCard = 20.dp
val BentoCornerButton = 16.dp
val BentoCornerChip = 10.dp
val BentoSpacing = 18.dp
val BentoHalfSpacing = 12.dp

private val BaroCDarkColorScheme = darkColorScheme(
    primary = VioletPrimary,
    onPrimary = TextSoftWhite,
    primaryContainer = NavySurfaceElevated,
    onPrimaryContainer = MintAccent,
    secondary = MintAccent,
    onSecondary = NavyBackground,
    secondaryContainer = NavySurfaceElevated,
    onSecondaryContainer = MintAccent,
    tertiary = VioletDeep,
    onTertiary = TextSoftWhite,
    background = NavyBackground,
    onBackground = TextSoftWhite,
    surface = NavySurface,
    onSurface = TextSoftWhite,
    surfaceVariant = NavySurfaceElevated,
    onSurfaceVariant = TextMutedBlue,
    outline = NavyBorder,
    outlineVariant = NavyBorder,
    error = DangerRed,
    onError = TextSoftWhite,
    surfaceContainer = NavySurface,
    surfaceContainerLow = NavySurface,
    surfaceContainerHigh = NavySurfaceElevated,
    surfaceContainerHighest = NavySurfaceElevated
)

@Composable
fun BaroTheme(
    darkTheme: Boolean = true,
    dynamicColor: Boolean = false,
    content: @Composable () -> Unit
) {
    MaterialTheme(
        colorScheme = BaroCDarkColorScheme,
        typography = Typography,
        content = content
    )
}
