package com.discord.widgets.user.badges

import com.discord.R
import com.discord.api.user.DirectoryBadge
import com.discord.api.user.DirectoryBadgeTier
import com.google.gson.Gson
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BadgeArtworkTest {
    @Test fun picksTheEarnedTiersComplexArtBeforeGridIconsIncludingUnknownBadgeIds() {
        val badge = Gson().fromJson("""
            {"badge_id":999,"owned":true,"current_tier":"earned","next_tier":"locked",
             "simple_icon_raster_url":"grid.webp","complex_icon_static_url":"badge.svg",
             "tiers":[{"key":"earned","complex_icon_static_url":"earned.svg",
                 "complex_icon_animated_url":"earned.webp","simple_icon_raster_url":"tier-grid.webp"},
                 {"key":"locked","complex_icon_static_url":"locked.svg"}]}
        """.trimIndent(), DirectoryBadge::class.java)

        assertEquals(listOf("earned.svg", "earned.webp", "badge.svg", "tier-grid.webp", "grid.webp", "profile.png"),
            badgeArtworkUrls(badge, "profile.png"))
    }

    @Test fun supportsTierlessAnimatedOnlyAndMissingArtworkWithoutInventingAnAsset() {
        assertEquals(listOf("animation.webp", "profile.png"), badgeArtworkUrls(
            DirectoryBadge(888, complexIconStaticUrl = "  ", complexIconAnimatedUrl = "animation.webp"), "profile.png"))
        assertEquals(listOf("profile.png"), badgeArtworkUrls(null, "profile.png"))
        assertEquals(emptyList<String>(), badgeArtworkUrls(null, null))
    }

    @Test fun keepsDistinctFallbacksAndUsesNextTierForAnUnearnedBadge() {
        assertEquals(listOf("next.svg", "small.png"), badgeArtworkUrls(
            DirectoryBadge(42, nextTier = "next", complexIconStaticUrl = "next.svg", simpleIconRasterUrl = "small.png",
                tiers = listOf(DirectoryBadgeTier("next", complexIconStaticUrl = "next.svg"))), "small.png"))
    }

    @Test fun recognizesOfficialSvgWithQueryButRejectsOffDomainOrCredentialedUrls() {
        val url = "https://cdn.discordapp.com/assets/content/check.SVG?size=256"
        assertTrue(BadgeArtworkSvg.hasSvgPath(url))
        assertTrue(BadgeArtworkSvg.allows(url))
        assertFalse(BadgeArtworkSvg.hasSvgPath("https://cdn.discordapp.com/image.png?x=file.svg"))
        assertFalse(BadgeArtworkSvg.allows("https://cdn.discordapp.com.example.com/a.svg"))
        assertFalse(BadgeArtworkSvg.allows("https://anything@cdn.discordapp.com/a.svg"))
        assertFalse(BadgeArtworkSvg.allows("http://cdn.discordapp.com/a.svg"))
    }

    @Test fun prefersCrispFallbacksForAccountAgeBraveryOrbsAndQuests() {
        val age = DirectoryBadge(18, owned = true, currentTier = "bud", tiers = listOf(
            DirectoryBadgeTier("bud", simpleIconRasterUrl = "small.png", simpleIconUrl = "bud.svg")))
        assertEquals(listOf("bud.svg", "small.png"), badgeArtworkUrls(age, "small.png"))
        assertTrue(badgeArtworkUrls(null, "profile.png", 5).first().endsWith(".svg"))
        assertTrue(badgeArtworkUrls(null, "profile.png", 16).first().contains("/assets/content/"))
        assertEquals(listOf("res:///${R.drawable.ic_badge_detail_quests}", "profile.png"),
            badgeArtworkUrls(null, "profile.png", 14))
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsDtdsBeforeParsingRemoteSvg() {
        BadgeArtworkSvg.validate("<!DOCTYPE svg><svg/>")
    }
}
