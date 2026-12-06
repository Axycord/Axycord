package com.discord.widgets.servers

import com.discord.api.guild.onboarding.OnboardingAnswer
import com.discord.api.guild.onboarding.OnboardingQuestion
import com.discord.restapi.RestAPIBuilder
import com.discord.utilities.rest.RestAPI
import com.google.gson.JsonParser
import okhttp3.CookieJar
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.*
import org.junit.Test

class GuildOnboardingSettingsContractTest {
    private val server = MockWebServer()
    private val fixture = """{"guild_id":"101","enabled":false,"mode":1,"default_channel_ids":["201"],"prompts":[{"id":"301","title":"Question","type":0,"single_select":false,"required":true,"in_onboarding":true,"future_question":true,"options":[{"id":"401","title":"Answer","description":"Description","channel_ids":["201"],"role_ids":["501"],"emoji":{"id":null,"name":"🎵","animated":false},"future_answer":{"revision":2}}]}]}"""
    @After fun cleanup() { RestAPI.reset(); server.shutdown() }

    @Test fun `administrative writes preserve future metadata and use flat emoji fields`() {
        RestAPI.install(RestAPIBuilder(server.url("/api/").toString(), CookieJar.NO_COOKIES), emptyList())
        server.enqueue(MockResponse().setBody(fixture))
        val original = RestAPI.api.getGuildOnboardingSettings(101).toBlocking().single()
        val get = server.takeRequest()
        assertEquals("GET", get.method)
        assertEquals("/api/v9/guilds/101/onboarding", get.path)
        assertFalse(get.getHeader("X-Super-Properties").isNullOrBlank())
        val draft = original.copy(prompts = original.prompts.map { question -> question.copy(title = "Edited",
            options = question.options.map { it.copy(emoji = null, description = null) }) })
        server.enqueue(MockResponse().setBody(fixture))
        RestAPI.api.updateGuildOnboardingSettings(101, draft.updateFrom(original)).toBlocking().single()
        val request = server.takeRequest()
        assertEquals("PUT", request.method)
        assertEquals("/api/v9/guilds/101/onboarding", request.path)
        assertFalse(request.getHeader("X-Discord-Timezone").isNullOrBlank())
        val body = JsonParser.parseString(request.body.readUtf8()).asJsonObject
        assertEquals(setOf("prompts"), body.keySet())
        val question = body.getAsJsonArray("prompts")[0].asJsonObject
        assertTrue(question["future_question"].asBoolean)
        val answer = question.getAsJsonArray("options")[0].asJsonObject
        assertFalse(answer.has("emoji"))
        assertTrue(answer["emoji_id"].isJsonNull)
        assertTrue(answer["emoji_name"].isJsonNull)
        assertTrue(answer["description"].isJsonNull)
        assertEquals(2, answer.getAsJsonObject("future_answer")["revision"].asInt)
    }
    @Test fun `question validation supports both known layouts without fabricating answers`() {
        OnboardingQuestion(1, "Question", listOf(OnboardingAnswer(2, "Answer")), type = 0).validate()
        OnboardingQuestion(1, "Question", listOf(OnboardingAnswer(2, "Answer")), type = 1).validate()
        assertTrue(runCatching { OnboardingQuestion(1, "Question").validate() }.isFailure)
        assertTrue(runCatching { OnboardingQuestion(1, "Question", listOf(OnboardingAnswer(2, "Answer")), type = 99).validate() }.isFailure)
    }
}
