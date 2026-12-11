package com.discord.widgets.user.profile

import com.discord.utilities.rest.ClientBackend
import android.content.Context
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.net.Uri
import android.util.AttributeSet
import android.view.LayoutInflater
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.widget.AppCompatImageView
import com.discord.R
import com.discord.models.domain.emoji.ModelEmojiUnicode
import com.discord.models.domain.emoji.toCodePoints
import com.discord.views.VitoImageView

class UserStatusPresenceCustomView(context: Context, attrs: AttributeSet) : LinearLayout(context, attrs) {
    data class Emoji(val id: String?, val name: String?, val isAnimated: Boolean)

    sealed class ViewState {
        data class WithPlaceholder(val placeholderEmoji: ModelEmojiUnicode) : ViewState()
        data class WithStatus(val emoji: Emoji?, val statusText: String?) : ViewState()
    }

    private val clear: AppCompatImageView
    private val emoji: VitoImageView
    private val text: TextView

    init {
        LayoutInflater.from(context).inflate(R.layout.view_user_status_presence_custom, this)
        clear = requireNotNull(findViewById(R.id.user_status_presence_custom_clear))
        emoji = requireNotNull(findViewById(R.id.user_status_presence_custom_emoji))
        text = requireNotNull(findViewById(R.id.user_status_presence_custom_text))
    }

    fun setOnClear(callback: () -> Unit) = clear.setOnClickListener { callback() }

    fun updateViewState(viewState: ViewState) = when (viewState) {
        is ViewState.WithStatus -> {
            val emojiLoaded = configureStatusEmoji(viewState.emoji)
            val statusText = viewState.statusText.orEmpty()
            val unicodeFallback = viewState.emoji?.takeIf { it.id == null && !emojiLoaded }?.name.orEmpty()
            text.text = listOf(unicodeFallback, statusText).filter(String::isNotBlank)
                .joinToString(" ").ifBlank { context.getString(R.string.custom_status_set_custom_status) }
                .takeUnless { emojiLoaded && statusText.isBlank() }
            val emojiOnly = emojiLoaded && statusText.isBlank()
            emoji.contentDescription = if (emojiOnly) {
                viewState.emoji?.name?.takeIf(String::isNotBlank)
                    ?: context.getString(R.string.custom_status_set_custom_status)
            } else null
            emoji.importantForAccessibility = if (emojiOnly) View.IMPORTANT_FOR_ACCESSIBILITY_YES
            else View.IMPORTANT_FOR_ACCESSIBILITY_NO
            clear.visibility = View.VISIBLE
        }
        is ViewState.WithPlaceholder -> {
            emoji.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            emoji.contentDescription = null
            emoji.colorFilter = ColorMatrixColorFilter(ColorMatrix().apply { setSaturation(0f) })
            emoji.setImageURI(Uri.parse(ModelEmojiUnicode.getImageUri(viewState.placeholderEmoji.codePoints, context)))
            emoji.visibility = View.VISIBLE
            text.setText(R.string.custom_status_set_custom_status)
            clear.visibility = View.GONE
        }
    }

    private fun configureStatusEmoji(value: Emoji?): Boolean {
        emoji.clearColorFilter()
        val url = when {
            value?.id != null -> {
                val extension = if (value.isAnimated) "gif" else "webp"
                "${ClientBackend.active.cdn}/emojis/${value.id}.$extension?size=32"
            }
            value?.name != null -> ModelEmojiUnicode.getImageUri(
                value.name.toCodePoints(),
                context,
            ).takeUnless { it == "res:///0" }
            else -> null
        }
        emoji.setImageURI(url)
        emoji.visibility = if (url == null) View.GONE else View.VISIBLE
        return url != null
    }
}
