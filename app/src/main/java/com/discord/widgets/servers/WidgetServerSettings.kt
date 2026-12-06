package com.discord.widgets.servers

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.View
import com.discord.R
import com.discord.app.AppFragment
import com.discord.app.appViewModels
import com.discord.databinding.WidgetServerSettingsBinding
import com.discord.models.guild.Guild
import com.discord.utilities.icon.IconUtils
import com.discord.utilities.permissions.ManageGuildContext
import com.discord.utilities.rx.ui
import com.discord.utilities.rx.appSubscribe
import com.discord.utilities.rx.restSubscribeOn
import com.discord.utilities.rest.RestAPI
import com.discord.widgets.servers.auditlog.WidgetServerSettingsAuditLog
import com.discord.widgets.servers.community.WidgetServerSettingsCommunityOverview
import com.discord.widgets.servers.community.WidgetServerSettingsEnableCommunitySteps
import com.discord.widgets.servers.creator_monetization_eligibility.onboarding.WidgetServerSettingsCreatorMonetizationOnboarding
import com.discord.widgets.servers.guild_role_subscription.WidgetServerSettingsGuildRoleSubscriptionTierList
import com.discord.widgets.servers.guild_role_subscription.WidgetServerSettingsGuildRoleSubscriptions
import com.discord.widgets.servers.guild_role_subscription.payments.WidgetServerSettingsGuildRoleSubscriptionEarnings
import com.discord.widgets.servers.settings.invites.WidgetServerSettingsInstantInvites
import com.discord.widgets.servers.settings.members.WidgetServerSettingsMembers
import com.discord.widgets.settings.SettingsNavigation

