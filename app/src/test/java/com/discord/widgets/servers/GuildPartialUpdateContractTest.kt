package com.discord.widgets.servers

import com.discord.api.guild.Guild as ApiGuild
import com.discord.models.guild.Guild
import com.discord.models.guild.merge
import com.discord.models.deserialization.gson.InboundGatewayGsonParser
import com.google.gson.FieldNamingPolicy
import com.google.gson.GsonBuilder
import org.junit.Assert.*
import org.junit.Test

class GuildPartialUpdateContractTest {
    private val gson = GsonBuilder().setFieldNamingPolicy(FieldNamingPolicy.LOWER_CASE_WITH_UNDERSCORES).create()
    @Test fun `partial guild updates retain settings that were not supplied`() {
        val current = Guild(id = 101, name = "Before", description = "Description", icon = "icon", banner = "banner",
            splash = "splash", homeHeader = "guide", mfaLevel = 1, memberCount = 25, premiumTier = 2,
            premiumSubscriptionCount = 7, systemChannelFlags = 516, premiumProgressBarEnabled = true,
            afkChannelId = 201, safetyAlertsChannelId = 202)
        val result = current.merge(gson.fromJson("""{"id":"101","name":"After"}""", ApiGuild::class.java))
        assertEquals("After", result.name)
        assertEquals(current.description, result.description)
        assertEquals(current.icon, result.icon)
        assertEquals(current.banner, result.banner)
        assertEquals(current.homeHeader, result.homeHeader)
        assertEquals(current.mfaLevel, result.mfaLevel)
        assertEquals(current.memberCount, result.memberCount)
        assertEquals(current.premiumTier, result.premiumTier)
        assertEquals(current.premiumSubscriptionCount, result.premiumSubscriptionCount)
        assertEquals(current.systemChannelFlags, result.systemChannelFlags)
        assertEquals(current.premiumProgressBarEnabled, result.premiumProgressBarEnabled)
        assertEquals(current.afkChannelId, result.afkChannelId)
        assertEquals(current.safetyAlertsChannelId, result.safetyAlertsChannelId)
    }
    @Test fun `explicit removals clear server images descriptions and channel destinations`() {
        val current = Guild(id = 101, description = "Description", icon = "icon", banner = "banner", splash = "splash",
            homeHeader = "guide", afkChannelId = 201, systemChannelId = 202, safetyAlertsChannelId = 203,
            rulesChannelId = 204, publicUpdatesChannelId = 205, vanityUrlCode = "fixture", officialMessageColor = 42)
        val body = """{"id":"101","icon":null,"banner":null,"splash":null,"home_header":null,"description":null,"afk_channel_id":null,"system_channel_id":null,"safety_alerts_channel_id":null,"rules_channel_id":null,"public_updates_channel_id":null,"vanity_url_code":null,"official_message_color":null}"""
        val result = current.merge(gson.fromJson(body, ApiGuild::class.java))
        assertNull(result.icon); assertNull(result.banner); assertNull(result.splash); assertNull(result.homeHeader)
        assertNull(result.description); assertNull(result.afkChannelId); assertNull(result.systemChannelId)
        assertNull(result.safetyAlertsChannelId); assertNull(result.rulesChannelId); assertNull(result.publicUpdatesChannelId)
        assertNull(result.vanityUrlCode); assertNull(result.officialMessageColor)
    }
    @Test fun `gateway codec retains header data and excludes local bookkeeping from output`() {
        val codec = InboundGatewayGsonParser.gatewayGsonInstance
        val payload = codec.fromJson("""{"id":"101","home_header":"header","features":["COMMUNITY","FUTURE_FEATURE"]}""", ApiGuild::class.java)
        val result = Guild(id = 101).merge(payload)
        assertEquals("header", result.homeHeader)
        assertEquals(1, result.features.size)
        assertFalse(codec.toJson(payload).contains("received_fields"))
        assertFalse(codec.toJson(payload).contains("receivedFields"))
    }
}
