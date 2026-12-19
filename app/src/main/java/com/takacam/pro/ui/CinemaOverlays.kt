package com.takacam.pro.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.takacam.pro.model.FocusTapPoint
import com.takacam.pro.model.FrameGuideMode
import com.takacam.pro.model.GridMode
import com.takacam.pro.model.TelemetrySnapshot
import com.takacam.pro.ui.theme.CinemaColors
import com.takacam.pro.ui.theme.CinemaType
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

/**
 * Feather-light vertical edge scrims for text legibility on full-bleed viewfinder.
 * Zero opaque black bars.
 */
@Composable
fun ViewfinderEdgeScrims(modifier: Modifier = Modifier) {
    Box(modifier = modifier.fillMaxSize()) {
        Box(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                .height(84.dp)
                .background(
                    Brush.verticalGradient(
                        colors = listOf(
                            Color.Black.copy(alpha = 0.22f),
                            Color.Transparent
                        )
                    )
                )
        )
        Box(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .height(92.dp)
                .background(
                    Brush.verticalGradient(
                        colors = listOf(
                            Color.Transparent,
                            Color.Black.copy(alpha = 0.22f)
                        )
                    )
                )
        )
    }
}

@Composable
fun TelemetryBitmapOverlays(
    telemetry: TelemetrySnapshot,
    mirrorHorizontal: Boolean,
    modifier: Modifier = Modifier
) {
    val mirrorMod = if (mirrorHorizontal) {
        modifier.graphicsLayer { scaleX = -1f }
    } else {
        modifier
    }

    Box(modifier = mirrorMod.fillMaxSize()) {
        telemetry.zebraBitmap?.let { bmp ->
            Image(
                bitmap = bmp.asImageBitmap(),
                contentDescription = "Zebra overexposure overlay",
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        }
        telemetry.peakingBitmap?.let { bmp ->
            Image(
                bitmap = bmp.asImageBitmap(),
                contentDescription = "Focus peaking overlay",
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        }
    }
}

/**
 * 100% independent Yellow 4:3 (or 9:16 / 2.39:1) Frame Guide AND Yellow 3x3 Composition Grid.
 * - Yellow Frame: Color(0xEBFFD60A), 1.3.dp stroke + crisp yellow aspect tag.
 * - Yellow 3x3 Grid: Color(0x99FFD60A), 1.dp stroke. ALWAYS drawn when gridMode != OFF,
 *   fitting inside active frame bounds when a frame guide is ON, or full viewfinder when OFF.
 */
@Composable
fun FrameGuideAndGridOverlay(
    frameGuideMode: FrameGuideMode,
    maskOpacity: Float,
    gridMode: GridMode,
    modifier: Modifier = Modifier
) {
    if (frameGuideMode == FrameGuideMode.OFF && gridMode == GridMode.OFF) return

    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        val density = LocalDensity.current
        val maxW = with(density) { maxWidth.toPx() }
        val maxH = with(density) { maxHeight.toPx() }
        if (maxW <= 0f || maxH <= 0f) return@BoxWithConstraints

        val targetAspect = frameGuideMode.aspectRatio

        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            if (w <= 0f || h <= 0f) return@Canvas

            var guideLeft = 0f
            var guideTop = 0f
            var guideW = w
            var guideH = h

            if (targetAspect != null) {
                val screenAspect = w / h
                if (screenAspect > targetAspect) {
                    guideH = h
                    guideW = h * targetAspect
                    guideLeft = (w - guideW) / 2f
                    guideTop = 0f
                } else {
                    guideW = w
                    guideH = w / targetAspect
                    guideLeft = 0f
                    guideTop = (h - guideH) / 2f
                }
            }

            // 1. Frame Guide (4:3, 9:16, 2.39:1)
            if (targetAspect != null) {
                val safeMask = maskOpacity.coerceIn(0f, 0.90f)
                if (safeMask > 0.01f) {
                    val maskColor = Color.Black.copy(alpha = safeMask)
                    if (guideLeft > 1f) {
                        drawRect(maskColor, Offset(0f, 0f), Size(guideLeft, h))
                        drawRect(maskColor, Offset(guideLeft + guideW, 0f), Size(w - (guideLeft + guideW), h))
                    }
                    if (guideTop > 1f) {
                        drawRect(maskColor, Offset(0f, 0f), Size(w, guideTop))
                        drawRect(maskColor, Offset(0f, guideTop + guideH), Size(w, h - (guideTop + guideH)))
                    }
                }

                // Crisp Apple Yellow frame lines
                val yellowFrame = Color(0xEBFFD60A)
                drawRect(
                    color = yellowFrame,
                    topLeft = Offset(guideLeft, guideTop),
                    size = Size(guideW, guideH),
                    style = Stroke(width = 1.3.dp.toPx())
                )
            }

            // 2. Independent Yellow 3x3 Grid (or Crosshair)
            val yellowGrid = Color(0x99FFD60A)
            val gridStroke = 1.dp.toPx()
            when (gridMode) {
                GridMode.THIRDS -> {
                    val x1 = guideLeft + guideW / 3f
                    val x2 = guideLeft + (guideW * 2f) / 3f
                    val y1 = guideTop + guideH / 3f
                    val y2 = guideTop + (guideH * 2f) / 3f
                    drawLine(yellowGrid, Offset(x1, guideTop), Offset(x1, guideTop + guideH), gridStroke)
                    drawLine(yellowGrid, Offset(x2, guideTop), Offset(x2, guideTop + guideH), gridStroke)
                    drawLine(yellowGrid, Offset(guideLeft, y1), Offset(guideLeft + guideW, y1), gridStroke)
                    drawLine(yellowGrid, Offset(guideLeft, y2), Offset(guideLeft + guideW, y2), gridStroke)
                }
                GridMode.CROSSHAIR -> {
                    val cx = guideLeft + guideW / 2f
                    val cy = guideTop + guideH / 2f
                    val r = 16.dp.toPx()
                    drawLine(yellowGrid, Offset(cx - r, cy), Offset(cx + r, cy), 1.2.dp.toPx())
                    drawLine(yellowGrid, Offset(cx, cy - r), Offset(cx, cy + r), 1.2.dp.toPx())
                    drawCircle(yellowGrid, radius = r * 0.5f, center = Offset(cx, cy), style = Stroke(1.dp.toPx()))
                }
                GridMode.OFF -> Unit
            }
        }

        // Crisp yellow frame guide tag positioned cleanly inside top-left corner of the frame
        if (targetAspect != null) {
            val screenAspect = maxW / maxH
            val guideLeft = if (screenAspect > targetAspect) (maxW - maxH * targetAspect) / 2f else 0f
            val guideTop = if (screenAspect > targetAspect) 0f else (maxH - maxW / targetAspect) / 2f
            val guideW = if (screenAspect > targetAspect) maxH * targetAspect else maxW
            if (guideW > 60f) {
                val tagX = (guideLeft + with(density) { 8.dp.toPx() }).roundToInt()
                val tagY = (guideTop + with(density) { if (guideTop < 48f) 56.dp.toPx() else 8.dp.toPx() }).roundToInt()
                Text(
                    text = frameGuideMode.badge,
                    style = CinemaType.MicroBadge.copy(
                        color = Color(0xEBFFD60A),
                        fontSize = 10.sp,
                        shadow = CinemaType.SoftShadow
                    ),
                    modifier = Modifier.offset { IntOffset(tagX, tagY) }
                )
            }
        }
    }
}

