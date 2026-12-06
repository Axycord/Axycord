package com.discord.api.guild.access

import com.discord.api.user.User
import com.discord.nullserializable.NullSerializable
import com.google.gson.*
import com.google.gson.annotations.JsonAdapter
import com.google.gson.internal.Streams
import com.google.gson.reflect.TypeToken
import com.google.gson.stream.JsonReader
import com.google.gson.stream.JsonWriter

data class GuildAccessSnapshot(val features: List<String>?, val ownerConfiguredContentLevel: Int?, val nsfwLevel: Int?)
data class GuildAccessUpdate(val ownerConfiguredContentLevel: Int)
data class GuildVerification(val version: String? = null, val description: String? = null, val formFields: List<AccessField> = emptyList())
data class GuildVerificationUpdate(val enabled: Boolean? = null, val formFields: List<AccessField>? = null,
    val description: NullSerializable<String>? = null, val bulkAction: String? = null)
@JsonAdapter(AccessFieldAdapter::class)
data class AccessField(val fieldType: String, val label: String, val required: Boolean = true,
    val description: String? = null, val placeholder: String? = null, val values: List<String>? = null,
    val choices: List<String>? = null, val automations: List<String>? = null,
    val extra: Map<String, JsonElement> = emptyMap()) {
    fun valid() = label.isNotBlank() && label.length <= 300 && when (fieldType) {
        "TERMS" -> values?.let { it.size in 1..16 && it.all { rule -> rule.isNotBlank() && rule.length <= 300 } } == true
        "MULTIPLE_CHOICE" -> choices?.let { it.size in 1..8 && it.all { choice -> choice.isNotBlank() && choice.length <= 150 } } == true
        "TEXT_INPUT", "PARAGRAPH" -> true
        else -> false
    }
}
/** Admin form writes retain new server metadata but never echo applicants' response fields. */
class AccessFieldAdapter : TypeAdapterFactory {
    private data class Wire(val fieldType: String?, val label: String?, val required: Boolean,
        val description: String?, val placeholder: String?, val values: List<String>?, val choices: List<String>?, val automations: List<String>?)
    override fun <T> create(gson: Gson, type: TypeToken<T>): TypeAdapter<T>? {
        if (type.rawType != AccessField::class.java) return null
        val adapter = object : TypeAdapter<AccessField>() {
            override fun read(reader: JsonReader): AccessField {
                val json = JsonParser.parseReader(reader).asJsonObject
                val w = gson.fromJson(json, Wire::class.java)
                return AccessField(w.fieldType.orEmpty(), w.label.orEmpty(), w.required, w.description, w.placeholder,
                    w.values, w.choices, w.automations, json.entrySet().filter { it.key !in KNOWN }.associate { it.key to it.value.deepCopy() })
            }
            override fun write(writer: JsonWriter, value: AccessField?) {
                if (value == null) { writer.nullValue(); return }
                val json = JsonObject().apply {
                    value.extra.filterKeys { it !in KNOWN }.forEach { (key, data) -> add(key, data.deepCopy()) }
                    addProperty("field_type", value.fieldType); addProperty("label", value.label); addProperty("required", value.required)
                    addProperty("description", value.description); addProperty("placeholder", value.placeholder)
                    value.values?.let { add("values", gson.toJsonTree(it)) }; value.choices?.let { add("choices", gson.toJsonTree(it)) }
                    value.automations?.let { add("automations", gson.toJsonTree(it)) }
                }
                val previous = writer.serializeNulls; writer.serializeNulls = true
                try { Streams.write(json, writer) } finally { writer.serializeNulls = previous }
            }
        }.nullSafe()
        @Suppress("UNCHECKED_CAST") return adapter as TypeAdapter<T>
    }
    companion object { private val KNOWN = setOf("field_type", "label", "required", "description", "placeholder", "values", "choices", "automations", "response") }
}

/** Nullable checks remain unavailable rather than being treated as failed or eligible. */
data class GuildDiscoveryRequirements(val safeEnvironment: Boolean?, val healthy: Boolean?, val healthScorePending: Boolean?,
    val size: Boolean?, val nsfwProperties: Boolean?, val `protected`: Boolean?, val sufficient: Boolean?,
    val sufficientWithoutGracePeriod: Boolean?, val validRulesChannel: Boolean?, val retentionHealthy: Boolean?,
    val engagementHealthy: Boolean?, val age: Boolean?, val minimumAge: Int?, val minimumSize: Int?) {
    fun eligible() = sufficient == true && healthScorePending != true
}
data class GuildApplications(val guildJoinRequests: List<GuildApplication> = emptyList(), val total: Int? = null)
data class GuildApplication(val joinRequestId: Long, val guildId: Long, val userId: Long, val user: User?,
    val applicationStatus: String?, val formResponses: List<GuildApplicationResponse>?, val createdAt: String?,
    val actionedAt: String?, val rejectionReason: String?, val interviewChannelId: Long?)
data class GuildApplicationResponse(val fieldType: String?, val label: String?, val response: JsonElement?, val values: List<String>?, val choices: List<String>?)
data class GuildApplicationDecision(val action: String, val rejectionReason: String? = null) {
    init { require(action in setOf("APPROVED", "REJECTED")); require(rejectionReason == null || rejectionReason.length <= 160) }
}
