package com.discord.utilities.view.recycler

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.os.Build
import android.util.AttributeSet
import android.view.View
import androidx.core.view.ViewCompat
import androidx.core.widget.NestedScrollView
import androidx.dynamicanimation.animation.FloatValueHolder
import androidx.dynamicanimation.animation.SpringAnimation
import com.discord.utilities.accessibility.AccessibilityUtils
import kotlin.math.abs

internal fun scrollBounceMotionEnabled(): Boolean =
    (Build.VERSION.SDK_INT < Build.VERSION_CODES.O || ValueAnimator.areAnimatorsEnabled()) &&
        !runCatching { AccessibilityUtils.isReducedMotionEnabled() }.getOrDefault(false)

/**
 * The chat list's rubber band for vertical pages with static content. Observe only the
 * leftover scroll after the sheet, app bar or other parent has had its chance to consume it.
 * Drawing the offset leaves scroll positions, nested scroll coordinates and layout alone.
 */
open class BounceNestedScrollView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0,
) : NestedScrollView(context, attrs, defStyleAttr) {
    private val bounceEnabled = overScrollMode != View.OVER_SCROLL_NEVER
    private var pulled = 0f
    private var userFling = false
    private val offset = FloatValueHolder()
    internal val bounceOffset: Float get() = offset.value
    private val returnSpring = SpringAnimation(offset).apply {
        spring = BounceEdgeEffectFactory.returnSpringForce()
        addUpdateListener { _, _, _ -> postInvalidateOnAnimation() }
    }

    init {
        // The custom transform replaces the stock glow or stretch.
        overScrollMode = View.OVER_SCROLL_NEVER
    }

    override fun dispatchNestedScroll(
        dxConsumed: Int, dyConsumed: Int, dxUnconsumed: Int, dyUnconsumed: Int,
        offsetInWindow: IntArray?, type: Int, consumed: IntArray,
    ) {
        val parentBefore = consumed[1]
        super.dispatchNestedScroll(dxConsumed, dyConsumed, dxUnconsumed, dyUnconsumed, offsetInWindow, type, consumed)
        if (!bounceEnabled) return
        if (!scrollBounceMotionEnabled()) {
            resetBounce()
            return
        }
        val remainder = remainingEdgeDelta(dyUnconsumed, consumed[1] - parentBefore)
        val scrollable = canScrollVertically(-1) || canScrollVertically(1)
        if (remainder == 0 || !scrollable || height <= 0) {
            if (pulled != 0f) releaseBounce()
            return
        }

        val dimension = height.toFloat()
        when {
            type == ViewCompat.TYPE_TOUCH -> {
                returnSpring.cancel()
                val direction = if (remainder < 0) 1f else -1f
                val previousPull = if (bounceOffset * direction > 0f) {
                    if (pulled == 0f) BounceEdgeEffectFactory.unband(abs(bounceOffset), dimension) else pulled
                } else 0f
                pulled = (previousPull + abs(remainder.toFloat())).coerceAtMost(dimension)
                offset.value = direction * BounceEdgeEffectFactory.rubberBand(pulled, dimension)
                postInvalidateOnAnimation()
            }
            userFling -> {
                // Nested scroll reports distance for this frame, not the private scroller velocity.
                // Carry a bounded impulse into the same return spring; never jolt a short page.
                userFling = false
                returnSpring.cancel()
                pulled = 0f
                val velocity = (-remainder.toFloat() * 60f).coerceIn(-dimension * 2f, dimension * 2f)
                returnSpring.setStartVelocity(velocity).start()
            }
        }
    }

    override fun fling(velocityY: Int) {
        super.fling(velocityY)
        userFling = velocityY != 0
    }

    override fun stopNestedScroll(type: Int) {
        super.stopNestedScroll(type)
        if (type == ViewCompat.TYPE_TOUCH) {
            if (pulled != 0f) releaseBounce()
        } else {
            userFling = false
        }
    }

    override fun dispatchDraw(canvas: Canvas) {
        if (bounceOffset == 0f) {
            super.dispatchDraw(canvas)
        } else {
            val saved = canvas.save()
            canvas.clipRect(scrollX, scrollY, scrollX + width, scrollY + height)
            canvas.translate(0f, bounceOffset)
            super.dispatchDraw(canvas)
            canvas.restoreToCount(saved)
        }
    }

    override fun onDetachedFromWindow() {
        resetBounce()
        userFling = false
        super.onDetachedFromWindow()
    }

    private fun releaseBounce() {
        pulled = 0f
        if (bounceOffset != 0f && !returnSpring.isRunning) returnSpring.setStartVelocity(0f).start()
    }

    private fun resetBounce() {
        pulled = 0f
        returnSpring.cancel()
        if (bounceOffset != 0f) {
            offset.value = 0f
            postInvalidateOnAnimation()
        }
    }

    internal companion object {
        fun remainingEdgeDelta(unconsumed: Int, parentConsumed: Int): Int =
            unconsumed - if (unconsumed < 0) parentConsumed.coerceIn(unconsumed, 0)
            else parentConsumed.coerceIn(0, unconsumed)
    }
}
