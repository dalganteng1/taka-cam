package com.takacam.pro.camera

import android.hardware.camera2.params.RggbChannelVector
import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.roundToLong

data class FpsRange(val min: Int, val max: Int) {
    val isConstant: Boolean get() = min == max
    val spread: Int get() = max - min
    override fun toString(): String = "[$min, $max]"
}

data class RggbGains(
    val red: Float,
    val greenEven: Float,
    val greenOdd: Float,
    val blue: Float
) {
    fun toCamera2Vector(): RggbChannelVector =
        RggbChannelVector(red, greenEven, greenOdd, blue)
}

object ColorTemperatureMath {

    const val MIN_KELVIN = 2800
    const val MAX_KELVIN = 7500
    const val MIN_TINT = -50
    const val MAX_TINT = 50
    const val ONE_SECOND_NS = 1_000_000_000L

    /** Standard cinema shutter denominators (1/x s). */
    val STANDARD_SHUTTER_DENOMINATORS = listOf(
        24, 25, 30, 48, 50, 60, 100, 120, 180, 240, 250, 500, 1000, 2000, 4000
    )

    /** Standard cinema ISO stops. */
    val STANDARD_ISO_PRESETS = listOf(
        50, 100, 160, 200, 320, 400, 640, 800, 1250, 1600, 3200, 6400
    )

    /** Standard cinema Kelvin presets. */
    val STANDARD_KELVIN_PRESETS = listOf(
        2800, 3200, 4000, 4500, 5000, 5200, 5600, 6000, 6500, 7500
    )

    /**
     * Converts color temperature (2800K..7500K) and green/magenta tint (-50..+50)
     * into positive Camera2 RGGB channel gains.
     *
     * Cinema convention:
     * - Higher Kelvin (e.g., 7000K) assumes cooler ambient light -> increases Red gain / decreases Blue gain (warmer).
     * - Lower Kelvin (e.g., 3200K) assumes warmer tungsten light -> increases Blue gain / decreases Red gain (cooler).
     * - Negative Tint (-50) boosts Green; Positive Tint (+50) boosts Magenta (attenuates Green / lifts R & B).
     */
    fun computeRggbGains(kelvin: Int, tint: Int = 0): RggbGains {
        val clampedK = kelvin.coerceIn(MIN_KELVIN, MAX_KELVIN).toDouble()
        val clampedTint = tint.coerceIn(MIN_TINT, MAX_TINT).toDouble()

        // Tanner Helland blackbody approximation for the illuminant RGB color
        val temp = clampedK / 100.0
        val illuminantR: Double
        val illuminantG: Double
        val illuminantB: Double

        if (temp <= 66.0) {
            illuminantR = 255.0
            illuminantG = (99.4708025861 * ln(temp) - 161.1195681661).coerceIn(1.0, 255.0)
            illuminantB = if (temp <= 19.0) {
                1.0
            } else {
                (138.5177312231 * ln(temp - 10.0) - 305.0447927307).coerceIn(1.0, 255.0)
            }
        } else {
            illuminantR = (329.698727446 * (temp - 60.0).pow(-0.1332047592)).coerceIn(1.0, 255.0)
            illuminantG = (288.1221695283 * (temp - 60.0).pow(-0.0755148492)).coerceIn(1.0, 255.0)
            illuminantB = 255.0
        }

        // Normalize illuminant relative to a 5200K neutral daylight reference so
        // warmer Kelvin settings (higher K) warm the output and lower K cool the output.
        val refTemp = 52.0
        val refR = 255.0
        val refG = 99.4708025861 * ln(refTemp) - 161.1195681661
        val refB = 138.5177312231 * ln(refTemp - 10.0) - 305.0447927307

        // Direct ratio of target illuminant vs neutral illuminant gives cinema WB response:
        // Wait: at low K (3200K), illuminantB is small and illuminantR is large ->
        // To compensate for tungsten (make image cooler), Blue gain must be HIGH and Red gain LOW,
        // which is the INVERSE of the illuminant RGB!
        // Let's verify:
        // At 3200K: illuminantR=255, illuminantB~122 -> invR = 1.0, invB = 2.09 -> high blue, lower red (cooler)!
        // At 7500K: illuminantR~227, illuminantB=255 -> invR = 1.12, invB = 1.0 -> higher red, lower blue (warmer)!
        val rawRed = (refR / illuminantR) * (illuminantG / refG)
        val rawBlue = (refB / illuminantB) * (illuminantG / refG)

        // Blend curve so 5200K sits around neutral ~ (1.45, 1.0, 1.0, 1.45) typical of RGGB sensors,
        // while keeping smooth monotonic control across 2800K..7500K.
        val baseSensorRedBias = 1.45
        val baseSensorBlueBias = 1.45

        // Apply inverted ratio: higher Kelvin -> smaller illuminantR & larger illuminantB -> wait:
        // If rawRed = (refR/illuminantR) * (illuminantG/refG):
        // At 2800K: illuminantR=255, illuminantG=170, illuminantB=87; refG=231, refB=213
        //   rawRed = (255/255) * (170/231) = 0.736 (LOWER red -> cooler!)
        //   rawBlue = (213/87) * (170/231) = 1.802 (HIGHER blue -> cooler!)
        // At 5200K: rawRed = 1.000, rawBlue = 1.000 (neutral!)
        // At 7500K: illuminantR=229, illuminantG=237, illuminantB=255
        //   rawRed = (255/229) * (237/231) = 1.142 (HIGHER red -> warmer!)
        //   rawBlue = (213/255) * (237/231) = 0.857 (LOWER blue -> warmer!)
        // Amplify slightly for intuitive cinema WB responsiveness.
        val rGainKelvin = baseSensorRedBias * rawRed.pow(1.25)
        val bGainKelvin = baseSensorBlueBias * rawBlue.pow(1.05)

        // Tint adjustment (-50 = Green, +50 = Magenta)
        // Normalized -1.0 .. +1.0
        val tintNorm = clampedTint / 50.0
        // Negative tint increases green; positive tint reduces green and lifts R & B slightly
        val greenGain = (1.0 * 2.0.pow(-tintNorm * 0.35)).coerceIn(0.65, 1.65)
        val rbTintFactor = 2.0.pow(tintNorm * 0.12)

        val finalR = (rGainKelvin * rbTintFactor).toFloat().coerceIn(0.55f, 4.0f)
        val finalG = greenGain.toFloat().coerceIn(0.65f, 1.65f)
        val finalB = (bGainKelvin * rbTintFactor).toFloat().coerceIn(0.55f, 4.0f)

        return RggbGains(
            red = finalR,
            greenEven = finalG,
            greenOdd = finalG,
            blue = finalB
        )
    }

