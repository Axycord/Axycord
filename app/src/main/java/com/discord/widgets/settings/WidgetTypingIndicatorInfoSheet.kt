package com.discord.widgets.settings

import android.os.Bundle
import android.view.View
import androidx.fragment.app.FragmentManager
import com.discord.R
import com.discord.api.user.TypingIndicatorStyle
import com.discord.app.AppBottomSheet
import com.discord.databinding.WidgetTypingIndicatorInfoBinding
import com.discord.views.typing.TypingIndicatorPresentation

/** The same entry point offered when another person's custom indicator is tapped. */
class WidgetTypingIndicatorInfoSheet : AppBottomSheet() {
    override fun getContentViewResId() = R.layout.widget_typing_indicator_info

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        val binding = WidgetTypingIndicatorInfoBinding.bind(view)
        val style = requireArguments().getSerializable(STYLE) as? TypingIndicatorStyle
        binding.typingInfoText.text = TypingIndicatorPresentation.status(requireContext(),
            requireArguments().getString(NAME).orEmpty(), style?.suggestion ?: 0)
        val custom = binding.typingInfoEmoji.bind(style)
        binding.typingInfoDots.visibility = if (custom) View.GONE else View.VISIBLE
        if (!custom) binding.typingInfoDots.start()
        binding.typingInfoCheck.setOnClickListener {
            SettingsNavigation.launch(requireContext(), WidgetSettingsTypingIndicator::class.java)
            dismiss()
        }
    }

    companion object {
        private const val NAME = "name"
        private const val STYLE = "style"
        private const val TAG = "typing_indicator_info"
        internal fun show(manager: FragmentManager, name: String, style: TypingIndicatorStyle) {
            if (manager.isStateSaved || manager.findFragmentByTag(TAG) != null) return
            WidgetTypingIndicatorInfoSheet().apply {
                arguments = Bundle().apply {
                    putString(NAME, name); putSerializable(STYLE, style)
                }
            }.show(manager, TAG)
        }
    }
}
