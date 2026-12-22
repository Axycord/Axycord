package com.discord.api.user

import com.discord.utilities.persister.CachedFormat
import java.io.Serializable

/** Discord's UserData.UserTypingIndicatorStyle in the JSON user and TYPING_START payloads. */
@CachedFormat
data class TypingIndicatorEmoji(
    val customEmojiId: String? = null,
    val unicodeEmoji: String? = null,
    val animated: Boolean? = null,
) : Serializable {
    val valid: Boolean get() = when {
        customEmojiId != null -> customEmojiId.toLongOrNull()?.let { it > 0 } == true && unicodeEmoji == null
        else -> !unicodeEmoji.isNullOrBlank() && unicodeEmoji.length <= 64
    }

    /** The client serializes only the chosen id or Unicode sequence, not response-only animation metadata. */
    fun forRequest() = copy(animated = null)
}

@CachedFormat
data class TypingIndicatorStyle(
    val emojis: List<TypingIndicatorEmoji>? = null,
    val animation: Int? = null,
    val typingSuggestion: Int? = null,
) : Serializable {
    val displayEmojis: List<TypingIndicatorEmoji>
        get() = emojis?.takeIf { it.size == 3 }?.filterNotNull()?.takeIf { it.size == 3 && it.all(TypingIndicatorEmoji::valid) }.orEmpty()
    val motion: Int get() = animation?.takeIf { it in 1..3 } ?: 0
    val suggestion: Int get() = typingSuggestion?.takeIf { it in 1..12 } ?: 0
    val hasCustomization: Boolean get() = displayEmojis.isNotEmpty() || suggestion != 0

    fun normalized() = TypingIndicatorStyle(displayEmojis, if (displayEmojis.isEmpty()) 0 else motion, suggestion)
    fun forRequest() = normalized().let { it.copy(emojis = it.displayEmojis.map(TypingIndicatorEmoji::forRequest)) }

    companion object {
        val DEFAULT = TypingIndicatorStyle(emptyList(), 0, 0)
    }
}
