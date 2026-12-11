package com.example.rec120.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.example.rec120.data.AccentStyle

object NdraColors {
    val Background = Color(0xFF262A2F)
    val SurfaceRaised = Color(0xFF2C3137)
    val SurfaceInset = Color(0xFF1F2327)
    val BorderHairline = Color(0x14FFFFFF)
    val ShadowDark = Color(0xB8111316)
    val HighlightLight = Color(0x423A414A)

    val TextPrimary = Color(0xFFF1F3F5)
    val TextSecondary = Color(0xFFADB5BD)
    val TextMuted = Color(0xFF7C848E)

    val EmberPrimary = Color(0xFFE53935)
    val EmberBright = Color(0xFFFF4D4D)
    val EmberVivid = Color(0xFFFF3B30)
    val ReadyGreen = Color(0xFF10B981)
    val WarningAmber = Color(0xFFF59E0B)
}

private val NdraTypography = Typography(
    headlineSmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Bold,
        fontSize = 22.sp,
        letterSpacing = 0.2.sp,
        color = NdraColors.TextPrimary
    ),
    titleMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 16.sp,
        letterSpacing = 0.15.sp,
        color = NdraColors.TextPrimary
    ),
    bodyMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 14.sp,
        color = NdraColors.TextSecondary
    ),
    labelMedium = TextStyle(
        fontFamily = FontFamily.Monospace,
        fontWeight = FontWeight.Medium,
        fontSize = 12.sp,
        color = NdraColors.TextMuted
    )
)

@Composable
fun NdraRecorderTheme(
    accentStyle: AccentStyle = AccentStyle.STUDIO,
    content: @Composable () -> Unit
) {
    val accent = if (accentStyle == AccentStyle.VIVID) NdraColors.EmberVivid else NdraColors.EmberPrimary
    val scheme = darkColorScheme(
        primary = accent,
        onPrimary = Color.White,
        background = NdraColors.Background,
        onBackground = NdraColors.TextPrimary,
        surface = NdraColors.SurfaceRaised,
        onSurface = NdraColors.TextPrimary,
        surfaceVariant = NdraColors.SurfaceInset,
        onSurfaceVariant = NdraColors.TextSecondary,
        error = NdraColors.EmberBright
    )

    MaterialTheme(
        colorScheme = scheme,
        typography = NdraTypography,
        content = content
    )
}
