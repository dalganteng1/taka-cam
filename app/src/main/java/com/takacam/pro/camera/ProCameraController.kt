package com.takacam.pro.camera

import android.Manifest
import android.annotation.SuppressLint
import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CaptureRequest
import android.hardware.camera2.CaptureResult
import android.hardware.camera2.TotalCaptureResult
import android.hardware.display.DisplayManager
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.MediaStore
import android.util.Range
import android.util.Size
import android.view.Display
import android.view.Surface
import androidx.camera.camera2.interop.Camera2CameraControl
import androidx.camera.camera2.interop.Camera2Interop
import androidx.camera.camera2.interop.CaptureRequestOptions
import androidx.camera.core.AspectRatio
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.FocusMeteringAction
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.core.ZoomState
import androidx.camera.core.resolutionselector.AspectRatioStrategy
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.video.AudioStats
import androidx.camera.video.FallbackStrategy
import androidx.camera.video.MediaStoreOutputOptions
import androidx.camera.video.Quality
import androidx.camera.video.QualitySelector
import androidx.camera.video.Recorder
import androidx.camera.video.Recording
import androidx.camera.video.VideoCapture
import androidx.camera.video.VideoRecordEvent
import androidx.camera.view.PreviewView
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LiveData
import androidx.lifecycle.Observer
import com.takacam.pro.audio.AudioLevelMonitor
import com.takacam.pro.model.CameraHudState
import com.takacam.pro.model.FocusPeakingMode
import com.takacam.pro.model.FocusTapPoint
import com.takacam.pro.model.LensFacingChoice
import com.takacam.pro.model.ProCameraSettings
import com.takacam.pro.model.TelemetrySnapshot
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

