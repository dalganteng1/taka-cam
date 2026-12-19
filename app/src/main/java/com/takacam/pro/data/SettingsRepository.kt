package com.takacam.pro.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.takacam.pro.camera.ColorProfile
import com.takacam.pro.model.AudioSourceOption
import com.takacam.pro.model.FocusPeakingMode
import com.takacam.pro.model.FrameGuideMode
import com.takacam.pro.model.GridMode
import com.takacam.pro.model.LensFacingChoice
import com.takacam.pro.model.OrientationLock
import com.takacam.pro.model.ProCameraSettings
import com.takacam.pro.model.TargetFps
import com.takacam.pro.model.VideoBitrate
import com.takacam.pro.model.VideoResolution
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import java.io.IOException

private val Context.takaCamDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "taka_cam_pro_settings"
)

class SettingsRepository(private val context: Context) {

    private object Keys {
        val RESOLUTION = stringPreferencesKey("resolution")
        val TARGET_FPS = intPreferencesKey("target_fps")
        val BITRATE_MBPS = intPreferencesKey("bitrate_mbps")
        val STABILIZATION = booleanPreferencesKey("stabilization")
        val STABILIZATION_MIGRATED_V231 = booleanPreferencesKey("stabilization_migrated_v231")
        val MIRROR_FRONT = booleanPreferencesKey("mirror_front")
        val FRAME_GUIDE = stringPreferencesKey("frame_guide")
        val GUIDE_MASK_OPACITY = floatPreferencesKey("guide_mask_opacity")
        val GRID_MODE = stringPreferencesKey("grid_mode")
        val FOCUS_PEAKING = stringPreferencesKey("focus_peaking")
        val ZEBRA_ENABLED = booleanPreferencesKey("zebra_enabled")
        val ZEBRA_THRESHOLD = intPreferencesKey("zebra_threshold")
        val HISTOGRAM_ENABLED = booleanPreferencesKey("histogram_enabled")
        val AUDIO_SOURCE = stringPreferencesKey("audio_source")
        val AUDIO_SOURCE_MIGRATED_V22 = booleanPreferencesKey("audio_source_migrated_v22")
        val ORIENTATION_LOCK = stringPreferencesKey("orientation_lock")
        val DEFAULT_LENS = stringPreferencesKey("default_lens")
        val COLOR_PROFILE = stringPreferencesKey("color_profile")
        val AUTO_BLOCK_NOTIFICATIONS = booleanPreferencesKey("auto_block_notifications")
    }

    val settingsFlow: Flow<ProCameraSettings> = context.takaCamDataStore.data
        .catch { exception ->
            if (exception is IOException) {
                emit(androidx.datastore.preferences.core.emptyPreferences())
            } else {
                throw exception
            }
        }
        .map { prefs ->
            ProCameraSettings(
                resolution = VideoResolution.fromName(prefs[Keys.RESOLUTION]),
                targetFps = TargetFps.fromFps(prefs[Keys.TARGET_FPS] ?: 30),
                bitrate = VideoBitrate.fromMbps(prefs[Keys.BITRATE_MBPS] ?: 20),
                stabilizationEnabled = resolveStabilizationEnabled(
                    storedValue = prefs[Keys.STABILIZATION],
                    migratedToV231 = prefs[Keys.STABILIZATION_MIGRATED_V231] == true
                ),
                mirrorFrontPreview = prefs[Keys.MIRROR_FRONT] ?: true,
                frameGuideMode = FrameGuideMode.fromName(prefs[Keys.FRAME_GUIDE]),
                guideMaskOpacity = (prefs[Keys.GUIDE_MASK_OPACITY] ?: 0.28f).coerceIn(0f, 0.90f),
                gridMode = GridMode.fromName(prefs[Keys.GRID_MODE]),
                focusPeakingMode = FocusPeakingMode.fromName(prefs[Keys.FOCUS_PEAKING]),
                zebraEnabled = prefs[Keys.ZEBRA_ENABLED] ?: false,
                zebraThresholdPercent = (prefs[Keys.ZEBRA_THRESHOLD] ?: 85).coerceIn(70, 100),
                histogramEnabled = prefs[Keys.HISTOGRAM_ENABLED] ?: true,
                audioSource = resolveAudioSource(
                    storedName = prefs[Keys.AUDIO_SOURCE],
                    migratedToV22 = prefs[Keys.AUDIO_SOURCE_MIGRATED_V22] == true
                ),
                orientationLock = OrientationLock.fromName(prefs[Keys.ORIENTATION_LOCK]),
                defaultLens = LensFacingChoice.fromName(prefs[Keys.DEFAULT_LENS]),
                colorProfile = ColorProfile.fromName(prefs[Keys.COLOR_PROFILE]),
                autoBlockNotifications = prefs[Keys.AUTO_BLOCK_NOTIFICATIONS] ?: true
            )
        }

