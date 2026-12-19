package com.takacam.pro.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.takacam.pro.audio.AudioLevelMonitor
import com.takacam.pro.camera.ProCameraController
import com.takacam.pro.model.AudioMeterState
import com.takacam.pro.ui.theme.CinemaColors
import com.takacam.pro.ui.theme.CinemaType
import com.takacam.pro.ui.theme.appleGlass
import kotlin.math.roundToInt

/**
 * Isolated leaf collector for Live Histogram + Battery/Storage telemetry.
 * Prevents 6 Hz histogram updates from recomposing the parent HUD tree.
 */
@Composable
fun LiveBottomLeftTelemetryPill(
    controller: ProCameraController,
    histogramEnabled: Boolean,
    isThreeUseCaseMode: Boolean,
    batteryPercent: Int,
    freeStorageGb: Float,
    compact: Boolean,
    modifier: Modifier = Modifier
) {
    val telemetry by controller.telemetry.collectAsState()
    val hasHistogramData = isThreeUseCaseMode &&
        histogramEnabled &&
        telemetry.timestampMs > 0L
    BottomLeftTelemetryPill(
        histogram = telemetry.histogram,
        histogramEnabled = hasHistogramData,
        batteryPercent = batteryPercent,
        freeStorageGb = freeStorageGb,
        compact = compact,
        modifier = modifier
    )
}

/**
 * Isolated leaf collector for Live Stereo Audio VU Meter.
 * Prevents 15 Hz VU updates from recomposing the parent HUD tree.
 */
@Composable
fun LiveBottomRightAudioPill(
    controller: ProCameraController,
    audioWarning: String? = null,
    compact: Boolean,
    modifier: Modifier = Modifier
) {
    val audioMeter by controller.audioLevelMonitor.meterState.collectAsState()
    BottomRightAudioPill(
        audioMeter = audioMeter,
        audioWarning = audioWarning,
        compact = compact,
        modifier = modifier
    )
}

/**
 * Bottom-Left Floating Apple Glass Telemetry Pill:
 * Crisp borderless white Live 64-bin Luma Histogram + BATT% · FREE GB.
 */
@Composable
fun BottomLeftTelemetryPill(
    histogram: FloatArray,
    histogramEnabled: Boolean,
    batteryPercent: Int,
    freeStorageGb: Float,
    compact: Boolean,
    modifier: Modifier = Modifier
) {
    val battColor = when {
        batteryPercent <= 15 -> CinemaColors.AppleRed
        batteryPercent <= 30 -> CinemaColors.AppleYellow
        else -> Color.White.copy(alpha = 0.90f)
    }
    val freeText = String.format("%.1f GB", freeStorageGb.coerceAtLeast(0f))

    Row(
        modifier = modifier
            .height(32.dp)
            .appleGlass(shape = CircleShape)
            .padding(horizontal = if (compact) 10.dp else 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(if (compact) 7.dp else 9.dp)
    ) {
        if (histogramEnabled) {
            BorderlessLumaHistogram(
                bins = histogram,
                modifier = Modifier
                    .width(if (compact) 52.dp else 68.dp)
                    .height(20.dp)
            )
        }

        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Text(
                text = "$batteryPercent%",
                style = CinemaType.MicroBadge.copy(
                    fontSize = 10.sp,
                    color = battColor
                )
            )
            Text(
                text = "·",
                style = CinemaType.MicroBadge.copy(
                    fontSize = 10.sp,
                    color = Color.White.copy(alpha = 0.45f)
                )
            )
            Text(
                text = freeText,
                style = CinemaType.MicroBadge.copy(
                    fontSize = 10.sp,
                    color = if (freeStorageGb < 2.0f) CinemaColors.AppleRed else Color.White.copy(alpha = 0.88f)
                )
            )
        }
    }
}

/**
 * Bottom-Right Floating Apple Glass Audio VU Pill:
 * Smooth continuous gradient green -> yellow -> red stereo L/R bars + live -XX dB readout.
 */
