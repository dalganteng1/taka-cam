package com.takacam.pro.audio

import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.SystemClock
import com.takacam.pro.model.AudioMeterState
import com.takacam.pro.model.AudioSourceOption
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.abs
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.sqrt

/**
 * Abstraction for idle-preview PCM capture so AudioLevelMonitor's recording mutual-exclusion
 * gate and lifecycle state machine can be unit tested deterministically on the JVM.
 */
fun interface IdleAudioCaptureRunner {
    suspend fun runCapture(
        source: AudioSourceOption,
        isRecordingActive: () -> Boolean,
        onLevel: (leftDb: Float, rightDb: Float, badge: String) -> Unit,
        onFallbackExhausted: (badge: String) -> Unit
    )
}

/**
 * Live stereo/mono VU meter (-48..0 dB) with smooth cinema decay, hardware-safe
 * CAMCORDER default, and strict hard mutual exclusion with CameraX Recorder.
 *
 * CRITICAL HARDWARE SAFETY (Redmi Note 14 5G / Android 16 / MediaTek):
 * - Default source is CAMCORDER (stable on Xiaomi/MediaTek Audio HAL), with MIC and UNPROCESSED optional.
 * - `recordingActive` AtomicBoolean + `lifecycleMutex` guarantee ZERO concurrent AudioRecord capture:
 *   1. `suspendForRecording()` flips `recordingActive = true` IMMEDIATELY so no LaunchedEffect,
 *      onResume, settings change, or fallback loop can EVER call `start()` while recording.
 *   2. Cancels and `join()`s the idle capture job on IO so `audioRecord.stop()` + `release()`
 *      complete 100% deterministically.
 *   3. Waits 60ms so Android AudioFlinger HAL fully frees the hardware input stream BEFORE
 *      CameraX Recorder opens its AudioRecord.
 * - During active recording: feeds VU meter directly from CameraX
 *   VideoRecordEvent.Status.recordingStats.audioStats.
 * - ONLY after VideoRecordEvent.Finalize (+150ms grace delay) does `resumeAfterRecording()`
 *   clear `recordingActive` and restart idle preview metering.
 */
