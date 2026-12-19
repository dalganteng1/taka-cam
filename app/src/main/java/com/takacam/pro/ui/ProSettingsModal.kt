package com.takacam.pro.ui

import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.takacam.pro.BuildConfig
import com.takacam.pro.camera.ColorProfile
import com.takacam.pro.camera.ColorTemperatureMath
import com.takacam.pro.camera.ResolutionPolicy
import com.takacam.pro.data.AppUpdateInfo
import com.takacam.pro.data.UpdateCheckState
import com.takacam.pro.model.AudioSourceOption
import com.takacam.pro.model.CameraHudState
import com.takacam.pro.model.FocusPeakingMode
import com.takacam.pro.model.FrameGuideMode
import com.takacam.pro.model.GridMode
import com.takacam.pro.model.LensFacingChoice
import com.takacam.pro.model.OrientationLock
import com.takacam.pro.model.ProCameraSettings
import com.takacam.pro.model.TargetFps
import com.takacam.pro.model.VideoBitrate
import com.takacam.pro.model.VideoResolution
import com.takacam.pro.ui.theme.CinemaColors
import com.takacam.pro.ui.theme.CinemaType
import com.takacam.pro.ui.theme.GlassBorderBrush
import com.takacam.pro.ui.theme.YellowGlassBorderBrush
import com.takacam.pro.ui.theme.appleGlass
import kotlin.math.roundToInt

private enum class SettingsTab(val title: String) {
    RECORD("Record"),
    MONITOR("Monitor & 4:3"),
    AUDIO("Audio Studio"),
    HARDWARE("Hardware Info")
}

