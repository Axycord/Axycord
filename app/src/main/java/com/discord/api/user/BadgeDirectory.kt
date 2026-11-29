package com.discord.api.user

import com.google.gson.annotations.SerializedName

data class BadgeDirectoryResponse(val badges: List<DirectoryBadge>? = null)

data class DirectoryBadge(
    @SerializedName("badge_id") val badgeId: Int,
    val name: String,
    val owned: Boolean = false,
    val hidden: Boolean = false,
    @SerializedName("is_earnable") val isEarnable: Boolean = false,
    @SerializedName("simple_icon_raster_url") val simpleIconRasterUrl: String? = null,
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
) {
    val displayTier: DirectoryBadgeTier? get() = tiers.orEmpty().firstOrNull { it.key == (if (owned) currentTier else nextTier) }
        ?: tiers.orEmpty().firstOrNull()
    val imageUrl: String? get() = displayTier?.simpleIconRasterUrl ?: simpleIconRasterUrl
        ?: displayTier?.complexIconStaticUrl ?: complexIconStaticUrl
}

data class DirectoryBadgeTier(
    val key: String,
    @SerializedName("milestone_text") val milestoneText: String? = null,
    val rarity: Int? = null,
    @SerializedName("simple_icon_raster_url") val simpleIconRasterUrl: String? = null,
    @SerializedName("complex_icon_static_url") val complexIconStaticUrl: String? = null,
)

data class DirectoryBadgeProgress(val current: Double = 0.0, val threshold: Double? = null)

data class BadgeVisibilitySettings(
    @SerializedName("hidden_badges") val hiddenBadges: List<Int>,
    @SerializedName("display_order") val displayOrder: List<Int>? = null,
)
