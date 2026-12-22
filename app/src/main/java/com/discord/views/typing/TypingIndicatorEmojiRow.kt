package com.discord.views.typing

import android.animation.ValueAnimator
import android.content.Context
import android.os.Build
import android.util.AttributeSet
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import com.discord.api.user.TypingIndicatorStyle
import com.discord.stores.StoreStream
import rx.Subscription
import rx.android.schedulers.AndroidSchedulers
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/** One animation clock per visible typing indicator. It never runs for hidden or recycled views. */
class TypingIndicatorEmojiRow @JvmOverloads constructor(
    context: Context, attrs: AttributeSet? = null,
) : LinearLayout(context, attrs) {
    private val size = (18 * resources.displayMetrics.density).toInt()
    private val items = List(3) {
        TypingIndicatorEmojiView(context).apply { importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO }
    }
    private var current: TypingIndicatorStyle? = null
    private var motion: ValueAnimator? = null
    private var accessibility: Subscription? = null
    private var reducedMotion = false
    private var emojiAnimations = true
    private var animations: Subscription? = null

    init {
        orientation = HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        clipChildren = false
        clipToPadding = false
        for (item in items) addView(item, LayoutParams(size, size).apply {
            marginEnd = (2 * resources.displayMetrics.density).toInt()
        })
    }

    /** Returns false for suppressed, empty, or malformed emoji payloads so the caller shows dots. */
    fun bind(style: TypingIndicatorStyle?): Boolean {
        val valid = style?.normalized()?.takeIf { it.displayEmojis.size == 3 }
        if (current != valid) {
            current = valid
            stopMotion()
            renderEmoji()
        }
        visibility = if (valid == null) GONE else VISIBLE
        startMotion()
        return valid != null
    }

    private fun renderEmoji() {
        items.forEachIndexed { index, item ->
            item.bind(current?.displayEmojis?.getOrNull(index), emojiAnimations && !reducedMotion && hasWindowFocus() && isShown)
        }
    }

    private fun startMotion() {
        val mode = current?.motion ?: 0
        if (mode == 0 || !isAttachedToWindow || !isShown || !hasWindowFocus() || reducedMotion ||
            (Build.VERSION.SDK_INT >= 26 && !ValueAnimator.areAnimatorsEnabled())) { stopMotion(); return }
        if (motion != null) return
        motion = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 1400
            repeatCount = ValueAnimator.INFINITE
            addUpdateListener { animator ->
                val phase = (animator.animatedValue as Float) * 2 * PI
                items.forEachIndexed { index, item ->
                    val step = phase - index * (2 * PI / 3)
                    when (mode) {
                        1 -> {
                            val pulse = (1 + sin(step) * 0.14).toFloat()
                            item.scaleX = pulse; item.scaleY = pulse
                        }
                        2 -> {
                            item.translationX = (cos(step) * size * 0.10).toFloat()
                            item.translationY = (sin(step) * size * 0.10).toFloat()
                        }
                        3 -> item.translationY = (sin(step) * size * 0.17).toFloat()
                    }
                }
            }
            start()
        }
    }

    fun stopMotion() {
        motion?.cancel()
        motion = null
        items.forEach { it.scaleX = 1f; it.scaleY = 1f; it.translationX = 0f; it.translationY = 0f }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        reducedMotion = runCatching { StoreStream.getAccessibility().isReducedMotionEnabled() }.getOrDefault(false)
        emojiAnimations = runCatching { StoreStream.getUserSettings().getIsAnimatedEmojisEnabled() }.getOrDefault(false)
        accessibility = runCatching { StoreStream.getAccessibility().observeReducedMotionEnabled()
            .observeOn(AndroidSchedulers.mainThread()).subscribe { value ->
                reducedMotion = value; stopMotion(); renderEmoji(); startMotion()
            } }.getOrNull()
        animations = runCatching { StoreStream.getUserSettings().observeIsAnimatedEmojisEnabled()
            .observeOn(AndroidSchedulers.mainThread()).subscribe { value ->
                emojiAnimations = value; renderEmoji()
            } }.getOrNull()
        renderEmoji()
        startMotion()
    }

    override fun onWindowFocusChanged(hasWindowFocus: Boolean) {
        super.onWindowFocusChanged(hasWindowFocus)
        renderEmoji()
        if (hasWindowFocus) startMotion() else stopMotion()
    }

    override fun onVisibilityChanged(changedView: View, visibility: Int) {
        super.onVisibilityChanged(changedView, visibility)
        // Android can call this while the superclass is being constructed.
        if (isAttachedToWindow) { renderEmoji(); if (isShown) startMotion() else stopMotion() }
    }

    override fun onDetachedFromWindow() {
        accessibility?.unsubscribe(); accessibility = null
        animations?.unsubscribe(); animations = null
        stopMotion()
        super.onDetachedFromWindow()
    }
}
