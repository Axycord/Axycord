package com.discord.api.user

import com.google.gson.annotations.SerializedName

data class BadgeDirectoryResponse(val badges: List<DirectoryBadge>? = null)

data class DirectoryBadge(
    @SerializedName("badge_id") val badgeId: Int,
    val name: String? = null,
    val description: String? = null,
    val owned: Boolean = false,
    val hidden: Boolean = false,
    @SerializedName("is_earnable") val isEarnable: Boolean = false,
    @SerializedName("simple_icon_raster_url") val simpleIconRasterUrl: String? = null,
    @SerializedName("simple_icon_url") val simpleIconUrl: String? = null,
    @SerializedName("complex_icon_static_url") val complexIconStaticUrl: String? = null,
    @SerializedName("info_label") val infoLabel: String? = null,
    val rarity: Int? = null,
    @SerializedName("current_tier") val currentTier: String? = null,
    @SerializedName("next_tier") val nextTier: String? = null,
    val tiers: List<DirectoryBadgeTier>? = null,
    val progress: List<DirectoryBadgeProgress>? = null,
    @SerializedName("obtained_at") val obtainedAt: String? = null,
    @SerializedName("tier_obtained_at") val tierObtainedAt: Map<String, String>? = null,
    @SerializedName("has_updates") val hasUpdates: Boolean = false,
    @SerializedName("previous_acked_tier") val previousAckedTier: String? = null,
    val stats: List<DirectoryBadgeStat>? = null,
    @SerializedName("complex_icon_animated_url") val complexIconAnimatedUrl: String? = null,
) {
    val displayTier: DirectoryBadgeTier? get() = tiers.orEmpty().firstOrNull { it.key == (if (owned) currentTier else nextTier) }
    val imageUrl: String? get() = listOf(displayTier?.simpleIconRasterUrl, simpleIconRasterUrl,
        displayTier?.complexIconStaticUrl, complexIconStaticUrl, displayTier?.simpleIconUrl, simpleIconUrl)
        .firstOrNull { !it.isNullOrBlank() }
    val achievedAt: String? get() = currentTier?.let { tierObtainedAt?.get(it) } ?: obtainedAt
}

data class DirectoryBadgeTier(
    val key: String,
    val name: String? = null,
    val description: String? = null,
    @SerializedName("milestone_text") val milestoneText: String? = null,
    val rarity: Int? = null,
    @SerializedName("simple_icon_raster_url") val simpleIconRasterUrl: String? = null,
    @SerializedName("simple_icon_url") val simpleIconUrl: String? = null,
    @SerializedName("complex_icon_static_url") val complexIconStaticUrl: String? = null,
    val requirements: List<DirectoryBadgeRequirement>? = null,
    @SerializedName("complex_icon_animated_url") val complexIconAnimatedUrl: String? = null,
)

data class DirectoryBadgeRequirement(val threshold: Double? = null)
data class DirectoryBadgeStat(val unit: String? = null, val value: Double? = null)
data class DirectoryBadgeProgress(
    val current: Double? = null,
    val threshold: Double? = null,
    @SerializedName("progress_helper_text") val helperText: String? = null,
)

data class BadgeVisibilitySettings(
    @SerializedName("hidden_badges") val hiddenBadges: List<Int>? = null,
    @SerializedName("display_order") val displayOrder: List<Int>? = null,
)
