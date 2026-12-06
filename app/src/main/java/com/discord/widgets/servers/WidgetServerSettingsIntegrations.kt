package com.discord.widgets.servers

import android.content.Context
import android.content.Intent
import com.discord.databinding.WidgetServerSettingsIntegrationsBinding
import com.discord.databinding.ServerManagementReorderItemBinding
import com.discord.widgets.notice.WidgetNoticeDialog
import com.discord.widgets.user.usersheet.WidgetUserSheet
import com.discord.utilities.rest.RestAPI
import com.discord.utilities.rx.restSubscribeOn
import android.text.method.LinkMovementMethod
import android.view.View
import android.widget.TextView
import androidx.core.view.isVisible
import com.discord.R
import com.discord.api.permission.Permission
import com.discord.app.AppFragment
import com.discord.models.domain.ModelGuildIntegration
import com.discord.models.domain.ModelWebhook
import com.discord.models.guild.Guild
import com.discord.models.user.MeUser
import com.discord.stores.StoreStream
import com.discord.utilities.permissions.PermissionUtils
import com.discord.utilities.rx.appSubscribe
import com.discord.utilities.rx.computationLatest
import com.discord.utilities.rx.ui
import com.discord.widgets.integrations.WidgetWebhooks
import com.discord.widgets.settings.SettingsNavigation
import com.discord.widgets.settings.SettingsStrings
import rx.Observable

/**
 * Entry point for everything that posts into a guild from outside it: webhooks, followed
 * announcement channels, and the Twitch/YouTube subscriber sync.
 */
class WidgetServerSettingsIntegrations : AppFragment(R.layout.widget_server_settings_integrations) {

    private var bound: WidgetServerSettingsIntegrationsBinding? = null
    private val binding get() = requireNotNull(bound)
    private var accountId = 0L
    private var removing = false

    private val guildId: Long
        get() = mostRecentIntent.getLongExtra(INTENT_EXTRA_GUILD_ID, INVALID_GUILD_ID)

    override fun onViewBound(view: View) {
        super.onViewBound(view)
        bound = WidgetServerSettingsIntegrationsBinding.bind(view)
        accountId = StoreStream.getUsers().getMe().id
        binding.integrationsRetry.setOnClickListener { StoreStream.getGuildIntegrations().refresh(guildId) }
        setActionBarDisplayHomeAsUpEnabled()
        setActionBarTitle(R.string.integrations)
        val description = binding.integrationsDescription
        description.movementMethod = LinkMovementMethod.getInstance()
        description.text = SettingsStrings.render(
            requireContext(),
            R.string.integrations_overview_description_guild,
            "helpdeskArticle" to INTEGRATIONS_ARTICLE_URL,
        )
        binding.integrationsWebhooks.setOnClickListener {
            WidgetWebhooks.launch(requireContext(), guildId, 0L, ModelWebhook.TYPE_INCOMING)
        }
        binding.integrationsChannelsFollowed.setOnClickListener {
            WidgetWebhooks.launch(requireContext(), guildId, 0L, ModelWebhook.TYPE_CHANNEL_FOLLOWER)
        }
        binding.integrationsTwitch.setOnClickListener {
            WidgetServerSettingsIntegrationPlatform.launch(requireContext(), guildId, ModelGuildIntegration.TYPE_TWITCH)
        }
        binding.integrationsYoutube.setOnClickListener {
            WidgetServerSettingsIntegrationPlatform.launch(requireContext(), guildId, ModelGuildIntegration.TYPE_YOUTUBE)
        }
    }

    override fun onResume() {
        super.onResume()
        StoreStream.getGuildIntegrations().onIntegrationScreenOpened(guildId)
        StoreStream.getGuildIntegrations().observeLoadState(guildId).ui(this).appSubscribe(javaClass) { state ->
            binding.integrationsStatus.isVisible = state.loading || state.failed
            binding.integrationsStatus.setText(if (state.failed) R.string.integrations_load_failed else R.string.loading)
            binding.integrationsRetry.isVisible = state.failed
        }
        StoreStream.getGuildIntegrations().get(guildId).ui(this).appSubscribe(javaClass) { integrations ->
            binding.integrationsApplications.removeAllViews()
            integrations.orEmpty().values.filter { it.type !in ModelGuildIntegration.SUPPORTED_TYPES }.forEach { integration ->
                val row = ServerManagementReorderItemBinding.inflate(layoutInflater, binding.integrationsApplications, false)
                row.reorderTitle.text = integration.application?.name ?: integration.name
                row.reorderDescription.text = listOfNotNull(integration.application?.description,
                    integration.type, integration.scopes?.joinToString(", ")).joinToString("\n")
                row.reorderUp.isVisible = false; row.reorderDown.isVisible = false
                row.reorderRemove.isVisible = canManage()
                row.reorderRemove.setOnClickListener { confirmRemove(integration) }
                val botId = integration.application?.bot?.id
                if (botId != null) row.reorderTitle.setOnClickListener { WidgetUserSheet.show(parentFragmentManager, botId, guildId = guildId) }
                else row.reorderTitle.setCompoundDrawablesRelativeWithIntrinsicBounds(0, 0, 0, 0)
                binding.integrationsApplications.addView(row.root)
            }
        }
        Model.observe(guildId).ui(this).appSubscribe(WidgetServerSettingsIntegrations::class.java) {
            if (it == null) appActivity?.finish() else render(it)
        }
    }