    fun toCamera2RggbVector(kelvin: Int, tint: Int = 0): RggbChannelVector =
        computeRggbGains(kelvin, tint).toCamera2Vector()

    /**
     * Maximum safe exposure time (ns) for a constant frame rate.
     * Never exceeds 1 / targetFps so manual shutter never breaks CFR.
     */
    fun maxExposureNsForFps(targetFps: Int): Long {
        val safeFps = targetFps.coerceAtLeast(1)
        return ONE_SECOND_NS / safeFps
    }

    /**
     * Clamps a requested manual shutter duration (ns) against both hardware sensor bounds
     * and the target FPS frame-duration ceiling (1 / targetFps).
     */
    fun clampShutterNsForFps(
        requestedNs: Long,
        targetFps: Int,
        hardwareMinNs: Long,
        hardwareMaxNs: Long
    ): Long {
        val fpsCeilingNs = maxExposureNsForFps(targetFps)
        val effectiveMax = minOf(hardwareMaxNs, fpsCeilingNs)
        if (hardwareMinNs >= effectiveMax) {
            return hardwareMinNs
        }
        return requestedNs.coerceIn(hardwareMinNs, effectiveMax)
    }

    /**
     * Converts shutter duration (ns) to cinema shutter angle (degrees) for a given FPS.
     * Example: 1/60s at 30fps -> 180.0°.
     */
    fun shutterNsToAngleDeg(shutterNs: Long, targetFps: Int): Double {
        if (shutterNs <= 0L || targetFps <= 0) return 180.0
        val seconds = shutterNs.toDouble() / ONE_SECOND_NS.toDouble()
        return (seconds * targetFps.toDouble() * 360.0).coerceIn(1.0, 360.0)
    }

    /**
     * Converts cinema shutter angle (degrees) at targetFps back to shutter duration (ns).
     * Example: 180° at 30fps -> 16,666,667 ns (1/60s).
     */
    fun angleDegToShutterNs(angleDeg: Double, targetFps: Int): Long {
        val clampedAngle = angleDeg.coerceIn(1.0, 360.0)
        val safeFps = targetFps.coerceAtLeast(1)
        val seconds = clampedAngle / (360.0 * safeFps.toDouble())
        return (seconds * ONE_SECOND_NS.toDouble()).roundToLong()
    }

