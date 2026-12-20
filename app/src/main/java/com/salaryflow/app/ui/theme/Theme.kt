package com.salaryflow.app.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

// 经典红蓝配色，深蓝底与高对比文字
val WebRed = Color(0xFFFF6377)
val SuitRed = Color(0xFFD51A39)
val Cyan = Color(0xFF79C3FF)
val Blue = Color(0xFF327AFF)
val BgBlack = Color(0xFF060E23)
val SurfaceDark = Color(0xFF101E3C)
val SurfaceCard = Color(0xFF1A315C)
val TextPrimary = Color(0xFFF3F7FF)
val TextSecondary = Color(0xFFADC2E2)
val Danger = Color(0xFFFF9BA6)
val Amber = Color(0xFFFFC24B)

private val ColorScheme = darkColorScheme(
    primary = WebRed,
    onPrimary = Color.Black,
    primaryContainer = SuitRed,
    onPrimaryContainer = Color.White,
    secondaryContainer = Color(0xFF174FA8),
    onSecondaryContainer = Color.White,
    outline = Color(0xFF6787B5),
    surfaceContainer = SurfaceDark,
    surfaceContainerHigh = SurfaceCard,
    surfaceContainerHighest = Color(0xFF213E6B),
    secondary = Cyan,
    onSecondary = Color.Black,
    tertiary = Blue,
    background = BgBlack,
    onBackground = TextPrimary,
    surface = SurfaceDark,
    onSurface = TextPrimary,
    surfaceVariant = SurfaceCard,
    onSurfaceVariant = TextSecondary,
    error = Danger,
)

private val AppTypography = Typography(
    displayLarge = TextStyle(fontSize = 52.sp, fontWeight = FontWeight.Bold, color = WebRed),
    displayMedium = TextStyle(fontSize = 40.sp, fontWeight = FontWeight.Bold, color = WebRed),
    headlineMedium = TextStyle(fontSize = 26.sp, fontWeight = FontWeight.SemiBold, color = TextPrimary),
    titleMedium = TextStyle(fontSize = 17.sp, fontWeight = FontWeight.SemiBold, color = TextPrimary),
    bodyMedium = TextStyle(fontSize = 14.sp, color = TextPrimary),
    bodySmall = TextStyle(fontSize = 12.sp, color = TextSecondary),
    labelSmall = TextStyle(fontSize = 11.sp, color = TextSecondary),
)

@Composable
fun SalaryFlowTheme(content: @Composable () -> Unit) {
    // 本应用默认深蓝底色，浅色系统主题下仍保持深色以保证可读性
    MaterialTheme(colorScheme = ColorScheme, typography = AppTypography, content = content)
}
