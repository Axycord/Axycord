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
