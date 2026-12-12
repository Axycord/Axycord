package com.discord.widgets.servers

import android.content.Context
import android.content.Intent
import android.view.View
import android.widget.LinearLayout
import androidx.core.view.isVisible
import androidx.core.view.updateLayoutParams
import androidx.core.content.ContextCompat
import com.discord.R
import com.discord.api.guild.GuildFeature
import com.discord.api.permission.Permission
import com.discord.app.AppFragment
import com.discord.api.guild.GuildOnboardingEmoji
import com.discord.api.guild.guide.GuideTask
import com.discord.databinding.ServerGuideRowBinding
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
        if (accountId == 0L) accountId = StoreStream.getUsers().getMe().id
        setActionBarTitle(getString(R.string.server_guide_home), leadingDrawableRes = R.drawable.ic_server_guide_home_20dp)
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
            b.guideRefresh.isVisible = state?.failed == true || state?.completionFailed == true
            b.guideRefresh.isEnabled = state?.loading != true
            b.guideStatus.isVisible = !available || state?.completionFailed == true || state?.failed == true
            b.guideStatus.setText(when {
                state?.loading == true && settings == null -> R.string.loading
                state?.failed == true -> R.string.server_guide_unavailable
                state?.completionFailed == true -> R.string.server_guide_completion_unavailable
                else -> R.string.server_guide_not_configured
            })
            if (!available || settings == null || state == null) return@appSubscribe

            b.guideName.text = guild.name
            val guildBadge = when {
                guild.hasFeature(GuildFeature.VERIFIED) -> R.drawable.ic_verified_badge
                guild.hasFeature(GuildFeature.PARTNERED) -> R.drawable.ic_partnered_badge
                else -> 0
            }
            b.guideName.setCompoundDrawablesRelativeWithIntrinsicBounds(0, 0, guildBadge, 0)
            b.guideDescription.text = guild.description
            b.guideDescription.isVisible = !guild.description.isNullOrEmpty()
            val header = state.metadata?.homeHeader.guideAsset("home-headers", guildId)
                ?: IconUtils.getBannerForGuild(guild)
            b.guideBanner.isVisible = header != null
            b.guideSheet.updateLayoutParams<LinearLayout.LayoutParams> { topMargin = if (header != null) dp(-12) else 0 }
            b.guideIconFrame.updateLayoutParams<LinearLayout.LayoutParams> { topMargin = if (header != null) dp(-20) else dp(12) }
            IconUtils.setIcon(b.guideBanner, header)
            IconUtils.setIcon(b.guideIcon, IconUtils.getForGuild(guild))
            val online = state.metadata?.approximatePresenceCount
            val members = state.metadata?.approximateMemberCount
            b.guideOnline.text = online?.let { getString(R.string.server_guide_online_count, it) }
            b.guideOnline.isVisible = online != null
            b.guideCounts.text = members?.let { getString(R.string.server_guide_member_count, it) }
            b.guideCounts.isVisible = members != null
            b.guideDiscoverable.isVisible = guild.hasFeature(GuildFeature.DISCOVERABLE)
            b.guideMetadata.isVisible = b.guideDiscoverable.isVisible || online != null || members != null
            ContextCompat.getDrawable(requireContext(), R.drawable.drawable_circle_green)?.mutate()?.let { dot ->
                dot.setBounds(0, 0, dp(8), dp(8))
                b.guideOnline.setCompoundDrawablesRelative(dot, null, null, null)
            }
            ContextCompat.getDrawable(requireContext(), R.drawable.ic_compass)?.mutate()?.let { compass ->
                compass.setBounds(0, 0, dp(14), dp(14))
                compass.setTint(b.guideDiscoverable.currentTextColor)
                b.guideDiscoverable.setCompoundDrawablesRelative(compass, null, null, null)
            }

            val meUser = StoreStream.getUsers().getMe()
            b.guideWelcome.text = settings.welcomeMessage?.message.orEmpty()
                .replace("[@username]", meUser.globalName ?: meUser.username)
            b.guideWelcome.isVisible = b.guideWelcome.text.isNotBlank()
            b.guideAuthors.removeAllViews()
            settings.welcomeMessage?.authorIds.orEmpty().forEach { id ->
                val user = StoreStream.getUsers().getUsers()[id] ?: return@forEach
                row(b.guideAuthors, user.globalName ?: user.username, "", null) {
                    WidgetUserSheet.show(parentFragmentManager, id, guildId = guildId)
                }
            }
            b.guideTasks.removeAllViews()
            val tasks = settings.newMemberActions.orEmpty().filter { canRead(it.channelId) }
            b.guideTasksTitle.isVisible = tasks.isNotEmpty()
            val completions = state.completions
            b.guideTasksTitle.text = if (completions == null) getString(R.string.server_guide_tasks) else
                getString(R.string.server_guide_task_progress, tasks.count { completions[it.channelId] == true }, tasks.size)
            tasks.forEach { task ->
                val completed = state.completions?.get(task.channelId)
                val status = when (completed) { true -> getString(R.string.server_guide_task_complete)
                    false, null -> if (state.completions != null) getString(R.string.server_guide_task_pending) else "" }
                val instruction = when (task.actionType) {
                    GuideTask.VIEW -> getString(R.string.server_guide_view_channel)
                    GuideTask.CHAT -> getString(R.string.server_guide_chat_channel)
                    else -> ""
                }
                val description = listOfNotNull(task.description, instruction, status).filter(String::isNotBlank)
                row(b.guideTasks, task.title.orEmpty(), description.joinToString(" \u00b7 "),
                    task.icon.guideAsset("new-member-actions", task.channelId), task.emoji) {
                    if (canRead(task.channelId)) {
                        StoreStream.selectChannel(guildId, task.channelId)
                        appActivity?.onBackPressed()
                    }
                }
            }
            b.guideResources.removeAllViews()
            val resources = settings.resourceChannels.orEmpty().filter { canRead(it.channelId, readHistory = true) }
            b.guideResources.isVisible = resources.isNotEmpty()
            resources.forEach { resource ->
                row(b.guideResources, resource.title.orEmpty(), resource.description.orEmpty(),
                    resource.icon.guideAsset("resource-channels", resource.channelId), resource.emoji) {
                    WidgetServerGuideResource.launch(requireContext(), guildId, resource.channelId)
                }
            }
        }
    }
    private fun canRead(channelId: Long, readHistory: Boolean = false): Boolean {
        val permissions = StoreStream.getPermissions().getPermissionsByChannel()[channelId]
        return StoreStream.getUsers().getMe().id == accountId &&
            StoreStream.getChannels().getChannel(channelId)?.guildId == guildId &&
            PermissionUtils.can(Permission.VIEW_CHANNEL, permissions) &&
            (!readHistory || PermissionUtils.can(Permission.READ_MESSAGE_HISTORY, permissions))
    }

    private fun String?.guideAsset(directory: String, resourceId: Long): String? = this
        ?.takeIf { it.matches(Regex("[A-Za-z0-9_]+")) }
        ?.let { "${IconUtils.CDN_HOST}/$directory/$resourceId/$it.png" }

    private fun row(parent: LinearLayout, title: String, description: String, icon: String?,
        emoji: GuildOnboardingEmoji? = null, action: () -> Unit) {
        val row = ServerGuideRowBinding.inflate(layoutInflater, parent, false)
        val unicode = emoji?.takeIf { it.id == null }?.name?.takeIf(String::isNotBlank)
        row.guideRowTitle.text = title
        row.guideRowDescription.text = description
        row.guideRowDescription.isVisible = description.isNotBlank()
        val image = icon ?: emoji?.id?.let { IconUtils.getForEmoji(it, false) }
        row.guideRowEmoji.text = unicode
        row.guideRowEmoji.isVisible = image == null && unicode != null

        row.guideRowImage.isVisible = image != null
        IconUtils.setIcon(row.guideRowImage, image)
        row.root.setOnClickListener { action() }
        parent.addView(row.root)
    }
    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    override fun onDestroyView() { bound = null; super.onDestroyView() }
    companion object {
        private const val GUILD = "GUILD_ID"
        fun launch(context: Context, guildId: Long) {
            val guild = StoreStream.getGuilds().getGuild(guildId) ?: return
            if (!guild.hasFeature(GuildFeature.GUILD_SERVER_GUIDE) || StoreStream.getLurking().isLurking(guild)) return
            SettingsNavigation.launch(context, WidgetServerGuide::class.java, Intent().putExtra(GUILD, guildId))
        }
    }
}
