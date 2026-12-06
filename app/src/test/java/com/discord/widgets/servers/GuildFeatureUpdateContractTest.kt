package com.discord.widgets.servers

import com.discord.api.guild.GuildFeature
import com.discord.nullserializable.NullSerializable
import com.discord.restapi.RestAPIBuilder
import com.discord.restapi.RestAPIParams
import com.discord.utilities.guilds.GuildFeatureUpdates
import com.discord.utilities.rest.RestAPI
import com.google.gson.JsonParser
import okhttp3.CookieJar
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.*
import org.junit.Test

class GuildFeatureUpdateContractTest {
    private val server = MockWebServer()
    @After fun cleanup() { RestAPI.reset(); server.shutdown() }

    @Test fun `community setup preserves unknown current features and typed channel settings`() {
        RestAPI.install(RestAPIBuilder(server.url("/api/").toString(), CookieJar.NO_COOKIES), emptyList())
        server.enqueue(MockResponse().setBody("""{"features":["FUTURE_CAPABILITY","ROLE_ICONS"]}"""))
        server.enqueue(MockResponse().setBody("""{"id":"101","features":["FUTURE_CAPABILITY","ROLE_ICONS","COMMUNITY"]}"""))
        GuildFeatureUpdates.update(RestAPI.api, 101, enable = setOf("COMMUNITY"), settings = RestAPIParams.UpdateGuild(
            features = listOf(GuildFeature.COMMUNITY), rulesChannelId = 201, publicUpdatesChannelId = 202,
        )).toBlocking().single()
        assertEquals("GET", server.takeRequest().method)
        val request = server.takeRequest()
        assertEquals("PATCH", request.method)
        assertEquals("/api/v9/guilds/101", request.path)
        assertFalse(request.getHeader("X-Super-Properties").isNullOrBlank())
        val body = JsonParser.parseString(request.body.readUtf8()).asJsonObject
        assertEquals(listOf("FUTURE_CAPABILITY", "ROLE_ICONS", "COMMUNITY"), body.getAsJsonArray("features").map { it.asString })
        assertEquals(201L, body["rules_channel_id"].asLong)
        assertEquals(202L, body["public_updates_channel_id"].asLong)
        assertFalse(body.has("name"))
    }

    @Test fun `leaving community clears only its channels and selected features`() {
        RestAPI.install(RestAPIBuilder(server.url("/api/").toString(), CookieJar.NO_COOKIES), emptyList())
        server.enqueue(MockResponse().setBody("""{"features":["COMMUNITY","DISCOVERABLE","FUTURE_CAPABILITY"]}"""))
        server.enqueue(MockResponse().setBody("""{"id":"101","features":["FUTURE_CAPABILITY"]}"""))
        GuildFeatureUpdates.update(RestAPI.api, 101, disable = setOf("COMMUNITY", "DISCOVERABLE"),
            disableCommunity = RestAPIParams.DisableCommunity(emptyList(), NullSerializable.Null(), NullSerializable.Null()))
            .toBlocking().single()
        server.takeRequest()
        val body = JsonParser.parseString(server.takeRequest().body.readUtf8()).asJsonObject
        assertEquals(listOf("FUTURE_CAPABILITY"), body.getAsJsonArray("features").map { it.asString })
        assertTrue(body["rules_channel_id"].isJsonNull)
        assertTrue(body["public_updates_channel_id"].isJsonNull)
    }

    @Test fun `a missing snapshot or revoked access never issues a patch`() {
        RestAPI.install(RestAPIBuilder(server.url("/api/").toString(), CookieJar.NO_COOKIES), emptyList())
        server.enqueue(MockResponse().setBody("{}"))
        assertTrue(runCatching { GuildFeatureUpdates.update(RestAPI.api, 101, enable = setOf("COMMUNITY")).toBlocking().single() }.isFailure)
        assertEquals(1, server.requestCount)
        server.enqueue(MockResponse().setBody("""{"features":[]}"""))
        assertTrue(runCatching { GuildFeatureUpdates.update(RestAPI.api, 101, canWrite = { false }).toBlocking().single() }.isFailure)
        assertEquals(2, server.requestCount)
    }
}
