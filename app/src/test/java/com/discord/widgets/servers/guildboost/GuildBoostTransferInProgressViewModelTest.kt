package com.discord.widgets.servers.guildboost

import com.discord.models.domain.ModelAppliedGuildBoost
import com.discord.models.domain.ModelGuildBoostSlot
import com.discord.models.guild.Guild
import com.discord.restapi.RestAPIParams
import com.discord.stores.Dispatcher
import com.discord.stores.StoreGuildBoost
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import rx.Observable
import rx.android.plugins.RxAndroidPlugins
import rx.android.plugins.RxAndroidSchedulersHook
import rx.plugins.RxJavaHooks
import rx.schedulers.Schedulers
import rx.subjects.PublishSubject

class GuildBoostTransferInProgressViewModelTest {
    private val from = Guild(id = 10L, name = "From")
    private val destination = Guild(id = 20L, name = "Destination")
    private val activeBoost = ModelAppliedGuildBoost(id = 40L, guildId = from.id, userId = 1L)
    private val slot = ModelGuildBoostSlot(null, 30L, 50L, activeBoost, false)
    private val calls = mutableListOf<String>()
    private val success = listOf(ModelAppliedGuildBoost(41L, destination.id, 1L))

    @Before
    fun setUp() {
        RxJavaHooks.setOnComputationScheduler { Schedulers.immediate() }
        RxJavaHooks.setOnIOScheduler { Schedulers.immediate() }
        RxAndroidPlugins.getInstance().registerSchedulersHook(object : RxAndroidSchedulersHook() {
            override fun getMainThreadScheduler() = Schedulers.immediate()
        })
    }

    @After
    fun tearDown() {
        RxJavaHooks.reset()
        RxAndroidPlugins.getInstance().reset()
    }

    @Test
    fun transferWaitsForBodylessDeleteAndAvoidsDuplicateTap() {
        val delete = PublishSubject.create<Void>()
        val model = model(delete)
        model.handleStoreState(state())
        model.transferGuildBoost()
        model.transferGuildBoost()

        assertEquals(listOf("release:10:40"), calls)
        delete.onCompleted()
        assertEquals(listOf("release:10:40", "apply:20:[30]", "refresh"), calls)
        assertEquals(GuildBoostTransferInProgressViewModel.ViewState.PostTransfer(destination, 0), model.requireViewState())
    }

    @Test
    fun serverCooldownCanceledAndStaleSlotsNeverMutate() {
        val snapshots = listOf(
            slot.copy(cooldownEndsAt = "2099-01-01T00:00:00.000Z"),
            slot.copy(canceled = true),
            slot.copy(premiumGuildSubscription = null),
            slot.copy(premiumGuildSubscription = activeBoost.copy(id = 123L)),
        )
        for (candidate in snapshots) {
            val model = model()
            model.handleStoreState(state(candidate))
            model.transferGuildBoost()
            assertEquals(GuildBoostTransferInProgressViewModel.ViewState.Unavailable, model.requireViewState())
        }
        assertEquals(emptyList<String>(), calls)
    }

    @Test
    fun deleteErrorNeverAppliesToDestination() {
        val model = model(deleteResult = Observable.error(IllegalStateException("rejected")))
        model.handleStoreState(state())
        model.transferGuildBoost()
        assertEquals(listOf("release:10:40", "refresh"), calls)
        assertEquals(GuildBoostTransferInProgressViewModel.ViewState.ErrorTransfer, model.requireViewState())
    }

    @Test
    fun applyErrorRefreshesActualSlotsWithoutReleasingAgain() {
        val model = model(applyResult = Observable.error(IllegalStateException("rejected")))
        model.handleStoreState(state())
        model.transferGuildBoost()
        model.handleStoreState(state())
        model.transferGuildBoost()
        assertEquals(listOf("release:10:40", "apply:20:[30]", "refresh"), calls)
        assertEquals(GuildBoostTransferInProgressViewModel.ViewState.ErrorTransfer, model.requireViewState())
    }

    @Test
    fun emptyApplyResponseCannotBeDisplayedAsSuccess() {
        val model = model(applyResult = Observable.just(emptyList()))
        model.handleStoreState(state())
        model.transferGuildBoost()
        assertEquals(GuildBoostTransferInProgressViewModel.ViewState.ErrorTransfer, model.requireViewState())
        assertEquals(listOf("release:10:40", "apply:20:[30]", "refresh"), calls)
    }

    private fun state(candidate: ModelGuildBoostSlot = slot) = GuildBoostTransferInProgressViewModel.StoreState(
        from, destination, StoreGuildBoost.State.Loaded(mapOf(candidate.id to candidate)),
    )

    private fun model(
        deleteResult: Observable<Void> = Observable.empty(),
        applyResult: Observable<List<ModelAppliedGuildBoost>> = Observable.just(success),
    ) = GuildBoostTransferInProgressViewModel(
        slot.id, activeBoost.id, from.id, destination.id,
        unsubscribeFromGuild = { guildId, boostId ->
            calls += "release:$guildId:$boostId"
            deleteResult
        },
        subscribeToGuild = { guildId, params: RestAPIParams.GuildBoosting ->
            calls += "apply:$guildId:${params.userPremiumGuildSubscriptionSlotIds}"
            applyResult
        },
        storeGuildBoost = StoreGuildBoost(Dispatcher(Schedulers.immediate()), restApi = { null }),
        storeObservable = Observable.never(),
        now = { 1_000L },
        refreshSlots = { calls += "refresh" },
    )
}
