package com.discord.widgets.user.badges

import com.discord.api.user.BadgeVisibilitySettings
import com.discord.api.user.DirectoryBadge
import org.junit.Assert.*
import org.junit.Test

class BadgeVisibilityPolicyTest {
    @Test fun profileOnlyBadgesDoNotRestoreHiddenCatalogEntries() {
        val profile = listOf(
            com.discord.widgets.user.Badge(badgeId = "premium"),
            com.discord.widgets.user.Badge(badgeId = "legacy_username"),
            com.discord.widgets.user.Badge(badgeId = "newly_released_badge"),
        )
        assertEquals(profile.drop(1), BadgeVisibilityPolicy.profileOnlyBadges(profile, setOf(1)))
    }

    private fun badge(id: Int, hidden: Boolean = false) = DirectoryBadge(id, owned = true, hidden = hidden)

    @Test fun `new and unknown earned badges survive ownership visibility and ordering operations`() {
        val catalog = listOf(badge(1), badge(15), badge(16, true), badge(17), badge(18), badge(19), badge(20), badge(21), badge(99, true), badge(100).copy(owned = false))
        assertEquals(9, BadgeVisibilityPolicy.collection(catalog, true).size)
        assertEquals(7, BadgeVisibilityPolicy.collection(catalog, false).size)
        val settings = BadgeVisibilitySettings(hiddenBadges = listOf(15, 99), displayOrder = listOf(21, 20, 19, 18, 17, 16, 1))
        val updated = BadgeVisibilityPolicy.apply(catalog, settings)
        assertEquals(listOf(21, 20, 19, 18, 17, 16, 1), updated.filter { it.owned && !it.hidden }.map { it.badgeId })
        assertEquals(listOf(15, 99), updated.filter { it.owned && it.hidden }.map { it.badgeId })
        assertFalse(updated.last().owned)
    }

    @Test fun `nitro visibility is protected but can move and staff stays fixed`() {
        val updated = BadgeVisibilityPolicy.apply(listOf(badge(1), badge(18), badge(22)),
            BadgeVisibilitySettings(listOf(1, 18, 22), listOf(18, 1, 22)))
        assertEquals(listOf(22, 1, 18), updated.map { it.badgeId })
        assertFalse(updated.first().hidden)
        assertFalse(updated[1].hidden)
        assertTrue(updated.last().hidden)
        assertTrue(BadgeVisibilityPolicy.canMove(badge(1)))
        assertFalse(BadgeVisibilityPolicy.canMove(badge(22)))
    }

    @Test fun `unhiding appends to visible order without dropping unknown concurrent choices`() {
        val catalog = listOf(badge(99, true), badge(18), badge(20), badge(21))
        val patch = BadgeVisibilityPolicy.visibilitySettings(catalog, 99, false, true)
        assertEquals(emptyList<Int>(), patch.hiddenBadges)
        assertEquals(listOf(18, 20, 21, 99), patch.displayOrder)
        assertEquals(listOf(20, 18, 21), BadgeVisibilityPolicy.orderAfter(catalog, listOf(20, 18, 20, 999)))
    }

    @Test fun `legacy ids resolve actual detail route and unknown ids remain safe`() {
        assertEquals(1, BadgeVisibilityPolicy.directoryId("premium_tenure_72_month_v2"))
        assertEquals(12, BadgeVisibilityPolicy.directoryId("guild_booster_lvl4"))
        assertEquals(18, BadgeVisibilityPolicy.directoryId("ACCOUNT_AGE"))
        assertEquals(16, BadgeVisibilityPolicy.directoryId("orbs_apprentice"))
        assertEquals(23, BadgeVisibilityPolicy.directoryId("orb_void"))
        assertEquals(99, BadgeVisibilityPolicy.directoryId("99"))
        assertNull(BadgeVisibilityPolicy.directoryId("future_badge"))
        assertNull(BadgeVisibilityPolicy.directoryId(null))
    }
}
