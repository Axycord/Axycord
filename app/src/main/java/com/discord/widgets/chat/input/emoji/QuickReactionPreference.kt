package com.discord.widgets.chat.input.emoji

import com.discord.api.channel.Channel
import com.discord.api.permission.Permission
import com.discord.api.message.reaction.MessageReactionEmoji
import com.discord.models.domain.emoji.Emoji
import com.discord.models.domain.emoji.ModelEmojiCustom
import com.discord.stores.StoreStream
import com.discord.utilities.cache.SharedPreferencesProvider
import com.discord.utilities.feature.ClientSettings
import com.discord.utilities.permissions.PermissionUtils
import com.discord.utilities.user.UserUtils.isPremium

/** The global preference has no home guild; any custom emoji is potentially external. */
internal object QuickReactionPreference {
    private val fallback = MessageReactionEmoji(null, "👍", false)

    fun canPick(emoji: Emoji): Boolean = emoji !is ModelEmojiCustom ||
        (StoreStream.getUsers().getMeWithoutDeveloperOverrides().isPremium && emoji.isGenuinelyUsable())

    fun save(emoji: MessageReactionEmoji) {
        val value = emoji.id?.let { "custom:$it" } ?: emoji.name?.let { "unicode:$it" }
        ClientSettings.doubleTapReactionEmoji.set(SharedPreferencesProvider.get(), value)
    }

    /** Display the configured choice, not the channel-specific fallback. */
    fun selectedLabel(): String? {
        val value = SharedPreferencesProvider.getOrNull()?.let(ClientSettings.doubleTapReactionEmoji::get)
            ?: return fallback.name
        return labelForSelection(value) { id ->
            StoreStream.getCustomEmojis().getAllGuildEmoji().values.firstNotNullOfOrNull { it[id]?.name }
        }
    }

    internal fun labelForSelection(value: String, customName: (Long) -> String?): String? = when {
        value.startsWith("unicode:") -> value.removePrefix("unicode:").takeIf(String::isNotBlank)
        value.startsWith("custom:") -> value.removePrefix("custom:").toLongOrNull()
            ?.let(customName)?.takeIf(String::isNotBlank)?.let { ":$it:" }
        else -> null
    }

    fun labelForPicked(emoji: MessageReactionEmoji): String? =
        emoji.name?.takeIf(String::isNotBlank)?.let { if (emoji.id == null) it else ":$it:" }

    fun forChannel(channel: Channel): MessageReactionEmoji {
        val value = SharedPreferencesProvider.getOrNull()?.let(ClientSettings.doubleTapReactionEmoji::get)
            ?: return fallback
        if (value.startsWith("unicode:")) {
            val unicode = value.removePrefix("unicode:")
            return StoreStream.getEmojis().unicodeEmojiSurrogateMap[unicode]?.toReactionEmoji() ?: fallback
        }
        val id = value.takeIf { it.startsWith("custom:") }?.removePrefix("custom:")?.toLongOrNull() ?: return fallback
        val me = StoreStream.getUsers().getMeWithoutDeveloperOverrides()
        if (!me.isPremium) return fallback
        val emoji = StoreStream.getCustomEmojis().getAllGuildEmoji().values.firstNotNullOfOrNull { it[id] }
            ?: return fallback
        if (emoji.available == false || StoreStream.getGuilds().getGuild(emoji.guildId) == null) return fallback
        if (emoji.roles.isNotEmpty()) {
            val roles = StoreStream.getGuilds().getMembers()[emoji.guildId]?.get(me.id)?.getRoles().orEmpty()
            if (emoji.roles.none(roles::contains)) return fallback
        }
        if (channel.guildId != 0L && channel.guildId != emoji.guildId &&
            !PermissionUtils.can(Permission.USE_EXTERNAL_EMOJIS, StoreStream.getPermissions().getPermissionsByChannel()[channel.id])) {
            return fallback
        }
        return emoji.toReactionEmoji()
    }
}
