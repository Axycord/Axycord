package com.discord.widgets.settings

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.view.View
import android.view.Gravity
import android.view.ViewGroup
import android.widget.LinearLayout
import android.util.TypedValue
import android.content.res.ColorStateList
import androidx.appcompat.widget.AppCompatImageButton
import com.discord.utilities.color.ColorCompat
import com.discord.views.CheckedSetting
import com.discord.widgets.chat.input.emoji.WidgetEmojiPickerSheet
import androidx.core.view.isVisible
import com.discord.R
import com.discord.app.AppFragment
import com.discord.app.AppLog
import com.discord.app.AppToast
import com.discord.app.ClientSettingsRestoreActivity
import com.discord.databinding.WidgetSettingsFeatureFlagsBinding
import com.discord.stores.StoreStream
import com.discord.utilities.display.setMaximumRefreshRate
import com.discord.utilities.feature.FeatureFlags
import com.discord.utilities.feature.NativeFeature
import com.discord.utilities.feature.AxycordSettingsBackup
import com.discord.utilities.feature.AxycordSettingsBackupCodec
import com.discord.utilities.feature.PluginSurfaceCustomization.Surface
import com.discord.utilities.rest.RestAPI
import com.discord.utilities.rx.appSubscribe
import com.discord.utilities.rx.restSubscribeOn
import com.discord.utilities.rx.ui
import com.discord.widgets.notice.WidgetNoticeDialog
import com.google.android.material.snackbar.Snackbar
import java.util.concurrent.CancellationException
import rx.Subscription

class WidgetSettingsFeatureFlags : AppFragment(R.layout.widget_settings_feature_flags) {
    private var binding: WidgetSettingsFeatureFlagsBinding? = null
    private var backupRequest: Subscription? = null
    private var backupBusy = false

    private enum class BackupAction(val label: Int, val confirmation: Int) {
        SAVE(R.string.cloud_settings_save, R.string.cloud_settings_save_confirm),
        RESTORE(R.string.cloud_settings_restore, R.string.cloud_settings_restore_confirm),
        CLEAR(R.string.cloud_settings_clear, R.string.cloud_settings_clear_confirm),
    }

