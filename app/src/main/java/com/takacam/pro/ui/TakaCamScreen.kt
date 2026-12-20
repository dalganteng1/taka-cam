package com.takacam.pro.ui

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.ActivityInfo
import android.graphics.Bitmap
import android.hardware.display.DisplayManager
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.Display
import android.view.OrientationEventListener
import android.view.Surface
import android.view.ViewGroup
import androidx.camera.view.PreviewView
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Cameraswitch
import androidx.compose.material.icons.filled.NotificationsOff
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.takacam.pro.camera.ColorProfile
import com.takacam.pro.camera.ColorTemperatureMath
import com.takacam.pro.camera.OrientationPolicy
import com.takacam.pro.camera.ProCameraController
import com.takacam.pro.camera.ResolutionPolicy
import com.takacam.pro.camera.ZoomMath
import com.takacam.pro.data.MediaRepository
import com.takacam.pro.data.SettingsRepository
import com.takacam.pro.model.CameraHudState
import com.takacam.pro.model.FocusPeakingMode
import com.takacam.pro.model.FrameGuideMode
import com.takacam.pro.model.GridMode
import com.takacam.pro.model.LensFacingChoice
import com.takacam.pro.model.OrientationLock
import com.takacam.pro.model.ProCameraSettings
import com.takacam.pro.model.RecordedClip
import com.takacam.pro.model.ScrubDrawerTab
import com.takacam.pro.model.VideoBitrate
import com.takacam.pro.model.VideoResolution
import com.takacam.pro.ui.media.MediaGalleryScreen
import com.takacam.pro.ui.media.VideoPlayerScreen
import com.takacam.pro.ui.theme.CinemaColors
import com.takacam.pro.ui.theme.CinemaType
import com.takacam.pro.ui.theme.GlassBorderBrush
import com.takacam.pro.ui.theme.YellowGlassBorderBrush
import com.takacam.pro.ui.theme.appleGlass
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs

private sealed interface MediaOverlayState {
    data object Closed : MediaOverlayState
    data object Gallery : MediaOverlayState
    data class Player(val clip: RecordedClip) : MediaOverlayState
}

