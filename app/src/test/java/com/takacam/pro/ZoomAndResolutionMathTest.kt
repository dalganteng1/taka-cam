package com.takacam.pro

import com.takacam.pro.camera.BindTier
import com.takacam.pro.camera.BindTierOutcome
import com.takacam.pro.camera.ResolutionPolicy
import com.takacam.pro.camera.ZoomMath
import com.takacam.pro.model.VideoBitrate
import com.takacam.pro.model.VideoResolution
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ZoomAndResolutionMathTest {

    // --- Stepless Logarithmic Zoom Tests ---

    @Test
    fun zoomFromTAndTFromZoom_roundTripCleanlyForUltrawideCamera() {
        val minZoom = 0.6f
        val maxZoom = 10.0f

        val testNorms = listOf(0.0f, 0.1f, 0.25f, 0.5f, 0.75f, 0.9f, 1.0f)
        for (t in testNorms) {
            val z = ZoomMath.zoomFromT(t, minZoom, maxZoom)
            assertTrue("Zoom in range for t=$t", z in minZoom..maxZoom)
            val recoveredT = ZoomMath.tFromZoom(z, minZoom, maxZoom)
            assertEquals("Round-trip t for ultrawide t=$t", t, recoveredT, 0.0005f)
        }

        val testZooms = listOf(0.6f, 0.8f, 1.0f, 1.4f, 2.0f, 3.5f, 5.0f, 8.0f, 10.0f)
        for (z in testZooms) {
            val t = ZoomMath.tFromZoom(z, minZoom, maxZoom)
            assertTrue("Norm in [0,1] for z=$z", t in 0f..1f)
            val recoveredZ = ZoomMath.zoomFromT(t, minZoom, maxZoom)
            assertEquals("Round-trip zoom for ultrawide z=$z", z, recoveredZ, 0.005f)
        }
    }

    @Test
    fun zoomFromTAndTFromZoom_roundTripCleanlyForStandardCamera() {
        val minZoom = 1.0f
        val maxZoom = 8.0f

        val testNorms = listOf(0.0f, 0.2f, 0.5f, 0.8f, 1.0f)
        for (t in testNorms) {
            val z = ZoomMath.zoomFromT(t, minZoom, maxZoom)
            assertTrue("Zoom in range for t=$t", z in minZoom..maxZoom)
            val recoveredT = ZoomMath.tFromZoom(z, minZoom, maxZoom)
            assertEquals("Round-trip t for standard t=$t", t, recoveredT, 0.0005f)
        }

        // Logarithmic midpoint property: on 1.0..4.0, t=0.5 should be geometric mean 2.0
        assertEquals(2.0f, ZoomMath.zoomFromT(0.5f, 1.0f, 4.0f), 0.001f)
        assertEquals(0.5f, ZoomMath.tFromZoom(2.0f, 1.0f, 4.0f), 0.001f)
    }

    @Test
    fun zoomMath_clampsOutOfRangeAndDegenerateInputsSafely() {
        assertEquals(0.6f, ZoomMath.zoomFromT(-0.5f, 0.6f, 10.0f), 0.0001f)
        assertEquals(10.0f, ZoomMath.zoomFromT(1.5f, 0.6f, 10.0f), 0.0001f)
        assertEquals(0.6f, ZoomMath.zoomFromT(Float.NaN, 0.6f, 10.0f), 0.0001f)

        assertEquals(0.0f, ZoomMath.tFromZoom(0.1f, 0.6f, 10.0f), 0.0001f)
        assertEquals(1.0f, ZoomMath.tFromZoom(50.0f, 0.6f, 10.0f), 0.0001f)
        assertEquals(0.0f, ZoomMath.tFromZoom(Float.NaN, 1.0f, 8.0f), 0.0001f)

        assertEquals(10.0f, ZoomMath.effectiveMaxZoom(0.6f, 50.0f), 0.0001f)
        assertEquals(8.0f, ZoomMath.effectiveMaxZoom(1.0f, 8.0f), 0.0001f)
        assertEquals(1.0f, ZoomMath.effectiveMaxZoom(1.0f, 1.0f), 0.0001f)

        assertEquals(1.0f, ZoomMath.zoomFromT(0.5f, 1.0f, 1.0f), 0.0001f)
        assertEquals(0.0f, ZoomMath.tFromZoom(1.0f, 1.0f, 1.0f), 0.0001f)

        assertEquals(1.0f, ZoomMath.clampResetZoom(0.6f, 10.0f), 0.0001f)
        assertEquals(1.0f, ZoomMath.clampResetZoom(1.0f, 8.0f), 0.0001f)
        assertEquals(1.2f, ZoomMath.clampResetZoom(1.2f, 4.0f), 0.0001f)
    }

    @Test
    fun formatZoomLabels_formatsReadoutAndBadgeCleanly() {
        assertEquals("0.6×", ZoomMath.formatZoomLabel(0.6f))
        assertEquals("1.0×", ZoomMath.formatZoomLabel(1.0f))
        assertEquals("2.4×", ZoomMath.formatZoomLabel(2.4f))
        assertEquals("10.0×", ZoomMath.formatZoomLabel(10.0f))

        assertEquals("0.6×", ZoomMath.formatZoomBadgeLabel(0.6f))
        assertEquals("1×", ZoomMath.formatZoomBadgeLabel(1.0f))
        assertEquals("1.4×", ZoomMath.formatZoomBadgeLabel(1.4f))
        assertEquals("2×", ZoomMath.formatZoomBadgeLabel(2.0f))
        assertEquals("2.3×", ZoomMath.formatZoomBadgeLabel(2.3f))
        assertEquals("10×", ZoomMath.formatZoomBadgeLabel(10.0f))

        assertFalse(ZoomMath.isZoomedAwayFromDefault(1.0f))
        assertTrue(ZoomMath.isZoomedAwayFromDefault(0.6f))
        assertTrue(ZoomMath.isZoomedAwayFromDefault(1.2f))
    }

    @Test
    fun buildLandmarks_generatesCleanOrderedStopsForUltrawideAndStandard() {
        val uwLandmarks = ZoomMath.buildLandmarks(0.6f, 10.0f)
        assertEquals("0.6×", uwLandmarks.first().label)
        assertTrue(uwLandmarks.any { it.label == "1×" })
        assertTrue(uwLandmarks.any { it.label == "2×" })
        assertTrue(uwLandmarks.any { it.label == "5×" })
        assertEquals("10×", uwLandmarks.last().label)
        assertTrue(uwLandmarks.zipWithNext().all { (a, b) -> b.norm > a.norm })

        val stdLandmarks = ZoomMath.buildLandmarks(1.0f, 8.0f)
        assertEquals("1×", stdLandmarks.first().label)
        assertEquals("8×", stdLandmarks.last().label)
        assertTrue(stdLandmarks.zipWithNext().all { (a, b) -> b.norm > a.norm })
    }

    // --- Output Resolution Policy, 4-Tier Bind Verification & 16:9 Aspect Tests ---

    @Test
    fun resolveEffectiveTarget_matches4k1080p720pAndClampsGracefully() {
        val flagship4k = listOf(VideoResolution.UHD_4K, VideoResolution.FHD_1080P, VideoResolution.HD_720P)
        assertEquals(VideoResolution.UHD_4K, ResolutionPolicy.resolveEffectiveTarget(VideoResolution.UHD_4K, flagship4k))
        assertEquals(VideoResolution.FHD_1080P, ResolutionPolicy.resolveEffectiveTarget(VideoResolution.FHD_1080P, flagship4k))
        assertEquals(VideoResolution.HD_720P, ResolutionPolicy.resolveEffectiveTarget(VideoResolution.HD_720P, flagship4k))

        // Redmi Note 14 5G (1080p max): requesting 4K clamps cleanly to 1080p FHD, NEVER 480p!
        val fhdMaxPhone = listOf(VideoResolution.FHD_1080P, VideoResolution.HD_720P)
        assertEquals(VideoResolution.FHD_1080P, ResolutionPolicy.resolveEffectiveTarget(VideoResolution.UHD_4K, fhdMaxPhone))
        assertEquals(VideoResolution.FHD_1080P, ResolutionPolicy.resolveEffectiveTarget(VideoResolution.FHD_1080P, fhdMaxPhone))
        assertEquals(VideoResolution.HD_720P, ResolutionPolicy.resolveEffectiveTarget(VideoResolution.HD_720P, fhdMaxPhone))

        // Target min short edges match standard 4K / 1080p / 720p
        assertEquals(2160, VideoResolution.UHD_4K.minShortEdge)
        assertEquals(1080, VideoResolution.FHD_1080P.minShortEdge)
        assertEquals(720, VideoResolution.HD_720P.minShortEdge)

        // Ordered qualities list starts with target and contains only HD+ qualities
        val orderedFor1080 = ResolutionPolicy.orderedResolutionsForTarget(VideoResolution.FHD_1080P, flagship4k)
        assertEquals(VideoResolution.FHD_1080P, orderedFor1080.first())
        assertTrue(orderedFor1080.all { it.minShortEdge >= 720 })
    }

    @Test
    fun aspect16By9Validation_accepts16By9AndRejects4By3Sd() {
        // Landscape 16:9
        assertTrue(ResolutionPolicy.isAspect16By9(3840, 2160))
        assertTrue(ResolutionPolicy.isAspect16By9(1920, 1080))
        assertTrue(ResolutionPolicy.isAspect16By9(1280, 720))

        // Portrait 9:16 (same 16:9 sensor dimensions rotated)
        assertTrue(ResolutionPolicy.isAspect16By9(2160, 3840))
        assertTrue(ResolutionPolicy.isAspect16By9(1080, 1920))
        assertTrue(ResolutionPolicy.isAspect16By9(720, 1280))

        // 4:3 SD/HD MUST be rejected as non-16:9
        assertFalse(ResolutionPolicy.isAspect16By9(640, 480))
        assertFalse(ResolutionPolicy.isAspect16By9(480, 640))
        assertFalse(ResolutionPolicy.isAspect16By9(1440, 1080))

        assertEquals("16:9", ResolutionPolicy.aspectRatioLabel(1920, 1080))
        assertEquals("16:9", ResolutionPolicy.aspectRatioLabel(3840, 2160))
        assertEquals("4:3", ResolutionPolicy.aspectRatioLabel(640, 480))
    }

    @Test
    fun selectBestBindOutcome_heals480pFallbackToTrue1080pOr4kTier() {
        // Scenario 1: MediaTek/Xiaomi HAL silently drops Tier 1 (3-stream + stab) to 640x480,
        // Tier 2 (3-stream no stab) to 1280x720, and Tier 3 (2-stream video priority) hits true 1920x1080!
        val outcomes1080 = listOf(
            BindTierOutcome(BindTier.TIER_1_FULL_3STREAM, 640, 480),
            BindTierOutcome(BindTier.TIER_2_NO_STAB_3STREAM, 1280, 720),
            BindTierOutcome(BindTier.TIER_3_VIDEO_PRIORITY_2STREAM, 1920, 1080)
        )
        val winner1080 = ResolutionPolicy.selectBestBindOutcome(outcomes1080, VideoResolution.FHD_1080P)
        assertNotNull(winner1080)
        assertEquals(BindTier.TIER_3_VIDEO_PRIORITY_2STREAM, winner1080!!.tier)
        assertEquals(1920, winner1080.width)
        assertEquals(1080, winner1080.height)

        // Scenario 2: 4K flagship hits 3840x2160 only after dropping custom FPS/bitrate in Tier 4
        val outcomes4k = listOf(
            BindTierOutcome(BindTier.TIER_1_FULL_3STREAM, 1920, 1080),
            BindTierOutcome(BindTier.TIER_2_NO_STAB_3STREAM, 1920, 1080),
            BindTierOutcome(BindTier.TIER_3_VIDEO_PRIORITY_2STREAM, 1920, 1080),
            BindTierOutcome(BindTier.TIER_4_HAL_COMPAT_2STREAM, 3840, 2160)
        )
        val winner4k = ResolutionPolicy.selectBestBindOutcome(outcomes4k, VideoResolution.UHD_4K)
        assertNotNull(winner4k)
        assertEquals(BindTier.TIER_4_HAL_COMPAT_2STREAM, winner4k!!.tier)
        assertTrue(ResolutionPolicy.meetsTargetResolution(winner4k.width, winner4k.height, VideoResolution.UHD_4K))

        // Scenario 3: If all tiers tie below target, keep highest pixel count and prefer richer earlier tier
        val tiedOutcomes = listOf(
            BindTierOutcome(BindTier.TIER_1_FULL_3STREAM, 1280, 720),
            BindTierOutcome(BindTier.TIER_3_VIDEO_PRIORITY_2STREAM, 1280, 720)
        )
        val winnerTie = ResolutionPolicy.selectBestBindOutcome(tiedOutcomes, VideoResolution.FHD_1080P)
        assertEquals(BindTier.TIER_1_FULL_3STREAM, winnerTie!!.tier)
    }

    @Test
    fun actualResolutionFormattingAndBitrateRecommendations_neverFakeResolution() {
        assertEquals("4K", ResolutionPolicy.formatActualResolutionBadge(3840, 2160))
        assertEquals("1080p", ResolutionPolicy.formatActualResolutionBadge(1920, 1080))
        assertEquals("1080p", ResolutionPolicy.formatActualResolutionBadge(1080, 1920))
        assertEquals("720p", ResolutionPolicy.formatActualResolutionBadge(1280, 720))
        // Honest readout if device ever binds 640x480 — NEVER fake "1080p"
        assertEquals("480p", ResolutionPolicy.formatActualResolutionBadge(640, 480))

        assertEquals("3840×2160 (16:9)", ResolutionPolicy.formatActualResolutionDetail(3840, 2160))
        assertEquals("1920×1080 (16:9)", ResolutionPolicy.formatActualResolutionDetail(1080, 1920))
        assertEquals("640×480 (4:3)", ResolutionPolicy.formatActualResolutionDetail(640, 480))

        assertEquals(45, ResolutionPolicy.recommendedBitrateMbps(VideoResolution.UHD_4K))
        assertEquals(20, ResolutionPolicy.recommendedBitrateMbps(VideoResolution.FHD_1080P))
        assertEquals(12, ResolutionPolicy.recommendedBitrateMbps(VideoResolution.HD_720P))

        assertEquals(VideoBitrate.MBPS_12, VideoBitrate.fromMbps(12))
        assertEquals(VideoBitrate.MBPS_20, VideoBitrate.fromMbps(20))
        assertEquals(VideoBitrate.MBPS_35, VideoBitrate.fromMbps(35))
        assertEquals(VideoBitrate.MBPS_50, VideoBitrate.fromMbps(50))
        // Legacy v2.0 bitrate migration
        assertEquals(VideoBitrate.MBPS_12, VideoBitrate.fromMbps(15))
        assertEquals(VideoBitrate.MBPS_20, VideoBitrate.fromMbps(25))
    }
}
