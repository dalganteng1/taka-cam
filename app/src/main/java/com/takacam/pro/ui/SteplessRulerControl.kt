package com.takacam.pro.ui

import android.graphics.Paint
import android.graphics.Typeface
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.takacam.pro.camera.ColorTemperatureMath
import com.takacam.pro.camera.ZoomMath
import com.takacam.pro.model.CameraHudState
import com.takacam.pro.model.ProCameraSettings
import com.takacam.pro.model.ScrubDrawerTab
import com.takacam.pro.model.TargetFps
import com.takacam.pro.ui.theme.CinemaColors
import com.takacam.pro.ui.theme.CinemaType
import com.takacam.pro.ui.theme.YellowGlassBorderBrush
import com.takacam.pro.ui.theme.appleGlass
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.roundToInt
import kotlin.math.roundToLong

private data class RulerLandmark(
    val norm: Float,
    val label: String
)

/**
 * 100% Transparent Floating Apple Stepless Continuous Free-Drag Ruler.
 * - ZERO dark card / box background — floats transparently over live viewfinder!
 * - Pixel-by-pixel continuous normalized float [0f..1f] with ZERO forced snapping.
 * - Logarithmic interpolation for Shutter Speed (CFR-safe) and ISO.
 * - Continuous 10K White Balance + stepless Tint (-50..+50).
 * - Continuous Manual Focus diopters (0..minFocusDistance).
 */