@Composable
fun TakaCamScreen(
    controller: ProCameraController,
    settingsRepository: SettingsRepository,
    mediaRepository: MediaRepository,
    settings: ProCameraSettings,
    hasAudioPermission: Boolean,
    hasDndPolicyAccess: Boolean,
    isDndActive: Boolean,
    onOpenDndSettings: () -> Unit,
    batteryPercent: Int,
    freeStorageGb: Float
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()

    val hudState by controller.hudState.collectAsState()
    val focusTapPoint by controller.focusTapPoint.collectAsState()
    val mediaRefreshTick by controller.mediaRefreshTick.collectAsState()

    var activeLens by remember { mutableStateOf(settings.defaultLens) }
    var activeRuler by remember { mutableStateOf<ScrubDrawerTab?>(null) }
    var showFilterStrip by remember { mutableStateOf(false) }
    var showSettings by remember { mutableStateOf(false) }
    var mediaState by remember { mutableStateOf<MediaOverlayState>(MediaOverlayState.Closed) }

    fun openExternalUrl(url: String) {
        runCatching {
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
        }
    }

    var clips by remember { mutableStateOf<List<RecordedClip>>(emptyList()) }
    var latestClipThumb by remember { mutableStateOf<Bitmap?>(null) }
    var localMediaReloadTick by remember { mutableLongStateOf(0L) }

    // Pinch-to-Zoom transient Apple Glass pill (auto-hides after 1.5s)
    var showZoomPill by remember { mutableStateOf(false) }
    var zoomPillTick by remember { mutableLongStateOf(0L) }

    LaunchedEffect(zoomPillTick) {
        if (zoomPillTick > 0L) {
            showZoomPill = true
            delay(1500L)
            showZoomPill = false
        }
    }

    val isMediaOverlayOpen = mediaState != MediaOverlayState.Closed

    val needsUnmirroredFrontPreview =
        activeLens == LensFacingChoice.FRONT && !settings.mirrorFrontPreview

    // COMPATIBLE (TextureView) guarantees exact 1:1 GPU aspect-ratio scaling inside Compose AndroidView
    // on Android 16 / HyperOS (zero vertical stretch in Portrait and zero SurfaceView hole-punch artifacts).
    val previewView = remember {
        PreviewView(context).apply {
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
            implementationMode = PreviewView.ImplementationMode.COMPATIBLE
            scaleType = PreviewView.ScaleType.FILL_CENTER
        }
    }

    // Bind camera ONLY when structural pipeline params change (NEVER on orientation/screenSize/isLandscape!)
    LaunchedEffect(
        activeLens,
        settings.resolution,
        settings.targetFps,
        settings.bitrate,
        settings.stabilizationEnabled
    ) {
        if (!hudState.isRecording && !hudState.isRecordingStarting) {
            controller.bindCamera(
                lifecycleOwner = lifecycleOwner,
                previewView = previewView,
                settings = settings,
                lensFacing = activeLens
            )
        }
    }

    val latestHudState by rememberUpdatedState(hudState)
    val latestSettings by rememberUpdatedState(settings)
    val displayManager = remember(context) {
        context.getSystemService(Context.DISPLAY_SERVICE) as? DisplayManager
    }
    var displayRotation by remember {
        mutableIntStateOf(
            displayManager?.getDisplay(Display.DEFAULT_DISPLAY)?.rotation ?: Surface.ROTATION_0
        )
    }

    // Sync targetRotation & live displayRotation on DisplayManager changes + OrientationEventListener.
    // Strictly ignores 180° Reverse Portrait and guards against ROMs that force ROTATION_180 so the
    // shutter button stays anchored to the physical bottom (USB-C) edge of the phone in every orientation.
    DisposableEffect(context, previewView) {
        val mainHandler = Handler(Looper.getMainLooper())
        val hostActivity = context as? Activity

        fun readCurrentDisplayRotation(): Int {
            return previewView.display?.rotation
                ?: displayManager?.getDisplay(Display.DEFAULT_DISPLAY)?.rotation
                ?: Surface.ROTATION_0
        }

        fun enforceNoUpsideDown(rotation: Int) {
            val act = hostActivity ?: return
            if (latestHudState.isRecording || latestHudState.isRecordingStarting) return
            if (rotation == Surface.ROTATION_180 &&
                latestSettings.orientationLock != OrientationLock.LANDSCAPE &&
                act.requestedOrientation != ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
            ) {
                act.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
            }
        }

        val initialRot = readCurrentDisplayRotation()
        displayRotation = initialRot
        enforceNoUpsideDown(initialRot)
        controller.updateTargetRotation(initialRot)

        val displayListener = object : DisplayManager.DisplayListener {
            override fun onDisplayAdded(displayId: Int) = Unit
            override fun onDisplayRemoved(displayId: Int) = Unit
            override fun onDisplayChanged(displayId: Int) {
                val targetId = previewView.display?.displayId ?: Display.DEFAULT_DISPLAY
                if (displayId == targetId) {
                    val currentRot = readCurrentDisplayRotation()
                    displayRotation = currentRot
                    enforceNoUpsideDown(currentRot)
                    controller.updateTargetRotation(currentRot)
                }
            }
        }
        displayManager?.registerDisplayListener(displayListener, mainHandler)

        var lastSensorBucket = -1
        val orientationListener = object : OrientationEventListener(context) {
            override fun onOrientationChanged(orientation: Int) {
                // Only accept Upright Portrait (0°), Landscape Right (90°), Landscape Left (270°).
                // Upside-down 180° (160..200°) and diagonal deadzones return null and are ignored.
                val bucket = OrientationPolicy.resolveSafeSensorBucket(orientation) ?: return
                if (bucket != lastSensorBucket) {
                    lastSensorBucket = bucket
                    val act = hostActivity
                    if (act != null &&
                        !latestHudState.isRecording &&
                        !latestHudState.isRecordingStarting &&
                        latestSettings.orientationLock == OrientationLock.AUTO &&
                        act.requestedOrientation != ActivityInfo.SCREEN_ORIENTATION_SENSOR
                    ) {
                        act.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR
                    }
                    val currentRot = readCurrentDisplayRotation()
                    displayRotation = currentRot
                    controller.updateTargetRotation(currentRot)
                    // Secondary sync after display rotation animation settles (handles 90° <-> 270° flips reliably)
                    mainHandler.postDelayed({
                        val settledRot = readCurrentDisplayRotation()
                        displayRotation = settledRot
                        enforceNoUpsideDown(settledRot)
                        controller.updateTargetRotation(settledRot)
                    }, 180L)
                }
            }
        }
        if (orientationListener.canDetectOrientation()) {
            orientationListener.enable()
        }

        onDispose {
            displayManager?.unregisterDisplayListener(displayListener)
            orientationListener.disable()
        }
    }

    // Update lightweight analyzer flags & Hardware ISP color profile with ZERO rebind
    LaunchedEffect(
        settings.histogramEnabled,
        settings.focusPeakingMode,
        settings.zebraEnabled,
        settings.zebraThresholdPercent,
        settings.colorProfile
    ) {
        controller.updateAnalyzerSettings(settings)
    }

    // Pause ImageAnalysis & idle AudioRecord when In-App Gallery or Video Player is open.
    // IMPORTANT: Do NOT key on hudState.isRecording here! ProCameraController owns recording
    // audio mutual exclusion (suspendForRecording + 150ms post-Finalize resumeAfterRecording).
    LaunchedEffect(isMediaOverlayOpen, settings.audioSource, hasAudioPermission) {
        controller.setAnalyzerPaused(isMediaOverlayOpen)
        controller.setPreviewAudioPaused(isMediaOverlayOpen)
        if (isMediaOverlayOpen) {
            controller.audioLevelMonitor.stopIdleMonitoring()
        } else if (hasAudioPermission && !controller.audioLevelMonitor.isRecordingActive) {
            controller.audioLevelMonitor.startIdleMonitoring(
                source = settings.audioSource,
                hasRecordAudioPermission = true
            )
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            controller.audioLevelMonitor.stopAll()
        }
    }

    // Auto-clear transient status notice
    LaunchedEffect(hudState.statusNotice) {
        if (hudState.statusNotice != null) {
            delay(2800L)
            controller.clearStatusNotice()
        }
    }

    // Load clips & latest real thumbnail from DCIM/TakaCam on start, after each recording, or after delete
    LaunchedEffect(mediaRefreshTick, localMediaReloadTick) {
        val loaded = mediaRepository.loadTakaCamClips()
        clips = loaded
        val firstUri = loaded.firstOrNull()?.uri ?: hudState.lastRecordedUri
        latestClipThumb = if (firstUri != null) {
            mediaRepository.loadThumbnail(firstUri)
        } else {
            null
        }
    }

    val overlayMirrorHorizontal =
        hudState.activeLens == LensFacingChoice.FRONT && settings.mirrorFrontPreview
    val latestNeedsUnmirroredFront by rememberUpdatedState(needsUnmirroredFrontPreview)

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
    ) {
        // Drive layout orientation strictly from live BoxWithConstraints dimensions (never stale Configuration!)
        val isLandscape = maxWidth > maxHeight
        val shutterOnLeftEdge = OrientationPolicy.isShutterOnLeftEdgeInLandscape(displayRotation)

        // Sync display targetRotation on orientation flip ONLY when idle (ZERO churn during recording!)
        LaunchedEffect(isLandscape) {
            val rot = previewView.display?.rotation
                ?: displayManager?.getDisplay(Display.DEFAULT_DISPLAY)?.rotation
                ?: Surface.ROTATION_0
            displayRotation = rot
            if (!latestHudState.isRecording && !latestHudState.isRecordingStarting) {
                controller.updateTargetRotation(rot)
            }
        }

        // 1. PERMANENT ROOT PreviewView (NEVER inside isLandscape / isRecording / screenMode branches!)
        // Isolated composable prevents SurfaceView relayout/update churn during recording.
        RootCameraPreviewSurface(
            previewView = previewView,
            mirrorHorizontal = needsUnmirroredFrontPreview
        )

        // 1b. Overlays & Unified Multi-Touch Gesture Surface (above PreviewView, below HUD controls)
        Box(modifier = Modifier.fillMaxSize()) {

            // 2. Focus Peaking & Zebra Overlays (isolated collector -> zero root recomposition!)
            LiveTelemetryBitmapOverlays(
                controller = controller,
                mirrorHorizontal = overlayMirrorHorizontal
            )

            // 3. Independent Yellow 4:3 Frame + Independent Yellow 3x3 Grid
            FrameGuideAndGridOverlay(
                frameGuideMode = settings.frameGuideMode,
                maskOpacity = settings.guideMaskOpacity,
                gridMode = settings.gridMode
            )

            // 4. Feather-light vertical edge scrims (ZERO opaque black bars)
            ViewfinderEdgeScrims()

            // 5. Minimal Apple Yellow Rounded-Square Tap-to-Focus Reticle
            FocusReticleOverlay(tapPoint = focusTapPoint)

            // 6. Subtle Apple Red REC Tally Border
            RecTallyBorder(isRecording = hudState.isRecording)

            // 6b. Unified multi-touch gesture surface (above AndroidView, below HUD controls)
            // Handles two-finger pinch-to-zoom and single-finger tap-to-focus with ZERO conflict.
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .pointerInput(Unit) {
                        awaitEachGesture {
                            val down = awaitFirstDown(requireUnconsumed = false)
                            val downPosition = down.position
                            val downUptimeMs = SystemClock.uptimeMillis()
                            val touchSlop = viewConfiguration.touchSlop

                            var wasMultiTouch = false
                            var movedTooFar = false
                            var previousPressedCount = 1
                            var runningZoom = latestHudState.currentZoomRatio

                            while (true) {
                                val event = awaitPointerEvent()
                                val pressedChanges = event.changes.filter { it.pressed }
                                val pressedCount = pressedChanges.size

                                if (pressedCount == 0) {
                                    if (!wasMultiTouch && !movedTooFar) {
                                        val anyConsumed = event.changes.any { it.isConsumed }
                                        val elapsedMs = SystemClock.uptimeMillis() - downUptimeMs
                                        if (!anyConsumed && elapsedMs <= 500L) {
                                            controller.tapToFocus(
                                                xPx = downPosition.x,
                                                yPx = downPosition.y,
                                                viewWidth = size.width.toFloat(),
                                                viewHeight = size.height.toFloat(),
                                                isPreviewHorizontallyFlipped = latestNeedsUnmirroredFront
                                            )
                                        }
                                    }
                                    break
                                }

                                if (pressedCount >= 2) {
                                    if (!wasMultiTouch) {
                                        wasMultiTouch = true
                                        runningZoom = latestHudState.currentZoomRatio
                                    }
                                    if (previousPressedCount == pressedCount) {
                                        val zoomChange = event.calculateZoom()
                                        if (zoomChange.isFinite() && abs(zoomChange - 1f) > 0.001f) {
                                            val caps = latestHudState.capabilities
                                            val minZ = caps.minZoomRatio.coerceAtLeast(0.5f)
                                            val maxZ = ZoomMath.effectiveMaxZoom(minZ, caps.maxZoomRatio)
                                            runningZoom = (runningZoom * zoomChange).coerceIn(minZ, maxZ)
                                            controller.setZoomRatio(runningZoom)
                                            zoomPillTick++
                                        }
                                    }
                                    event.changes.forEach { change ->
                                        if (change.positionChanged()) {
                                            change.consume()
                                        }
                                    }
                                } else if (!wasMultiTouch) {
                                    val active = pressedChanges.first()
                                    val dist = (active.position - downPosition).getDistance()
                                    if (dist > touchSlop) {
                                        movedTooFar = true
                                    }
                                }

                                previousPressedCount = pressedCount
                            }
                        }
                    }
            )
        }

        // 7. Apple Liquid Glass Floating Camera HUD
        if (!isMediaOverlayOpen) {
            if (isLandscape) {
                LandscapeAppleGlassHud(
                    shutterOnLeftEdge = shutterOnLeftEdge,
                    hudState = hudState,
                    settings = settings,
                    isDndActive = isDndActive,
                    batteryPercent = batteryPercent,
                    freeStorageGb = freeStorageGb,
                    activeRuler = activeRuler,
                    showFilterStrip = showFilterStrip,
                    showZoomPill = showZoomPill,
                    latestClipThumb = latestClipThumb,
                    onToggleRuler = { tab ->
                        showFilterStrip = false
                        activeRuler = if (activeRuler == tab) null else tab
                    },
                    onToggleFilterStrip = {
                        activeRuler = null
                        showFilterStrip = !showFilterStrip
                    },
                    onSelectColorProfile = { profile ->
                        controller.applyColorProfile(profile)
                        scope.launch { settingsRepository.setColorProfile(profile) }
                    },
                    onToggle43 = {
                        val next = if (settings.frameGuideMode == FrameGuideMode.CRT_4_3) {
                            FrameGuideMode.OFF
                        } else {
                            FrameGuideMode.CRT_4_3
                        }
                        scope.launch { settingsRepository.setFrameGuideMode(next) }
                    },
                    onToggleGrid = {
                        val next = if (settings.gridMode == GridMode.OFF) {
                            GridMode.THIRDS
                        } else {
                            GridMode.OFF
                        }
                        scope.launch { settingsRepository.setGridMode(next) }
                    },
                    onCyclePeaking = {
                        val next = when (settings.focusPeakingMode) {
                            FocusPeakingMode.OFF -> FocusPeakingMode.RED
                            FocusPeakingMode.RED -> FocusPeakingMode.CYAN
                            FocusPeakingMode.CYAN -> FocusPeakingMode.OFF
                        }
                        scope.launch { settingsRepository.setFocusPeakingMode(next) }
                    },
                    onToggleZebra = {
                        scope.launch { settingsRepository.setZebraEnabled(!settings.zebraEnabled) }
                    },
                    onFlipLens = {
                        if (!hudState.isRecording) {
                            showZoomPill = false
                            activeLens = if (activeLens == LensFacingChoice.REAR) {
                                LensFacingChoice.FRONT
                            } else {
                                LensFacingChoice.REAR
                            }
                        }
                    },
                    onDirectZoomRatio = { ratio ->
                        controller.setZoomRatio(ratio)
                        zoomPillTick++
                    },
                    onRecordToggle = {
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        activeRuler = null
                        showFilterStrip = false
                        if (!hudState.isRecording && !hudState.isRecordingStarting) {
                            (context as? Activity)?.requestedOrientation =
                                ActivityInfo.SCREEN_ORIENTATION_LOCKED
                        }
                        controller.toggleRecording(settings)
                    },
                    onOpenGallery = {
                        if (!hudState.isRecording) {
                            activeRuler = null
                            showFilterStrip = false
                            localMediaReloadTick++
                            mediaState = MediaOverlayState.Gallery
                        }
                    },
                    onOpenSettings = {
                        activeRuler = null
                        showFilterStrip = false
                        showSettings = true
                    },
                    controller = controller,
                    settingsRepository = settingsRepository
                )
            } else {
                PortraitAppleGlassHud(
                    hudState = hudState,
                    settings = settings,
                    isDndActive = isDndActive,
                    batteryPercent = batteryPercent,
                    freeStorageGb = freeStorageGb,
                    activeRuler = activeRuler,
                    showFilterStrip = showFilterStrip,
                    showZoomPill = showZoomPill,
                    latestClipThumb = latestClipThumb,
                    onToggleRuler = { tab ->
                        showFilterStrip = false
                        activeRuler = if (activeRuler == tab) null else tab
                    },
                    onToggleFilterStrip = {
                        activeRuler = null
                        showFilterStrip = !showFilterStrip
                    },
                    onSelectColorProfile = { profile ->
                        controller.applyColorProfile(profile)
                        scope.launch { settingsRepository.setColorProfile(profile) }
                    },
                    onToggle43 = {
                        val next = if (settings.frameGuideMode == FrameGuideMode.CRT_4_3) {
                            FrameGuideMode.OFF
                        } else {
                            FrameGuideMode.CRT_4_3
                        }
                        scope.launch { settingsRepository.setFrameGuideMode(next) }
                    },
                    onToggleGrid = {
                        val next = if (settings.gridMode == GridMode.OFF) {
                            GridMode.THIRDS
                        } else {
                            GridMode.OFF
                        }
                        scope.launch { settingsRepository.setGridMode(next) }
                    },
                    onCyclePeaking = {
                        val next = when (settings.focusPeakingMode) {
                            FocusPeakingMode.OFF -> FocusPeakingMode.RED
                            FocusPeakingMode.RED -> FocusPeakingMode.CYAN
                            FocusPeakingMode.CYAN -> FocusPeakingMode.OFF
                        }
                        scope.launch { settingsRepository.setFocusPeakingMode(next) }
                    },
                    onToggleZebra = {
                        scope.launch { settingsRepository.setZebraEnabled(!settings.zebraEnabled) }
                    },
                    onFlipLens = {
                        if (!hudState.isRecording) {
                            showZoomPill = false
                            activeLens = if (activeLens == LensFacingChoice.REAR) {
                                LensFacingChoice.FRONT
                            } else {
                                LensFacingChoice.REAR
                            }
                        }
                    },
                    onDirectZoomRatio = { ratio ->
                        controller.setZoomRatio(ratio)
                        zoomPillTick++
                    },
                    onRecordToggle = {
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        activeRuler = null
                        showFilterStrip = false
                        if (!hudState.isRecording && !hudState.isRecordingStarting) {
                            (context as? Activity)?.requestedOrientation =
                                ActivityInfo.SCREEN_ORIENTATION_LOCKED
                        }
                        controller.toggleRecording(settings)
                    },
                    onOpenGallery = {
                        if (!hudState.isRecording) {
                            activeRuler = null
                            showFilterStrip = false
                            localMediaReloadTick++
                            mediaState = MediaOverlayState.Gallery
                        }
                    },
                    onOpenSettings = {
                        activeRuler = null
                        showFilterStrip = false
                        showSettings = true
                    },
                    controller = controller,
                    settingsRepository = settingsRepository
                )
            }
        }

        // 8. Transient Floating Glass Status Toast (clean unobtrusive notification only)
        val activeNotice = hudState.statusNotice
        if (activeNotice != null && !isMediaOverlayOpen) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .windowInsetsPadding(WindowInsets.displayCutout)
                    .padding(top = if (isLandscape) 56.dp else 132.dp)
                    .appleGlass(shape = CircleShape, fillColor = Color(0x70121216))
                    .padding(horizontal = 14.dp, vertical = 6.dp)
            ) {
                Text(
                    text = activeNotice,
                    style = CinemaType.MicroBadge.copy(
                        color = CinemaColors.AppleYellow,
                        fontSize = 10.5.sp
                    )
                )
            }
        }

        // 9. Apple Glass Pro Settings Modal
        if (showSettings && !isMediaOverlayOpen) {
            ProSettingsModal(
                isLandscape = isLandscape,
                settings = settings,
                hudState = hudState,
                onSetResolution = { res ->
                    scope.launch {
                        settingsRepository.setResolution(res)
                        if (res == VideoResolution.UHD_4K && settings.bitrate.mbps < 35) {
                            settingsRepository.setBitrate(VideoBitrate.MBPS_50)
                        }
                    }
                },
                onSetTargetFps = { scope.launch { settingsRepository.setTargetFps(it) } },
                onSetBitrate = { scope.launch { settingsRepository.setBitrate(it) } },
                onSetStabilization = { scope.launch { settingsRepository.setStabilizationEnabled(it) } },
                onSetMirrorFront = { scope.launch { settingsRepository.setMirrorFrontPreview(it) } },
                onSetDefaultLens = {
                    activeLens = it
                    scope.launch { settingsRepository.setDefaultLens(it) }
                },
                onSetOrientationLock = { scope.launch { settingsRepository.setOrientationLock(it) } },
                onSetFrameGuide = { scope.launch { settingsRepository.setFrameGuideMode(it) } },
                onSetGuideMaskOpacity = { scope.launch { settingsRepository.setGuideMaskOpacity(it) } },
                onSetGridMode = { scope.launch { settingsRepository.setGridMode(it) } },
                onSetFocusPeaking = { scope.launch { settingsRepository.setFocusPeakingMode(it) } },
                onSetZebraEnabled = { scope.launch { settingsRepository.setZebraEnabled(it) } },
                onSetZebraThreshold = { scope.launch { settingsRepository.setZebraThresholdPercent(it) } },
                onSetHistogramEnabled = { scope.launch { settingsRepository.setHistogramEnabled(it) } },
                onSetAudioSource = { scope.launch { settingsRepository.setAudioSource(it) } },
                onSetColorProfile = { profile ->
                    controller.applyColorProfile(profile)
                    scope.launch { settingsRepository.setColorProfile(profile) }
                },
                hasDndPolicyAccess = hasDndPolicyAccess,
                isDndActive = isDndActive,
                onSetAutoBlockNotifications = { enabled ->
                    scope.launch { settingsRepository.setAutoBlockNotifications(enabled) }
                },
                onOpenDndSettings = onOpenDndSettings,
                onOpenReleasesPage = {
                    openExternalUrl("https://github.com/rivaldovasco/taka-cam/releases/latest")
                },
                onDismiss = { showSettings = false }
            )
        }

        // 10. In-App Media Gallery & Built-In Video Player Overlays
        when (val currentMedia = mediaState) {
            MediaOverlayState.Closed -> Unit
            MediaOverlayState.Gallery -> {
                MediaGalleryScreen(
                    clips = clips,
                    mediaRepository = mediaRepository,
                    isLandscape = isLandscape,
                    onSelectClip = { clip ->
                        mediaState = MediaOverlayState.Player(clip)
                    },
                    onBack = {
                        mediaState = MediaOverlayState.Closed
                    }
                )
            }
            is MediaOverlayState.Player -> {
                VideoPlayerScreen(
                    clip = currentMedia.clip,
                    initialGuide43Enabled = settings.frameGuideMode == FrameGuideMode.CRT_4_3,
                    onDeleted = {
                        mediaRepository.evictThumbnail(currentMedia.clip.uri)
                        localMediaReloadTick++
                        mediaState = MediaOverlayState.Gallery
                    },
                    onBack = {
                        mediaState = MediaOverlayState.Gallery
                    }
                )
            }
        }
    }
}

