package com.discord.widgets.settings

import android.content.res.ColorStateList
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.res.ResourcesCompat
import androidx.fragment.app.FragmentManager
import com.discord.R
import com.discord.api.user.TypingIndicatorEmoji
import com.discord.api.user.TypingIndicatorStyle
import com.discord.app.AppBottomSheet
import com.discord.databinding.WidgetTypingIndicatorChoicesBinding
import com.discord.utilities.color.ColorCompat
import com.discord.views.typing.TypingIndicatorEmojiRow
import com.discord.views.typing.TypingIndicatorPresentation

/** Theme-aware native choices, with a real animated sample beside each animation. */
class WidgetTypingIndicatorChoiceSheet : AppBottomSheet() {
    override fun getContentViewResId() = R.layout.widget_typing_indicator_choices

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        val binding = WidgetTypingIndicatorChoicesBinding.bind(view)
        val animation = requireArguments().getBoolean(ARG_ANIMATION)
        val selected = requireArguments().getInt(ARG_SELECTED)
        val values = requireArguments().getIntArray(ARG_VALUES) ?: intArrayOf()
        val draft = requireArguments().getSerializable(ARG_STYLE) as? TypingIndicatorStyle ?: TypingIndicatorStyle.DEFAULT
        val samples = draft.displayEmojis.ifEmpty {
            listOf("\uD83D\uDE0E", "\u2728", "\uD83D\uDC96").map { TypingIndicatorEmoji(unicodeEmoji = it) }
        }
        binding.typingChoiceTitle.setText(if (animation) R.string.axycord_typing_animation else R.string.axycord_typing_text)
        val accent = ColorCompat.getThemedColor(requireContext(), R.attr.colorTextLink)
        val foreground = ColorCompat.getThemedColor(requireContext(), R.attr.colorTextNormal)
        val secondary = ColorCompat.getThemedColor(requireContext(), R.attr.colorBackgroundSecondary)
        val border = ColorCompat.getThemedColor(requireContext(), R.attr.colorBackgroundModifierAccent)
        val scroll = binding.typingChoiceRows.parent as View
        scroll.layoutParams = scroll.layoutParams.apply {
            height = if (values.size > 7) (resources.displayMetrics.heightPixels * 0.55f).toInt() else -2
        }
        values.forEach { value ->
            val active = selected == value
            val row = LinearLayout(requireContext()).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                minimumHeight = dp(54)
                setPadding(dp(16), dp(10), dp(14), dp(10))
                val shape = GradientDrawable().apply {
                    cornerRadius = dp(14).toFloat()
                    setColor(secondary)
                    setStroke(dp(if (active) 2 else 1), if (active) accent else border)
                }
                background = RippleDrawable(ColorStateList.valueOf(border), shape, null)
                isSelected = active
                isFocusable = true
            }
            val label = TextView(requireContext()).apply {
                text = if (animation) TypingIndicatorPresentation.animation(context, value)
                    else TypingIndicatorPresentation.shortStatus(context, value)
                textSize = 16f
                typeface = ResourcesCompat.getFont(context, R.font.whitney_semibold)
                setTextColor(if (active) accent else foreground)
            }
            row.addView(label, LinearLayout.LayoutParams(0, -2, 1f))
            if (animation) {
                row.addView(TypingIndicatorEmojiRow(requireContext()).apply {
                    bind(TypingIndicatorStyle(samples, value, draft.suggestion))
                }, LinearLayout.LayoutParams(-2, dp(32)).apply { marginEnd = dp(12) })
            }
            row.addView(TextView(requireContext()).apply {
                text = if (active) "\u2713" else ""
                gravity = Gravity.CENTER
                textSize = 22f
                setTextColor(accent)
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            }, LinearLayout.LayoutParams(dp(24), -2))
            row.contentDescription = label.text
            row.setOnClickListener {
                parentFragmentManager.setFragmentResult(RESULT, Bundle().apply {
                    putBoolean(ARG_ANIMATION, animation); putInt(ARG_SELECTED, value)
                })
                dismiss()
            }
            binding.typingChoiceRows.addView(row, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(8) })
        }
    }

    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()

    companion object {
        internal const val RESULT = "axycord_typing_choice"
        internal const val ARG_ANIMATION = "animation"
        internal const val ARG_SELECTED = "selected"
        private const val ARG_VALUES = "values"
        private const val ARG_STYLE = "style"

        internal fun show(manager: FragmentManager, animation: Boolean, selected: Int, values: IntArray, style: TypingIndicatorStyle) {
            if (manager.isStateSaved || manager.findFragmentByTag(RESULT) != null) return
            WidgetTypingIndicatorChoiceSheet().apply {
                arguments = Bundle().apply {
                    putBoolean(ARG_ANIMATION, animation); putInt(ARG_SELECTED, selected); putIntArray(ARG_VALUES, values)
                    putSerializable(ARG_STYLE, style)
                }
            }.show(manager, RESULT)
        }
    }
}
