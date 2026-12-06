package com.discord.api.guild.guide

import com.discord.api.guild.GuildOnboardingEmoji
import com.google.gson.Gson
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.google.gson.TypeAdapter
import com.google.gson.TypeAdapterFactory
import com.google.gson.internal.Streams
import com.google.gson.reflect.TypeToken
import com.google.gson.stream.JsonReader
import com.google.gson.stream.JsonWriter

/** Preserve unknown server metadata and explicit emoji removal without resending icon hashes as image data. */
class GuideNodeAdapter : TypeAdapterFactory {
    private data class Wire(val channelId: Long, val actionType: Int, val title: String?, val description: String?,
        val emoji: GuildOnboardingEmoji?, val icon: String?)
    private data class WelcomeWire(val authorIds: List<Long>?, val message: String?)
    override fun <T> create(gson: Gson, type: TypeToken<T>): TypeAdapter<T>? {
        val adapter: TypeAdapter<*> = when (type.rawType) {
            GuideWelcomeMessage::class.java -> codec({ json ->
                val wire = gson.fromJson(json, WelcomeWire::class.java)
                GuideWelcomeMessage(wire.authorIds.orEmpty(), wire.message.orEmpty(), extra(json, setOf("author_ids", "message")))
            }, { value: GuideWelcomeMessage -> objectWith(value.extra).apply {
                add("author_ids", gson.toJsonTree(value.authorIds)); addProperty("message", value.message)
            } })
            GuideTask::class.java -> codec({ json ->
                val wire = gson.fromJson(json, Wire::class.java)
                GuideTask(wire.channelId, wire.actionType, wire.title.orEmpty(), wire.description.orEmpty(), wire.emoji, wire.icon, extra(json, NODE_FIELDS))
            }, { value: GuideTask -> node(gson, value.channelId, value.title, value.description, value.emoji, value.extra,
                value.actionType).apply { addProperty("icon", value.icon) } })
            GuideResource::class.java -> codec({ json ->
                val wire = gson.fromJson(json, Wire::class.java)
                GuideResource(wire.channelId, wire.title.orEmpty(), wire.description, wire.emoji, wire.icon, extra(json, NODE_FIELDS))
            }, { value: GuideResource -> node(gson, value.channelId, value.title, value.description.orEmpty(), value.emoji, value.extra)
                .apply { addProperty("icon", value.icon) } })
            GuideTaskSettings::class.java -> codec({ json ->
                val wire = gson.fromJson(json, Wire::class.java)
                GuideTaskSettings(wire.channelId, wire.actionType, wire.title.orEmpty(), wire.description.orEmpty(), wire.emoji, extra(json, NODE_FIELDS))
            }, { value: GuideTaskSettings -> node(gson, value.channelId, value.title, value.description, value.emoji, value.extra, value.actionType) })
            GuideResourceSettings::class.java -> codec({ json ->
                val wire = gson.fromJson(json, Wire::class.java)
                GuideResourceSettings(wire.channelId, wire.title.orEmpty(), wire.description.orEmpty(), wire.emoji, extra(json, NODE_FIELDS))
            }, { value: GuideResourceSettings -> node(gson, value.channelId, value.title, value.description, value.emoji, value.extra) })
            else -> return null
        }
        @Suppress("UNCHECKED_CAST") return adapter as TypeAdapter<T>
    }
    private fun node(gson: Gson, id: Long, title: String, description: String, emoji: GuildOnboardingEmoji?,
        extra: Map<String, JsonElement>, action: Int? = null) = objectWith(extra).apply {
        addProperty("channel_id", id.toString()); addProperty("title", title); addProperty("description", description)
        add("emoji", gson.toJsonTree(emoji)); action?.let { addProperty("action_type", it) }
    }
    private fun extra(json: JsonElement, known: Set<String>) = json.asJsonObject.entrySet().filter { it.key !in known }.associate { it.key to it.value.deepCopy() }
    private fun objectWith(extra: Map<String, JsonElement>) = JsonObject().apply { extra.forEach { (key, value) -> add(key, value.deepCopy()) } }
    private fun <T : Any> codec(decode: (JsonElement) -> T, encode: (T) -> JsonElement): TypeAdapter<T> = object : TypeAdapter<T>() {
        override fun read(reader: JsonReader): T = decode(JsonParser.parseReader(reader))
        override fun write(writer: JsonWriter, value: T?) {
            if (value == null) { writer.nullValue(); return }
            val previous = writer.serializeNulls
            writer.serializeNulls = true
            try { Streams.write(encode(value), writer) } finally { writer.serializeNulls = previous }
        }
    }.nullSafe()
    companion object { private val NODE_FIELDS = setOf("channel_id", "action_type", "title", "description", "emoji", "icon") }
}
