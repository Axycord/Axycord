package com.discord.utilities.guilds

import com.discord.api.channel.Channel
import com.discord.api.guild.onboarding.GuildOnboardingSettings
import com.discord.api.permission.Permission
import com.discord.api.role.GuildRole
import com.discord.stores.StoreStream
import com.discord.utilities.permissions.PermissionUtils

/** Ordinary @everyone access, deliberately evaluated without the administrator/owner bypass. */
object GuildManagementEligibility {
    fun everyonePermissions(guildId: Long, channel: Channel): Long {
        val everyone = StoreStream.getGuilds().getRoles()[guildId]?.get(guildId) ?: return Permission.NONE
        return PermissionUtils.computeNonThreadPermissions(0L, guildId, -1L, null,
            mapOf(guildId to everyone), channel.permissionOverwrites)
    }
    fun publicChannel(guildId: Long, channel: Channel): Boolean = channel.guildId == guildId &&
        channel.type in listOf(Channel.GUILD_TEXT, Channel.GUILD_ANNOUNCEMENT, Channel.GUILD_VOICE,
            Channel.GUILD_STAGE_VOICE, Channel.GUILD_FORUM, Channel.GUILD_MEDIA) &&
        PermissionUtils.can(Permission.VIEW_CHANNEL, everyonePermissions(guildId, channel))

    fun chattableChannel(guildId: Long, channel: Channel): Boolean = publicChannel(guildId, channel) &&
        channel.type in listOf(Channel.GUILD_TEXT, Channel.GUILD_ANNOUNCEMENT, Channel.GUILD_FORUM, Channel.GUILD_MEDIA) &&
        PermissionUtils.can(Permission.SEND_MESSAGES, everyonePermissions(guildId, channel))

    fun resourceChannel(guildId: Long, channel: Channel): Boolean = channel.type == Channel.GUILD_TEXT &&
        publicChannel(guildId, channel) && !PermissionUtils.can(Permission.SEND_MESSAGES, everyonePermissions(guildId, channel))

    fun assignableRoles(guildId: Long): List<GuildRole> {
        val guild = StoreStream.getGuilds().getGuild(guildId) ?: return emptyList()
        val me = StoreStream.getUsers().getMe()
        val roles = StoreStream.getGuilds().getRoles()[guildId].orEmpty()
        val top = RoleUtils.getHighestRole(roles, StoreStream.getGuilds().getMember(guildId, me.id))
        return roles.values.filter { role -> role.id != guildId && !role.managed &&
            (guild.isOwner(me.id) || RoleUtils.rankIsHigher(top, role)) }
            .sortedWith(RoleUtils.ROLE_COMPARATOR)
    }

    data class Coverage(val total: Int, val chattable: Int, val unavailable: Int) {
        val eligible get() = total >= 7 && chattable >= 5 && unavailable == 0
    }
    fun coverage(settings: GuildOnboardingSettings): Coverage {
        val ids = (settings.defaultChannelIds + if (settings.mode == 1)
            settings.prompts.filter { it.inOnboarding }.flatMap { it.options }.flatMap { it.channelIds } else emptyList()).toSet()
        val channels = StoreStream.getChannels().getChannelsForGuild(settings.guildId)
        val public = ids.mapNotNull(channels::get).filter { publicChannel(settings.guildId, it) }
        return Coverage(public.size, public.count { chattableChannel(settings.guildId, it) }, ids.size - public.size)
    }
}
