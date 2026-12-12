package com.discord.api.guild.guide

import com.discord.api.guild.GuildOnboardingEmoji

/** Read-only member payload from GET /guilds/{guild.id}/new-member-welcome. */
data class GuildGuideSettings(
    val guildId: Long,
    val enabled: Boolean,
    val welcomeMessage: GuideWelcomeMessage?,
    val newMemberActions: List<GuideTask>?,
    val resourceChannels: List<GuideResource>?,
) {
    companion object {
        fun empty(guildId: Long) = GuildGuideSettings(guildId, false, null, emptyList(), emptyList())
    }
}

data class GuideWelcomeMessage(val authorIds: List<Long>?, val message: String?)
data class GuideTask(
    val channelId: Long,
    val actionType: Int,
    val title: String?,
    val description: String?,
    val emoji: GuildOnboardingEmoji?,
    val icon: String?,
) {
    companion object {
        const val VIEW = 0
        const val CHAT = 1
    }
}
data class GuideResource(
    val channelId: Long,
    val title: String?,
    val description: String?,
    val emoji: GuildOnboardingEmoji?,
    val icon: String?,
)
data class GuildGuideCompletions(val channelActions: Map<Long, GuideTaskCompletion>?)
data class GuideTaskCompletion(val completed: Boolean?)
data class GuildGuideMetadata(val homeHeader: String?, val approximateMemberCount: Int?, val approximatePresenceCount: Int?)
