package com.discord.widgets.settings

import com.discord.api.user.TypingIndicatorEmoji
import com.discord.models.domain.emoji.Emoji
import com.discord.models.domain.emoji.ModelEmojiCustom
import com.discord.stores.StoreStream

/**
 * The settings picker, Surprise Me and save validation use the same account-wide policy.
 * A chat-context emoji can be marked unusable even when it is eligible for a typing style.
 * Use the original guild emoji and actual premium tier rather than Fake Nitro or reaction flags.
 */
internal object TypingIndicatorEmojiSelection {
    fun canPick(emoji: Emoji): Boolean {
        if (emoji !is ModelEmojiCustom) {
            return TypingIndicatorEmoji(unicodeEmoji = emoji.getMessageContentReplacement()).valid
        }
        val me = StoreStream.getUsers().getMeWithoutDeveloperOverrides()
        if (!TypingIndicatorEditor.canSave(me.premiumTier)) return false
        val catalog = StoreStream.getCustomEmojis().getAllGuildEmoji()
        val original = catalog[emoji.guildId]?.get(emoji.id)
            ?: catalog.values.firstNotNullOfOrNull { it[emoji.id] }
            ?: return false
        return canUse(original, me.id, me.premiumTier)
    }

    fun isAvailable(emoji: TypingIndicatorEmoji): Boolean {
        if (!emoji.valid) return false
        val id = emoji.customEmojiId?.toLongOrNull() ?: return true
        val me = StoreStream.getUsers().getMeWithoutDeveloperOverrides()
        val original = StoreStream.getCustomEmojis().getAllGuildEmoji().values.firstNotNullOfOrNull { it[id] }
            ?: return false
        return canUse(original, me.id, me.premiumTier)
    }

    fun surprisePool(): List<TypingIndicatorEmoji> {
        val me = StoreStream.getUsers().getMeWithoutDeveloperOverrides()
        if (!TypingIndicatorEditor.canSave(me.premiumTier)) return emptyList()
        return StoreStream.getCustomEmojis().getAllGuildEmoji().values.asSequence()
            .flatMap { it.values.asSequence() }
            .filter { canUse(it, me.id, me.premiumTier) }
            .map { TypingIndicatorEmoji(customEmojiId = it.id.toString(), animated = it.isAnimated) }
            .distinctBy { it.customEmojiId }
            .toList()
    }

    private fun canUse(
        emoji: ModelEmojiCustom,
        userId: Long,
        tier: com.discord.api.premium.PremiumTier,
    ): Boolean {
        val guilds = StoreStream.getGuilds()
        val memberRoles = guilds.getMembers()[emoji.guildId]?.get(userId)?.getRoles().orEmpty()
        return TypingIndicatorEditor.canUseCustom(
            tier, emoji.available, guilds.getGuild(emoji.guildId) != null, emoji.roles, memberRoles,
        )
    }
}