@Composable
fun BottomRightAudioPill(
    audioMeter: AudioMeterState,
    audioWarning: String? = null,
    compact: Boolean,
    modifier: Modifier = Modifier
) {
    val dbInt = audioMeter.peakDb.roundToInt().coerceIn(-48, 0)
    val dbText = if (dbInt <= -47) "-48 dB" else "${dbInt} dB"
    val warning = audioWarning ?: audioMeter.warningBadge

    Row(
        modifier = modifier
            .height(32.dp)
            .appleGlass(
                shape = CircleShape,
                fillColor = if (warning != null) CinemaColors.AppleRedPill else CinemaColors.GlassFill
            )
            .padding(horizontal = if (compact) 10.dp else 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(7.dp)
    ) {
        if (warning != null) {
            Box(
                modifier = Modifier
                    .clip(CircleShape)
                    .background(CinemaColors.AppleRed)
                    .padding(horizontal = 6.dp, vertical = 2.dp)
            ) {
                Text(
                    text = warning,
                    style = CinemaType.MicroBadge.copy(
                        fontSize = 8.5.sp,
                        color = Color.White
                    )
                )
            }
        } else {
            SmoothStereoVuBars(
                leftDb = audioMeter.leftDb,
                rightDb = audioMeter.rightDb,
                modifier = Modifier
                    .width(if (compact) 62.dp else 82.dp)
                    .height(18.dp)
            )

            Text(
                text = dbText,
                style = CinemaType.MicroBadge.copy(
                    fontSize = 9.5.sp,
                    color = if (audioMeter.isClipped) CinemaColors.AppleRed else Color.White.copy(alpha = 0.86f)
                )
            )
        }
    }
}

@Composable
private fun BorderlessLumaHistogram(
    bins: FloatArray,
    modifier: Modifier = Modifier
) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        if (w <= 0f || h <= 0f || bins.isEmpty()) return@Canvas

        val count = bins.size
        val stepX = w / (count - 1).coerceAtLeast(1).toFloat()

        val fillPath = Path().apply {
            moveTo(0f, h)
            for (i in 0 until count) {
                val x = i * stepX
                val y = h - (bins[i].coerceIn(0f, 1f) * (h - 1.5f))
                lineTo(x, y)
            }
            lineTo(w, h)
            close()
        }
        drawPath(
            path = fillPath,
            color = Color.White.copy(alpha = 0.28f)
        )

        val strokePath = Path().apply {
            for (i in 0 until count) {
                val x = i * stepX
                val y = h - (bins[i].coerceIn(0f, 1f) * (h - 1.5f))
                if (i == 0) moveTo(x, y) else lineTo(x, y)
            }
        }
        drawPath(
            path = strokePath,
            color = Color.White.copy(alpha = 0.92f),
            style = Stroke(width = 1.dp.toPx())
        )
    }
}

@Composable
private fun SmoothStereoVuBars(
    leftDb: Float,
    rightDb: Float,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(3.dp)
    ) {
        SmoothVuRow(label = "L", db = leftDb, modifier = Modifier.weight(1f))
        SmoothVuRow(label = "R", db = rightDb, modifier = Modifier.weight(1f))
    }
}

@Composable
private fun SmoothVuRow(
    label: String,
    db: Float,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Text(
            text = label,
            style = CinemaType.MicroBadge.copy(
                fontSize = 7.5.sp,
                color = Color.White.copy(alpha = 0.65f)
            ),
            modifier = Modifier.width(7.dp)
        )

        Canvas(
            modifier = Modifier
                .weight(1f)
                .fillMaxHeight()
        ) {
            val w = size.width
            val h = size.height
            if (w <= 0f || h <= 0f) return@Canvas
            val radius = CornerRadius(h / 2f, h / 2f)

            // Subtle glass track background
            drawRoundRect(
                color = Color.White.copy(alpha = 0.16f),
                topLeft = Offset.Zero,
                size = Size(w, h),
                cornerRadius = radius
            )

            val norm = ((db - AudioLevelMonitor.MIN_DB) /
                (AudioLevelMonitor.MAX_DB - AudioLevelMonitor.MIN_DB))
                .coerceIn(0f, 1f)

            val activeW = (norm * w).coerceIn(0f, w)
            if (activeW > 0.5f) {
                val gradient = Brush.horizontalGradient(
                    colorStops = arrayOf(
                        0.0f to CinemaColors.AppleGreen,
                        0.68f to CinemaColors.AppleGreen,
                        0.84f to CinemaColors.AppleYellow,
                        1.0f to CinemaColors.AppleRed
                    ),
                    startX = 0f,
                    endX = w
                )
                clipRect(left = 0f, top = 0f, right = activeW, bottom = h) {
                    drawRoundRect(
                        brush = gradient,
                        topLeft = Offset.Zero,
                        size = Size(w, h),
                        cornerRadius = radius
                    )
                }
            }
        }
    }
}
