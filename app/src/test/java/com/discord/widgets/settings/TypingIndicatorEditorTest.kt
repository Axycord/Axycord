package com.discord.widgets.settings

import com.discord.api.premium.PremiumTier
import com.discord.api.user.TypingIndicatorEmoji
import com.discord.api.user.TypingIndicatorStyle
import com.discord.widgets.chat.overlay.ChatTypingModel
import org.junit.Assert.*
import org.junit.Test

class TypingIndicatorEditorTest {
    @Test fun firstEmojiFillsThreeSlotsAndReplacingOneKeepsTheOthers() {
        val one = TypingIndicatorEmoji(unicodeEmoji = "⭐")
        val two = TypingIndicatorEmoji(customEmojiId = "42", animated = true)
        val start = TypingIndicatorStyle.DEFAULT.copy(animation = 2)
        val picked = TypingIndicatorEditor.withEmoji(start, 1, one)
        assertEquals(List(3) { one }, picked.displayEmojis)
        val edited = TypingIndicatorEditor.withEmoji(picked, 1, two)
        assertEquals(listOf(one, two, one), edited.displayEmojis)
        assertEquals(2, edited.motion)
    }

    @Test fun typingEmojiEligibilityUsesRealNitroGuildAndRolesInsteadOfReactionUsability() {
        val tier = PremiumTier.TIER_2
        assertTrue(TypingIndicatorEditor.canUseCustom(tier, true, true, emptyList(), emptyList()))
        assertTrue(TypingIndicatorEditor.canUseCustom(tier, null, true, listOf(7L), listOf(7L, 8L)))
        assertFalse(TypingIndicatorEditor.canUseCustom(tier, false, true, emptyList(), emptyList()))
        assertFalse(TypingIndicatorEditor.canUseCustom(tier, true, false, emptyList(), emptyList()))
        assertFalse(TypingIndicatorEditor.canUseCustom(tier, true, true, listOf(7L), listOf(8L)))
        assertFalse(TypingIndicatorEditor.canUseCustom(PremiumTier.TIER_1, true, true, emptyList(), emptyList()))
    }

    @Test fun manualEditingCanSetEachSlotWithoutReplacingTheOtherTwo() {
        val first = TypingIndicatorEmoji(customEmojiId = "11")
        val second = TypingIndicatorEmoji(customEmojiId = "22", animated = true)
        val third = TypingIndicatorEmoji(unicodeEmoji = "\u2728")
        val filled = TypingIndicatorEditor.withEmoji(TypingIndicatorStyle.DEFAULT, 0, first)
        val edited = TypingIndicatorEditor.withEmoji(TypingIndicatorEditor.withEmoji(filled, 1, second), 2, third)
        assertEquals(listOf(first, second, third), edited.displayEmojis)
        assertEquals(listOf(first, second, third).map(TypingIndicatorEmoji::forRequest), edited.forRequest().emojis)
    }

    @Test fun unsupportedOrSuppressedEmojiPayloadFallsBackToDotsAndKeepsWord() {
        val style = TypingIndicatorStyle(listOf(TypingIndicatorEmoji(customEmojiId = "-1")), 42, 6)
        assertTrue(style.displayEmojis.isEmpty())
        assertEquals(0, style.motion)
        assertEquals(6, style.suggestion)
        assertTrue(style.hasCustomization)
        assertFalse(TypingIndicatorStyle(typingSuggestion = 88).hasCustomization)
    }

    @Test fun multiTyperNeverShowsOnePersonsCustomStyle() {
        val style = TypingIndicatorStyle(typingSuggestion = 3)
        assertEquals(style, ChatTypingModel.singleTypingStyle(mapOf(1L to style), 1))
        assertNull(ChatTypingModel.singleTypingStyle(mapOf(1L to style, 2L to null), 1))
        assertNull(ChatTypingModel.singleTypingStyle(mapOf(1L to style), 0))
    }

    @Test fun fullNitroOnlyAndExperimentalWordsFailClosedExceptExistingChoice() {
        assertTrue(TypingIndicatorEditor.canSave(PremiumTier.TIER_2))
        assertFalse(TypingIndicatorEditor.canSave(PremiumTier.TIER_0))
        assertFalse(TypingIndicatorEditor.canSave(PremiumTier.TIER_1))
        assertFalse(TypingIndicatorEditor.canSave(PremiumTier.NONE))
        assertEquals((0..7).toList(), TypingIndicatorEditor.suggestions(false, 0).toList())
        assertEquals((0..12).toList(), TypingIndicatorEditor.suggestions(true, 0).toList())
        assertEquals((0..7).toList() + 11, TypingIndicatorEditor.suggestions(false, 11).toList())
    }

    @Test fun surprisePrefersServerEmojisAndCdnSizeIsAlwaysValid() {
        val custom = (1..4).map { TypingIndicatorEmoji(customEmojiId = it.toString()) }
        val unicode = listOf("\uD83D\uDE00", "\u2728", "\uD83D\uDC96").map { TypingIndicatorEmoji(unicodeEmoji = it) }
        val selected = TypingIndicatorEditor.surpriseEmojis(custom, unicode)
        assertEquals(3, selected.size)
        assertEquals(3, selected.distinct().size)
        assertTrue(selected.all { it.customEmojiId != null })
        assertEquals(List(3) { custom.first() }, TypingIndicatorEditor.surpriseEmojis(custom.take(1), unicode))
        assertTrue(TypingIndicatorEditor.surpriseEmojis(emptyList(), unicode).all { it.unicodeEmoji != null })
        assertEquals(64, com.discord.views.typing.TypingIndicatorEmojiView.cdnSize(47))
        assertEquals(128, com.discord.views.typing.TypingIndicatorEmojiView.cdnSize(96))
        assertEquals(128, com.discord.views.typing.TypingIndicatorEmojiView.cdnSize(128))
    }
}