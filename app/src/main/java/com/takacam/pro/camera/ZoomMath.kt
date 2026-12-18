package com.takacam.pro.camera

import java.util.Locale
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.roundToInt

data class ZoomLandmark(
    val norm: Float,
    val ratio: Float,
    val label: String
)

/**
 * Pure continuous logarithmic zoom math shared by the Stepless Zoom Ruler,
 * floating Apple Camera Zoom Badge thumb-drag, and viewfinder pinch-to-zoom.
 */
object ZoomMath {

    const val MIN_SAFE_ZOOM = 0.1f
    const val DEFAULT_ZOOM = 1.0f
    const val MAX_USABLE_ZOOM = 10.0f

    /**
     * Computes the usable maximum zoom ratio for silky stepless control,
     * capping extreme digital zoom (e.g. 50x) to [cap] (default 10.0x) while
     * always respecting the lens's real [minZoom].
     */
    fun effectiveMaxZoom(
        minZoom: Float,
        maxZoom: Float,
        cap: Float = MAX_USABLE_ZOOM
    ): Float {
        val safeMin = sanitizeZoom(minZoom, DEFAULT_ZOOM)
        val safeMax = sanitizeZoom(maxZoom, safeMin).coerceAtLeast(safeMin)
        val safeCap = sanitizeZoom(cap, MAX_USABLE_ZOOM)
        return minOf(safeMax, safeCap).coerceAtLeast(safeMin)
    }

    /**
     * Continuous logarithmic interpolation from normalized [t] in [0f..1f]
     * to hardware zoom ratio in [minZoom..maxZoom].
     */
    fun zoomFromT(t: Float, minZoom: Float, maxZoom: Float): Float {
        val safeMin = sanitizeZoom(minZoom, DEFAULT_ZOOM)
        val safeMax = sanitizeZoom(maxZoom, safeMin).coerceAtLeast(safeMin)
        val clampedT = if (t.isFinite()) t.coerceIn(0f, 1f) else 0f
        if (safeMax - safeMin < 1e-4f) return safeMin
        val lnMin = ln(safeMin.toDouble())
        val lnMax = ln(safeMax.toDouble())
        val ratio = exp(lnMin + clampedT.toDouble() * (lnMax - lnMin)).toFloat()
        return ratio.coerceIn(safeMin, safeMax)
    }

    /**
     * Inverse logarithmic mapping from hardware [zoom] ratio in [minZoom..maxZoom]
     * to normalized position [0f..1f].
     */
    fun tFromZoom(zoom: Float, minZoom: Float, maxZoom: Float): Float {
        val safeMin = sanitizeZoom(minZoom, DEFAULT_ZOOM)
        val safeMax = sanitizeZoom(maxZoom, safeMin).coerceAtLeast(safeMin)
        if (safeMax - safeMin < 1e-4f) return 0f
        val safeZoom = if (zoom.isFinite()) zoom.coerceIn(safeMin, safeMax) else safeMin
        val lnMin = ln(safeMin.toDouble())
        val lnMax = ln(safeMax.toDouble())
        val denom = lnMax - lnMin
        if (abs(denom) < 1e-9) return 0f
        return ((ln(safeZoom.toDouble()) - lnMin) / denom).toFloat().coerceIn(0f, 1f)
    }

    /**
     * Returns the safe 1.0x reset target clamped to the camera's [minZoom..maxZoom].
     */
    fun clampResetZoom(minZoom: Float, maxZoom: Float): Float {
        val safeMin = sanitizeZoom(minZoom, DEFAULT_ZOOM)
        val safeMax = sanitizeZoom(maxZoom, safeMin).coerceAtLeast(safeMin)
        return DEFAULT_ZOOM.coerceIn(safeMin, safeMax)
    }

    /**
     * Returns true when zoom is meaningfully away from neutral 1.0x.
     */
    fun isZoomedAwayFromDefault(zoomRatio: Float): Boolean {
        if (!zoomRatio.isFinite()) return false
        return abs(zoomRatio - DEFAULT_ZOOM) >= 0.05f
    }

    /**
     * Formats zoom ratio with 1 decimal place (e.g. "0.6×", "1.0×", "2.4×")
     * for ruler readouts and transient pills.
     */
    fun formatZoomLabel(zoomRatio: Float): String {
        val safe = sanitizeZoom(zoomRatio, DEFAULT_ZOOM)
        return String.format(Locale.US, "%.1f×", safe)
    }

    /**
     * Formats compact Apple Camera zoom badge label (e.g. "0.6×", "1×", "1.4×", "2.3×", "10×").
     */
    fun formatZoomBadgeLabel(zoomRatio: Float): String {
        val safe = sanitizeZoom(zoomRatio, DEFAULT_ZOOM)
        val roundedTenths = (safe * 10f).roundToInt()
        return if (roundedTenths >= 10 && roundedTenths % 10 == 0) {
            "${roundedTenths / 10}×"
        } else {
            String.format(Locale.US, "%.1f×", roundedTenths / 10f)
        }
    }

    /**
     * Generates clean non-overlapping ruler landmarks across [minZoom..maxZoom],
     * including ultrawide min zoom when < 0.9x plus standard cinema stops (1×, 2×, 3×, 5×, 8×, 10×).
     */
    fun buildLandmarks(minZoom: Float, maxZoom: Float): List<ZoomLandmark> {
        val safeMin = sanitizeZoom(minZoom, DEFAULT_ZOOM)
        val safeMax = sanitizeZoom(maxZoom, safeMin).coerceAtLeast(safeMin)
        if (safeMax - safeMin < 0.05f) {
            return listOf(ZoomLandmark(0f, safeMin, formatZoomBadgeLabel(safeMin)))
        }

        val result = mutableListOf<ZoomLandmark>()

        if (safeMin < 0.9f) {
            result.add(
                ZoomLandmark(
                    norm = 0f,
                    ratio = safeMin,
                    label = formatZoomLabel(safeMin)
                )
            )
        }

        val candidates = listOf(1f, 2f, 3f, 5f, 8f, 10f)
        for (stop in candidates) {
            if (stop < safeMin - 0.01f || stop > safeMax + 0.01f) continue
            val clamped = stop.coerceIn(safeMin, safeMax)
            val norm = tFromZoom(clamped, safeMin, safeMax)
            val lastNorm = result.lastOrNull()?.norm ?: -1f
            if (norm - lastNorm >= 0.06f) {
                result.add(
                    ZoomLandmark(
                        norm = norm,
                        ratio = clamped,
                        label = "${stop.toInt()}×"
                    )
                )
            }
        }

        val last = result.lastOrNull()
        if (last == null || (abs(safeMax - last.ratio) >= 0.25f && (1f - last.norm) >= 0.07f)) {
            result.add(
                ZoomLandmark(
                    norm = 1f,
                    ratio = safeMax,
                    label = formatZoomBadgeLabel(safeMax)
                )
            )
        }

        return result
    }

    private fun sanitizeZoom(value: Float, fallback: Float): Float {
        if (!value.isFinite() || value < MIN_SAFE_ZOOM) return fallback
        return value
    }
}
