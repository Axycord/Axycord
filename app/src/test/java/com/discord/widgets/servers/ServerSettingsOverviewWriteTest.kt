package com.discord.widgets.servers

import com.discord.R
import com.discord.api.channel.Channel
import com.discord.api.guild.GuildVerificationLevel
import com.discord.nullserializable.NullSerializable
import com.discord.models.guild.Guild
import com.discord.restapi.RestAPIBuilder
import com.discord.restapi.RestAPIParams
import com.discord.utilities.analytics.AnalyticSuperProperties
import com.discord.utilities.rest.RestAPI
import com.discord.widgets.settings.StatefulViews
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import okhttp3.CookieJar
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.*
import org.junit.Test

class ServerSettingsOverviewWriteTest {
    private val server = MockWebServer()
    private val guild = Guild(id = 101, name = "Original", ownerId = 7)

    @After fun cleanup() { RestAPI.reset(); server.shutdown() }

    @Test fun `rename writes only the trimmed name through the authenticated metadata transport`() {
        val state = edited(R.id.overview_name,"Original","  Renamed  ")
        assertEquals("""{"name":"Renamed"}""",write(state).toString())
    }

    @Test fun `unchanged overview does not resend CDN URLs hashes features or unrelated nulls`() {
        val state = StatefulViews()
        state.get(R.id.server_settings_overview_icon,"https://cdn.example.invalid/icons/original.png")
        state.get(R.id.upload_banner,"https://cdn.example.invalid/banners/original.png")
        state.get(R.id.upload_splash,"https://cdn.example.invalid/splashes/original.png")
        assertEquals("{}",write(state).toString())
    }

    @Test fun `explicit no afk and no system channel serialize as null rather than omitted`() {
        val channel = channel(202, Channel.GUILD_VOICE)
        val state = edited<Channel?>(R.id.afk_channel,channel,null)
        state.get<Channel?>(R.id.system_channel,channel)
        state.put(R.id.system_channel,null)
        val body = write(state)
        assertEquals(setOf("afk_channel_id","system_channel_id"),body.keySet())
        assertTrue(body["afk_channel_id"].isJsonNull)
        assertTrue(body["system_channel_id"].isJsonNull)
    }

    @Test fun `channel selections send the channel snowflakes to the current guild`() {
        val voice = channel(202, Channel.GUILD_VOICE)
        val text = channel(303, Channel.GUILD_TEXT)
        val state = edited<Channel?>(R.id.afk_channel,null,voice)
        state.get<Channel?>(R.id.system_channel,null)
        state.put(R.id.system_channel,text)
        val body = write(state)
        assertEquals(202L,body["afk_channel_id"].asLong)
        assertEquals(303L,body["system_channel_id"].asLong)
        assertEquals(2,body.size())
    }

    @Test fun `each AFK timeout is a sparse update`() {
        for(seconds in listOf(60,300,900,1800,3600)) {
            assertEquals("""{"afk_timeout":$seconds}""",write(edited(R.id.afk_timeout_wrap,42,seconds)).toString())
        }
    }

    @Test fun `notification and progress switches retain zero and false`() {
        assertEquals("""{"default_message_notifications":0}""",write(edited(90001,1,0)).toString())
        assertEquals("""{"premium_progress_bar_enabled":false}""",write(edited(R.id.premium_progress_bar,true,false)).toString())
    }

    @Test fun `clearing description keeps an explicit empty string`() {
        assertEquals("""{"description":""}""",write(edited(R.id.overview_description,"Description","   "), guild.copy(description = "Description")).toString())
    }

    @Test fun `only selected new image data is uploaded`() {
        val data = "data:image/png;base64,Zml4dHVyZQ=="
        val body = write(edited(R.id.server_settings_overview_icon,"https://cdn.example.invalid/original.png",data))
        assertEquals(setOf("icon"),body.keySet())
        assertEquals(data,body["icon"].asString)
    }

    @Test fun `removing icon banner and splash uses explicit nulls`() {
        for((id,field) in listOf(R.id.server_settings_overview_icon to "icon",R.id.upload_banner to "banner",R.id.upload_splash to "splash")) {
            val body = write(edited(id,"https://cdn.example.invalid/original.png",""))
            assertEquals(setOf(field),body.keySet())
            assertTrue(body[field].isJsonNull)
        }
    }

    @Test fun `system switches invert only edited suppression bits and preserve fresh unknown bits`() {
        val unknown = 1 shl 23
        val state = edited(R.id.system_channel_join,false,true)
        state.get(R.id.system_channel_boost,true)
        state.put(R.id.system_channel_boost,false)
        // The reminder bit changed elsewhere since the page opened; it is not an edit here.
        val body = write(state,guild.copy(systemChannelFlags = unknown or 1 or 4))
        assertEquals(setOf("system_channel_flags"),body.keySet())
        assertEquals(unknown or 2 or 4,body["system_channel_flags"].asInt)
    }

    @Test fun `a switch changed back to its initial value is omitted`() {
        assertEquals("{}",write(edited(R.id.system_channel_join,true,true)).toString())
    }

