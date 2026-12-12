package com.discord.widgets.servers

import com.discord.api.guild.guide.GuildGuideCompletions
import com.discord.api.guild.guide.GuildGuideSettings
import com.discord.api.guild.guide.GuideTask
import com.discord.restapi.GuildGuideAPI
import com.discord.restapi.RestAPIInterface
import com.google.gson.FieldNamingPolicy
import com.google.gson.GsonBuilder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import retrofit2.http.GET
import retrofit2.http.POST

class GuildGuideContractTest {
    private val gson = GsonBuilder().setFieldNamingPolicy(FieldNamingPolicy.LOWER_CASE_WITH_UNDERSCORES).create()

    @Test fun parsesDiscordMemberGuideAndSnowflakeStrings() {
        val data = gson.fromJson(
            """{"guild_id":"123","enabled":true,"welcome_message":{"author_ids":["789"],"message":"Welcome [@username]!"},
                "new_member_actions":[{"channel_id":"234","action_type":0,"title":"Read this"},
                {"channel_id":"345","action_type":1,"title":"Say hi"}],
                "resource_channels":[{"channel_id":"456","title":"Rules","description":"Read these"}]}""",
            GuildGuideSettings::class.java,
        )
        assertTrue(data.enabled)
        assertEquals(123L, data.guildId)
        assertEquals(listOf(789L), data.welcomeMessage?.authorIds)
        assertEquals(listOf(GuideTask.VIEW, GuideTask.CHAT), data.newMemberActions?.map { it.actionType })
        assertEquals(456L, data.resourceChannels?.single()?.channelId)
        assertFalse(GuildGuideSettings.empty(123).enabled)
    }

    @Test fun readsDiscordCompletionStatusByChannel() {
        val data = gson.fromJson("""{"channel_actions":{"456":{"completed":true},"789":{"completed":false}}}""",
            GuildGuideCompletions::class.java)
        assertEquals(true, data.channelActions?.get(456L)?.completed)
        assertEquals(false, data.channelActions?.get(789L)?.completed)
    }

    @Test fun exposesMemberRoutesThroughAuthenticatedApi() {
        assertTrue(GuildGuideAPI::class.java.isAssignableFrom(RestAPIInterface::class.java))
        val methods = GuildGuideAPI::class.java.declaredMethods.associateBy { it.name }
        assertEquals("guilds/{guildId}/new-member-welcome", methods.getValue("getGuildGuide").getAnnotation(GET::class.java).value)
        assertEquals("guilds/{guildId}/new-member-actions", methods.getValue("getGuildGuideCompletions").getAnnotation(GET::class.java).value)
        assertEquals("guilds/{guildId}/new-member-action/{channelId}", methods.getValue("completeGuildGuideTask").getAnnotation(POST::class.java).value)
    }
}