@Composable
fun SteplessRulerControl(
    tab: ScrubDrawerTab,
    hudState: CameraHudState,
    settings: ProCameraSettings,
    onSelectFps: (TargetFps) -> Unit,
    onSetExposureAuto: (Boolean) -> Unit,
    onSetShutterNs: (Long, Boolean) -> Unit,
    onSetIso: (Int, Boolean) -> Unit,
    onSetWbAuto: (Boolean) -> Unit,
    onSetWb: (Int, Int, Boolean) -> Unit,
    onSetManualFocusEnabled: (Boolean) -> Unit,
    onSetFocusDiopter: (Float, Boolean) -> Unit,
    onSetZoomRatio: (Float) -> Unit,
    onResetZoom: () -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier
) {
    val caps = hudState.capabilities
    val targetFps = settings.targetFps.fps

    // Compute CFR-safe shutter range
    val shutterMaxNs = ColorTemperatureMath.clampShutterNsForFps(
        requestedNs = caps.shutterMaxNs,
        targetFps = targetFps,
        hardwareMinNs = caps.shutterMinNs,
        hardwareMaxNs = caps.shutterMaxNs
    )
    val shutterMinNs = caps.shutterMinNs.coerceAtMost(shutterMaxNs)
    val isoMin = caps.isoMin.coerceAtLeast(25)
    val isoMax = caps.isoMax.coerceAtLeast(isoMin + 1)
    val maxDiopter = caps.minFocusDistance.coerceAtLeast(0f)
    val zoomMin = caps.minZoomRatio.coerceAtLeast(0.5f)
    val zoomMax = ZoomMath.effectiveMaxZoom(zoomMin, caps.maxZoomRatio)

    // Logarithmic helpers
    fun shutterToNorm(ns: Long): Float {
        val clamped = ns.coerceIn(shutterMinNs, shutterMaxNs).toDouble()
        val lnSlow = ln(shutterMaxNs.toDouble().coerceAtLeast(1.0))
        val lnFast = ln(shutterMinNs.toDouble().coerceAtLeast(1.0))
        if (abs(lnFast - lnSlow) < 1e-6) return 0.5f
        // Left (0f) = slower shutter (1/30), Right (1f) = faster shutter (1/1000+)
        return ((ln(clamped) - lnSlow) / (lnFast - lnSlow)).toFloat().coerceIn(0f, 1f)
    }

    fun normToShutterNs(t: Float): Long {
        val lnSlow = ln(shutterMaxNs.toDouble().coerceAtLeast(1.0))
        val lnFast = ln(shutterMinNs.toDouble().coerceAtLeast(1.0))
        val ns = exp(lnSlow + t.coerceIn(0f, 1f) * (lnFast - lnSlow)).roundToLong()
        return ns.coerceIn(shutterMinNs, shutterMaxNs)
    }

    fun isoToNorm(iso: Int): Float {
        val clamped = iso.coerceIn(isoMin, isoMax).toDouble()
        val lnMin = ln(isoMin.toDouble())
        val lnMax = ln(isoMax.toDouble())
        if (abs(lnMax - lnMin) < 1e-6) return 0.5f
        return ((ln(clamped) - lnMin) / (lnMax - lnMin)).toFloat().coerceIn(0f, 1f)
    }

    fun normToIso(t: Float): Int {
        val lnMin = ln(isoMin.toDouble())
        val lnMax = ln(isoMax.toDouble())
        return exp(lnMin + t.coerceIn(0f, 1f) * (lnMax - lnMin)).roundToInt().coerceIn(isoMin, isoMax)
    }

    fun kelvinToNorm(k: Int): Float =
        ((k - ColorTemperatureMath.MIN_KELVIN).toFloat() /
            (ColorTemperatureMath.MAX_KELVIN - ColorTemperatureMath.MIN_KELVIN).toFloat())
            .coerceIn(0f, 1f)

    fun normToKelvin(t: Float): Int {
        val raw = ColorTemperatureMath.MIN_KELVIN +
            t.coerceIn(0f, 1f) * (ColorTemperatureMath.MAX_KELVIN - ColorTemperatureMath.MIN_KELVIN)
        return ((raw / 10f).roundToInt() * 10)
            .coerceIn(ColorTemperatureMath.MIN_KELVIN, ColorTemperatureMath.MAX_KELVIN)
    }

    fun focusToNorm(diopter: Float): Float =
        if (maxDiopter <= 0f) 0f else (diopter / maxDiopter).coerceIn(0f, 1f)

    fun normToFocus(t: Float): Float =
        (t.coerceIn(0f, 1f) * maxDiopter).coerceIn(0f, maxDiopter)

    // External normalized value derived from live/manual state
    val externalNorm: Float = when (tab) {
        ScrubDrawerTab.SHUTTER -> {
            val activeNs = if (hudState.isManualExposure) hudState.manualShutterNs else hudState.liveShutterNs
            shutterToNorm(activeNs)
        }
        ScrubDrawerTab.ISO -> {
            val activeIso = if (hudState.isManualExposure) hudState.manualIso else hudState.liveIso
            isoToNorm(activeIso)
        }
        ScrubDrawerTab.WB -> kelvinToNorm(hudState.manualKelvin)
        ScrubDrawerTab.FOCUS -> focusToNorm(hudState.manualFocusDiopter)
        ScrubDrawerTab.ZOOM -> ZoomMath.tFromZoom(hudState.currentZoomRatio, zoomMin, zoomMax)
        ScrubDrawerTab.FPS -> 0.5f
    }

    var isDragging by remember(tab) { mutableStateOf(false) }
    var localNorm by remember(tab) { mutableFloatStateOf(externalNorm) }

    // Keep localNorm synced with live camera state whenever user is NOT actively dragging
    LaunchedEffect(externalNorm, isDragging, tab) {
        if (!isDragging) {
            localNorm = externalNorm
        }
    }

    // Build readout text
    val readoutTitle: String
    val readoutValue: String
    val readoutSub: String?
    val isAutoActive: Boolean

    when (tab) {
        ScrubDrawerTab.FPS -> {
            readoutTitle = "FPS"
            readoutValue = "${settings.targetFps.fps}"
            readoutSub = if (caps.isTrueCfr) "CFR LOCKED" else "${caps.activeFpsRange}"
            isAutoActive = false
        }
        ScrubDrawerTab.SHUTTER -> {
            val ns = if (isDragging) normToShutterNs(localNorm)
            else if (hudState.isManualExposure) hudState.manualShutterNs
            else hudState.liveShutterNs
            readoutTitle = "SHUTTER"
            readoutValue = ColorTemperatureMath.formatShutterFraction(ns)
            readoutSub = ColorTemperatureMath.formatShutterAngle(ns, targetFps)
            isAutoActive = !hudState.isManualExposure
        }
        ScrubDrawerTab.ISO -> {
            val iso = if (isDragging) normToIso(localNorm)
            else if (hudState.isManualExposure) hudState.manualIso
            else hudState.liveIso
            readoutTitle = "ISO"
            readoutValue = "$iso"
            readoutSub = if (hudState.isManualExposure) "MAN" else "AUTO"
            isAutoActive = !hudState.isManualExposure
        }
        ScrubDrawerTab.WB -> {
            val k = if (isDragging) normToKelvin(localNorm) else hudState.manualKelvin
            readoutTitle = "WB"
            readoutValue = if (hudState.isManualWb || isDragging) "${k}K" else "AUTO"
            readoutSub = if (hudState.isManualWb || isDragging) ColorTemperatureMath.formatTint(hudState.manualTint) else null
            isAutoActive = !hudState.isManualWb
        }
        ScrubDrawerTab.FOCUS -> {
            val d = if (isDragging) normToFocus(localNorm) else hudState.manualFocusDiopter
            readoutTitle = "FOCUS"
            readoutValue = if (!hudState.isManualFocus && !isDragging) {
                "AF"
            } else if (d < 0.08f) {
                "∞"
            } else {
                String.format("%.2f D", d)
            }
            readoutSub = if (hudState.isManualFocus || isDragging) {
                if (d < 0.08f) "INFINITY" else String.format("%.2fm", 1f / d.coerceAtLeast(0.1f))
            } else "CONTINUOUS"
            isAutoActive = !hudState.isManualFocus
        }
        ScrubDrawerTab.ZOOM -> {
            val z = if (isDragging) {
                ZoomMath.zoomFromT(localNorm, zoomMin, zoomMax)
            } else {
                hudState.currentZoomRatio.coerceIn(zoomMin, zoomMax)
            }
            readoutTitle = "ZOOM"
            readoutValue = ZoomMath.formatZoomLabel(z)
            readoutSub = "${ZoomMath.formatZoomBadgeLabel(zoomMin)}–${ZoomMath.formatZoomBadgeLabel(zoomMax)}"
            isAutoActive = !ZoomMath.isZoomedAwayFromDefault(z)
        }
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 4.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        // Top transparent floating readout + AUTO & Close glass pills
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
                    text = readoutTitle,
                    style = CinemaType.HudLabel.copy(
                        color = CinemaColors.AppleYellow,
                        fontSize = 10.sp
                    )
                )
                Text(
                    text = readoutValue,
                    style = CinemaType.HudValue.copy(
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold,
                        color = Color.White
                    )
                )
                if (!readoutSub.isNullOrBlank()) {
                    Text(
                        text = readoutSub,
                        style = CinemaType.HudSubValue.copy(
                            fontSize = 11.sp,
                            color = Color.White.copy(alpha = 0.78f)
                        )
                    )
                }
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                if (tab != ScrubDrawerTab.FPS) {
                    Box(
                        modifier = Modifier
                            .appleGlass(
                                shape = CircleShape,
                                borderBrush = if (isAutoActive) YellowGlassBorderBrush else com.takacam.pro.ui.theme.GlassBorderBrush
                            )
                            .clickable {
                                when (tab) {
                                    ScrubDrawerTab.SHUTTER, ScrubDrawerTab.ISO -> onSetExposureAuto(!isAutoActive)
                                    ScrubDrawerTab.WB -> onSetWbAuto(!isAutoActive)
                                    ScrubDrawerTab.FOCUS -> onSetManualFocusEnabled(isAutoActive)
                                    ScrubDrawerTab.ZOOM -> {
                                        val resetTarget = ZoomMath.clampResetZoom(zoomMin, zoomMax)
                                        localNorm = ZoomMath.tFromZoom(resetTarget, zoomMin, zoomMax)
                                        onResetZoom()
                                    }
                                    ScrubDrawerTab.FPS -> Unit
                                }
                            }
                            .padding(horizontal = 10.dp, vertical = 4.dp)
                    ) {
                        Text(
                            text = when (tab) {
                                ScrubDrawerTab.FOCUS -> "AF"
                                ScrubDrawerTab.ZOOM -> "1×"
                                else -> "AUTO"
                            },
                            style = CinemaType.MicroBadge.copy(
                                fontSize = 9.5.sp,
                                color = if (isAutoActive) CinemaColors.AppleYellow else Color.White.copy(alpha = 0.78f)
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
                        contentDescription = "Close ruler",
                        tint = Color.White.copy(alpha = 0.88f),
                        modifier = Modifier.size(14.dp)
                    )
                }
            }
        }

        // Body: FPS Glass Pills OR 100% Stepless Transparent Tick Ruler
        when (tab) {
            ScrubDrawerTab.FPS -> {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally)
                ) {
                    TargetFps.entries.forEach { option ->
                        val supportedRange = ColorTemperatureMath.selectBestFpsRange(
                            caps.availableFpsRanges,
                            option.fps
                        )
                        val exactCfr = supportedRange.isConstant && supportedRange.max == option.fps
                        val selected = settings.targetFps == option
                        Box(
                            modifier = Modifier
                                .appleGlass(
                                    shape = CircleShape,
                                    borderBrush = if (selected) YellowGlassBorderBrush else com.takacam.pro.ui.theme.GlassBorderBrush
                                )
                                .clickable(enabled = !hudState.isRecording) { onSelectFps(option) }
                                .padding(horizontal = 14.dp, vertical = 7.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(5.dp)
                            ) {
                                Text(
                                    text = "${option.fps}",
                                    style = CinemaType.HudValue.copy(
                                        fontSize = 13.sp,
                                        color = if (selected) CinemaColors.AppleYellow else Color.White
                                    )
                                )
                                Text(
                                    text = if (exactCfr) "CFR" else "${supportedRange.min}-${supportedRange.max}",
                                    style = CinemaType.MicroBadge.copy(
                                        fontSize = 8.5.sp,
                                        color = if (selected) CinemaColors.AppleYellow.copy(alpha = 0.85f) else CinemaColors.TextSecondary
                                    )
                                )
                            }
                        }
                    }
                }
            }

            ScrubDrawerTab.FOCUS -> {
                if (maxDiopter <= 0f) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(44.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "Fixed-focus lens (Manual Focus unavailable)",
                            style = CinemaType.HudSubValue
                        )
                    }
                } else {
                    val landmarks = remember(maxDiopter) {
                        listOf(
                            RulerLandmark(0.0f, "∞"),
                            RulerLandmark(0.25f, "FAR"),
                            RulerLandmark(0.50f, "MID"),
                            RulerLandmark(0.75f, "NEAR"),
                            RulerLandmark(1.0f, "MACRO")
                        )
                    }
                    SteplessTapeCanvas(
                        key = tab,
                        norm = localNorm,
                        landmarks = landmarks,
                        accentGradient = null,
                        onDragStart = {
                            isDragging = true
                            localNorm = externalNorm
                        },
                        onNormChanged = { next ->
                            localNorm = next
                            onSetFocusDiopter(normToFocus(next), true)
                        },
                        onDragFinished = { finalNorm ->
                            isDragging = false
                            localNorm = finalNorm
                            onSetFocusDiopter(normToFocus(finalNorm), false)
                        }
                    )
                }
            }

            ScrubDrawerTab.SHUTTER -> {
                val landmarks = remember(shutterMinNs, shutterMaxNs) {
                    listOf(30, 60, 120, 250, 500, 1000, 2000, 4000).mapNotNull { denom ->
                        val ns = ColorTemperatureMath.denominatorToNs(denom)
                        if (ns in shutterMinNs..shutterMaxNs) {
                            RulerLandmark(shutterToNorm(ns), "1/$denom")
                        } else null
                    }
                }
                SteplessTapeCanvas(
                    key = tab,
                    norm = localNorm,
                    landmarks = landmarks,
                    accentGradient = null,
                    onDragStart = {
                        isDragging = true
                        localNorm = externalNorm
                    },
                    onNormChanged = { next ->
                        localNorm = next
                        onSetShutterNs(normToShutterNs(next), true)
                    },
                    onDragFinished = { finalNorm ->
                        isDragging = false
                        localNorm = finalNorm
                        onSetShutterNs(normToShutterNs(finalNorm), false)
                    }
                )
            }

            ScrubDrawerTab.ISO -> {
                val landmarks = remember(isoMin, isoMax) {
                    listOf(50, 100, 200, 400, 800, 1600, 3200, 6400).mapNotNull { iso ->
                        if (iso in isoMin..isoMax) {
                            RulerLandmark(isoToNorm(iso), "$iso")
                        } else null
                    }
                }
                SteplessTapeCanvas(
                    key = tab,
                    norm = localNorm,
                    landmarks = landmarks,
                    accentGradient = null,
                    onDragStart = {
                        isDragging = true
                        localNorm = externalNorm
                    },
                    onNormChanged = { next ->
                        localNorm = next
                        onSetIso(normToIso(next), true)
                    },
                    onDragFinished = { finalNorm ->
                        isDragging = false
                        localNorm = finalNorm
                        onSetIso(normToIso(finalNorm), false)
                    }
                )
            }

            ScrubDrawerTab.WB -> {
                val landmarks = remember {
                    listOf(2800, 3200, 4000, 5200, 6500, 7500).map { k ->
                        RulerLandmark(kelvinToNorm(k), "${k}K")
                    }
                }
                SteplessTapeCanvas(
                    key = tab,
                    norm = localNorm,
                    landmarks = landmarks,
                    accentGradient = listOf(Color(0xFF64B5F6), Color(0xFFFFFFFF), Color(0xFFFFB74D)),
                    onDragStart = {
                        isDragging = true
                        localNorm = externalNorm
                    },
                    onNormChanged = { next ->
                        localNorm = next
                        onSetWb(normToKelvin(next), hudState.manualTint, true)
                    },
                    onDragFinished = { finalNorm ->
                        isDragging = false
                        localNorm = finalNorm
                        onSetWb(normToKelvin(finalNorm), hudState.manualTint, false)
                    }
                )

                // Stepless Tint Bar (-50 Green .. +50 Magenta) — transparent floating!
                SteplessTintBar(
                    tint = hudState.manualTint,
                    onTintChanged = { nextTint, throttled ->
                        val k = if (isDragging) normToKelvin(localNorm) else hudState.manualKelvin
                        onSetWb(k, nextTint, throttled)
                    }
                )
            }

            ScrubDrawerTab.ZOOM -> {
                if (zoomMax - zoomMin < 0.05f) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(44.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "Fixed lens (Zoom unavailable)",
                            style = CinemaType.HudSubValue
                        )
                    }
                } else {
                    val landmarks = remember(zoomMin, zoomMax) {
                        ZoomMath.buildLandmarks(zoomMin, zoomMax).map {
                            RulerLandmark(it.norm, it.label)
                        }
                    }
                    SteplessTapeCanvas(
                        key = Triple(tab, zoomMin, zoomMax),
                        norm = localNorm,
                        landmarks = landmarks,
                        accentGradient = null,
                        onDragStart = {
                            isDragging = true
                            localNorm = externalNorm
                        },
                        onNormChanged = { next ->
                            localNorm = next
                            onSetZoomRatio(ZoomMath.zoomFromT(next, zoomMin, zoomMax))
                        },
                        onDragFinished = { finalNorm ->
                            isDragging = false
                            localNorm = finalNorm
                            onSetZoomRatio(ZoomMath.zoomFromT(finalNorm, zoomMin, zoomMax))
                        }
                    )
                }
            }
        }
    }
}

