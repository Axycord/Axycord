package com.discord.stores

import com.discord.api.guild.guide.GuildGuideSettings
import com.discord.api.guild.guide.GuildGuideMetadata
import com.discord.restapi.RestAPIInterface
import com.discord.stores.updates.ObservationDeck
import com.discord.utilities.rx.appSubscribe
import com.discord.utilities.rx.restSubscribeOn
import rx.Observable

/**
 * Account-scoped guide content and completion state. All changes use the owning store dispatcher.
 * Two channel indexes map actual VIEW visits and self MESSAGE_CREATE events to server tasks.
 */
class StoreGuildGuide(private val dispatcher: Dispatcher, private val observationDeck: ObservationDeck,
    private val users: StoreUser) : StoreV2() {
    data class State(val loading: Boolean = false, val failed: Boolean = false,
        val settings: GuildGuideSettings? = null, val metadata: GuildGuideMetadata? = null,
        val completions: Map<Long, Boolean?>? = null, val completionFailed: Boolean = false)
    private data class Fetch(val settings: GuildGuideSettings?, val metadata: GuildGuideMetadata?,
        val completions: Map<Long, Boolean?>?, val completionFailed: Boolean)
    private val states = mutableMapOf<Long, State>()
    private var snapshot: Map<Long, State> = emptyMap()
    private val requests = mutableMapOf<Long, Any>()
    private val completionsInFlight = mutableMapOf<Pair<Long, Long>, Any>()
    private val viewTasks = mutableMapOf<Long, Long>()
    private val chatTasks = mutableMapOf<Long, Long>()
    private var accountId = 0L
    private var snapshotAccountId = 0L
    private var api: RestAPIInterface? = null
    fun bindApi(value: RestAPIInterface) { api = value }

    fun get(guildId: Long): State? = snapshot[guildId].takeIf { snapshotAccountId == users.getMe().id }
    fun observe(guildId: Long): Observable<State?> {
        dispatcher.schedule { ensureAccount(); if (states[guildId] == null) fetchInternal(guildId) }
        return observationDeck.connectRx(this) { get(guildId) }.distinctUntilChanged()
    }
    fun refresh(guildId: Long) = dispatcher.schedule { ensureAccount(); fetchInternal(guildId) }
    fun acceptSettings(guildId: Long, value: GuildGuideSettings, expectedAccountId: Long) = dispatcher.schedule {
        if (users.getMeInternal().id != expectedAccountId) return@schedule
        ensureAccount(); requests.remove(guildId)
        states[guildId] = (states[guildId] ?: State()).copy(settings = value, loading = false, failed = false)
        index(guildId, value); markChanged()
    }
    fun acceptMetadata(guildId: Long, value: GuildGuideMetadata, expectedAccountId: Long) = dispatcher.schedule {
        if (users.getMeInternal().id != expectedAccountId) return@schedule
        ensureAccount()
        states[guildId] = (states[guildId] ?: State()).copy(metadata = value)
        markChanged()
    }
    @StoreThread private fun ensureAccount() {
        val current = users.getMeInternal().id
        if (current != accountId) {
            accountId = current; states.clear(); requests.clear(); completionsInFlight.clear(); viewTasks.clear(); chatTasks.clear(); markChanged()
        }
    }
    @StoreThread private fun fetchInternal(guildId: Long) {
        if (requests.containsKey(guildId) || accountId == 0L) return
        val api = api ?: return
        val token = Any(); requests[guildId] = token
        states[guildId] = (states[guildId] ?: State()).copy(loading = true, failed = false); markChanged()
        val content = api.getGuildGuide(guildId).map { response ->
            if (!response.isSuccessful) throw retrofit2.HttpException(response)
            response.body() ?: GuildGuideSettings.empty(guildId)
        }
        val metadata = api.getGuildGuideMetadata(guildId).map { it as GuildGuideMetadata? }.onErrorReturn { null }
        data class Progress(val values: Map<Long, Boolean?>?, val failed: Boolean)
        val progress = api.getGuildGuideCompletions(guildId).map { response ->
            if (!response.isSuccessful) throw retrofit2.HttpException(response)
            Progress(response.body()?.channelActions?.mapValues { it.value.completed }.orEmpty(), false)
        }.onErrorReturn { Progress(null, true) }
        Observable.zip(content, metadata, progress) { settings, details, completed ->
            Fetch(settings, details, completed.values, completed.failed)
        }.restSubscribeOn(retry = false).appSubscribe(javaClass,
            errorHandler = { dispatcher.schedule {
                if (requests[guildId] === token && accountId == users.getMeInternal().id) {
                    requests.remove(guildId); states[guildId] = (states[guildId] ?: State()).copy(loading = false, failed = true); markChanged()
                }
            } }, onNext = { result -> dispatcher.schedule {
                if (requests[guildId] === token && accountId == users.getMeInternal().id) {
                    requests.remove(guildId)
                    states[guildId] = State(settings = result.settings, metadata = result.metadata,
                        completions = result.completions, completionFailed = result.completionFailed)
                    index(guildId, result.settings); markChanged()
                }
            } })
    }
    @StoreThread private fun index(guildId: Long, settings: GuildGuideSettings?) {
        viewTasks.entries.removeAll { it.value == guildId }; chatTasks.entries.removeAll { it.value == guildId }
        if (settings?.enabled != true) return
        settings.newMemberActions.orEmpty().forEach { task ->
            when (task.actionType) { 0 -> viewTasks[task.channelId] = guildId; 1 -> chatTasks[task.channelId] = guildId }
        }
    }
    @StoreThread fun handleChannelSelected(channelId: Long) {
        ensureAccount(); viewTasks[channelId]?.let { complete(it, channelId) }
    }
    @StoreThread fun handleMessageCreated(channelId: Long, authorId: Long?) {
        ensureAccount()
        if (authorId == accountId) chatTasks[channelId]?.let { complete(it, channelId) }
    }
    @StoreThread private fun complete(guildId: Long, channelId: Long) {
        val api = api ?: return
        val key = guildId to channelId
        if (completionsInFlight.containsKey(key) || states[guildId]?.completions?.get(channelId) == true) return
        val token = Any(); completionsInFlight[key] = token
        val expectedAccount = accountId
        Observable.defer { if (users.getMe().id == expectedAccount) api.completeGuildGuideTask(guildId, channelId)
            else Observable.empty<Void>() }.restSubscribeOn(retry = false).appSubscribe(javaClass,
            errorHandler = { dispatcher.schedule {
                if (completionsInFlight[key] === token) {
                    completionsInFlight.remove(key)
                    states[guildId]?.let { states[guildId] = it.copy(completionFailed = true); markChanged() }
                }
            } }, onCompleted = { dispatcher.schedule {
                if (completionsInFlight[key] === token && accountId == users.getMeInternal().id) {
                    completionsInFlight.remove(key)
                    states[guildId]?.let { states[guildId] = it.copy(completions = it.completions.orEmpty() + (channelId to true), completionFailed = false); markChanged() }
                }
            } }, onNext = {})
    }
    @StoreThread fun handleGuildRemove(guildId: Long) {
        states.remove(guildId); requests.remove(guildId)
        completionsInFlight.keys.removeAll { it.first == guildId }; index(guildId, null); markChanged()
    }
    @StoreThread override fun snapshotData() { snapshot = states.toMap(); snapshotAccountId = accountId }
}
