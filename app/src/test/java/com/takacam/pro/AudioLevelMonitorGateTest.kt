package com.takacam.pro

import com.takacam.pro.audio.AudioLevelMonitor
import com.takacam.pro.audio.IdleAudioCaptureRunner
import com.takacam.pro.data.SettingsRepository
import com.takacam.pro.model.AudioSourceOption
import com.takacam.pro.model.ProCameraSettings
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

class AudioLevelMonitorGateTest {

    @Test
    fun defaultAudioSource_isCamcorderAndMigratesLegacyV210Unprocessed() {
        assertEquals(AudioSourceOption.CAMCORDER, ProCameraSettings().audioSource)
        assertEquals(AudioSourceOption.CAMCORDER, AudioSourceOption.fromName(null))
        assertEquals("Camcorder (Stabil)", AudioSourceOption.CAMCORDER.label)

        // Legacy v2.1.0 users with UNPROCESSED persisted (not yet migrated) default to CAMCORDER
        assertEquals(
            AudioSourceOption.CAMCORDER,
            SettingsRepository.resolveAudioSource(
                storedName = AudioSourceOption.UNPROCESSED.name,
                migratedToV22 = false
            )
        )
        // Explicit v2.2.0 user choice of UNPROCESSED or MIC is preserved
        assertEquals(
            AudioSourceOption.UNPROCESSED,
            SettingsRepository.resolveAudioSource(
                storedName = AudioSourceOption.UNPROCESSED.name,
                migratedToV22 = true
            )
        )
        assertEquals(
            AudioSourceOption.MIC,
            SettingsRepository.resolveAudioSource(
                storedName = AudioSourceOption.MIC.name,
                migratedToV22 = false
            )
        )
    }

    @Test
    fun suspendForRecording_joinsIdleCaptureBlocksRestartsAndResumesCleanly() = runBlocking {
        val startCount = AtomicInteger(0)
        val releasedCount = AtomicInteger(0)
        var firstCaptureStarted = CountDownLatch(1)
        var secondCaptureStarted = CountDownLatch(1)

        val runner = IdleAudioCaptureRunner { source, isRecordingActive, onLevel, _ ->
            val callIndex = startCount.incrementAndGet()
            if (callIndex == 1) {
                firstCaptureStarted.countDown()
            } else {
                secondCaptureStarted.countDown()
            }
            try {
                while (!isRecordingActive()) {
                    onLevel(-18f, -18f, source.badge)
                    delay(10L)
                }
            } catch (e: CancellationException) {
                throw e
            } finally {
                releasedCount.incrementAndGet()
            }
        }

        val monitor = AudioLevelMonitor(
            ioDispatcher = Dispatchers.IO,
            halReleaseDelayMs = 15L,
            captureRunner = runner
        )

        try {
            // 1. Start idle monitoring in preview
            monitor.startIdleMonitoring(AudioSourceOption.CAMCORDER, hasRecordAudioPermission = true)
            assertTrue("Idle capture should start", firstCaptureStarted.await(2, TimeUnit.SECONDS))
            assertEquals(1, startCount.get())
            assertFalse(monitor.isRecordingActive)

            // 2. Suspend for recording: MUST flip gate, cancel, and join() before returning
            monitor.suspendForRecording()
            assertTrue("recordingActive must be locked true", monitor.isRecordingActive)
            assertEquals("Idle AudioRecord must be 100% released before returning", 1, releasedCount.get())
            assertFalse("Idle monitor job must no longer be active", monitor.isIdleMonitorRunning)

            // 3. Any attempt to call start() / startIdleMonitoring() while recordingActive == true MUST be a strict NO-OP
            monitor.start(AudioSourceOption.CAMCORDER, hasRecordAudioPermission = true)
            monitor.startIdleMonitoring(AudioSourceOption.MIC, hasRecordAudioPermission = true)
            delay(40L)
            assertEquals("No new idle capture may start while recordingActive == true", 1, startCount.get())

            // 4. Recorder live AudioStats amplitude + silence warning feed works while recordingActive == true
            monitor.updateFromRecordingAmplitude(0.5, warningBadge = null)
            assertTrue(monitor.meterState.value.isFromRecorderStats)
            assertNull(monitor.meterState.value.warningBadge)
            assertTrue(monitor.meterState.value.peakDb > AudioLevelMonitor.MIN_DB)

            monitor.updateFromRecordingAmplitude(0.0, warningBadge = "MIC SILENCED")
            assertEquals("MIC SILENCED", monitor.meterState.value.warningBadge)

            // 5. After Finalize, resumeAfterRecording() unlocks gate, clears warning, and restarts idle metering
            monitor.resumeAfterRecording(AudioSourceOption.CAMCORDER, hasRecordAudioPermission = true)
            assertFalse(monitor.isRecordingActive)
            assertNull(monitor.meterState.value.warningBadge)
            assertTrue("Idle capture should resume cleanly after Finalize", secondCaptureStarted.await(2, TimeUnit.SECONDS))
            assertEquals(2, startCount.get())
        } finally {
            monitor.stopAll()
        }
    }

    @Test
    fun updateFromRecordingAmplitude_ignoredWhenNotInRecordingMode() {
        val monitor = AudioLevelMonitor(
            ioDispatcher = Dispatchers.IO,
            halReleaseDelayMs = 0L,
            captureRunner = IdleAudioCaptureRunner { _, _, _, _ -> }
        )

        monitor.updateFromRecordingAmplitude(0.8, warningBadge = "MIC SILENCED")
        assertFalse(monitor.meterState.value.isFromRecorderStats)
        assertNull(monitor.meterState.value.warningBadge)
        assertEquals(AudioLevelMonitor.MIN_DB, monitor.meterState.value.peakDb, 0.01f)
    }
}
