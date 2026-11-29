package com.discord.widgets.user.badges

import com.discord.api.user.DirectoryBadge
import java.util.Locale

internal object BadgeVisibilityPolicy {
    fun canHide(badge: DirectoryBadge) = badge.owned && badge.badgeId > 0 && badge.badgeId != 1 && badge.badgeId != 22

    /** Merge one explicit action into a fresh catalog, retaining other clients' hidden badges. */
    fun hiddenAfter(catalog: List<DirectoryBadge>, badgeId: Int, hidden: Boolean): List<Int> {
        require(canHide(requireNotNull(catalog.find { it.badgeId == badgeId })))
        return catalog.filter { it.owned && (if (it.badgeId == badgeId) hidden else it.hidden) }
            .map { it.badgeId }.distinct()
    }

    fun directoryId(legacy: String?): Int? {
        val id = legacy?.lowercase(Locale.ROOT) ?: return null
        if (id == "premium" || id.startsWith("premium_tenure_")) return 1
        if (id.startsWith("guild_booster_lvl")) return 12
        return when (id) {
            "partner" -> 2
            "certified_moderator" -> 3
            "hypesquad" -> 4
            "hypesquad_house_1" -> 5
            "hypesquad_house_2" -> 6
            "hypesquad_house_3" -> 7
            "bug_hunter_level_1" -> 8
            "bug_hunter_level_2" -> 9
            "verified_developer" -> 10
            "early_supporter" -> 11
            "legacy_username" -> 13
            "quest_completed" -> 14
            "april_fools_2026" -> 15
            "orb_profile", "orb_profile_badge" -> 16
            "gifting" -> 17
            "account_age" -> 18
            "streaming" -> 19
            "game_time" -> 20
            "game_variety" -> 21
            "staff", "staff_hidden", "staff_personal" -> 22
            "orb_void" -> 23
            else -> id.toIntOrNull()?.takeIf { it > 0 }
        }
    }
}
