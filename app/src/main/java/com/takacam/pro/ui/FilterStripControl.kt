package com.takacam.pro.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.takacam.pro.camera.ColorProfile
import com.takacam.pro.camera.ColorProfileEngine
import com.takacam.pro.ui.theme.CinemaColors
import com.takacam.pro.ui.theme.CinemaType
import com.takacam.pro.ui.theme.appleGlass

/**
 * Transparent Floating 8-Filter & T-LOG Picker Strip (ZERO dark box background).
 * Displays all 8 Hardware ISP profiles with miniature curve previews & graded swatches.
 */
@Composable
fun FilterStripControl(
    activeProfile: ColorProfile,
    supportsTonemapCurve: Boolean,
    onSelectProfile: (ColorProfile) -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 4.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        // Transparent header line with active look info + glass close pill
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = activeProfile.shortName,
                    style = CinemaType.HudLabel.copy(
                        color = CinemaColors.AppleYellow,
                        fontSize = 10.5.sp
                    )
                )
                Text(
                    text = "${activeProfile.displayName} · ${activeProfile.subtitle}",
                    style = CinemaType.HudSubValue.copy(
                        color = Color.White.copy(alpha = 0.88f),
                        fontSize = 11.sp
                    )
                )
                if (!supportsTonemapCurve && activeProfile != ColorProfile.STD && activeProfile != ColorProfile.MONO) {
                    Text(
                        text = "(ISP curve limited)",
                        style = CinemaType.HudSubValue.copy(
                            color = CinemaColors.AppleYellow.copy(alpha = 0.8f),
                            fontSize = 9.5.sp
                        )
                    )
                }
            }

            Box(
                modifier = Modifier
                    .size(26.dp)
                    .appleGlass(shape = CircleShape)
                    .clickable(onClick = onClose),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Default.Close,
                    contentDescription = "Close filters",
                    tint = Color.White.copy(alpha = 0.88f),
                    modifier = Modifier.size(14.dp)
                )
            }
        }

        // Scrollable row of 8 graded cinema look chips
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            ColorProfile.entries.forEach { profile ->
                FilterLookChip(
                    profile = profile,
                    selected = profile == activeProfile,
                    onClick = { onSelectProfile(profile) }
                )
            }
        }
    }
}

@Composable
private fun FilterLookChip(
    profile: ColorProfile,
    selected: Boolean,
    onClick: () -> Unit
) {
    val curve = remember(profile) {
        ColorProfileEngine.buildCurveData(profile, maxCurvePoints = 16)
    }
    val shape = RoundedCornerShape(12.dp)
    val borderColor = if (selected) CinemaColors.AppleYellow else Color.White.copy(alpha = 0.24f)
    val borderWidth = if (selected) 1.8.dp else 0.75.dp

    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp),
        modifier = Modifier.clickable(onClick = onClick)
    ) {
        Box(
            modifier = Modifier
                .size(width = 58.dp, height = 40.dp)
                .clip(shape)
                .background(
                    Brush.linearGradient(
                        colors = listOf(
                            Color(profile.chipPrimaryArgb),
                            Color(profile.chipSecondaryArgb),
                            Color(profile.chipAccentArgb)
                        )
                    )
                )
                .border(borderWidth, borderColor, shape)
                .padding(5.dp)
        ) {
            // Subtle miniature tone-curve preview overlay
            Canvas(modifier = Modifier.fillMaxSize()) {
                val w = size.width
                val h = size.height
                if (curve == null) {
                    // Identity linear reference for STD
                    val path = Path().apply {
                        moveTo(0f, h)
                        lineTo(w, 0f)
                    }
                    drawPath(
                        path = path,
                        color = Color.White.copy(alpha = 0.78f),
                        style = Stroke(width = 1.4.dp.toPx())
                    )
                } else {
                    val count = curve.pointCount
                    val path = Path().apply {
                        for (i in 0 until count) {
                            val x = curve.green[i * 2] * w
                            val y = h - (curve.green[i * 2 + 1] * h)
                            if (i == 0) moveTo(x, y) else lineTo(x, y)
                        }
                    }
                    drawPath(
                        path = path,
                        color = Color.White.copy(alpha = 0.85f),
                        style = Stroke(width = 1.5.dp.toPx())
                    )
                }
            }
        }

        Text(
            text = profile.shortName,
            style = CinemaType.MicroBadge.copy(
                fontSize = 9.5.sp,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                color = if (selected) CinemaColors.AppleYellow else Color.White.copy(alpha = 0.82f),
                shadow = CinemaType.SoftShadow
            )
        )
    }
}
