package com.discord.widgets.user.badges

import com.discord.api.user.DirectoryBadge
import com.discord.app.AppViewModel
import com.discord.restapi.RestAPIInterface
import com.discord.stores.StoreStream
import com.discord.utilities.rest.ClientBackend
import com.discord.utilities.rest.RestAPI
import com.discord.utilities.rx.appSubscribe
import com.discord.utilities.rx.restSubscribeOn
import com.discord.utilities.rx.ui
import retrofit2.HttpException
import rx.Observable
import rx.subscriptions.SerialSubscription

/** Keep public badge metadata scoped to the requested profile and active login. */
internal class BadgeDetailsViewModel(
    private val userId: Long?,
    private val badgeId: Int?,
    private val api: RestAPIInterface = RestAPI.api,
    private val ownerId: Long = StoreStream.getUsers().getMe().id,
    private val authorization: String? = StoreStream.getAuthentication().getAuthState()?.token,
    authorizationChanges: Observable<String?> = StoreStream.getAuthentication().getAuthedToken(),
    discordBackend: Boolean = ClientBackend.isDiscord,
    catalogBadge: DirectoryBadge? = null,
) : AppViewModel<BadgeDetailsViewModel.State>(State()) {
    data class State(val badge: DirectoryBadge? = null, val loading: Boolean = false, val unavailable: Boolean = false,
        val ended: Boolean = false, val withheld: Boolean = false)
    private val request = SerialSubscription()
    private var active = true

    init {
        authorizationChanges.ui(this).appSubscribe(BadgeDetailsViewModel::class.java) { token ->
            if (authorization != token) {
                active = false
                request.unsubscribe()
                updateViewState(State(ended = true))
                unsubscribeSignal.onNext(null)
            }
        }
        if (active && userId != null && userId > 0 && badgeId != null && badgeId > 0 &&
            ownerId > 0 && !authorization.isNullOrEmpty() && discordBackend) {
            val own = userId == ownerId
            val seeded = catalogBadge?.takeIf { it.badgeId == badgeId && (own || (it.owned && !it.hidden)) }
            val target = if (own) "@me" else userId.toString()
            updateViewState(State(badge = seeded, loading = true))
            api.userBadgeGet(target, badgeId, authorization)
                .map { Result.success(it) }
                .onErrorReturn { Result.failure(it) }
                .flatMap { result ->
                    val detail = result.getOrNull()
                    when {
                        detail != null && (detail.badgeId != badgeId || (!own && (!detail.owned || detail.hidden))) ->
                            Observable.just(State(unavailable = true, withheld = !own))
                        (result.exceptionOrNull() as? HttpException)?.code() in listOf(401, 403) ->
                            Observable.just(State(unavailable = true, withheld = !own))
                        detail != null && !own && seeded == null && detail.tiers == null &&
                            detail.progress == null && detail.stats == null ->
                            api.userBadgesGet(target, authorization)
                                .map { catalog ->
                                    val matched = catalog.badges.orEmpty().firstOrNull { it.badgeId == badgeId }
                                    if (matched != null && (!matched.owned || matched.hidden)) State(unavailable = true, withheld = true)
                                    else State(badge = detail.withCatalogMetadata(matched))
                                }.onErrorReturn { State(badge = detail) }
                        detail != null -> Observable.just(State(badge = detail.withCatalogMetadata(seeded)))
                        seeded != null -> Observable.just(State(badge = seeded))
                        own -> Observable.just(State(unavailable = true))
                        else -> api.userBadgesGet(target, authorization).map { catalog ->
                            val allowed = catalog.badges.orEmpty().firstOrNull {
                                it.badgeId == badgeId && it.owned && !it.hidden
                            }
                            State(badge = allowed, unavailable = allowed == null)
                        }
                    }
                }
                .restSubscribeOn().ui(this).appSubscribe(
                    BadgeDetailsViewModel::class.java,
                    subscriptionHandler = request::set,
                    errorHandler = { if (active) updateViewState(State(unavailable = true)) },
                ) { if (active) updateViewState(it) }
        }
    }

    override fun onCleared() {
        active = false
        request.unsubscribe()
        super.onCleared()
    }
}
