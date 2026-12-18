package com.takacam.pro

import com.takacam.pro.camera.ColorProfile
import com.takacam.pro.camera.ColorProfileEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class ColorProfileEngineTest {

    @Test
    fun allEightProfiles_existAndHaveValidCurvesWithinMaxCurvePoints() {
        assertEquals(8, ColorProfile.entries.size)
        assertNull("STD uses hardware HIGH_QUALITY mode", ColorProfileEngine.buildCurveData(ColorProfile.STD, 32))

        val limits = listOf(16, 24, 32, 64)
        for (limit in limits) {
            val expectedCount = minOf(32, limit)
            for (profile in ColorProfile.entries) {
                if (profile == ColorProfile.STD) continue
                val curve = ColorProfileEngine.buildCurveData(profile, maxCurvePoints = limit)
                assertNotNull("Curve must exist for $profile", curve)
                curve!!
                assertEquals("Point count respects cap for $profile", expectedCount, curve.pointCount)
                assertChannelMonotonicAndBounded("${profile.name}.R", curve.red)
                assertChannelMonotonicAndBounded("${profile.name}.G", curve.green)
                assertChannelMonotonicAndBounded("${profile.name}.B", curve.blue)
            }
        }
    }

    @Test
    fun tLogProfile_liftsShadowsAboveLinearAndRollsHighlights() {
        val curve = ColorProfileEngine.buildCurveData(ColorProfile.T_LOG, 32)!!
        val y0 = sampleChannel(curve.red, 0.0f)
        val yLow = sampleChannel(curve.red, 0.15f)
        val yMid = sampleChannel(curve.red, 0.50f)
        val yHigh = sampleChannel(curve.red, 0.90f)
        val yMax = sampleChannel(curve.red, 1.0f)

        // Pedestal lift at x=0
        assertEquals(ColorProfileEngine.TLOG_PEDESTAL, y0, 0.002f)
        // Strong log lift in shadows above linear
        assertTrue("T-LOG lifts shadow x=0.15 well above linear (got $yLow)", yLow > 0.42f)
        // Smooth logarithmic compression: slope in highlights is much gentler than slope in shadows
        val shadowSlope = (yLow - y0) / 0.15f
        val highlightSlope = (yMax - yHigh) / 0.10f
        assertTrue(
            "T-LOG highlight slope ($highlightSlope) must be gentler than shadow slope ($shadowSlope)",
            highlightSlope < shadowSlope * 0.45f
        )
        assertTrue("Midtone is lifted above linear", yMid > 0.75f)
        assertEquals(1.0f, yMax, 0.002f)
        assertTrue("T-LOG uses minimal edge/NR processing", ColorProfile.T_LOG.usesMinimalProcessing)
    }

    @Test
    fun flatProfile_liftsShadowsAndSoftensHighlights() {
        val curve = ColorProfileEngine.buildCurveData(ColorProfile.FLAT, 32)!!
        val y0 = sampleChannel(curve.green, 0.0f)
        val yMax = sampleChannel(curve.green, 1.0f)
        assertTrue("FLAT lifts black pedestal above 0 (got $y0)", y0 >= 0.04f)
        assertTrue("FLAT rolls highlight peak below 1.0 (got $yMax)", yMax <= 0.97f)
        assertTrue("FLAT uses minimal edge/NR processing", ColorProfile.FLAT.usesMinimalProcessing)
    }

    @Test
    fun kodakFujiTeal_produceDistinctPerChannelRgbSeparation() {
        // KODAK: warm amber highlights (R > B at high x), cool shadow bias (B > R at low x)
        val kodak = ColorProfileEngine.buildCurveData(ColorProfile.KODAK, 32)!!
        val kodakHiR = sampleChannel(kodak.red, 0.80f)
        val kodakHiB = sampleChannel(kodak.blue, 0.80f)
        val kodakLowR = sampleChannel(kodak.red, 0.12f)
        val kodakLowB = sampleChannel(kodak.blue, 0.12f)
        assertTrue("KODAK highlights warm (R=$kodakHiR > B=$kodakHiB)", kodakHiR > kodakHiB + 0.04f)
        assertTrue("KODAK shadows cool bias (B=$kodakLowB > R=$kodakLowR)", kodakLowB > kodakLowR + 0.01f)

        // FUJI: soft cinema green/cyan midtone lift (G > R in midtones)
        val fuji = ColorProfileEngine.buildCurveData(ColorProfile.FUJI, 32)!!
        val fujiMidR = sampleChannel(fuji.red, 0.45f)
        val fujiMidG = sampleChannel(fuji.green, 0.45f)
        val fujiMidB = sampleChannel(fuji.blue, 0.45f)
        assertTrue("FUJI midtone green lift (G=$fujiMidG > R=$fujiMidR)", fujiMidG > fujiMidR + 0.05f)
        assertTrue("FUJI midtone cyan lift (B=$fujiMidB > R=$fujiMidR)", fujiMidB > fujiMidR + 0.03f)

        // TEAL: teal/cyan shadows (B > R and G > R in shadows) + warm orange highlights (R > B)
        val teal = ColorProfileEngine.buildCurveData(ColorProfile.TEAL, 32)!!
        val tealLowR = sampleChannel(teal.red, 0.16f)
        val tealLowG = sampleChannel(teal.green, 0.16f)
        val tealLowB = sampleChannel(teal.blue, 0.16f)
        val tealHiR = sampleChannel(teal.red, 0.82f)
        val tealHiB = sampleChannel(teal.blue, 0.82f)
        assertTrue("TEAL shadow blue push (B=$tealLowB > R=$tealLowR)", tealLowB > tealLowR + 0.05f)
        assertTrue("TEAL shadow green push (G=$tealLowG > R=$tealLowR)", tealLowG > tealLowR + 0.03f)
        assertTrue("TEAL highlight orange push (R=$tealHiR > B=$tealHiB)", tealHiR > tealHiB + 0.06f)

        // Ensure KODAK, FUJI, and TEAL are clearly distinct curves from each other
        assertTrue("KODAK != FUJI", maxChannelDiff(kodak.green, fuji.green) > 0.02f)
        assertTrue("KODAK != TEAL", maxChannelDiff(kodak.blue, teal.blue) > 0.02f)
        assertTrue("FUJI != TEAL", maxChannelDiff(fuji.red, teal.red) > 0.04f)
    }

    @Test
    fun monoAndVivid_haveCrispContrastProfiles() {
        assertTrue("MONO enables hardware MONO effect", ColorProfile.MONO.usesMonoEffect)
        val mono = ColorProfileEngine.buildCurveData(ColorProfile.MONO, 32)!!
        assertTrue("MONO has symmetric neutral RGB curve", mono.red.contentEquals(mono.green) && mono.green.contentEquals(mono.blue))

        val vivid = ColorProfileEngine.buildCurveData(ColorProfile.VIVID, 32)!!
        val vividLow = sampleChannel(vivid.green, 0.08f)
        val vividHigh = sampleChannel(vivid.green, 0.85f)
        assertTrue("VIVID preserves strong dynamic range", vividHigh - vividLow > 0.65f)
    }

    private fun assertChannelMonotonicAndBounded(name: String, channel: FloatArray) {
        assertTrue("$name has even interleaved length", channel.size % 2 == 0)
        assertTrue("$name has at least 2 points", channel.size >= 4)
        assertEquals("$name starts at x=0", 0f, channel[0], 0.0001f)
        assertEquals("$name ends at x=1", 1f, channel[channel.size - 2], 0.0001f)

        var prevX = -1f
        var prevY = -1f
        var i = 0
        while (i < channel.size) {
            val x = channel[i]
            val y = channel[i + 1]
            assertTrue("$name x finite", x.isFinite())
            assertTrue("$name y finite", y.isFinite())
            assertTrue("$name x in [0,1]", x in 0f..1f)
            assertTrue("$name y in [0,1]", y in 0f..1f)
            assertTrue("$name x strictly increasing ($x > $prevX)", x > prevX)
            assertTrue("$name y monotonic non-decreasing ($y >= $prevY)", y >= prevY - 1e-6f)
            prevX = x
            prevY = y
            i += 2
        }
    }

    private fun sampleChannel(channel: FloatArray, xTarget: Float): Float {
        val count = channel.size / 2
        var bestIdx = 0
        var bestDist = Float.MAX_VALUE
        for (i in 0 until count) {
            val d = abs(channel[i * 2] - xTarget)
            if (d < bestDist) {
                bestDist = d
                bestIdx = i
            }
        }
        return channel[bestIdx * 2 + 1]
    }

    private fun maxChannelDiff(a: FloatArray, b: FloatArray): Float {
        var maxDiff = 0f
        var i = 1
        while (i < a.size && i < b.size) {
            val d = abs(a[i] - b[i])
            if (d > maxDiff) maxDiff = d
            i += 2
        }
        return maxDiff
    }
}
