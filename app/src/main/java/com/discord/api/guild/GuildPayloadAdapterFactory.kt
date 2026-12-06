package com.discord.api.guild

import com.google.gson.Gson
import com.google.gson.JsonParser
import com.google.gson.TypeAdapter
import com.google.gson.TypeAdapterFactory
import com.google.gson.internal.Streams
import com.google.gson.reflect.TypeToken
import com.google.gson.stream.JsonReader
import com.google.gson.stream.JsonWriter

/** An omitted field in a partial GUILD_UPDATE must differ from a requested JSON null removal. */
class GuildPayloadAdapterFactory : TypeAdapterFactory {
    override fun <T> create(gson: Gson, type: TypeToken<T>): TypeAdapter<T>? {
        if (type.rawType != Guild::class.java) return null
        val delegate = gson.getDelegateAdapter(this, type)
        return object : TypeAdapter<T>() {
            override fun read(reader: JsonReader): T? {
                val tree = JsonParser.parseReader(reader)
                val guild = delegate.fromJsonTree(tree)
                (guild as? Guild)?.receivedFields = tree.asJsonObject.keySet().toSet()
                return guild
            }
            override fun write(writer: JsonWriter, value: T?) {
                if (value == null) { writer.nullValue(); return }
                val tree = delegate.toJsonTree(value).asJsonObject
                // The Gateway Gson deliberately includes transient protocol fields, but this bookkeeping is local.
                tree.remove("received_fields"); tree.remove("receivedFields")
                Streams.write(tree, writer)
            }
        }.nullSafe()
    }
}
