package com.discord.api.guild.automod

import com.google.gson.JsonDeserializationContext
import com.google.gson.JsonDeserializer
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonSerializationContext
import com.google.gson.JsonSerializer
import com.google.gson.annotations.JsonAdapter
import java.lang.reflect.Type

/** Integer types intentionally retain unknown future triggers/actions for read-only display. */
data class AutoModRule(
    val id: Long,
    val guildId: Long,
    val name: String,
    val creatorId: Long,
    val eventType: Int,
    val triggerType: Int,
    val triggerMetadata: AutoModTriggerMetadata,
    val actions: List<AutoModAction>,
    val enabled: Boolean,
    val exemptRoles: List<Long>,
    val exemptChannels: List<Long>,
) {
    val supported get() = triggerType in TRIGGER_LIMITS && eventType == (if (triggerType == 6) 2 else 1) &&
        (triggerType != 4 || triggerMetadata.presets.orEmpty().all { it in 1..3 })

    fun validate() {
        require(supported) { "Unsupported rule type" }
        require(name.isNotBlank() && name.length <= 100) { "Rule name must contain 1–100 characters" }
        require(exemptRoles.size <= 20 && exemptRoles.distinct().size == exemptRoles.size) { "Choose up to 20 exempt roles" }
        require(exemptChannels.size <= 50 && exemptChannels.distinct().size == exemptChannels.size) { "Choose up to 50 exempt channels" }
        triggerMetadata.validate(triggerType)
        require(actions.isNotEmpty() && actions.map { it.type }.distinct().size == actions.size) { "Choose at least one action, without duplicates" }
        actions.forEach { it.validate(triggerType) }
    }

    fun updateFrom(original: AutoModRule?) = AutoModRuleUpdate(
        name = name.takeIf { original == null || it != original.name },
        eventType = eventType.takeIf { original == null },
        triggerType = triggerType.takeIf { original == null },
        triggerMetadata = triggerMetadata.takeIf { original == null || it != original.triggerMetadata },
        actions = actions.takeIf { original == null || it != original.actions },
        enabled = enabled.takeIf { original == null || it != original.enabled },
        exemptRoles = exemptRoles.takeIf { original == null || it != original.exemptRoles },
        exemptChannels = exemptChannels.takeIf { original == null || it != original.exemptChannels },
    )

    companion object {
        val TRIGGER_LIMITS = mapOf(1 to 6, 3 to 1, 4 to 1, 5 to 1, 6 to 1)
        fun create(guildId: Long, trigger: Int, name: String) = AutoModRule(
            0, guildId, name, 0, if (trigger == 6) 2 else 1, trigger,
            AutoModTriggerMetadata(
                presets = listOf(1, 2, 3).takeIf { trigger == 4 },
                mentionTotalLimit = 5.takeIf { trigger == 5 },
                mentionRaidProtectionEnabled = true.takeIf { trigger == 5 },
            ), listOf(AutoModAction(if (trigger == 6) 4 else 1)), false, emptyList(), emptyList(),
        )
    }
}

data class AutoModRuleUpdate(
    val name: String? = null,
    val eventType: Int? = null,
    val triggerType: Int? = null,
    val triggerMetadata: AutoModTriggerMetadata? = null,
    val actions: List<AutoModAction>? = null,
    val enabled: Boolean? = null,
    val exemptRoles: List<Long>? = null,
    val exemptChannels: List<Long>? = null,
)

@JsonAdapter(AutoModTriggerMetadataAdapter::class)
data class AutoModTriggerMetadata(
    val keywordFilter: List<String>? = null,
    val regexPatterns: List<String>? = null,
    val presets: List<Int>? = null,
    val allowList: List<String>? = null,
    val mentionTotalLimit: Int? = null,
    val mentionRaidProtectionEnabled: Boolean? = null,
    val extra: Map<String, JsonElement> = emptyMap(),
) {
    fun validate(trigger: Int) {
        fun List<String>?.check(max: Int, length: Int) = require(this == null ||
            size <= max && all { it.isNotBlank() && it.length <= length }) { "Too many entries or an entry exceeds its character limit" }
        if (trigger == 1 || trigger == 6) {
            keywordFilter.check(1000, 60)
            regexPatterns.check(10, 260)
            require(!keywordFilter.isNullOrEmpty() || !regexPatterns.isNullOrEmpty()) { "Add at least one keyword or Rust regular expression" }
        }
        if (trigger in listOf(1, 4, 6)) allowList.check(if (trigger == 4) 1000 else 100, 60)
        if (trigger == 4) require(!presets.isNullOrEmpty() && presets.all { it in 1..3 }) { "Choose a word filter" }
        if (trigger == 5) require(mentionTotalLimit != null && mentionTotalLimit in 1..50) { "Mention limit must be 1–50" }
    }
}

