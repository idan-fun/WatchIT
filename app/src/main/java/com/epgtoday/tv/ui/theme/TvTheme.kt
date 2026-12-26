package com.epgtoday.tv.ui.theme

import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Typography
import androidx.tv.material3.darkColorScheme

object TvPalette {
    val Canvas = Color(0xFF0A0F1A)
    val Surface = Color(0xFF121A2B)
    val SurfaceElevated = Color(0xFF1B263D)
    val SurfaceHighlight = Color(0xFF243352)
    val Accent = Color(0xFF38BDF8)
    val AccentDark = Color(0xFF0284C7)
    val Gold = Color(0xFFF59E0B)
    val LiveGreen = Color(0xFF22C55E)
    val DangerRed = Color(0xFFEF4444)
    val TextPrimary = Color(0xFFF8FAFC)
    val TextSecondary = Color(0xFFCBD5E1)
    val TextMuted = Color(0xFF94A3B8)
    val BorderSubtle = Color(0xFF2B3B59)
}

@OptIn(ExperimentalTvMaterial3Api::class)
private val EpgDarkColorScheme = darkColorScheme(
    primary = TvPalette.Accent,
    onPrimary = Color(0xFF031525),
    primaryContainer = TvPalette.AccentDark,
    onPrimaryContainer = TvPalette.TextPrimary,
    secondary = TvPalette.Gold,
    onSecondary = Color(0xFF1F1300),
    background = TvPalette.Canvas,
    onBackground = TvPalette.TextPrimary,
    surface = TvPalette.Surface,
    onSurface = TvPalette.TextPrimary,
    surfaceVariant = TvPalette.SurfaceElevated,
    onSurfaceVariant = TvPalette.TextSecondary,
    error = TvPalette.DangerRed,
    onError = Color.White
)

@OptIn(ExperimentalTvMaterial3Api::class)
private val EpgTvTypography = Typography(
    displaySmall = TextStyle(
        fontWeight = FontWeight.Bold,
        fontSize = 34.sp,
        lineHeight = 40.sp,
        color = TvPalette.TextPrimary
    ),
    headlineMedium = TextStyle(
        fontWeight = FontWeight.Bold,
        fontSize = 26.sp,
        lineHeight = 32.sp,
        color = TvPalette.TextPrimary
    ),
    headlineSmall = TextStyle(
        fontWeight = FontWeight.SemiBold,
        fontSize = 21.sp,
        lineHeight = 26.sp,
        color = TvPalette.TextPrimary
    ),
    titleMedium = TextStyle(
        fontWeight = FontWeight.SemiBold,
        fontSize = 17.sp,
        lineHeight = 22.sp,
        color = TvPalette.TextPrimary
    ),
    bodyMedium = TextStyle(
        fontWeight = FontWeight.Normal,
        fontSize = 14.sp,
        lineHeight = 20.sp,
        color = TvPalette.TextSecondary
    ),
    labelMedium = TextStyle(
        fontWeight = FontWeight.Medium,
        fontSize = 12.sp,
        lineHeight = 16.sp,
        color = TvPalette.TextSecondary
    )
)

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
fun EpgTvTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = EpgDarkColorScheme,
        typography = EpgTvTypography,
        content = content
    )
}