@Composable
fun ProSettingsModal(
    isLandscape: Boolean,
    settings: ProCameraSettings,
    hudState: CameraHudState,
    onSetResolution: (VideoResolution) -> Unit,
    onSetTargetFps: (TargetFps) -> Unit,
    onSetBitrate: (VideoBitrate) -> Unit,
    onSetStabilization: (Boolean) -> Unit,
    onSetMirrorFront: (Boolean) -> Unit,
    onSetDefaultLens: (LensFacingChoice) -> Unit,
    onSetOrientationLock: (OrientationLock) -> Unit,
    onSetFrameGuide: (FrameGuideMode) -> Unit,
    onSetGuideMaskOpacity: (Float) -> Unit,
    onSetGridMode: (GridMode) -> Unit,
    onSetFocusPeaking: (FocusPeakingMode) -> Unit,
    onSetZebraEnabled: (Boolean) -> Unit,
    onSetZebraThreshold: (Int) -> Unit,
    onSetHistogramEnabled: (Boolean) -> Unit,
    onSetAudioSource: (AudioSourceOption) -> Unit,
    onSetColorProfile: (ColorProfile) -> Unit,
    hasDndPolicyAccess: Boolean,
    isDndActive: Boolean,
    onSetAutoBlockNotifications: (Boolean) -> Unit,
    onOpenDndSettings: () -> Unit,
    updateCheckState: UpdateCheckState,
    onSetAutoCheckUpdates: (Boolean) -> Unit,
    onCheckUpdateNow: () -> Unit,
    onDownloadUpdate: (AppUpdateInfo) -> Unit,
    onDismiss: () -> Unit
) {
    var activeTab by remember { mutableStateOf(SettingsTab.RECORD) }
    val hasUpdateBadge = updateCheckState is UpdateCheckState.UpdateAvailable
    val modalShape = RoundedCornerShape(24.dp)

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(CinemaColors.ModalBackdrop)
            .clickable(onClick = onDismiss)
            .padding(if (isLandscape) 18.dp else 12.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .appleGlass(shape = modalShape, fillColor = CinemaColors.ModalSurface)
                .clickable(enabled = false, onClick = {})
        ) {
            // Top Apple Glass Modal Header
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 18.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = "Taka Cam",
                        style = CinemaType.HudValue.copy(
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Bold,
                            color = CinemaColors.AppleYellow
                        )
                    )
                    Text(
                        text = "v${BuildConfig.VERSION_NAME} · Pro Settings",
                        style = CinemaType.HudSubValue.copy(fontSize = 11.5.sp)
                    )
                }

                Box(
                    modifier = Modifier
                        .size(30.dp)
                        .appleGlass(shape = CircleShape)
                        .clickable(onClick = onDismiss),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Default.Close,
                        contentDescription = "Close Settings",
                        tint = Color.White,
                        modifier = Modifier.size(16.dp)
                    )
                }
            }

            HorizontalDivider(color = CinemaColors.Hairline)

            if (isLandscape) {
                Row(modifier = Modifier.fillMaxSize()) {
                    Column(
                        modifier = Modifier
                            .width(172.dp)
                            .fillMaxHeight()
                            .padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        SettingsTab.entries.forEach { tab ->
                            val selected = activeTab == tab
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(if (selected) CinemaColors.AppleYellowDim else Color.Transparent)
                                    .border(
                                        width = 0.75.dp,
                                        color = if (selected) CinemaColors.AppleYellow.copy(alpha = 0.7f) else Color.Transparent,
                                        shape = RoundedCornerShape(14.dp)
                                    )
                                    .clickable { activeTab = tab }
                                    .padding(horizontal = 12.dp, vertical = 10.dp)
                            ) {
                                Text(
                                    text = if (tab == SettingsTab.HARDWARE && hasUpdateBadge) {
                                        "${tab.title} •"
                                    } else {
                                        tab.title
                                    },
                                    style = CinemaType.HudValue.copy(
                                        fontSize = 12.5.sp,
                                        color = if (selected) CinemaColors.AppleYellow else CinemaColors.TextSecondary
                                    )
                                )
                            }
                        }
                    }

                    Box(
                        modifier = Modifier
                            .width(0.75.dp)
                            .fillMaxHeight()
                            .background(CinemaColors.Hairline)
                    )

                    SettingsTabContent(
                        activeTab = activeTab,
                        settings = settings,
                        hudState = hudState,
                        onSetResolution = onSetResolution,
                        onSetTargetFps = onSetTargetFps,
                        onSetBitrate = onSetBitrate,
                        onSetStabilization = onSetStabilization,
                        onSetMirrorFront = onSetMirrorFront,
                        onSetDefaultLens = onSetDefaultLens,
                        onSetOrientationLock = onSetOrientationLock,
                        onSetFrameGuide = onSetFrameGuide,
                        onSetGuideMaskOpacity = onSetGuideMaskOpacity,
                        onSetGridMode = onSetGridMode,
                        onSetFocusPeaking = onSetFocusPeaking,
                        onSetZebraEnabled = onSetZebraEnabled,
                        onSetZebraThreshold = onSetZebraThreshold,
                        onSetHistogramEnabled = onSetHistogramEnabled,
                        onSetAudioSource = onSetAudioSource,
                        onSetColorProfile = onSetColorProfile,
                        hasDndPolicyAccess = hasDndPolicyAccess,
                        isDndActive = isDndActive,
                        onSetAutoBlockNotifications = onSetAutoBlockNotifications,
                        onOpenDndSettings = onOpenDndSettings,
                        updateCheckState = updateCheckState,
                        onSetAutoCheckUpdates = onSetAutoCheckUpdates,
                        onCheckUpdateNow = onCheckUpdateNow,
                        onDownloadUpdate = onDownloadUpdate,
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                    )
                }
            } else {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    SettingsTab.entries.forEach { tab ->
                        val selected = activeTab == tab
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .appleGlass(
                                    shape = CircleShape,
                                    fillColor = if (selected) CinemaColors.AppleYellowDim else CinemaColors.GlassFill,
                                    borderBrush = if (selected) YellowGlassBorderBrush else GlassBorderBrush
                                )
                                .clickable { activeTab = tab }
                                .padding(vertical = 8.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = when (tab) {
                                    SettingsTab.RECORD -> "Record"
                                    SettingsTab.MONITOR -> "Monitor"
                                    SettingsTab.AUDIO -> "Audio"
                                    SettingsTab.HARDWARE -> if (hasUpdateBadge) "Info •" else "Hardware"
                                },
                                style = CinemaType.MicroBadge.copy(
                                    color = if (selected) CinemaColors.AppleYellow else CinemaColors.TextSecondary
                                )
                            )
                        }
                    }
                }
                HorizontalDivider(color = CinemaColors.Hairline)

                SettingsTabContent(
                    activeTab = activeTab,
                    settings = settings,
                    hudState = hudState,
                    onSetResolution = onSetResolution,
                    onSetTargetFps = onSetTargetFps,
                    onSetBitrate = onSetBitrate,
                    onSetStabilization = onSetStabilization,
                    onSetMirrorFront = onSetMirrorFront,
                    onSetDefaultLens = onSetDefaultLens,
                    onSetOrientationLock = onSetOrientationLock,
                    onSetFrameGuide = onSetFrameGuide,
                    onSetGuideMaskOpacity = onSetGuideMaskOpacity,
                    onSetGridMode = onSetGridMode,
                    onSetFocusPeaking = onSetFocusPeaking,
                    onSetZebraEnabled = onSetZebraEnabled,
                    onSetZebraThreshold = onSetZebraThreshold,
                    onSetHistogramEnabled = onSetHistogramEnabled,
                    onSetAudioSource = onSetAudioSource,
                    onSetColorProfile = onSetColorProfile,
                    hasDndPolicyAccess = hasDndPolicyAccess,
                    isDndActive = isDndActive,
                    onSetAutoBlockNotifications = onSetAutoBlockNotifications,
                    onOpenDndSettings = onOpenDndSettings,
                    updateCheckState = updateCheckState,
                    onSetAutoCheckUpdates = onSetAutoCheckUpdates,
                    onCheckUpdateNow = onCheckUpdateNow,
                    onDownloadUpdate = onDownloadUpdate,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                )
            }
        }
    }
}