@Composable
private fun LiveTelemetryBitmapOverlays(
    controller: ProCameraController,
    mirrorHorizontal: Boolean
) {
    val telemetry by controller.telemetry.collectAsState()
    if (telemetry.peakingBitmap != null || telemetry.zebraBitmap != null) {
        TelemetryBitmapOverlays(
            telemetry = telemetry,
            mirrorHorizontal = mirrorHorizontal
        )
    }
}

@Composable
private fun RootCameraPreviewSurface(
    previewView: PreviewView,
    mirrorHorizontal: Boolean
) {
    AndroidView(
        factory = { previewView },
        modifier = if (mirrorHorizontal) {
            Modifier
                .fillMaxSize()
                .graphicsLayer { scaleX = -1f }
        } else {
            Modifier.fillMaxSize()
        }
    )
}

@Composable
private fun LandscapeAppleGlassHud(
    shutterOnLeftEdge: Boolean,
    hudState: CameraHudState,
    settings: ProCameraSettings,
    isDndActive: Boolean,
    batteryPercent: Int,
    freeStorageGb: Float,
    activeRuler: ScrubDrawerTab?,
    showFilterStrip: Boolean,
    showZoomPill: Boolean,
    latestClipThumb: Bitmap?,
    onToggleRuler: (ScrubDrawerTab) -> Unit,
    onToggleFilterStrip: () -> Unit,
    onSelectColorProfile: (ColorProfile) -> Unit,
    onToggle43: () -> Unit,
    onToggleGrid: () -> Unit,
    onCyclePeaking: () -> Unit,
    onToggleZebra: () -> Unit,
    onFlipLens: () -> Unit,
    onDirectZoomRatio: (Float) -> Unit,
    onRecordToggle: () -> Unit,
    onOpenGallery: () -> Unit,
    onOpenSettings: () -> Unit,
    controller: ProCameraController,
    settingsRepository: SettingsRepository
) {
    val scope = rememberCoroutineScope()
    val zoomMin = hudState.capabilities.minZoomRatio.coerceAtLeast(0.5f)
    val zoomMax = ZoomMath.effectiveMaxZoom(zoomMin, hudState.capabilities.maxZoomRatio)

    Box(
        modifier = Modifier
            .fillMaxSize()
            .windowInsetsPadding(WindowInsets.displayCutout)
    ) {
        // TOP FLOATING TRANSLUCENT CAPSULES (Clear 84.dp shutter rail margin on whichever edge holds USB-C bottom!)
        Row(
            modifier = Modifier
                .align(Alignment.TopStart)
                .fillMaxWidth()
                .padding(
                    start = if (shutterOnLeftEdge) 84.dp else 14.dp,
                    end = if (shutterOnLeftEdge) 14.dp else 84.dp,
                    top = 12.dp
                ),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                FormatGlassPill(
                    hudState = hudState,
                    settings = settings,
                    isDndActive = isDndActive,
                    active = activeRuler == ScrubDrawerTab.FPS,
                    onClick = { onToggleRuler(ScrubDrawerTab.FPS) }
                )
                TimecodeGlassPill(
                    isRecording = hudState.isRecording,
                    elapsedNs = hudState.recordingDurationNs
                )
            }

            ManualControlsGlassPill(
                hudState = hudState,
                activeRuler = activeRuler,
                onToggleRuler = onToggleRuler
            )
        }

        // VERTICAL GLASS TOOL CAPSULE (Always opposite the shutter rail — earpiece/top side of phone)
        ToolCapsule(
            vertical = true,
            is43Active = settings.frameGuideMode == FrameGuideMode.CRT_4_3,
            isGridActive = settings.gridMode != GridMode.OFF,
            isPeakActive = settings.focusPeakingMode != FocusPeakingMode.OFF,
            isZebActive = settings.zebraEnabled,
            onToggle43 = onToggle43,
            onToggleGrid = onToggleGrid,
            onCyclePeaking = onCyclePeaking,
            onToggleZebra = onToggleZebra,
            modifier = Modifier
                .align(if (shutterOnLeftEdge) Alignment.CenterEnd else Alignment.CenterStart)
                .padding(
                    start = if (shutterOnLeftEdge) 0.dp else 14.dp,
                    end = if (shutterOnLeftEdge) 14.dp else 0.dp
                )
        )

        // FLOATING SHUTTER RAIL — Permanently anchored to physical bottom (USB-C) edge of the phone!
        Column(
            modifier = Modifier
                .align(if (shutterOnLeftEdge) Alignment.CenterStart else Alignment.CenterEnd)
                .padding(
                    start = if (shutterOnLeftEdge) 12.dp else 0.dp,
                    end = if (shutterOnLeftEdge) 0.dp else 12.dp
                ),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            FilterGlassButton(
                activeProfile = settings.colorProfile,
                isOpen = showFilterStrip,
                onClick = onToggleFilterStrip
            )
            FlipCameraGlassButton(
                enabled = !hudState.isRecording,
                onClick = onFlipLens
            )
            AppleTransparentShutterButton(
                isRecording = hudState.isRecording,
                onClick = onRecordToggle
            )
            LatestClipThumbnailButton(
                thumb = latestClipThumb,
                enabled = !hudState.isRecording,
                onClick = onOpenGallery
            )
            SettingsGlassButton(onClick = onOpenSettings)
        }

        // ICONIC APPLE CAMERA FLOATING ZOOM BADGE (cleanly beside REC, clear of 4:3 center face)
        ZoomGlassBadge(
            zoomRatio = hudState.currentZoomRatio,
            minZoom = zoomMin,
            maxZoom = zoomMax,
            isZoomRulerOpen = activeRuler == ScrubDrawerTab.ZOOM,
            dragVertical = true,
            onTap = { onToggleRuler(ScrubDrawerTab.ZOOM) },
            onDirectZoomRatio = onDirectZoomRatio,
            modifier = Modifier
                .align(if (shutterOnLeftEdge) Alignment.CenterStart else Alignment.CenterEnd)
                .padding(
                    start = if (shutterOnLeftEdge) 84.dp else 0.dp,
                    end = if (shutterOnLeftEdge) 0.dp else 84.dp
                )
        )

        // TRANSIENT ZOOM PILL (shown while pinching/dragging when Zoom ruler isn't already open)
        AnimatedVisibility(
            visible = showZoomPill && activeRuler != ScrubDrawerTab.ZOOM,
            enter = fadeIn(tween(140)),
            exit = fadeOut(tween(240)),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(
                    bottom = if (activeRuler != null || showFilterStrip) 130.dp else 56.dp,
                    start = if (shutterOnLeftEdge) 74.dp else 0.dp,
                    end = if (shutterOnLeftEdge) 0.dp else 74.dp
                )
        ) {
            ZoomGlassPill(zoomRatio = hudState.currentZoomRatio)
        }

        // TRANSPARENT FLOATING STEPLESS RULER OR 8-FILTER STRIP (above bottom telemetry pills)
        if (activeRuler != null || showFilterStrip) {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .padding(
                        start = if (shutterOnLeftEdge) 86.dp else 72.dp,
                        end = if (shutterOnLeftEdge) 72.dp else 86.dp,
                        bottom = 52.dp
                    )
            ) {
                activeRuler?.let { tab ->
                    SteplessRulerControl(
                        tab = tab,
                        hudState = hudState,
                        settings = settings,
                        onSelectFps = { fps -> scope.launch { settingsRepository.setTargetFps(fps) } },
                        onSetExposureAuto = { controller.setManualExposureAuto(it) },
                        onSetShutterNs = { ns, throttled -> controller.setManualShutterNs(ns, throttled) },
                        onSetIso = { iso, throttled -> controller.setManualIso(iso, throttled) },
                        onSetWbAuto = { controller.setManualWbAuto(it) },
                        onSetWb = { k, t, throttled -> controller.setManualWb(k, t, throttled) },
                        onSetManualFocusEnabled = { controller.setManualFocusEnabled(it) },
                        onSetFocusDiopter = { d, throttled -> controller.setManualFocusDiopter(d, throttled) },
                        onSetZoomRatio = { controller.setZoomRatio(it) },
                        onResetZoom = { controller.resetZoom() },
                        onClose = { onToggleRuler(tab) }
                    )
                }

                if (showFilterStrip) {
                    FilterStripControl(
                        activeProfile = settings.colorProfile,
                        supportsTonemapCurve = hudState.capabilities.ispColorCapabilities.supportsTonemapCurve,
                        onSelectProfile = onSelectColorProfile,
                        onClose = onToggleFilterStrip
                    )
                }
            }
        }

        // BOTTOM FLOATING TELEMETRY PILLS (isolated state collectors + balanced 84.dp shutter clearance)
        LiveBottomLeftTelemetryPill(
            controller = controller,
            histogramEnabled = settings.histogramEnabled,
            isThreeUseCaseMode = hudState.isThreeUseCaseMode,
            batteryPercent = batteryPercent,
            freeStorageGb = freeStorageGb,
            compact = false,
            modifier = Modifier
                .align(Alignment.BottomStart)
                .padding(
                    start = if (shutterOnLeftEdge) 84.dp else 14.dp,
                    bottom = 12.dp
                )
        )

        LiveBottomRightAudioPill(
            controller = controller,
            audioWarning = hudState.audioWarning,
            compact = false,
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(
                    end = if (shutterOnLeftEdge) 14.dp else 84.dp,
                    bottom = 12.dp
                )
        )
    }
}

