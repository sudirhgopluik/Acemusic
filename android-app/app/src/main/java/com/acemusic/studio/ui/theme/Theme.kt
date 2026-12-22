package com.acemusic.studio.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

val StudioBg = Color(0xFF0C0E14)
val StudioSurface = Color(0xFF151923)
val StudioSurfaceHigh = Color(0xFF1E2433)
val StudioAmber = Color(0xFFF59E0B)
val StudioAmberBright = Color(0xFFFBBF24)
val StudioCyan = Color(0xFF38BDF8)
val StudioEmerald = Color(0xFF10B981)
val StudioRose = Color(0xFFF43F5E)
val StudioTextPrimary = Color(0xFFF3F4F6)
val StudioTextSecondary = Color(0xFF9CA3AF)
val StudioOutline = Color(0xFF2D3548)

private val AceDarkColorScheme = darkColorScheme(
    primary = StudioAmber,
    onPrimary = Color(0xFF181102),
    primaryContainer = Color(0xFF3D2905),
    onPrimaryContainer = StudioAmberBright,
    secondary = StudioCyan,
    onSecondary = Color(0xFF031926),
    secondaryContainer = Color(0xFF0C2E42),
    onSecondaryContainer = Color(0xFFBAE6FD),
    tertiary = StudioEmerald,
    onTertiary = Color(0xFF022015),
    background = StudioBg,
    onBackground = StudioTextPrimary,
    surface = StudioSurface,
    onSurface = StudioTextPrimary,
    surfaceVariant = StudioSurfaceHigh,
    onSurfaceVariant = StudioTextSecondary,
    outline = StudioOutline,
    error = StudioRose,
    onError = Color.White
)

private val AceTypography = Typography(
    headlineSmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Bold,
        fontSize = 22.sp,
        lineHeight = 28.sp,
        letterSpacing = (-0.3).sp
    ),
    titleMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 16.sp,
        lineHeight = 22.sp
    ),
    bodyMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 14.sp,
        lineHeight = 20.sp
    ),
    labelMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Medium,
        fontSize = 12.sp,
        lineHeight = 16.sp
    )
)

@Composable
fun AceMusicStudioTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = AceDarkColorScheme,
        typography = AceTypography,
        content = content
    )
}