@Composable
private fun SettingsTabContent(
    activeTab: SettingsTab,
    settings: ProCameraSettings,
    hudState: CameraHudState,
    onSetResolution: (VideoResolution) -> Unit,
    onSetTargetFps: (TargetFps) -> Unit,
    onSetBitrate: (VideoBitrate) -> Unit,
    onSetStabilization: (Boolean) -> Unit,
    onSetMirrorFront: (Boolean) -> Unit,
    onSetDefaultLens: (LensFacingChoice) -> Unit,
    onSetOrientationLock: (OrientationLock) -> Unit,
    onSetFrameGuide: (FrameGuideMode) -> Unit,
    onSetGuideMaskOpacity: (Float) -> Unit,
    onSetGridMode: (GridMode) -> Unit,
    onSetFocusPeaking: (FocusPeakingMode) -> Unit,
    onSetZebraEnabled: (Boolean) -> Unit,
    onSetZebraThreshold: (Int) -> Unit,
    onSetHistogramEnabled: (Boolean) -> Unit,
    onSetAudioSource: (AudioSourceOption) -> Unit,
    onSetColorProfile: (ColorProfile) -> Unit,
    hasDndPolicyAccess: Boolean,
    isDndActive: Boolean,
    onSetAutoBlockNotifications: (Boolean) -> Unit,
    onOpenDndSettings: () -> Unit,
    updateCheckState: UpdateCheckState,
    onSetAutoCheckUpdates: (Boolean) -> Unit,
    onCheckUpdateNow: () -> Unit,
    onDownloadUpdate: (AppUpdateInfo) -> Unit,
    modifier: Modifier = Modifier
) {
    val caps = hudState.capabilities
    val ispCaps = caps.ispColorCapabilities

    Column(
        modifier = modifier
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        when (activeTab) {
            SettingsTab.RECORD -> {
                SettingSectionTitle("OUTPUT RESOLUTION (NATIVE 16:9)")
                SegmentedRow(
                    items = VideoResolution.entries.map { res ->
                        val supported = caps.supportedQualities.contains(res)
                        val label = when {
                            !supported && res == VideoResolution.UHD_4K -> "4K (Not Supported)"
                            !supported -> "${res.shortLabel} (Not Supported)"
                            else -> res.label
                        }
                        SegmentOption(
                            label = label,
                            selected = caps.activeResolution == res,
                            enabled = supported && !hudState.isRecording,
                            onClick = { onSetResolution(res) }
                        )
                    }
                )
                val boundSize = hudState.actualVideoResolution
                val boundSummary = if (boundSize != null) {
                    "Bound: ${ResolutionPolicy.formatActualResolutionDetail(boundSize.width, boundSize.height)} · ${hudState.activeBindTier.label}"
                } else {
                    "Target: ${caps.activeResolution.label} (16:9)"
                }
                Text(
                    text = boundSummary,
                    style = CinemaType.HudSubValue.copy(fontSize = 10.5.sp)
                )

                SettingSectionTitle("TARGET FRAME RATE (CFR LOCK)")
                SegmentedRow(
                    items = TargetFps.entries.map { fps ->
                        SegmentOption(
                            label = "${fps.fps} FPS",
                            selected = settings.targetFps == fps,
                            enabled = !hudState.isRecording,
                            onClick = { onSetTargetFps(fps) }
                        )
                    }
                )

                SettingSectionTitle("ENCODER BITRATE")
                SegmentedRow(
                    items = VideoBitrate.entries.map { br ->
                        SegmentOption(
                            label = "${br.mbps} Mbps",
                            selected = settings.bitrate == br,
                            enabled = !hudState.isRecording,
                            onClick = { onSetBitrate(br) }
                        )
                    }
                )
                Text(
                    text = "Recommended: 20 Mbps for 1080p · 45–50 Mbps for 4K UHD",
                    style = CinemaType.HudSubValue.copy(fontSize = 10.sp)
                )

                SettingSectionTitle("HARDWARE ISP COLOR & LOG PROFILE")
                SegmentedRow(
                    items = ColorProfile.entries.take(4).map { profile ->
                        SegmentOption(
                            label = profile.shortName,
                            selected = settings.colorProfile == profile,
                            onClick = { onSetColorProfile(profile) }
                        )
                    }
                )
                SegmentedRow(
                    items = ColorProfile.entries.drop(4).map { profile ->
                        SegmentOption(
                            label = profile.shortName,
                            selected = settings.colorProfile == profile,
                            onClick = { onSetColorProfile(profile) }
                        )
                    }
                )

                SettingToggleRow(
                    title = "OIS / EIS Video Stabilization",
                    subtitle = "Hardware stabilization on both Preview & VideoCapture",
                    checked = settings.stabilizationEnabled,
                    onCheckedChange = onSetStabilization
                )

                SettingToggleRow(
                    title = "Mirror Front Preview",
                    subtitle = "Flips front viewfinder horizontally for natural framing",
                    checked = settings.mirrorFrontPreview,
                    onCheckedChange = onSetMirrorFront
                )

                SettingSectionTitle("DEFAULT LAUNCH LENS")
                SegmentedRow(
                    items = LensFacingChoice.entries.map { lens ->
                        SegmentOption(
                            label = lens.label,
                            selected = settings.defaultLens == lens,
                            onClick = { onSetDefaultLens(lens) }
                        )
                    }
                )

                SettingSectionTitle("ORIENTATION LOCK")
                SegmentedRow(
                    items = OrientationLock.entries.map { lock ->
                        SegmentOption(
                            label = lock.label,
                            selected = settings.orientationLock == lock,
                            onClick = { onSetOrientationLock(lock) }
                        )
                    }
                )

                SettingSectionTitle("DO NOT DISTURB (FOKUS REKAM)")
                DndAutoBlockRow(
                    enabled = settings.autoBlockNotifications,
                    hasDndPolicyAccess = hasDndPolicyAccess,
                    isDndActive = isDndActive,
                    onToggle = onSetAutoBlockNotifications,
                    onOpenDndSettings = onOpenDndSettings
                )
            }

            SettingsTab.MONITOR -> {
                SettingSectionTitle("FRAME GUIDES (YELLOW FRAME)")
                SegmentedRow(
                    items = FrameGuideMode.entries.map { mode ->
                        SegmentOption(
                            label = mode.badge,
                            selected = settings.frameGuideMode == mode,
                            onClick = { onSetFrameGuide(mode) }
                        )
                    }
                )

                SettingSliderRow(
                    title = "Frame Guide Outer Mask Opacity",
                    valueLabel = "${(settings.guideMaskOpacity * 100).roundToInt()}%",
                    value = settings.guideMaskOpacity,
                    range = 0f..0.90f,
                    onValueChange = onSetGuideMaskOpacity
                )

                SettingSectionTitle("INDEPENDENT YELLOW COMPOSITION GRID")
                SegmentedRow(
                    items = GridMode.entries.map { grid ->
                        SegmentOption(
                            label = grid.label,
                            selected = settings.gridMode == grid,
                            onClick = { onSetGridMode(grid) }
                        )
                    }
                )

                SettingSectionTitle("FOCUS PEAKING (SOBEL EDGE)")
                SegmentedRow(
                    items = FocusPeakingMode.entries.map { peak ->
                        SegmentOption(
                            label = peak.label,
                            selected = settings.focusPeakingMode == peak,
                            onClick = { onSetFocusPeaking(peak) }
                        )
                    }
                )

                SettingToggleRow(
                    title = "Overexposure Zebra Stripes",
                    subtitle = "Diagonal stripes above luma threshold",
                    checked = settings.zebraEnabled,
                    onCheckedChange = onSetZebraEnabled
                )

                SettingSliderRow(
                    title = "Zebra Threshold",
                    valueLabel = "${settings.zebraThresholdPercent}%",
                    value = settings.zebraThresholdPercent.toFloat(),
                    range = 70f..100f,
                    onValueChange = { onSetZebraThreshold(it.roundToInt()) }
                )

                SettingToggleRow(
                    title = "Live 64-Bin Luma Histogram",
                    subtitle = "Borderless white tonal graph in bottom-left pill",
                    checked = settings.histogramEnabled,
                    onCheckedChange = onSetHistogramEnabled
                )
            }

            SettingsTab.AUDIO -> {
                SettingSectionTitle("MICROPHONE INPUT SOURCE")
                SegmentedRow(
                    items = AudioSourceOption.entries.map { source ->
                        SegmentOption(
                            label = source.badge,
                            selected = settings.audioSource == source,
                            onClick = { onSetAudioSource(source) }
                        )
                    }
                )

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .background(CinemaColors.PanelSurface.copy(alpha = 0.72f))
                        .border(0.75.dp, CinemaColors.Hairline, RoundedCornerShape(16.dp))
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = "ZERO-CONFLICT HARD-LOCKED AUDIO",
                        style = CinemaType.HudLabel.copy(color = CinemaColors.AppleYellow)
                    )
                    Text(
                        text = "Selected source: ${settings.audioSource.label}. Default Camcorder (Stabil) guarantees uninterrupted stereo capture on Android 16 / MediaTek. Before recording starts, idle AudioRecord is fully stopped, joined, and released for 60ms with exclusive AudioFocus so mic audio never drops out mid-take.",
                        style = CinemaType.HudSubValue.copy(fontSize = 11.5.sp, lineHeight = 16.sp)
                    )
                }
            }

            SettingsTab.HARDWARE -> {
                SettingSectionTitle("APP UPDATE (GITHUB RELEASES)")
                AppUpdateSettingsCard(
                    autoCheckUpdates = settings.autoCheckUpdates,
                    updateCheckState = updateCheckState,
                    onToggleAutoCheck = onSetAutoCheckUpdates,
                    onCheckNow = onCheckUpdateNow,
                    onDownloadUpdate = onDownloadUpdate
                )

                SettingSectionTitle("DEVICE & OS RUNTIME")
                HardwareInfoCard(
                    rows = listOf(
                        "App Version" to "Taka Cam v${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})",
                        "Device Model" to "${Build.MANUFACTURER} ${Build.MODEL}",
                        "Hardware / Board" to "${Build.HARDWARE} / ${Build.BOARD}",
                        "Android OS" to "Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})",
                        "Network Privacy" to "Offline Camera · Cek rilis GitHub saja (0 tracking)"
                    )
                )

                SettingSectionTitle("ACTIVE LENS CAMERA2 & ISP DIAGNOSTICS")
                HardwareInfoCard(
                    rows = listOf(
                        "Active Camera ID" to "ID ${caps.cameraId} (${hudState.activeLens.label})",
                        "Hardware Level" to caps.hardwareLevelName,
                        "Manual Sensor Cap" to if (caps.supportsManualSensor) "SUPPORTED" else "AUTO ONLY",
                        "ISP LOG / Tonemap" to if (ispCaps.supportsTonemapCurve) {
                            "SUPPORTED (max ${ispCaps.maxCurvePoints} pts)"
                        } else {
                            "LIMITED (Auto Tonemap Only)"
                        },
                        "ISP Mono Effect" to if (ispCaps.supportsMonoEffect) "SUPPORTED" else "UNAVAILABLE",
                        "Active Color Profile" to "${settings.colorProfile.shortName} (${settings.colorProfile.displayName})",
                        "Aperture (Iris)" to ColorTemperatureMath.formatAperture(caps.aperture),
                        "ISO Range" to "${caps.isoMin} – ${caps.isoMax}",
                        "Shutter Range" to "${ColorTemperatureMath.formatShutterFraction(caps.shutterMinNs)} – ${ColorTemperatureMath.formatShutterFraction(caps.shutterMaxNs)}",
                        "Manual Focus Range" to if (caps.minFocusDistance > 0f) String.format("0.00 – %.2f Diopters", caps.minFocusDistance) else "Fixed Focus",
                        "Zoom Range" to String.format("%.2f× – %.1f× (UW: %s)", caps.minZoomRatio, caps.maxZoomRatio, if (caps.hasUltraWide) "YES" else "NO"),
                        "Active FPS Lock" to "${caps.activeFpsRange} (${if (caps.isTrueCfr) "TRUE CFR" else "FALLBACK"})",
                        "Supported Qualities" to "[${caps.rawSupportedQualityLabels.joinToString(", ")}]",
                        "Bound Video" to (hudState.actualVideoResolution?.let {
                            ResolutionPolicy.formatActualResolutionDetail(it.width, it.height)
                        } ?: "Pending"),
                        "Active Bind Tier" to hudState.activeBindTier.label,
                        "Active Encoder Bitrate" to if (hudState.activeEncodingBitrateMbps > 0) {
                            "${hudState.activeEncodingBitrateMbps} Mbps"
                        } else {
                            "HAL Default (Tier 4)"
                        },
                        "Video Stabilization" to when {
                            hudState.actualStabilizationActive -> "ACTIVE (OIS/EIS)"
                            settings.stabilizationEnabled && caps.supportsVideoStabilization -> "AUTO-DISABLED TO KEEP HD"
                            !caps.supportsVideoStabilization -> "UNSUPPORTED ON LENS"
                            else -> "OFF"
                        },
                        "Pipeline Mode" to if (hudState.isThreeUseCaseMode) "3-Stream (Preview + Video + Analysis)" else "2-Stream Video Priority"
                    )
                )
            }
        }
    }
}

