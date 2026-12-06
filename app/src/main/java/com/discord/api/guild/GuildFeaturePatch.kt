package com.discord.api.guild

import com.discord.restapi.RestAPIParams
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonSerializationContext
import com.google.gson.JsonSerializer
import com.google.gson.annotations.JsonAdapter
import java.lang.reflect.Type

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

class GuildFeaturePatchAdapter : JsonSerializer<GuildFeaturePatch> {
    override fun serialize(value: GuildFeaturePatch, type: Type, context: JsonSerializationContext): JsonElement {
        // Existing typed DTOs continue to own all guild field and explicit-null serialization.
        val body = value.settings?.let { context.serialize(it).asJsonObject }
            ?: value.disableCommunity?.let { context.serialize(it).asJsonObject } ?: JsonObject()
        body.add("features", context.serialize(value.features))
        return body
    }
}