/** Native server-management entry points. Capability gates are also enforced by each destination. */
class WidgetServerSettings : AppFragment(R.layout.widget_server_settings) {
    private val guildId get() = arguments?.getLong(INTENT_EXTRA_GUILD_ID, INVALID_GUILD_ID)?.takeIf { it != INVALID_GUILD_ID }
        ?: mostRecentIntent.getLongExtra(INTENT_EXTRA_GUILD_ID, INVALID_GUILD_ID)
    private val viewModel: WidgetServerSettingsViewModel by appViewModels { WidgetServerSettingsViewModel(guildId) }
    private var bound: WidgetServerSettingsBinding? = null
    private val binding get() = requireNotNull(bound)
    private var onboardingLoaded = false
    private var accountId = 0L
    override fun onViewBound(view: View) {
        super.onViewBound(view)
        bound = WidgetServerSettingsBinding.bind(view)
        accountId = com.discord.stores.StoreStream.getUsers().getMe().id
        setActionBarDisplayHomeAsUpEnabled(); setActionBarTitle(R.string.server_settings)
    }
    override fun onDestroyView() { bound = null; super.onDestroyView() }
    override fun onViewBoundOrOnResume() {
        super.onViewBoundOrOnResume()
        onboardingLoaded = false
        viewModel.observeViewState().ui(this).appSubscribe(javaClass) { state ->
            if (com.discord.stores.StoreStream.getUsers().getMe().id != accountId || state is WidgetServerSettingsViewModel.ViewState.Unauthorized) appActivity?.onBackPressed()
            else if (state is WidgetServerSettingsViewModel.ViewState.Loaded) render(state)
        }
    }
    private fun render(model: WidgetServerSettingsViewModel.ViewState.Loaded) {
        if (bound == null) return
        val permissions = model.manageGuildContext
        val icon = IconUtils.getForGuild(model.guild, allowAnimation = true, size = HEADER_ICON_SIZE_DP)
        binding.serverSettingsServerName.text = model.guild.name
        IconUtils.setIcon(binding.serverSettingsServerIcon, icon, R.dimen.avatar_size_hero)
        binding.serverSettingsServerIconText.visibility = if (icon == null) View.VISIBLE else View.GONE
        binding.serverSettingsServerIconText.text = model.guild.shortName
        setActionBarOptionsMenu(R.menu.menu_server_settings, onSelected = { item ->
            when (item.itemId) {
                R.id.menu_server_settings_channels -> if (permissions.canManageChannels) WidgetServerSettingsChannels.launch(requireContext(), guildId)
                R.id.menu_server_settings_official -> if (permissions.canManageServer && model.isVerified) WidgetServerSettingsOfficialMessages.launch(requireContext(), guildId)
                R.id.menu_server_settings_subscription_setup -> if (model.canManageGuildRoleSubscriptions && !model.hasGuildRoleSubscriptions && !model.isCreatorMonetizable) WidgetServerSettingsCreatorMonetizationOnboarding.launch(requireContext(), guildId)
                R.id.menu_server_settings_subscriptions -> if (model.canManageGuildRoleSubscriptions && model.hasGuildRoleSubscriptions) WidgetServerSettingsGuildRoleSubscriptions.launch(requireContext(), guildId)
                R.id.menu_server_settings_subscription_tiers -> if (model.canManageGuildRoleSubscriptions && model.hasGuildRoleSubscriptions) WidgetServerSettingsGuildRoleSubscriptionTierList.launch(requireContext(), guildId)
                R.id.menu_server_settings_subscription_earnings -> if (model.canManageGuildRoleSubscriptions && model.hasGuildRoleSubscriptions) WidgetServerSettingsGuildRoleSubscriptionEarnings.launch(requireContext())
                R.id.menu_server_settings_subscription_emoji -> if (model.canManageGuildRoleSubscriptions && model.hasGuildRoleSubscriptions) WidgetServerSettingsEmojis.launch(requireContext(), guildId, roleSubscription = true)
            }
        }, onConfigured = { menu ->
            menu.findItem(R.id.menu_server_settings_channels).isVisible = permissions.canManageChannels
            menu.findItem(R.id.menu_server_settings_official).isVisible = permissions.canManageServer && model.isVerified
            menu.findItem(R.id.menu_server_settings_subscription_setup).isVisible = model.canManageGuildRoleSubscriptions && !model.hasGuildRoleSubscriptions && !model.isCreatorMonetizable
            listOf(R.id.menu_server_settings_subscriptions, R.id.menu_server_settings_subscription_tiers,
                R.id.menu_server_settings_subscription_earnings, R.id.menu_server_settings_subscription_emoji).forEach {
                menu.findItem(it).isVisible = model.canManageGuildRoleSubscriptions && model.hasGuildRoleSubscriptions
            }
        })
        bind(R.id.server_settings_option_overview, permissions.canManageServer) { WidgetServerSettingsOverview.launch(it.context, guildId) }
        bind(R.id.server_settings_server_tag_option, permissions.canManageServer) { WidgetServerSettingsServerTag.launch(it.context, guildId) }
        bind(R.id.server_settings_engagement_option, permissions.canManageServer) { WidgetServerSettingsOverview.launch(it.context, guildId, section = WidgetServerSettingsOverview.SECTION_ENGAGEMENT) }
        bind(R.id.server_settings_boost_perks_option, permissions.canManageServer) { WidgetServerSettingsOverview.launch(it.context, guildId, section = WidgetServerSettingsOverview.SECTION_BOOST) }
        bind(R.id.server_settings_emojis_option, permissions.canManageEmojisAndStickers) { WidgetServerSettingsEmojis.launch(it.context, guildId) }
        bind(R.id.server_settings_stickers_option, permissions.canManageEmojisAndStickers) { WidgetServerSettingsStickers.launch(it.context, guildId) }
        bind(R.id.server_settings_soundboard_option, permissions.canManageEmojisAndStickers, enabled = false)
        bind(R.id.server_settings_members_option, true, enabled = false)
        bind(R.id.server_settings_roles_option, permissions.canManageRoles) { WidgetServerSettingsRoles.launch(it.context, guildId) }
        bind(R.id.server_settings_instant_invites_option, permissions.canManageServer) { WidgetServerSettingsInstantInvites.launch(it.context, guildId) }
        bind(R.id.server_settings_access_option, permissions.canManageServer) { WidgetServerSettingsAccess.launch(it.context, guildId) }
        bind(R.id.server_settings_option_integrations, permissions.canManageServer) { WidgetServerSettingsIntegrations.launch(it.context, guildId) }
        bind(R.id.server_settings_app_directory_option, permissions.canManageServer, enabled = false)
        bind(R.id.server_settings_option_moderation, permissions.canManageServer) { WidgetServerSettingsSafety.launch(it.context, guildId) }
        bind(R.id.server_settings_option_audit_log, permissions.canViewAuditLogs) { WidgetServerSettingsAuditLog.launch(it.context, guildId, model.guild.name) }
        bind(R.id.server_settings_bans_option, permissions.canManageBans) { WidgetServerSettingsBans.launch(it.context, guildId) }
        bind(R.id.server_settings_community_overview_option, permissions.canManageServer || model.canEnableCommunity, enabled = model.isCommunity || model.canEnableCommunity) {
            if (model.isCommunity) WidgetServerSettingsCommunityOverview.launch(it.context, guildId)
            else if (model.canEnableCommunity) WidgetServerSettingsEnableCommunitySteps.launch(it.context, guildId)
        }
        bind(R.id.server_settings_onboarding_option, permissions.canManageServer) { WidgetServerSettingsOnboarding.launch(it.context, guildId) }
        bind(R.id.server_settings_template_option, permissions.canManageServer) { WidgetServerSettingsTemplate.launch(it.context, guildId) }
        bind(R.id.server_settings_delete_option, model.canDeleteGuild) { WidgetServerDeleteDialog.show(parentFragmentManager, guildId) }
        if (permissions.canManageServer && !onboardingLoaded) {
            onboardingLoaded = true
            if (!model.isCommunity) binding.serverSettingsOnboardingState.setText(R.string.server_onboarding_off)
            else RestAPI.api.getGuildOnboardingSettings(guildId).restSubscribeOn(retry = false).ui(this).appSubscribe(javaClass,
                errorHandler = { bound?.serverSettingsOnboardingState?.setText(R.string.server_management_unavailable) }, onNext = { settings ->
                    if (com.discord.stores.StoreStream.getUsers().getMe().id == accountId) bound?.serverSettingsOnboardingState?.setText(if (settings.enabled) R.string.server_onboarding_on else R.string.server_onboarding_off)
                })
        }
        SECTIONS.forEach { (id, options) ->
            binding.root.findViewById<View>(id).visibility = if (options.any { binding.root.findViewById<View>(it).visibility == View.VISIBLE }) View.VISIBLE else View.GONE
        }
    }
    private fun bind(id: Int, allowed: Boolean, enabled: Boolean = true, action: ((View) -> Unit)? = null) {
        binding.root.findViewById<View>(id).apply {
            visibility = if (allowed) View.VISIBLE else View.GONE
            isEnabled = enabled
            setOnClickListener(if (enabled && action != null) View.OnClickListener { action(it) } else null)
        }
    }
    /** Exact 126.21 state shape retained for callers that depend on the nested JVM path. */
    internal data class Model(
        val guild: Guild,
        val manageGuildContext: ManageGuildContext,
        val canManageGuildRoleSubscriptions: Boolean,
        val hasGuildRoleSubscriptions: Boolean,
    ) {
        companion object
    }

