package com.discord.widgets.servers

import android.content.Context
import android.content.Intent
import android.view.View
import androidx.core.view.isVisible
import com.discord.R
import com.discord.api.channel.Channel
import com.discord.api.guild.GuildFeature
import com.discord.api.guild.GuildSafetyAlertsChannelUpdate
import com.discord.api.guild.automod.AutoModRule
import com.discord.api.permission.Permission
import com.discord.api.role.GuildRoleSettingsUpdate
import com.discord.app.AppFragment
import com.discord.databinding.WidgetServerSettingsSafetyBinding
import com.discord.nullserializable.NullSerializable
import com.discord.stores.StoreStream
import com.discord.utilities.color.ColorCompat
import com.discord.utilities.guilds.GuildFeatureUpdates
import com.discord.utilities.permissions.PermissionUtils
import com.discord.utilities.rest.RestAPI
import com.discord.utilities.rx.appSubscribe
import com.discord.utilities.rx.restSubscribeOn
import com.discord.utilities.rx.ui
import com.discord.widgets.notice.WidgetNoticeDialog
import com.discord.widgets.settings.SettingsNavigation
import rx.Observable

class WidgetServerSettingsSafety : AppFragment(R.layout.widget_server_settings_safety) {
    private val guildId get() = mostRecentIntent.getLongExtra(GUILD, 0L)
    private var bound: WidgetServerSettingsSafetyBinding? = null
    private var accountId = 0L
    private var busy = false
    private var loading = false
    private var features: List<String>? = null
    private var rules: List<AutoModRule>? = null
    private fun allowed(permission: Long = Permission.MANAGE_GUILD, owner: Boolean = false): Boolean {
        val guild = StoreStream.getGuilds().getGuild(guildId) ?: return false
        val me = StoreStream.getUsers().getMe()
        return me.id == accountId && (!owner || guild.ownerId == me.id) && PermissionUtils.canAndIsElevated(permission,
            StoreStream.getPermissions().getGuildPermissions()[guildId], me.mfaEnabled, guild.mfaLevel)
    }
    override fun onViewBound(view: View) {
        super.onViewBound(view)
        val b = WidgetServerSettingsSafetyBinding.bind(view).also { bound = it }
        accountId = StoreStream.getUsers().getMe().id
        setActionBarTitle(R.string.server_safety_title); setActionBarDisplayHomeAsUpEnabled()
        b.safetyReload.setOnClickListener { load() }
        b.safetyAlerts.setContainerClickListener {
            val guild = StoreStream.getGuilds().getGuild(guildId) ?: return@setContainerClickListener
            val enabled = alertsEnabled() ?: return@setContainerClickListener
            if (!enabled && guild.safetyAlertsChannelId == null) {
                WidgetNoticeDialog.show(parentFragmentManager, headerText = getString(R.string.server_safety_alerts),
                    bodyText = getString(R.string.server_safety_alert_channel_required), okText = getString(R.string.okay)); return@setContainerClickListener
            }
            val community = guild.hasFeature(GuildFeature.COMMUNITY)
            val flag = if (community) "RAID_ALERTS_DISABLED" else "NON_COMMUNITY_RAID_ALERTS"
            val enable = if (enabled == community) setOf(flag) else emptySet()
            val disable = if (enable.isEmpty()) setOf(flag) else emptySet()
            GuildFeatureUpdates.updateCurrent(guildId, enable, disable)?.let { write(it) }
        }
        b.safetyChannel.setOnClickListener {
            val channels = StoreStream.getChannels().getChannelsForGuild(guildId).values.filter { channel ->
                channel.type in listOf(Channel.GUILD_TEXT, Channel.GUILD_ANNOUNCEMENT) &&
                    PermissionUtils.can(Permission.VIEW_CHANNEL, StoreStream.getPermissions().getPermissionsByChannel()[channel.id])
            }
            if (allowed() && !busy) ServerManagementSelectionSheet.show(parentFragmentManager, CHANNEL,
                getString(R.string.server_safety_alerts), listOf(0L to getString(R.string.none)) + channels.map { it.id to it.name.orEmpty() },
                listOf(StoreStream.getGuilds().getGuild(guildId)?.safetyAlertsChannelId ?: 0L))
        }
        parentFragmentManager.setFragmentResultListener(CHANNEL, viewLifecycleOwner) { _, result ->
            val id = result.getLongArray(ServerManagementSelectionSheet.RESULT_IDS)?.firstOrNull() ?: return@setFragmentResultListener
            val encoded: NullSerializable<Long> = if (id == 0L) NullSerializable.Null() else NullSerializable.Value(id)
            write(RestAPI.api.updateGuildSafetyAlertsChannel(guildId, GuildSafetyAlertsChannelUpdate(encoded)))
        }
        b.safetyVerification.setOnClickListener { WidgetServerSettingsModeration.launch(it.context, guildId) }
        b.safetyMedia.setOnClickListener { WidgetServerSettingsModeration.launch(it.context, guildId) }
        b.safetyAutomod.setOnClickListener { WidgetServerSettingsAutoMod.launch(it.context, guildId) }
        b.safetyMfa.setOnClickListener { if (allowed(owner = true)) WidgetServerSettingsSecurity.launch(it.context, guildId) }
        b.safetyPrune.setContainerClickListener {
            if (allowed(owner = true) && features != null) {
                val enabled = features?.contains("PRUNE_REQUIRES_ADMIN") == true
                GuildFeatureUpdates.updateCurrent(guildId, enable = if (!enabled) setOf("PRUNE_REQUIRES_ADMIN") else emptySet(),
                    disable = if (enabled) setOf("PRUNE_REQUIRES_ADMIN") else emptySet())?.let { write(it, owner = true) }
            }
        }
        b.safetyRisky.setOnClickListener { inspectRisky() }
        parentFragmentManager.setFragmentResultListener(RISKY, viewLifecycleOwner) { _, result ->
            val selected = (result.getLongArray(ServerManagementSelectionSheet.RESULT_IDS) ?: longArrayOf()).toSet().intersect(RISKS.map { it.first }.toSet())
            if (selected.isNotEmpty()) confirmRemoval(selected)
        }
    }
    override fun onViewBoundOrOnResume() {
        super.onViewBoundOrOnResume()
        Observable.combineLatest(StoreStream.getGuilds().observeGuild(guildId), StoreStream.getPermissions().observePermissionsForGuild(guildId),
            StoreStream.getUsers().observeMeId(), StoreStream.getGuilds().observeRoles(guildId)) { _, _, _, _ -> allowed() }
            .ui(this).appSubscribe(javaClass) { if (!it) appActivity?.onBackPressed() else render() }
        load()
    }
    private fun load() {
        if (!allowed() || loading) return
        loading = true; render()
        Observable.zip(RestAPI.api.getGuildFeatureSnapshot(guildId).map { it.features }.onErrorReturn { null },
            RestAPI.api.getGuildAutoModRules(guildId).map { it as List<AutoModRule>? }.onErrorReturn { null }) { flags, list -> flags to list }
            .restSubscribeOn(retry = false).ui(this).appSubscribe(javaClass, onTerminated = { loading = false; render() }, onNext = { (flags, list) ->
                if (allowed()) { features = flags; rules = list }
            })
    }
    private fun alertsEnabled(): Boolean? {
        val flags = features ?: return null
        return if (StoreStream.getGuilds().getGuild(guildId)?.hasFeature(GuildFeature.COMMUNITY) == true) "RAID_ALERTS_DISABLED" !in flags
            else "NON_COMMUNITY_RAID_ALERTS" in flags
    }
    private fun <T> write(operation: Observable<T>, permission: Long = Permission.MANAGE_GUILD, owner: Boolean = false) {
        if (!allowed(permission, owner) || busy) return
        busy = true; render()
        Observable.defer {
            if (allowed(permission, owner)) operation else Observable.error<T>(IllegalStateException(getString(R.string.channel_settings_access_changed)))
        }.restSubscribeOn(retry = false).ui(this).appSubscribe(javaClass, context = context,
            onTerminated = { busy = false; load(); render() }, onNext = {})
    }
    private fun inspectRisky() {
        if (!allowed(Permission.MANAGE_ROLES) || busy) return
        val role = StoreStream.getGuilds().getRoles()[guildId]?.get(guildId) ?: return
        val options = RISKS.filter { role.permissions and it.first != 0L }.map { it.first to getString(it.second) }
        if (options.isNotEmpty()) ServerManagementSelectionSheet.show(parentFragmentManager, RISKY,
            getString(R.string.server_safety_risky, options.size), options, limit = options.size)
    }
    private fun confirmRemoval(selected: Set<Long>) {
        if (!allowed(Permission.MANAGE_ROLES) || busy) return
        val labels = RISKS.filter { it.first in selected }.joinToString("\n") { getString(it.second) }
        WidgetNoticeDialog.show(parentFragmentManager, headerText = getString(R.string.server_safety_title),
            bodyText = getString(R.string.server_safety_remove_confirm, labels), okText = getString(R.string.remove), cancelText = getString(R.string.cancel),
            listenerMap = mapOf(R.id.notice_ok to {
                val mask = selected.fold(0L) { bits, bit -> bits or bit }
                val operation = RestAPI.api.getGuildRolesForManagement(guildId).flatMap { roles ->
                    check(allowed(Permission.MANAGE_ROLES)) { getString(R.string.channel_settings_access_changed) }
                    val me = StoreStream.getUsers().getMe()
                    val model = requireNotNull(WidgetServerSettingsEditRole.Model.create(guildId, guildId, me, StoreStream.getGuilds().getGuild(guildId),
                        StoreStream.getGuilds().getMembers()[guildId]?.get(me.id), roles.associateBy { it.id }, StoreStream.getPermissions().getGuildPermissions()[guildId]))
                    check(model.canManage() && (model.owner || !selected.any { model.isSingular(it) && (model.manageStatus == WidgetServerSettingsEditRole.Model.ManageStatus.CAN_MANAGE_CONDITIONAL || it == Permission.ADMINISTRATOR) })) { getString(R.string.help_role_locked_mine) }
                    RestAPI.api.updateRoleFields(guildId, guildId, GuildRoleSettingsUpdate(permissions = model.role.permissions and mask.inv()))
                }
                write(operation, Permission.MANAGE_ROLES)
            }))
    }
    private fun render() {
        val b = bound ?: return
        val guild = StoreStream.getGuilds().getGuild(guildId) ?: return
        val role = StoreStream.getGuilds().getRoles()[guildId]?.get(guildId)
        val risky = role?.let { r -> RISKS.count { r.permissions and it.first != 0L } }
        setActionBarSubtitle(guild.name)
        b.safetyStatus.isVisible = loading || features == null || rules == null
        b.safetyStatus.setText(if (loading) R.string.loading else R.string.server_safety_failed)
        b.safetyReload.isEnabled = !busy && !loading
        val alerts = alertsEnabled()
        b.safetyAlerts.setChecked(alerts == true, false); b.safetyAlerts.isEnabled = alerts != null && !busy
        b.safetyRaidCount.text = alerts?.let { getString(R.string.server_safety_enabled, if (it) 1 else 0) } ?: getString(R.string.server_access_unavailable)
        b.safetyChannel.text = getString(R.string.server_safety_channel, StoreStream.getChannels().getChannel(guild.safetyAlertsChannelId ?: 0L)?.name ?: getString(R.string.none))
        b.safetyChannel.isEnabled = !busy
        b.safetyDmCount.text = getString(R.string.server_safety_enabled, (if (guild.verificationLevel.apiValue > 0) 1 else 0) + (if (guild.explicitContentFilter.apiValue > 0) 1 else 0))
        b.safetyVerification.text = getString(R.string.server_safety_verification, guild.verificationLevel.name)
        b.safetyMedia.text = getString(R.string.server_safety_media, guild.explicitContentFilter.name)
        b.safetyAutomodCount.text = rules?.let { getString(R.string.server_safety_rules_count, it.count { rule -> rule.enabled }, it.size) } ?: getString(R.string.server_access_unavailable)
        b.safetyMfa.text = getString(R.string.server_safety_mfa, getString(if (guild.mfaLevel > 0) R.string.server_onboarding_on else R.string.server_onboarding_off))
        b.safetyMfa.isEnabled = allowed(owner = true) && !busy
        val prune = features?.contains("PRUNE_REQUIRES_ADMIN")
        b.safetyPrune.setChecked(prune == true, false); b.safetyPrune.isEnabled = prune != null && allowed(owner = true) && !busy
        b.safetyPermissionsCount.text = if (prune == null || risky == null) getString(R.string.server_access_unavailable) else getString(R.string.server_safety_enabled,
            (if (guild.mfaLevel > 0) 1 else 0) + (if (prune) 1 else 0) + (if (risky == 0) 1 else 0))
        b.safetyRisky.text = when (risky) { null -> getString(R.string.server_access_unavailable); 0 -> getString(R.string.server_safety_safe); else -> getString(R.string.server_safety_risky, risky) }
        b.safetyRisky.setTextColor(if (risky == 0) ColorCompat.getColor(requireContext(), R.color.status_green_600) else ColorCompat.getThemedColor(requireContext(), R.attr.colorInteractiveNormal))
        b.safetyRisky.isEnabled = risky != null && risky > 0 && allowed(Permission.MANAGE_ROLES) && !busy
    }
    override fun onPause() { loading = false; busy = false; super.onPause() }
    override fun onDestroyView() { bound = null; super.onDestroyView() }
    companion object {
        private const val GUILD = "GUILD_ID"
        private const val CHANNEL = "safety_channel"
        private const val RISKY = "safety_risky"
        internal val RISKS = listOf(Permission.ADMINISTRATOR to R.string.server_safety_admin,
            Permission.MANAGE_GUILD to R.string.server_safety_manage_server, Permission.MANAGE_ROLES to R.string.server_safety_manage_roles,
            Permission.MANAGE_CHANNELS to R.string.server_safety_manage_channels, Permission.MANAGE_WEBHOOKS to R.string.server_safety_manage_webhooks,
            Permission.KICK_MEMBERS to R.string.server_safety_kick, Permission.BAN_MEMBERS to R.string.server_safety_ban,
            Permission.MENTION_EVERYONE to R.string.server_safety_mentions)
        fun launch(context: Context, guildId: Long) = SettingsNavigation.launch(context, WidgetServerSettingsSafety::class.java, Intent().putExtra(GUILD, guildId))
    }
}
