package com.discord.widgets.servers

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.view.View
import androidx.core.view.isVisible
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.discord.R
import com.discord.api.botuikit.ComponentType
import com.discord.api.message.reaction.MessageReaction
import com.discord.widgets.chat.list.WidgetChatList
import com.discord.widgets.chat.managereactions.WidgetManageReactions
import com.discord.api.channel.Channel
import com.discord.api.guild.GuildFeature
import com.discord.api.permission.Permission
import com.discord.app.AppFragment
import com.discord.databinding.WidgetServerGuideResourceBinding
import com.discord.models.guild.Guild
import com.discord.models.message.Message
import com.discord.stores.StoreStream
import com.discord.utilities.mg_recycler.MGRecyclerAdapter
import com.discord.utilities.permissions.PermissionUtils
import com.discord.utilities.rest.RestAPI
import com.discord.utilities.user.UserUtils.isPremiumTier2
import com.discord.utilities.rx.appSubscribe
import com.discord.utilities.rx.restSubscribeOn
import com.discord.utilities.rx.ui
import com.discord.widgets.botuikit.ComponentChatListState
import com.discord.widgets.chat.WidgetUrlActions
import com.discord.widgets.chat.list.ThreadSpineItemDecoration
import com.discord.widgets.chat.list.adapter.WidgetChatListAdapter
import com.discord.widgets.chat.list.adapter.WidgetChatListAdapterEventsHandler
import com.discord.widgets.chat.list.entries.ChatListEntry
import com.discord.widgets.chat.list.entries.InviteEmbedResolver
import com.discord.widgets.chat.list.model.WidgetChatListModelMessages
import com.discord.widgets.settings.SettingsNavigation
import com.discord.widgets.user.usersheet.WidgetUserSheet
import rx.Observable
import rx.Subscription
import rx.subjects.BehaviorSubject

/** Uses the native message renderer without selecting a channel or creating a composer. */
class WidgetServerGuideResource : AppFragment(R.layout.widget_server_guide_resource) {
    private val guildId get() = mostRecentIntent.getLongExtra(GUILD, 0L)
    private val channelId get() = mostRecentIntent.getLongExtra(CHANNEL, 0L)
    private var bound: WidgetServerGuideResourceBinding? = null
    private var adapter: WidgetChatListAdapter? = null
    private var accountId = 0L
    private val messages = BehaviorSubject.create<List<Message>>(emptyList())
    private var request: Subscription? = null
    private var renderRequest: Subscription? = null
    private var loading = false
    private var exhausted = false
    private var failed = false
    private var loaded = false

    override fun onViewBound(view: View) {
        super.onViewBound(view)
        retainInstance = true
        val b = WidgetServerGuideResourceBinding.bind(view).also { bound = it }
        if (accountId == 0L) accountId = StoreStream.getUsers().getMe().id
        setActionBarTitle(R.string.server_guide_resources)
        setActionBarDisplayHomeAsUpEnabled()
        val channel = StoreStream.getChannels().getChannel(channelId)
        setActionBarSubtitle(channel?.name)
        adapter = MGRecyclerAdapter.configure<ChatListEntry, WidgetChatListAdapter>(
            WidgetChatListAdapter(b.resourceMessages, this, parentFragmentManager, Events(), stickToBottom = false))
        b.resourceMessages.addItemDecoration(ThreadSpineItemDecoration(requireContext(), requireNotNull(adapter)))
        b.resourceMessages.addOnScrollListener(object : RecyclerView.OnScrollListener() {
            override fun onScrolled(recyclerView: RecyclerView, dx: Int, dy: Int) {
                val layout = recyclerView.layoutManager as? LinearLayoutManager ?: return
                if (dy > 0 && layout.findLastVisibleItemPosition() >= layout.itemCount - 8 && !failed) load()
            }
        })
        b.resourceRetry.setOnClickListener { load() }
        renderStatus()
    }

