package com.discord.api.guild.guide

import com.discord.api.guild.GuildOnboardingEmoji
import com.discord.nullserializable.NullSerializable
import com.google.gson.JsonElement
import com.google.gson.annotations.JsonAdapter

data class GuildGuideSettings(
    val guildId: Long,
    val enabled: Boolean,
    val welcomeMessage: GuideWelcomeMessage,
    val newMemberActions: List<GuideTask>,
    val resourceChannels: List<GuideResource>,
) {
    fun updateFrom(original: GuildGuideSettings) = GuildGuideSettingsUpdate(
        enabled.takeIf { it != original.enabled }, welcomeMessage.takeIf { it != original.welcomeMessage },
        newMemberActions.takeIf { it != original.newMemberActions }?.map { it.settings() },
        resourceChannels.takeIf { it != original.resourceChannels }?.map { it.settings() },
    )
    companion object { fun empty(guildId: Long) = GuildGuideSettings(guildId, false, GuideWelcomeMessage(emptyList(), ""), emptyList(), emptyList()) }
}
@JsonAdapter(GuideNodeAdapter::class)
data class GuideWelcomeMessage(val authorIds: List<Long>, val message: String, val extra: Map<String, JsonElement> = emptyMap())
@JsonAdapter(GuideNodeAdapter::class)
data class GuideTask(val channelId: Long, val actionType: Int, val title: String, val description: String,
    val emoji: GuildOnboardingEmoji? = null, val icon: String? = null, val extra: Map<String, JsonElement> = emptyMap()) {
    fun settings() = GuideTaskSettings(channelId, actionType, title, description, emoji, extra)
}
@JsonAdapter(GuideNodeAdapter::class)
data class GuideResource(val channelId: Long, val title: String, val description: String?,
    val emoji: GuildOnboardingEmoji? = null, val icon: String? = null, val extra: Map<String, JsonElement> = emptyMap()) {
    fun settings() = GuideResourceSettings(channelId, title, description.orEmpty(), emoji, extra)
}
/** Icon data uses the separate per-channel image endpoints, not these list updates. */
@JsonAdapter(GuideNodeAdapter::class)
data class GuideTaskSettings(val channelId: Long, val actionType: Int, val title: String, val description: String,
    val emoji: GuildOnboardingEmoji?, val extra: Map<String, JsonElement> = emptyMap())
@JsonAdapter(GuideNodeAdapter::class)
data class GuideResourceSettings(val channelId: Long, val title: String, val description: String,
    val emoji: GuildOnboardingEmoji?, val extra: Map<String, JsonElement> = emptyMap())
data class GuildGuideSettingsUpdate(val enabled: Boolean? = null, val welcomeMessage: GuideWelcomeMessage? = null,
    val newMemberActions: List<GuideTaskSettings>? = null, val resourceChannels: List<GuideResourceSettings>? = null)
data class GuildGuideCompletions(val channelActions: Map<Long, GuideTaskCompletion>?)
data class GuideTaskCompletion(val completed: Boolean?)
data class GuildGuideMetadata(val homeHeader: String?, val approximateMemberCount: Int?, val approximatePresenceCount: Int?)
data class GuildGuideHeaderUpdate(val homeHeader: NullSerializable<String>)
data class GuildGuideIconUpdate(val icon: NullSerializable<String>)
