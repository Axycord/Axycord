package com.discord.restapi

import com.discord.api.user.BadgeVisibilitySettings
import com.discord.utilities.rest.RestAPI
import okhttp3.CookieJar
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.*
import org.junit.Test

class BadgeDirectoryTransportTest {
    private val server = MockWebServer()

    @After fun cleanup() {
        RestAPIBuilder.clientCallback = { _, _ -> }
        RestAPI.reset()
        server.shutdown()
    }

    @Test fun `catalog detail and visibility use verified routes and the metadata transport`() {
        RestAPI.install(RestAPIBuilder(server.url("/api/").toString(), CookieJar.NO_COOKIES), emptyList())
        val badge = """{"badge_id":18,"name":"Account age","owned":true,"hidden":false,"current_tier":"year1","tiers":[{"key":"year1","milestone_text":"A milestone","rarity":5}],"simple_icon_raster_url":"https://cdn.example.invalid/badge.png","progress":[{"current":1,"threshold":2}]}"""
        server.enqueue(MockResponse().setHeader("Content-Type", "application/json").setBody("{\"badges\":[$badge]}"))
        server.enqueue(MockResponse().setHeader("Content-Type", "application/json").setBody(badge))
        server.enqueue(MockResponse().setResponseCode(204))
        val catalog = RestAPI.api.userBadgesGet("42", "fixture-badge-auth").toBlocking().first()
        val detail = RestAPI.api.userBadgeGet("42", 18, "fixture-badge-auth").toBlocking().first()
        RestAPI.api.userBadgeSettingsUpdate("fixture-badge-auth", BadgeVisibilitySettings(listOf(18, 20))).toBlocking().first()
        assertEquals(18, catalog.badges!!.single().badgeId)
        assertEquals(5, detail.displayTier!!.rarity)
        assertEquals("A milestone", detail.displayTier!!.milestoneText)
        assertEquals(1.0, detail.progress!!.single().current!!, 0.0)
        assertEquals("https://cdn.example.invalid/badge.png", detail.imageUrl)
        for ((method, path) in listOf("GET" to "/api/v9/users/42/badges", "GET" to "/api/v9/users/42/badges/18", "PATCH" to "/api/v9/users/@me/badges/settings")) {
            val request = server.takeRequest()
            assertEquals(method, request.method)
            assertEquals(path, request.path)
            assertEquals("fixture-badge-auth", request.getHeader("Authorization"))
            assertBadgeContext(request)
            if (method == "PATCH") assertEquals("{\"hidden_badges\":[18,20]}", request.body.readUtf8())
        }
    }

    @Test fun `owner collection and detail use me and order sends numeric ids`() {
        RestAPI.install(RestAPIBuilder(server.url("/api/").toString(), CookieJar.NO_COOKIES), emptyList())
        val badge = """{"badge_id":21,"name":"Game Variety","description":"Actual achievement","stats":[{"unit":"games","value":3}],"owned":true,"obtained_at":"2026-11-01T10:00:00Z","current_tier":"gold","tier_obtained_at":{"gold":"2026-11-29T10:00:00Z"},"tiers":[{"key":"gold","name":"Gold","description":"Actual tier","simple_icon_raster_url":"https://cdn.example.invalid/gold.png","requirements":[{"threshold":10}]}],"progress":[{"current":3,"progress_helper_text":"Games played"}]}"""
        server.enqueue(MockResponse().setHeader("Content-Type", "application/json").setBody("{\"badges\":[$badge]}"))
        server.enqueue(MockResponse().setHeader("Content-Type", "application/json").setBody(badge))
        server.enqueue(MockResponse().setResponseCode(204))
        RestAPI.api.userBadgesGet("@me", "fixture-badge-auth").toBlocking().first()
        val detail = RestAPI.api.userBadgeGet("@me", 21, "fixture-badge-auth").toBlocking().first()
        RestAPI.api.userBadgeSettingsUpdate("fixture-badge-auth", BadgeVisibilitySettings(emptyList(), listOf(21, 1, 18))).toBlocking().first()
        assertEquals("2026-11-29T10:00:00Z", detail.achievedAt)
        assertEquals("Actual achievement", detail.description)
        assertEquals("games", detail.stats!!.single().unit)
        assertEquals(3.0, detail.stats!!.single().value!!, 0.0)
        assertEquals("Games played", detail.progress!!.single().helperText)
        assertEquals(10.0, detail.displayTier!!.requirements!!.single().threshold!!, 0.0)
        assertEquals("https://cdn.example.invalid/gold.png", detail.imageUrl)
        for (path in listOf("/api/v9/users/@me/badges", "/api/v9/users/@me/badges/21", "/api/v9/users/@me/badges/settings")) {
            val request = server.takeRequest()
            assertEquals(path, request.path)
            assertEquals("fixture-badge-auth", request.getHeader("Authorization"))
            assertBadgeContext(request)
            if (request.method == "PATCH") assertEquals("{\"hidden_badges\":[],\"display_order\":[21,1,18]}", request.body.readUtf8())
        }
    }

