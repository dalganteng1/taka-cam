package com.takacam.pro.camera

import android.graphics.Bitmap
import android.os.SystemClock
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import com.takacam.pro.model.FocusPeakingMode
import com.takacam.pro.model.TelemetrySnapshot
import kotlin.math.abs

/**
 * Lightweight 320x180 YUV_420_888 analyzer.
 * - Always closes ImageProxy in finally.
 * - Computes 64-bin normalized Luma Histogram.
 * - Generates Focus Peaking edge overlay Bitmap ONLY when peaking is ON.
 * - Generates Zebra overexposure diagonal stripe Bitmap ONLY when zebra is ON.
 */
class FrameTelemetryAnalyzer(
    private val onTelemetryReady: (TelemetrySnapshot) -> Unit
) : ImageAnalysis.Analyzer {

    @Volatile
    var histogramEnabled: Boolean = true

    @Volatile
    var focusPeakingMode: FocusPeakingMode = FocusPeakingMode.OFF

    @Volatile
    var zebraEnabled: Boolean = false

    @Volatile
    var zebraThresholdPercent: Int = 85

    @Volatile
    var isPaused: Boolean = false

    @Volatile
    var isRecording: Boolean = false

    @Volatile
    private var lastProcessedMs: Long = 0L

    private var lumaScratch: ByteArray = ByteArray(0)
    private var peakingPixels: IntArray = IntArray(0)
    private var zebraPixels: IntArray = IntArray(0)

    override fun analyze(image: ImageProxy) {
        try {
            if (isPaused) return
            val needHist = histogramEnabled
            val peaking = focusPeakingMode
            val needPeaking = peaking != FocusPeakingMode.OFF
            val needZebra = zebraEnabled

            if (!needHist && !needPeaking && !needZebra) {
                return
            }

            val recordingNow = isRecording
            val minInterval = when {
                recordingNow && !needPeaking && !needZebra -> RECORDING_HISTOGRAM_INTERVAL_MS
                recordingNow -> RECORDING_OVERLAY_INTERVAL_MS
                else -> MIN_INTERVAL_MS
            }

            val now = SystemClock.elapsedRealtime()
            if (now - lastProcessedMs < minInterval) {
                return
            }
            lastProcessedMs = now

            val width = image.width
            val height = image.height
            if (width <= 2 || height <= 2) return

            val yPlane = image.planes[0]
            val yBuffer = yPlane.buffer
            val rowStride = yPlane.rowStride
            val pixelStride = yPlane.pixelStride

            // CRITICAL FOR MEDIATEK / ANDROID 16:
            // During active recording with no peaking/zebra overlays enabled, skip full Y-plane copy
            // and bitmap creation completely, sampling a lightweight ~6 Hz histogram directly so
            // the video encoder receives 100% uninterrupted ISP sensor buffers.
            if (recordingNow && !needPeaking && !needZebra) {
                val bins = IntArray(64)
                yBuffer.rewind()
                val limit = yBuffer.limit()
                var row = 0
                while (row < height) {
                    val rowOffset = row * rowStride
                    var col = 0
                    while (col < width) {
                        val srcIdx = rowOffset + col * pixelStride
                        if (srcIdx < limit) {
                            bins[(yBuffer.get(srcIdx).toInt() and 0xFF) ushr 2]++
                        }
                        col += 2
                    }
                    row += 2
                }
                onTelemetryReady(
                    TelemetrySnapshot(
                        histogram = normalizeHistogram(bins),
                        peakingBitmap = null,
                        zebraBitmap = null,
                        timestampMs = now
                    )
                )
                return
            }

            val totalPixels = width * height

            if (lumaScratch.size != totalPixels) {
                lumaScratch = ByteArray(totalPixels)
            }

            // Copy Y plane into contiguous scratch array + accumulate 64-bin histogram
            val bins = IntArray(64)
            yBuffer.rewind()
            val limit = yBuffer.limit()

            if (pixelStride == 1 && rowStride == width && limit >= totalPixels) {
                yBuffer.get(lumaScratch, 0, totalPixels)
                if (needHist) {
                    var i = 0
                    while (i < totalPixels) {
                        val luma = lumaScratch[i].toInt() and 0xFF
                        bins[luma ushr 2]++
                        i++
                    }
                }
            } else {
                var dstIdx = 0
                for (row in 0 until height) {
                    val rowOffset = row * rowStride
                    for (col in 0 until width) {
                        val srcIdx = rowOffset + col * pixelStride
                        val v = if (srcIdx < limit) yBuffer.get(srcIdx) else 0
                        lumaScratch[dstIdx++] = v
                        if (needHist) {
                            bins[(v.toInt() and 0xFF) ushr 2]++
                        }
                    }
                }
            }

            val normalizedHistogram = if (needHist) normalizeHistogram(bins) else FloatArray(64)

            val rotation = image.imageInfo.rotationDegrees
            val outW = if (rotation == 90 || rotation == 270) height else width
            val outH = if (rotation == 90 || rotation == 270) width else height
            val outTotal = outW * outH

            val peakingBitmap = if (needPeaking) {
                computePeakingBitmap(
                    luma = lumaScratch,
                    srcW = width,
                    srcH = height,
                    outW = outW,
                    outH = outH,
                    rotation = rotation,
                    outTotal = outTotal,
                    mode = peaking
                )
            } else {
                null
            }

            val zebraBitmap = if (needZebra) {
                computeZebraBitmap(
                    luma = lumaScratch,
                    srcW = width,
                    srcH = height,
                    outW = outW,
                    outH = outH,
                    rotation = rotation,
                    outTotal = outTotal,
                    thresholdPercent = zebraThresholdPercent
                )
            } else {
                null
            }

            onTelemetryReady(
                TelemetrySnapshot(
                    histogram = normalizedHistogram,
                    peakingBitmap = peakingBitmap,
                    zebraBitmap = zebraBitmap,
                    timestampMs = now
                )
            )
        } finally {
            image.close()
        }
    }

    private fun computePeakingBitmap(
        luma: ByteArray,
        srcW: Int,
        srcH: Int,
        outW: Int,
        outH: Int,
        rotation: Int,
        outTotal: Int,
        mode: FocusPeakingMode
    ): Bitmap {
        if (peakingPixels.size != outTotal) {
            peakingPixels = IntArray(outTotal)
        } else {
            peakingPixels.fill(0)
        }

        val edgeColor = when (mode) {
            FocusPeakingMode.RED -> 0xF0FF2E34.toInt()
            FocusPeakingMode.CYAN -> 0xF000E5FF.toInt()
            FocusPeakingMode.OFF -> 0
        }

        val threshold = PEAKING_GRADIENT_THRESHOLD
        for (y in 1 until srcH - 1) {
            val rowPrev = (y - 1) * srcW
            val rowCurr = y * srcW
            val rowNext = (y + 1) * srcW
            for (x in 1 until srcW - 1) {
                val tl = luma[rowPrev + x - 1].toInt() and 0xFF
                val tc = luma[rowPrev + x].toInt() and 0xFF
                val tr = luma[rowPrev + x + 1].toInt() and 0xFF
                val ml = luma[rowCurr + x - 1].toInt() and 0xFF
                val mr = luma[rowCurr + x + 1].toInt() and 0xFF
                val bl = luma[rowNext + x - 1].toInt() and 0xFF
                val bc = luma[rowNext + x].toInt() and 0xFF
                val br = luma[rowNext + x + 1].toInt() and 0xFF

                val gx = -tl + tr - (ml shl 1) + (mr shl 1) - bl + br
                val gy = -tl - (tc shl 1) - tr + bl + (bc shl 1) + br
                val mag = abs(gx) + abs(gy)
                if (mag >= threshold) {
                    val dstIdx = mapRotatedIndex(x, y, srcW, srcH, outW, outH, rotation)
                    peakingPixels[dstIdx] = edgeColor
                }
            }
        }

        return Bitmap.createBitmap(peakingPixels, outW, outH, Bitmap.Config.ARGB_8888)
    }

    private fun computeZebraBitmap(
        luma: ByteArray,
        srcW: Int,
        srcH: Int,
        outW: Int,
        outH: Int,
        rotation: Int,
        outTotal: Int,
        thresholdPercent: Int
    ): Bitmap {
        if (zebraPixels.size != outTotal) {
            zebraPixels = IntArray(outTotal)
        } else {
            zebraPixels.fill(0)
        }

        val thresholdLuma = ((thresholdPercent.coerceIn(70, 100) / 100f) * 255f).toInt()
        val stripeLight = 0xD8FFFFFF.toInt()
        val stripeDark = 0xA812141A.toInt()

        for (y in 0 until srcH) {
            val rowOffset = y * srcW
            for (x in 0 until srcW) {
                val v = luma[rowOffset + x].toInt() and 0xFF
                if (v >= thresholdLuma) {
                    val dstIdx = mapRotatedIndex(x, y, srcW, srcH, outW, outH, rotation)
                    val dx = dstIdx % outW
                    val dy = dstIdx / outW
                    val isStripe = ((dx + dy) shr 2) and 1 == 0
                    zebraPixels[dstIdx] = if (isStripe) stripeLight else stripeDark
                }
            }
        }

        return Bitmap.createBitmap(zebraPixels, outW, outH, Bitmap.Config.ARGB_8888)
    }

    private fun mapRotatedIndex(
        x: Int,
        y: Int,
        srcW: Int,
        srcH: Int,
        outW: Int,
        outH: Int,
        rotation: Int
    ): Int {
        return when (rotation) {
            90 -> {
                val nx = (srcH - 1) - y
                val ny = x
                ny * outW + nx
            }
            180 -> {
                val nx = (srcW - 1) - x
                val ny = (srcH - 1) - y
                ny * outW + nx
            }
            270 -> {
                val nx = y
                val ny = (srcW - 1) - x
                ny * outW + nx
            }
            else -> y * outW + x
        }
    }

    private fun normalizeHistogram(bins: IntArray): FloatArray {
        val normalized = FloatArray(64)
        var maxBin = 1
        for (b in 0 until 64) {
            if (bins[b] > maxBin) maxBin = bins[b]
        }
        val invMax = 1f / maxBin.toFloat()
        for (b in 0 until 64) {
            normalized[b] = (bins[b] * invMax).coerceIn(0f, 1f)
        }
        return normalized
    }

    companion object {
        private const val MIN_INTERVAL_MS = 55L
        private const val RECORDING_HISTOGRAM_INTERVAL_MS = 165L // ~6 Hz lightweight histogram while recording
        private const val RECORDING_OVERLAY_INTERVAL_MS = 120L // ~8 Hz if peaking/zebra explicitly ON while recording
        private const val PEAKING_GRADIENT_THRESHOLD = 145
    }
}
