package com.discord.widgets.servers

import com.discord.api.guild.GuildTemplateUpdate
import com.discord.restapi.RestAPIBuilder
import com.discord.utilities.rest.RestAPI
import com.google.gson.JsonParser
import okhttp3.CookieJar
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.*
import org.junit.Test

class GuildTemplateContractTest {
    private val server = MockWebServer()
    private val template = """{"code":"fixture","name":"Snapshot","description":null,"source_guild_id":"101","is_dirty":true}"""

    @After fun cleanup() { RestAPI.reset(); server.shutdown() }

    @Test fun `template management uses the guild scoped contract and explicit clearing`() {
        RestAPI.install(RestAPIBuilder(server.url("/api/").toString(), CookieJar.NO_COOKIES), emptyList())
        server.enqueue(MockResponse().setBody("[$template]"))
        val loaded = RestAPI.api.getGuildTemplates(101).toBlocking().single().single()
        assertEquals("fixture", loaded.code)
        assertEquals(true, loaded.isDirty)
        assertEquals("GET", server.takeRequest().method)

        server.enqueue(MockResponse().setBody(template))
        RestAPI.api.createGuildTemplate(101, GuildTemplateUpdate("Snapshot", "")).toBlocking().single()
        server.takeRequest().also {
            assertEquals("POST", it.method)
            assertEquals("/api/v9/guilds/101/templates", it.path)
            assertEquals("", JsonParser.parseString(it.body.readUtf8()).asJsonObject["description"].asString)
        }

        server.enqueue(MockResponse().setBody(template))
        RestAPI.api.updateGuildTemplate(101, "fixture", GuildTemplateUpdate(description = "")).toBlocking().single()
        server.takeRequest().also {
            assertEquals("PATCH", it.method)
            assertEquals("/api/v9/guilds/101/templates/fixture", it.path)
            assertEquals(setOf("description"), JsonParser.parseString(it.body.readUtf8()).asJsonObject.keySet())
        }

        server.enqueue(MockResponse().setBody(template))
        RestAPI.api.syncGuildTemplate(101, "fixture").toBlocking().single()
        server.takeRequest().also {
            assertEquals("PUT", it.method)
            assertEquals("/api/v9/guilds/101/templates/fixture", it.path)
        }

        server.enqueue(MockResponse().setBody(template))
        RestAPI.api.deleteGuildTemplate(101, "fixture").toBlocking().single()
        server.takeRequest().also {
            assertEquals("DELETE", it.method)
            assertEquals("/api/v9/guilds/101/templates/fixture", it.path)
        }
    }

    @Test fun `template validation accepts documented boundaries and rejects invalid metadata`() {
        GuildTemplateUpdate("x", "").validate()
        GuildTemplateUpdate("x".repeat(100), "x".repeat(120)).validate()
        assertTrue(runCatching { GuildTemplateUpdate("").validate() }.isFailure)
        assertTrue(runCatching { GuildTemplateUpdate("x".repeat(101)).validate() }.isFailure)
        assertTrue(runCatching { GuildTemplateUpdate(description = "x".repeat(121)).validate() }.isFailure)
    }
}
