package com.takacam.pro.model

import android.graphics.Bitmap
import android.net.Uri
import android.util.Size
import androidx.camera.video.Quality
import com.takacam.pro.camera.BindTier
import com.takacam.pro.camera.ColorProfile
import com.takacam.pro.camera.FpsRange
import com.takacam.pro.camera.IspColorCapabilities

enum class VideoResolution(
    val label: String,
    val shortLabel: String,
    val minShortEdge: Int,
    val targetWidth: Int,
    val targetHeight: Int
) {
    UHD_4K("4K · 2160p", "4K", 2160, 3840, 2160),
    FHD_1080P("1080p · Full HD", "1080p", 1080, 1920, 1080),
    HD_720P("720p · HD", "720p", 720, 1280, 720);

    val quality: Quality
        get() = when (this) {
            UHD_4K -> Quality.UHD
            FHD_1080P -> Quality.FHD
            HD_720P -> Quality.HD
        }

    companion object {
        fun fromName(name: String?): VideoResolution =
            entries.firstOrNull { it.name == name } ?: FHD_1080P
    }
}

enum class TargetFps(val fps: Int, val label: String) {
    FPS_24(24, "24"),
    FPS_25(25, "25"),
    FPS_30(30, "30"),
    FPS_60(60, "60");

    companion object {
        fun fromFps(fps: Int): TargetFps =
            entries.firstOrNull { it.fps == fps } ?: FPS_30
    }
}

enum class VideoBitrate(val mbps: Int, val shortLabel: String) {
    MBPS_12(12, "12M"),
    MBPS_20(20, "20M"),
    MBPS_35(35, "35M"),
    MBPS_50(50, "50M");

    val bitsPerSecond: Int get() = mbps * 1_000_000

    companion object {
        fun fromMbps(mbps: Int): VideoBitrate = when (mbps) {
            12, 15 -> MBPS_12
            20, 25 -> MBPS_20
            35 -> MBPS_35
            50 -> MBPS_50
            else -> entries.firstOrNull { it.mbps == mbps } ?: MBPS_20
        }
    }
}

enum class FrameGuideMode(val label: String, val badge: String, val aspectRatio: Float?) {
    OFF("Off", "OFF", null),
    CRT_4_3("4:3 Frame", "4:3", 4f / 3f),
    PORTRAIT_9_16("9:16 Vertical", "9:16", 9f / 16f),
    SCOPE_239("2.39:1 Scope", "2.39:1", 2.39f);

    companion object {
        fun fromName(name: String?): FrameGuideMode =
            entries.firstOrNull { it.name == name } ?: OFF
    }
}

enum class GridMode(val label: String) {
    OFF("Off"),
    THIRDS("3×3 Thirds"),
    CROSSHAIR("Crosshair");

    companion object {
        fun fromName(name: String?): GridMode =
            entries.firstOrNull { it.name == name } ?: OFF
    }
}

enum class FocusPeakingMode(val label: String, val shortLabel: String) {
    OFF("Off", "OFF"),
    RED("Red Edge", "RED"),
    CYAN("Cyan Edge", "CYAN");

    companion object {
        fun fromName(name: String?): FocusPeakingMode =
            entries.firstOrNull { it.name == name } ?: OFF
    }
}

enum class AudioSourceOption(val label: String, val badge: String) {
    CAMCORDER("Camcorder (Stabil)", "CAM"),
    MIC("Standard Mic", "MIC"),
    UNPROCESSED("Unprocessed Raw", "RAW");

    companion object {
        fun fromName(name: String?): AudioSourceOption =
            entries.firstOrNull { it.name == name } ?: CAMCORDER
    }
}

enum class OrientationLock(val label: String) {
    AUTO("Auto"),
    LANDSCAPE("Landscape"),
    PORTRAIT("Portrait");

    companion object {
        fun fromName(name: String?): OrientationLock =
            entries.firstOrNull { it.name == name } ?: AUTO
    }
}

enum class LensFacingChoice(val label: String) {
    REAR("REAR"),
    FRONT("FRONT");

    companion object {
        fun fromName(name: String?): LensFacingChoice =
            entries.firstOrNull { it.name == name } ?: REAR
    }
}

enum class ScrubDrawerTab(val title: String) {
    FPS("FRAME RATE"),
    SHUTTER("SHUTTER"),
    ISO("ISO"),
    WB("WHITE BALANCE"),
    FOCUS("FOCUS"),
    ZOOM("ZOOM")
}

