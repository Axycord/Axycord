package com.discord.widgets.user.badges

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStoreOwner
import com.discord.utilities.user.UserUtils.isPremium
import com.discord.api.user.BadgeVisibilitySettings
import com.discord.api.user.DirectoryBadge
import com.discord.api.user.UserProfile
import com.discord.app.AppViewModel
import com.discord.restapi.RestAPIInterface
import com.discord.stores.StoreStream
import com.discord.utilities.rest.ClientBackend
import com.discord.utilities.rest.RestAPI
import com.discord.utilities.rx.appSubscribe
import com.discord.utilities.rx.restSubscribeOn
import com.discord.utilities.rx.ui
import com.discord.widgets.user.Badge
import rx.Observable
import rx.subscriptions.SerialSubscription
import rx.subscriptions.Subscriptions

/** One explicit profile, bound to one session; shared only inside its host activity. */
internal class BadgeDirectoryViewModel(
    val userId: Long,
    private val api: RestAPIInterface = RestAPI.api,
    private val ownerId: Long = StoreStream.getUsers().getMe().id,
    private val authorization: String? = StoreStream.getAuthentication().getAuthState()?.token,
    authorizationChanges: Observable<String?> = StoreStream.getAuthentication().getAuthedToken(),
    discordBackend: Boolean = ClientBackend.isDiscord,
    private val hasNitro: Boolean = StoreStream.getUsers().getMeWithoutDeveloperOverrides().isPremium,
    profileChanges: Observable<UserProfile> = StoreStream.getUserProfiles().observeUserProfile(userId),
    private val ensureProfile: () -> Unit = { StoreStream.getUserProfiles().fetchProfileIfMissing(userId) },
    private val profileChanged: (Long) -> Unit = { id ->
        StoreStream.getUserProfiles().invalidateProfile(id)
        StoreStream.getUserProfiles().fetchProfile(id)
    },
    private val now: () -> Long = System::currentTimeMillis,
) : AppViewModel<BadgeDirectoryViewModel.State>(State()) {
    enum class Failure { LOAD, SAVE, UNAVAILABLE }
    data class State(
        val badges: List<DirectoryBadge> = emptyList(),
        val fallbackBadges: List<Badge> = emptyList(),
        val userName: String? = null,
        val loaded: Boolean = false,
        val loading: Boolean = true,
        val saving: Boolean = false,
        val failure: Failure? = null,
        val ended: Boolean = false,
        val canManage: Boolean = false,
        val canReorder: Boolean = false,
        val catalogIds: Set<Int> = emptySet(),
    )

    val isOwn = userId > 0 && userId == ownerId
    val apiUserId: String get() = if (isOwn) "@me" else userId.toString()
    @Volatile private var active = userId > 0 && ownerId > 0 && !authorization.isNullOrEmpty()
    private val supported = discordBackend
    private val request = SerialSubscription()
    private var fetchedAt: Long? = null
    private var fetching = false
    private var failedAt: Long? = null

    init {
        authorizationChanges.ui(this).appSubscribe(BadgeDirectoryViewModel::class.java) { token ->
            if (token != authorization) endSession()
        }
        if (active) {
            profileChanges.ui(this).appSubscribe(BadgeDirectoryViewModel::class.java) { profile ->
                if (active && profile.user.id == userId) updateViewState(requireViewState().copy(
                    userName = profile.user.globalName?.takeIf(String::isNotBlank) ?: profile.user.username,
                    fallbackBadges = Badge.getModernBadges(profile.copy(guildBadges = emptyList())).orEmpty(),
                ))
            }
            ensureProfile()
            refresh()
        } else endSession()
    }

    private fun endSession() {
        active = false
        request.set(Subscriptions.empty())
        updateViewState(State(loading = false, ended = true))
        unsubscribeSignal.onNext(null)
    }

    /** Resume reuses a fresh snapshot; explicit Retry requests the server. */
    fun refresh(force: Boolean = false) {
        val current = requireViewState()
        if (!active || current.saving || fetching) return
        if (!supported) {
            updateViewState(current.copy(loading = false, failure = Failure.UNAVAILABLE))
            return
        }
        if (!force && current.loaded && fetchedAt?.let { now() - it < 60_000 } == true) return
        if (!force && failedAt?.let { now() - it < 15_000 } == true) return
        request.set(Subscriptions.empty())
        fetching = true
        updateViewState(current.copy(loading = true, failure = null))
        api.userBadgesGet(apiUserId, requireNotNull(authorization)).map { requireNotNull(it.badges) }
            .restSubscribeOn().ui(this).appSubscribe(
                BadgeDirectoryViewModel::class.java,
                subscriptionHandler = request::set,
                errorHandler = {
                    fetching = false
                    failedAt = now()
                    if (active) updateViewState(requireViewState().copy(loading = false, failure = Failure.LOAD))
                },
            ) { badges ->
                fetching = false
                if (active) {
                    fetchedAt = now()
                    failedAt = null
                    updateViewState(requireViewState().copy(
                        badges = BadgeVisibilityPolicy.collection(badges, isOwn), loaded = true,
                        catalogIds = badges.mapTo(hashSetOf()) { it.badgeId },
                        loading = false, failure = null, canManage = isOwn,
                        canReorder = isOwn && hasNitro,
                    ))
                }
            }
    }

    fun setHidden(badgeId: Int, hidden: Boolean) {
        val state = requireViewState()
        val badge = state.badges.firstOrNull { it.badgeId == badgeId } ?: return
        if (!BadgeVisibilityPolicy.canHide(badge) || badge.hidden == hidden) return
        change { fresh -> BadgeVisibilityPolicy.visibilitySettings(fresh, badgeId, hidden, state.canReorder) }
    }

    fun reorder(ids: List<Int>) {
        val state = requireViewState()
        if (!state.canReorder || ids == state.badges.filter(BadgeVisibilityPolicy::canMove).map { it.badgeId }) return
        change { fresh -> BadgeVisibilitySettings(displayOrder = BadgeVisibilityPolicy.orderAfter(fresh, ids)) }
    }

    private fun change(settings: (List<DirectoryBadge>) -> BadgeVisibilitySettings) {
        val previous = requireViewState()
        if (!active || !previous.canManage || !previous.loaded || previous.loading || previous.saving) return
        val optimistic = BadgeVisibilityPolicy.apply(previous.badges, settings(previous.badges))
        updateViewState(previous.copy(badges = optimistic, saving = true, failure = null))
        var accepted: List<DirectoryBadge> = emptyList()
        val token = requireNotNull(authorization)
        // Merge into fresh account data, preserving another client's unrelated choices.
        api.userBadgesGet("@me", token).map { requireNotNull(it.badges) }.flatMap { fresh ->
            val patch = settings(fresh)
            accepted = BadgeVisibilityPolicy.apply(fresh, patch)
            if (!active) Observable.empty<Void>() else api.userBadgeSettingsUpdate(token, patch)
        }.restSubscribeOn().ui(this).appSubscribe(
            BadgeDirectoryViewModel::class.java,
            subscriptionHandler = request::set,
            errorHandler = { if (active) updateViewState(previous.copy(failure = Failure.SAVE)) },
            onCompleted = {
                if (active) {
                    fetchedAt = now()
                    failedAt = null
                    updateViewState(requireViewState().copy(badges = BadgeVisibilityPolicy.collection(accepted, true),
                        catalogIds = accepted.mapTo(hashSetOf()) { it.badgeId }, saving = false, failure = null))
                    profileChanged(userId)
                }
            },
        ) { }
    }

    override fun onCleared() {
        active = false
        request.unsubscribe()
        super.onCleared()
    }

    companion object {
        fun obtain(owner: ViewModelStoreOwner, userId: Long): BadgeDirectoryViewModel {
            require(userId > 0) { "A badge collection requires an explicit profile identity" }
            val auth = StoreStream.getAuthentication().getAuthState()?.token.orEmpty()
            val session = BadgeSession.fingerprint(auth)
            val key = "badges:${StoreStream.getUsers().getMe().id}:$userId:$session"
            val factory = object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T = BadgeDirectoryViewModel(userId) as T
            }
            return ViewModelProvider(owner, factory)[key, BadgeDirectoryViewModel::class.java]
        }
    }
}