@Composable
private fun PortraitAppleGlassHud(
    hudState: CameraHudState,
    settings: ProCameraSettings,
    isDndActive: Boolean,
    batteryPercent: Int,
    freeStorageGb: Float,
    activeRuler: ScrubDrawerTab?,
    showFilterStrip: Boolean,
    showZoomPill: Boolean,
    latestClipThumb: Bitmap?,
    onToggleRuler: (ScrubDrawerTab) -> Unit,
    onToggleFilterStrip: () -> Unit,
    onSelectColorProfile: (ColorProfile) -> Unit,
    onToggle43: () -> Unit,
    onToggleGrid: () -> Unit,
    onCyclePeaking: () -> Unit,
    onToggleZebra: () -> Unit,
    onFlipLens: () -> Unit,
    onDirectZoomRatio: (Float) -> Unit,
    onRecordToggle: () -> Unit,
    onOpenGallery: () -> Unit,
    onOpenSettings: () -> Unit,
    controller: ProCameraController,
    settingsRepository: SettingsRepository
) {
    val scope = rememberCoroutineScope()
    val zoomMin = hudState.capabilities.minZoomRatio.coerceAtLeast(0.5f)
    val zoomMax = ZoomMath.effectiveMaxZoom(zoomMin, hudState.capabilities.maxZoomRatio)

    Box(
        modifier = Modifier
            .fillMaxSize()
            .windowInsetsPadding(WindowInsets.displayCutout)
    ) {
        // TOP FLOATING CAPSULES (Clears punch-hole cutout & camera dot cleanly!)
        Column(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                .padding(start = 14.dp, end = 14.dp, top = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                FormatGlassPill(
                    hudState = hudState,
                    settings = settings,
                    isDndActive = isDndActive,
                    active = activeRuler == ScrubDrawerTab.FPS,
                    onClick = { onToggleRuler(ScrubDrawerTab.FPS) }
                )
                TimecodeGlassPill(
                    isRecording = hudState.isRecording,
                    elapsedNs = hudState.recordingDurationNs
                )
            }

            ManualControlsGlassPill(
                hudState = hudState,
                activeRuler = activeRuler,
                onToggleRuler = onToggleRuler
            )

            // Horizontal Tool Capsule near top in Portrait (4:3, Grid, Peak, Zeb)
            ToolCapsule(
                vertical = false,
                is43Active = settings.frameGuideMode == FrameGuideMode.CRT_4_3,
                isGridActive = settings.gridMode != GridMode.OFF,
                isPeakActive = settings.focusPeakingMode != FocusPeakingMode.OFF,
                isZebActive = settings.zebraEnabled,
                onToggle43 = onToggle43,
                onToggleGrid = onToggleGrid,
                onCyclePeaking = onCyclePeaking,
                onToggleZebra = onToggleZebra
            )
        }

        // BOTTOM FLOATING DECK (Mathematically symmetric bottom controls + isolated telemetry collectors)
        Column(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .padding(start = 14.dp, end = 14.dp, bottom = 20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            AnimatedVisibility(
                visible = showZoomPill && activeRuler != ScrubDrawerTab.ZOOM,
                enter = fadeIn(tween(140)),
                exit = fadeOut(tween(240))
            ) {
                ZoomGlassPill(zoomRatio = hudState.currentZoomRatio)
            }

            activeRuler?.let { tab ->
                SteplessRulerControl(
                    tab = tab,
                    hudState = hudState,
                    settings = settings,
                    onSelectFps = { fps -> scope.launch { settingsRepository.setTargetFps(fps) } },
                    onSetExposureAuto = { controller.setManualExposureAuto(it) },
                    onSetShutterNs = { ns, throttled -> controller.setManualShutterNs(ns, throttled) },
                    onSetIso = { iso, throttled -> controller.setManualIso(iso, throttled) },
                    onSetWbAuto = { controller.setManualWbAuto(it) },
                    onSetWb = { k, t, throttled -> controller.setManualWb(k, t, throttled) },
                    onSetManualFocusEnabled = { controller.setManualFocusEnabled(it) },
                    onSetFocusDiopter = { d, throttled -> controller.setManualFocusDiopter(d, throttled) },
                    onSetZoomRatio = { controller.setZoomRatio(it) },
                    onResetZoom = { controller.resetZoom() },
                    onClose = { onToggleRuler(tab) }
                )
            }

            if (showFilterStrip) {
                FilterStripControl(
                    activeProfile = settings.colorProfile,
                    supportsTonemapCurve = hudState.capabilities.ispColorCapabilities.supportsTonemapCurve,
                    onSelectProfile = onSelectColorProfile,
                    onClose = onToggleFilterStrip
                )
            }

            // Bottom Floating Telemetry Pills (matched height, isolated collectors)
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                LiveBottomLeftTelemetryPill(
                    controller = controller,
                    histogramEnabled = settings.histogramEnabled,
                    isThreeUseCaseMode = hudState.isThreeUseCaseMode,
                    batteryPercent = batteryPercent,
                    freeStorageGb = freeStorageGb,
                    compact = true
                )
                LiveBottomRightAudioPill(
                    controller = controller,
                    audioWarning = hudState.audioWarning,
                    compact = true
                )
            }

            // Iconic Apple Camera Floating Zoom Badge (dead-center above REC)
            ZoomGlassBadge(
                zoomRatio = hudState.currentZoomRatio,
                minZoom = zoomMin,
                maxZoom = zoomMax,
                isZoomRulerOpen = activeRuler == ScrubDrawerTab.ZOOM,
                dragVertical = false,
                onTap = { onToggleRuler(ScrubDrawerTab.ZOOM) },
                onDirectZoomRatio = onDirectZoomRatio
            )

            // Perfectly Symmetric 5-Button Control Row: REC mathematically dead-center!
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 2.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceEvenly
                ) {
                    LatestClipThumbnailButton(
                        thumb = latestClipThumb,
                        enabled = !hudState.isRecording,
                        onClick = onOpenGallery
                    )
                    FlipCameraGlassButton(
                        enabled = !hudState.isRecording,
                        onClick = onFlipLens
                    )
                }

                AppleTransparentShutterButton(
                    isRecording = hudState.isRecording,
                    onClick = onRecordToggle
                )

                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceEvenly
                ) {
                    FilterGlassButton(
                        activeProfile = settings.colorProfile,
                        isOpen = showFilterStrip,
                        onClick = onToggleFilterStrip
                    )
                    SettingsGlassButton(onClick = onOpenSettings)
                }
            }
        }
    }
}