    companion object {
        private const val HEADER_ICON_SIZE_DP = 128
        private const val INTENT_EXTRA_GUILD_ID = "INTENT_EXTRA_GUILD_ID"
        private const val INVALID_GUILD_ID = -1L
        private val SECTIONS = listOf(
            R.id.server_settings_section_general_settings to listOf(R.id.server_settings_option_overview, R.id.server_settings_server_tag_option, R.id.server_settings_engagement_option, R.id.server_settings_boost_perks_option),
            R.id.server_settings_section_expression to listOf(R.id.server_settings_emojis_option, R.id.server_settings_stickers_option, R.id.server_settings_soundboard_option),
            R.id.server_settings_section_user_management to listOf(R.id.server_settings_members_option, R.id.server_settings_roles_option, R.id.server_settings_instant_invites_option, R.id.server_settings_access_option),
            R.id.server_settings_section_apps to listOf(R.id.server_settings_option_integrations, R.id.server_settings_app_directory_option),
            R.id.server_settings_section_moderation to listOf(R.id.server_settings_option_moderation, R.id.server_settings_option_audit_log, R.id.server_settings_bans_option),
            R.id.server_settings_section_community to listOf(R.id.server_settings_community_overview_option, R.id.server_settings_onboarding_option),
            R.id.server_settings_section_final to listOf(R.id.server_settings_template_option, R.id.server_settings_delete_option))
        fun newInstance(guildId: Long) = WidgetServerSettings().apply { arguments = Bundle().apply { putLong(INTENT_EXTRA_GUILD_ID, guildId) } }
        fun launch(context: Context, guildId: Long) = SettingsNavigation.launch(context, WidgetServerSettings::class.java, Intent().putExtra(INTENT_EXTRA_GUILD_ID, guildId))
    }
}
