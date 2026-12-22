package com.discord.restapi

import com.discord.api.user.TypingIndicatorEmoji
import com.discord.api.user.TypingIndicatorStyle
import com.discord.api.user.PatchUserBody
import com.discord.api.user.User
import com.discord.nullserializable.NullSerializable
import com.discord.models.user.CoreUser
import com.discord.models.user.MeUser
import com.discord.widgets.settings.TypingIndicatorEditor
import com.google.gson.JsonParser
import okhttp3.CookieJar
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.*
import org.junit.Test

class TypingIndicatorContractTest {
    private val server = MockWebServer()
    private val api by lazy {
        RestAPIBuilder(server.url("/api/").toString(), CookieJar.NO_COOKIES)
            .build(RestAPIInterface::class.java, interceptors = listOf(ClientMetadataInterceptor))
    }

    @After fun stopServer() = server.shutdown()

    @Test fun sendsSparseUserPatchWithVerifiedFieldsAndExplicitAuthorization() {
        val style = TypingIndicatorStyle(listOf(
            TypingIndicatorEmoji(unicodeEmoji = "⭐"),
            TypingIndicatorEmoji(customEmojiId = "123456789", animated = true),
            TypingIndicatorEmoji(unicodeEmoji = "✨"),
        ), 3, 6)
        server.enqueue(MockResponse().setBody("""{"id":"1","username":"fixture","typing_indicator_style":{"emojis":[{"unicode_emoji":"⭐"},{"custom_emoji_id":"123456789","animated":true},{"unicode_emoji":"✨"}],"animation":3,"typing_suggestion":6}}"""))
        val response = api.patchTypingIndicator("fixture-auth", TypingIndicatorEditor.patch(style)).execute()
        assertEquals(style, response.body()!!.typingIndicatorStyle!!.value)
        val sent = server.takeRequest()
        assertEquals("PATCH", sent.method)
        assertEquals("/api/v9/users/@me", sent.path)
        assertEquals("fixture-auth", sent.getHeader("Authorization"))
        assertFalse(sent.getHeader("X-Super-Properties").isNullOrBlank())
        val body = JsonParser.parseString(sent.body.readUtf8()).asJsonObject
        assertEquals(setOf("typing_indicator_style"), body.keySet())
        val wire = body.getAsJsonObject("typing_indicator_style")
        assertEquals(3, wire["animation"].asInt)
        assertEquals(6, wire["typing_suggestion"].asInt)
        assertEquals("123456789", wire["emojis"].asJsonArray[1].asJsonObject["custom_emoji_id"].asString)
        assertFalse(wire["emojis"].asJsonArray[1].asJsonObject.has("animated"))
    }

    @Test fun resetOnlyClearsTypingIndicatorAndReadUsesSameAccountRoute() {
        server.enqueue(MockResponse().setBody("""{"id":"1","username":"fixture","typing_indicator_style":null}"""))
        val reset = api.patchTypingIndicator("fixture-auth", TypingIndicatorEditor.patch(TypingIndicatorStyle.DEFAULT)).execute()
        assertTrue(reset.body()!!.typingIndicatorStyle is NullSerializable.Null)
        assertEquals("""{"typing_indicator_style":null}""", server.takeRequest().body.readUtf8())
        server.enqueue(MockResponse().setBody("""{"id":"1","username":"fixture"}"""))
        assertEquals(1L, api.getTypingIndicatorAccount("fixture-auth").execute().body()!!.id)
        val sent = server.takeRequest()
        assertEquals("GET", sent.method)
        assertEquals("/api/v9/users/@me", sent.path)
        assertEquals("fixture-auth", sent.getHeader("Authorization"))
    }

    @Test fun userModelsKeepOmittedStylesAndRespectExplicitClears() {
        val style = TypingIndicatorStyle(typingSuggestion = 4)
        val user = User(42, "fixture", typingIndicatorStyle = NullSerializable.Value(style))
        assertEquals(style, MeUser(user).typingIndicatorStyle)
        val original = CoreUser(user)
        assertEquals(style, CoreUser.merge(original, User(42, "fixture")).typingIndicatorStyle)
        assertNull(CoreUser.merge(original, User(42, "fixture",
            typingIndicatorStyle = NullSerializable.Null())).typingIndicatorStyle)
    }
}