class ProCameraController(
    private val context: Context,
    val audioLevelMonitor: AudioLevelMonitor
) {
    private val mainExecutor = ContextCompat.getMainExecutor(context)
    private val mainHandler = Handler(Looper.getMainLooper())
    private val analysisExecutor: ExecutorService = Executors.newSingleThreadExecutor()
    private val controllerScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager

    private var cameraProvider: ProcessCameraProvider? = null
    private var boundCamera: Camera? = null
    private var previewUseCase: Preview? = null
    private var videoCapture: VideoCapture<Recorder>? = null
    private var imageAnalysisUseCase: ImageAnalysis? = null
    private var activeRecording: Recording? = null
    private var recordingLaunchJob: Job? = null
    private var postFinalizeResumeJob: Job? = null
    private var activeAudioFocusRequest: AudioFocusRequest? = null
    private var attachedPreviewView: PreviewView? = null
    private var currentSettings: ProCameraSettings = ProCameraSettings()
    private var lastBoundLens: LensFacingChoice? = null
    private var activeBindTier: BindTier = BindTier.TIER_1_FULL_3STREAM
    private var observedZoomLiveData: LiveData<ZoomState>? = null
    private var observedZoomObserver: Observer<ZoomState>? = null

    @Volatile
    private var isPreviewAudioPaused: Boolean = false

    @Volatile
    private var hasDeferredCaptureOptions: Boolean = false

    @Volatile
    private var currentTargetRotation: Int = Surface.ROTATION_0

    @Volatile
    private var lastUserZoomMs: Long = 0L

    @Volatile
    private var lastCaptureMetaEmitMs: Long = 0L

    @Volatile
    private var lastCaptureOptionsPushMs: Long = 0L
    private var pendingCaptureOptionsRunnable: Runnable? = null

    private val _hudState = MutableStateFlow(CameraHudState())
    val hudState: StateFlow<CameraHudState> = _hudState.asStateFlow()

    private val _telemetry = MutableStateFlow(TelemetrySnapshot())
    val telemetry: StateFlow<TelemetrySnapshot> = _telemetry.asStateFlow()

    private val _focusTapPoint = MutableStateFlow<FocusTapPoint?>(null)
    val focusTapPoint: StateFlow<FocusTapPoint?> = _focusTapPoint.asStateFlow()

    private val _mediaRefreshTick = MutableStateFlow(0L)
    val mediaRefreshTick: StateFlow<Long> = _mediaRefreshTick.asStateFlow()

    private val analyzer = FrameTelemetryAnalyzer { snapshot ->
        _telemetry.value = snapshot
    }

    fun setAnalyzerPaused(paused: Boolean) {
        analyzer.isPaused = paused
    }

    fun setPreviewAudioPaused(paused: Boolean) {
        isPreviewAudioPaused = paused
    }

    private fun isRecordingOrStarting(): Boolean {
        val state = _hudState.value
        return state.isRecording || state.isRecordingStarting || activeRecording != null
    }

    fun updateAnalyzerSettings(settings: ProCameraSettings) {
        val profileChanged = currentSettings.colorProfile != settings.colorProfile
        currentSettings = settings
        analyzer.histogramEnabled = settings.histogramEnabled
        analyzer.focusPeakingMode = settings.focusPeakingMode
        analyzer.zebraEnabled = settings.zebraEnabled
        analyzer.zebraThresholdPercent = settings.zebraThresholdPercent
        if (!settings.histogramEnabled &&
            settings.focusPeakingMode == FocusPeakingMode.OFF &&
            !settings.zebraEnabled
        ) {
            _telemetry.value = TelemetrySnapshot()
        }
        if (profileChanged) {
            applyCaptureRequestOptions()
        }
    }

    fun applyColorProfile(profile: ColorProfile) {
        currentSettings = currentSettings.copy(colorProfile = profile)
        applyCaptureRequestOptions()
    }

    fun bindCamera(
        lifecycleOwner: LifecycleOwner,
        previewView: PreviewView,
        settings: ProCameraSettings,
        lensFacing: LensFacingChoice
    ) {
        if (isRecordingOrStarting()) return

        attachedPreviewView = previewView
        currentSettings = settings
        updateAnalyzerSettings(settings)
        _hudState.update { it.copy(isBinding = true, activeLens = lensFacing) }

        val future = ProcessCameraProvider.getInstance(context)
        future.addListener({
            try {
                val provider = future.get()
                cameraProvider = provider
                bindUseCases(lifecycleOwner, previewView, provider, settings, lensFacing)
            } catch (t: Throwable) {
                _hudState.update {
                    it.copy(
                        isBinding = false,
                        isCameraReady = false,
                        statusNotice = "Camera init error: ${t.localizedMessage ?: "unknown"}"
                    )
                }
            }
        }, mainExecutor)
    }

    /**
     * Live targetRotation sync on Display rotation (Upright Portrait <-> Landscape-Left <-> Landscape-Right).
     * Never mutates Preview's targetRotation (PreviewView owns its own 1:1 display matrix) and
     * never mutates targetRotation while actively recording.
     */
    fun updateTargetRotation(rotation: Int) {
        val safeRotation = OrientationPolicy.sanitizeTargetRotation(
            rotation = rotation,
            fallback = currentTargetRotation
        ) ?: return
        if (isRecordingOrStarting()) return
        currentTargetRotation = safeRotation
        videoCapture?.targetRotation = safeRotation
        imageAnalysisUseCase?.targetRotation = safeRotation
    }

    @SuppressLint("RestrictedApi")
    private fun readBoundVideoResolution(videoCap: VideoCapture<Recorder>): Size? {
        return videoCap.attachedSurfaceResolution ?: videoCap.attachedStreamSpec?.resolution
    }

    private data class TierBindResult(
        val tier: BindTier,
        val camera: Camera,
        val preview: Preview,
        val videoCapture: VideoCapture<Recorder>,
        val imageAnalysis: ImageAnalysis?,
        val actualSize: Size?,
        val stabilizationActive: Boolean,
        val customBitrateApplied: Boolean
    )

    private fun bindUseCases(
        lifecycleOwner: LifecycleOwner,
        previewView: PreviewView,
        provider: ProcessCameraProvider,
        settings: ProCameraSettings,
        lensFacing: LensFacingChoice
    ) {
        val preferredSelector = when (lensFacing) {
            LensFacingChoice.REAR -> CameraSelector.DEFAULT_BACK_CAMERA
            LensFacingChoice.FRONT -> CameraSelector.DEFAULT_FRONT_CAMERA
        }
        val selector = when {
            provider.hasCamera(preferredSelector) -> preferredSelector
            provider.hasCamera(CameraSelector.DEFAULT_BACK_CAMERA) -> CameraSelector.DEFAULT_BACK_CAMERA
            else -> CameraSelector.DEFAULT_FRONT_CAMERA
        }
        val effectiveLens = if (selector == CameraSelector.DEFAULT_FRONT_CAMERA) {
            LensFacingChoice.FRONT
        } else {
            LensFacingChoice.REAR
        }

        // Probe target camera capabilities BEFORE building use cases so quality & CFR FPS are exact
        val preCameraInfo = runCatching { provider.getCameraInfo(selector) }.getOrNull()
        val probedCaps = if (preCameraInfo != null) {
            CameraCapabilitiesProber.probe(preCameraInfo, settings)
        } else {
            _hudState.value.capabilities
        }

        val targetResolution = probedCaps.activeResolution
        val orderedHdQualities = ResolutionPolicy.orderedResolutionsForTarget(
            target = targetResolution,
            supported = probedCaps.supportedQualities
        ).map { it.quality }
        val fpsRangeAndroid = Range(probedCaps.activeFpsRange.min, probedCaps.activeFpsRange.max)
        val displayManager = context.getSystemService(Context.DISPLAY_SERVICE) as? DisplayManager
        val liveDisplayRotation = previewView.display?.rotation
            ?: displayManager?.getDisplay(Display.DEFAULT_DISPLAY)?.rotation
            ?: currentTargetRotation
        val initialRotation = OrientationPolicy.sanitizeTargetRotation(
            rotation = liveDisplayRotation,
            fallback = currentTargetRotation
        ) ?: Surface.ROTATION_0
        currentTargetRotation = initialRotation

        val previewResolutionSelector = ResolutionSelector.Builder()
            .setAspectRatioStrategy(AspectRatioStrategy.RATIO_16_9_FALLBACK_AUTO_STRATEGY)
            .build()

        val analysisResolutionSelector = ResolutionSelector.Builder()
            .setAspectRatioStrategy(AspectRatioStrategy.RATIO_16_9_FALLBACK_AUTO_STRATEGY)
            .setResolutionStrategy(
                ResolutionStrategy(
                    Size(320, 180),
                    ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER
                )
            )
            .build()

        fun attemptBindTier(tier: BindTier): TierBindResult? {
            val includeAnalysis = tier == BindTier.TIER_1_FULL_3STREAM ||
                tier == BindTier.TIER_2_NO_STAB_3STREAM
            val wantStab = tier == BindTier.TIER_1_FULL_3STREAM &&
                settings.stabilizationEnabled &&
                probedCaps.supportsVideoStabilization
            val applyCustomFpsAndBitrate = tier != BindTier.TIER_4_HAL_COMPAT_2STREAM &&
                tier != BindTier.TIER_5_EMERGENCY_FALLBACK
            val allowEmergencyFallback = tier == BindTier.TIER_5_EMERGENCY_FALLBACK

            return runCatching {
                // Never enable Preview EIS stabilization: MediaTek software EIS lookahead buffers
                // 6-10 frames (~250-350ms lag!). Keep Preview raw & 0ms-latency; hardware OIS is
                // applied via Camera2 LENS_OPTICAL_STABILIZATION_MODE_ON with 0ms delay.
                val previewBuilder = Preview.Builder()
                    .setResolutionSelector(previewResolutionSelector)
                val previewExtender = Camera2Interop.Extender(previewBuilder)
                    .setSessionCaptureCallback(captureMetadataCallback)
                if (applyCustomFpsAndBitrate) {
                    previewExtender.setCaptureRequestOption(
                        CaptureRequest.CONTROL_AE_TARGET_FPS_RANGE,
                        fpsRangeAndroid
                    )
                }
                val preview = previewBuilder.build().also {
                    it.surfaceProvider = previewView.surfaceProvider
                }

                val qualitySelector = if (allowEmergencyFallback) {
                    QualitySelector.from(
                        targetResolution.quality,
                        FallbackStrategy.higherQualityOrLowerThan(Quality.HD)
                    )
                } else {
                    QualitySelector.fromOrderedList(orderedHdQualities)
                }

                val recorderBuilder = Recorder.Builder()
                    .setQualitySelector(qualitySelector)
                    .setAspectRatio(AspectRatio.RATIO_16_9)
                if (applyCustomFpsAndBitrate) {
                    recorderBuilder.setTargetVideoEncodingBitRate(settings.bitrate.bitsPerSecond)
                }
                val recorder = recorderBuilder.build()

                val videoBuilder = VideoCapture.Builder(recorder)
                    .setTargetRotation(initialRotation)
                if (applyCustomFpsAndBitrate) {
                    videoBuilder.setTargetFrameRate(fpsRangeAndroid)
                    Camera2Interop.Extender(videoBuilder)
                        .setCaptureRequestOption(
                            CaptureRequest.CONTROL_AE_TARGET_FPS_RANGE,
                            fpsRangeAndroid
                        )
                }
                if (wantStab) {
                    videoBuilder.setVideoStabilizationEnabled(true)
                }
                val videoCap = videoBuilder.build()

                val analysis = if (includeAnalysis) {
                    ImageAnalysis.Builder()
                        .setResolutionSelector(analysisResolutionSelector)
                        .setTargetRotation(initialRotation)
                        .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                        .setOutputImageFormat(ImageAnalysis.OUTPUT_IMAGE_FORMAT_YUV_420_888)
                        .build()
                        .also { it.setAnalyzer(analysisExecutor, analyzer) }
                } else {
                    null
                }

                provider.unbindAll()
                val camera = if (analysis != null) {
                    provider.bindToLifecycle(lifecycleOwner, selector, preview, videoCap, analysis)
                } else {
                    provider.bindToLifecycle(lifecycleOwner, selector, preview, videoCap)
                }

                val actualSize = readBoundVideoResolution(videoCap)
                TierBindResult(
                    tier = tier,
                    camera = camera,
                    preview = preview,
                    videoCapture = videoCap,
                    imageAnalysis = analysis,
                    actualSize = actualSize,
                    stabilizationActive = wantStab,
                    customBitrateApplied = applyCustomFpsAndBitrate
                )
            }.getOrNull()
        }

        // Self-Healing 4-Tier Bind Verification: guarantees 4K/1080p/720p 16:9 instead of silent 480p!
        val candidateTiers = buildList {
            add(BindTier.TIER_1_FULL_3STREAM)
            if (settings.stabilizationEnabled && probedCaps.supportsVideoStabilization) {
                add(BindTier.TIER_2_NO_STAB_3STREAM)
            }
            add(BindTier.TIER_3_VIDEO_PRIORITY_2STREAM)
            add(BindTier.TIER_4_HAL_COMPAT_2STREAM)
        }

        val recordedOutcomes = mutableListOf<BindTierOutcome>()
        var lastBound: TierBindResult? = null
        var matchedTargetEarly = false

        for (tier in candidateTiers) {
            val result = attemptBindTier(tier) ?: continue
            lastBound = result
            val size = result.actualSize
            if (size != null && size.width > 0 && size.height > 0) {
                recordedOutcomes.add(BindTierOutcome(tier, size.width, size.height))
                if (ResolutionPolicy.meetsTargetResolution(size.width, size.height, targetResolution) &&
                    ResolutionPolicy.isAspect16By9(size.width, size.height)
                ) {
                    matchedTargetEarly = true
                    break
                }
            }
        }

        var winningBound: TierBindResult? = lastBound
        if (!matchedTargetEarly && recordedOutcomes.isNotEmpty()) {
            val bestOutcome = ResolutionPolicy.selectBestBindOutcome(recordedOutcomes, targetResolution)
            if (bestOutcome != null && bestOutcome.tier != lastBound?.tier) {
                winningBound = attemptBindTier(bestOutcome.tier) ?: lastBound
            }
        }

        if (winningBound == null) {
            winningBound = attemptBindTier(BindTier.TIER_5_EMERGENCY_FALLBACK)
                ?: throw IllegalStateException("Unable to bind camera use cases on this lens")
        }

        val camera = winningBound.camera
        boundCamera = camera
        previewUseCase = winningBound.preview
        videoCapture = winningBound.videoCapture
        imageAnalysisUseCase = winningBound.imageAnalysis
        activeBindTier = winningBound.tier

        val threeUseCase = winningBound.imageAnalysis != null
        if (!threeUseCase) {
            _telemetry.value = TelemetrySnapshot()
        }

        // Detach any stale zoom observer from a previously bound camera before observing the new one
        observedZoomObserver?.let { obs -> observedZoomLiveData?.removeObserver(obs) }
        observedZoomLiveData = null
        observedZoomObserver = null

        val finalCaps = CameraCapabilitiesProber.probe(camera.cameraInfo, settings)
        val lensChanged = lastBoundLens == null || lastBoundLens != effectiveLens
        lastBoundLens = effectiveLens

        val clampedShutter = ColorTemperatureMath.clampShutterNsForFps(
            requestedNs = _hudState.value.manualShutterNs,
            targetFps = settings.targetFps.fps,
            hardwareMinNs = finalCaps.shutterMinNs,
            hardwareMaxNs = finalCaps.shutterMaxNs
        )
        val clampedIso = _hudState.value.manualIso.coerceIn(finalCaps.isoMin, finalCaps.isoMax)

        // Reset zoom safely to 1.0x clamped to the new camera's hardware range on bind / lens switch
        val effectiveMaxZoom = ZoomMath.effectiveMaxZoom(finalCaps.minZoomRatio, finalCaps.maxZoomRatio)
        val initialZoom = if (lensChanged) {
            ZoomMath.clampResetZoom(finalCaps.minZoomRatio, finalCaps.maxZoomRatio)
        } else {
            _hudState.value.currentZoomRatio.coerceIn(finalCaps.minZoomRatio, effectiveMaxZoom)
        }
        lastUserZoomMs = 0L
        runCatching { camera.cameraControl.setZoomRatio(initialZoom) }

        val boundSize = winningBound.actualSize
        val bindNotice = when (winningBound.tier) {
            BindTier.TIER_1_FULL_3STREAM -> null
            BindTier.TIER_2_NO_STAB_3STREAM -> "Stab auto-disabled to keep ${targetResolution.shortLabel} 16:9"
            BindTier.TIER_3_VIDEO_PRIORITY_2STREAM -> "2-Stream HD priority (${ResolutionPolicy.formatActualResolutionDetail(boundSize?.width ?: 0, boundSize?.height ?: 0)})"
            BindTier.TIER_4_HAL_COMPAT_2STREAM -> "Native encoder mode (${ResolutionPolicy.formatActualResolutionDetail(boundSize?.width ?: 0, boundSize?.height ?: 0)})"
            BindTier.TIER_5_EMERGENCY_FALLBACK -> "Safe camera mode (${ResolutionPolicy.formatActualResolutionDetail(boundSize?.width ?: 0, boundSize?.height ?: 0)})"
        }

        _hudState.update { state ->
            state.copy(
                isCameraReady = true,
                isBinding = false,
                activeLens = effectiveLens,
                capabilities = finalCaps,
                manualIso = clampedIso,
                manualShutterNs = clampedShutter,
                currentZoomRatio = initialZoom,
                isThreeUseCaseMode = threeUseCase,
                actualVideoResolution = boundSize,
                activeBindTier = winningBound.tier,
                activeEncodingBitrateMbps = if (winningBound.customBitrateApplied) settings.bitrate.mbps else 0,
                actualStabilizationActive = winningBound.stabilizationActive,
                statusNotice = bindNotice
            )
        }

        val zoomLiveData = camera.cameraInfo.zoomState
        val zoomObserver = Observer<ZoomState> { zoom ->
            if (boundCamera !== camera) return@Observer
            val isUserZoomingRecently =
                (SystemClock.elapsedRealtime() - lastUserZoomMs) < USER_ZOOM_SYNC_GRACE_MS
            _hudState.update { state ->
                val minZ = zoom.minZoomRatio.coerceAtLeast(0.5f)
                val maxZ = zoom.maxZoomRatio.coerceAtLeast(minZ)
                val effMax = ZoomMath.effectiveMaxZoom(minZ, maxZ)
                val syncedZoom = if (isUserZoomingRecently) {
                    state.currentZoomRatio.coerceIn(minZ, effMax)
                } else {
                    zoom.zoomRatio.coerceIn(minZ, effMax)
                }
                state.copy(
                    currentZoomRatio = syncedZoom,
                    capabilities = state.capabilities.copy(
                        minZoomRatio = minZ,
                        maxZoomRatio = maxZ,
                        hasUltraWide = minZ < 0.9f
                    )
                )
            }
        }
        observedZoomLiveData = zoomLiveData
        observedZoomObserver = zoomObserver
        zoomLiveData.observe(lifecycleOwner, zoomObserver)

        applyCaptureRequestOptions()
    }

    private val captureMetadataCallback = object : CameraCaptureSession.CaptureCallback() {
        override fun onCaptureCompleted(
            session: CameraCaptureSession,
            request: CaptureRequest,
            result: TotalCaptureResult
        ) {
            val now = SystemClock.elapsedRealtime()
            if (now - lastCaptureMetaEmitMs < 220L) return
            lastCaptureMetaEmitMs = now

            val iso = result.get(CaptureResult.SENSOR_SENSITIVITY)
            val exposureNs = result.get(CaptureResult.SENSOR_EXPOSURE_TIME)
            val afState = result.get(CaptureResult.CONTROL_AF_STATE)

            val prev = _hudState.value
            val nextIso = iso ?: prev.liveIso
            val nextShutter = exposureNs ?: prev.liveShutterNs
            val nextAf = afState ?: prev.liveAfState
            if (nextIso == prev.liveIso &&
                nextShutter == prev.liveShutterNs &&
                nextAf == prev.liveAfState
            ) {
                return
            }

            _hudState.update { current ->
                current.copy(
                    liveIso = nextIso,
                    liveShutterNs = nextShutter,
                    liveAfState = nextAf
                )
            }
        }
    }

    /**
     * Smooth ~30Hz throttled Camera2 option push for stepless free-drag rulers.
     * Guarantees trailing-edge flush so the final resting value is always applied.
     */
    private fun applyCaptureRequestOptionsThrottled() {
        val now = SystemClock.elapsedRealtime()
        val elapsed = now - lastCaptureOptionsPushMs
        if (elapsed >= CAPTURE_OPTIONS_THROTTLE_MS) {
            pendingCaptureOptionsRunnable?.let { mainHandler.removeCallbacks(it) }
            pendingCaptureOptionsRunnable = null
            lastCaptureOptionsPushMs = now
            applyCaptureRequestOptions()
        } else if (pendingCaptureOptionsRunnable == null) {
            val delayMs = (CAPTURE_OPTIONS_THROTTLE_MS - elapsed).coerceAtLeast(4L)
            val runnable = Runnable {
                pendingCaptureOptionsRunnable = null
                lastCaptureOptionsPushMs = SystemClock.elapsedRealtime()
                applyCaptureRequestOptions()
            }
            pendingCaptureOptionsRunnable = runnable
            mainHandler.postDelayed(runnable, delayMs)
        }
    }

    /**
     * Zero-rebind live Camera2 manual control + ISP Color/LOG Profile via Camera2CameraControl.
     * Strictly deferred during active recording so MediaTek/Android 16 ISP never drops a black frame.
     */
    fun applyCaptureRequestOptions() {
        if (isRecordingOrStarting()) {
            hasDeferredCaptureOptions = true
            return
        }
        val camera = boundCamera ?: return
        val state = _hudState.value
        val caps = state.capabilities
        val targetFps = currentSettings.targetFps.fps
        val fpsRangeAndroid = Range(caps.activeFpsRange.min, caps.activeFpsRange.max)

        val builder = CaptureRequestOptions.Builder()
        if (activeBindTier != BindTier.TIER_4_HAL_COMPAT_2STREAM &&
            activeBindTier != BindTier.TIER_5_EMERGENCY_FALLBACK
        ) {
            builder.setCaptureRequestOption(
                CaptureRequest.CONTROL_AE_TARGET_FPS_RANGE,
                fpsRangeAndroid
            )
        }

        // Manual Exposure (ISO + Shutter) vs Auto + AE Lock
        if (state.isManualExposure && caps.supportsManualSensor) {
            val safeIso = state.manualIso.coerceIn(caps.isoMin, caps.isoMax)
            val safeShutter = ColorTemperatureMath.clampShutterNsForFps(
                requestedNs = state.manualShutterNs,
                targetFps = targetFps,
                hardwareMinNs = caps.shutterMinNs,
                hardwareMaxNs = caps.shutterMaxNs
            )
            val frameDurationNs = ColorTemperatureMath.maxExposureNsForFps(targetFps)

            builder
                .setCaptureRequestOption(CaptureRequest.CONTROL_AE_MODE, CaptureRequest.CONTROL_AE_MODE_OFF)
                .setCaptureRequestOption(CaptureRequest.SENSOR_SENSITIVITY, safeIso)
                .setCaptureRequestOption(CaptureRequest.SENSOR_EXPOSURE_TIME, safeShutter)
                .setCaptureRequestOption(CaptureRequest.SENSOR_FRAME_DURATION, frameDurationNs)
        } else {
            builder
                .setCaptureRequestOption(CaptureRequest.CONTROL_AE_MODE, CaptureRequest.CONTROL_AE_MODE_ON)
                .setCaptureRequestOption(CaptureRequest.CONTROL_AE_LOCK, state.isAeLocked)
        }

        // Manual White Balance (Kelvin + Tint -> RGGB gains) vs Auto WB
        if (state.isManualWb) {
            val gains = ColorTemperatureMath.toCamera2RggbVector(
                kelvin = state.manualKelvin,
                tint = state.manualTint
            )
            builder
                .setCaptureRequestOption(CaptureRequest.CONTROL_AWB_MODE, CaptureRequest.CONTROL_AWB_MODE_OFF)
                .setCaptureRequestOption(
                    CaptureRequest.COLOR_CORRECTION_MODE,
                    CaptureRequest.COLOR_CORRECTION_MODE_TRANSFORM_MATRIX
                )
                .setCaptureRequestOption(CaptureRequest.COLOR_CORRECTION_GAINS, gains)
        } else {
            builder
                .setCaptureRequestOption(CaptureRequest.CONTROL_AWB_MODE, CaptureRequest.CONTROL_AWB_MODE_AUTO)
        }

        // Manual Focus (diopters) vs Continuous Video AF
        if (state.isManualFocus && caps.minFocusDistance > 0f) {
            val clampedFocus = state.manualFocusDiopter.coerceIn(0f, caps.minFocusDistance)
            builder
                .setCaptureRequestOption(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_OFF)
                .setCaptureRequestOption(CaptureRequest.LENS_FOCUS_DISTANCE, clampedFocus)
        } else {
            builder.setCaptureRequestOption(
                CaptureRequest.CONTROL_AF_MODE,
                CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_VIDEO
            )
        }

        // Hardware OIS (0ms latency) when EIS is OFF and lens supports optical stabilization
        if (!currentSettings.stabilizationEnabled) {
            builder.setCaptureRequestOption(
                CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE,
                CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE_OFF
            )
            if (caps.supportsOpticalStabilization) {
                builder.setCaptureRequestOption(
                    CaptureRequest.LENS_OPTICAL_STABILIZATION_MODE,
                    CaptureRequest.LENS_OPTICAL_STABILIZATION_MODE_ON
                )
            }
        }

        // Hardware ISP Color / T-LOG Profile (applied natively to Preview + VideoCapture)
        ColorProfileEngine.applyToCaptureRequest(
            builder = builder,
            profile = currentSettings.colorProfile,
            caps = caps.ispColorCapabilities
        )

        runCatching {
            Camera2CameraControl.from(camera.cameraControl)
                .setCaptureRequestOptions(builder.build())
        }
    }

    // --- Manual Control Mutations ---

    fun setManualExposureAuto(auto: Boolean) {
        _hudState.update { state ->
            if (auto) {
                state.copy(isManualExposure = false)
            } else {
                val safeShutter = ColorTemperatureMath.clampShutterNsForFps(
                    requestedNs = state.liveShutterNs,
                    targetFps = currentSettings.targetFps.fps,
                    hardwareMinNs = state.capabilities.shutterMinNs,
                    hardwareMaxNs = state.capabilities.shutterMaxNs
                )
                state.copy(
                    isManualExposure = true,
                    isAeLocked = false,
                    manualIso = state.liveIso.coerceIn(state.capabilities.isoMin, state.capabilities.isoMax),
                    manualShutterNs = safeShutter
                )
            }
        }
        applyCaptureRequestOptions()
    }

    fun toggleAeLock() {
        _hudState.update { state ->
            state.copy(
                isManualExposure = false,
                isAeLocked = !state.isAeLocked
            )
        }
        applyCaptureRequestOptions()
    }

    fun setManualIso(iso: Int, throttled: Boolean = true) {
        _hudState.update { state ->
            val clamped = iso.coerceIn(state.capabilities.isoMin, state.capabilities.isoMax)
            // Capture live shutter baseline if transitioning from AUTO AE so exposure never jumps black
            val baselineShutter = if (state.isManualExposure) state.manualShutterNs else state.liveShutterNs
            val safeShutter = ColorTemperatureMath.clampShutterNsForFps(
                requestedNs = baselineShutter,
                targetFps = currentSettings.targetFps.fps,
                hardwareMinNs = state.capabilities.shutterMinNs,
                hardwareMaxNs = state.capabilities.shutterMaxNs
            )
            state.copy(
                isManualExposure = true,
                isAeLocked = false,
                manualIso = clamped,
                manualShutterNs = safeShutter
            )
        }
        if (throttled) applyCaptureRequestOptionsThrottled() else applyCaptureRequestOptions()
    }

    fun setManualShutterNs(shutterNs: Long, throttled: Boolean = true) {
        _hudState.update { state ->
            val safeShutter = ColorTemperatureMath.clampShutterNsForFps(
                requestedNs = shutterNs,
                targetFps = currentSettings.targetFps.fps,
                hardwareMinNs = state.capabilities.shutterMinNs,
                hardwareMaxNs = state.capabilities.shutterMaxNs
            )
            // Capture live ISO baseline if transitioning from AUTO AE so exposure never jumps black
            val baselineIso = if (state.isManualExposure) state.manualIso else state.liveIso
            state.copy(
                isManualExposure = true,
                isAeLocked = false,
                manualIso = baselineIso.coerceIn(state.capabilities.isoMin, state.capabilities.isoMax),
                manualShutterNs = safeShutter
            )
        }
        if (throttled) applyCaptureRequestOptionsThrottled() else applyCaptureRequestOptions()
    }

    fun setManualWbAuto(auto: Boolean) {
        _hudState.update { it.copy(isManualWb = !auto) }
        applyCaptureRequestOptions()
    }

    fun setManualWb(kelvin: Int, tint: Int = _hudState.value.manualTint, throttled: Boolean = true) {
        _hudState.update {
            it.copy(
                isManualWb = true,
                manualKelvin = kelvin.coerceIn(ColorTemperatureMath.MIN_KELVIN, ColorTemperatureMath.MAX_KELVIN),
                manualTint = tint.coerceIn(ColorTemperatureMath.MIN_TINT, ColorTemperatureMath.MAX_TINT)
            )
        }
        if (throttled) applyCaptureRequestOptionsThrottled() else applyCaptureRequestOptions()
    }

    fun setManualFocusEnabled(enabled: Boolean) {
        val caps = _hudState.value.capabilities
        if (enabled && caps.minFocusDistance <= 0f) {
            _hudState.update { it.copy(statusNotice = "Fixed-focus lens (MF unavailable)") }
            return
        }
        _hudState.update { it.copy(isManualFocus = enabled) }
        applyCaptureRequestOptions()
    }

    fun setManualFocusDiopter(diopter: Float, throttled: Boolean = true) {
        val caps = _hudState.value.capabilities
        if (caps.minFocusDistance <= 0f) return
        _hudState.update {
            it.copy(
                isManualFocus = true,
                manualFocusDiopter = diopter.coerceIn(0f, caps.minFocusDistance)
            )
        }
        if (throttled) applyCaptureRequestOptionsThrottled() else applyCaptureRequestOptions()
    }

    fun setZoomRatio(ratio: Float) {
        val camera = boundCamera ?: return
        if (!ratio.isFinite()) return
        val caps = _hudState.value.capabilities
        val effectiveMax = ZoomMath.effectiveMaxZoom(caps.minZoomRatio, caps.maxZoomRatio)
        val clamped = ratio.coerceIn(caps.minZoomRatio, effectiveMax)
        lastUserZoomMs = SystemClock.elapsedRealtime()
        runCatching { camera.cameraControl.setZoomRatio(clamped) }
        _hudState.update { it.copy(currentZoomRatio = clamped) }
    }

    fun resetZoom() {
        val caps = _hudState.value.capabilities
        setZoomRatio(ZoomMath.clampResetZoom(caps.minZoomRatio, caps.maxZoomRatio))
    }

    fun scaleZoomBy(scaleFactor: Float) {
        if (!scaleFactor.isFinite() || scaleFactor <= 0f) return
        val current = _hudState.value.currentZoomRatio
        setZoomRatio(current * scaleFactor)
    }

    fun tapToFocus(
        xPx: Float,
        yPx: Float,
        viewWidth: Float,
        viewHeight: Float,
        isPreviewHorizontallyFlipped: Boolean = false
    ) {
        val camera = boundCamera ?: return
        val previewView = attachedPreviewView ?: return
        if (viewWidth <= 0f || viewHeight <= 0f) return

        if (_hudState.value.isManualFocus) {
            _hudState.update { it.copy(isManualFocus = false) }
            applyCaptureRequestOptions()
        }

        val meterX = if (isPreviewHorizontallyFlipped) (viewWidth - xPx) else xPx
        val point = previewView.meteringPointFactory.createPoint(meterX, yPx)
        val flags = if (_hudState.value.isManualExposure) {
            FocusMeteringAction.FLAG_AF
        } else {
            FocusMeteringAction.FLAG_AF or FocusMeteringAction.FLAG_AE
        }
        val action = FocusMeteringAction.Builder(point, flags)
            .setAutoCancelDuration(4, TimeUnit.SECONDS)
            .build()

        camera.cameraControl.startFocusAndMetering(action)
        _focusTapPoint.value = FocusTapPoint(
            xNorm = (xPx / viewWidth).coerceIn(0.04f, 0.96f),
            yNorm = (yPx / viewHeight).coerceIn(0.04f, 0.96f),
            timestampMs = SystemClock.elapsedRealtime(),
            label = if (_hudState.value.isManualExposure) "AF" else "AF/AE"
        )
    }

    fun clearStatusNotice() {
        _hudState.update { it.copy(statusNotice = null) }
    }

    // --- Video Recording ---

    private fun requestExclusiveRecordingAudioFocus() {
        val am = audioManager ?: return
        abandonRecordingAudioFocus()
        val attrs = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_MEDIA)
            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
            .build()
        val request = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_EXCLUSIVE)
            .setAudioAttributes(attrs)
            .setAcceptsDelayedFocusGain(false)
            .setWillPauseWhenDucked(false)
            .setOnAudioFocusChangeListener { /* Keep camera mic active even if another app pings */ }
            .build()
        activeAudioFocusRequest = request
        runCatching { am.requestAudioFocus(request) }
    }

    private fun abandonRecordingAudioFocus() {
        val am = audioManager ?: return
        val req = activeAudioFocusRequest ?: return
        activeAudioFocusRequest = null
        runCatching { am.abandonAudioFocusRequest(req) }
    }

    private fun scheduleIdleAudioResume(hasAudioPerm: Boolean) {
        postFinalizeResumeJob?.cancel()
        postFinalizeResumeJob = controllerScope.launch {
            delay(AudioLevelMonitor.POST_FINALIZE_RESUME_DELAY_MS)
            if (!isRecordingOrStarting()) {
                audioLevelMonitor.resumeAfterRecording(
                    source = currentSettings.audioSource,
                    hasRecordAudioPermission = hasAudioPerm && !isPreviewAudioPaused
                )
            }
        }
    }

    private fun flushDeferredCaptureOptionsIfIdle() {
        if (hasDeferredCaptureOptions && !isRecordingOrStarting()) {
            hasDeferredCaptureOptions = false
            applyCaptureRequestOptions()
        }
    }

    @SuppressLint("MissingPermission")
    fun toggleRecording(settings: ProCameraSettings) {
        if (activeRecording != null) {
            stopRecording()
            return
        }
        if (_hudState.value.isRecordingStarting || _hudState.value.isRecording) {
            return
        }

        val videoCap = videoCapture ?: return
        currentSettings = settings

        // Cancel any pending throttled Camera2 option pushes so ZERO Camera2 churn fires at start
        pendingCaptureOptionsRunnable?.let { mainHandler.removeCallbacks(it) }
        pendingCaptureOptionsRunnable = null
        postFinalizeResumeJob?.cancel()
        postFinalizeResumeJob = null

        // Flip starting state & throttle analyzer immediately (~6 Hz) BEFORE encoder opens
        analyzer.isRecording = true
        _hudState.update {
            it.copy(
                isRecordingStarting = true,
                audioWarning = null,
                statusNotice = null
            )
        }

        val hasAudioPerm = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED

        recordingLaunchJob?.cancel()
        recordingLaunchJob = controllerScope.launch {
            try {
                // 1. HARD MUTUAL EXCLUSION: stop, join() on IO, and wait 60ms for AudioFlinger HAL release
                audioLevelMonitor.suspendForRecording()

                // 2. Request exclusive transient audio focus so notifications/apps cannot silence mic
                if (hasAudioPerm) {
                    requestExclusiveRecordingAudioFocus()
                }

                // Re-verify camera is still bound after suspend
                val liveVideoCap = videoCapture
                if (liveVideoCap == null || activeRecording != null) {
                    analyzer.isRecording = false
                    abandonRecordingAudioFocus()
                    _hudState.update { it.copy(isRecordingStarting = false) }
                    scheduleIdleAudioResume(hasAudioPerm)
                    return@launch
                }

                val timestamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
                val displayName = "TakaCam_$timestamp"

                val contentValues = ContentValues().apply {
                    put(MediaStore.MediaColumns.DISPLAY_NAME, displayName)
                    put(MediaStore.MediaColumns.MIME_TYPE, "video/mp4")
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                        put(MediaStore.Video.Media.RELATIVE_PATH, "DCIM/TakaCam")
                    }
                }

                val outputOptions = MediaStoreOutputOptions.Builder(
                    context.contentResolver,
                    MediaStore.Video.Media.EXTERNAL_CONTENT_URI
                )
                    .setContentValues(contentValues)
                    .build()

                var pending = liveVideoCap.output.prepareRecording(context, outputOptions)
                if (hasAudioPerm) {
                    pending = pending.withAudioEnabled()
                }

                activeRecording = pending.start(mainExecutor) { event ->
                    when (event) {
                        is VideoRecordEvent.Start -> {
                            _hudState.update {
                                it.copy(
                                    isRecording = true,
                                    isRecordingStarting = false,
                                    recordingDurationNs = 0L,
                                    audioWarning = null,
                                    statusNotice = null
                                )
                            }
                        }
                        is VideoRecordEvent.Status -> {
                            val stats = event.recordingStats
                            val audioStats = stats.audioStats
                            val audioWarn = when (audioStats.audioState) {
                                AudioStats.AUDIO_STATE_SOURCE_SILENCED -> "MIC SILENCED"
                                AudioStats.AUDIO_STATE_SOURCE_ERROR -> "MIC ERROR"
                                AudioStats.AUDIO_STATE_ENCODER_ERROR -> "AUDIO ERR"
                                else -> null
                            }
                            _hudState.update {
                                it.copy(
                                    recordingDurationNs = stats.recordedDurationNanos,
                                    audioWarning = audioWarn
                                )
                            }
                            audioLevelMonitor.updateFromRecordingAmplitude(
                                audioAmplitude = audioStats.audioAmplitude,
                                warningBadge = audioWarn
                            )
                        }
                        is VideoRecordEvent.Finalize -> {
                            activeRecording = null
                            analyzer.isRecording = false
                            abandonRecordingAudioFocus()

                            val savedUri = if (!event.hasError()) {
                                event.outputResults.outputUri
                            } else {
                                null
                            }
                            val notice = if (!event.hasError()) {
                                "Saved DCIM/TakaCam/$displayName.mp4"
                            } else {
                                "Recording error (${event.error})"
                            }
                            _hudState.update {
                                it.copy(
                                    isRecording = false,
                                    isRecordingStarting = false,
                                    recordingDurationNs = 0L,
                                    audioWarning = null,
                                    lastRecordedUri = savedUri ?: it.lastRecordedUri,
                                    statusNotice = notice
                                )
                            }
                            if (!event.hasError()) {
                                _mediaRefreshTick.value = SystemClock.elapsedRealtime()
                            }
                            flushDeferredCaptureOptionsIfIdle()
                            // Resume idle preview metering ONLY after 150ms post-Finalize HAL cooldown
                            scheduleIdleAudioResume(hasAudioPerm)
                        }
                    }
                }
            } catch (t: Throwable) {
                activeRecording = null
                analyzer.isRecording = false
                abandonRecordingAudioFocus()
                _hudState.update {
                    it.copy(
                        isRecording = false,
                        isRecordingStarting = false,
                        recordingDurationNs = 0L,
                        audioWarning = null,
                        statusNotice = "Start recording failed: ${t.localizedMessage ?: "unknown"}"
                    )
                }
                flushDeferredCaptureOptionsIfIdle()
                scheduleIdleAudioResume(hasAudioPerm)
            }
        }
    }

    fun stopRecording() {
        runCatching { activeRecording?.stop() }
    }

    fun shutdown() {
        pendingCaptureOptionsRunnable?.let { mainHandler.removeCallbacks(it) }
        pendingCaptureOptionsRunnable = null
        recordingLaunchJob?.cancel()
        recordingLaunchJob = null
        postFinalizeResumeJob?.cancel()
        postFinalizeResumeJob = null
        observedZoomObserver?.let { obs -> observedZoomLiveData?.removeObserver(obs) }
        observedZoomLiveData = null
        observedZoomObserver = null
        analyzer.isRecording = false
        stopRecording()
        abandonRecordingAudioFocus()
        audioLevelMonitor.stopAll()
        controllerScope.cancel()
        runCatching { cameraProvider?.unbindAll() }
        analysisExecutor.shutdown()
    }

    companion object {
        private const val CAPTURE_OPTIONS_THROTTLE_MS = 33L // ~30Hz smooth live preview updates
        private const val USER_ZOOM_SYNC_GRACE_MS = 160L // Prevent async HAL lag from fighting smooth drag/pinch
    }
}
