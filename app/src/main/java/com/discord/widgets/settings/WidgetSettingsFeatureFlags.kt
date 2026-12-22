package com.discord.widgets.settings

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.view.View
import android.view.Gravity
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.ArrayAdapter
import android.widget.TextView
import android.util.TypedValue
import android.content.res.ColorStateList
import androidx.appcompat.widget.AppCompatImageButton
import com.discord.utilities.color.ColorCompat
import com.discord.views.CheckedSetting
import com.discord.widgets.chat.input.emoji.WidgetEmojiPickerSheet
import com.discord.widgets.chat.input.emoji.QuickReactionPreference
import androidx.core.view.isVisible
import com.discord.R
import com.discord.app.AppFragment
import com.discord.app.AppLog
import com.discord.app.AppToast
import com.discord.app.ClientSettingsRestoreActivity
import com.discord.databinding.WidgetSettingsFeatureFlagsBinding
import com.discord.plugins.PluginUiRegistry
import com.discord.stores.StoreStream
import com.discord.utilities.display.setMaximumRefreshRate
import com.discord.utilities.feature.FeatureFlags
import com.discord.utilities.theme.ThemeRuntime
import androidx.appcompat.app.AlertDialog
import com.discord.utilities.feature.NativeFeature
import com.discord.utilities.feature.AxycordSettingsBackup
import com.discord.utilities.feature.AxycordSettingsBackupCodec
import com.discord.utilities.feature.PluginSurfaceCustomization.Surface
import com.discord.utilities.rest.RestAPI
import com.discord.utilities.rx.appSubscribe
import com.discord.utilities.rx.restSubscribeOn
import com.discord.utilities.rx.ui
import com.discord.widgets.notice.WidgetNoticeDialog
import com.discord.widgets.activenow.discordTypeface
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
        binding.settingsFeatureLatexRenderer.apply {
            isChecked = FeatureFlags.latexRendererEnabled()
            setOnCheckedListener(FeatureFlags::setLatexRendererEnabled)
            setLabelTagVisibility(false)
        }
        binding.settingsFeatureCodeSyntax.apply {
            isChecked = FeatureFlags.codeSyntaxHighlightingEnabled()
            setOnCheckedListener(FeatureFlags::setCodeSyntaxHighlightingEnabled)
            setLabelTagText(R.string.feature_new_43)
            setLabelTagVisibility(true)
        }
        binding.settingsFeatureIconPack.apply {
            setLabelTagText(R.string.feature_new_43)
            setLabelTagVisibility(true)
        }
        bindCustomizable(binding.settingsFeatureIconPack, R.string.feature_icon_pack,
            FeatureFlags.iconPackEnabled(), { enabled ->
                if (!ThemeRuntime.isSupported) {
                    binding.settingsFeatureIconPack.isChecked = false
                    Snackbar.make(binding.root, R.string.feature_icon_pack_unsupported, Snackbar.LENGTH_LONG).show()
                } else {
                    updateIconPack(enabled, FeatureFlags.iconPackSelection())
                }
            }) { showIconPackPicker() }
        binding.settingsFeatureIconPack.isEnabled = ThemeRuntime.isSupported
        bindDoubleTapGestures(binding)
        binding.settingsFeatureLeftSwipeToReply.apply {
            isChecked = FeatureFlags.leftSwipeToReplyEnabled()
            setOnCheckedListener(FeatureFlags::setLeftSwipeToReplyEnabled)
        }
        binding.settingsFeatureFriendsChatShortcut.apply {
            isChecked = FeatureFlags.friendsChatShortcutEnabled()
            setOnCheckedListener(FeatureFlags::setFriendsChatShortcutEnabled)
        }
        binding.settingsFeatureFriendsCallShortcut.apply {
            isChecked = FeatureFlags.friendsCallShortcutEnabled()
            setOnCheckedListener(FeatureFlags::setFriendsCallShortcutEnabled)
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
        bindCustomizable(binding.settingsFeatureOrbsShop, R.string.axycord_open_orbs_shop,
            FeatureFlags.orbsShopEnabled(), FeatureFlags::setOrbsShopEnabled) {
            WidgetAxycordFeature.open(requireContext(), NativeFeature.ORBS_SHOP)
        }
        bindCustomizable(binding.settingsFeatureQuests, R.string.axycord_open_quests,
            FeatureFlags.questsEnabled(), FeatureFlags::setQuestsEnabled) {
            WidgetAxycordFeature.open(requireContext(), NativeFeature.QUESTS)
        }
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
        binding.settingsFeatureNoReplyPing.apply {
            isChecked = FeatureFlags.noReplyPingEnabled()
            setOnCheckedListener(FeatureFlags::setNoReplyPingEnabled)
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
        bindCustomizable(binding.settingsFeatureDataSaver, R.string.feature_data_saver,
            FeatureFlags.dataSaverEnabled(), FeatureFlags::setDataSaverEnabled) {
            WidgetFeatureFlagOptions.show(parentFragmentManager, WidgetFeatureFlagOptions.Option.DATA_SAVER)
        }
        binding.settingsFeatureSkipDeleteConfirmation.apply {
            isChecked = FeatureFlags.skipDeleteConfirmationEnabled()
            setOnCheckedListener(FeatureFlags::setSkipDeleteConfirmationEnabled)
        }
        binding.settingsFeatureQuickMessageActions.apply {
            isChecked = FeatureFlags.quickMessageActionsEnabled()
            setOnCheckedListener(FeatureFlags::setQuickMessageActionsEnabled)
        }
        binding.settingsFeatureCopyInlineCode.apply {
            isChecked = FeatureFlags.copyInlineCodeEnabled()
            setOnCheckedListener(FeatureFlags::setCopyInlineCodeEnabled)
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
        bindCustomizable(binding.settingsFeatureChatboxCustomizations, R.string.chat_input_customization_title,
            FeatureFlags.chatboxCustomizationsEnabled(), { enabled ->
                FeatureFlags.setChatboxCustomizationsEnabled(enabled)
                Snackbar.make(binding.root, R.string.user_settings_restart_app_mobile, Snackbar.LENGTH_INDEFINITE)
                    .setAction(R.string.bundle_ready_restart) { restartApp(requireContext()) }
                    .show()
            }) {
            WidgetSettingsChatInputCustomization.launch(requireContext())
        }
        bindCustomizable(binding.settingsFeatureHeaderCustomizations, R.string.header_customization_title,
            FeatureFlags.headerCustomizationsEnabled(), { enabled ->
                FeatureFlags.setHeaderCustomizationsEnabled(enabled)
                Snackbar.make(binding.root, R.string.user_settings_restart_app_mobile, Snackbar.LENGTH_INDEFINITE)
                    .setAction(R.string.bundle_ready_restart) { restartApp(requireContext()) }
                    .show()
            }) {
            WidgetSettingsHeaderCustomization.launch(requireContext())
        }
        bindCustomizable(binding.settingsFeatureCustomizeDmList, R.string.dm_list_customization_title,
            FeatureFlags.dmListCustomizationsEnabled(), FeatureFlags::setDmListCustomizationsEnabled) {
            WidgetSettingsDmListCustomization.launch(requireContext())
        }
        bindCustomizable(binding.settingsFeatureCustomizeChannelSidebar, R.string.channel_sidebar_customization_title,
            FeatureFlags.channelSidebarCustomizationsEnabled(), FeatureFlags::setChannelSidebarCustomizationsEnabled) {
            WidgetSettingsChannelSidebarCustomization.launch(requireContext())
        }
        bindCustomizable(binding.settingsFeatureCustomizeBottomTabs, R.string.axycord_footer_title,
            FeatureFlags.footerCustomizationsEnabled(), { enabled ->
                FeatureFlags.setFooterCustomizationsEnabled(enabled)
                PluginUiRegistry.notifyBottomTabsChanged()
            }) {
            WidgetSettingsPluginSurfaceCustomization.launch(requireContext(), Surface.BOTTOM_TABS)
        }
        bindCustomizable(binding.settingsFeatureCustomizeProfilePopouts, R.string.profile_popout_customization_title,
            FeatureFlags.profilePopoutCustomizationsEnabled(), { enabled ->
                FeatureFlags.setProfilePopoutCustomizationsEnabled(enabled)
                PluginUiRegistry.notifyProfilesChanged()
            }) {
            WidgetSettingsPluginSurfaceCustomization.launch(requireContext(), Surface.PROFILE)
        }
        bindCustomizable(binding.settingsFeatureCustomizeProfileTabs, R.string.profile_tabs_customization_title,
            FeatureFlags.profileTabCustomizationsEnabled(), { enabled ->
                FeatureFlags.setProfileTabCustomizationsEnabled(enabled)
                PluginUiRegistry.notifyProfileTabsChanged()
            }) {
            WidgetSettingsPluginSurfaceCustomization.launch(requireContext(), Surface.PROFILE_TABS)
        }
        bindCustomizable(binding.settingsFeatureMessageCustomizations, R.string.message_customization_title,
            FeatureFlags.messageCustomizationsEnabled(), { enabled ->
                FeatureFlags.setMessageCustomizationsEnabled(enabled)
                Snackbar.make(binding.root, R.string.user_settings_restart_app_mobile, Snackbar.LENGTH_INDEFINITE)
                    .setAction(R.string.bundle_ready_restart) { restartApp(requireContext()) }
                    .show()
            }) {
            WidgetSettingsMessageCustomization.launch(requireContext())
        }
    }

    private fun bindDoubleTapGestures(binding: WidgetSettingsFeatureFlagsBinding) {
        val react = binding.settingsFeatureDoubleTapToReact
        val tapTap = binding.settingsFeatureTapTap
        val reactGear = addInlineGear(react, R.string.feature_choose_double_tap_emoji) {
            WidgetEmojiPickerSheet.showForDefaultReaction(parentFragmentManager)
        }
        val tapTapGear = addInlineGear(tapTap, R.string.feature_tap_tap) {
            WidgetFeatureFlagOptions.show(parentFragmentManager, WidgetFeatureFlagOptions.Option.TAP_TAP)
        }
        fun showSelection(label: String?) {
            val selected = label ?: getString(R.string.feature_double_tap_emoji_unavailable)
            react.setSubtext(
                getString(R.string.feature_double_tap_to_react_description) + "\n" +
                    getString(R.string.feature_double_tap_emoji_current, selected),
            )
        }
        parentFragmentManager.setFragmentResultListener(
            WidgetEmojiPickerSheet.DEFAULT_REACTION_RESULT,
            viewLifecycleOwner,
        ) { _, result -> showSelection(result.getString(WidgetEmojiPickerSheet.DEFAULT_REACTION_LABEL)) }
        showSelection(QuickReactionPreference.selectedLabel())
        fun refresh() {
            react.isChecked = FeatureFlags.doubleTapToReactEnabled()
            tapTap.isChecked = FeatureFlags.tapTapEnabled()
            reactGear.isVisible = react.isChecked
            tapTapGear.isVisible = tapTap.isChecked
        }
        fun showConflict(message: Int) {
            WidgetNoticeDialog.show(
                parentFragmentManager,
                headerText = getString(R.string.axycord_double_tap_conflict_title),
                bodyText = getString(message),
                okText = getString(android.R.string.ok),
            )
        }
        refresh()
        react.setOnCheckedListener { enabled ->
            val turnOffTapTap = enabled && FeatureFlags.tapTapEnabled()
            FeatureFlags.setDoubleTapToReactEnabled(enabled)
            refresh()
            if (turnOffTapTap) showConflict(R.string.axycord_double_tap_react_conflict)
        }
        tapTap.setOnCheckedListener { enabled ->
            val turnOffReact = enabled && FeatureFlags.doubleTapToReactEnabled()
            FeatureFlags.setTapTapEnabled(enabled)
            refresh()
            if (turnOffReact) showConflict(R.string.axycord_tap_tap_conflict)
        }
    }

    private fun showIconPackPicker() {
        if (!ThemeRuntime.isSupported || !FeatureFlags.iconPackEnabled()) return
        val values = FeatureFlags.iconPackSelections
        val labels = values.map { selection ->
            getString(when (selection) {
                "minimal" -> R.string.feature_icon_pack_minimal
                "duotone" -> R.string.feature_icon_pack_duotone
                "solid" -> R.string.feature_icon_pack_solid
                "rounded" -> R.string.feature_icon_pack_rounded
                "glass" -> R.string.feature_icon_pack_glass
                else -> R.string.feature_icon_pack_default
            })
        }.toTypedArray()
        val selected = values.indexOf(FeatureFlags.iconPackSelection()).coerceAtLeast(0)
        val host = requireContext()
        val builder = AlertDialog.Builder(host).setTitle(R.string.feature_icon_pack)
        val foreground = ColorCompat.getThemedColorStateListDefault(host, R.attr.colorTextNormal)
        val font = host.discordTypeface(R.attr.font_primary_normal, R.font.whitney_medium)
        val adapter = object : ArrayAdapter<String>(
            builder.context, androidx.appcompat.R.layout.select_dialog_singlechoice_material, android.R.id.text1, labels,
        ) {
            override fun getView(position: Int, convertView: View?, parent: ViewGroup): View =
                super.getView(position, convertView, parent).apply {
                    findViewById<TextView>(android.R.id.text1).apply {
                        typeface = font
                        setTextColor(foreground)
                    }
                }
        }
        builder
            .setSingleChoiceItems(adapter, selected) { dialog, index ->
                dialog.dismiss()
                updateIconPack(true, values[index])
            }
            .show()
    }

    private fun updateIconPack(enabled: Boolean, selection: String) {
        val previousEnabled = FeatureFlags.iconPackEnabled()
        val previousSelection = FeatureFlags.iconPackSelection()
        val previousPack = FeatureFlags.activeIconPack()
        FeatureFlags.setIconPackSelection(selection)
        FeatureFlags.setIconPackEnabled(enabled)
        if (previousPack == FeatureFlags.activeIconPack()) return
        try {
            ThemeRuntime.refreshIconPack(requireContext())
            requireActivity().recreate()
        } catch (error: Exception) {
            FeatureFlags.setIconPackSelection(previousSelection)
            FeatureFlags.setIconPackEnabled(previousEnabled)
            runCatching { ThemeRuntime.refreshIconPack(requireContext()) }
            binding?.root?.let { Snackbar.make(it, R.string.feature_icon_pack_failed, Snackbar.LENGTH_LONG).show() }
            requireActivity().recreate()
        }
    }

    private fun bindCustomizable(
        setting: CheckedSetting, title: Int, enabled: Boolean, update: (Boolean) -> Unit, open: () -> Unit,
    ) {
        setting.isChecked = enabled
        val gear = addInlineGear(setting, title, open)
        gear.isVisible = enabled
        setting.setOnCheckedListener {
            update(it)
            gear.isVisible = it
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
            Triple(binding.featurePageExtraLink, binding.featurePageExtra, getString(R.string.feature_extra_axycord_only)),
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
