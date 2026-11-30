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
import rx.Observable
import rx.subscriptions.SerialSubscription

/** Details never depend on a catalog fetch: the clicked badge's own fallback remains visible. */
internal class BadgeDetailsViewModel(
    private val userId: Long?,
    private val badgeId: Int?,
    private val api: RestAPIInterface = RestAPI.api,
    private val ownerId: Long = StoreStream.getUsers().getMe().id,
    private val authorization: String? = StoreStream.getAuthentication().getAuthState()?.token,
    authorizationChanges: Observable<String?> = StoreStream.getAuthentication().getAuthedToken(),
    discordBackend: Boolean = ClientBackend.isDiscord,
) : AppViewModel<BadgeDetailsViewModel.State>(State()) {
    data class State(val badge: DirectoryBadge? = null, val loading: Boolean = false, val unavailable: Boolean = false, val ended: Boolean = false)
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
            updateViewState(State(loading = true))
            api.userBadgeGet(if (userId == ownerId) "@me" else userId.toString(), badgeId, authorization)
                .map {
                    require(it.badgeId == badgeId)
                    require(userId == ownerId || (it.owned && !it.hidden))
                    it
                }
                .restSubscribeOn().ui(this).appSubscribe(
                    BadgeDetailsViewModel::class.java,
                    subscriptionHandler = request::set,
                    errorHandler = { if (active) updateViewState(State(unavailable = true)) },
                ) { if (active) updateViewState(State(badge = it)) }
        }
    }

    override fun onCleared() {
        active = false
        request.unsubscribe()
        super.onCleared()
    }
}
