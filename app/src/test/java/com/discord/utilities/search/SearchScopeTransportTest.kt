package com.discord.utilities.search

import com.discord.restapi.RestAPIBuilder
import com.discord.utilities.analytics.AnalyticSuperProperties
import com.discord.utilities.rest.RestAPI
import com.discord.utilities.search.network.SearchFetcher
import com.discord.utilities.search.network.SearchQuery
import com.google.gson.JsonParser
import java.util.concurrent.TimeUnit
import okhttp3.CookieJar
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.*
import org.junit.Test

class SearchScopeTransportTest {
    private val server = MockWebServer()

    @After fun tearDown() { RestAPI.reset(); server.shutdown() }

    @Test fun `scope selects the DM endpoint without becoming a server query parameter`() {
        RestAPI.install(RestAPIBuilder(server.url("/api/").toString(), CookieJar.NO_COOKIES), emptyList())
        for (all in listOf(false, true)) {
            server.enqueue(MockResponse().setBody(if (all)
                """{"tabs":{"messages":{"messages":[],"total_results":0}}}"""
            else """{"messages":[],"total_results":0}"""))
            val query = SearchQuery(mapOf(
                SearchQuery.PARAM_CONTENT to listOf("hello"),
                SearchQuery.PARAM_SCOPE to listOf(if (all) SearchQuery.SCOPE_ALL else SearchQuery.SCOPE_CURRENT),
            ), false)
            val result = SearchFetcher().makeQuery(SearchTarget(SearchTarget.Type.CHANNEL, 17L), null, query)
                .toBlocking().first()
            assertEquals(0, result.totalResults)
            val request = checkNotNull(server.takeRequest(5, TimeUnit.SECONDS))
            assertEquals(AnalyticSuperProperties.USER_AGENT, request.getHeader("User-Agent"))
            assertEquals(AnalyticSuperProperties.superPropertiesStringBase64, request.getHeader("X-Super-Properties"))
            assertNotNull(request.getHeader("X-Discord-Timezone"))
            if (all) {
                assertEquals("POST", request.method)
                assertEquals("/api/v9/users/@me/messages/search/tabs", request.requestUrl!!.encodedPath)
                val body = JsonParser.parseString(request.body.readUtf8()).asJsonObject
                assertFalse(body.has("scope"))
                assertEquals("hello", body.getAsJsonObject("tabs").getAsJsonObject("messages")["content"].asString)
            } else {
                assertEquals("GET", request.method)
                assertEquals("/api/v9/channels/17/messages/search", request.requestUrl!!.encodedPath)
                assertEquals("hello", request.requestUrl!!.queryParameter("content"))
                assertNull(request.requestUrl!!.queryParameter("scope"))
            }
        }
    }
}
