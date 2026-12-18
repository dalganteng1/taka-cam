package com.takacam.pro.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.takacam.pro.ui.theme.CinemaColors
import com.takacam.pro.ui.theme.CinemaType
import com.takacam.pro.ui.theme.appleGlass

@Composable
fun PermissionGateScreen(
    hasCameraPermission: Boolean,
    hasAudioPermission: Boolean,
    permanentlyDenied: Boolean,
    onRequestPermissions: () -> Unit,
    onOpenAppSettings: () -> Unit
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
            .padding(24.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(
            modifier = Modifier
                .widthIn(max = 420.dp)
                .appleGlass(shape = RoundedCornerShape(28.dp), fillColor = CinemaColors.ModalSurface)
                .padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(56.dp)
                    .clip(CircleShape)
                    .background(Color.Transparent)
                    .border(3.dp, Color.White, CircleShape),
                contentAlignment = Alignment.Center
            ) {
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(CircleShape)
                        .background(CinemaColors.AppleRed)
                )
            }

            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    text = "Taka Cam",
                    style = CinemaType.Timecode.copy(
                        fontSize = 22.sp,
                        fontWeight = FontWeight.Bold,
                        color = CinemaColors.AppleYellow,
                        letterSpacing = 1.5.sp
                    )
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = "PRO CINEMA CAMERA  ·  100% OFFLINE",
                    style = CinemaType.HudLabel.copy(letterSpacing = 1.2.sp)
                )
            }

            Text(
                text = "Taka Cam requires Camera and Microphone access for locked-CFR cinema video, Hardware ISP T-LOG profiles, stepless manual exposure, and live stereo audio metering. Zero internet permissions are included.",
                style = CinemaType.HudSubValue.copy(
                    fontSize = 12.sp,
                    lineHeight = 18.sp,
                    color = CinemaColors.TextSecondary
                ),
                textAlign = TextAlign.Center
            )

            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                PermissionStatusRow(
                    icon = { Icon(Icons.Default.Videocam, null, tint = CinemaColors.AppleYellow, modifier = Modifier.size(18.dp)) },
                    title = "Camera Sensor (Camera2 & ISP)",
                    granted = hasCameraPermission
                )
                PermissionStatusRow(
                    icon = { Icon(Icons.Default.Mic, null, tint = CinemaColors.AppleYellow, modifier = Modifier.size(18.dp)) },
                    title = "Microphone & Live VU Meter",
                    granted = hasAudioPermission
                )
            }

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(CircleShape)
                    .background(CinemaColors.AppleYellow)
                    .clickable {
                        if (permanentlyDenied) onOpenAppSettings() else onRequestPermissions()
                    }
                    .padding(vertical = 13.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = if (permanentlyDenied) "OPEN SYSTEM PERMISSIONS" else "ENABLE CAMERA & MIC",
                    style = CinemaType.HudValue.copy(
                        color = Color.Black,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 0.8.sp,
                        shadow = null
                    )
                )
            }
        }
    }
}

@Composable
private fun PermissionStatusRow(
    icon: @Composable () -> Unit,
    title: String,
    granted: Boolean
) {
    val shape = RoundedCornerShape(14.dp)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(Color.White.copy(alpha = 0.06f))
            .border(0.75.dp, CinemaColors.Hairline, shape)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            icon()
            Text(text = title, style = CinemaType.HudValue.copy(fontSize = 12.sp))
        }
        Text(
            text = if (granted) "GRANTED" else "REQUIRED",
            style = CinemaType.MicroBadge.copy(
                color = if (granted) CinemaColors.AppleGreen else CinemaColors.AppleYellow
            )
        )
    }
}
