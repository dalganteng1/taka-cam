package com.takacam.pro.ui.theme

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

object CinemaColors {
    val Obsidian = Color(0xFF000000)
    val ModalBackdrop = Color(0xCC090A0D)
    val ModalSurface = Color(0xEB15161B)
    val PanelSurface = Color(0xFF1C1D24)
    val PanelElevated = Color(0xFF262830)
    val Hairline = Color(0x2EFFFFFF)
    val HairlineStrong = Color(0x47FFFFFF)

    // Apple Liquid Glass palette
    val GlassFill = Color(0x38121216)
    val GlassFillStrong = Color(0x66121216)
    val GlassSheenTop = Color(0x1AFFFFFF) // White 10%
    val GlassBorderTop = Color(0x42FFFFFF) // White 26%
    val GlassBorderBottom = Color(0x14FFFFFF) // White 8%

    val AppleYellow = Color(0xFFFFD60A)
    val AppleYellowDim = Color(0x33FFD60A)
    val AppleRed = Color(0xFFFF3B30)
    val AppleRedPill = Color(0xD9FF3B30)
    val AppleGreen = Color(0xFF30D158)
    val CyanAccent = Color(0xFF64D2FF)

    val TextPrimary = Color(0xFFFFFFFF)
    val TextSecondary = Color(0xA6FFFFFF) // 65% white
    val TextMuted = Color(0x66FFFFFF) // 40% white

    // Compatibility aliases
    val BlackmagicGold = AppleYellow
    val SignalRed = AppleRed
    val CfrGreen = AppleGreen
    val VuYellow = AppleYellow
}

val GlassBorderBrush = Brush.verticalGradient(
    colors = listOf(
        CinemaColors.GlassBorderTop,
        CinemaColors.GlassBorderBottom
    )
)

val GlassSheenBrush = Brush.verticalGradient(
    colors = listOf(
        CinemaColors.GlassSheenTop,
        Color.Transparent
    )
)

val YellowGlassBorderBrush = Brush.verticalGradient(
    colors = listOf(
        CinemaColors.AppleYellow.copy(alpha = 0.72f),
        CinemaColors.AppleYellow.copy(alpha = 0.22f)
    )
)

fun Modifier.appleGlass(
    shape: Shape = CircleShape,
    fillColor: Color = CinemaColors.GlassFill,
    borderBrush: Brush = GlassBorderBrush
): Modifier = this
    .clip(shape)
    .background(fillColor)
    .background(GlassSheenBrush)
    .border(width = 0.75.dp, brush = borderBrush, shape = shape)

object CinemaType {
    val SoftShadow = Shadow(
        color = Color(0xA6000000),
        offset = Offset(0f, 1.5f),
        blurRadius = 4f
    )

    val HudLabel = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 9.sp,
        letterSpacing = 0.7.sp,
        color = CinemaColors.TextSecondary,
        shadow = SoftShadow
    )

    val HudValue = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 12.5.sp,
        letterSpacing = 0.1.sp,
        fontFeatureSettings = "tnum",
        color = CinemaColors.TextPrimary,
        shadow = SoftShadow
    )

    val HudSubValue = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Medium,
        fontSize = 10.sp,
        fontFeatureSettings = "tnum",
        color = CinemaColors.TextSecondary,
        shadow = SoftShadow
    )

    val Timecode = TextStyle(
        fontFamily = FontFamily.Monospace,
        fontWeight = FontWeight.SemiBold,
        fontSize = 13.5.sp,
        letterSpacing = 0.6.sp,
        fontFeatureSettings = "tnum",
        color = CinemaColors.TextPrimary
    )

    val MicroBadge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 9.5.sp,
        letterSpacing = 0.4.sp,
        fontFeatureSettings = "tnum",
        color = CinemaColors.TextPrimary
    )
}

private val CinemaDarkScheme = darkColorScheme(
    primary = CinemaColors.AppleYellow,
    onPrimary = Color.Black,
    secondary = CinemaColors.AppleRed,
    onSecondary = Color.White,
    background = CinemaColors.Obsidian,
    onBackground = CinemaColors.TextPrimary,
    surface = CinemaColors.PanelSurface,
    onSurface = CinemaColors.TextPrimary,
    surfaceVariant = CinemaColors.PanelElevated,
    onSurfaceVariant = CinemaColors.TextSecondary,
    outline = CinemaColors.Hairline
)

@Composable
fun TakaCamTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = CinemaDarkScheme,
        typography = Typography(),
        content = content
    )
}
