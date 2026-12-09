package com.discord.widgets.servers.guildboost

import androidx.annotation.MainThread
import com.discord.app.AppViewModel
import com.discord.models.domain.ModelAppliedGuildBoost
import com.discord.models.domain.ModelGuildBoostSlot
import com.discord.models.guild.Guild
import com.discord.restapi.RestAPIParams
import com.discord.stores.StoreGuildBoost
import com.discord.stores.StoreStream
import com.discord.utilities.rest.RestAPI
import com.discord.utilities.rx.appSubscribe
import com.discord.utilities.rx.computationLatest
import com.discord.utilities.rx.restSubscribeOn
import com.discord.utilities.rx.ui
import rx.Completable
import rx.Observable
import rx.Subscription

class GuildBoostTransferInProgressViewModel(
    val slotId: Long,
    val boostId: Long,
    val previousGuildId: Long,
    val targetGuildId: Long,
    private val unsubscribeFromGuild: (Long, Long) -> Observable<Void> =
        { guildId, appliedBoostId -> RestAPI.api.unsubscribeToGuild(guildId, appliedBoostId) },
    private val subscribeToGuild: (Long, RestAPIParams.GuildBoosting) -> Observable<List<ModelAppliedGuildBoost>> =
        { guildId, params -> RestAPI.api.subscribeToGuild(guildId, params) },
    val storeGuildBoost: StoreGuildBoost = StoreStream.getGuildBoost(),
    storeObservable: Observable<StoreState> = observeStores(previousGuildId, targetGuildId),
    private val now: () -> Long = System::currentTimeMillis,
    private val refreshSlots: () -> Unit = storeGuildBoost::fetchUserGuildBoostState,
) : AppViewModel<GuildBoostTransferInProgressViewModel.ViewState>(ViewState.Loading) {
    data class StoreState(
        val previousGuild: Guild?,
        val targetGuild: Guild?,
        val guildBoostState: StoreGuildBoost.State,
    )

    sealed class ViewState {
        object Loading : ViewState()
        object ErrorLoading : ViewState()
        object ErrorTransfer : ViewState()
        object Unavailable : ViewState()

        data class PreTransfer(
            val previousGuild: Guild,
            val targetGuild: Guild,
            val targetGuildSubscriptionCount: Int,
            val isTransferInProgress: Boolean,
        ) : ViewState()

        data class PostTransfer(
            val targetGuild: Guild,
            val targetGuildSubscriptionCount: Int,
        ) : ViewState()
    }

    private var guildBoostingSubscription: Subscription? = null
    private var loadedSlot: ModelGuildBoostSlot? = null

    init {
        storeObservable.computationLatest().ui(this).appSubscribe(javaClass, onNext = ::handleStoreState)
    }

    @MainThread
    internal fun handleStoreState(storeState: StoreState) {
        val previousGuild = storeState.previousGuild
        val targetGuild = storeState.targetGuild
        if (previousGuild == null || targetGuild == null) {
            updateViewState(ViewState.ErrorLoading)
            return
        }
        val current = viewState
        if (current == ViewState.ErrorTransfer || current is ViewState.PostTransfer ||
            (current is ViewState.PreTransfer && current.isTransferInProgress)) return
        when (val boosts = storeState.guildBoostState) {
            StoreGuildBoost.State.Loading -> updateViewState(ViewState.Loading)
            StoreGuildBoost.State.Failure -> updateViewState(ViewState.Unavailable)
            is StoreGuildBoost.State.Loaded -> {
                loadedSlot = boosts.boostSlotMap[slotId]
                if (!canTransfer()) {
                    updateViewState(ViewState.Unavailable)
                    return
                }
                val count = boosts.boostSlotMap.values.count { it.premiumGuildSubscription?.guildId == targetGuildId }
                updateViewState(ViewState.PreTransfer(previousGuild, targetGuild, count, false))
            }
        }
    }

    private fun canTransfer(): Boolean {
        val slot = loadedSlot ?: return false
        val applied = slot.premiumGuildSubscription ?: return false
        return slotId > 0L && boostId > 0L && previousGuildId > 0L && targetGuildId > 0L &&
            previousGuildId != targetGuildId && slot.id == slotId && applied.id == boostId &&
            applied.guildId == previousGuildId && !slot.canceled && slot.cooldownExpiresAtTimestamp <= now()
    }

    @MainThread
    fun transferGuildBoost() {
        val current = viewState as? ViewState.PreTransfer ?: return
        if (current.isTransferInProgress) return
        if (!canTransfer()) {
            updateViewState(ViewState.Unavailable)
            return
        }
        updateViewState(current.copy(isTransferInProgress = true))
        // Continue on successful completion even when the DELETE response has no body.
        Completable.fromObservable(Observable.defer { unsubscribeFromGuild(previousGuildId, boostId) })
            .andThen(Observable.defer { subscribeToGuild(targetGuildId, RestAPIParams.GuildBoosting(listOf(slotId))) })
            .filter { boosts -> boosts.any { it.guildId == targetGuildId } }
            .take(1)
            .switchIfEmpty(Observable.error(IllegalStateException("Transfer result was not confirmed")))
            .restSubscribeOn(false)
            .ui(this)
            .appSubscribe(
                javaClass,
                subscriptionHandler = { guildBoostingSubscription = it },
                errorHandler = {
                    updateViewState(ViewState.ErrorTransfer)
                    // The old server may have released the slot before the second request
                    // failed. Reload account state rather than attempting a blind rollback.
                    refreshSlots()
                },
            ) {
                updateViewState(ViewState.PostTransfer(current.targetGuild, current.targetGuildSubscriptionCount))
                refreshSlots()
            }
    }

    override fun onCleared() {
        guildBoostingSubscription?.unsubscribe()
        super.onCleared()
    }

    companion object {
        private fun observeStores(
            previousGuildId: Long,
            targetGuildId: Long,
        ): Observable<StoreState> = Observable.combineLatest(
            StoreStream.getGuilds().observeGuild(previousGuildId),
            StoreStream.getGuilds().observeGuild(targetGuildId),
            StoreStream.getGuildBoost().observeGuildBoostState(),
            ::StoreState,
        )
    }
}
