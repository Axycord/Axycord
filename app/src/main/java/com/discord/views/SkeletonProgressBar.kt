package com.discord.views

import android.animation.ValueAnimator
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.Shader
import android.graphics.drawable.Animatable
import android.graphics.drawable.Drawable
import android.provider.Settings
import android.util.AttributeSet
import android.view.View
import android.view.animation.LinearInterpolator
import android.widget.ProgressBar
import androidx.core.graphics.ColorUtils
import com.discord.R
import com.discord.stores.StoreStream
import com.discord.utilities.color.ColorCompat
import com.google.android.material.theme.MaterialComponentsViewInflater

/** Keeps the ProgressBar API/bindings and determinate behavior; replaces its waiting drawable. */
class SkeletonProgressBar @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = android.R.attr.progressBarStyle,
) : ProgressBar(context, attrs, defStyleAttr) {
    private val skeleton = SkeletonDrawable(context)

    init {
        (indeterminateDrawable as? Animatable)?.stop()
        indeterminateDrawable = skeleton
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val density = resources.displayMetrics.density
        val width = MeasureSpec.getSize(widthMeasureSpec)
        val heightMode = MeasureSpec.getMode(heightMeasureSpec)
        val height = if (heightMode == MeasureSpec.UNSPECIFIED) (176 * density).toInt() else MeasureSpec.getSize(heightMeasureSpec)
        if (isIndeterminate && heightMode != MeasureSpec.EXACTLY && width >= 200 * density && height >= 160 * density) {
            setMeasuredDimension(
                resolveSize((320 * density).toInt() + paddingLeft + paddingRight, widthMeasureSpec),
                resolveSize((176 * density).toInt() + paddingTop + paddingBottom, heightMeasureSpec),
            )
        } else {
            super.onMeasure(widthMeasureSpec, heightMeasureSpec)
        }
    }

    override fun onDetachedFromWindow() {
        skeleton.stop()
        super.onDetachedFromWindow()
    }
}

/** Material still creates the other themed controls exactly as before. */
class SkeletonViewInflater : MaterialComponentsViewInflater() {
    override fun createView(context: Context, name: String, attrs: AttributeSet): View? = when (name) {
        "ProgressBar", "android.widget.ProgressBar" -> SkeletonProgressBar(context, attrs)
        else -> super.createView(context, name, attrs)
    }
}

private class SkeletonDrawable(context: Context) : Drawable(), Animatable {
    private val density = context.resources.displayMetrics.density
    private val resolver = context.applicationContext.contentResolver
    private val base = ColorCompat.getThemedColor(context, R.attr.colorInteractiveMuted)
    private val highlight = ColorUtils.blendARGB(base, ColorCompat.getThemedColor(context, R.attr.colorTextNormal), 0.35f)
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val matrix = Matrix()
    private var bones: List<SkeletonLayout.Bone> = emptyList()
    private var phase = 0f
    private var tint: ColorStateList? = null
    private var tintMode: PorterDuff.Mode? = PorterDuff.Mode.SRC_IN
    private var explicitFilter: ColorFilter? = null
    private val animator = ValueAnimator.ofFloat(0f, 1f).apply {
        duration = 1300
        repeatCount = ValueAnimator.INFINITE
        interpolator = LinearInterpolator()
        addUpdateListener {
            if (reducedMotion()) stop() else {
                phase = it.animatedValue as Float
                invalidateSelf()
            }
        }
    }

    override fun getIntrinsicWidth() = (320 * density).toInt()
    override fun getIntrinsicHeight() = (176 * density).toInt()

    override fun onBoundsChange(bounds: Rect) {
        bones = SkeletonLayout.bones(bounds.width().toFloat(), bounds.height().toFloat(), density, layoutDirection == View.LAYOUT_DIRECTION_RTL)
        val width = bounds.width().coerceAtLeast(1).toFloat()
        paint.shader = LinearGradient(-width * 0.35f, 0f, width * 0.35f, 0f,
            intArrayOf(ColorUtils.setAlphaComponent(base, 120), ColorUtils.setAlphaComponent(highlight, 170), ColorUtils.setAlphaComponent(base, 120)),
            floatArrayOf(0f, 0.5f, 1f), Shader.TileMode.CLAMP)
    }

    override fun onLayoutDirectionChanged(layoutDirection: Int): Boolean {
        onBoundsChange(bounds)
        invalidateSelf()
        return true
    }

    override fun draw(canvas: Canvas) {
        matrix.setTranslate(bounds.width() * (phase * 2 - 0.5f), 0f)
        paint.shader?.setLocalMatrix(matrix)
        val checkpoint = canvas.save()
        canvas.translate(bounds.left.toFloat(), bounds.top.toFloat())
        bones.forEach { bone -> canvas.drawRoundRect(bone.x, bone.y, bone.x + bone.width, bone.y + bone.height, bone.radius, bone.radius, paint) }
        canvas.restoreToCount(checkpoint)
    }

    override fun start() {
        if (!animator.isStarted && isVisible && !reducedMotion() &&
            Settings.Global.getFloat(resolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) != 0f) animator.start()
    }

    override fun stop() {
        animator.cancel()
        phase = 0f
        invalidateSelf()
    }

    override fun isRunning() = animator.isRunning
    override fun setVisible(visible: Boolean, restart: Boolean): Boolean {
        if (!visible) stop()
        return super.setVisible(visible, restart)
    }
    override fun setAlpha(alpha: Int) { paint.alpha = alpha; invalidateSelf() }
    override fun getAlpha() = paint.alpha
    override fun setColorFilter(colorFilter: ColorFilter?) { explicitFilter = colorFilter; updateTint() }
    override fun setTintList(tint: ColorStateList?) { this.tint = tint; updateTint() }
    override fun setTintMode(tintMode: PorterDuff.Mode?) { this.tintMode = tintMode; updateTint() }
    override fun isStateful() = tint?.isStateful == true
    override fun onStateChange(state: IntArray): Boolean { updateTint(); return true }

    private fun updateTint() {
        paint.colorFilter = explicitFilter ?: tint?.let { colors ->
            tintMode?.let { mode -> PorterDuffColorFilter(colors.getColorForState(state, colors.defaultColor), mode) }
        }
        invalidateSelf()
    }
    @Suppress("DEPRECATION")
    override fun getOpacity() = PixelFormat.TRANSLUCENT

    private fun reducedMotion() = runCatching { StoreStream.getAccessibility().isReducedMotionEnabled() }.getOrDefault(true)
}
