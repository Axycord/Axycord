package com.discord.widgets.user.badges

import com.discord.api.user.BadgeVisibilitySettings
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
import rx.subjects.PublishSubject
import rx.subscriptions.SerialSubscription
import rx.subscriptions.Subscriptions

internal class BadgeDirectoryViewModel(
    requestedUserId: Long,
    val badgeId: Int? = null,
    private val api: RestAPIInterface = RestAPI.api,
    private val ownerId: Long = StoreStream.getUsers().getMe().id,
    private val authorization: String? = StoreStream.getAuthentication().getAuthState()?.token,
    authorizationChanges: Observable<String?> = StoreStream.getAuthentication().getAuthedToken(),
    discordBackend: Boolean = ClientBackend.isDiscord,
    private val profileChanged: (Long) -> Unit = { id ->
        StoreStream.getUserProfiles().invalidateProfile(id)
        StoreStream.getUserProfiles().fetchProfile(id)
    },
) : AppViewModel<BadgeDirectoryViewModel.State>(State()) {
    data class State(
        val badges: List<DirectoryBadge> = emptyList(),
        val detail: DirectoryBadge? = null,
        val loading: Boolean = true,
        val saving: Boolean = false,
        val error: Boolean = false,
        val ended: Boolean = false,
        val canManage: Boolean = false,
    )

    val userId = requestedUserId.takeIf { it > 0 } ?: ownerId
    private var active = discordBackend && ownerId > 0 && !authorization.isNullOrEmpty() && userId > 0
    private val request = SerialSubscription()
    private val saved = PublishSubject.create<Void>()
    fun observeSaved(): Observable<Void> = saved

    init {
        authorizationChanges.ui(this).appSubscribe(BadgeDirectoryViewModel::class.java) { token ->
            if (token != authorization) endSession()
        }
        if (active) refresh() else endSession()
    }

    private fun endSession() {
        active = false
        request.set(Subscriptions.empty())
        updateViewState(State(loading = false, ended = true))
    }

    fun refresh() {
        if (!active || requireViewState().saving) return
        request.set(Subscriptions.empty())
        updateViewState(requireViewState().copy(loading = true, error = false))
        val token = authorization ?: return
        api.userBadgesGet(userId, token).map { requireNotNull(it.badges) }
            .flatMap { badges ->
                if (badgeId == null) Observable.just(badges to null)
                else api.userBadgeGet(userId, badgeId, token).map { require(it.badgeId == badgeId); badges to it }
            }.restSubscribeOn().ui(this).appSubscribe(
                BadgeDirectoryViewModel::class.java,
                subscriptionHandler = request::set,
                errorHandler = { if (active) updateViewState(requireViewState().copy(loading = false, error = true)) },
            ) { (badges, detail) ->
                if (active) updateViewState(State(badges.filter { it.owned || it.isEarnable }, detail, loading = false, canManage = userId == ownerId))
            }
    }

    fun setHidden(hidden: Boolean) {
        val current = requireViewState()
        val detail = current.detail ?: return
        if (!active || !current.canManage || current.loading || current.saving || !BadgeVisibilityPolicy.canHide(detail)) return
        updateViewState(current.copy(saving = true, error = false))
        var fresh: List<DirectoryBadge> = emptyList()
        val token = authorization ?: return
        api.userBadgesGet(userId, token).map { requireNotNull(it.badges) }.flatMap { badges ->
            fresh = badges
            if (!active) Observable.empty<Void>() else api.userBadgeSettingsUpdate(token,
                BadgeVisibilitySettings(BadgeVisibilityPolicy.hiddenAfter(badges, detail.badgeId, hidden)))
        }.restSubscribeOn().ui(this).appSubscribe(
            errorClass = BadgeDirectoryViewModel::class.java,
            subscriptionHandler = request::set,
            errorHandler = { if (active) updateViewState(current.copy(error = true)) },
            onCompleted = {
                if (active) {
                    updateViewState(current.copy(
                        badges = fresh.filter { it.owned || it.isEarnable }.map { if (it.badgeId == detail.badgeId) it.copy(hidden = hidden) else it },
                        detail = detail.copy(hidden = hidden), saving = false,
                    ))
                    profileChanged(userId)
                    saved.onNext(null)
                }
            },
        ) { }
    }

    override fun onCleared() {
        active = false
        request.unsubscribe()
        super.onCleared()
    }
}
