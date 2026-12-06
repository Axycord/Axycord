package com.discord.player

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Typeface
import android.text.TextUtils
import android.text.format.DateUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.widget.AppCompatImageButton
import androidx.core.content.res.ResourcesCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.discord.R
import com.discord.panels.PanelState
import com.discord.stores.StoreStream
import com.discord.utilities.channel.ChannelSelector
import com.discord.utilities.color.ColorCompat
import rx.Observable
import rx.Subscription
import rx.android.schedulers.AndroidSchedulers

/** Playback stays in the service. This bar appears above the header outside the source chat. */
internal class VoiceMessageMiniPlayer(context: Context) : LinearLayout(context) {
    private val play = AppCompatImageButton(context)
    private val label = TextView(context)
    private var subscription: Subscription? = null
    private var shown = false

    init {
        orientation = HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        visibility = GONE
        elevation = dp(4).toFloat()
        setBackgroundColor(color(R.attr.colorBackgroundSecondary))
        fun action(icon: Int, description: Int, run: () -> Unit) = AppCompatImageButton(context).apply {
            setImageResource(icon)
            contentDescription = context.getString(description)
            setBackgroundColor(android.graphics.Color.TRANSPARENT)
            imageTintList = ColorStateList.valueOf(color(R.attr.colorInteractiveActive))
            setOnClickListener { run() }
        }
        play.apply {
            setBackgroundColor(android.graphics.Color.TRANSPARENT)
            imageTintList = ColorStateList.valueOf(color(R.attr.colorInteractiveActive))
            setOnClickListener { VoiceMessagePlayback.command(context, VoiceMessagePlaybackService.TOGGLE) }
        }
        addView(play, LayoutParams(dp(48), dp(48)))
        label.apply {
            typeface = context.voiceMessageFont()
            textSize = 16f
            setTextColor(color(R.attr.colorTextNormal))
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            gravity = Gravity.CENTER
        }
        addView(label, LayoutParams(0, dp(48), 1f))
        addView(action(R.drawable.ic_reply_24dp, R.string.jump_to_message) {
            if (VoiceMessagePlayback.sourceChannelId != 0L) {
                ChannelSelector.getInstance().findAndSet(context, VoiceMessagePlayback.sourceChannelId)
                StoreStream.getNavigation().setLeftPanelState(PanelState.Closed)
                StoreStream.getNavigation().setNavigationPanelAction(com.discord.stores.StoreNavigation.PanelAction.CLOSE)
            }
        }, LayoutParams(dp(48), dp(48)))
        addView(action(R.drawable.ic_close_24dp, R.string.stop) {
            VoiceMessagePlayback.command(context, VoiceMessagePlaybackService.STOP)
        }, LayoutParams(dp(48), dp(48)))
        ViewCompat.setOnApplyWindowInsetsListener(this) { _, insets ->
            (layoutParams as? FrameLayout.LayoutParams)?.let { params ->
                val top = insets.getInsets(WindowInsetsCompat.Type.systemBars()).top
                if (params.topMargin != top) { params.topMargin = top; layoutParams = params }
            }
            insets
        }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        subscription = Observable.combineLatest(
            VoiceMessagePlayback.states,
            StoreStream.getChannelsSelected().observeId(),
            StoreStream.getNavigation().observeLeftPanelState(),
            VoiceMessagePlayback.homeVisible,
        ) { state, channelId, panel, home ->
            state to (state.attachmentId != 0L && !(home && panel == PanelState.Closed &&
                channelId == VoiceMessagePlayback.sourceChannelId))
        }.observeOn(AndroidSchedulers.mainThread()).subscribe { (state, visible) ->
            showBar(visible)
            play.setImageResource(if (state.playing) R.drawable.ic_pause_24dp else R.drawable.ic_play_arrow_24dp)
            play.contentDescription = context.getString(if (state.playing) R.string.pause else R.string.play)
            label.text = VoiceMessagePlayback.sourceName.ifBlank { context.getString(R.string.axycord_voice_message) } +
                " · " + DateUtils.formatElapsedTime(state.positionMs / 1000)
        }
    }

    private fun showBar(show: Boolean) {
        if (shown == show) return
        shown = show
        animate().cancel()
        val content = (parent as? View)?.findViewById<View>(R.id.app_root)
        val params = content?.layoutParams as? FrameLayout.LayoutParams
        content?.animate()?.cancel()
        if (params != null) {
            params.topMargin = if (show) dp(48) else 0
            content.layoutParams = params
            content.translationY = if (show) -dp(48).toFloat() else dp(48).toFloat()
            content.animate().translationY(0f).setDuration(180).start()
        }
        if (show) {
            visibility = VISIBLE
            translationY = -dp(48).toFloat()
            ViewCompat.requestApplyInsets(this)
            animate().translationY(0f).setDuration(180).start()
        } else {
            animate().translationY(-dp(48).toFloat()).setDuration(180).withEndAction { visibility = GONE }.start()
        }
    }

    override fun onDetachedFromWindow() {
        subscription?.unsubscribe()
        subscription = null
        animate().cancel()
        super.onDetachedFromWindow()
    }

    private fun color(attr: Int) = ColorCompat.getThemedColor(context, attr)
    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()

    companion object {
        fun attach(root: FrameLayout) {
            root.addView(VoiceMessageMiniPlayer(root.context), FrameLayout.LayoutParams(
                LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT, Gravity.TOP,
            ))
        }
    }
}

internal fun Context.voiceMessageFont(): Typeface? {
    val value = TypedValue()
    val font = if (theme.resolveAttribute(R.attr.font_primary_normal, value, true) && value.resourceId != 0) value.resourceId else R.font.whitney_medium
    return runCatching { ResourcesCompat.getFont(this, font) }.getOrNull()
        ?: ResourcesCompat.getFont(this, R.font.whitney_medium)
}
