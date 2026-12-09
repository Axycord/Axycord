package com.discord.widgets.user.badges

import com.discord.api.user.DirectoryBadge
import com.discord.api.user.BadgeVisibilitySettings
import java.util.Locale
import com.discord.widgets.user.Badge

internal object BadgeVisibilityPolicy {
    // The current Discord client treats Staff as fixed; Nitro can move but cannot be hidden.
    fun canHide(badge: DirectoryBadge) = badge.owned && badge.badgeId > 0 && badge.badgeId != 1 && badge.badgeId != 22
    fun canMove(badge: DirectoryBadge) = badge.owned && !badge.hidden && badge.badgeId > 0 && badge.badgeId != 22

    fun collection(catalog: List<DirectoryBadge>, own: Boolean): List<DirectoryBadge> =
        catalog.filter { it.owned && (own || !it.hidden) }.distinctBy { it.badgeId }
            .map { if (own && it.badgeId == 1 && it.hidden) it.copy(hidden = false) else it }

    /** Preserve profile-only badges, but never bring back a hidden/unearned catalog entry. */
    fun profileOnlyBadges(profile: List<Badge>, catalogIds: Set<Int>): List<Badge> =
        profile.filter { badge -> directoryId(badge.badgeId)?.let { it !in catalogIds } ?: true }

    /** Merge one explicit action into a fresh catalog, retaining other clients' hidden badges. */
    fun hiddenAfter(catalog: List<DirectoryBadge>, badgeId: Int, hidden: Boolean): List<Int> {
        require(canHide(requireNotNull(catalog.find { it.badgeId == badgeId })))
        return catalog.filter { canHide(it) && (if (it.badgeId == badgeId) hidden else it.hidden) }
            .map { it.badgeId }.distinct()
    }

    /** Keep unknown/new earned badges and concurrent changes outside the requested permutation. */
    fun orderAfter(catalog: List<DirectoryBadge>, requested: List<Int>): List<Int> {
        val available = catalog.filter(::canMove).map { it.badgeId }.distinct()
        return (requested.filter { it in available } + available).distinct()
    }

    fun apply(catalog: List<DirectoryBadge>, settings: BadgeVisibilitySettings): List<DirectoryBadge> {
        val hidden = settings.hiddenBadges?.toSet()
        val updated = catalog.map { badge ->
            when {
                badge.owned && badge.badgeId == 1 -> badge.copy(hidden = false)
                hidden != null && canHide(badge) -> badge.copy(hidden = badge.badgeId in hidden)
                else -> badge
            }
        }
        val fixed = updated.filter { it.owned && it.badgeId == 22 }
        val visible = updated.filter(::canMove).associateBy { it.badgeId }
        val order = orderAfter(updated, settings.displayOrder ?: visible.keys.toList())
        return fixed + order.mapNotNull(visible::get) + updated.filter { it !in fixed && !canMove(it) }
    }

    fun visibilitySettings(catalog: List<DirectoryBadge>, id: Int, hidden: Boolean, canReorder: Boolean): BadgeVisibilitySettings {
        val settings = BadgeVisibilitySettings(hiddenAfter(catalog, id, hidden))
        val previousOrder = catalog.filter(::canMove).map { it.badgeId }
        return if (canReorder) settings.copy(displayOrder = orderAfter(apply(catalog, settings),
            if (hidden) previousOrder else previousOrder + id)) else settings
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
            "april_fools_2026", "last_meadow", "last_meadow_online" -> 15
            "orb_profile", "orb_profile_badge", "orbs_apprentice" -> 16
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
