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
        val catalog = RestAPI.api.userBadgesGet(42, "fixture-badge-auth").toBlocking().first()
        val detail = RestAPI.api.userBadgeGet(42, 18, "fixture-badge-auth").toBlocking().first()
        RestAPI.api.userBadgeSettingsUpdate("fixture-badge-auth", BadgeVisibilitySettings(listOf(18, 20))).toBlocking().first()
        assertEquals(18, catalog.badges!!.single().badgeId)
        assertEquals(5, detail.displayTier!!.rarity)
        assertEquals("A milestone", detail.displayTier!!.milestoneText)
        assertEquals(1.0, detail.progress!!.single().current, 0.0)
        assertEquals("https://cdn.example.invalid/badge.png", detail.imageUrl)
        for ((method, path) in listOf("GET" to "/api/v9/users/42/badges", "GET" to "/api/v9/users/42/badges/18", "PATCH" to "/api/v9/users/@me/badges/settings")) {
            val request = server.takeRequest()
            assertEquals(method, request.method)
            assertEquals(path, request.path)
            assertEquals("fixture-badge-auth", request.getHeader("Authorization"))
            assertNotNull(request.getHeader("X-Super-Properties"))
            if (method == "PATCH") assertEquals("{\"hidden_badges\":[18,20]}", request.body.readUtf8())
        }
    }

    @Test fun `unhiding the last badge sends an empty list without resetting display order`() {
        RestAPI.install(RestAPIBuilder(server.url("/api/").toString(), CookieJar.NO_COOKIES), emptyList())
        server.enqueue(MockResponse().setResponseCode(204))
        RestAPI.api.userBadgeSettingsUpdate("fixture-badge-auth", BadgeVisibilitySettings(emptyList())).toBlocking().first()
        assertEquals("{\"hidden_badges\":[]}", server.takeRequest().body.readUtf8())
    }
}