    suspend fun setResolution(value: VideoResolution) {
        context.takaCamDataStore.edit { it[Keys.RESOLUTION] = value.name }
    }

    suspend fun setTargetFps(value: TargetFps) {
        context.takaCamDataStore.edit { it[Keys.TARGET_FPS] = value.fps }
    }

    suspend fun setBitrate(value: VideoBitrate) {
        context.takaCamDataStore.edit { it[Keys.BITRATE_MBPS] = value.mbps }
    }

    suspend fun setStabilizationEnabled(enabled: Boolean) {
        context.takaCamDataStore.edit {
            it[Keys.STABILIZATION] = enabled
            it[Keys.STABILIZATION_MIGRATED_V231] = true
        }
    }

    suspend fun setMirrorFrontPreview(enabled: Boolean) {
        context.takaCamDataStore.edit { it[Keys.MIRROR_FRONT] = enabled }
    }

    suspend fun setFrameGuideMode(mode: FrameGuideMode) {
        context.takaCamDataStore.edit { it[Keys.FRAME_GUIDE] = mode.name }
    }

    suspend fun setGuideMaskOpacity(opacity: Float) {
        context.takaCamDataStore.edit { it[Keys.GUIDE_MASK_OPACITY] = opacity.coerceIn(0f, 0.90f) }
    }

    suspend fun setGridMode(mode: GridMode) {
        context.takaCamDataStore.edit { it[Keys.GRID_MODE] = mode.name }
    }

    suspend fun setFocusPeakingMode(mode: FocusPeakingMode) {
        context.takaCamDataStore.edit { it[Keys.FOCUS_PEAKING] = mode.name }
    }

    suspend fun setZebraEnabled(enabled: Boolean) {
        context.takaCamDataStore.edit { it[Keys.ZEBRA_ENABLED] = enabled }
    }

    suspend fun setZebraThresholdPercent(percent: Int) {
        context.takaCamDataStore.edit { it[Keys.ZEBRA_THRESHOLD] = percent.coerceIn(70, 100) }
    }

    suspend fun setHistogramEnabled(enabled: Boolean) {
        context.takaCamDataStore.edit { it[Keys.HISTOGRAM_ENABLED] = enabled }
    }

    suspend fun setAudioSource(source: AudioSourceOption) {
        context.takaCamDataStore.edit {
            it[Keys.AUDIO_SOURCE] = source.name
            it[Keys.AUDIO_SOURCE_MIGRATED_V22] = true
        }
    }

    suspend fun setOrientationLock(lock: OrientationLock) {
        context.takaCamDataStore.edit { it[Keys.ORIENTATION_LOCK] = lock.name }
    }

    suspend fun setDefaultLens(lens: LensFacingChoice) {
        context.takaCamDataStore.edit { it[Keys.DEFAULT_LENS] = lens.name }
    }

    suspend fun setColorProfile(profile: ColorProfile) {
        context.takaCamDataStore.edit { it[Keys.COLOR_PROFILE] = profile.name }
    }

    suspend fun setAutoBlockNotifications(enabled: Boolean) {
        context.takaCamDataStore.edit { it[Keys.AUTO_BLOCK_NOTIFICATIONS] = enabled }
    }

    companion object {
        /**
         * Safely migrates v2.1.0 users who had the legacy default UNPROCESSED persisted
         * to stable CAMCORDER, while respecting explicit v2.2.0+ user selections.
         */
        fun resolveAudioSource(storedName: String?, migratedToV22: Boolean): AudioSourceOption {
            if (!migratedToV22 && storedName == AudioSourceOption.UNPROCESSED.name) {
                return AudioSourceOption.CAMCORDER
            }
            return AudioSourceOption.fromName(storedName)
        }

        /**
         * Migrates legacy default EIS=true to OFF (0ms preview latency, hardware OIS stays ON)
         * unless the user explicitly toggles EIS in v2.3.1+.
         */
        fun resolveStabilizationEnabled(storedValue: Boolean?, migratedToV231: Boolean): Boolean {
            if (!migratedToV231) return false
            return storedValue ?: false
        }
    }
}
