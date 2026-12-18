package com.takacam.pro.camera

import android.hardware.camera2.CaptureRequest
import android.hardware.camera2.params.TonemapCurve
import androidx.camera.camera2.interop.CaptureRequestOptions
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.pow

/**
 * 8 Hardware ISP Color & LOG Profiles baked natively into both live Preview and recorded MP4
 * via Camera2 TONEMAP_MODE_CONTRAST_CURVE / CONTROL_EFFECT_MODE (zero GPU/CPU frame drop).
 */
enum class ColorProfile(
    val shortName: String,
    val displayName: String,
    val subtitle: String,
    val usesMinimalProcessing: Boolean = false,
    val usesMonoEffect: Boolean = false,
    val chipPrimaryArgb: Long,
    val chipSecondaryArgb: Long,
    val chipAccentArgb: Long
) {
    STD(
        shortName = "STD",
        displayName = "Standard",
        subtitle = "Rec.709 Natural",
        chipPrimaryArgb = 0xFF3E4554,
        chipSecondaryArgb = 0xFF7B8599,
        chipAccentArgb = 0xFFE5EAF2
    ),
    FLAT(
        shortName = "FLAT",
        displayName = "CineFlat",
        subtitle = "Lifted Shadows · Soft Roll",
        usesMinimalProcessing = true,
        chipPrimaryArgb = 0xFF4A4E57,
        chipSecondaryArgb = 0xFF767B84,
        chipAccentArgb = 0xFFB8BDC7
    ),
    T_LOG(
        shortName = "T-LOG",
        displayName = "Taka-Log",
        subtitle = "True Log · Grade Ready",
        usesMinimalProcessing = true,
        chipPrimaryArgb = 0xFF555961,
        chipSecondaryArgb = 0xFF888D96,
        chipAccentArgb = 0xFFC8CDD4
    ),
    KODAK(
        shortName = "KODAK",
        displayName = "Kodak 2383",
        subtitle = "Warm Amber Film Print",
        chipPrimaryArgb = 0xFF283A4A,
        chipSecondaryArgb = 0xFFB87B3A,
        chipAccentArgb = 0xFFF3C87B
    ),
    FUJI(
        shortName = "FUJI",
        displayName = "Fuji Eterna",
        subtitle = "Soft Green Cinema",
        chipPrimaryArgb = 0xFF243B38,
        chipSecondaryArgb = 0xFF4F877B,
        chipAccentArgb = 0xFFC5E0D5
    ),
    TEAL(
        shortName = "TEAL",
        displayName = "Teal & Orange",
        subtitle = "Cinema Split Tone",
        chipPrimaryArgb = 0xFF144E5C,
        chipSecondaryArgb = 0xFF2C7B88,
        chipAccentArgb = 0xFFF09343
    ),
    MONO(
        shortName = "MONO",
        displayName = "Noir B&W",
        subtitle = "High-Contrast Silver",
        usesMonoEffect = true,
        chipPrimaryArgb = 0xFF121316,
        chipSecondaryArgb = 0xFF5E626B,
        chipAccentArgb = 0xFFF0F2F5
    ),
    VIVID(
        shortName = "VIVID",
        displayName = "Cinema Punch",
        subtitle = "Deep S-Curve Contrast",
        chipPrimaryArgb = 0xFF2B2246,
        chipSecondaryArgb = 0xFFCE5B3E,
        chipAccentArgb = 0xFFFFCA58
    );

    companion object {
        fun fromName(name: String?): ColorProfile =
            entries.firstOrNull { it.name == name || it.shortName == name } ?: STD
    }
}

/**
 * Pure-Kotlin representation of an RGB Camera2 TonemapCurve so curve math can be
 * thoroughly verified in JVM unit tests without requiring Android framework mocks.
 *
 * Each channel array stores interleaved (x0, y0, x1, y1, ..., xN-1, yN-1) floats in [0f..1f].
 */