    override fun onViewBound(view: View) {
        super.onViewBound(view)
        setActionBarTitle(R.string.feature_flags)
        setActionBarDisplayHomeAsUpEnabled()
        val binding = WidgetSettingsFeatureFlagsBinding.bind(view).also { this.binding = it }
        bindPages(binding)
        binding.settingsFeatureDoubleTapToReact.apply {
            isChecked = FeatureFlags.doubleTapToReactEnabled()
            val gear = addInlineGear(this, R.string.feature_choose_double_tap_emoji) {
                WidgetEmojiPickerSheet.showForDefaultReaction(parentFragmentManager)
            }
            gear.isVisible = isChecked
            setOnCheckedListener { enabled ->
                FeatureFlags.setDoubleTapToReactEnabled(enabled)
                gear.isVisible = enabled
            }
            setLabelTagText(R.string.feature_new_43)
            setLabelTagVisibility(true)
        }
        binding.settingsFeatureRightSwipeToReply.apply {
            isChecked = FeatureFlags.rightSwipeToReplyEnabled()
            setOnCheckedListener(FeatureFlags::setRightSwipeToReplyEnabled)
            setLabelTagText(R.string.feature_new_43)
            setLabelTagVisibility(true)
        }
        binding.settingsFeatureFriendsChatShortcut.apply {
            isChecked = FeatureFlags.friendsChatShortcutEnabled()
            setOnCheckedListener(FeatureFlags::setFriendsChatShortcutEnabled)
            setLabelTagText(R.string.feature_new_43)
            setLabelTagVisibility(true)
        }
        binding.settingsFeatureFriendsCallShortcut.apply {
            isChecked = FeatureFlags.friendsCallShortcutEnabled()
            setOnCheckedListener(FeatureFlags::setFriendsCallShortcutEnabled)
            setLabelTagText(R.string.feature_new_43)
            setLabelTagVisibility(true)
        }
        binding.settingsFeatureComponentsV2Fix.apply {
            isChecked = FeatureFlags.componentsV2FixEnabled()
            setOnCheckedListener { enabled ->
                FeatureFlags.setComponentsV2FixEnabled(enabled)
                Snackbar.make(binding.root, R.string.user_settings_restart_app_mobile, Snackbar.LENGTH_INDEFINITE)
                    .setAction(R.string.bundle_ready_restart) { restartApp(requireContext()) }
                    .show()
            }
        }
        binding.settingsFeatureActiveNow.apply {
            isChecked = FeatureFlags.activeNowEnabled()
            setOnCheckedListener(FeatureFlags::setActiveNowEnabled)
        }
        binding.settingsOpenOrbsShop.isVisible = FeatureFlags.orbsShopEnabled()
        binding.settingsOpenQuests.isVisible = FeatureFlags.questsEnabled()
        binding.settingsFeatureOrbsShop.apply {
            isChecked = FeatureFlags.orbsShopEnabled()
            setOnCheckedListener { enabled ->
                FeatureFlags.setOrbsShopEnabled(enabled)
                binding.settingsOpenOrbsShop.isVisible = enabled
            }
        }
        binding.settingsFeatureQuests.apply {
            isChecked = FeatureFlags.questsEnabled()
            setOnCheckedListener { enabled ->
                FeatureFlags.setQuestsEnabled(enabled)
                binding.settingsOpenQuests.isVisible = enabled
            }
        }
        binding.settingsOpenOrbsShop.setOnClickListener { WidgetAxycordFeature.open(requireContext(), NativeFeature.ORBS_SHOP) }
        binding.settingsOpenQuests.setOnClickListener { WidgetAxycordFeature.open(requireContext(), NativeFeature.QUESTS) }
        binding.settingsFeatureCloudBackup.apply {
            isChecked = FeatureFlags.cloudSettingsBackupEnabled()
            setOnCheckedListener { enabled ->
                FeatureFlags.setCloudSettingsBackupEnabled(enabled)
                if (!enabled) {
                    backupRequest?.unsubscribe()
                    backupRequest = null
                    backupBusy = false
                }
                configureBackup()
            }
        }
        binding.settingsCloudSave.setOnClickListener { confirmBackup(BackupAction.SAVE) }
        binding.settingsCloudRestore.setOnClickListener { confirmBackup(BackupAction.RESTORE) }
        binding.settingsCloudClear.setOnClickListener { confirmBackup(BackupAction.CLEAR) }
        configureBackup()
        binding.settingsFeatureVoiceMessages.apply {
            isChecked = FeatureFlags.voiceMessagesEnabled()
            setOnCheckedListener(FeatureFlags::setVoiceMessagesEnabled)
        }
        binding.settingsFeatureTapTap.apply {
            isChecked = FeatureFlags.tapTapEnabled()
            setOnCheckedListener { enabled ->
                FeatureFlags.setTapTapEnabled(enabled)
                binding.settingsFeatureTapTapReplyOwn.visibility = if (enabled) View.VISIBLE else View.GONE
            }
        }
        binding.settingsFeatureNoReplyPing.apply {
            isChecked = FeatureFlags.noReplyPingEnabled()
            setOnCheckedListener(FeatureFlags::setNoReplyPingEnabled)
        }
        binding.settingsFeatureTapTapReplyOwn.apply {
            visibility = if (FeatureFlags.tapTapEnabled()) View.VISIBLE else View.GONE
            isChecked = FeatureFlags.tapTapReplyOwnEnabled()
            setOnCheckedListener(FeatureFlags::setTapTapReplyOwnEnabled)
        }
        binding.settingsFeatureFetchUncachedUsers.apply {
            isChecked = FeatureFlags.fetchUncachedUsersEnabled()
            setOnCheckedListener(FeatureFlags::setFetchUncachedUsersEnabled)
        }
        binding.settingsFeatureViewProfileImages.apply {
            isChecked = FeatureFlags.viewProfileImagesEnabled()
            setOnCheckedListener(FeatureFlags::setViewProfileImagesEnabled)
        }
        binding.settingsFeatureDisableServerProfiles.apply {
            isChecked = FeatureFlags.disableServerProfilesEnabled()
            setOnCheckedListener(FeatureFlags::setDisableServerProfilesEnabled)
        }
        binding.settingsFeatureTypingUserAvatars.apply {
            isChecked = FeatureFlags.typingUserAvatarsEnabled()
            setOnCheckedListener(FeatureFlags::setTypingUserAvatarsEnabled)
        }
        binding.settingsFeatureWhoReacted.apply {
            isChecked = FeatureFlags.whoReactedEnabled()
            setOnCheckedListener(FeatureFlags::setWhoReactedEnabled)
        }
        binding.settingsFeatureHideSuggestedChannels.apply {
            isChecked = FeatureFlags.hideSuggestedChannelsEnabled()
            setOnCheckedListener(FeatureFlags::setHideSuggestedChannelsEnabled)
        }
        binding.settingsFeatureHideBlockedMessages.apply {
            isChecked = FeatureFlags.hideBlockedMessagesEnabled()
            setOnCheckedListener(FeatureFlags::setHideBlockedMessagesEnabled)
        }
        binding.settingsFeatureFavoritesServer.apply {
            isChecked = com.discord.stores.Favorites.isEnabled()
            setOnCheckedListener(com.discord.stores.Favorites::setEnabled)
        }
        binding.settingsFeatureHideIgnoredMessages.apply {
            isChecked = FeatureFlags.hideIgnoredMessagesEnabled()
            setOnCheckedListener(FeatureFlags::setHideIgnoredMessagesEnabled)
        }
        binding.settingsFeatureLegacyMessageMenu.apply {
            isChecked = FeatureFlags.legacyUiEnabled()
            setOnCheckedListener(FeatureFlags::setLegacyUiEnabled)
        }
        binding.settingsFeatureReadableRoleColors.apply {
            isChecked = FeatureFlags.readableRoleColorsEnabled()
            setOnCheckedListener(FeatureFlags::setReadableRoleColorsEnabled)
        }
        binding.settingsFeatureChatStatusIndicators.apply {
            isChecked = FeatureFlags.chatStatusIndicatorsEnabled()
            setOnCheckedListener(FeatureFlags::setChatStatusIndicatorsEnabled)
        }
        binding.settingsFeatureHeaderStatusIndicators.apply {
            isChecked = FeatureFlags.headerStatusIndicatorsEnabled()
            setOnCheckedListener(FeatureFlags::setHeaderStatusIndicatorsEnabled)
        }
        binding.settingsFeatureMoreGifProviders.apply {
            isChecked = FeatureFlags.moreGifProvidersEnabled()
            setOnCheckedListener(FeatureFlags::setMoreGifProvidersEnabled)
        }
        binding.settingsFeatureGifUrlToInput.apply {
            isChecked = FeatureFlags.gifUrlToInputEnabled()
            setOnCheckedListener(FeatureFlags::setGifUrlToInputEnabled)
        }
        binding.settingsFeatureMediaMosaic.apply {
            isChecked = FeatureFlags.mediaMosaicEnabled()
            setOnCheckedListener(FeatureFlags::setMediaMosaicEnabled)
        }
        binding.settingsFeatureDataSaver.apply {
            isChecked = FeatureFlags.dataSaverEnabled()
            setOnCheckedListener(FeatureFlags::setDataSaverEnabled)
        }
        binding.settingsFeatureDataSaverMeteredOnly.apply {
            isChecked = FeatureFlags.dataSaverMeteredOnly()
            setOnCheckedListener(FeatureFlags::setDataSaverMeteredOnly)
        }
        binding.settingsFeatureSkipDeleteConfirmation.apply {
            isChecked = FeatureFlags.skipDeleteConfirmationEnabled()
            setOnCheckedListener(FeatureFlags::setSkipDeleteConfirmationEnabled)
        }
        binding.settingsFeatureQuickMessageActions.apply {
            isChecked = FeatureFlags.quickMessageActionsEnabled()
            setOnCheckedListener(FeatureFlags::setQuickMessageActionsEnabled)
        }
        binding.settingsFeatureMessageLimitCounter.apply {
            isChecked = FeatureFlags.messageLimitCounterEnabled()
            setOnCheckedListener(FeatureFlags::setMessageLimitCounterEnabled)
        }
        binding.settingsFeatureNitroSpoof.apply {
            isChecked = FeatureFlags.nitroSpoofEnabled()
            setOnCheckedListener(FeatureFlags::setNitroSpoofEnabled)
        }
        binding.settingsFeatureCapitalizeSentences.apply {
            isChecked = FeatureFlags.capitalizeSentencesEnabled()
            setOnCheckedListener(FeatureFlags::setCapitalizeSentencesEnabled)
        }
        binding.settingsFeatureSilentTyping.apply {
            isChecked = FeatureFlags.silentTypingEnabled()
            setOnCheckedListener(FeatureFlags::setSilentTypingEnabled)
        }
        binding.settingsFeatureSmoothKeyboard.apply {
            isChecked = FeatureFlags.smoothKeyboardEnabled()
            setOnCheckedListener(FeatureFlags::setSmoothKeyboardEnabled)
        }
        binding.settingsFeatureFolderIconOnly.apply {
            isChecked = FeatureFlags.folderIconOnlyEnabled()
            setOnCheckedListener(FeatureFlags::setFolderIconOnlyEnabled)
        }
        binding.settingsFeatureMaximumRefreshRate.apply {
            isChecked = FeatureFlags.maximumRefreshRateEnabled()
            setOnCheckedListener { enabled ->
                FeatureFlags.setMaximumRefreshRateEnabled(enabled)
                requireActivity().window.setMaximumRefreshRate(enabled)
            }
        }
        binding.settingsFeatureChatboxCustomizations.apply {
            isChecked = FeatureFlags.chatboxCustomizationsEnabled()
            setOnCheckedListener { enabled ->
                FeatureFlags.setChatboxCustomizationsEnabled(enabled)
                Snackbar.make(binding.root, R.string.user_settings_restart_app_mobile, Snackbar.LENGTH_INDEFINITE)
                    .setAction(R.string.bundle_ready_restart) { restartApp(requireContext()) }
                    .show()
            }
        }
        binding.settingsFeatureCustomizeChatInput.setOnClickListener {
            WidgetSettingsChatInputCustomization.launch(requireContext())
        }
        binding.settingsFeatureHeaderCustomizations.apply {
            isChecked = FeatureFlags.headerCustomizationsEnabled()
            setOnCheckedListener { enabled ->
                FeatureFlags.setHeaderCustomizationsEnabled(enabled)
                Snackbar.make(binding.root, R.string.user_settings_restart_app_mobile, Snackbar.LENGTH_INDEFINITE)
                    .setAction(R.string.bundle_ready_restart) { restartApp(requireContext()) }
                    .show()
            }
        }
        binding.settingsFeatureCustomizeHeader.setOnClickListener {
            WidgetSettingsHeaderCustomization.launch(requireContext())
        }
        binding.settingsFeatureCustomizeDmList.setOnClickListener {
            WidgetSettingsDmListCustomization.launch(requireContext())
        }
        binding.settingsFeatureCustomizeChannelSidebar.setOnClickListener {
            WidgetSettingsChannelSidebarCustomization.launch(requireContext())
        }
        binding.settingsFeatureCustomizeBottomTabs.setOnClickListener {
            WidgetSettingsPluginSurfaceCustomization.launch(requireContext(), Surface.BOTTOM_TABS)
        }
        binding.settingsFeatureCustomizeProfilePopouts.setOnClickListener {
            WidgetSettingsPluginSurfaceCustomization.launch(requireContext(), Surface.PROFILE)
        }
        binding.settingsFeatureCustomizeProfileTabs.setOnClickListener {
            WidgetSettingsPluginSurfaceCustomization.launch(requireContext(), Surface.PROFILE_TABS)
        }
        binding.settingsFeatureMessageCustomizations.apply {
            isChecked = FeatureFlags.messageCustomizationsEnabled()
            setOnCheckedListener { enabled ->
                FeatureFlags.setMessageCustomizationsEnabled(enabled)
                Snackbar.make(binding.root, R.string.user_settings_restart_app_mobile, Snackbar.LENGTH_INDEFINITE)
                    .setAction(R.string.bundle_ready_restart) { restartApp(requireContext()) }
                    .show()
            }
        }
        binding.settingsFeatureCustomizeMessages.setOnClickListener {
            WidgetSettingsMessageCustomization.launch(requireContext())
        }
    }