private data class SegmentOption(
    val label: String,
    val selected: Boolean,
    val enabled: Boolean = true,
    val onClick: () -> Unit
)

@Composable
private fun SettingSectionTitle(title: String) {
    Text(
        text = title,
        style = CinemaType.HudLabel.copy(color = CinemaColors.AppleYellow, fontSize = 9.5.sp)
    )
}

@Composable
private fun SegmentedRow(items: List<SegmentOption>) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(7.dp)
    ) {
        items.forEach { item ->
            val bg = if (item.selected) CinemaColors.AppleYellowDim else CinemaColors.PanelElevated.copy(alpha = 0.65f)
            val fg = when {
                item.selected -> CinemaColors.AppleYellow
                !item.enabled -> CinemaColors.TextMuted
                else -> Color.White
            }
            val shape = RoundedCornerShape(14.dp)
            Box(
                modifier = Modifier
                    .weight(1f)
                    .clip(shape)
                    .background(bg)
                    .border(
                        width = 0.75.dp,
                        color = if (item.selected) CinemaColors.AppleYellow.copy(alpha = 0.78f) else CinemaColors.Hairline,
                        shape = shape
                    )
                    .clickable(enabled = item.enabled, onClick = item.onClick)
                    .padding(horizontal = 6.dp, vertical = 10.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = item.label,
                    style = CinemaType.MicroBadge.copy(color = fg, fontSize = 10.sp),
                    textAlign = TextAlign.Center,
                    maxLines = 2
                )
            }
        }
    }
}