data class RgbTonemapCurveData(
    val red: FloatArray,
    val green: FloatArray,
    val blue: FloatArray
) {
    val pointCount: Int get() = red.size / 2

    fun toCamera2TonemapCurve(): TonemapCurve = TonemapCurve(red, green, blue)

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is RgbTonemapCurveData) return false
        return red.contentEquals(other.red) &&
            green.contentEquals(other.green) &&
            blue.contentEquals(other.blue)
    }

    override fun hashCode(): Int {
        var result = red.contentHashCode()
        result = 31 * result + green.contentHashCode()
        result = 31 * result + blue.contentHashCode()
        return result
    }
}

data class IspColorCapabilities(
    val supportsTonemapCurve: Boolean = false,
    val maxCurvePoints: Int = 32,
    val supportsMonoEffect: Boolean = false,
    val supportsEdgeOff: Boolean = false,
    val supportsNoiseReductionMinimal: Boolean = false
)

object ColorProfileEngine {

    const val DEFAULT_CURVE_POINTS = 32
    const val TLOG_PEDESTAL = 0.075f
    const val TLOG_A = 18.0f

    /**
     * Generates a safe, monotonic [0f..1f] RGB TonemapCurve dataset for [profile],
     * clamped to `min(32, maxCurvePoints)` points (minimum 2).
     * Returns `null` for [ColorProfile.STD] since STD uses hardware TONEMAP_MODE_HIGH_QUALITY.
     */
    fun buildCurveData(
        profile: ColorProfile,
        maxCurvePoints: Int = DEFAULT_CURVE_POINTS
    ): RgbTonemapCurveData? {
        if (profile == ColorProfile.STD) return null

        val count = maxCurvePoints.coerceAtLeast(2).coerceAtMost(DEFAULT_CURVE_POINTS)
        val r = FloatArray(count * 2)
        val g = FloatArray(count * 2)
        val b = FloatArray(count * 2)

        for (i in 0 until count) {
            val x = if (count <= 1) 0f else i.toFloat() / (count - 1).toFloat()
            val (ry, gy, by) = evaluateRgb(profile, x)
            r[i * 2] = x
            r[i * 2 + 1] = ry.coerceIn(0f, 1f)
            g[i * 2] = x
            g[i * 2 + 1] = gy.coerceIn(0f, 1f)
            b[i * 2] = x
            b[i * 2 + 1] = by.coerceIn(0f, 1f)
        }

        enforceMonotonicity(r)
        enforceMonotonicity(g)
        enforceMonotonicity(b)

        return RgbTonemapCurveData(red = r, green = g, blue = b)
    }

