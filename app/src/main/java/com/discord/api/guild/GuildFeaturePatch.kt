package com.discord.api.guild

import com.discord.restapi.RestAPIParams
import com.google.gson.JsonObject
import com.google.gson.annotations.JsonAdapter

/** A narrow GET projection used to retain feature names unknown to the recovered GuildFeature enum. */
data class GuildFeatureSnapshot(val features: List<String>?)

@JsonAdapter(GuildFeaturePatchAdapter::class)
data class GuildFeaturePatch(
    val features: List<String>,
    val settings: RestAPIParams.UpdateGuild? = null,
    val disableCommunity: RestAPIParams.DisableCommunity? = null,
) {
    init { require(settings == null || disableCommunity == null) }
}

class GuildFeaturePatchAdapter : com.google.gson.TypeAdapterFactory {
    override fun <T> create(gson: com.google.gson.Gson, type: com.google.gson.reflect.TypeToken<T>): com.google.gson.TypeAdapter<T>? {
        if (type.rawType != GuildFeaturePatch::class.java) return null
        val delegate = gson.getDelegateAdapter(this, type)
        return object : com.google.gson.TypeAdapter<T>() {
            override fun read(reader: com.google.gson.stream.JsonReader): T = delegate.read(reader)
            override fun write(writer: com.google.gson.stream.JsonWriter, input: T?) {
                if (input == null) { writer.nullValue(); return }
                val value = input as GuildFeaturePatch
                // Typed DTOs omit untouched fields; explicit nulls must survive the second tree write.
                val body = value.settings?.let { gson.toJsonTree(it).asJsonObject }
                    ?: value.disableCommunity?.let { gson.toJsonTree(it).asJsonObject } ?: JsonObject()
                body.add("features", gson.toJsonTree(value.features))
                val previous = writer.serializeNulls
                writer.serializeNulls = true
                try { com.google.gson.internal.Streams.write(body, writer) } finally { writer.serializeNulls = previous }
            }
        }.nullSafe()
    }
}