/**
 * Full-width transparent Canvas stepless tick tape with center Apple Yellow indicator needle
 * cleanly positioned BELOW the landmark text so it NEVER crosses numbers.
 * Uses rememberUpdatedState + continuous pixel-by-pixel drag accumulation with ZERO snap points.
 */
@Composable
private fun SteplessTapeCanvas(
    key: Any,
    norm: Float,
    landmarks: List<RulerLandmark>,
    accentGradient: List<Color>?,
    onDragStart: () -> Unit,
    onNormChanged: (Float) -> Unit,
    onDragFinished: (Float) -> Unit
) {
    val latestNorm by rememberUpdatedState(norm)
    val latestOnDragStart by rememberUpdatedState(onDragStart)
    val latestOnNormChanged by rememberUpdatedState(onNormChanged)
    val latestOnDragFinished by rememberUpdatedState(onDragFinished)

    val density = LocalDensity.current
    val labelPaint = remember(density) {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.argb(225, 255, 255, 255)
            textSize = with(density) { 10.sp.toPx() }
            textAlign = Paint.Align.CENTER
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            setShadowLayer(4f, 0f, 1.5f, android.graphics.Color.argb(180, 0, 0, 0))
        }
    }
    val activeLabelPaint = remember(density) {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.rgb(255, 214, 10)
            textSize = with(density) { 10.sp.toPx() }
            textAlign = Paint.Align.CENTER
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            setShadowLayer(4f, 0f, 1.5f, android.graphics.Color.argb(180, 0, 0, 0))
        }
    }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(50.dp)
            .pointerInput(key) {
                var runningNorm = 0f
                detectHorizontalDragGestures(
                    onDragStart = {
                        runningNorm = latestNorm
                        latestOnDragStart()
                    },
                    onHorizontalDrag = { change, dragAmount ->
                        change.consume()
                        // Natural camera tape physics: dragging tape left reveals higher values to the right
                        val tapePixelSpan = (size.width.toFloat() * 1.35f).coerceAtLeast(240f)
                        runningNorm = (runningNorm - dragAmount / tapePixelSpan).coerceIn(0f, 1f)
                        latestOnNormChanged(runningNorm)
                    },
                    onDragEnd = {
                        latestOnDragFinished(runningNorm)
                    },
                    onDragCancel = {
                        latestOnDragFinished(runningNorm)
                    }
                )
            }
    ) {
        Canvas(modifier = Modifier.fillMaxWidth().height(50.dp)) {
            val w = size.width
            val h = size.height
            if (w <= 0f || h <= 0f) return@Canvas

            val centerX = w / 2f
            val tapeSpanPx = w * 1.35f

            // Landmark text sits cleanly in top 16.dp; ticks + yellow needle sit below at 20.dp..48.dp
            val textBaselineY = 13.dp.toPx()
            val tickTopY = 22.dp.toPx()
            val tickBottomY = h - 3.dp.toPx()
            val tickZoneH = (tickBottomY - tickTopY).coerceAtLeast(8f)

            // Draw landmark labels above tick tape
            for (lm in landmarks) {
                val x = centerX + (lm.norm - norm) * tapeSpanPx
                if (x < -36f || x > w + 36f) continue
                val edgeAlpha = (1f - (abs(x - centerX) / (w * 0.52f)).coerceIn(0f, 1f)).coerceIn(0.15f, 1f)
                val isNearCenter = abs(x - centerX) < 16.dp.toPx()
                val paint = if (isNearCenter) activeLabelPaint else labelPaint
                paint.alpha = (edgeAlpha * 245f).roundToInt()
                drawContext.canvas.nativeCanvas.drawText(lm.label, x, textBaselineY, paint)
            }

            // Draw fine continuous ticks across [0f..1f] (80 subdivisions for silky precision)
            val totalTicks = 80
            for (i in 0..totalTicks) {
                val tickNorm = i.toFloat() / totalTicks.toFloat()
                val x = centerX + (tickNorm - norm) * tapeSpanPx
                if (x < 0f || x > w) continue
                val distFactor = (1f - (abs(x - centerX) / (w * 0.50f)).coerceIn(0f, 1f))
                val alpha = (distFactor * 0.88f).coerceIn(0.08f, 0.90f)
                val isMajor = i % 10 == 0
                val isMid = i % 5 == 0
                val tickH = when {
                    isMajor -> tickZoneH * 0.80f
                    isMid -> tickZoneH * 0.56f
                    else -> tickZoneH * 0.36f
                }
                val top = tickBottomY - tickH
                // Subtle shadow stroke for bright-scene readability
                drawLine(
                    color = Color.Black.copy(alpha = alpha * 0.45f),
                    start = Offset(x + 1f, top + 1f),
                    end = Offset(x + 1f, tickBottomY + 1f),
                    strokeWidth = if (isMajor) 2.2.dp.toPx() else 1.4.dp.toPx()
                )
                drawLine(
                    color = Color.White.copy(alpha = if (isMajor) alpha else alpha * 0.68f),
                    start = Offset(x, top),
                    end = Offset(x, tickBottomY),
                    strokeWidth = if (isMajor) 1.5.dp.toPx() else 1.0.dp.toPx()
                )
            }

            // Optional thin WB color spectrum bar along bottom edge
            if (accentGradient != null) {
                drawLine(
                    brush = Brush.horizontalGradient(accentGradient),
                    start = Offset(w * 0.12f, h - 1.dp.toPx()),
                    end = Offset(w * 0.88f, h - 1.dp.toPx()),
                    strokeWidth = 2.dp.toPx()
                )
            }

            // Crisp Apple Yellow vertical center indicator needle (strictly BELOW landmark text!)
            drawLine(
                color = Color.Black.copy(alpha = 0.50f),
                start = Offset(centerX + 1f, tickTopY - 2.dp.toPx()),
                end = Offset(centerX + 1f, tickBottomY + 2.dp.toPx()),
                strokeWidth = 3.2.dp.toPx()
            )
            drawLine(
                color = CinemaColors.AppleYellow,
                start = Offset(centerX, tickTopY - 2.dp.toPx()),
                end = Offset(centerX, tickBottomY + 2.dp.toPx()),
                strokeWidth = 2.2.dp.toPx()
            )
        }
    }
}

