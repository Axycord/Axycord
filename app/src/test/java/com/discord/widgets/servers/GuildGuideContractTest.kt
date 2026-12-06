package com.discord.widgets.servers

import com.discord.api.guild.guide.*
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

class GuildGuideContractTest {
    private val server = MockWebServer()
    private val fixture = """{"guild_id":"101","enabled":true,"welcome_message":{"author_ids":["102"],"message":"Welcome here","future_welcome":true},"new_member_actions":[{"channel_id":"201","action_type":0,"title":"Rules","description":"Read these","icon":"hash","emoji":{"name":"📖"},"future_task":2}],"resource_channels":[]}"""
    @After fun cleanup() { RestAPI.reset(); server.shutdown() }

    @Test fun `guide edits preserve metadata and omit unchanged fields and image hashes`() {
        RestAPI.install(RestAPIBuilder(server.url("/api/").toString(), CookieJar.NO_COOKIES), emptyList())
        server.enqueue(MockResponse().setBody(fixture))
        val original = requireNotNull(RestAPI.api.getGuildGuide(101).toBlocking().single().body())
        assertEquals(201L, original.newMemberActions.single().channelId)
        assertEquals("/api/v9/guilds/101/new-member-welcome", server.takeRequest().path)
        val draft = original.copy(newMemberActions = original.newMemberActions.map { it.copy(title = "New title", emoji = null) })
        server.enqueue(MockResponse().setBody(fixture))
        RestAPI.api.updateGuildGuide(101, draft.updateFrom(original)).toBlocking().single()
        val request = server.takeRequest()
        assertEquals("PUT", request.method)
        assertFalse(request.getHeader("X-Super-Properties").isNullOrBlank())
        val body = JsonParser.parseString(request.body.readUtf8()).asJsonObject
        assertEquals(setOf("new_member_actions"), body.keySet())
        val task = body.getAsJsonArray("new_member_actions")[0].asJsonObject
        assertEquals(2, task["future_task"].asInt)
        assertTrue(task["emoji"].isJsonNull)
        assertFalse(task.has("icon"))
    }

    @Test fun `absent guide is distinct from a failed request`() {
        RestAPI.install(RestAPIBuilder(server.url("/api/").toString(), CookieJar.NO_COOKIES), emptyList())
        server.enqueue(MockResponse().setResponseCode(204))
        val empty = RestAPI.api.getGuildGuide(101).toBlocking().single()
        assertTrue(empty.isSuccessful)
        assertNull(empty.body())
        server.takeRequest()
        server.enqueue(MockResponse().setResponseCode(403).setBody("{}"))
        assertFalse(RestAPI.api.getGuildGuide(101).toBlocking().single().isSuccessful)
    }

    @Test fun `completion and image routes use shared metadata and explicit image removal`() {
        RestAPI.install(RestAPIBuilder(server.url("/api/").toString(), CookieJar.NO_COOKIES), emptyList())
        server.enqueue(MockResponse().setResponseCode(204))
        RestAPI.api.completeGuildGuideTask(101, 201).toBlocking().lastOrDefault(null)
        val completion = server.takeRequest()
        assertEquals("POST", completion.method)
        assertEquals("/api/v9/guilds/101/new-member-action/201", completion.path)
        assertFalse(completion.getHeader("X-Super-Properties").isNullOrBlank())
        server.enqueue(MockResponse().setBody("{}"))
        RestAPI.api.updateGuildGuideHeader(101, GuildGuideHeaderUpdate(NullSerializable.Null())).toBlocking().single()
        val header = server.takeRequest()
        assertEquals("PATCH", header.method)
        assertTrue(JsonParser.parseString(header.body.readUtf8()).asJsonObject["home_header"].isJsonNull)
        assertFalse(header.getHeader("X-Discord-Timezone").isNullOrBlank())
        server.enqueue(MockResponse().setBody("""{"channel_id":"201","title":"Resource"}"""))
        RestAPI.api.updateGuildGuideResourceIcon(101, 201, GuildGuideIconUpdate(NullSerializable.Null())).toBlocking().single()
        val resource = server.takeRequest()
        assertEquals("PUT", resource.method)
        assertEquals("/api/v9/guilds/101/resource-channels/201", resource.path)
        assertTrue(JsonParser.parseString(resource.body.readUtf8()).asJsonObject["icon"].isJsonNull)
    }
}
