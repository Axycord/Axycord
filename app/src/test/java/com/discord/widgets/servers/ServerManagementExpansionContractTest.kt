package com.discord.widgets.servers

import com.discord.api.guild.access.*
import com.discord.api.role.GuildRoleSettingsUpdate
import com.discord.api.role.GuildRoleColorsUpdate
import com.discord.api.channel.VoiceChannelUpdate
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

class ServerManagementExpansionContractTest {
    private val server = MockWebServer()
    @After fun cleanup() { RestAPI.reset(); server.shutdown() }
    private fun install() = RestAPI.install(RestAPIBuilder(server.url("/api/").toString(), CookieJar.NO_COOKIES), emptyList())

    @Test fun `role icon removal and automatic region use explicit nulls and sparse bodies`() {
        install()
        server.enqueue(MockResponse().setResponseCode(204))
        RestAPI.api.updateRoleFields(101, 201, GuildRoleSettingsUpdate(icon = NullSerializable.Null(), unicodeEmoji = NullSerializable.Null())).toBlocking().lastOrDefault(null)
        val role = server.takeRequest()
        assertEquals("PATCH", role.method)
        assertEquals("/api/v9/guilds/101/roles/201", role.path)
        assertFalse(role.getHeader("X-Super-Properties").isNullOrBlank())
        val fields = JsonParser.parseString(role.body.readUtf8()).asJsonObject
        assertEquals(setOf("icon", "unicode_emoji"), fields.keySet())
        assertTrue(fields["icon"].isJsonNull)
        server.enqueue(MockResponse().setBody("""{"id":"301","guild_id":"101","type":2}"""))
        RestAPI.api.editVoiceChannelFields(301, VoiceChannelUpdate(rtcRegion = NullSerializable.Null(), rateLimitPerUser = 15)).toBlocking().single()
        val voice = server.takeRequest()
        val body = JsonParser.parseString(voice.body.readUtf8()).asJsonObject
        assertEquals(setOf("rtc_region", "rate_limit_per_user"), body.keySet())
        assertTrue(body["rtc_region"].isJsonNull)
        assertEquals(15, body["rate_limit_per_user"].asInt)
        assertFalse(voice.getHeader("X-Discord-Timezone").isNullOrBlank())
    }
    @Test fun `admin screening preserves future metadata and excludes applicant responses`() {
        install()
        val fixture = """{"version":"2026-12-07","form_fields":[{"field_type":"TERMS","label":"Rules","required":true,"values":["Be kind"],"description":"Before","automations":["retain"],"response":true,"future_field":{"revision":2}}]}"""
        server.enqueue(MockResponse().setBody(fixture))
        val form = requireNotNull(RestAPI.api.getGuildVerificationAdmin(101).toBlocking().single().body())
        server.takeRequest()
        server.enqueue(MockResponse().setBody(fixture))
        RestAPI.api.updateGuildVerificationAdmin(101, GuildVerificationUpdate(formFields = form.formFields.map { it.copy(description = null) })).toBlocking().single()
        val request = server.takeRequest()
        assertEquals("PATCH", request.method)
        assertFalse(request.getHeader("X-Super-Properties").isNullOrBlank())
        val json = JsonParser.parseString(request.body.readUtf8()).asJsonObject
        assertEquals(setOf("form_fields"), json.keySet())
        val field = json.getAsJsonArray("form_fields")[0].asJsonObject
        assertFalse(field.has("response"))
        assertTrue(field["description"].isJsonNull)
        assertEquals(2, field.getAsJsonObject("future_field")["revision"].asInt)
        assertEquals("retain", field.getAsJsonArray("automations")[0].asString)
    }
    @Test fun `application decisions address request ids and validate rejection reasons`() {
        install()
        server.enqueue(MockResponse().setBody("""{"join_request_id":"501","guild_id":"101","user_id":"601","application_status":"REJECTED"}"""))
        val response = RestAPI.api.decideGuildApplication(101, 501, GuildApplicationDecision("REJECTED", "Try later")).toBlocking().single()
        assertEquals(501L, response.joinRequestId)
        val request = server.takeRequest()
        assertEquals("/api/v9/guilds/101/requests/501", request.path)
        assertFalse(request.getHeader("X-Super-Properties").isNullOrBlank())
        assertTrue(runCatching { GuildApplicationDecision("STARTED") }.isFailure)
        assertTrue(runCatching { GuildApplicationDecision("REJECTED", "x".repeat(161)) }.isFailure)
    }
    @Test fun `screening limits and discovery eligibility never infer missing server states`() {
        assertTrue(AccessField("TERMS", "Rules", values = listOf("Rule")).valid())
        assertFalse(AccessField("TERMS", "Rules", values = emptyList()).valid())
        assertFalse(AccessField("MULTIPLE_CHOICE", "Choose", choices = List(9) { "Choice" }).valid())
        assertFalse(AccessField("FUTURE", "Unknown").valid())
    }
    @Test fun `permission rebasing preserves unrelated fresh and future bits without toggling twice`() {
        val future = 1L shl 60
        val previous = 1L or 4L
        val fresh = previous or 16L or future
        val change = GuildRoleSettingsUpdate(permissions = previous and 4L.inv())
        assertEquals(1L or 16L or future, change.rebasePermissions(previous, fresh).permissions)
        assertEquals(1L or 16L or future, change.rebasePermissions(previous, fresh and 4L.inv()).permissions)
    }
    @Test fun `switching enhanced styles clears stale secondary and tertiary colors`() {
        install()
        server.enqueue(MockResponse().setResponseCode(204))
        RestAPI.api.updateRoleFields(101, 201, GuildRoleSettingsUpdate(colors = GuildRoleColorsUpdate(0x123456, null, null))).toBlocking().lastOrDefault(null)
        val body = JsonParser.parseString(server.takeRequest().body.readUtf8()).asJsonObject.getAsJsonObject("colors")
        assertEquals(0x123456, body["primary_color"].asInt)
        assertTrue(body["secondary_color"].isJsonNull)
        assertTrue(body["tertiary_color"].isJsonNull)
    }
    @Test fun `access discovery review and interview reads retain default client metadata`() {
        install()
        fun request(method: String, path: String, response: String, call: () -> Any?) {
            server.enqueue(MockResponse().setBody(response)); call()
            val request = server.takeRequest()
            assertEquals(method, request.method); assertEquals("/api/v9$path", request.path)
            assertFalse(request.getHeader("X-Super-Properties").isNullOrBlank())
            assertFalse(request.getHeader("X-Discord-Timezone").isNullOrBlank())
        }
        request("GET", "/guilds/101", """{"features":[]}""") { RestAPI.api.getGuildAccessSnapshot(101).toBlocking().single() }
        request("PATCH", "/guilds/101", """{"features":[]}""") { RestAPI.api.updateGuildAccess(101, GuildAccessUpdate(3)).toBlocking().single() }
        request("GET", "/guilds/101/discovery-requirements", """{"sufficient":false}""") { RestAPI.api.getGuildDiscoveryRequirements(101).toBlocking().single() }
        request("GET", "/guilds/101/requests?status=SUBMITTED&limit=50", """{"guild_join_requests":[],"total":0}""") { RestAPI.api.getGuildApplications(101).toBlocking().single() }
        request("POST", "/join-requests/501/interview", """{"id":"501","type":3}""") { RestAPI.api.interviewGuildApplication(501).toBlocking().single() }
        request("GET", "/guilds/101/roles", "[]") { RestAPI.api.getGuildRolesForManagement(101).toBlocking().single() }
    }
}