    /**
     * Evaluates a single normalized input luma `x in [0f..1f]` for a given profile.
     * Note: Camera2 TonemapCurve maps linear sensor domain -> display-referred gamma domain.
     * Standard sRGB-like reference curve is ~x^(1/2.2) (approx gamma 0.45), while Cinema looks
     * shape toe/shoulder/per-channel curves cleanly on top of normalized [0..1] response.
     */
    internal fun evaluateRgb(profile: ColorProfile, xRaw: Float): Triple<Float, Float, Float> {
        val x = xRaw.coerceIn(0f, 1f)
        return when (profile) {
            ColorProfile.STD -> Triple(x, x, x)

            ColorProfile.FLAT -> {
                // CineFlat: lifted shadow pedestal (0.045), gentler midtone gamma, soft shoulder roll-off
                val base = srgbApprox(x)
                val lifted = 0.045f + 0.905f * (0.72f * base + 0.28f * x.pow(0.62f))
                val rolled = softShoulder(lifted, knee = 0.80f, ceiling = 0.96f)
                Triple(rolled, rolled, rolled)
            }

            ColorProfile.T_LOG -> {
                // True logarithmic transfer curve: y = pedestal + (1 - pedestal) * ln(1 + a*x) / ln(1 + a)
                val y = (
                    TLOG_PEDESTAL +
                        (1f - TLOG_PEDESTAL) * (ln(1.0 + TLOG_A * x) / ln(1.0 + TLOG_A))
                    ).toFloat()
                Triple(y, y, y)
            }

            ColorProfile.KODAK -> {
                // Kodak 2383 Warm Film Print:
                // Classic filmic S-curve with warm amber-gold highlights & subtle cool shadow toe
                val base = filmicSCurve(srgbApprox(x), contrast = 1.18f, toe = 0.015f)
                val warmWeight = smoothstep(0.30f, 0.95f, x)
                val coolShadowWeight = (1f - smoothstep(0.0f, 0.42f, x)) * smoothstep(0.0f, 0.08f, x)

                val r = (base + 0.065f * warmWeight - 0.018f * coolShadowWeight).coerceIn(0f, 1f)
                val g = (base + 0.018f * warmWeight - 0.005f * coolShadowWeight).coerceIn(0f, 1f)
                val b = (base - 0.055f * warmWeight + 0.032f * coolShadowWeight).coerceIn(0f, 1f)
                Triple(r, g, b)
            }

            ColorProfile.FUJI -> {
                // Fuji Eterna Soft Green:
                // Soft cinema green/cyan midtone lift, velvety highlights, slight lifted blacks
                val base = 0.025f + 0.945f * filmicSCurve(srgbApprox(x), contrast = 0.92f, toe = 0.02f)
                val midBell = bellCurve(x, center = 0.45f, width = 0.34f)
                val hiRoll = smoothstep(0.60f, 1.0f, x)

                val r = (base - 0.035f * midBell - 0.015f * hiRoll).coerceIn(0f, 1f)
                val g = (base + 0.048f * midBell - 0.008f * hiRoll).coerceIn(0f, 1f)
                val b = (base + 0.026f * midBell + 0.006f * hiRoll).coerceIn(0f, 1f)
                Triple(r, g, b)
            }

            ColorProfile.TEAL -> {
                // Teal & Orange Cinema:
                // Rich teal/cyan shadow push + warm golden-orange highlight contrast
                val base = filmicSCurve(srgbApprox(x), contrast = 1.24f, toe = 0.01f)
                val shadowMask = (1f - smoothstep(0.04f, 0.50f, x)) * smoothstep(0.0f, 0.08f, x)
                val highlightMask = smoothstep(0.42f, 0.96f, x)

                val r = (base - 0.058f * shadowMask + 0.072f * highlightMask).coerceIn(0f, 1f)
                val g = (base + 0.032f * shadowMask + 0.012f * highlightMask).coerceIn(0f, 1f)
                val b = (base + 0.074f * shadowMask - 0.070f * highlightMask).coerceIn(0f, 1f)
                Triple(r, g, b)
            }

            ColorProfile.MONO -> {
                // Noir High-Contrast Silver B&W S-curve (paired with CONTROL_EFFECT_MODE_MONO)
                val base = srgbApprox(x)
                val punch = filmicSCurve(base, contrast = 1.42f, toe = 0.0f)
                Triple(punch, punch, punch)
            }

            ColorProfile.VIVID -> {
                // Cinema Punch: rich contrast S-curve with vibrant mid-high separation
                val base = srgbApprox(x)
                val punch = filmicSCurve(base, contrast = 1.34f, toe = 0.0f)
                val midBoost = bellCurve(x, center = 0.52f, width = 0.30f)
                val r = (punch + 0.028f * midBoost).coerceIn(0f, 1f)
                val g = (punch + 0.010f * midBoost).coerceIn(0f, 1f)
                val b = (punch + 0.020f * midBoost).coerceIn(0f, 1f)
                Triple(r, g, b)
            }
        }
    }