// =========================================================================
// APPLE LIQUID GLASS HUD COMPONENTS
// =========================================================================

@Composable
private fun FormatGlassPill(
    hudState: CameraHudState,
    settings: ProCameraSettings,
    isDndActive: Boolean,
    active: Boolean,
    onClick: () -> Unit
) {
    val caps = hudState.capabilities
    val dotColor = if (caps.isTrueCfr) CinemaColors.AppleGreen else CinemaColors.AppleYellow
    val profileTag = settings.colorProfile.shortName
    val boundResLabel = hudState.actualVideoResolution?.let {
        ResolutionPolicy.formatActualResolutionBadge(it.width, it.height)
    } ?: caps.activeResolution.shortLabel
    val label = "$boundResLabel · ${settings.targetFps.fps} · $profileTag"

    Row(
        modifier = Modifier
            .appleGlass(
                shape = CircleShape,
                borderBrush = if (active) YellowGlassBorderBrush else GlassBorderBrush
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 11.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Box(
            modifier = Modifier
                .size(6.dp)
                .clip(CircleShape)
                .background(dotColor)
        )
        Text(
            text = label,
            style = CinemaType.MicroBadge.copy(
                fontSize = 11.sp,
                color = if (active) CinemaColors.AppleYellow else Color.White
            )
        )
        if (isDndActive) {
            Icon(
                imageVector = Icons.Default.NotificationsOff,
                contentDescription = "DND Aktif",
                tint = Color.White.copy(alpha = 0.78f),
                modifier = Modifier.size(11.dp)
            )
        }
    }
}

@Composable
private fun TimecodeGlassPill(
    isRecording: Boolean,
    elapsedNs: Long
) {
    val timecode = ColorTemperatureMath.formatTimecodeHms(elapsedNs)
    val fill = if (isRecording) CinemaColors.AppleRedPill else CinemaColors.GlassFill

    Row(
        modifier = Modifier
            .appleGlass(shape = CircleShape, fillColor = fill)
            .padding(horizontal = 11.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Box(
            modifier = Modifier
                .size(6.dp)
                .clip(CircleShape)
                .background(if (isRecording) Color.White else CinemaColors.AppleRed.copy(alpha = 0.85f))
        )
        Text(
            text = timecode,
            style = CinemaType.Timecode.copy(
                fontSize = 12.sp,
                color = Color.White
            )
        )
    }
}

/**
 * Single rounded Apple Glass pill containing 4 bare typographic cells:
 * SHUTTER · ISO · WB · FOCUS.
 * Active item turns Apple Yellow #FFD60A text ONLY (ZERO inner box!).
 */
@Composable
private fun ManualControlsGlassPill(
    hudState: CameraHudState,
    activeRuler: ScrubDrawerTab?,
    onToggleRuler: (ScrubDrawerTab) -> Unit
) {
    val activeShutterNs = if (hudState.isManualExposure) hudState.manualShutterNs else hudState.liveShutterNs
    val activeIso = if (hudState.isManualExposure) hudState.manualIso else hudState.liveIso
    val wbText = if (hudState.isManualWb) "${hudState.manualKelvin}K" else "AUTO"
    val focusText = if (hudState.isManualFocus) {
        if (hudState.manualFocusDiopter < 0.08f) "∞" else String.format("%.1fD", hudState.manualFocusDiopter)
    } else {
        "AF"
    }

    Row(
        modifier = Modifier
            .appleGlass(shape = CircleShape)
            .padding(horizontal = 12.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        BareManualCell(
            label = "SHUTTER",
            value = ColorTemperatureMath.formatShutterFraction(activeShutterNs),
            highlighted = activeRuler == ScrubDrawerTab.SHUTTER || hudState.isManualExposure,
            onClick = { onToggleRuler(ScrubDrawerTab.SHUTTER) }
        )
        BareManualCell(
            label = "ISO",
            value = "$activeIso",
            highlighted = activeRuler == ScrubDrawerTab.ISO || hudState.isManualExposure,
            onClick = { onToggleRuler(ScrubDrawerTab.ISO) }
        )
        BareManualCell(
            label = "WB",
            value = wbText,
            highlighted = activeRuler == ScrubDrawerTab.WB || hudState.isManualWb,
            onClick = { onToggleRuler(ScrubDrawerTab.WB) }
        )
        BareManualCell(
            label = "FOCUS",
            value = focusText,
            highlighted = activeRuler == ScrubDrawerTab.FOCUS || hudState.isManualFocus,
            onClick = { onToggleRuler(ScrubDrawerTab.FOCUS) }
        )
    }
}

@Composable
private fun BareManualCell(
    label: String,
    value: String,
    highlighted: Boolean,
    onClick: () -> Unit
) {
    val labelColor = if (highlighted) CinemaColors.AppleYellow.copy(alpha = 0.85f) else Color.White.copy(alpha = 0.60f)
    val valueColor = if (highlighted) CinemaColors.AppleYellow else Color.White

    Column(
        modifier = Modifier
            .background(Color.Transparent)
            .clickable(onClick = onClick)
            .padding(horizontal = 2.dp, vertical = 1.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            text = label,
            style = CinemaType.MicroBadge.copy(
                fontSize = 7.5.sp,
                letterSpacing = 0.6.sp,
                color = labelColor
            )
        )
        Text(
            text = value,
            style = CinemaType.MicroBadge.copy(
                fontSize = 11.5.sp,
                fontWeight = FontWeight.Bold,
                color = valueColor
            )
        )
    }
}

/**
 * Sleek Outer Translucent Glass Capsule for 4:3, Grid, Peak, Zeb.
 * CRITICAL REQUIREMENT: ZERO inner white/grey rounded pill background on selected items!
 * Keep background = Color.Transparent — ONLY change font color to Apple Yellow #FFD60A
 * (inactive = Color.White.copy(alpha = 0.65f)).
 */
@Composable
private fun ToolCapsule(
    vertical: Boolean,
    is43Active: Boolean,
    isGridActive: Boolean,
    isPeakActive: Boolean,
    isZebActive: Boolean,
    onToggle43: () -> Unit,
    onToggleGrid: () -> Unit,
    onCyclePeaking: () -> Unit,
    onToggleZebra: () -> Unit,
    modifier: Modifier = Modifier
) {
    val items = listOf(
        Triple("4:3", is43Active, onToggle43),
        Triple("Grid", isGridActive, onToggleGrid),
        Triple("Peak", isPeakActive, onCyclePeaking),
        Triple("Zeb", isZebActive, onToggleZebra)
    )

    if (vertical) {
        Column(
            modifier = modifier
                .appleGlass(shape = CircleShape)
                .padding(horizontal = 10.dp, vertical = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            items.forEach { (label, active, action) ->
                BareToolTextItem(label = label, active = active, onClick = action)
            }
        }
    } else {
        Row(
            modifier = modifier
                .appleGlass(shape = CircleShape)
                .padding(horizontal = 16.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(18.dp)
        ) {
            items.forEach { (label, active, action) ->
                BareToolTextItem(label = label, active = active, onClick = action)
            }
        }
    }
}

@Composable
private fun BareToolTextItem(
    label: String,
    active: Boolean,
    onClick: () -> Unit
) {
    Box(
        modifier = Modifier
            .background(Color.Transparent)
            .clickable(onClick = onClick)
            .padding(horizontal = 3.dp, vertical = 2.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            style = CinemaType.MicroBadge.copy(
                fontSize = 11.sp,
                fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                color = if (active) CinemaColors.AppleYellow else Color.White.copy(alpha = 0.65f)
            )
        )
    }
}

/**
 * Circular Frosted Glass Filter Icon (36.dp) with custom Canvas 3-overlapping-circles cinema filter glyph.
 * Turns Apple Yellow #FFD60A + subtle gold border when active profile != STD or picker open.
 */
@Composable
private fun FilterGlassButton(
    activeProfile: ColorProfile,
    isOpen: Boolean,
    onClick: () -> Unit
) {
    val active = activeProfile != ColorProfile.STD || isOpen
    val glyphColor = if (active) CinemaColors.AppleYellow else Color.White.copy(alpha = 0.90f)

    Box(
        modifier = Modifier
            .size(36.dp)
            .appleGlass(
                shape = CircleShape,
                borderBrush = if (active) YellowGlassBorderBrush else GlassBorderBrush
            )
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.size(18.dp)) {
            val r = size.minDimension * 0.27f
            val stroke = Stroke(width = 1.4.dp.toPx())
            val cx = size.width / 2f
            val cy = size.height / 2f
            // Top circle
            drawCircle(
                color = glyphColor,
                radius = r,
                center = Offset(cx, cy - r * 0.62f),
                style = stroke
            )
            // Bottom-left circle
            drawCircle(
                color = glyphColor,
                radius = r,
                center = Offset(cx - r * 0.65f, cy + r * 0.48f),
                style = stroke
            )
            // Bottom-right circle
            drawCircle(
                color = glyphColor,
                radius = r,
                center = Offset(cx + r * 0.65f, cy + r * 0.48f),
                style = stroke
            )
        }
    }
}

@Composable
private fun FlipCameraGlassButton(
    enabled: Boolean,
    onClick: () -> Unit
) {
    Box(
        modifier = Modifier
            .size(36.dp)
            .appleGlass(shape = CircleShape)
            .clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = Icons.Default.Cameraswitch,
            contentDescription = "Flip Camera",
            tint = if (enabled) Color.White.copy(alpha = 0.92f) else Color.White.copy(alpha = 0.35f),
            modifier = Modifier.size(18.dp)
        )
    }
}

/**
 * Pure Transparent Apple Shutter REC Ring:
 * - 56.dp outer 3.dp pure white ring.
 * - COMPLETELY Color.Transparent inside gap (NO black fill!).
 * - Solid Apple Red #FF3B30 inner circle morphing smoothly to rounded square when recording.
 */
@Composable
private fun AppleTransparentShutterButton(
    isRecording: Boolean,
    onClick: () -> Unit
) {
    val innerSize by animateDpAsState(
        targetValue = if (isRecording) 22.dp else 44.dp,
        animationSpec = tween(180),
        label = "appleRecSize"
    )
    val innerCorner by animateDpAsState(
        targetValue = if (isRecording) 6.dp else 22.dp,
        animationSpec = tween(180),
        label = "appleRecCorner"
    )

    Box(
        modifier = Modifier
            .size(56.dp)
            .clip(CircleShape)
            .background(Color.Transparent)
            .border(width = 3.dp, color = Color.White, shape = CircleShape)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier
                .size(innerSize)
                .clip(RoundedCornerShape(innerCorner))
                .background(CinemaColors.AppleRed)
        )
    }
}

/**
 * Rounded-Square (12.dp corners, 38.dp) Real Latest Clip Thumbnail.
 * Opens In-App Media Gallery directly inside Taka Cam!
 */
@Composable
private fun LatestClipThumbnailButton(
    thumb: Bitmap?,
    enabled: Boolean,
    onClick: () -> Unit
) {
    val shape = RoundedCornerShape(12.dp)
    Box(
        modifier = Modifier
            .size(38.dp)
            .appleGlass(shape = shape)
            .clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        if (thumb != null && !thumb.isRecycled) {
            Image(
                bitmap = thumb.asImageBitmap(),
                contentDescription = "Galeri Taka Cam",
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .fillMaxSize()
                    .clip(shape)
            )
            // Subtle glass rim over thumbnail
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .border(0.75.dp, Color.White.copy(alpha = 0.35f), shape)
            )
        } else {
            Icon(
                imageVector = Icons.Default.PhotoLibrary,
                contentDescription = "Galeri Taka Cam",
                tint = if (enabled) Color.White.copy(alpha = 0.82f) else Color.White.copy(alpha = 0.35f),
                modifier = Modifier.size(18.dp)
            )
        }
    }
}

@Composable
private fun SettingsGlassButton(onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .size(36.dp)
            .appleGlass(shape = CircleShape)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = Icons.Default.Settings,
            contentDescription = "Pro Settings",
            tint = Color.White.copy(alpha = 0.92f),
            modifier = Modifier.size(18.dp)
        )
    }
}