@Composable
private fun SteplessTintBar(
    tint: Int,
    onTintChanged: (Int, Boolean) -> Unit
) {
    val latestTint by rememberUpdatedState(tint)
    val latestOnTint by rememberUpdatedState(onTintChanged)

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text(
            text = "G",
            style = CinemaType.MicroBadge.copy(
                color = CinemaColors.AppleGreen,
                shadow = CinemaType.SoftShadow
            )
        )

        Box(
            modifier = Modifier
                .weight(1f)
                .height(22.dp)
                .pointerInput(Unit) {
                    var runningTint = 0f
                    detectHorizontalDragGestures(
                        onDragStart = {
                            runningTint = latestTint.toFloat()
                        },
                        onHorizontalDrag = { change, dragAmount ->
                            change.consume()
                            val span = size.width.toFloat().coerceAtLeast(100f)
                            runningTint = (runningTint + (dragAmount / span) * 100f)
                                .coerceIn(
                                    ColorTemperatureMath.MIN_TINT.toFloat(),
                                    ColorTemperatureMath.MAX_TINT.toFloat()
                                )
                            latestOnTint(runningTint.roundToInt(), true)
                        },
                        onDragEnd = {
                            latestOnTint(runningTint.roundToInt(), false)
                        },
                        onDragCancel = {
                            latestOnTint(runningTint.roundToInt(), false)
                        }
                    )
                }
        ) {
            Canvas(modifier = Modifier.fillMaxWidth().height(22.dp)) {
                val cy = size.height / 2f
                drawLine(
                    brush = Brush.horizontalGradient(
                        listOf(
                            Color(0xFF30D158),
                            Color(0xCCFFFFFF),
                            Color(0xFFFF375F)
                        )
                    ),
                    start = Offset(0f, cy),
                    end = Offset(size.width, cy),
                    strokeWidth = 2.5.dp.toPx()
                )
                // Center 0 tick
                drawLine(
                    color = Color.White.copy(alpha = 0.7f),
                    start = Offset(size.width / 2f, cy - 4.dp.toPx()),
                    end = Offset(size.width / 2f, cy + 4.dp.toPx()),
                    strokeWidth = 1.dp.toPx()
                )
                val norm = ((tint - ColorTemperatureMath.MIN_TINT).toFloat() /
                    (ColorTemperatureMath.MAX_TINT - ColorTemperatureMath.MIN_TINT).toFloat())
                    .coerceIn(0f, 1f)
                val thumbX = (norm * size.width).coerceIn(6.dp.toPx(), size.width - 6.dp.toPx())
                drawCircle(
                    color = CinemaColors.AppleYellow,
                    radius = 5.5.dp.toPx(),
                    center = Offset(thumbX, cy)
                )
            }
        }

        Text(
            text = "M",
            style = CinemaType.MicroBadge.copy(
                color = Color(0xFFFF375F),
                shadow = CinemaType.SoftShadow
            )
        )
        Spacer(modifier = Modifier.width(2.dp))
        Text(
            text = ColorTemperatureMath.formatTint(tint),
            style = CinemaType.HudSubValue.copy(fontSize = 9.5.sp),
            modifier = Modifier.width(34.dp)
        )
    }
}
