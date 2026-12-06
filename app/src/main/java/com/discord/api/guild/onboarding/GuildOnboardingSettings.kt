package com.discord.api.guild.onboarding

import com.discord.api.guild.GuildOnboardingEmoji
import com.google.gson.Gson
import com.google.gson.TypeAdapter
import com.google.gson.TypeAdapterFactory
import com.google.gson.JsonParser
import com.google.gson.internal.Streams
import com.google.gson.reflect.TypeToken
import com.google.gson.stream.JsonReader
import com.google.gson.stream.JsonWriter
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.annotations.JsonAdapter

/** Administrative state is independent of the protected member-facing onboarding store/models. */
data class GuildOnboardingSettings(
    val guildId: Long,
    val prompts: List<OnboardingQuestion>,
    val defaultChannelIds: List<Long>,
    val enabled: Boolean,
    val mode: Int,
    val belowRequirements: Boolean? = null,
) {
    fun updateFrom(original: GuildOnboardingSettings) = GuildOnboardingSettingsUpdate(
        prompts.takeIf { it != original.prompts }, defaultChannelIds.takeIf { it != original.defaultChannelIds },
        enabled.takeIf { it != original.enabled }, mode.takeIf { it != original.mode },
    )
}

data class GuildOnboardingSettingsUpdate(
    val prompts: List<OnboardingQuestion>? = null,
    val defaultChannelIds: List<Long>? = null,
    val enabled: Boolean? = null,
    val mode: Int? = null,
)

@JsonAdapter(OnboardingQuestionAdapter::class)
data class OnboardingQuestion(
    val id: Long,
    val title: String,
    val options: List<OnboardingAnswer> = emptyList(),
    val singleSelect: Boolean = false,
    val required: Boolean = false,
    val inOnboarding: Boolean = true,
    val type: Int = 0,
    val extra: Map<String, JsonElement> = emptyMap(),
) {
    fun validate() {
        require(type in 0..1) { "This question type requires a newer editor" }
        require(title.isNotBlank()) { "Enter a question" }
        require(options.isNotEmpty()) { "Add at least one answer" }
        require(options.map { it.id }.distinct().size == options.size)
        options.forEach { it.validate() }
    }
}

@JsonAdapter(OnboardingAnswerAdapter::class)
data class OnboardingAnswer(
    val id: Long,
    val title: String,
    val description: String? = null,
    val channelIds: List<Long> = emptyList(),
    val roleIds: List<Long> = emptyList(),
    val emoji: GuildOnboardingEmoji? = null,
    val extra: Map<String, JsonElement> = emptyMap(),
) {
    fun validate() { require(title.isNotBlank()) { "Enter answer text" } }
}

class OnboardingQuestionAdapter : TypeAdapterFactory {
    override fun <T> create(gson: Gson, type: TypeToken<T>): TypeAdapter<T>? {
        if (type.rawType != OnboardingQuestion::class.java) return null
        @Suppress("UNCHECKED_CAST")
        return preservingNulls({ json -> decode(json, gson) }, { value -> encode(value, gson) }) as TypeAdapter<T>
    }
    private data class Wire(val id: Long, val title: String?, val options: List<OnboardingAnswer>?,
        val singleSelect: Boolean, val required: Boolean, val inOnboarding: Boolean, val type: Int)
    private fun decode(json: JsonElement, gson: Gson): OnboardingQuestion {
        val wire = gson.fromJson(json, Wire::class.java)
        return OnboardingQuestion(wire.id, wire.title.orEmpty(), wire.options.orEmpty(), wire.singleSelect,
            wire.required, wire.inOnboarding, wire.type, json.asJsonObject.extra(KNOWN))
    }
    private fun encode(value: OnboardingQuestion, gson: Gson) = JsonObject().apply {
        value.extra.forEach { (key, element) -> add(key, element.deepCopy()) }
        addProperty("id", value.id.toString()); addProperty("title", value.title)
        add("options", gson.toJsonTree(value.options))
        addProperty("single_select", value.singleSelect); addProperty("required", value.required)
        addProperty("in_onboarding", value.inOnboarding); addProperty("type", value.type)
    }
    companion object { private val KNOWN = setOf("id", "title", "options", "single_select", "required", "in_onboarding", "type") }
}

class OnboardingAnswerAdapter : TypeAdapterFactory {
    override fun <T> create(gson: Gson, type: TypeToken<T>): TypeAdapter<T>? {
        if (type.rawType != OnboardingAnswer::class.java) return null
        @Suppress("UNCHECKED_CAST")
        return preservingNulls({ json -> decode(json, gson) }, { value -> encode(value, gson) }) as TypeAdapter<T>
    }
    private data class Wire(val id: Long, val title: String?, val description: String?, val channelIds: List<Long>?,
        val roleIds: List<Long>?, val emoji: GuildOnboardingEmoji?, val emojiId: Long?, val emojiName: String?, val emojiAnimated: Boolean)
    private fun decode(json: JsonElement, gson: Gson): OnboardingAnswer {
        val wire = gson.fromJson(json, Wire::class.java)
        val emoji = wire.emoji ?: if (wire.emojiId != null || wire.emojiName != null)
            GuildOnboardingEmoji(wire.emojiId, wire.emojiName, wire.emojiAnimated) else null
        return OnboardingAnswer(wire.id, wire.title.orEmpty(), wire.description, wire.channelIds.orEmpty(),
            wire.roleIds.orEmpty(), emoji, json.asJsonObject.extra(KNOWN))
    }
    private fun encode(value: OnboardingAnswer, gson: Gson) = JsonObject().apply {
        value.extra.forEach { (key, element) -> add(key, element.deepCopy()) }
        addProperty("id", value.id.toString()); addProperty("title", value.title)
        addProperty("description", value.description)
        add("channel_ids", gson.toJsonTree(value.channelIds)); add("role_ids", gson.toJsonTree(value.roleIds))
        // Discord's write contract uses flat emoji fields, unlike the GET representation.
        addProperty("emoji_id", value.emoji?.id?.toString())
        addProperty("emoji_name", value.emoji?.name)
        addProperty("emoji_animated", value.emoji?.animated ?: false)
    }
    companion object { private val KNOWN = setOf("id", "title", "description", "channel_ids", "role_ids", "emoji", "emoji_id", "emoji_name", "emoji_animated") }
}

private fun JsonObject.extra(known: Set<String>) = entrySet().filter { it.key !in known }.associate { it.key to it.value.deepCopy() }

private fun <T : Any> preservingNulls(decode: (JsonElement) -> T, encode: (T) -> JsonElement): TypeAdapter<T> =
    object : TypeAdapter<T>() {
        override fun read(reader: JsonReader): T = decode(JsonParser.parseReader(reader))
        override fun write(writer: JsonWriter, value: T?) {
            if (value == null) { writer.nullValue(); return }
            val previous = writer.serializeNulls
            writer.serializeNulls = true
            try { Streams.write(encode(value), writer) } finally { writer.serializeNulls = previous }
        }
    }.nullSafe()
