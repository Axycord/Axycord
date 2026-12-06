package com.discord.widgets.servers

import com.discord.api.guild.automod.*
import com.discord.restapi.RestAPIBuilder
import com.discord.utilities.rest.RestAPI
import com.google.gson.FieldNamingPolicy
import com.google.gson.GsonBuilder
import com.google.gson.JsonParser
import okhttp3.CookieJar
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.*
import org.junit.Test

class GuildAutoModContractTest {
    private val server = MockWebServer()
    private val gson = GsonBuilder().setFieldNamingPolicy(FieldNamingPolicy.LOWER_CASE_WITH_UNDERSCORES).create()
    private val fixture = """{"id":"21","guild_id":"101","creator_id":"42","name":"Keywords","event_type":1,"trigger_type":1,"trigger_metadata":{"keyword_filter":["spam*"],"regex_patterns":[],"future_filter":{"threshold":7}},"actions":[{"type":1},{"type":2,"metadata":{"channel_id":"22","future_alert":true}},{"type":91,"metadata":{"future_action":"keep"}}],"enabled":true,"exempt_roles":["23"],"exempt_channels":[]}"""

    @After fun cleanup() { RestAPI.reset(); server.shutdown() }

    @Test fun `all rule endpoints use shared metadata and guild scoped routes`() {
        RestAPI.install(RestAPIBuilder(server.url("/api/").toString(), CookieJar.NO_COOKIES), emptyList())
        server.enqueue(MockResponse().setBody("[$fixture]"))
        val loaded = RestAPI.api.getGuildAutoModRules(101).toBlocking().single().single()
        assertTrue(loaded.supported)
        assertEquals(AutoModActionMetadata(), loaded.actions.first().details)
        verifyRequest("GET", "/api/v9/guilds/101/auto-moderation/rules")

        server.enqueue(MockResponse().setBody(fixture))
        RestAPI.api.createGuildAutoModRule(101, loaded.copy(id = 0).updateFrom(null)).toBlocking().single()
        val create = verifyRequest("POST", "/api/v9/guilds/101/auto-moderation/rules")
        assertFalse(create.has("id"))
        assertEquals(1, create["trigger_type"].asInt)

        server.enqueue(MockResponse().setBody(fixture))
        RestAPI.api.updateGuildAutoModRule(101, 21, loaded.copy(enabled = false).updateFrom(loaded)).toBlocking().single()
        val patch = verifyRequest("PATCH", "/api/v9/guilds/101/auto-moderation/rules/21")
        assertEquals(setOf("enabled"), patch.keySet())
        assertFalse(patch["enabled"].asBoolean)

        server.enqueue(MockResponse().setResponseCode(204))
        RestAPI.api.deleteGuildAutoModRule(101, 21).toBlocking().lastOrDefault(null)
        verifyRequest("DELETE", "/api/v9/guilds/101/auto-moderation/rules/21")
    }

    @Test fun `editing known metadata preserves future fields and actions`() {
        val loaded = gson.fromJson(fixture, AutoModRule::class.java)
        val changed = loaded.copy(triggerMetadata = loaded.triggerMetadata.copy(keywordFilter = listOf("updated")),
            actions = loaded.actions.map { if (it.type == 2) it.copy(metadata = it.details.copy(channelId = 99)) else it })
        changed.validate()
        val json = gson.toJsonTree(changed.updateFrom(loaded)).asJsonObject
        assertEquals(7, json.getAsJsonObject("trigger_metadata").getAsJsonObject("future_filter")["threshold"].asInt)
        val actions = json.getAsJsonArray("actions")
        assertTrue(actions[1].asJsonObject.getAsJsonObject("metadata")["future_alert"].asBoolean)
        assertEquals("99", actions[1].asJsonObject.getAsJsonObject("metadata")["channel_id"].asString)
        assertEquals("keep", actions[2].asJsonObject.getAsJsonObject("metadata")["future_action"].asString)
        assertEquals(setOf("trigger_metadata", "actions"), json.keySet())
        assertFalse(gson.fromJson(fixture.replace("\"trigger_type\":1", "\"trigger_type\":99"), AutoModRule::class.java).supported)
    }

    @Test fun `documented trigger limits and action constraints are validated`() {
        for (trigger in AutoModRule.TRIGGER_LIMITS.keys) {
            var rule = AutoModRule.create(101, trigger, "Rule")
            if (trigger in listOf(1, 6)) rule = rule.copy(triggerMetadata = rule.triggerMetadata.copy(keywordFilter = listOf("keyword")))
            rule.validate()
            if (trigger == 6) assertEquals(2, rule.eventType) else assertEquals(1, rule.eventType)
        }
        val keyword = AutoModRule.create(101, 1, "Rule").copy(triggerMetadata = AutoModTriggerMetadata(keywordFilter = List(1000) { "x".repeat(60) }))
        keyword.validate()
        assertInvalid { keyword.copy(triggerMetadata = keyword.triggerMetadata.copy(keywordFilter = List(1001) { "x" })).validate() }
        assertInvalid { keyword.copy(triggerMetadata = keyword.triggerMetadata.copy(keywordFilter = listOf("x".repeat(61)))).validate() }
        assertInvalid { keyword.copy(actions = emptyList()).validate() }
        assertInvalid { keyword.copy(exemptRoles = (1L..21L).toList()).validate() }
        assertInvalid { keyword.copy(exemptChannels = (1L..51L).toList()).validate() }
        assertInvalid { keyword.copy(actions = listOf(AutoModAction(2))).validate() }
        keyword.copy(actions = listOf(AutoModAction(3, AutoModActionMetadata(durationSeconds = 2419200)))).validate()
        assertInvalid { AutoModAction(3, AutoModActionMetadata(durationSeconds = 2419201)).validate(1) }
        assertInvalid { AutoModAction(3, AutoModActionMetadata(durationSeconds = 60)).validate(3) }
        assertInvalid { AutoModAction(1, AutoModActionMetadata(customMessage = "x".repeat(151))).validate(1) }
        assertInvalid { AutoModAction(4).validate(1) }
        // Java regex does not accept every Rust pattern; validation intentionally checks only documented lengths.
        keyword.copy(triggerMetadata = AutoModTriggerMetadata(regexPatterns = listOf("(?P<word>abc)"))).validate()
    }

    private fun assertInvalid(block: () -> Unit) { assertTrue(runCatching(block).exceptionOrNull() is IllegalArgumentException) }
    private fun verifyRequest(method: String, path: String): com.google.gson.JsonObject {
        val request = server.takeRequest()
        assertEquals(method, request.method)
        assertEquals(path, request.path)
        assertFalse(request.getHeader("X-Super-Properties").isNullOrBlank())
        assertFalse(request.getHeader("X-Discord-Timezone").isNullOrBlank())
        val body = request.body.readUtf8()
        return if (body.isEmpty()) com.google.gson.JsonObject() else JsonParser.parseString(body).asJsonObject
    }
}