@Composable
private fun SettingToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    val shape = RoundedCornerShape(16.dp)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(CinemaColors.PanelSurface.copy(alpha = 0.72f))
            .border(0.75.dp, CinemaColors.Hairline, shape)
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
            Text(text = title, style = CinemaType.HudValue.copy(fontSize = 12.5.sp))
            Spacer(modifier = Modifier.height(2.dp))
            Text(text = subtitle, style = CinemaType.HudSubValue.copy(fontSize = 10.5.sp))
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = Color.Black,
                checkedTrackColor = CinemaColors.AppleYellow,
                uncheckedThumbColor = Color.White.copy(alpha = 0.8f),
                uncheckedTrackColor = CinemaColors.PanelElevated
            )
        )
    }
}

@Composable
private fun DndAutoBlockRow(
    enabled: Boolean,
    hasDndPolicyAccess: Boolean,
    isDndActive: Boolean,
    onToggle: (Boolean) -> Unit,
    onOpenDndSettings: () -> Unit
) {
    val shape = RoundedCornerShape(16.dp)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(CinemaColors.PanelSurface.copy(alpha = 0.72f))
            .border(0.75.dp, CinemaColors.Hairline, shape)
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                Text(
                    text = "Blokir Notif Otomatis (DND)",
                    style = CinemaType.HudValue.copy(fontSize = 12.5.sp)
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = "Otomatis senyapkan notifikasi saat buka Taka Cam, pulih otomatis saat keluar",
                    style = CinemaType.HudSubValue.copy(fontSize = 10.5.sp)
                )
            }
            Switch(
                checked = enabled,
                onCheckedChange = onToggle,
                colors = SwitchDefaults.colors(
                    checkedThumbColor = Color.Black,
                    checkedTrackColor = CinemaColors.AppleYellow,
                    uncheckedThumbColor = Color.White.copy(alpha = 0.8f),
                    uncheckedTrackColor = CinemaColors.PanelElevated
                )
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            val statusText = when {
                !enabled -> "NONAKTIF"
                hasDndPolicyAccess && isDndActive -> "AKTIF"
                hasDndPolicyAccess -> "SIAP"
                else -> "IZINKAN DND"
            }
            val statusColor = when {
                !enabled -> CinemaColors.TextMuted
                hasDndPolicyAccess -> CinemaColors.AppleGreen
                else -> CinemaColors.AppleYellow
            }
            Text(
                text = if (hasDndPolicyAccess) {
                    "Izin Jangan Ganggu (DND) sudah aktif"
                } else {
                    "Perlu izin akses Jangan Ganggu sistem (1× saja)"
                },
                style = CinemaType.HudSubValue.copy(fontSize = 10.sp),
                modifier = Modifier.weight(1f).padding(end = 8.dp)
            )
            Box(
                modifier = Modifier
                    .clip(CircleShape)
                    .background(statusColor.copy(alpha = 0.16f))
                    .border(0.75.dp, statusColor.copy(alpha = 0.72f), CircleShape)
                    .clickable(enabled = !hasDndPolicyAccess, onClick = onOpenDndSettings)
                    .padding(horizontal = 10.dp, vertical = 5.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = statusText,
                    style = CinemaType.MicroBadge.copy(
                        fontSize = 9.5.sp,
                        color = statusColor
                    )
                )
            }
        }
    }
}

