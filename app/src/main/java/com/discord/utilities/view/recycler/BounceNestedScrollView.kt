package com.discord.utilities.view.recycler

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.os.Build
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import android.widget.ScrollView
import androidx.core.view.ViewCompat
import androidx.core.widget.NestedScrollView
import androidx.dynamicanimation.animation.FloatValueHolder
import androidx.dynamicanimation.animation.SpringAnimation
import com.discord.utilities.accessibility.AccessibilityUtils
import kotlin.math.abs

internal fun scrollBounceMotionEnabled(): Boolean =
    (Build.VERSION.SDK_INT < Build.VERSION_CODES.O || ValueAnimator.areAnimatorsEnabled()) &&
        !runCatching { AccessibilityUtils.isReducedMotionEnabled() }.getOrDefault(false)

// Shared styles disable the native glow; only a layout's explicit opt-out disables the custom spring.
private fun AttributeSet?.disablesPageBounce(): Boolean =
    this?.getAttributeIntValue("http://schemas.android.com/apk/res/android", "overScrollMode", -1) ==
        View.OVER_SCROLL_NEVER

/** Rubber band for page content; the draw transform leaves layout and scroll state alone. */
private class PageScrollSpring(private val view: View) {
    private var pulled = 0f
    private val holder = FloatValueHolder()
    val offset: Float get() = holder.value
    private val animation = SpringAnimation(holder).apply {
        spring = BounceEdgeEffectFactory.returnSpringForce()
        addUpdateListener { _, _, _ -> view.postInvalidateOnAnimation() }
    }

    fun drive(remainder: Int, isTouch: Boolean, fling: Boolean): Boolean {
        if (!scrollBounceMotionEnabled()) {
            reset()
            return false
        }
        val dimension = view.height.toFloat()
        if (remainder == 0 || dimension <= 0f ||
            !(view.canScrollVertically(-1) || view.canScrollVertically(1))) {
            if (pulled != 0f) release()
            return false
        }
        if (isTouch) {
            animation.cancel()
            val direction = if (remainder < 0) 1f else -1f
            val previousPull = if (offset * direction > 0f) {
                if (pulled == 0f) BounceEdgeEffectFactory.unband(abs(offset), dimension) else pulled
            } else 0f
            pulled = (previousPull + abs(remainder.toFloat())).coerceAtMost(dimension)
            holder.value = direction * BounceEdgeEffectFactory.rubberBand(pulled, dimension)
            view.postInvalidateOnAnimation()
        } else if (fling) {
            animation.cancel()
            pulled = 0f
            val velocity = (-remainder.toFloat() * 60f).coerceIn(-dimension * 2f, dimension * 2f)
            animation.setStartVelocity(velocity).start()
            return true
        }
        return false
    }

    fun release() {
        pulled = 0f
        if (offset != 0f && !animation.isRunning) animation.setStartVelocity(0f).start()
    }

    fun reset() {
        pulled = 0f
        animation.cancel()
        if (offset != 0f) {
            holder.value = 0f
            view.postInvalidateOnAnimation()
        }
    }

    inline fun draw(canvas: Canvas, drawContent: () -> Unit) {
        if (offset == 0f) drawContent() else {
            val saved = canvas.save()
            canvas.clipRect(view.scrollX, view.scrollY, view.scrollX + view.width, view.scrollY + view.height)
            canvas.translate(0f, offset)
            try { drawContent() } finally { canvas.restoreToCount(saved) }
        }
    }
}

