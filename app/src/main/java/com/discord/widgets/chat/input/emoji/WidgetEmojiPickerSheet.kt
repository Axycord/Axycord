package com.discord.widgets.chat.input.emoji

import android.os.Bundle
import android.view.View
import androidx.fragment.app.FragmentManager
import com.discord.R
import com.discord.api.message.reaction.MessageReactionEmoji
import com.discord.app.AppBottomSheet
import com.discord.app.AppToast
import com.discord.models.domain.emoji.Emoji
import com.discord.models.domain.emoji.ModelEmojiCustom
import com.discord.stores.StoreStream
import com.discord.utilities.user.UserUtils.isPremiumTier2
import com.discord.widgets.settings.TypingIndicatorEmojiSelection

/**
 * The emoji picker presented over the current screen, e.g. for choosing a reaction.
 *
 * The sheet is fixed at 90% of the screen height rather than sized to content: the grid is
 * effectively unbounded, so a wrap-content sheet would fill the screen anyway but only after a
 * visible re-layout.
 */
class WidgetEmojiPickerSheet : AppBottomSheet() {

    private var textListener: ((Emoji) -> Unit)? = null
    private var listener: ((MessageReactionEmoji) -> Unit)? = null
    /** Whether the picker offers the super reaction toggle; see [showForReaction]. */
    private var superReactions = false
    private var burst = false
    /** False for the pickers that borrow this sheet to choose an emoji that is not a reaction. */
    private var forReaction = true

    override fun getContentViewResId() = R.layout.widget_emoji_picker_sheet

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        val choosingDefault = argumentsOrDefault.getBoolean(ARG_DEFAULT_REACTION)
        val typingSlot = argumentsOrDefault.getInt(ARG_TYPING_SLOT, -1)
        val picker = (if (typingSlot in 0..2) WidgetEmojiPicker.createForTypingIndicator()
        else WidgetEmojiPicker.create(
            if (choosingDefault) EmojiPickerContextType.Global else EmojiPickerContextType.Chat,
            EmojiPickerMode.BOTTOM_SHEET,
            forReaction = choosingDefault || forReaction,
            globalReactionPreference = choosingDefault,
        )).apply {
            onPicked = picked@{ emoji ->
                if (choosingDefault) {
                    if (!QuickReactionPreference.canPick(emoji)) return@picked
                    val reaction = emoji.toReactionEmoji()
                    val label = QuickReactionPreference.labelForPicked(reaction) ?: return@picked
                    QuickReactionPreference.save(reaction)
                    parentFragmentManager.setFragmentResult(
                        DEFAULT_REACTION_RESULT,
                        Bundle().apply { putString(DEFAULT_REACTION_LABEL, label) },
                    )
                    AppToast.show(this@WidgetEmojiPickerSheet, getString(R.string.feature_double_tap_emoji_selected, label))
                } else if (typingSlot in 0..2) {
                    if (!TypingIndicatorEmojiSelection.canPick(emoji)) return@picked
                    val reaction = emoji.toReactionEmoji()
                    parentFragmentManager.setFragmentResult(TYPING_EMOJI_RESULT, Bundle().apply {
                        putInt(TYPING_EMOJI_SLOT, typingSlot)
                        putString(TYPING_EMOJI_ID, reaction.id)
                        putString(TYPING_EMOJI_NAME, reaction.name)
                        putBoolean(TYPING_EMOJI_ANIMATED, reaction.animated == true)
                    })
                } else {
                    textListener?.invoke(emoji) ?: listener?.invoke(emoji.toReactionEmoji())
                }
                dismiss()
            }
            if (superReactions) onSuperReactionToggled = { burst = it }
        }
        childFragmentManager.beginTransaction()
            .replace(R.id.emoji_sheet_emoji_picker_content, picker)
            .runOnCommit {
                view.layoutParams = view.layoutParams.apply {
                    height = (resources.displayMetrics.heightPixels * SHEET_HEIGHT_RATIO).toInt()
                }
            }
            .commit()
    }

    companion object {
        private const val SHEET_HEIGHT_RATIO = 0.9
        private const val ARG_DEFAULT_REACTION = "default_reaction"
        private const val ARG_TYPING_SLOT = "typing_slot"
        internal const val TYPING_EMOJI_RESULT = "axycord_typing_emoji_result"
        internal const val TYPING_EMOJI_SLOT = "slot"
        internal const val TYPING_EMOJI_ID = "custom_id"
        internal const val TYPING_EMOJI_NAME = "name"
        internal const val TYPING_EMOJI_ANIMATED = "animated"

        internal fun showForTypingIndicator(manager: FragmentManager, slot: Int) {
            require(slot in 0..2)
            WidgetEmojiPickerSheet().apply {
                arguments = Bundle().apply { putInt(ARG_TYPING_SLOT, slot) }
            }.show(manager, WidgetEmojiPickerSheet::class.java.simpleName)
        }
        internal const val DEFAULT_REACTION_RESULT = "axycord_default_reaction_result"
        internal const val DEFAULT_REACTION_LABEL = "label"

        fun showForDefaultReaction(manager: FragmentManager) {
            WidgetEmojiPickerSheet().apply {
                arguments = Bundle().apply { putBoolean(ARG_DEFAULT_REACTION, true) }
            }.show(manager, WidgetEmojiPickerSheet::class.java.simpleName)
        }

        @JvmOverloads
        fun show(
            manager: FragmentManager,
            forReaction: Boolean = true,
            listener: (MessageReactionEmoji) -> Unit,
        ) {
            WidgetEmojiPickerSheet().apply {
                this.listener = listener
                this.forReaction = forReaction
            }
                .show(manager, WidgetEmojiPickerSheet::class.java.simpleName)
        }

        /** Inserts the picked emoji by its message text instead of building a reaction. */
        fun showForText(manager: FragmentManager, listener: (Emoji) -> Unit) {
            WidgetEmojiPickerSheet().apply {
                textListener = listener
                forReaction = false
            }.show(manager, WidgetEmojiPickerSheet::class.java.simpleName)
        }

        /**
         * The picker for reacting to a message. With Nitro it carries RN's super reaction toggle,
         * and [listener] is told whether the emoji was picked as one.
         */
        fun showForReaction(manager: FragmentManager, listener: (MessageReactionEmoji, Boolean) -> Unit) {
            WidgetEmojiPickerSheet().apply {
                superReactions = StoreStream.getUsers().getMe().isPremiumTier2
                this.listener = { emoji -> listener(emoji, burst) }
            }
                .show(manager, WidgetEmojiPickerSheet::class.java.simpleName)
        }
    }
}

/**
 * A reaction is identified by `(id, name, animated)`; for a Unicode emoji the id is null and
 * the "name" is the surrogate pair itself, which is what the reactions endpoint expects.
 */
fun Emoji.toReactionEmoji(): MessageReactionEmoji = when (this) {
    is ModelEmojiCustom -> MessageReactionEmoji(idStr, name, isAnimated)
    else -> MessageReactionEmoji(null, getMessageContentReplacement(), false)
}
