package com.discord.widgets.channels.list.items

data class ChannelListItemGuildGuide(val hasChannelsAndRoles: Boolean) : ChannelListItem {
    override val type: Int = ChannelListItem.TYPE_GUILD_GUIDE
}