    @Test fun `unknown badges and unavailable tier progress retain only provided metadata`() {
        RestAPI.install(RestAPIBuilder(server.url("/api/").toString(), CookieJar.NO_COOKIES), emptyList())
        server.enqueue(MockResponse().setHeader("Content-Type", "application/json").setBody("""{"badge_id":999,"owned":true,"current_tier":"future","simple_icon_raster_url":"https://cdn.example.invalid/future.png","tiers":[{"key":"old"}],"progress":[{"progress_helper_text":"Metadata only"}],"stats":[{"unit":"future_unit","value":0}]}"""))
        val detail = RestAPI.api.userBadgeGet("42", 999, "fixture-badge-auth").toBlocking().first()
        assertTrue(detail.owned)
        assertNull(detail.name)
        assertNull(detail.displayTier)
        assertNull(detail.achievedAt)
        assertNull(detail.progress!!.single().current)
        assertEquals(0.0, detail.stats!!.single().value!!, 0.0)
        assertEquals("https://cdn.example.invalid/future.png", detail.imageUrl)
    }

    @Test fun `ordinary user requests retain the native identity`() {
        RestAPI.install(RestAPIBuilder(server.url("/api/").toString(), CookieJar.NO_COOKIES), emptyList())
        server.enqueue(MockResponse().setHeader("Content-Type", "application/json").setBody("""{"id":"42","username":"fixture"}"""))
        RestAPI.api.userGet(42).toBlocking().first()
        val request = server.takeRequest()
        assertEquals(com.discord.utilities.analytics.AnalyticSuperProperties.USER_AGENT, request.getHeader("User-Agent"))
        val properties = com.google.gson.JsonParser.parseString(String(java.util.Base64.getDecoder().decode(request.getHeader("X-Super-Properties")))).asJsonObject
        assertEquals("Discord Android", properties.get("browser").asString)
    }

    @Test fun `profile reads negotiate current badge visibility and order`() {
        RestAPI.install(RestAPIBuilder(server.url("/api/").toString(), CookieJar.NO_COOKIES), emptyList())
        server.enqueue(MockResponse().setHeader("Content-Type", "application/json").setBody("""{"user":{"id":"42","username":"fixture"},"badges":[]}"""))
        RestAPI.api.userProfileGet(42).toBlocking().first()
        assertBadgeContext(server.takeRequest())
    }

    private fun assertBadgeContext(request: okhttp3.mockwebserver.RecordedRequest) {
        assertEquals(com.discord.utilities.analytics.AnalyticSuperProperties.USER_AGENT, request.getHeader("User-Agent"))
        assertNotNull(request.getHeader("X-Discord-Timezone"))
        val properties = com.google.gson.JsonParser.parseString(String(java.util.Base64.getDecoder().decode(request.getHeader("X-Super-Properties")))).asJsonObject
        assertEquals("Chrome", properties.get("browser").asString)
        assertEquals("stable", properties.get("release_channel").asString)
        assertEquals(681709, properties.get("client_build_number").asInt)
    }

    @Test fun `unhiding the last badge sends an empty list without resetting display order`() {
        RestAPI.install(RestAPIBuilder(server.url("/api/").toString(), CookieJar.NO_COOKIES), emptyList())
        server.enqueue(MockResponse().setResponseCode(204))
        RestAPI.api.userBadgeSettingsUpdate("fixture-badge-auth", BadgeVisibilitySettings(emptyList())).toBlocking().first()
        assertEquals("{\"hidden_badges\":[]}", server.takeRequest().body.readUtf8())
    }
}
