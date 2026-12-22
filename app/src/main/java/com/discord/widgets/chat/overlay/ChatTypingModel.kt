package com.discord.widgets.chat.overlay

import com.discord.api.guild.GuildVerificationLevel
import com.discord.models.guild.UserGuildMember
import com.discord.stores.StoreChannelsSelected
import com.discord.stores.StoreSlowMode
import com.discord.stores.StoreStream
import com.discord.utilities.guilds.GuildVerificationLevelUtils
import rx.Observable

sealed class ChatTypingModel {
    object Hide : ChatTypingModel()

    data class Typing(
        val typingUsers: List<UserGuildMember>,
        val channelRateLimit: Int,
        val cooldownSecs: Int,
        val customStyle: com.discord.api.user.TypingIndicatorStyle? = null,
    ) : ChatTypingModel()

    /** Whether the bar is on screen. The chat list reserves its height so the last message clears it. */
    val showsBar: Boolean
        get() = this is Typing && (typingUsers.isNotEmpty() || channelRateLimit > 0)

    companion object {
        fun get(): Observable<ChatTypingModel> = StoreStream.getChannelsSelected()
            .observeResolvedSelectedChannel()
            .switchMap { selected ->
                when (selected) {
                    is StoreChannelsSelected.ResolvedSelectedChannel.Channel -> forChannel(selected.channel)
                    is StoreChannelsSelected.ResolvedSelectedChannel.ThreadDraft -> forDraft(selected.parentChannel)
                    else -> Observable.just(Hide)
                }
            }
            .distinctUntilChanged()

        private fun forChannel(channel: com.discord.api.channel.Channel): Observable<ChatTypingModel> =
            GuildVerificationLevelUtils.observeVerificationLevelTriggered(channel.guildId)
                .switchMap { level ->
                    if (level > GuildVerificationLevel.NONE) {
                        Observable.just(Hide)
                    } else {
                        Observable.combineLatest(
                            typingUsers(channel),
                            StoreStream.getSlowMode()
                                .observeCooldownSecs(channel.id, StoreSlowMode.Type.MessageSend),
                        ) { users, cooldown -> Typing(users.first, channel.rateLimitPerUser, cooldown, users.second) }
                    }
                }

        private fun forDraft(channel: com.discord.api.channel.Channel): Observable<ChatTypingModel> =
            StoreStream.getSlowMode()
                .observeCooldownSecs(channel.id, StoreSlowMode.Type.ThreadCreate)
                .map { Typing(emptyList(), channel.rateLimitPerUser, it) }

        internal fun singleTypingStyle(
            entries: Map<Long, com.discord.api.user.TypingIndicatorStyle?>, resolvedCount: Int,
        ) = entries.values.singleOrNull()?.takeIf { entries.size == 1 && resolvedCount == 1 }

        private fun typingUsers(channel: com.discord.api.channel.Channel): Observable<Pair<List<UserGuildMember>, com.discord.api.user.TypingIndicatorStyle?>> =
            StoreStream.getUsersTyping().observeTypingEntries(channel.id).switchMap { entries ->
                val userIds = entries.keys
                Observable.combineLatest(
                    StoreStream.getUsers().observeUsers(userIds, fetchMissing = true),
                    StoreStream.getGuilds().observeComputed(channel.guildId, userIds),
                ) { users, members ->
                    val typing = users.values.map { user -> UserGuildMember(user, members[user.id]) }.take(4)
                    typing to singleTypingStyle(entries, typing.size)
                }
            }.distinctUntilChanged()
    }
}
