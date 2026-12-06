package com.discord.widgets.servers

import android.content.Context
import android.content.Intent
import android.view.View
import android.widget.LinearLayout
import androidx.core.view.isVisible
import com.discord.R
import com.discord.api.guild.GuildFeature
import com.discord.api.permission.Permission
import com.discord.app.AppFragment
import com.discord.databinding.ServerManagementReorderItemBinding
import com.discord.databinding.WidgetServerGuideBinding
import com.discord.stores.StoreGuildGuide
import com.discord.stores.StoreStream
import com.discord.utilities.icon.IconUtils
import com.discord.utilities.permissions.PermissionUtils
import com.discord.utilities.rx.appSubscribe
import com.discord.utilities.rx.ui
import com.discord.widgets.settings.SettingsNavigation
import com.discord.widgets.user.usersheet.WidgetUserSheet
import rx.Observable

/** Member surface: availability and completion come from the guild, never administrator permission. */
class WidgetServerGuide : AppFragment(R.layout.widget_server_guide) {
    private val guildId get() = mostRecentIntent.getLongExtra(GUILD, 0L)
    private var bound: WidgetServerGuideBinding? = null
    private var accountId = 0L

    override fun onViewBound(view: View) {
        super.onViewBound(view)
        bound = WidgetServerGuideBinding.bind(view)
        accountId = StoreStream.getUsers().getMe().id
        setActionBarTitle(R.string.server_guide_page)
        setActionBarDisplayHomeAsUpEnabled()
        bound?.guideRefresh?.setOnClickListener { StoreStream.getGuildGuide().refresh(guildId) }
    }

    override fun onViewBoundOrOnResume() {
        super.onViewBoundOrOnResume()
        Observable.combineLatest(StoreStream.getGuildGuide().observe(guildId),
            StoreStream.getGuilds().observeGuild(guildId), StoreStream.getUsers().observeMeId(),
            StoreStream.getPermissions().observeChannelPermissionsForGuild(guildId),
            StoreStream.getUsers().observeAllUsers()) { guide, guild, me, _, _ ->
            Triple(guide, guild, me)
        }.ui(this).appSubscribe(javaClass) { (state, guild, me) ->
            if (me != accountId || guild == null) { appActivity?.onBackPressed(); return@appSubscribe }
            val b = bound ?: return@appSubscribe
            val settings = state?.settings
            val available = settings?.enabled == true && guild.hasFeature(GuildFeature.GUILD_SERVER_GUIDE)
            b.guideContent.isVisible = available
            b.guideRefresh.isEnabled = state?.loading != true
            b.guideStatus.isVisible = !available || state?.completionFailed == true || state?.failed == true
            b.guideStatus.setText(when {
                state?.loading == true && settings == null -> R.string.loading
                state?.failed == true -> R.string.server_guide_unavailable
                state?.completionFailed == true -> R.string.server_guide_completion_unavailable
                else -> R.string.server_guide_not_configured
            })
            if (!available || settings == null || state == null) return@appSubscribe
            setActionBarSubtitle(guild.name)
            b.guideName.text = guild.name
            b.guideDescription.text = guild.description
            b.guideDescription.isVisible = !guild.description.isNullOrEmpty()
            val header = if (state.metadata != null) state.metadata.homeHeader else guild.homeHeader
            b.guideBanner.isVisible = header != null && guild.hasFeature(GuildFeature.BANNER)
            IconUtils.setIcon(b.guideBanner, IconUtils.getGuildGuideHeader(guildId, header))
            IconUtils.setIcon(b.guideIcon, IconUtils.getForGuild(guild))
            b.guideCounts.text = listOfNotNull(
                state.metadata?.approximateMemberCount?.let { getString(R.string.server_guide_member_count, it) },
                state.metadata?.approximatePresenceCount?.let { getString(R.string.server_guide_online_count, it) },
            ).joinToString(" · ")
            b.guideDiscoverable.isVisible = guild.hasFeature(GuildFeature.DISCOVERABLE)
            b.guideWelcome.text = settings.welcomeMessage.message
            b.guideWelcome.isVisible = settings.welcomeMessage.message.isNotEmpty()
            b.guideAuthors.removeAllViews()
            settings.welcomeMessage.authorIds.forEach { id ->
                val user = StoreStream.getUsers().getUsers()[id] ?: return@forEach
                row(b.guideAuthors, user.globalName ?: user.username, "", null) {
                    WidgetUserSheet.show(parentFragmentManager, id, guildId = guildId)
                }
            }
            b.guideTasks.removeAllViews()
            settings.newMemberActions.forEach { task ->
                val completed = state.completions?.get(task.channelId)
                val status = when (completed) { true -> getString(R.string.server_guide_task_complete)
                    false, null -> if (state.completions != null) getString(R.string.server_guide_task_pending) else "" }
                row(b.guideTasks, task.title, listOf(task.description, status).filter { it.isNotEmpty() }.joinToString(" · "), task.icon) {
                    if (canRead(task.channelId)) {
                        StoreStream.selectChannel(guildId, task.channelId)
                        appActivity?.onBackPressed()
                    }
                }
            }
            b.guideResources.removeAllViews()
            settings.resourceChannels.filter { canRead(it.channelId) }.forEach { resource ->
                row(b.guideResources, resource.title, resource.description.orEmpty(), resource.icon) {
                    WidgetServerGuideResource.launch(requireContext(), guildId, resource.channelId)
                }
            }
        }
    }
    private fun canRead(channelId: Long) = StoreStream.getChannels().getChannel(channelId)?.guildId == guildId &&
        PermissionUtils.can(Permission.VIEW_CHANNEL, StoreStream.getPermissions().getPermissionsByChannel()[channelId])

    private fun row(parent: LinearLayout, title: String, description: String, icon: String?, action: () -> Unit) {
        val row = ServerManagementReorderItemBinding.inflate(layoutInflater, parent, false)
        row.reorderTitle.text = title
        row.reorderDescription.text = description
        row.reorderDescription.isVisible = description.isNotEmpty()
        row.reorderUp.isVisible = false; row.reorderDown.isVisible = false; row.reorderRemove.isVisible = false
        row.reorderImage.isVisible = icon != null
        IconUtils.setIcon(row.reorderImage, IconUtils.getGuildGuideIcon(guildId, icon))
        row.root.setOnClickListener { action() }
        row.reorderTitle.setOnClickListener { action() }
        parent.addView(row.root)
    }
    override fun onDestroyView() { bound = null; super.onDestroyView() }
    companion object {
        private const val GUILD = "GUILD_ID"
        fun launch(context: Context, guildId: Long) = SettingsNavigation.launch(context, WidgetServerGuide::class.java, Intent().putExtra(GUILD, guildId))
    }
}