/**
 * Minimal Apple Yellow rounded square (48.dp, 6.dp corner radius, center dot) at tap point.
 */
@Composable
fun FocusReticleOverlay(
    tapPoint: FocusTapPoint?,
    modifier: Modifier = Modifier
) {
    var visible by remember(tapPoint?.timestampMs) { mutableStateOf(tapPoint != null) }
    val scale = remember(tapPoint?.timestampMs) { Animatable(1.25f) }

    LaunchedEffect(tapPoint?.timestampMs) {
        if (tapPoint != null) {
            visible = true
            scale.animateTo(1.0f, animationSpec = tween(160))
            delay(1800L)
            visible = false
        }
    }

    if (!visible || tapPoint == null) return

    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        val reticleSizeDp = 48.dp
        val halfPx = with(LocalDensity.current) { (reticleSizeDp / 2).toPx() }
        val pxX = (constraints.maxWidth * tapPoint.xNorm - halfPx).roundToInt()
        val pxY = (constraints.maxHeight * tapPoint.yNorm - halfPx).roundToInt()

        Canvas(
            modifier = Modifier
                .offset { IntOffset(pxX, pxY) }
                .size(reticleSizeDp)
                .graphicsLayer {
                    scaleX = scale.value
                    scaleY = scale.value
                }
        ) {
            val color = CinemaColors.AppleYellow
            val corner = 6.dp.toPx()
            drawRoundRect(
                color = color,
                topLeft = Offset.Zero,
                size = size,
                cornerRadius = CornerRadius(corner, corner),
                style = Stroke(width = 1.6.dp.toPx())
            )
            drawCircle(
                color = color,
                radius = 2.4.dp.toPx(),
                center = center
            )
        }
    }
}

@Composable
fun RecTallyBorder(
    isRecording: Boolean,
    modifier: Modifier = Modifier
) {
    if (!isRecording) return
    val infinite = rememberInfiniteTransition(label = "recTally")
    val pulseAlpha by infinite.animateFloat(
        initialValue = 0.45f,
        targetValue = 0.90f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 750, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "tallyAlpha"
    )
    Box(
        modifier = modifier
            .fillMaxSize()
            .border(width = 2.5.dp, color = CinemaColors.AppleRed.copy(alpha = pulseAlpha))
    )
}
