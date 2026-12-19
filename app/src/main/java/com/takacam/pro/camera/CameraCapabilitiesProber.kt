package com.takacam.pro.camera

import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CaptureRequest
import androidx.camera.camera2.interop.Camera2CameraInfo
import androidx.camera.core.CameraInfo
import androidx.camera.core.DynamicRange
import androidx.camera.video.Quality
import androidx.camera.video.Recorder
import com.takacam.pro.model.LensCapabilities
import com.takacam.pro.model.ProCameraSettings
import com.takacam.pro.model.VideoResolution

object CameraCapabilitiesProber {

    fun probe(
        cameraInfo: CameraInfo,
        settings: ProCameraSettings
    ): LensCapabilities {
        val c2Info = Camera2CameraInfo.from(cameraInfo)
        val cameraId = c2Info.cameraId

        val hwLevel = c2Info.getCameraCharacteristic(
            CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL
        )
        val hardwareLevelName = when (hwLevel) {
            CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_3 -> "LEVEL_3"
            CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_FULL -> "FULL"
            CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_LIMITED -> "LIMITED"
            CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_LEGACY -> "LEGACY"
            CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_EXTERNAL -> "EXTERNAL"
            else -> "UNKNOWN"
        }

        val capabilities = c2Info.getCameraCharacteristic(
            CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES
        ) ?: IntArray(0)
        val supportsManualSensor = capabilities.contains(
            CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES_MANUAL_SENSOR
        ) || hwLevel == CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_3 ||
            hwLevel == CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_FULL

        val isoRange = c2Info.getCameraCharacteristic(
            CameraCharacteristics.SENSOR_INFO_SENSITIVITY_RANGE
        )
        val isoMin = (isoRange?.lower ?: 100).coerceAtLeast(25)
        val isoMax = (isoRange?.upper ?: 3200).coerceAtLeast(isoMin)

        val exposureRange = c2Info.getCameraCharacteristic(
            CameraCharacteristics.SENSOR_INFO_EXPOSURE_TIME_RANGE
        )
        val shutterMinNs = (exposureRange?.lower ?: 125_000L).coerceAtLeast(10_000L)
        val shutterMaxNs = (exposureRange?.upper ?: 33_333_333L).coerceAtLeast(shutterMinNs)

        val minFocusDistance = (
            c2Info.getCameraCharacteristic(
                CameraCharacteristics.LENS_INFO_MINIMUM_FOCUS_DISTANCE
            ) ?: 0f
            ).coerceAtLeast(0f)

        val apertures = c2Info.getCameraCharacteristic(
            CameraCharacteristics.LENS_INFO_AVAILABLE_APERTURES
        )
        val aperture = apertures?.firstOrNull()?.takeIf { it > 0f } ?: 1.8f

        val rawFpsRanges = c2Info.getCameraCharacteristic(
            CameraCharacteristics.CONTROL_AE_AVAILABLE_TARGET_FPS_RANGES
        )
        val availableFpsRanges = rawFpsRanges
            ?.map { FpsRange(it.lower, it.upper) }
            ?.distinct()
            ?.sortedWith(compareBy<FpsRange> { it.max }.thenBy { it.min })
            ?.takeIf { it.isNotEmpty() }
            ?: listOf(FpsRange(30, 30))

        val activeFpsRange = ColorTemperatureMath.selectBestFpsRange(
            availableRanges = availableFpsRanges,
            targetFps = settings.targetFps.fps
        )
        val isTrueCfr = activeFpsRange.isConstant && activeFpsRange.max == settings.targetFps.fps

        val videoCaps = Recorder.getVideoCapabilities(cameraInfo)
        val rawSupportedQualities = runCatching {
            videoCaps.getSupportedQualities(DynamicRange.SDR)
        }.getOrDefault(emptyList())

        val supportedResolutions = VideoResolution.entries.filter { res ->
            rawSupportedQualities.contains(res.quality)
        }.ifEmpty {
            listOf(VideoResolution.FHD_1080P)
        }

        val rawQualityLabels = rawSupportedQualities.mapNotNull { quality ->
            when (quality) {
                Quality.UHD -> "UHD"
                Quality.FHD -> "FHD"
                Quality.HD -> "HD"
                Quality.SD -> "SD"
                else -> null
            }
        }.ifEmpty {
            supportedResolutions.map { it.shortLabel }
        }

        // Safely clamp requested resolution to highest supported quality <= selected setting
        val activeResolution = ResolutionPolicy.resolveEffectiveTarget(
            requested = settings.resolution,
            supported = supportedResolutions
        )

        val supportsStabilization = runCatching {
            videoCaps.isStabilizationSupported
        }.getOrDefault(false)

        val oisModes = c2Info.getCameraCharacteristic(
            CameraCharacteristics.LENS_INFO_AVAILABLE_OPTICAL_STABILIZATION
        ) ?: IntArray(0)
        val supportsOis = oisModes.contains(CaptureRequest.LENS_OPTICAL_STABILIZATION_MODE_ON)

        val zoomState = cameraInfo.zoomState.value
        val minZoom = (zoomState?.minZoomRatio ?: 1.0f).coerceAtLeast(0.5f)
        val maxZoom = (zoomState?.maxZoomRatio ?: 4.0f).coerceAtLeast(minZoom)
        val hasUltraWide = minZoom < 0.9f

        // Probe ISP Tonemap / Color Effect / Edge / Noise Reduction capabilities safely
        val tonemapModes = c2Info.getCameraCharacteristic(
            CameraCharacteristics.TONEMAP_AVAILABLE_TONE_MAP_MODES
        ) ?: IntArray(0)
        val supportsTonemapCurve = tonemapModes.contains(CaptureRequest.TONEMAP_MODE_CONTRAST_CURVE)
        val maxCurvePoints = (
            c2Info.getCameraCharacteristic(
                CameraCharacteristics.TONEMAP_MAX_CURVE_POINTS
            ) ?: ColorProfileEngine.DEFAULT_CURVE_POINTS
            ).coerceAtLeast(2)

        val availableEffects = c2Info.getCameraCharacteristic(
            CameraCharacteristics.CONTROL_AVAILABLE_EFFECTS
        ) ?: IntArray(0)
        val supportsMonoEffect = availableEffects.contains(CaptureRequest.CONTROL_EFFECT_MODE_MONO)

        val edgeModes = c2Info.getCameraCharacteristic(
            CameraCharacteristics.EDGE_AVAILABLE_EDGE_MODES
        ) ?: IntArray(0)
        val supportsEdgeOff = edgeModes.contains(CaptureRequest.EDGE_MODE_OFF)

        val nrModes = c2Info.getCameraCharacteristic(
            CameraCharacteristics.NOISE_REDUCTION_AVAILABLE_NOISE_REDUCTION_MODES
        ) ?: IntArray(0)
        val supportsNrMinimal = nrModes.contains(CaptureRequest.NOISE_REDUCTION_MODE_MINIMAL)

        val ispColorCaps = IspColorCapabilities(
            supportsTonemapCurve = supportsTonemapCurve,
            maxCurvePoints = maxCurvePoints,
            supportsMonoEffect = supportsMonoEffect,
            supportsEdgeOff = supportsEdgeOff,
            supportsNoiseReductionMinimal = supportsNrMinimal
        )

        return LensCapabilities(
            cameraId = cameraId,
            hardwareLevelName = hardwareLevelName,
            supportsManualSensor = supportsManualSensor,
            isoMin = isoMin,
            isoMax = isoMax,
            shutterMinNs = shutterMinNs,
            shutterMaxNs = shutterMaxNs,
            minFocusDistance = minFocusDistance,
            aperture = aperture,
            availableFpsRanges = availableFpsRanges,
            activeFpsRange = activeFpsRange,
            isTrueCfr = isTrueCfr,
            supportedQualities = supportedResolutions,
            rawSupportedQualityLabels = rawQualityLabels,
            activeResolution = activeResolution,
            minZoomRatio = minZoom,
            maxZoomRatio = maxZoom,
            hasUltraWide = hasUltraWide,
            supportsVideoStabilization = supportsStabilization,
            supportsOpticalStabilization = supportsOis,
            ispColorCapabilities = ispColorCaps
        )
    }
}
