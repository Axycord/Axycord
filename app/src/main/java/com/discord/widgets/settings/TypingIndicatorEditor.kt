package com.discord.widgets.settings

import com.discord.api.premium.PremiumTier
import com.discord.api.user.PatchUserBody
import com.discord.api.user.TypingIndicatorEmoji
import com.discord.api.user.TypingIndicatorStyle
import com.discord.nullserializable.NullSerializable

/** Draft manipulation is independent of network/session and reusable from the settings screen. */
internal object TypingIndicatorEditor {
    fun canSave(tier: PremiumTier) = tier == PremiumTier.TIER_2

    /** Global typing customization has its own eligibility; chat reaction usability is irrelevant. */
    fun canUseCustom(
        tier: PremiumTier,
        available: Boolean?,
        guildPresent: Boolean,
        requiredRoles: List<Long>,
        memberRoles: List<Long>,
    ): Boolean = canSave(tier) && available != false && guildPresent &&
        (requiredRoles.isEmpty() || requiredRoles.any(memberRoles::contains))

    fun withEmoji(style: TypingIndicatorStyle, index: Int, emoji: TypingIndicatorEmoji): TypingIndicatorStyle {
        if (index !in 0..2 || !emoji.valid) return style
        val existing = style.displayEmojis
        val next = if (existing.isEmpty()) List(3) { emoji } else existing.toMutableList().apply { this[index] = emoji }
        return style.copy(emojis = next)
    }

    fun surpriseEmojis(custom: List<TypingIndicatorEmoji>, unicode: List<TypingIndicatorEmoji>): List<TypingIndicatorEmoji> {
        val server = custom.filter { it.valid && it.customEmojiId != null }.distinctBy { it.customEmojiId }.shuffled()
        // Prefer server emojis exclusively. With just one or two, repeat them rather than mixing Unicode.
        if (server.isNotEmpty()) return List(3) { server[it % server.size] }
        return unicode.filter { it.valid }.distinctBy { it.unicodeEmoji }.shuffled().take(3)
    }

    fun suggestions(expanded: Boolean, existing: Int): IntArray =
        ((0..(if (expanded) 12 else 7)).toList() + listOf(existing).filter { it in 8..12 }).distinct().toIntArray()

    fun patch(style: TypingIndicatorStyle): PatchUserBody {
        val normalized = style.forRequest()
        return PatchUserBody(typingIndicatorStyle =
            if (normalized.hasCustomization) NullSerializable.Value(normalized) else NullSerializable.Null())
    }

    fun equivalent(first: TypingIndicatorStyle, second: TypingIndicatorStyle) = first.forRequest() == second.forRequest()
}