/** Use the portion of an AndroidX scroll gesture not consumed by an app bar or sheet. */
open class BounceNestedScrollView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0,
) : NestedScrollView(context, attrs, defStyleAttr) {
    private val effect = if (attrs.disablesPageBounce()) null else PageScrollSpring(this)
    private var userFling = false
    internal val bounceOffset: Float get() = effect?.offset ?: 0f

    init { overScrollMode = View.OVER_SCROLL_NEVER }

    override fun dispatchNestedScroll(
        dxConsumed: Int, dyConsumed: Int, dxUnconsumed: Int, dyUnconsumed: Int,
        offsetInWindow: IntArray?, type: Int, consumed: IntArray,
    ) {
        val parentBefore = consumed[1]
        super.dispatchNestedScroll(dxConsumed, dyConsumed, dxUnconsumed, dyUnconsumed, offsetInWindow, type, consumed)
        val remainder = remainingEdgeDelta(dyUnconsumed, consumed[1] - parentBefore)
        if (effect?.drive(remainder, type == ViewCompat.TYPE_TOUCH, userFling) == true) userFling = false
    }

    override fun fling(velocityY: Int) {
        super.fling(velocityY)
        userFling = velocityY != 0
    }

    override fun stopNestedScroll(type: Int) {
        super.stopNestedScroll(type)
        if (type == ViewCompat.TYPE_TOUCH) effect?.release() else userFling = false
    }

    override fun dispatchDraw(canvas: Canvas) {
        val spring = effect
        if (spring == null) super.dispatchDraw(canvas)
        else spring.draw(canvas) { super.dispatchDraw(canvas) }
    }

    override fun onDetachedFromWindow() {
        effect?.reset()
        userFling = false
        super.onDetachedFromWindow()
    }

    internal companion object {
        fun remainingEdgeDelta(unconsumed: Int, parentConsumed: Int): Int =
            unconsumed - if (unconsumed < 0) parentConsumed.coerceIn(unconsumed, 0)
            else parentConsumed.coerceIn(0, unconsumed)
    }
}

/** Keep the framework ScrollView type for recovered view bindings (e.g. Notifications). */
class BounceScrollView(context: Context, attrs: AttributeSet?) : ScrollView(context, attrs) {
    private val effect = if (attrs.disablesPageBounce()) null else PageScrollSpring(this)
    private var userFling = false
    internal val bounceOffset: Float get() = effect?.offset ?: 0f

    init { overScrollMode = View.OVER_SCROLL_NEVER }

    override fun dispatchNestedScroll(
        dxConsumed: Int, dyConsumed: Int, dxUnconsumed: Int, dyUnconsumed: Int, offsetInWindow: IntArray?,
    ): Boolean {
        val handled = super.dispatchNestedScroll(dxConsumed, dyConsumed, dxUnconsumed, dyUnconsumed, offsetInWindow)
        // Platform ScrollView exposes only whether it dispatched to a parent, not the consumed
        // distance. Let that parent own the gesture rather than showing two competing effects.
        effect?.drive(if (handled) 0 else dyUnconsumed, isTouch = true, fling = false)
        return handled
    }

    override fun overScrollBy(
        deltaX: Int, deltaY: Int, scrollX: Int, scrollY: Int, scrollRangeX: Int, scrollRangeY: Int,
        maxOverScrollX: Int, maxOverScrollY: Int, isTouchEvent: Boolean,
    ): Boolean {
        val clamped = super.overScrollBy(deltaX, deltaY, scrollX, scrollY, scrollRangeX, scrollRangeY,
            maxOverScrollX, maxOverScrollY, isTouchEvent)
        if (!isTouchEvent && userFling && scrollRangeY > 0) {
            val next = scrollY.toLong() + deltaY
            val remainder = (next - next.coerceIn(0L, scrollRangeY.toLong())).toInt()
            if (effect?.drive(remainder, isTouch = false, fling = true) == true) userFling = false
        }
        return clamped
    }

    override fun fling(velocityY: Int) {
        super.fling(velocityY)
        userFling = velocityY != 0
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (event.actionMasked == MotionEvent.ACTION_DOWN) userFling = false
        val handled = super.onTouchEvent(event)
        if (event.actionMasked == MotionEvent.ACTION_UP || event.actionMasked == MotionEvent.ACTION_CANCEL) {
            effect?.release()
        }
        return handled
    }

    override fun stopNestedScroll() {
        super.stopNestedScroll()
        effect?.release()
    }

    override fun dispatchDraw(canvas: Canvas) {
        val spring = effect
        if (spring == null) super.dispatchDraw(canvas)
        else spring.draw(canvas) { super.dispatchDraw(canvas) }
    }

    override fun onDetachedFromWindow() {
        effect?.reset()
        userFling = false
        super.onDetachedFromWindow()
    }
}
