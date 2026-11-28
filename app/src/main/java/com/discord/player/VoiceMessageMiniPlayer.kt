package com.discord.player

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.text.TextUtils
import android.text.format.DateUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import androidx.appcompat.widget.AppCompatImageButton
import androidx.appcompat.widget.AppCompatSeekBar
import androidx.core.content.res.ResourcesCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.discord.R
import com.discord.utilities.color.ColorCompat
import rx.Subscription
import rx.android.schedulers.AndroidSchedulers

/** An in-app overlay; it never owns playback or changes the underlying chat layout. */
internal class VoiceMessageMiniPlayer(context: Context) : LinearLayout(context) {
    private val play = AppCompatImageButton(context)
    private val label = TextView(context)
    private val speed = TextView(context)
    private val seek = AppCompatSeekBar(context)
    private var subscription: Subscription? = null
    private var seeking = false
    private var seekAttachmentId = 0L

    init {
        orientation = VERTICAL
        visibility = GONE
        elevation = dp(6).toFloat()
        setPadding(dp(8), dp(2), dp(8), dp(2))
        background = GradientDrawable().apply {
            cornerRadius = dp(12).toFloat()
            setColor(color(R.attr.colorBackgroundSecondary))
            setStroke(dp(1), color(R.attr.colorInteractiveMuted))
        }
        val controls = LinearLayout(context).apply { gravity = Gravity.CENTER_VERTICAL }
        controls.addView(play, LayoutParams(dp(40), dp(40)))
        label.apply {
            typeface = context.voiceMessageFont()
            textSize = 13f
            setTextColor(color(R.attr.colorTextNormal))
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }
        controls.addView(label, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
        speed.apply {
            typeface = context.voiceMessageFont()
            textSize = 14f
            gravity = Gravity.CENTER
            setTextColor(color(R.attr.colorInteractiveActive))
            setOnClickListener {
                val rates = floatArrayOf(0.75f, 1f, 1.5f, 2f)
                val next = (rates.indexOfFirst { it == VoiceMessagePlayback.state.speed } + 1) % rates.size
                VoiceMessagePlayback.command(context, VoiceMessagePlaybackService.SPEED, speed = rates[next])
            }
        }
        controls.addView(speed, LayoutParams(dp(48), dp(40)))
        val close = AppCompatImageButton(context).apply {
            setImageResource(R.drawable.ic_close_24dp)
            contentDescription = context.getString(R.string.stop)
            setOnClickListener { VoiceMessagePlayback.command(context, VoiceMessagePlaybackService.STOP) }
        }
        controls.addView(close, LayoutParams(dp(40), dp(40)))
        listOf(play, close).forEach {
            it.setBackgroundColor(android.graphics.Color.TRANSPARENT)
            it.imageTintList = ColorStateList.valueOf(color(R.attr.colorInteractiveActive))
        }
        play.setOnClickListener { VoiceMessagePlayback.command(context, VoiceMessagePlaybackService.TOGGLE) }
        addView(controls, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        seek.max = 1000
        seek.progressTintList = ColorStateList.valueOf(color(R.attr.color_brand))
        seek.thumbTintList = ColorStateList.valueOf(color(R.attr.color_brand))
        seek.contentDescription = context.getString(R.string.axycord_voice_message)
        seek.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onStartTrackingTouch(seekBar: SeekBar) {
                seeking = true
                seekAttachmentId = VoiceMessagePlayback.state.attachmentId
            }
            override fun onStopTrackingTouch(seekBar: SeekBar) {
                seeking = false
                if (seekAttachmentId != VoiceMessagePlayback.state.attachmentId) return
                VoiceMessagePlayback.command(context, VoiceMessagePlaybackService.SEEK,
                    position = VoiceMessagePlayback.state.durationMs * seekBar.progress / 1000)
            }
            override fun onProgressChanged(seekBar: SeekBar, progress: Int, fromUser: Boolean) = Unit
        })
        addView(seek, LayoutParams(LayoutParams.MATCH_PARENT, dp(24)))
        ViewCompat.setOnApplyWindowInsetsListener(this) { _, insets ->
            updateInsets(insets)
            insets
        }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        subscription = VoiceMessagePlayback.states.observeOn(AndroidSchedulers.mainThread()).subscribe { state ->
            val nextVisibility = if (state.attachmentId != 0L) VISIBLE else GONE
            if (visibility != nextVisibility) {
                visibility = nextVisibility
                if (visibility == VISIBLE) ViewCompat.requestApplyInsets(this)
            }
            // Before API 30 a sibling may consume insets before this overlay receives them.
            if (visibility == VISIBLE) ViewCompat.getRootWindowInsets(this)?.let(::updateInsets)
            play.setImageResource(if (state.playing) R.drawable.ic_pause_24dp else R.drawable.ic_play_arrow_24dp)
            play.contentDescription = context.getString(if (state.playing) R.string.pause else R.string.play)
            val nextLabel = context.getString(R.string.axycord_voice_message) + " · " + DateUtils.formatElapsedTime(state.positionMs / 1000)
            if (label.text.toString() != nextLabel) label.text = nextLabel
            val nextSpeed = "${state.speed.toString().removeSuffix(".0")}x"
            if (speed.text.toString() != nextSpeed) speed.text = nextSpeed
            if (!seeking) seek.progress = if (state.durationMs > 0) (state.positionMs * 1000 / state.durationMs).toInt() else 0
            seek.isEnabled = state.durationMs > 0
        }
    }

    private fun updateInsets(insets: WindowInsetsCompat) {
        val bottom = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.ime()).bottom + dp(112)
        (layoutParams as? FrameLayout.LayoutParams)?.takeIf { it.bottomMargin != bottom }?.let { params ->
            params.bottomMargin = bottom
            layoutParams = params
        }
    }

    override fun onDetachedFromWindow() {
        subscription?.unsubscribe()
        subscription = null
        super.onDetachedFromWindow()
    }

    private fun color(attr: Int) = ColorCompat.getThemedColor(context, attr)
    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()

    companion object {
        fun attach(root: FrameLayout) {
            root.addView(VoiceMessageMiniPlayer(root.context), FrameLayout.LayoutParams(
                LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT, Gravity.BOTTOM,
            ).apply {
                leftMargin = (8 * root.resources.displayMetrics.density).toInt()
                rightMargin = leftMargin
                bottomMargin = (112 * root.resources.displayMetrics.density).toInt()
            })
        }
    }
}

internal fun Context.voiceMessageFont(): Typeface? {
    val value = TypedValue()
    val font = if (theme.resolveAttribute(R.attr.font_primary_normal, value, true) && value.resourceId != 0) value.resourceId else R.font.whitney_medium
    return runCatching { ResourcesCompat.getFont(this, font) }.getOrNull()
        ?: ResourcesCompat.getFont(this, R.font.whitney_medium)
}
