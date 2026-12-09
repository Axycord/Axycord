package com.discord.widgets.settings

import android.os.Bundle
import android.view.View
import androidx.fragment.app.FragmentManager
import com.discord.R
import com.discord.app.AppBottomSheet
import com.discord.databinding.WidgetFeatureFlagOptionsBinding
import com.discord.utilities.feature.FeatureFlags

/** Small, restorable editor for flags whose additional options fit on one settings row. */
internal class WidgetFeatureFlagOptions : AppBottomSheet() {
    enum class Option { TAP_TAP, DATA_SAVER }

    override fun getContentViewResId() = R.layout.widget_feature_flag_options

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        val binding = WidgetFeatureFlagOptionsBinding.bind(view)
        when (argumentsOrDefault.getString(ARG_OPTION)) {
            Option.TAP_TAP.name -> {
                binding.featureOptionsTitle.setText(R.string.feature_tap_tap)
                binding.featureOptionsSwitch.apply {
                    setText(getString(R.string.feature_tap_tap_reply_own))
                    setSubtext(getString(R.string.feature_tap_tap_reply_own_description))
                    isChecked = FeatureFlags.tapTapReplyOwnEnabled()
                    setOnCheckedListener(FeatureFlags::setTapTapReplyOwnEnabled)
                }
            }
            Option.DATA_SAVER.name -> {
                binding.featureOptionsTitle.setText(R.string.feature_data_saver)
                binding.featureOptionsSwitch.apply {
                    setText(getString(R.string.feature_data_saver_metered_only))
                    setSubtext(getString(R.string.feature_data_saver_metered_only_description))
                    isChecked = FeatureFlags.dataSaverMeteredOnly()
                    setOnCheckedListener(FeatureFlags::setDataSaverMeteredOnly)
                }
            }
            else -> dismiss()
        }
    }

    companion object {
        private const val ARG_OPTION = "feature_flag_option"
        fun show(manager: FragmentManager, option: Option) {
            WidgetFeatureFlagOptions().apply {
                arguments = Bundle().apply { putString(ARG_OPTION, option.name) }
            }.show(manager, WidgetFeatureFlagOptions::class.java.simpleName)
        }
    }
}