    /**
     * Formats shutter duration in ns as a crisp fraction like "1/60", "1/120", "1/1000".
     */
    fun formatShutterFraction(shutterNs: Long): String {
        if (shutterNs <= 0L) return "1/60"
        return if (shutterNs >= ONE_SECOND_NS) {
            val sec = shutterNs.toDouble() / ONE_SECOND_NS.toDouble()
            String.format("%.1fs", sec)
        } else {
            val denom = (ONE_SECOND_NS.toDouble() / shutterNs.toDouble()).roundToInt().coerceAtLeast(1)
            "1/$denom"
        }
    }

    /**
     * Formats cinema shutter angle like "180°" or "90°".
     */
    fun formatShutterAngle(shutterNs: Long, targetFps: Int): String {
        val angle = shutterNsToAngleDeg(shutterNs, targetFps)
        return if (angle < 10.0) {
            String.format("%.1f°", angle)
        } else {
            "${angle.roundToInt()}°"
        }
    }

    /**
     * Converts denominator (e.g. 60) to nanoseconds (16_666_667L).
     */
    fun denominatorToNs(denominator: Int): Long {
        val safeDenom = denominator.coerceAtLeast(1)
        return (ONE_SECOND_NS.toDouble() / safeDenom.toDouble()).roundToLong()
    }

    /**
     * Selects the best Camera2 AE target FPS range for true CFR:
     * 1. Exact constant [targetFps, targetFps] when supported.
     * 2. Narrowest range containing targetFps (preferring max == targetFps and highest min).
     * 3. Closest available range to targetFps if none contain it.
     */
    fun selectBestFpsRange(availableRanges: List<FpsRange>, targetFps: Int): FpsRange {
        if (availableRanges.isEmpty()) return FpsRange(targetFps, targetFps)

        // Priority 1: Exact constant [targetFps, targetFps]
        availableRanges.firstOrNull { it.min == targetFps && it.max == targetFps }
            ?.let { return it }

        // Priority 2: Safe range containing targetFps, favoring narrowest spread & max == targetFps
        val containing = availableRanges.filter { it.min <= targetFps && it.max >= targetFps }
        if (containing.isNotEmpty()) {
            return containing.minWith(
                compareBy<FpsRange> { it.max != targetFps }
                    .thenBy { it.spread }
                    .thenByDescending { it.min }
            )
        }

        // Priority 3: Closest range by max FPS, then narrowest spread
        return availableRanges.minWith(
            compareBy<FpsRange> { abs(it.max - targetFps) }
                .thenBy { it.spread }
                .thenByDescending { it.min }
        )
    }

    /**
     * Formats recording elapsed nanoseconds into cinema SMPTE-style timecode HH:MM:SS:FF.
     */
    fun formatTimecode(elapsedNs: Long, fps: Int): String {
        val safeNs = elapsedNs.coerceAtLeast(0L)
        val safeFps = fps.coerceAtLeast(1)
        val totalSeconds = safeNs / ONE_SECOND_NS
        val remainderNs = safeNs % ONE_SECOND_NS
        val frames = ((remainderNs * safeFps) / ONE_SECOND_NS).toInt().coerceIn(0, safeFps - 1)
        val hours = (totalSeconds / 3600L).toInt()
        val minutes = ((totalSeconds % 3600L) / 60L).toInt()
        val seconds = (totalSeconds % 60L).toInt()
        return String.format("%02d:%02d:%02d:%02d", hours, minutes, seconds, frames)
    }

    /**
     * Formats recording elapsed nanoseconds into compact HH:MM:SS for Apple glass timecode pill.
     */
    fun formatTimecodeHms(elapsedNs: Long): String {
        val totalSeconds = elapsedNs.coerceAtLeast(0L) / ONE_SECOND_NS
        val hours = (totalSeconds / 3600L).toInt()
        val minutes = ((totalSeconds % 3600L) / 60L).toInt()
        val seconds = (totalSeconds % 60L).toInt()
        return String.format("%02d:%02d:%02d", hours, minutes, seconds)
    }

    fun formatTint(tint: Int): String = when {
        tint > 0 -> "T +$tint"
        tint < 0 -> "T $tint"
        else -> "T +0"
    }

    fun formatAperture(aperture: Float): String =
        String.format("f/%.1f", aperture.coerceIn(0.7f, 32f))
}