/**
 * Iconic Apple Camera Floating Zoom Badge (1×, 1.4×, 2.3×):
 * - Tap: opens/closes the transparent Stepless Zoom Ruler.
 * - Press & Drag directly on the badge (vertical in Landscape, horizontal in Portrait):
 *   smoothly zooms in/out continuously in real time right under the user's thumb!
 */
@Composable
private fun ZoomGlassBadge(
    zoomRatio: Float,
    minZoom: Float,
    maxZoom: Float,
    isZoomRulerOpen: Boolean,
    dragVertical: Boolean,
    onTap: () -> Unit,
    onDirectZoomRatio: (Float) -> Unit,
    modifier: Modifier = Modifier
) {
    val density = LocalDensity.current
    val haptic = LocalHapticFeedback.current
    var isThumbDragging by remember { mutableStateOf(false) }

    val latestZoom by rememberUpdatedState(zoomRatio)
    val latestOnTap by rememberUpdatedState(onTap)
    val latestOnDirectZoom by rememberUpdatedState(onDirectZoomRatio)

    val isHighlighted = isZoomRulerOpen || isThumbDragging || ZoomMath.isZoomedAwayFromDefault(zoomRatio)
    val badgeScale by animateFloatAsState(
        targetValue = if (isThumbDragging) 1.12f else 1.0f,
        animationSpec = tween(120),
        label = "zoomBadgeScale"
    )
    val dragSpanPx = remember(density) { with(density) { 180.dp.toPx() } }

    Box(
        modifier = modifier
            .size(40.dp)
            .graphicsLayer {
                scaleX = badgeScale
                scaleY = badgeScale
            }
            .appleGlass(
                shape = CircleShape,
                fillColor = if (isThumbDragging) CinemaColors.GlassFillStrong else CinemaColors.GlassFill,
                borderBrush = if (isHighlighted) YellowGlassBorderBrush else GlassBorderBrush
            )
            .pointerInput(dragVertical, minZoom, maxZoom) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    down.consume()
                    val downPos = down.position
                    val dragThresholdPx = (viewConfiguration.touchSlop * 0.6f).coerceAtLeast(8f)
                    val canZoom = (maxZoom - minZoom) >= 0.05f

                    var hasDragged = false
                    var runningNorm = ZoomMath.tFromZoom(latestZoom, minZoom, maxZoom)

                    try {
                        while (true) {
                            val event = awaitPointerEvent()
                            val change = event.changes.firstOrNull { it.id == down.id } ?: break
                            if (!change.pressed) {
                                if (!hasDragged) {
                                    latestOnTap()
                                }
                                break
                            }

                            val totalOffset = change.position - downPos
                            val axisTravel = if (dragVertical) abs(totalOffset.y) else abs(totalOffset.x)

                            if (!hasDragged && (axisTravel > dragThresholdPx || totalOffset.getDistance() > viewConfiguration.touchSlop)) {
                                hasDragged = true
                                isThumbDragging = true
                                runningNorm = ZoomMath.tFromZoom(latestZoom, minZoom, maxZoom)
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            }

                            if (hasDragged) {
                                val delta = change.positionChange()
                                change.consume()
                                if (canZoom) {
                                    // Landscape: drag UP zooms in; Portrait: drag RIGHT zooms in
                                    val axisDelta = if (dragVertical) -delta.y else delta.x
                                    if (abs(axisDelta) > 0.01f) {
                                        runningNorm = (runningNorm + axisDelta / dragSpanPx).coerceIn(0f, 1f)
                                        val nextZoom = ZoomMath.zoomFromT(runningNorm, minZoom, maxZoom)
                                        latestOnDirectZoom(nextZoom)
                                    }
                                }
                            }
                        }
                    } finally {
                        isThumbDragging = false
                    }
                }
            },
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = ZoomMath.formatZoomBadgeLabel(zoomRatio),
            style = CinemaType.MicroBadge.copy(
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
                color = if (isHighlighted) CinemaColors.AppleYellow else Color.White
            )
        )
    }
}

@Composable
private fun ZoomGlassPill(zoomRatio: Float) {
    Box(
        modifier = Modifier
            .appleGlass(shape = CircleShape)
            .padding(horizontal = 12.dp, vertical = 5.dp)
    ) {
        Text(
            text = ZoomMath.formatZoomLabel(zoomRatio),
            style = CinemaType.MicroBadge.copy(
                fontSize = 11.sp,
                color = CinemaColors.AppleYellow
            )
        )
    }
}