    @Test fun `other settings continue to send only their intended fields`() {
        assertEquals("""{"verification_level":1}""",send(RestAPIParams.UpdateGuild.createForVerificationLevel(GuildVerificationLevel.LOW)).toString())
        assertEquals("""{"rules_channel_id":303}""",send(RestAPIParams.UpdateGuild(rulesChannelId = 303)).toString())
        assertEquals("""{"preferred_locale":"en-US"}""",send(RestAPIParams.UpdateGuild(preferredLocale = "en-US")).toString())
    }

    @Test fun `official message save reads the latest picker result instead of captured old color`() {
        val state = edited(90201,0x3498DB,0xFF123456.toInt())
        assertEquals("""{"official_message_color":1193046}""",send(requireNotNull(WidgetServerSettingsOfficialMessages.colorUpdate(state))).toString())
        state.put(90201,0)
        assertEquals("""{"official_message_color":0}""",send(requireNotNull(WidgetServerSettingsOfficialMessages.colorUpdate(state))).toString())
        state.put(90201,0x3498DB)
        assertNull(WidgetServerSettingsOfficialMessages.colorUpdate(state))
    }

    private fun <T> edited(id: Int, old: T, value: T) = StatefulViews().apply { get(id,old); put(id,value) }

    private fun channel(id: Long, type: Int) = Channel(
        topic = null, type = type, guildId = guild.id, name = "channel", lastMessageId = 0, id = id,
        ownerId = 0, recipientIds = null, recipients = null, position = 0,
        permissionOverwrites = null, userLimit = 0, bitrate = 0, icon = null,
        originChannelId = 0, applicationId = 0, nicks = null, nsfw = false,
        parentId = 0, memberListId = null, rateLimitPerUser = 0,
        defaultAutoArchiveDuration = null, rtcRegion = null, flags = null, guildHashes = null,
        availableTags = null, appliedTags = null, threadMetadata = null, messageCount = null,
        memberCount = null, memberIdsPreview = null, member = null,
    )

    private fun write(state: StatefulViews, current: Guild = guild): JsonObject {
        fun <T> nullableChange(id: Int, value: T?): NullSerializable<T>? =
            if (!state.hasChanged(id)) null else value?.let { NullSerializable.Value(it) } ?: NullSerializable.Null()
        fun image(id: Int) = nullableChange(id, state.getIfChanged<String>(id)?.takeIf { it.isNotBlank() })
        val switches = listOf(
            R.id.system_channel_join to 1, R.id.system_channel_join_replies to 8,
            R.id.system_channel_boost to 2, R.id.system_channel_guild_reminders to 4,
            R.id.system_channel_role_subscription_purchase to 16,
            R.id.system_channel_role_subscription_purchase_replies to 32,
            R.id.system_channel_voice_hangout to 512,
        ).mapNotNull { (id, flag) -> state.getIfChanged<Boolean>(id)?.let { flag to it } }.toMap()
        return send(WidgetServerSettingsOverview.buildUpdate(
            guild = current,
            name = state.getIfChanged<String>(R.id.overview_name) ?: current.name,
            description = state.getIfChanged<String>(R.id.overview_description) ?: current.description.orEmpty(),
            messagesEnabled = switches,
            afkChannelId = nullableChange(R.id.afk_channel, state.getIfChanged<Channel>(R.id.afk_channel)?.id),
            afkTimeout = state.getIfChanged(R.id.afk_timeout_wrap),
            systemChannelId = nullableChange(R.id.system_channel, state.getIfChanged<Channel>(R.id.system_channel)?.id),
            defaultMessageNotifications = state.getIfChanged(90001),
            premiumProgressBarEnabled = state.getIfChanged(R.id.premium_progress_bar),
            icon = image(R.id.server_settings_overview_icon),
            splash = image(R.id.upload_splash),
            banner = image(R.id.upload_banner),
        ))
    }

    private fun send(params: RestAPIParams.UpdateGuild): JsonObject {
        RestAPI.install(RestAPIBuilder(server.url("/api/").toString(),CookieJar.NO_COOKIES),listOf(okhttp3.Interceptor { chain ->
            chain.proceed(chain.request().newBuilder().header("Authorization","fixture-owner-auth").build())
        }))
        server.enqueue(MockResponse().setBody("""{"id":"101","name":"Updated","features":[]}"""))
        RestAPI.api.updateGuild(guild.id,params).toBlocking().first()
        val request = server.takeRequest()
        assertEquals("PATCH",request.method)
        assertEquals("/api/v9/guilds/101",request.path)
        assertEquals("fixture-owner-auth",request.getHeader("Authorization"))
        assertEquals(AnalyticSuperProperties.USER_AGENT,request.getHeader("User-Agent"))
        assertEquals(AnalyticSuperProperties.superPropertiesStringBase64,request.getHeader("X-Super-Properties"))
        assertNotNull(request.getHeader("X-Discord-Timezone"))
        return JsonParser.parseString(request.body.readUtf8()).asJsonObject
    }
}
