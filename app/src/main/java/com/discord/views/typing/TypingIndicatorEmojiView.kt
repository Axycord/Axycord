package com.discord.views.typing

import android.content.Context
import android.graphics.Typeface
import android.graphics.drawable.Animatable
import android.util.AttributeSet
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.TextView
import com.discord.R
import com.discord.api.user.TypingIndicatorEmoji
import com.discord.models.domain.emoji.ModelEmojiCustom
import com.discord.models.domain.emoji.ModelEmojiUnicode
import com.discord.models.domain.emoji.toCodePoints
import com.discord.utilities.color.ColorCompat
import com.discord.views.VitoImageView
import com.facebook.drawee.controller.BaseControllerListener
import com.facebook.imagepipeline.image.ImageInfo

/** Render a received ID without consulting guild membership or the emoji picker catalog. */
internal class TypingIndicatorEmojiView @JvmOverloads constructor(
    context: Context, attrs: AttributeSet? = null,
) : FrameLayout(context, attrs) {
    private val text = TextView(context).apply {
        gravity = Gravity.CENTER
        includeFontPadding = false
        typeface = Typeface.DEFAULT
        setTextColor(ColorCompat.getThemedColor(context, R.attr.colorTextNormal))
    }
    private val image = VitoImageView(context).apply {
        scaleType = ImageView.ScaleType.FIT_CENTER
        dataSaverExempt = true
        hierarchy.fadeDuration = 0
    }
    private var emoji: TypingIndicatorEmoji? = null
    private var animateEmoji = false
    private var sizeDp = 18
    private var generation = 0

    init {
        clipChildren = false
        addView(text, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        addView(image, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        text.text = "+"
        image.visibility = GONE
    }

    fun bind(value: TypingIndicatorEmoji?, animate: Boolean, sizeDp: Int = 18) {
        val changed = emoji != value || animateEmoji != animate || this.sizeDp != sizeDp
        emoji = value
        animateEmoji = animate
        this.sizeDp = sizeDp
        text.textSize = sizeDp.toFloat()
        if (changed || !isAttachedToWindow) render()
    }

    private fun render() {
        val request = ++generation
        if (isAttachedToWindow) image.release()
        image.setImageDrawable(null)
        val current = emoji
        val id = current?.customEmojiId?.toLongOrNull()
        val unicode = current?.unicodeEmoji
        text.text = unicode ?: if (id == null) "+" else "\u2022"
        text.visibility = VISIBLE
        image.visibility = GONE
        if (id != null && id > 0) {
            if (!isAttachedToWindow) return
            val px = (sizeDp * resources.displayMetrics.density).toInt().coerceAtLeast(16)
            val size = cdnSize(px)
            val animated = animateEmoji && current.animated == true
            val still = ModelEmojiCustom.getImageUri(id, false, size)
            val primary = ModelEmojiCustom.getImageUri(id, animated, size)
            image.visibility = VISIBLE
            image.show(listOf(primary, still).distinct(), px, px, autoPlay = animated,
                controllerListener = object : BaseControllerListener<ImageInfo>() {
                    override fun onFinalImageSet(id: String?, imageInfo: ImageInfo?, animatable: Animatable?) {
                        if (request == generation) text.visibility = GONE
                    }
                    override fun onFailure(id: String?, throwable: Throwable?) {
                        if (request == generation) {
                            image.visibility = GONE
                            text.visibility = VISIBLE
                        }
                    }
                })
        } else if (!unicode.isNullOrBlank()) {
            // Resolve bundled Twemoji directly even before the emoji store has initialized.
            val source = ModelEmojiUnicode.getImageUri(unicode.toCodePoints(), context)
            val res = source.substringAfterLast('/').toIntOrNull() ?: 0
            if (res != 0 && runCatching { image.setActualImageResource(res); image.drawable != null }.getOrDefault(false)) {
                image.visibility = VISIBLE
                text.visibility = GONE
            }
        }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        // Post once so Fresco has an attached child view and a measured container.
        post { if (isAttachedToWindow) render() }
    }

    override fun onDetachedFromWindow() {
        generation++
        image.release()
        super.onDetachedFromWindow()
    }

    companion object {
        /** Discord accepts only power-of-two CDN sizes. Screen-density pixel sizes are not valid. */
        internal fun cdnSize(pixels: Int): Int =
            listOf(16, 32, 64, 128, 256).firstOrNull { it >= pixels } ?: 256
    }
}