    override fun onViewBoundOrOnResume() {
        super.onViewBoundOrOnResume()
        renderRequest?.unsubscribe()
        Observable.combineLatest(StoreStream.getGuildGuide().observe(guildId),
            StoreStream.getPermissions().observePermissionsForChannel(channelId), StoreStream.getUsers().observeMeId()) { _, _, _ -> readable() }
            .switchMap { allowed ->
                if (!allowed) Observable.just(false to emptyList<ChatListEntry>()) else messages.switchMap { source ->
                    Observable.combineLatest(WidgetChatListModelMessages.MessagesWithMetadata.get(source),
                        ComponentChatListState.observeChatListComponentState(),
                        StoreStream.getUserSettings().observeIsAnimatedEmojisEnabled(),
                        StoreStream.getUserSettings().observeIsAutoPlayGifsEnabled(),
                        StoreStream.getUserSettings().observeIsRenderEmbedsEnabled()) { metadata, components, animate, autoplay, embeds ->
                        val channel = StoreStream.getChannels().getChannel(channelId)
                        if (channel == null) false to emptyList() else true to WidgetChatListModelMessages.build(
                            channel = channel, metadata = metadata,
                            guildMembers = StoreStream.getGuilds().getMembers()[guildId].orEmpty(),
                            guildRoles = StoreStream.getGuilds().getRoles()[guildId].orEmpty(),
                            ignoredAuthorIds = StoreStream.getUserRelationships().getIgnoredUserIds(),
                            blockedAuthorIds = StoreStream.getUserRelationships().getRelationships().filterValues { it == 2 }.keys,
                            permissionsForChannel = StoreStream.getPermissions().getPermissionsByChannel()[channelId],
                            animateEmojis = animate, autoPlayGifs = autoplay, renderEmbeds = embeds,
                            meUserId = accountId, componentStoreState = components, inviteResolver = InviteEmbedResolver.UNRESOLVED,
                        ).items
                    }
                }
            }.ui(this).appSubscribe(javaClass, subscriptionHandler = { renderRequest = it }) { (allowed, rows) ->
                if (StoreStream.getUsers().getMe().id != accountId) { appActivity?.onBackPressed(); return@appSubscribe }
                bound?.resourceMessages?.isVisible = allowed
                if (allowed) {
                    adapter?.data = Data(channelId, guildId, accountId, StoreStream.getGuilds().getGuild(guildId), rows,
                        StoreStream.getChannels().getChannelsForGuild(guildId).mapValues { it.value.name.orEmpty() })
                    if (!loaded && !loading && !failed) load()
                } else {
                    request?.unsubscribe(); loading = false
                    adapter?.data = Data(channelId, guildId, accountId, null, emptyList(), emptyMap())
                }
                renderStatus()
            }
        adapter?.setHandlers()
        adapter?.onResume()
    }
    private fun readable(): Boolean {
        val guild = StoreStream.getGuilds().getGuild(guildId) ?: return false
        val settings = StoreStream.getGuildGuide().get(guildId)?.settings ?: return false
        val permissions = StoreStream.getPermissions().getPermissionsByChannel()[channelId]
        return StoreStream.getUsers().getMe().id == accountId && guild.hasFeature(GuildFeature.GUILD_SERVER_GUIDE) && settings.enabled &&
            settings.resourceChannels.orEmpty().any { it.channelId == channelId } && StoreStream.getChannels().getChannel(channelId)?.guildId == guildId &&
            PermissionUtils.can(Permission.VIEW_CHANNEL or Permission.READ_MESSAGE_HISTORY, permissions)
    }
    private fun load() {
        if (loading || exhausted || !readable()) return
        loading = true; failed = false; renderStatus()
        val cursor = messages.value.maxOfOrNull { it.id } ?: channelId
        RestAPI.api.getChannelMessages(channelId, after = cursor, limit = PAGE_SIZE).restSubscribeOn(retry = false).ui(this)
            .appSubscribe(javaClass, subscriptionHandler = { request = it }, errorHandler = { loading = false; failed = true; renderStatus() }, onNext = { page ->
                loading = false
                if (!readable()) return@appSubscribe
                loaded = true; exhausted = page.size < PAGE_SIZE
                val next = (messages.value + page.map(::Message)).distinctBy { it.id }.sortedBy { it.id }
                if (next.lastOrNull()?.id == cursor) exhausted = true
                messages.onNext(next); renderStatus()
            })
    }
    private fun renderStatus() {
        val b = bound ?: return
        b.resourceStatus.isVisible = !readable() || loading || failed || loaded && messages.value.isEmpty()
        b.resourceStatus.setText(when {
            !readable() -> R.string.server_guide_resource_unavailable
            failed -> R.string.server_guide_resource_failed
            loading -> R.string.loading
            else -> R.string.server_guide_resource_empty
        })
        b.resourceRetry.isVisible = readable() && failed
    }
    private fun copy(text: CharSequence) {
        if (text.isNotEmpty()) (requireContext().getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager)
            .setPrimaryClip(ClipData.newPlainText(getString(R.string.server_guide_resources), text))
    }
    private inner class Events : WidgetChatListAdapter.EventHandler {
        override fun onReactionClicked(guildId: Long, myUserId: Long, channelId: Long, messageId: Long,
            reaction: MessageReaction, canAddReactions: Boolean, burst: Boolean) {
            if (!readable() || !canAddReactions) return
            val message = messages.value.firstOrNull { it.id == messageId } ?: return
            WidgetChatList.actionCoordinator?.toggleReaction(message, reaction.emoji,
                burst = burst && (reaction.meBurst || StoreStream.getUsers().getMe().isPremiumTier2))
        }
        override fun onReactionLongClicked(guildId: Long, channelId: Long, messageId: Long, reaction: MessageReaction, burst: Boolean) {
            if (readable()) WidgetManageReactions.show(parentFragmentManager, channelId, messageId, reaction, burst)
        }
        override fun onUserMentionClicked(userId: Long, channelId: Long, guildId: Long) =
            WidgetUserSheet.show(parentFragmentManager, userId, channelId, guildId)
        override fun onMessageAuthorAvatarClicked(message: Message, guildId: Long) {
            message.author?.id?.let { onUserMentionClicked(it, channelId, guildId) }
        }
        override fun onMessageAuthorNameClicked(message: Message, guildId: Long) = onMessageAuthorAvatarClicked(message, guildId)
        override fun onMessageLongClicked(message: Message, formattedMessage: CharSequence, isThreadStarterMessage: Boolean) = copy(formattedMessage)
        override fun onMediaLongClicked(message: Message, mediaUrl: String?, isThreadStarterMessage: Boolean) = copy(mediaUrl ?: message.content.orEmpty())
        override fun onUrlLongClicked(url: String) = WidgetUrlActions.launch(parentFragmentManager, url)
        override fun onBotUiComponentClicked(applicationId: Long, guildId: Long?, channelId: Long, messageId: Long,
            messageFlags: Long?, componentIndex: Int, customId: String?, values: List<String>?, componentType: ComponentType) {
            if (!readable()) return
            val data = WidgetChatListAdapterEventsHandler.componentInteractionData(customId, values, componentType) ?: return
            StoreStream.getInteractions().sendComponentInteraction(applicationId, guildId, channelId, messageId, componentIndex, data, messageFlags)
        }
    }
    override fun onPause() {
        renderRequest?.unsubscribe(); renderRequest = null
        request?.unsubscribe(); request = null; loading = false
        adapter?.onPause(); adapter?.disposeHandlers()
        super.onPause()
    }
    override fun onDestroyView() { adapter?.dispose(); adapter = null; bound = null; super.onDestroyView() }
    private data class Data(override val channelId: Long, override val guildId: Long, override val userId: Long,
        override val guild: Guild?, override val list: List<ChatListEntry>, override val channelNames: Map<Long, String>,
        override val myRoleIds: Set<Long> = emptySet(), override val oldestMessageId: Long = 0L,
        override val newMessagesMarkerMessageId: Long = 0L, override val isSpoilerClickAllowed: Boolean = true,
        override val hideAuthorAvatars: Boolean = true) : WidgetChatListAdapter.Data
    companion object {
        private const val GUILD = "GUILD_ID"
        private const val CHANNEL = "CHANNEL_ID"
        private const val PAGE_SIZE = 100
        fun launch(context: Context, guildId: Long, channelId: Long) = SettingsNavigation.launch(context, WidgetServerGuideResource::class.java,
            Intent().putExtra(GUILD, guildId).putExtra(CHANNEL, channelId))
    }
}
