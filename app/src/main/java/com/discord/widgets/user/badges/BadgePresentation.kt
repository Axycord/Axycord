package com.discord.widgets.user.badges

import android.content.Context
import com.discord.R
import com.discord.api.user.DirectoryBadge
import com.discord.utilities.images.MGImages
import com.discord.utilities.time.TimeUtils
import com.discord.views.VitoImageView
import com.discord.widgets.user.Badge

internal fun DirectoryBadge.asProfileBadge(owner: Long) = Badge(
    text = name, tooltip = description ?: displayTier?.description ?: infoLabel,
    iconUrl = imageUrl, badgeId = badgeId.toString(), ownerId = owner, obtainedAt = achievedAt,
)

internal fun badgeTitle(context: Context, badge: Badge): CharSequence =
    badge.text?.takeIf { it.isNotBlank() } ?: context.getString(R.string.axycord_badge_unknown)

internal fun bindBadgeImage(view: VitoImageView, badge: Badge, detector: MGImages.ChangeDetector) {
    if (badge.iconUrl.isNullOrBlank() && badge.icon != 0) {
        view.setImageURI(null as String?)
        view.setActualImageResource(badge.icon)
    } else MGImages.setImage(view, badge.iconUrl, useSmallCache = true, changeDetector = detector, autoPlayAnimations = false)
}

internal fun badgeDate(context: Context, value: String?): String? = value?.takeIf(String::isNotBlank)?.let {
    val millis = TimeUtils.parseUTCDate(it)
    if (millis > 0) TimeUtils.renderUtcDate(millis, context) else it
}

internal fun badgeRarity(value: Int?): Int? = when (value) {
    1 -> R.string.axycord_badge_common
    2 -> R.string.axycord_badge_rare
    3 -> R.string.axycord_badge_epic
    5 -> R.string.axycord_badge_mythic
    else -> null
}

/** Fill same-target metadata gaps without importing a different or no-longer-visible tier. */
internal fun DirectoryBadge.withCatalogMetadata(catalog: DirectoryBadge?): DirectoryBadge {
    if (catalog == null || badgeId != catalog.badgeId || owned != catalog.owned || hidden != catalog.hidden) return this
    if (currentTier != null && catalog.currentTier != null && currentTier != catalog.currentTier) return this
    return copy(
        name = name?.takeIf(String::isNotBlank) ?: catalog.name,
        description = description ?: catalog.description,
        infoLabel = infoLabel ?: catalog.infoLabel,
        currentTier = currentTier ?: catalog.currentTier,
        nextTier = nextTier ?: catalog.nextTier,
        rarity = rarity ?: catalog.rarity,
        tiers = tiers ?: catalog.tiers,
        obtainedAt = obtainedAt ?: catalog.obtainedAt,
        tierObtainedAt = tierObtainedAt ?: catalog.tierObtainedAt,
        progress = progress ?: catalog.progress,
        stats = stats ?: catalog.stats,
        simpleIconUrl = simpleIconUrl ?: catalog.simpleIconUrl,
        simpleIconRasterUrl = simpleIconRasterUrl ?: catalog.simpleIconRasterUrl,
        complexIconStaticUrl = complexIconStaticUrl ?: catalog.complexIconStaticUrl,
        complexIconAnimatedUrl = complexIconAnimatedUrl ?: catalog.complexIconAnimatedUrl,
    )
}

internal fun shouldExplainNitroSubscription(badgeId: Int?, own: Boolean, realViewerNitro: Boolean) =
    badgeId == 1 && !own && !realViewerNitro
