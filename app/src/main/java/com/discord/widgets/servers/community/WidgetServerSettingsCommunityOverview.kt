package com.discord.widgets.servers.community

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.View
import com.discord.R
import com.discord.api.channel.getDisplayNameOrDefault
import com.discord.app.AppFragment
import com.discord.app.AppToast
import com.discord.databinding.WidgetServerSettingsCommunityOverviewBinding
import com.discord.api.guild.GuildSafetyAlertsChannelUpdate
import com.discord.api.permission.Permission
import com.discord.nullserializable.NullSerializable
import com.discord.restapi.RestAPIParams
import com.discord.stores.StoreStream
import com.discord.utilities.permissions.PermissionUtils
import com.discord.utilities.rest.RestAPI
import com.discord.utilities.rx.appSubscribe
import com.discord.utilities.rx.restSubscribeOn
import com.discord.utilities.view.extensions.setText
import com.discord.widgets.settings.StatefulViews
import com.discord.utilities.rx.ui
import com.discord.widgets.channels.WidgetChannelSelector
import com.discord.widgets.settings.SettingsNavigation
import com.discord.widgets.settings.WidgetSettingsLanguage
import com.discord.widgets.settings.WidgetSettingsLanguageSelect

class WidgetServerSettingsCommunityOverview :
    AppFragment(R.layout.widget_server_settings_community_overview) {

    private val guildId: Long
        get() = arguments?.getLong(INTENT_EXTRA_GUILD_ID, INVALID_ID)
            ?.takeIf { it != INVALID_ID }
            ?: mostRecentIntent.getLongExtra(INTENT_EXTRA_GUILD_ID, INVALID_ID)

    private val viewModel: WidgetServerSettingsCommunityOverviewViewModel by communityOverviewViewModel { guildId }
    private var bound: WidgetServerSettingsCommunityOverviewBinding? = null
    private val binding get() = requireNotNull(bound)
    private val descriptionState = StatefulViews(R.id.community_description)
    private var descriptionBusy = false
    private var accountId = 0L

    override fun onViewBound(view: View) {
        super.onViewBound(view)
        bound = WidgetServerSettingsCommunityOverviewBinding.bind(view)
        retainInstance = true
        if (accountId == 0L) accountId = StoreStream.getUsers().getMe().id
        descriptionState.addOptionalFields(binding.communityDescription)
        descriptionState.setupUnsavedChangesConfirmation(this)
        descriptionState.setupTextWatcherWithSaveAction(this, binding.communityDescriptionSave, binding.communityDescription)
        binding.communityDescriptionSave.setText(getString(R.string.save_changes))
        binding.communityDescriptionSave.setOnClickListener { saveDescription() }
        binding.communityDescriptionReset.setOnClickListener {
            descriptionState.clear(true)
            binding.communityDescription.setText(StoreStream.getGuilds().getGuild(guildId)?.description.orEmpty())
            descriptionState.configureSaveActionView(binding.communityDescriptionSave)
        }

        WidgetSettingsLanguageSelect.registerForResult(this, viewModel::saveLocale)
        WidgetChannelSelector.registerForResult(this, REQUEST_KEY_RULES_CHANNEL) { channelId, _ ->
            viewModel.saveRulesChannel(channelId)
        }
        WidgetChannelSelector.registerForResult(this, REQUEST_KEY_UPDATES_CHANNEL) { channelId, _ ->
            viewModel.saveCommunityUpdatesChannel(channelId)
        }
        WidgetChannelSelector.registerForResult(this, REQUEST_KEY_SAFETY_CHANNEL, allowNullChannel = true) { id, _ ->
            if (canManage()) RestAPI.api.updateGuildSafetyAlertsChannel(guildId, GuildSafetyAlertsChannelUpdate(
                if (id > 0) NullSerializable.Value(id) else NullSerializable.Null()))
                .restSubscribeOn(retry = false).ui(this).appSubscribe(javaClass, context = context) {
                    AppToast.show(this, R.string.server_settings_updated)
                }
        }
    }

    override fun onViewBoundOrOnResume() {
        super.onViewBoundOrOnResume()
        setActionBarDisplayHomeAsUpEnabled()
        setActionBarTitle(R.string.guild_settings_community)
        viewModel.observeViewState().distinctUntilChanged().ui(this).subscribe(::configureUI)
        viewModel.observeEvents().ui(this).subscribe { event ->
            when (event) {
                WidgetServerSettingsCommunityOverviewViewModel.Event.DisableCommunitySuccess ->
                    requireActivity().finish()
                WidgetServerSettingsCommunityOverviewViewModel.Event.SaveSuccess ->
                    AppToast.show(this, R.string.server_settings_updated)
                WidgetServerSettingsCommunityOverviewViewModel.Event.Error ->
                    AppToast.show(this, R.string.default_failure_to_perform_action_message)
            }
        }
    }

    private fun configureUI(viewState: WidgetServerSettingsCommunityOverviewViewModel.ViewState) {
        if (StoreStream.getUsers().getMe().id != accountId) { appActivity?.onBackPressed(); return }
        when (viewState) {
            WidgetServerSettingsCommunityOverviewViewModel.ViewState.Uninitialized -> Unit
            WidgetServerSettingsCommunityOverviewViewModel.ViewState.Invalid -> requireActivity().finish()
            is WidgetServerSettingsCommunityOverviewViewModel.ViewState.DisableCommunityLoading ->
                binding.serverSettingsDisableCommunityButton.setIsLoading(viewState.isLoading)
            is WidgetServerSettingsCommunityOverviewViewModel.ViewState.Loaded -> {
                binding.serverSettingsDisableCommunityButton.setIsLoading(false)
                binding.communityRulesChannel.setSubtitle(
                    viewState.rulesChannel?.getDisplayNameOrDefault(requireContext(), includePrefix = false)
                        ?: getString(R.string.none),
                )
                binding.communityUpdatesChannel.setSubtitle(
                    viewState.updatesChannel?.getDisplayNameOrDefault(requireContext(), includePrefix = false)
                        ?: getString(R.string.none),
                )
                binding.serverSettingsCommunityLocale.setSubtitle(WidgetSettingsLanguage.getAsStringInLocale(viewState.guild.preferredLocale))
                binding.communityRulesChannel.setOnClickListener {
                    WidgetChannelSelector.launchForText(this, viewState.guild.id, REQUEST_KEY_RULES_CHANNEL)
                }
                binding.communityUpdatesChannel.setOnClickListener {
                    WidgetChannelSelector.launchForText(this, viewState.guild.id, REQUEST_KEY_UPDATES_CHANNEL)
                }
                binding.serverSettingsCommunityLocale.setOnClickListener { WidgetSettingsLanguageSelect.show(this) }
                binding.communitySafetyChannel.setSubtitle(viewState.guild.safetyAlertsChannelId?.let { StoreStream.getChannels().getChannel(it)?.name }
                    ?: getString(R.string.none))
                binding.communitySafetyChannel.setOnClickListener {
                    WidgetChannelSelector.launchForText(this, guildId, REQUEST_KEY_SAFETY_CHANNEL, includeNoChannel = true)
                }
                val description = descriptionState.get(R.id.community_description, viewState.guild.description.orEmpty())
                if (binding.communityDescription.editText?.text.toString() != description) binding.communityDescription.setText(description)
                descriptionState.configureSaveActionView(binding.communityDescriptionSave)
                // Leaving Community needs Administrator; the rest only Manage Server.
                binding.serverSettingsDisableCommunityMessage.visibility = if (viewState.isAdmin) View.VISIBLE else View.GONE
                binding.serverSettingsDisableCommunityButton.visibility = if (viewState.isAdmin) View.VISIBLE else View.GONE
                binding.serverSettingsDisableCommunityButton.setOnClickListener {
                    WidgetConfirmRemoveCommunityDialog.show(parentFragmentManager, viewState.guild.id)
                }
            }
        }
    }

    private fun canManage(): Boolean {
        val me = StoreStream.getUsers().getMe()
        val guild = StoreStream.getGuilds().getGuild(guildId) ?: return false
        return me.id == accountId && PermissionUtils.canAndIsElevated(Permission.MANAGE_GUILD,
            StoreStream.getPermissions().getGuildPermissions()[guildId], me.mfaEnabled, guild.mfaLevel)
    }
    private fun saveDescription() {
        if (!canManage() || descriptionBusy) return
        val text = descriptionState.getIfChanged<String>(R.id.community_description) ?: return
        if (text.length > 300) return
        descriptionBusy = true
        binding.communityDescriptionSave.setIsLoading(true)
        binding.communityDescription.isEnabled = false
        binding.communityDescriptionReset.isEnabled = false
        RestAPI.api.updateGuild(guildId, RestAPIParams.UpdateGuild(description = text.trim()))
            .restSubscribeOn(retry = false).ui(this).appSubscribe(javaClass, context = context,
                onTerminated = {
                    descriptionBusy = false
                    bound?.communityDescriptionSave?.setIsLoading(false)
                    bound?.communityDescription?.isEnabled = true
                    bound?.communityDescriptionReset?.isEnabled = true
                }, onNext = {
                    descriptionState.clear(true)
                    descriptionState.configureSaveActionView(binding.communityDescriptionSave)
                    AppToast.show(this, R.string.server_settings_updated)
                })
    }
    override fun onDestroyView() { bound = null; descriptionBusy = false; super.onDestroyView() }

    companion object {
        private const val INTENT_EXTRA_GUILD_ID = "INTENT_EXTRA_GUILD_ID"
        private const val REQUEST_KEY_RULES_CHANNEL = "REQUEST_KEY_RULES_CHANNEL"
        private const val REQUEST_KEY_UPDATES_CHANNEL = "REQUEST_KEY_UPDATES_CHANNEL"
        private const val REQUEST_KEY_SAFETY_CHANNEL = "REQUEST_KEY_SAFETY_CHANNEL"
        private const val INVALID_ID = -1L

        fun newInstance(guildId: Long) = WidgetServerSettingsCommunityOverview().apply {
            arguments = Bundle().apply { putLong(INTENT_EXTRA_GUILD_ID, guildId) }
        }

        fun launch(context: Context, guildId: Long) {
            SettingsNavigation.launch(
                context,
                WidgetServerSettingsCommunityOverview::class.java,
                Intent().putExtra(INTENT_EXTRA_GUILD_ID, guildId),
            )
        }
    }
}
