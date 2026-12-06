package com.discord.widgets.servers

import com.discord.api.guild.profile.GuildProfile
import com.discord.api.guild.profile.GuildProfileUpdate
import com.discord.nullserializable.NullSerializable
import com.discord.restapi.RestAPIBuilder
import com.discord.utilities.rest.RestAPI
import com.google.gson.JsonParser
import okhttp3.CookieJar
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.*
import org.junit.Test

class GuildProfileSettingsContractTest {
    private val server = MockWebServer()
    @After fun cleanup() { RestAPI.reset(); server.shutdown() }

    @Test fun `profile customization omits tag and unrelated account settings`() {
        RestAPI.install(RestAPIBuilder(server.url("/api/").toString(), CookieJar.NO_COOKIES), emptyList())
        server.enqueue(MockResponse().setBody("""{"id":"101","name":"Fixture","traits":[],"visibility":2}"""))
        RestAPI.api.updateGuildProfileSettings(101, GuildProfileUpdate(
            brandColorPrimary = NullSerializable.Value("#ff1c90"),
            traits = listOf(GuildProfile.Trait(null, "🎵", false, "Music", 0)), visibility = 2,
        )).toBlocking().single()
        val request = server.takeRequest()
        assertEquals("PATCH", request.method)
        assertEquals("/api/v9/guilds/101/profile", request.path)
        assertFalse(request.getHeader("X-Super-Properties").isNullOrBlank())
        val body = JsonParser.parseString(request.body.readUtf8()).asJsonObject
        assertEquals(setOf("brand_color_primary", "traits", "visibility"), body.keySet())
        assertEquals("🎵", body.getAsJsonArray("traits")[0].asJsonObject["emoji_name"].asString)
        assertEquals(0, body.getAsJsonArray("traits")[0].asJsonObject["position"].asInt)
    }

    @Test fun `profile field validation respects documented limits without inventing trait ownership`() {
        GuildProfileUpdate(name = "OK", description = "x".repeat(300), traits = emptyList()).validate()
        assertTrue(runCatching { GuildProfileUpdate(name = "x").validate() }.isFailure)
        assertTrue(runCatching { GuildProfileUpdate(description = "x".repeat(301)).validate() }.isFailure)
        assertTrue(runCatching { GuildProfileUpdate(traits = List(6) { GuildProfile.Trait(null, null, false, "Trait", it) }).validate() }.isFailure)
        assertTrue(runCatching { GuildProfileUpdate(traits = listOf(GuildProfile.Trait(null, null, false, " ", 0))).validate() }.isFailure)
    }
}