class AudioLevelMonitor(
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val halReleaseDelayMs: Long = HAL_RELEASE_DELAY_MS,
    private val captureRunner: IdleAudioCaptureRunner? = null
) {

    private val scope = CoroutineScope(SupervisorJob() + ioDispatcher)
    private val lifecycleMutex = Mutex()
    private val recordLock = Any()
    private val recordingActive = AtomicBoolean(false)

    private var monitorJob: Job? = null
    private var activeAudioRecord: AudioRecord? = null

    @Volatile
    private var desiredSource: AudioSourceOption = AudioSourceOption.CAMCORDER

    private var smoothedLeftDb: Float = MIN_DB
    private var smoothedRightDb: Float = MIN_DB
    private var heldPeakDb: Float = MIN_DB

    private val _meterState = MutableStateFlow(AudioMeterState())
    val meterState: StateFlow<AudioMeterState> = _meterState.asStateFlow()

    val isRecordingActive: Boolean
        get() = recordingActive.get()

    val isIdleMonitorRunning: Boolean
        get() = monitorJob?.isActive == true

    /**
     * Alias for startIdleMonitoring(). Strict no-op whenever recordingActive == true.
     */
    fun start(
        source: AudioSourceOption,
        hasRecordAudioPermission: Boolean
    ) {
        startIdleMonitoring(source, hasRecordAudioPermission)
    }

    @SuppressLint("MissingPermission")
    fun startIdleMonitoring(
        source: AudioSourceOption,
        hasRecordAudioPermission: Boolean
    ) {
        desiredSource = source
        // Strict immediate gate: NEVER start idle AudioRecord while recording is active or starting.
        if (!hasRecordAudioPermission || recordingActive.get()) {
            return
        }

        scope.launch {
            lifecycleMutex.withLock {
                if (recordingActive.get()) {
                    return@withLock
                }
                cancelAndJoinIdleLocked()
                if (recordingActive.get()) {
                    return@withLock
                }

                monitorJob = scope.launch {
                    val runner = captureRunner
                    if (runner != null) {
                        runner.runCapture(
                            source = source,
                            isRecordingActive = { recordingActive.get() },
                            onLevel = { leftDb, rightDb, badge ->
                                if (!recordingActive.get()) {
                                    publishSmoothed(
                                        rawLeftDb = leftDb,
                                        rawRightDb = rightDb,
                                        badge = badge,
                                        fromRecorder = false,
                                        warningBadge = null
                                    )
                                }
                            },
                            onFallbackExhausted = { badge ->
                                if (!recordingActive.get()) {
                                    _meterState.value = AudioMeterState(
                                        leftDb = MIN_DB,
                                        rightDb = MIN_DB,
                                        peakDb = MIN_DB,
                                        isClipped = false,
                                        activeSourceBadge = badge,
                                        isFromRecorderStats = false,
                                        warningBadge = null
                                    )
                                }
                            }
                        )
                    } else {
                        runAndroidAudioRecordLoop(source)
                    }
                }
            }
        }
    }

    /**
     * MUST be awaited BEFORE CameraX PendingRecording.start().
     * 1. Flips recordingActive = true IMMEDIATELY (blocks any concurrent start() calls).
     * 2. Cancels and joins the idle capture job on IO so stop() + release() have 100% completed.
     * 3. Delays 60ms so Android AudioFlinger HAL cleanly frees the hardware mic stream.
     */
    suspend fun suspendForRecording() {
        recordingActive.set(true)
        withContext(ioDispatcher) {
            lifecycleMutex.withLock {
                cancelAndJoinIdleLocked()
            }
        }
        if (halReleaseDelayMs > 0L) {
            delay(halReleaseDelayMs)
        }
    }

    /**
     * Feeds live audio amplitude + silence/error status from CameraX VideoRecordEvent.Status.
     */
    fun updateFromRecordingAmplitude(
        audioAmplitude: Double,
        warningBadge: String? = null
    ) {
        if (!recordingActive.get()) return
        val normalized = when {
            audioAmplitude.isNaN() || audioAmplitude <= 0.0 -> 0.0
            audioAmplitude > 1.0 -> (audioAmplitude / 32767.0).coerceIn(0.0, 1.0)
            else -> audioAmplitude.coerceIn(0.0, 1.0)
        }
        val db = linearToDb(normalized)
        publishSmoothed(
            rawLeftDb = db,
            rawRightDb = db,
            badge = desiredSource.badge,
            fromRecorder = true,
            warningBadge = warningBadge
        )
    }

    /**
     * Clears the recording gate ONLY after VideoRecordEvent.Finalize (+ grace delay)
     * and optionally resumes idle preview metering.
     */
    fun resumeAfterRecording(
        source: AudioSourceOption,
        hasRecordAudioPermission: Boolean
    ) {
        desiredSource = source
        recordingActive.set(false)
        _meterState.value = _meterState.value.copy(
            isFromRecorderStats = false,
            warningBadge = null
        )
        if (hasRecordAudioPermission) {
            startIdleMonitoring(source, hasRecordAudioPermission = true)
        }
    }

    /**
     * Pauses idle preview metering (e.g., when Gallery/Player opens) without touching
     * the recording gate if a recording is somehow active.
     */
    fun stopIdleMonitoring() {
        scope.launch {
            lifecycleMutex.withLock {
                cancelAndJoinIdleLocked()
            }
        }
        if (!recordingActive.get()) {
            resetMeterReadout()
        }
    }

    /**
     * Full shutdown on Activity destroy / controller shutdown.
     */
    fun stopAll() {
        recordingActive.set(false)
        val jobToCancel = monitorJob
        monitorJob = null
        jobToCancel?.cancel()
        releaseActiveRecordSynchronized()
        resetMeterReadout()
    }

    private fun resetMeterReadout() {
        smoothedLeftDb = MIN_DB
        smoothedRightDb = MIN_DB
        heldPeakDb = MIN_DB
        _meterState.value = _meterState.value.copy(
            leftDb = MIN_DB,
            rightDb = MIN_DB,
            peakDb = MIN_DB,
            isClipped = false,
            isFromRecorderStats = false,
            warningBadge = null
        )
    }

    private suspend fun cancelAndJoinIdleLocked() {
        val job = monitorJob
        monitorJob = null
        job?.cancel()
        releaseActiveRecordSynchronized()
        if (job != null) {
            runCatching { job.join() }
        }
        releaseActiveRecordSynchronized()
    }

    private fun releaseActiveRecordSynchronized() {
        synchronized(recordLock) {
            activeAudioRecord?.let { safeRelease(it) }
            activeAudioRecord = null
        }
    }

    @SuppressLint("MissingPermission")
    private fun CoroutineScope.runAndroidAudioRecordLoop(source: AudioSourceOption) {
        val candidates = buildCandidateChain(source)
        var candidateIndex = 0

        while (isActive && !recordingActive.get() && candidateIndex < candidates.size) {
            val (audioSource, badge) = candidates[candidateIndex]
            val hasNextCandidate = candidateIndex < candidates.lastIndex

            val opened = openAudioRecordForSource(audioSource, badge)
            if (opened == null) {
                candidateIndex++
                continue
            }

            val (audioRecord, isStereo, actualBadge, bufferShorts) = opened
            synchronized(recordLock) {
                if (recordingActive.get() || !isActive) {
                    safeRelease(audioRecord)
                    return
                }
                activeAudioRecord = audioRecord
            }

            val buffer = ShortArray(bufferShorts.coerceAtLeast(1024))
            var shouldFallbackToNext = false
            var hasSeenNonZeroPcm = false
            var zeroStartMs = SystemClock.elapsedRealtime()
            var lastPublishMs = 0L

            try {
                if (recordingActive.get() || !isActive) {
                    return
                }
                audioRecord.startRecording()
                if (audioRecord.recordingState != AudioRecord.RECORDSTATE_RECORDING) {
                    shouldFallbackToNext = true
                }

                while (isActive && !recordingActive.get() && !shouldFallbackToNext) {
                    val read = audioRecord.read(buffer, 0, buffer.size)
                    val nowMs = SystemClock.elapsedRealtime()

                    if (recordingActive.get() || !isActive) {
                        break
                    }

                    if (read < 0) {
                        shouldFallbackToNext = true
                        break
                    }

                    if (read == 0) {
                        if (hasNextCandidate && !hasSeenNonZeroPcm && nowMs - zeroStartMs >= ZERO_SIGNAL_FALLBACK_MS) {
                            shouldFallbackToNext = true
                        }
                        continue
                    }

                    var maxAbs = 0
                    val leftDb: Float
                    val rightDb: Float

                    if (isStereo && read >= 2) {
                        var sumL = 0.0
                        var sumR = 0.0
                        var frames = 0
                        var i = 0
                        while (i + 1 < read) {
                            val lInt = buffer[i].toInt()
                            val rInt = buffer[i + 1].toInt()
                            val absL = abs(lInt)
                            val absR = abs(rInt)
                            if (absL > maxAbs) maxAbs = absL
                            if (absR > maxAbs) maxAbs = absR
                            sumL += lInt.toDouble() * lInt.toDouble()
                            sumR += rInt.toDouble() * rInt.toDouble()
                            frames++
                            i += 2
                        }
                        val rmsL = if (frames > 0) sqrt(sumL / frames) else 0.0
                        val rmsR = if (frames > 0) sqrt(sumR / frames) else 0.0
                        leftDb = linearToDb(rmsL / 32767.0)
                        rightDb = linearToDb(rmsR / 32767.0)
                    } else {
                        var sum = 0.0
                        for (i in 0 until read) {
                            val sInt = buffer[i].toInt()
                            val absS = abs(sInt)
                            if (absS > maxAbs) maxAbs = absS
                            sum += sInt.toDouble() * sInt.toDouble()
                        }
                        val rms = sqrt(sum / read.toDouble())
                        val monoDb = linearToDb(rms / 32767.0)
                        leftDb = monoDb
                        rightDb = monoDb
                    }

                    if (maxAbs > 0) {
                        hasSeenNonZeroPcm = true
                        zeroStartMs = nowMs
                    } else if (hasNextCandidate && !hasSeenNonZeroPcm && nowMs - zeroStartMs >= ZERO_SIGNAL_FALLBACK_MS) {
                        shouldFallbackToNext = true
                        break
                    }

                    if (!recordingActive.get() && (nowMs - lastPublishMs >= UI_PUBLISH_INTERVAL_MS)) {
                        lastPublishMs = nowMs
                        publishSmoothed(
                            rawLeftDb = leftDb,
                            rawRightDb = rightDb,
                            badge = actualBadge,
                            fromRecorder = false,
                            warningBadge = null
                        )
                    }
                }
            } catch (_: Throwable) {
                shouldFallbackToNext = hasNextCandidate && !recordingActive.get() && isActive
            } finally {
                synchronized(recordLock) {
                    if (activeAudioRecord === audioRecord) {
                        activeAudioRecord = null
                    }
                    safeRelease(audioRecord)
                }
            }

            if (shouldFallbackToNext && !recordingActive.get()) {
                candidateIndex++
            } else {
                break
            }
        }

        if (candidateIndex >= candidates.size && !recordingActive.get()) {
            _meterState.value = AudioMeterState(
                leftDb = MIN_DB,
                rightDb = MIN_DB,
                peakDb = MIN_DB,
                isClipped = false,
                activeSourceBadge = source.badge,
                isFromRecorderStats = false,
                warningBadge = null
            )
        }
    }

    private fun publishSmoothed(
        rawLeftDb: Float,
        rawRightDb: Float,
        badge: String,
        fromRecorder: Boolean,
        warningBadge: String?
    ) {
        smoothedLeftDb = smoothLevel(smoothedLeftDb, rawLeftDb)
        smoothedRightDb = smoothLevel(smoothedRightDb, rawRightDb)
        val currentMax = max(smoothedLeftDb, smoothedRightDb)
        heldPeakDb = if (currentMax >= heldPeakDb) {
            currentMax
        } else {
            (heldPeakDb - 0.9f).coerceAtLeast(currentMax)
        }

        _meterState.value = AudioMeterState(
            leftDb = smoothedLeftDb,
            rightDb = smoothedRightDb,
            peakDb = heldPeakDb,
            isClipped = currentMax >= -1.0f,
            activeSourceBadge = badge,
            isFromRecorderStats = fromRecorder,
            warningBadge = warningBadge
        )
    }

    private fun smoothLevel(prev: Float, target: Float): Float {
        return if (target >= prev) {
            prev + (target - prev) * 0.72f
        } else {
            (prev - 2.0f).coerceAtLeast(target)
        }.coerceIn(MIN_DB, MAX_DB)
    }

    private fun linearToDb(normalized: Double): Float {
        if (normalized <= 0.00008) return MIN_DB
        val db = (20.0 * log10(abs(normalized))).toFloat()
        return db.coerceIn(MIN_DB, MAX_DB)
    }

    private data class OpenedAudioRecord(
        val record: AudioRecord,
        val isStereo: Boolean,
        val badge: String,
        val bufferShorts: Int
    )

    private fun buildCandidateChain(preferred: AudioSourceOption): List<Pair<Int, String>> {
        return when (preferred) {
            AudioSourceOption.CAMCORDER -> listOf(
                MediaRecorder.AudioSource.CAMCORDER to "CAM",
                MediaRecorder.AudioSource.MIC to "MIC"
            )
            AudioSourceOption.MIC -> listOf(
                MediaRecorder.AudioSource.MIC to "MIC"
            )
            AudioSourceOption.UNPROCESSED -> listOf(
                MediaRecorder.AudioSource.UNPROCESSED to "RAW",
                MediaRecorder.AudioSource.CAMCORDER to "CAM",
                MediaRecorder.AudioSource.MIC to "MIC"
            )
        }
    }

    @SuppressLint("MissingPermission")
    private fun openAudioRecordForSource(
        audioSource: Int,
        badge: String
    ): OpenedAudioRecord? {
        val sampleRates = listOf(SAMPLE_RATE_PRIMARY, SAMPLE_RATE_FALLBACK)
        val channelConfigs = listOf(
            AudioFormat.CHANNEL_IN_STEREO to true,
            AudioFormat.CHANNEL_IN_MONO to false
        )

        for (sampleRate in sampleRates) {
            for ((channelConfig, isStereo) in channelConfigs) {
                if (recordingActive.get()) return null
                val minBuf = AudioRecord.getMinBufferSize(
                    sampleRate,
                    channelConfig,
                    AudioFormat.ENCODING_PCM_16BIT
                )
                if (minBuf <= 0) continue

                val bufferSize = (minBuf * 2).coerceAtLeast(4096)
                val record = runCatching {
                    AudioRecord(
                        audioSource,
                        sampleRate,
                        channelConfig,
                        AudioFormat.ENCODING_PCM_16BIT,
                        bufferSize
                    )
                }.getOrNull()

                if (record != null && record.state == AudioRecord.STATE_INITIALIZED) {
                    return OpenedAudioRecord(
                        record = record,
                        isStereo = isStereo,
                        badge = badge,
                        bufferShorts = (bufferSize / 2).coerceAtMost(2048)
                    )
                } else {
                    record?.let { safeRelease(it) }
                }
            }
        }
        return null
    }

    private fun safeRelease(record: AudioRecord) {
        runCatching {
            if (record.recordingState == AudioRecord.RECORDSTATE_RECORDING) {
                record.stop()
            }
        }
        runCatching {
            record.release()
        }
    }

    companion object {
        const val MIN_DB = -48f
        const val MAX_DB = 0f
        const val HAL_RELEASE_DELAY_MS = 60L
        const val POST_FINALIZE_RESUME_DELAY_MS = 150L
        private const val SAMPLE_RATE_PRIMARY = 48000
        private const val SAMPLE_RATE_FALLBACK = 44100
        private const val ZERO_SIGNAL_FALLBACK_MS = 600L
        private const val UI_PUBLISH_INTERVAL_MS = 65L
    }
}
