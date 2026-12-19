package com.takacam.pro.camera

import android.content.pm.ActivityInfo
import android.view.OrientationEventListener
import android.view.Surface
import com.takacam.pro.model.OrientationLock

/**
 * Rotation policy for Taka Cam.
 *
 * Strictly forbids 180° upside-down Reverse Portrait so the shutter button can NEVER flip
 * to the top edge of the phone:
 * - AUTO      -> SCREEN_ORIENTATION_SENSOR (0°, 90°, 270° only; never 180°)
 * - LANDSCAPE -> SCREEN_ORIENTATION_SENSOR_LANDSCAPE (90°, 270° only)
 * - PORTRAIT  -> SCREEN_ORIENTATION_PORTRAIT (upright 0° only; never 180°)
 * - Recording -> SCREEN_ORIENTATION_LOCKED
 */
object OrientationPolicy {

    const val BUCKET_PORTRAIT_UPRIGHT = 0
    const val BUCKET_LANDSCAPE_RIGHT = 1
    const val BUCKET_LANDSCAPE_LEFT = 3

    fun resolveRequestedOrientation(
        lock: OrientationLock,
        isRecordingOrStarting: Boolean
    ): Int {
        if (isRecordingOrStarting) {
            return ActivityInfo.SCREEN_ORIENTATION_LOCKED
        }
        return when (lock) {
            OrientationLock.AUTO -> ActivityInfo.SCREEN_ORIENTATION_SENSOR
            OrientationLock.LANDSCAPE -> ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
            OrientationLock.PORTRAIT -> ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
        }
    }

    /**
     * Maps raw physical sensor angle (0..359°) to safe 90° buckets with ±20° windows,
     * explicitly ignoring upside-down 180° (160..200°) and diagonal deadzones.
     */
    fun resolveSafeSensorBucket(orientationDegrees: Int): Int? {
        if (orientationDegrees == OrientationEventListener.ORIENTATION_UNKNOWN ||
            orientationDegrees !in 0..359
        ) {
            return null
        }
        return when {
            orientationDegrees >= 340 || orientationDegrees <= 20 -> BUCKET_PORTRAIT_UPRIGHT
            orientationDegrees in 70..110 -> BUCKET_LANDSCAPE_RIGHT
            orientationDegrees in 250..290 -> BUCKET_LANDSCAPE_LEFT
            else -> null
        }
    }

    /**
     * In Landscape, keeps the shutter rail permanently anchored to the physical bottom
     * (USB-C / chin edge) of the phone instead of jumping to the earpiece/top edge:
     * - Surface.ROTATION_90  (CCW landscape): physical bottom is on the RIGHT edge -> false
     * - Surface.ROTATION_270 (CW landscape):  physical bottom is on the LEFT edge  -> true
     */
    fun isShutterOnLeftEdgeInLandscape(displayRotation: Int): Boolean {
        return displayRotation == Surface.ROTATION_270
    }

    /**
     * Sanitizes a Surface rotation constant so CameraX use cases never adopt ROTATION_180.
     * Returns null for unrecognized values.
     */
    fun sanitizeTargetRotation(rotation: Int, fallback: Int = Surface.ROTATION_0): Int? {
        return when (rotation) {
            Surface.ROTATION_0,
            Surface.ROTATION_90,
            Surface.ROTATION_270 -> rotation
            Surface.ROTATION_180 -> if (
                fallback == Surface.ROTATION_0 ||
                fallback == Surface.ROTATION_90 ||
                fallback == Surface.ROTATION_270
            ) {
                fallback
            } else {
                Surface.ROTATION_0
            }
            else -> null
        }
    }
}
