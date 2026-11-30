package com.discord.widgets.user

import com.discord.api.user.UserProfile
import com.google.gson.FieldNamingPolicy
import com.google.gson.GsonBuilder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class BadgeTest {
    private val gson = GsonBuilder()
        .setFieldNamingPolicy(FieldNamingPolicy.LOWER_CASE_WITH_UNDERSCORES)
        .create()

    @Test
    fun `modern profile badges preserve server order and unknown ids`() {
        val profile = gson.fromJson(
            """{
                "user":{"id":"2","username":"target"},
                "badges":[
                    {"id":"new_badge","description":"A new badge","icon":"abc123","link":"https://discord.com/example"},
                    {"id":"malformed","description":"No asset","icon":""}
                ],
                "guild_badges":[
                    {"id":"unknown_guild_badge","description":"Unknown is safe","icon":"def456"}
                ]
            }""".trimIndent(),
            UserProfile::class.java,
        )

        val badges = Badge.getModernBadges(profile)!!

        assertEquals(listOf("unknown_guild_badge", "new_badge", "malformed"), badges.map(Badge::badgeId))
        assertEquals(
            listOf(
                "https://cdn.discordapp.com/badge-icons/def456.png",
                "https://cdn.discordapp.com/badge-icons/abc123.png",
                null,
            ),
            badges.map(Badge::iconUrl),
        )
        assertEquals(listOf("Unknown is safe", "A new badge", "No asset"), badges.map(Badge::tooltip))
        assertEquals("https://discord.com/example", badges[1].link)
        assertEquals(listOf(2L, 2L, 2L), badges.map(Badge::ownerId))
        assertEquals(com.discord.R.drawable.ic_help_24dp, badges.last().icon)
    }

    @Test
    fun `subscription and boost dates come from the viewed profile`() {
        val profile = gson.fromJson("""{
            "user":{"id":"42","username":"target"},
            "premium_since":"2025-02-01T00:00:00Z",
            "premium_guild_since":"2026-03-01T00:00:00Z",
            "badges":[
                {"id":"premium_tenure_12_month","description":"Nitro","icon":"nitro"},
                {"id":"guild_booster_lvl3","description":"Boosting","icon":"boost"}
            ]
        }""", UserProfile::class.java)
        val badges = Badge.getModernBadges(profile)!!
        assertEquals(listOf(42L, 42L), badges.map(Badge::ownerId))
        assertEquals(listOf("2025-02-01T00:00:00Z", "2026-03-01T00:00:00Z"), badges.map(Badge::obtainedAt))
    }

    @Test
    fun `absent modern arrays retain the legacy fallback signal`() {
        assertNull(Badge.getModernBadges(UserProfile()))
        assertEquals(emptyList<Badge>(), Badge.getModernBadges(UserProfile(badges = emptyList())))
    }
}