data class ProCameraSettings(
    val resolution: VideoResolution = VideoResolution.FHD_1080P,
    val targetFps: TargetFps = TargetFps.FPS_30,
    val bitrate: VideoBitrate = VideoBitrate.MBPS_20,
    val stabilizationEnabled: Boolean = true,
    val mirrorFrontPreview: Boolean = true,
    val frameGuideMode: FrameGuideMode = FrameGuideMode.OFF,
    val guideMaskOpacity: Float = 0.28f,
    val gridMode: GridMode = GridMode.OFF,
    val focusPeakingMode: FocusPeakingMode = FocusPeakingMode.OFF,
    val zebraEnabled: Boolean = false,
    val zebraThresholdPercent: Int = 85,
    val histogramEnabled: Boolean = true,
    val audioSource: AudioSourceOption = AudioSourceOption.CAMCORDER,
    val orientationLock: OrientationLock = OrientationLock.AUTO,
    val defaultLens: LensFacingChoice = LensFacingChoice.REAR,
    val colorProfile: ColorProfile = ColorProfile.STD,
    val autoBlockNotifications: Boolean = true,
    val autoCheckUpdates: Boolean = true,
    val dismissedUpdateTag: String = ""
)

data class LensCapabilities(
    val cameraId: String = "0",
    val hardwareLevelName: String = "UNKNOWN",
    val supportsManualSensor: Boolean = false,
    val isoMin: Int = 100,
    val isoMax: Int = 3200,
    val shutterMinNs: Long = 125_000L, // 1/8000s
    val shutterMaxNs: Long = 33_333_333L, // 1/30s
    val minFocusDistance: Float = 0f, // > 0f means manual focus supported
    val aperture: Float = 1.8f,
    val availableFpsRanges: List<FpsRange> = listOf(FpsRange(30, 30)),
    val activeFpsRange: FpsRange = FpsRange(30, 30),
    val isTrueCfr: Boolean = true,
    val supportedQualities: List<VideoResolution> = listOf(VideoResolution.FHD_1080P),
    val rawSupportedQualityLabels: List<String> = listOf("FHD"),
    val activeResolution: VideoResolution = VideoResolution.FHD_1080P,
    val minZoomRatio: Float = 1.0f,
    val maxZoomRatio: Float = 4.0f,
    val hasUltraWide: Boolean = false,
    val supportsVideoStabilization: Boolean = true,
    val ispColorCapabilities: IspColorCapabilities = IspColorCapabilities()
)

data class CameraHudState(
    val isCameraReady: Boolean = false,
    val isBinding: Boolean = false,
    val isRecording: Boolean = false,
    val isRecordingStarting: Boolean = false,
    val recordingDurationNs: Long = 0L,
    val activeLens: LensFacingChoice = LensFacingChoice.REAR,
    val liveIso: Int = 100,
    val liveShutterNs: Long = 16_666_667L, // 1/60s
    val liveAfState: Int = 0,
    val isManualExposure: Boolean = false,
    val isAeLocked: Boolean = false,
    val manualIso: Int = 200,
    val manualShutterNs: Long = 16_666_667L,
    val isManualWb: Boolean = false,
    val manualKelvin: Int = 5200,
    val manualTint: Int = 0,
    val isManualFocus: Boolean = false,
    val manualFocusDiopter: Float = 0f,
    val currentZoomRatio: Float = 1.0f,
    val isThreeUseCaseMode: Boolean = true,
    val actualVideoResolution: Size? = null,
    val activeBindTier: BindTier = BindTier.TIER_1_FULL_3STREAM,
    val activeEncodingBitrateMbps: Int = 20,
    val actualStabilizationActive: Boolean = false,
    val lastRecordedUri: Uri? = null,
    val statusNotice: String? = null,
    val audioWarning: String? = null,
    val capabilities: LensCapabilities = LensCapabilities()
)

data class AudioMeterState(
    val leftDb: Float = -48f,
    val rightDb: Float = -48f,
    val peakDb: Float = -48f,
    val isClipped: Boolean = false,
    val activeSourceBadge: String = "CAM",
    val isFromRecorderStats: Boolean = false,
    val warningBadge: String? = null
)

data class FocusTapPoint(
    val xNorm: Float,
    val yNorm: Float,
    val timestampMs: Long,
    val label: String
)

data class RecordedClip(
    val id: Long,
    val uri: Uri,
    val displayName: String,
    val durationMs: Long,
    val sizeBytes: Long,
    val width: Int,
    val height: Int,
    val dateAddedSec: Long
) {
    val resolutionBadge: String
        get() {
            val shortEdge = minOf(width, height)
            return when {
                shortEdge >= 2000 -> "4K"
                shortEdge >= 1000 -> "1080p"
                shortEdge >= 700 -> "720p"
                shortEdge > 0 -> "${shortEdge}p"
                else -> "MP4"
            }
        }
}

data class TelemetrySnapshot(
    val histogram: FloatArray = FloatArray(64),
    val peakingBitmap: Bitmap? = null,
    val zebraBitmap: Bitmap? = null,
    val timestampMs: Long = 0L
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is TelemetrySnapshot) return false
        return timestampMs == other.timestampMs &&
            peakingBitmap === other.peakingBitmap &&
            zebraBitmap === other.zebraBitmap
    }

    override fun hashCode(): Int {
        var result = timestampMs.hashCode()
        result = 31 * result + (peakingBitmap?.hashCode() ?: 0)
        result = 31 * result + (zebraBitmap?.hashCode() ?: 0)
        return result
    }
}
