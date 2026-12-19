package com.takacam.pro

import android.content.pm.ActivityInfo
import android.view.OrientationEventListener
import android.view.Surface
import com.takacam.pro.camera.OrientationPolicy
import com.takacam.pro.model.OrientationLock
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class OrientationPolicyTest {

    @Test
    fun autoModeUsesSensorNeverFullSensor() {
        val orientation = OrientationPolicy.resolveRequestedOrientation(
            lock = OrientationLock.AUTO,
            isRecordingOrStarting = false
        )
        assertEquals(ActivityInfo.SCREEN_ORIENTATION_SENSOR, orientation)
        assertNotEquals(ActivityInfo.SCREEN_ORIENTATION_FULL_SENSOR, orientation)
    }

    @Test
    fun portraitModeUsesUprightPortraitNeverSensorPortrait() {
        val orientation = OrientationPolicy.resolveRequestedOrientation(
            lock = OrientationLock.PORTRAIT,
            isRecordingOrStarting = false
        )
        assertEquals(ActivityInfo.SCREEN_ORIENTATION_PORTRAIT, orientation)
        assertNotEquals(ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT, orientation)
    }

    @Test
    fun landscapeModeUsesSensorLandscape() {
        val orientation = OrientationPolicy.resolveRequestedOrientation(
            lock = OrientationLock.LANDSCAPE,
            isRecordingOrStarting = false
        )
        assertEquals(ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE, orientation)
    }

    @Test
    fun recordingAlwaysLocksCurrentOrientation() {
        for (lock in OrientationLock.entries) {
            assertEquals(
                ActivityInfo.SCREEN_ORIENTATION_LOCKED,
                OrientationPolicy.resolveRequestedOrientation(lock, isRecordingOrStarting = true)
            )
        }
    }

    @Test
    fun sensorBucketsAllowUprightAndLandscapeButForbidUpsideDown180() {
        assertEquals(OrientationPolicy.BUCKET_PORTRAIT_UPRIGHT, OrientationPolicy.resolveSafeSensorBucket(0))
        assertEquals(OrientationPolicy.BUCKET_PORTRAIT_UPRIGHT, OrientationPolicy.resolveSafeSensorBucket(355))
        assertEquals(OrientationPolicy.BUCKET_PORTRAIT_UPRIGHT, OrientationPolicy.resolveSafeSensorBucket(15))
        assertEquals(OrientationPolicy.BUCKET_LANDSCAPE_RIGHT, OrientationPolicy.resolveSafeSensorBucket(90))
        assertEquals(OrientationPolicy.BUCKET_LANDSCAPE_LEFT, OrientationPolicy.resolveSafeSensorBucket(270))

        // Upside-down reverse portrait (180°) MUST be rejected
        assertNull(OrientationPolicy.resolveSafeSensorBucket(180))
        assertNull(OrientationPolicy.resolveSafeSensorBucket(160))
        assertNull(OrientationPolicy.resolveSafeSensorBucket(200))

        // Diagonals & unknown MUST be rejected
        assertNull(OrientationPolicy.resolveSafeSensorBucket(45))
        assertNull(OrientationPolicy.resolveSafeSensorBucket(135))
        assertNull(OrientationPolicy.resolveSafeSensorBucket(225))
        assertNull(OrientationPolicy.resolveSafeSensorBucket(315))
        assertNull(OrientationPolicy.resolveSafeSensorBucket(OrientationEventListener.ORIENTATION_UNKNOWN))
    }

    @Test
    fun sanitizeTargetRotationRejectsRotation180() {
        assertEquals(Surface.ROTATION_0, OrientationPolicy.sanitizeTargetRotation(Surface.ROTATION_0))
        assertEquals(Surface.ROTATION_90, OrientationPolicy.sanitizeTargetRotation(Surface.ROTATION_90))
        assertEquals(Surface.ROTATION_270, OrientationPolicy.sanitizeTargetRotation(Surface.ROTATION_270))

        // ROTATION_180 falls back to last safe orientation instead of flipping upside-down
        assertEquals(
            Surface.ROTATION_0,
            OrientationPolicy.sanitizeTargetRotation(Surface.ROTATION_180, fallback = Surface.ROTATION_0)
        )
        assertEquals(
            Surface.ROTATION_90,
            OrientationPolicy.sanitizeTargetRotation(Surface.ROTATION_180, fallback = Surface.ROTATION_90)
        )
        assertEquals(
            Surface.ROTATION_0,
            OrientationPolicy.sanitizeTargetRotation(Surface.ROTATION_180, fallback = Surface.ROTATION_180)
        )
        assertNull(OrientationPolicy.sanitizeTargetRotation(99))
    }

    @Test
    fun landscapeShutterStaysAnchoredToPhysicalBottomEdgeOfPhone() {
        // ROTATION_90 (phone turned CCW): USB-C bottom is on RIGHT edge -> shutter on right (false)
        assertFalse(OrientationPolicy.isShutterOnLeftEdgeInLandscape(Surface.ROTATION_90))
        // ROTATION_270 (phone turned CW): USB-C bottom is on LEFT edge -> shutter on left (true)
        assertTrue(OrientationPolicy.isShutterOnLeftEdgeInLandscape(Surface.ROTATION_270))
        // Portrait default
        assertFalse(OrientationPolicy.isShutterOnLeftEdgeInLandscape(Surface.ROTATION_0))
    }
}