@Composable
private fun SettingSliderRow(
    title: String,
    valueLabel: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    onValueChange: (Float) -> Unit
) {
    val shape = RoundedCornerShape(16.dp)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(CinemaColors.PanelSurface.copy(alpha = 0.72f))
            .border(0.75.dp, CinemaColors.Hairline, shape)
            .padding(horizontal = 14.dp, vertical = 10.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(text = title, style = CinemaType.HudValue.copy(fontSize = 12.5.sp))
            Text(
                text = valueLabel,
                style = CinemaType.HudValue.copy(fontSize = 12.5.sp, color = CinemaColors.AppleYellow)
            )
        }
        Slider(
            value = value.coerceIn(range.start, range.endInclusive),
            onValueChange = onValueChange,
            valueRange = range,
            colors = SliderDefaults.colors(
                thumbColor = Color.White,
                activeTrackColor = CinemaColors.AppleYellow,
                inactiveTrackColor = Color.White.copy(alpha = 0.22f)
            )
        )
    }
}

@Composable
private fun AppUpdateSettingsCard(
    autoCheckUpdates: Boolean,
    updateCheckState: UpdateCheckState,
    onToggleAutoCheck: (Boolean) -> Unit,
    onCheckNow: () -> Unit,
    onDownloadUpdate: (AppUpdateInfo) -> Unit
) {
    val shape = RoundedCornerShape(16.dp)
    val availableInfo = (updateCheckState as? UpdateCheckState.UpdateAvailable)?.info
    val isChecking = updateCheckState is UpdateCheckState.Checking

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(CinemaColors.PanelSurface.copy(alpha = 0.72f))
            .border(
                width = 0.75.dp,
                color = if (availableInfo != null) CinemaColors.AppleYellow.copy(alpha = 0.75f) else CinemaColors.Hairline,
                shape = shape
            )
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                Text(
                    text = "Notifikasi Update Otomatis",
                    style = CinemaType.HudValue.copy(fontSize = 12.5.sp)
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = "Cek rilis baru di GitHub saat buka aplikasi (tanpa tracking)",
                    style = CinemaType.HudSubValue.copy(fontSize = 10.5.sp)
                )
            }
            Switch(
                checked = autoCheckUpdates,
                onCheckedChange = onToggleAutoCheck,
                colors = SwitchDefaults.colors(
                    checkedThumbColor = Color.Black,
                    checkedTrackColor = CinemaColors.AppleYellow,
                    uncheckedThumbColor = Color.White.copy(alpha = 0.8f),
                    uncheckedTrackColor = CinemaColors.PanelElevated
                )
            )
        }

        val statusLabel = when (updateCheckState) {
            UpdateCheckState.Idle -> "Versi terpasang: v${BuildConfig.VERSION_NAME}"
            UpdateCheckState.Checking -> "Memeriksa rilis terbaru di GitHub..."
            is UpdateCheckState.UpToDate -> "Sudah versi terbaru (v${updateCheckState.currentVersion})"
            is UpdateCheckState.UpdateAvailable -> "Update ${updateCheckState.info.tagName} tersedia untuk didownload!"
            is UpdateCheckState.Error -> updateCheckState.message
        }
        val statusColor = when (updateCheckState) {
            is UpdateCheckState.UpdateAvailable -> CinemaColors.AppleYellow
            is UpdateCheckState.UpToDate -> CinemaColors.AppleGreen
            else -> CinemaColors.TextSecondary
        }

        Text(
            text = statusLabel,
            style = CinemaType.HudSubValue.copy(
                fontSize = 11.sp,
                color = statusColor,
                fontWeight = if (availableInfo != null) FontWeight.SemiBold else FontWeight.Normal
            )
        )

        if (availableInfo != null && availableInfo.releaseNotes.isNotBlank()) {
            Text(
                text = availableInfo.releaseNotes,
                style = CinemaType.HudSubValue.copy(fontSize = 10.5.sp, lineHeight = 15.sp),
                maxLines = 4
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .clip(CircleShape)
                    .background(CinemaColors.PanelElevated.copy(alpha = 0.72f))
                    .border(0.75.dp, CinemaColors.Hairline, CircleShape)
                    .clickable(enabled = !isChecking, onClick = onCheckNow)
                    .padding(horizontal = 12.dp, vertical = 6.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = if (isChecking) "Mengecek..." else "Cek Update",
                    style = CinemaType.MicroBadge.copy(
                        fontSize = 10.sp,
                        color = if (isChecking) CinemaColors.TextMuted else Color.White
                    )
                )
            }

            if (availableInfo != null) {
                Box(
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(CinemaColors.AppleYellowDim)
                        .border(0.75.dp, CinemaColors.AppleYellow.copy(alpha = 0.85f), CircleShape)
                        .clickable { onDownloadUpdate(availableInfo) }
                        .padding(horizontal = 14.dp, vertical = 6.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "Download ${availableInfo.tagName}",
                        style = CinemaType.MicroBadge.copy(
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                            color = CinemaColors.AppleYellow
                        )
                    )
                }
            }
        }
    }
}

@Composable
private fun HardwareInfoCard(rows: List<Pair<String, String>>) {
    val shape = RoundedCornerShape(16.dp)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(CinemaColors.PanelSurface.copy(alpha = 0.72f))
            .border(0.75.dp, CinemaColors.Hairline, shape)
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        rows.forEachIndexed { idx, (label, value) ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Top
            ) {
                Text(
                    text = label,
                    style = CinemaType.HudSubValue.copy(fontSize = 11.sp),
                    modifier = Modifier.weight(0.42f)
                )
                Text(
                    text = value,
                    style = CinemaType.HudValue.copy(
                        fontSize = 11.sp,
                        color = Color.White
                    ),
                    modifier = Modifier.weight(0.58f)
                )
            }
            if (idx != rows.lastIndex) {
                HorizontalDivider(color = CinemaColors.Hairline.copy(alpha = 0.5f))
            }
        }
    }
}
