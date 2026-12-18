package com.takacam.pro.camera

import com.takacam.pro.model.VideoResolution
import java.util.Locale
import kotlin.math.abs

enum class BindTier(val tierNumber: Int, val label: String) {
    TIER_1_FULL_3STREAM(1, "Tier 1 · 3-Stream + Stab"),
    TIER_2_NO_STAB_3STREAM(2, "Tier 2 · 3-Stream (No Stab)"),
    TIER_3_VIDEO_PRIORITY_2STREAM(3, "Tier 3 · 2-Stream Video Priority"),
    TIER_4_HAL_COMPAT_2STREAM(4, "Tier 4 · 2-Stream Native Encoder"),
    TIER_5_EMERGENCY_FALLBACK(5, "Tier 5 · Safe Fallback")
}

data class BindTierOutcome(
    val tier: BindTier,
    val width: Int,
    val height: Int
) {
    val shortEdge: Int get() = minOf(width, height)
    val longEdge: Int get() = maxOf(width, height)
    val pixelCount: Long get() = width.toLong() * height.toLong()
}

/**
 * Pure output-resolution selection, 16:9 validation, and 4-tier self-healing bind verification math.
 * Zero Android framework dependency so every rule is covered by fast JVM unit tests.
 */
object ResolutionPolicy {

    const val ASPECT_16_9 = 16f / 9f
    const val ASPECT_4_3 = 4f / 3f

    /**
     * Clamps the user's requested [VideoResolution] to the highest supported quality
     * whose short edge is <= requested.minShortEdge.
     * Example:
     * - Requested 4K on a 1080p-max phone [FHD, HD] -> FHD_1080P.
     * - Requested 4K on a 4K phone [UHD, FHD, HD] -> UHD_4K.
     * - Requested 720p on a 4K phone [UHD, FHD, HD] -> HD_720P.
     */
    fun resolveEffectiveTarget(
        requested: VideoResolution,
        supported: List<VideoResolution>
    ): VideoResolution {
        if (supported.isEmpty()) return VideoResolution.FHD_1080P
        val sortedDesc = supported.distinct().sortedByDescending { it.minShortEdge }
        return sortedDesc.firstOrNull { it.minShortEdge <= requested.minShortEdge }
            ?: sortedDesc.last()
    }

    /**
     * Builds the ordered HD+ quality preference list for CameraX QualitySelector:
     * starts with [target], followed by remaining supported HD+ resolutions
     * (lower HD+ qualities first, then higher if any), NEVER silently adding SD (480p).
     */
    fun orderedResolutionsForTarget(
        target: VideoResolution,
        supported: List<VideoResolution>
    ): List<VideoResolution> {
        val available = supported.distinct().ifEmpty { listOf(target) }
        val lowerOrEqual = available
            .filter { it.minShortEdge <= target.minShortEdge }
            .sortedByDescending { it.minShortEdge }
        val higher = available
            .filter { it.minShortEdge > target.minShortEdge }
            .sortedBy { it.minShortEdge }
        return (lowerOrEqual + higher).distinct()
    }

    fun meetsTargetResolution(width: Int, height: Int, target: VideoResolution): Boolean {
        if (width <= 0 || height <= 0) return false
        return minOf(width, height) >= target.minShortEdge
    }

    fun isAspect16By9(width: Int, height: Int, tolerance: Float = 0.06f): Boolean {
        if (width <= 0 || height <= 0) return false
        val longEdge = maxOf(width, height).toFloat()
        val shortEdge = minOf(width, height).toFloat()
        val ratio = longEdge / shortEdge
        return abs(ratio - ASPECT_16_9) <= tolerance
    }

    fun aspectRatioLabel(width: Int, height: Int): String {
        if (width <= 0 || height <= 0) return "—"
        val longEdge = maxOf(width, height).toFloat()
        val shortEdge = minOf(width, height).toFloat()
        val ratio = longEdge / shortEdge
        return when {
            abs(ratio - ASPECT_16_9) <= 0.06f -> "16:9"
            abs(ratio - ASPECT_4_3) <= 0.06f -> "4:3"
            else -> String.format(Locale.US, "%.2f:1", ratio)
        }
    }

    /**
     * Formats the REAL bound resolution badge for the top-left HUD pill.
     * NEVER fakes "1080p" if the bound surface actually dropped to 480p!
     */
    fun formatActualResolutionBadge(width: Int, height: Int): String {
        val shortEdge = minOf(width, height)
        return when {
            shortEdge >= 2000 -> "4K"
            shortEdge >= 1000 -> "1080p"
            shortEdge >= 700 -> "720p"
            shortEdge > 0 -> "${shortEdge}p"
            else -> "—"
        }
    }

    fun formatActualResolutionDetail(width: Int, height: Int): String {
        if (width <= 0 || height <= 0) return "Pending"
        val longEdge = maxOf(width, height)
        val shortEdge = minOf(width, height)
        return "${longEdge}×${shortEdge} (${aspectRatioLabel(width, height)})"
    }

    /**
     * Picks the winning bind tier from evaluated outcomes:
     * 1. First tier that achieves `shortEdge >= target.minShortEdge` AND 16:9 aspect (if any).
     * 2. Otherwise, first tier that achieves `shortEdge >= target.minShortEdge`.
     * 3. Otherwise, the tier that achieved the highest actual `width * height` pixel count
     *    (preferring 16:9 on ties, then earlier/richer tier on ties).
     */
    fun selectBestBindOutcome(
        outcomes: List<BindTierOutcome>,
        target: VideoResolution
    ): BindTierOutcome? {
        val valid = outcomes.filter { it.width > 0 && it.height > 0 }
        if (valid.isEmpty()) return null

        valid.firstOrNull {
            meetsTargetResolution(it.width, it.height, target) && isAspect16By9(it.width, it.height)
        }?.let { return it }

        valid.firstOrNull {
            meetsTargetResolution(it.width, it.height, target)
        }?.let { return it }

        return valid.maxWithOrNull(
            compareBy<BindTierOutcome> { it.pixelCount }
                .thenBy { if (isAspect16By9(it.width, it.height)) 1 else 0 }
                .thenByDescending { it.tier.tierNumber }
        )
    }

    fun recommendedBitrateMbps(resolution: VideoResolution): Int = when (resolution) {
        VideoResolution.UHD_4K -> 45
        VideoResolution.FHD_1080P -> 20
        VideoResolution.HD_720P -> 12
    }
}