    private fun addInlineGear(setting: CheckedSetting, title: Int, action: () -> Unit): View {
        val parent = setting.parent as LinearLayout
        val index = parent.indexOfChild(setting)
        val outerParams = setting.layoutParams
        parent.removeViewAt(index)
        val row = LinearLayout(setting.context).apply { gravity = Gravity.CENTER_VERTICAL }
        val size = (48 * setting.resources.displayMetrics.density).toInt()
        val gear = AppCompatImageButton(setting.context).apply {
            contentDescription = context.getString(title)
            setImageResource(R.drawable.ic_settings_grey_a60_24dp)
            imageTintList = ColorStateList.valueOf(ColorCompat.getThemedColor(this, R.attr.colorInteractiveNormal))
            val background = TypedValue()
            if (context.theme.resolveAttribute(android.R.attr.selectableItemBackground, background, true)) {
                setBackgroundResource(background.resourceId)
            }
            setOnClickListener { action() }
        }
        row.addView(setting, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        row.addView(gear, LinearLayout.LayoutParams(size, size))
        parent.addView(row, index, outerParams)
        return gear
    }

    private fun bindPages(binding: WidgetSettingsFeatureFlagsBinding) {
        val selected = arguments?.getInt("feature_page") ?: 0
        binding.featurePages.isVisible = selected == 0
        listOf(
            Triple(binding.featurePageBuiltInLink, binding.featurePageBuiltIn, "Built-in Features"),
            Triple(binding.featurePageChatLink, binding.featurePageChat, "Chat and Messages"),
            Triple(binding.featurePageMediaLink, binding.featurePageMedia, "Media"),
            Triple(binding.featurePageProfilesLink, binding.featurePageProfiles, "Profiles and Channels"),
            Triple(binding.featurePageAppearanceLink, binding.featurePageAppearance, "Appearance and Layout"),
            Triple(binding.featurePageBackupLink, binding.featurePageBackup, "Cloud Backup"),
        ).forEach { (row, page, title) ->
            page.isVisible = page.id == selected
            if (page.id == selected) setActionBarTitle(title)
            row.setOnClickListener {
                SettingsNavigation.push(this, WidgetSettingsFeatureFlags().apply {
                    arguments = android.os.Bundle().apply { putInt("feature_page", page.id) }
                })
            }
        }
        if (selected != 0) SettingsNavigation.bindBack(this)
    }

    private fun configureBackup() {
        val bound = binding ?: return
        val enabled = FeatureFlags.cloudSettingsBackupEnabled()
        listOf(bound.settingsCloudSave, bound.settingsCloudRestore, bound.settingsCloudClear).forEach {
            it.isVisible = enabled
            it.isEnabled = !backupBusy
            it.alpha = if (backupBusy) 0.5f else 1f
        }
        bound.settingsCloudStatus.isVisible = enabled && backupBusy
    }

    private fun confirmBackup(action: BackupAction) {
        if (backupBusy || !FeatureFlags.cloudSettingsBackupEnabled()) return
        WidgetNoticeDialog.show(
            parentFragmentManager,
            headerText = getString(R.string.cloud_settings_title),
            bodyText = getString(action.confirmation),
            okText = getString(action.label),
            cancelText = getString(R.string.cancel),
            listenerMap = mapOf(R.id.notice_ok to { startBackup(action) }),
        )
    }

    private fun startBackup(action: BackupAction) {
        if (backupBusy || !FeatureFlags.cloudSettingsBackupEnabled()) return
        val restore = action == BackupAction.RESTORE
        val auth = StoreStream.getAuthentication().getAuthState() ?: return
        val app = requireContext().applicationContext
        if (restore && AxycordSettingsBackup.hasPendingRestore(app)) {
            startActivity(Intent(requireContext(), ClientSettingsRestoreActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
            return
        }
        val backup = AxycordSettingsBackup(RestAPI.api) {
            FeatureFlags.cloudSettingsBackupEnabled() && StoreStream.getAuthentication().getAuthState() === auth
        }
        val operation = when (action) {
            BackupAction.SAVE -> backup.save(StoreStream.captureClientSettings(app))
            BackupAction.CLEAR -> backup.clear()
            BackupAction.RESTORE -> {
                val owner = AxycordSettingsBackup.authFingerprint()
                backup.load().map { payload ->
                    backup.checkPermitted()
                    AxycordSettingsBackup.stageRestore(app, payload, owner)
                    Unit
                }
            }
        }
        backupBusy = true
        configureBackup()
        operation.restSubscribeOn(retry = false).ui(this).appSubscribe(
            WidgetSettingsFeatureFlags::class.java, context = context,
            subscriptionHandler = { backupRequest = it },
            errorHandler = { error ->
                if (error.cause is IllegalArgumentException || error.cause is IllegalStateException ||
                    error.cause is CancellationException) {
                    error.shouldLog = false
                    error.showErrorToasts = false
                    if (error.cause !is CancellationException) {
                        val source = error.cause.stackTrace.firstOrNull { it.className.startsWith("com.discord.utilities.feature.") }
                        AppLog.w("CloudSettings", "action=${action.name.lowercase()} error=${error.cause.javaClass.simpleName} source=$source")
                        AppToast.show(this, when {
                            action == BackupAction.CLEAR -> R.string.cloud_settings_clear_failed
                            error.cause is AxycordSettingsBackupCodec.UnrecognizedCloudData -> R.string.cloud_settings_existing_data
                            error.cause is IllegalArgumentException -> if (restore) R.string.cloud_settings_invalid else R.string.cloud_settings_save_invalid
                            else -> R.string.cloud_settings_conflict
                        })
                    }
                }
            },
            onTerminated = { backupRequest = null; backupBusy = false; configureBackup() },
            onNext = {
                if (binding != null && FeatureFlags.cloudSettingsBackupEnabled() &&
                    StoreStream.getAuthentication().getAuthState() === auth) {
                    if (restore) startActivity(Intent(requireContext(), ClientSettingsRestoreActivity::class.java)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
                    else AppToast.show(this, if (action == BackupAction.CLEAR) R.string.cloud_settings_cleared else R.string.cloud_settings_saved)
                }
            },
        )
    }

    override fun onDestroyView() {
        backupRequest?.unsubscribe()
        backupRequest = null
        backupBusy = false
        binding = null
        super.onDestroyView()
    }
}

internal fun restartApp(context: Context) {
    val launch = context.packageManager.getLaunchIntentForPackage(context.packageName) ?: return
    launch.component?.let(Intent::makeRestartActivityTask)?.let(context::startActivity)
    (context as? Activity)?.finishAffinity()
}
