package com.takacam.pro

import com.takacam.pro.camera.ColorTemperatureMath
import com.takacam.pro.camera.FpsRange
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ColorTemperatureMathTest {

    @Test
    fun rggbGains_arePositiveFiniteWithinSafeIspBounds() {
        val kelvins = listOf(2800, 3200, 4000, 5200, 6500, 7500)
        val tints = listOf(-50, -25, 0, 25, 50)

        for (k in kelvins) {
            for (t in tints) {
                val gains = ColorTemperatureMath.computeRggbGains(k, t)
                assertTrue("Red finite at ${k}K/$t", gains.red.isFinite())
                assertTrue("GreenEven finite at ${k}K/$t", gains.greenEven.isFinite())
                assertTrue("GreenOdd finite at ${k}K/$t", gains.greenOdd.isFinite())
                assertTrue("Blue finite at ${k}K/$t", gains.blue.isFinite())
                assertTrue("Red in safe bounds", gains.red in 0.55f..4.0f)
                assertTrue("Green in safe bounds", gains.greenEven in 0.65f..1.65f)
                assertEquals("Green channels symmetric", gains.greenEven, gains.greenOdd, 0.0001f)
                assertTrue("Blue in safe bounds", gains.blue in 0.55f..4.0f)
            }
        }
    }

    @Test
    fun rggbGains_higherKelvinWarmsImageAndLowerKelvinCoolsImage() {
        val coolTungsten = ColorTemperatureMath.computeRggbGains(2800, 0)
        val neutralDay = ColorTemperatureMath.computeRggbGains(5200, 0)
        val warmShade = ColorTemperatureMath.computeRggbGains(7500, 0)

        // Higher Kelvin setting -> higher Red gain, lower Blue gain (warmer output)
        assertTrue(warmShade.red > neutralDay.red)
        assertTrue(neutralDay.red > coolTungsten.red)

        assertTrue(coolTungsten.blue > neutralDay.blue)
        assertTrue(neutralDay.blue > warmShade.blue)
    }

    @Test
    fun rggbGains_tintShiftsGreenVsMagenta() {
        val greenTint = ColorTemperatureMath.computeRggbGains(5200, -50)
        val zeroTint = ColorTemperatureMath.computeRggbGains(5200, 0)
        val magentaTint = ColorTemperatureMath.computeRggbGains(5200, +50)

        // Negative tint boosts Green relative to zero tint; positive tint reduces Green (magenta shift)
        assertTrue(greenTint.greenEven > zeroTint.greenEven)
        assertTrue(zeroTint.greenEven > magentaTint.greenEven)
        assertTrue(magentaTint.red > greenTint.red)
        assertTrue(magentaTint.blue > greenTint.blue)
    }

    @Test
    fun rggbGains_clampsOutOfRangeInputsGracefully() {
        val low = ColorTemperatureMath.computeRggbGains(1000, -200)
        val minBound = ColorTemperatureMath.computeRggbGains(2800, -50)
        assertEquals(minBound.red, low.red, 0.0001f)
        assertEquals(minBound.greenEven, low.greenEven, 0.0001f)
        assertEquals(minBound.blue, low.blue, 0.0001f)

        val high = ColorTemperatureMath.computeRggbGains(15000, 200)
        val maxBound = ColorTemperatureMath.computeRggbGains(7500, 50)
        assertEquals(maxBound.red, high.red, 0.0001f)
        assertEquals(maxBound.greenEven, high.greenEven, 0.0001f)
        assertEquals(maxBound.blue, high.blue, 0.0001f)
    }

    @Test
    fun shutterSpeedAndShutterAngle_roundTrip180DegreeRule() {
        // 30fps at 1/60s == 180 degrees
        val ns1_60 = ColorTemperatureMath.denominatorToNs(60)
        assertEquals(180.0, ColorTemperatureMath.shutterNsToAngleDeg(ns1_60, 30), 0.1)
        assertEquals("1/60", ColorTemperatureMath.formatShutterFraction(ns1_60))
        assertEquals("180°", ColorTemperatureMath.formatShutterAngle(ns1_60, 30))

        // 24fps at 1/48s == 180 degrees
        val ns1_48 = ColorTemperatureMath.denominatorToNs(48)
        assertEquals(180.0, ColorTemperatureMath.shutterNsToAngleDeg(ns1_48, 24), 0.1)
        assertEquals("1/48", ColorTemperatureMath.formatShutterFraction(ns1_48))
        assertEquals("180°", ColorTemperatureMath.formatShutterAngle(ns1_48, 24))

        // 30fps at 1/120s == 90 degrees
        val ns1_120 = ColorTemperatureMath.denominatorToNs(120)
        assertEquals(90.0, ColorTemperatureMath.shutterNsToAngleDeg(ns1_120, 30), 0.1)
        assertEquals("90°", ColorTemperatureMath.formatShutterAngle(ns1_120, 30))

        // Reverse conversion: 180° at 30fps -> 1/60s (~16,666,667 ns)
        val backToNs = ColorTemperatureMath.angleDegToShutterNs(180.0, 30)
        assertEquals(16_666_667L, backToNs)
    }

    @Test
    fun clampShutterNsForFps_neverExceedsFrameDurationCeiling() {
        // Sensor allows up to 1 second, but at 30fps manual shutter MUST be capped at 33,333,333 ns
        val clamped30 = ColorTemperatureMath.clampShutterNsForFps(
            requestedNs = 500_000_000L, // 0.5s
            targetFps = 30,
            hardwareMinNs = 100_000L,
            hardwareMaxNs = 1_000_000_000L
        )
        assertEquals(33_333_333L, clamped30)

        // At 24fps, cap is 41,666,666 ns
        val clamped24 = ColorTemperatureMath.clampShutterNsForFps(
            requestedNs = 100_000_000L,
            targetFps = 24,
            hardwareMinNs = 100_000L,
            hardwareMaxNs = 1_000_000_000L
        )
        assertEquals(41_666_666L, clamped24)

        // Short shutter respects hardware minimum
        val clampedFast = ColorTemperatureMath.clampShutterNsForFps(
            requestedNs = 5_000L,
            targetFps = 30,
            hardwareMinNs = 125_000L,
            hardwareMaxNs = 1_000_000_000L
        )
        assertEquals(125_000L, clampedFast)
    }

    @Test
    fun selectBestFpsRange_prefersExactConstantCfrRange() {
        val deviceRanges = listOf(
            FpsRange(12, 30),
            FpsRange(15, 30),
            FpsRange(24, 24),
            FpsRange(30, 30),
            FpsRange(15, 60)
        )

        assertEquals(FpsRange(30, 30), ColorTemperatureMath.selectBestFpsRange(deviceRanges, 30))
        assertEquals(FpsRange(24, 24), ColorTemperatureMath.selectBestFpsRange(deviceRanges, 24))
    }

    @Test
    fun selectBestFpsRange_fallsBackToNarrowestContainingRangeWhenCfrMissing() {
        val deviceRanges = listOf(
            FpsRange(7, 30),
            FpsRange(15, 30),
            FpsRange(20, 30),
            FpsRange(15, 60)
        )

        // Target 25fps -> [20, 30] has narrowest spread containing 25
        assertEquals(FpsRange(20, 30), ColorTemperatureMath.selectBestFpsRange(deviceRanges, 25))

        // Target 30fps -> prefers [20, 30] (max==30, narrowest spread)
        assertEquals(FpsRange(20, 30), ColorTemperatureMath.selectBestFpsRange(deviceRanges, 30))
    }

    @Test
    fun formatTimecode_producesExactSmpteFrames() {
        assertEquals("00:00:00:00", ColorTemperatureMath.formatTimecode(0L, 30))
        // 1 hour, 2 minutes, 3 seconds, 15 frames at 30fps (0.5s)
        val elapsedNs = ((3600L + 120L + 3L) * 1_000_000_000L) + 500_000_000L
        assertEquals("01:02:03:15", ColorTemperatureMath.formatTimecode(elapsedNs, 30))
    }

    @Test
    fun formatTintAndAperture_formatsCleanly() {
        assertEquals("T +0", ColorTemperatureMath.formatTint(0))
        assertEquals("T +12", ColorTemperatureMath.formatTint(12))
        assertEquals("T -18", ColorTemperatureMath.formatTint(-18))
        assertEquals("f/1.7", ColorTemperatureMath.formatAperture(1.7f))
    }
}
