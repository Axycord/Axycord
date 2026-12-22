package com.discord.views.typing

import android.content.Context
import com.discord.R

/** Wire enum values are stable; unknown values use the ordinary typing text. */
internal object TypingIndicatorPresentation {
    private val words = intArrayOf(
        R.string.axycord_typing_word_typing, R.string.axycord_typing_word_yapping,
        R.string.axycord_typing_word_venting, R.string.axycord_typing_word_oversharing,
        R.string.axycord_typing_word_barking, R.string.axycord_typing_word_babbling,
        R.string.axycord_typing_word_daydreaming, R.string.axycord_typing_word_meowing,
        R.string.axycord_typing_word_purring, R.string.axycord_typing_word_chirping,
        R.string.axycord_typing_word_keysmashing, R.string.axycord_typing_word_thinking,
        R.string.axycord_typing_word_squeaking,
    )
    private val animations = intArrayOf(R.string.axycord_typing_none, R.string.axycord_typing_pulse,
        R.string.axycord_typing_ring, R.string.axycord_typing_wave)

    fun word(context: Context, value: Int) = context.getString(words.getOrElse(value) { words[0] })
    fun animation(context: Context, value: Int) = context.getString(animations.getOrElse(value) { animations[0] })
    fun status(context: Context, name: String, value: Int) =
        context.getString(R.string.axycord_typing_status, name, word(context, value))
    fun shortStatus(context: Context, value: Int) =
        context.getString(R.string.axycord_typing_short_status, word(context, value))
}