data class AutoModAction(val type: Int, val metadata: AutoModActionMetadata? = null) {
    val details get() = metadata ?: AutoModActionMetadata()
    fun validate(trigger: Int) {
        when (type) {
            1 -> require(trigger != 6 && (details.customMessage?.length ?: 0) <= 150) { "Block explanation can contain up to 150 characters" }
            2 -> require((details.channelId ?: 0L) > 0) { "Choose an alert channel" }
            3 -> require(trigger in listOf(1, 5) && (details.durationSeconds ?: 0) in 1..2419200) { "Timeout must be 1 second to 4 weeks" }
            4 -> require(trigger == 6) { "Member interaction blocking requires a profile rule" }
            // Existing unknown actions are preserved; the editor cannot create them.
        }
    }
}

@JsonAdapter(AutoModActionMetadataAdapter::class)
data class AutoModActionMetadata(
    val channelId: Long? = null,
    val durationSeconds: Int? = null,
    val customMessage: String? = null,
    val extra: Map<String, JsonElement> = emptyMap(),
)

/** Preserve metadata introduced by a newer Discord client when changing known fields. */
class AutoModTriggerMetadataAdapter : JsonDeserializer<AutoModTriggerMetadata>, JsonSerializer<AutoModTriggerMetadata> {
    override fun deserialize(json: JsonElement, type: Type, context: JsonDeserializationContext): AutoModTriggerMetadata {
        val value = json.asJsonObject
        fun strings(key: String) = value.getAsJsonArray(key)?.map { it.asString }
        val known = setOf("keyword_filter", "regex_patterns", "presets", "allow_list", "mention_total_limit", "mention_raid_protection_enabled")
        return AutoModTriggerMetadata(strings("keyword_filter"), strings("regex_patterns"),
            value.getAsJsonArray("presets")?.map { it.asInt }, strings("allow_list"),
            value["mention_total_limit"]?.takeUnless { it.isJsonNull }?.asInt,
            value["mention_raid_protection_enabled"]?.takeUnless { it.isJsonNull }?.asBoolean,
            value.entrySet().filter { it.key !in known }.associate { it.key to it.value.deepCopy() })
    }

    override fun serialize(value: AutoModTriggerMetadata, type: Type, context: JsonSerializationContext) = JsonObject().apply {
        value.extra.forEach { (key, child) -> add(key, child.deepCopy()) }
        value.keywordFilter?.let { add("keyword_filter", context.serialize(it)) }
        value.regexPatterns?.let { add("regex_patterns", context.serialize(it)) }
        value.presets?.let { add("presets", context.serialize(it)) }
        value.allowList?.let { add("allow_list", context.serialize(it)) }
        value.mentionTotalLimit?.let { addProperty("mention_total_limit", it) }
        value.mentionRaidProtectionEnabled?.let { addProperty("mention_raid_protection_enabled", it) }
    }
}

class AutoModActionMetadataAdapter : JsonDeserializer<AutoModActionMetadata>, JsonSerializer<AutoModActionMetadata> {
    override fun deserialize(json: JsonElement, type: Type, context: JsonDeserializationContext): AutoModActionMetadata {
        val value = json.asJsonObject
        val known = setOf("channel_id", "duration_seconds", "custom_message")
        return AutoModActionMetadata(
            value["channel_id"]?.takeUnless { it.isJsonNull }?.asLong,
            value["duration_seconds"]?.takeUnless { it.isJsonNull }?.asInt,
            value["custom_message"]?.takeUnless { it.isJsonNull }?.asString,
            value.entrySet().filter { it.key !in known }.associate { it.key to it.value.deepCopy() },
        )
    }
    override fun serialize(value: AutoModActionMetadata, type: Type, context: JsonSerializationContext) = JsonObject().apply {
        value.extra.forEach { (key, child) -> add(key, child.deepCopy()) }
        value.channelId?.let { addProperty("channel_id", it.toString()) }
        value.durationSeconds?.let { addProperty("duration_seconds", it) }
        value.customMessage?.let { addProperty("custom_message", it) }
    }
}