    override fun onPause() {
        StoreStream.getGuildIntegrations().onIntegrationScreenClosed()
        super.onPause()
    }

    private fun render(model: Model) {
        if (bound == null || StoreStream.getUsers().getMe().id != accountId) { appActivity?.onBackPressed(); return }
        setActionBarSubtitle(model.guildName)
        binding.integrationsWebhooks.isVisible = model.canManageWebhooks
        binding.integrationsChannelsFollowed.isVisible = model.canManageWebhooks
        bindPlatform(
            binding.integrationsTwitch,
            binding.integrationsTwitchSubtitle,
            model.canManageGuild && model.platforms.contains(ModelGuildIntegration.TYPE_TWITCH),
            R.string.integrations_twitch,
        )
        bindPlatform(
            binding.integrationsYoutube,
            binding.integrationsYoutubeSubtitle,
            model.canManageGuild && model.platforms.contains(ModelGuildIntegration.TYPE_YOUTUBE),
            R.string.integrations_youtube,
        )
    }

    override fun onDestroyView() { bound = null; super.onDestroyView() }
    private fun canManage(): Boolean {
        val guild = StoreStream.getGuilds().getGuild(guildId) ?: return false
        val me = StoreStream.getUsers().getMe()
        return me.id == accountId && PermissionUtils.canAndIsElevated(Permission.MANAGE_GUILD,
            StoreStream.getPermissions().getGuildPermissions()[guildId], me.mfaEnabled, guild.mfaLevel)
    }
    private fun confirmRemove(integration: ModelGuildIntegration) {
        if (!canManage() || removing) return
        WidgetNoticeDialog.show(parentFragmentManager, headerText = integration.name,
            bodyText = getString(R.string.integration_remove_warning), okText = getString(R.string.remove),
            cancelText = getString(R.string.cancel), listenerMap = mapOf(R.id.notice_ok to {
                if (canManage() && !removing) {
                    removing = true
                    RestAPI.api.deleteGuildIntegration(guildId, integration.id).restSubscribeOn(retry = false).ui(this)
                        .appSubscribe(javaClass, context = context, onTerminated = { removing = false },
                            onCompleted = { if (canManage()) StoreStream.getGuildIntegrations().refresh(guildId) }, onNext = {})
                }
            }))
    }

    private fun bindPlatform(row: View, subtitle: TextView, visible: Boolean, platformNameRes: Int) {
        row.isVisible = visible
        if (visible) {
            subtitle.text = SettingsStrings.render(
                requireContext(),
                R.string.integration_connected_platform_accounts,
                "platformName" to getString(platformNameRes),
            )
        }
    }

    private data class Model(
        val guildName: String,
        val canManageWebhooks: Boolean,
        val canManageGuild: Boolean,
        val platforms: Set<String>,
    ) {
        companion object {
            fun observe(guildId: Long): Observable<Model?> = Observable.combineLatest(
                StoreStream.getGuilds().observeGuild(guildId),
                StoreStream.getUsers().observeMe(),
                StoreStream.getPermissions().observePermissionsForGuild(guildId),
                StoreStream.getGuildIntegrations().get(guildId),
            ) { guild: Guild?, me: MeUser, permissions: Long?, integrations: Map<Long, ModelGuildIntegration>? ->
                if (guild == null) return@combineLatest null
                val canManageWebhooks = PermissionUtils.canAndIsElevated(
                    Permission.MANAGE_WEBHOOKS, permissions, me.mfaEnabled, guild.mfaLevel,
                )
                val canManageGuild = PermissionUtils.canAndIsElevated(
                    Permission.MANAGE_GUILD, permissions, me.mfaEnabled, guild.mfaLevel,
                )
                if (!canManageWebhooks && !canManageGuild) return@combineLatest null
                Model(
                    guild.name,
                    canManageWebhooks,
                    canManageGuild,
                    integrations.orEmpty().values
                        .filter { it.type in ModelGuildIntegration.SUPPORTED_TYPES }
                        .mapTo(HashSet()) { it.type },
                )
            }.computationLatest().distinctUntilChanged()
        }
    }

    companion object {
        internal const val INTENT_EXTRA_GUILD_ID = "INTENT_EXTRA_GUILD_ID"
        private const val INVALID_GUILD_ID = -1L
        private const val INTEGRATIONS_ARTICLE_URL =
            "https://support.discord.com/hc/en-us/articles/360045093012"

        @JvmStatic
        fun create(context: Context, guildId: Long) = launch(context, guildId)

        fun launch(context: Context, guildId: Long) {
            StoreStream.getAnalytics().onGuildSettingsPaneViewed("INTEGRATIONS", guildId)
            SettingsNavigation.launch(
                context,
                WidgetServerSettingsIntegrations::class.java,
                Intent().putExtra(INTENT_EXTRA_GUILD_ID, guildId),
            )
        }
    }
}
