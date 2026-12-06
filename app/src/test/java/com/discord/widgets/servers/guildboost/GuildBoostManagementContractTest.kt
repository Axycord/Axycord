package com.discord.widgets.servers.guildboost

import com.discord.restapi.RestAPIBuilder
import com.discord.utilities.rest.RestAPI
import okhttp3.CookieJar
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.*
import org.junit.Test

class GuildBoostManagementContractTest {
    private val server = MockWebServer()
    @After fun cleanup() { RestAPI.reset(); server.shutdown() }
    @Test fun `catalogue allocation and activity use verified routes and default client metadata`() {
        RestAPI.install(RestAPIBuilder(server.url("/api/").toString(), CookieJar.NO_COOKIES), emptyList())
        fun request(method: String, path: String, body: String, call: () -> Any?) {
            server.enqueue(if (body.isEmpty()) MockResponse().setResponseCode(204) else MockResponse().setBody(body))
            call()
            val request = server.takeRequest()
            assertEquals(method, request.method); assertEquals("/api/v9$path", request.path)
            assertFalse(request.getHeader("X-Super-Properties").isNullOrBlank())
            assertFalse(request.getHeader("X-Discord-Timezone").isNullOrBlank())
        }
        request("GET", "/store/published-listings/skus?guild_id=101&application_id=1340102344645283891", "[]") { RestAPI.api.getGuildBoostCatalogue(101).toBlocking().single() }
        request("GET", "/guilds/101/powerups?include_ends_at=true", "[]") { RestAPI.api.getGuildBoostEntitlements(101).toBlocking().single() }
        request("GET", "/guilds/101", """{"premium_tier":0,"premium_subscription_count":0,"features":[]}""") { RestAPI.api.getGuildBoostManagementSnapshot(101).toBlocking().single() }
        request("GET", "/guilds/101/premium/subscriptions?include_ended=true", "[]") { RestAPI.api.getServerBoostSubscriptions(101).toBlocking().single() }
        request("POST", "/guilds/101/skus/201", "") { RestAPI.api.activateGuildBoostPerk(101, 201).toBlocking().lastOrDefault(null) }
        request("DELETE", "/guilds/101/skus/201", "") { RestAPI.api.deactivateGuildBoostPerk(101, 201).toBlocking().lastOrDefault(null) }
    }
}