    /**
     * Applies the chosen [ColorProfile] safely to a CameraX [CaptureRequestOptions.Builder],
     * respecting device hardware capabilities probed from CameraCharacteristics.
     */
    fun applyToCaptureRequest(
        builder: CaptureRequestOptions.Builder,
        profile: ColorProfile,
        caps: IspColorCapabilities
    ) {
        // Color effect (MONO vs OFF)
        if (profile.usesMonoEffect && caps.supportsMonoEffect) {
            builder.setCaptureRequestOption(
                CaptureRequest.CONTROL_EFFECT_MODE,
                CaptureRequest.CONTROL_EFFECT_MODE_MONO
            )
        } else {
            builder.setCaptureRequestOption(
                CaptureRequest.CONTROL_EFFECT_MODE,
                CaptureRequest.CONTROL_EFFECT_MODE_OFF
            )
        }

        // Tonemap curve vs High Quality
        val curveData = buildCurveData(profile, caps.maxCurvePoints)
        if (curveData != null && caps.supportsTonemapCurve) {
            builder
                .setCaptureRequestOption(
                    CaptureRequest.TONEMAP_MODE,
                    CaptureRequest.TONEMAP_MODE_CONTRAST_CURVE
                )
                .setCaptureRequestOption(
                    CaptureRequest.TONEMAP_CURVE,
                    curveData.toCamera2TonemapCurve()
                )
        } else {
            builder.setCaptureRequestOption(
                CaptureRequest.TONEMAP_MODE,
                CaptureRequest.TONEMAP_MODE_HIGH_QUALITY
            )
        }

        // Edge sharpening & Noise reduction: disable/minimize for FLAT and T-LOG for clean grading
        if (profile.usesMinimalProcessing) {
            if (caps.supportsEdgeOff) {
                builder.setCaptureRequestOption(
                    CaptureRequest.EDGE_MODE,
                    CaptureRequest.EDGE_MODE_OFF
                )
            }
            if (caps.supportsNoiseReductionMinimal) {
                builder.setCaptureRequestOption(
                    CaptureRequest.NOISE_REDUCTION_MODE,
                    CaptureRequest.NOISE_REDUCTION_MODE_MINIMAL
                )
            }
        } else {
            builder.setCaptureRequestOption(
                CaptureRequest.EDGE_MODE,
                CaptureRequest.EDGE_MODE_FAST
            )
            builder.setCaptureRequestOption(
                CaptureRequest.NOISE_REDUCTION_MODE,
                CaptureRequest.NOISE_REDUCTION_MODE_FAST
            )
        }
    }

    private fun enforceMonotonicity(interleaved: FloatArray) {
        var prevY = 0f
        var i = 1
        while (i < interleaved.size) {
            val y = interleaved[i].coerceIn(prevY, 1f)
            interleaved[i] = y
            prevY = y
            i += 2
        }
    }

    private fun srgbApprox(x: Float): Float {
        return if (x <= 0.0031308f) {
            12.92f * x
        } else {
            (1.055f * x.pow(1f / 2.4f) - 0.055f).coerceIn(0f, 1f)
        }
    }

    private fun filmicSCurve(u: Float, contrast: Float, toe: Float): Float {
        val clamped = u.coerceIn(0f, 1f)
        // Logistic S-curve normalized so f(0)=0 and f(1)=1
        val k = (contrast * 4.2f).coerceIn(1.5f, 8.0f)
        fun sig(t: Float): Double = 1.0 / (1.0 + exp((-k * (t - 0.5f)).toDouble()))
        val s0 = sig(0f)
        val s1 = sig(1f)
        val norm = ((sig(clamped) - s0) / (s1 - s0)).toFloat().coerceIn(0f, 1f)
        return (toe + (1f - toe) * norm).coerceIn(0f, 1f)
    }

    private fun softShoulder(y: Float, knee: Float, ceiling: Float): Float {
        if (y <= knee) return y
        val excess = (y - knee) / (1f - knee).coerceAtLeast(0.01f)
        val compressed = 1f - exp((-excess * 1.4f).toDouble()).toFloat()
        return (knee + (ceiling - knee) * compressed).coerceIn(0f, ceiling)
    }

    private fun smoothstep(edge0: Float, edge1: Float, x: Float): Float {
        val t = ((x - edge0) / (edge1 - edge0).coerceAtLeast(1e-5f)).coerceIn(0f, 1f)
        return t * t * (3f - 2f * t)
    }

    private fun bellCurve(x: Float, center: Float, width: Float): Float {
        val d = (x - center) / width.coerceAtLeast(0.05f)
        return exp((-d * d).toDouble()).toFloat()
    }
}
